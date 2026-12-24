package bench.schematic

import bench.library.PartLibrary
import bench.model.*
import bench.sim.*
import java.io.File
import kotlin.test.*

private val lib = PartLibrary.bundled(); private val ed = Editor(lib)
private val sim by lazy { System.loadLibrary("benchsim"); val e = SpiceEngine(File(System.getProperty("bench.codemodels")).listFiles()!!.filter { it.name.startsWith("libcm_") }.map { it.path }.sorted()); Simulator(lib) { l, s, lt -> e.run(l, s, lt) } }

/** One test for every fault found when the first version was reviewed. */
class ReviewedFaultsTest {
    private class C { var p = Project("t", "t"); var y = 0
        fun part(ref: String, def: String, nets: String, value: String? = null, sheet: SheetId = Sheet.ROOT, model: ModelRef? = null) = apply {
            val (q, id) = ed.place(p, PartDefId(def), Placement(Pt(0, y)), sheet, value?.let { mapOf("value" to it) }.orEmpty(), ref); y += 40; p = ed.setPart(q, id) { it.copy(model = model) }
            val pos = pinPositions(p.circuit, p.schematic, lib, sheet).toMap()
            for (n in nets.split(' ')) { val (t, name) = n.split('='); val kind = when { name == "0" -> LabelKind.GROUND; name[0] == '^' -> LabelKind.POWER; name[0] == '>' -> LabelKind.PORT; else -> LabelKind.NET }; p = ed.label(p, pos.getValue(PinRef(id, TerminalId(t))), name.trimStart('^', '>'), kind, sheet) } } }
    private fun divider() = C().part("V1", "vsource", "+=in -=0", "10").part("R1", "resistor", "1=in 2=out").part("R2", "resistor", "1=out 2=0")
    private fun run(p: Project, c: String = ".op") = sim.simulate(p, c)
    private fun v(p: Project, net: String, r: SimResult = run(p)): Double { assertTrue(r.ok, "${r.problems} ${r.log.takeLast(400)} ${r.deck}"); return Signals(p.withNets(lib), lib, r.runs[0].plots[0]).voltage(net)!!.re[0] }
    private fun near(want: Double, got: Double) = assertEquals(want, got, 1e-3 * (1 + Math.abs(want)))

    @Test fun `text from a file cannot run a command or read a file`() {
        val mark = File.createTempFile("bench", "mark").also { it.delete() }; val inc = File.createTempFile("bench", "inc").apply { writeText("Rinc out 0 1k\n") }; val sh = File.createTempFile("bench", "sh").apply { writeText("#!/bin/sh\necho x > $mark\n"); setExecutable(true) }
        val cmd = "shell echo x > $mark"
        val texts = listOf(".control\n$cmd\n.endc", ".control\tx\n$cmd\n.endc\tx", ".controls\n$cmd\n.endcs", ".CONTROL\n$cmd\n.ENDC", "*#$cmd", ".incl $inc", ".include $inc", ".inc\t$inc", ".inc\u000b$inc", ".include\u00a0$inc", ".INCLUDE $inc", ".in $inc", "+ x\n.lib $inc", ".lib $inc x", ".hdl $inc", ".exec $sh", ".csparam x=`$sh`",
            ".model p d_process(process_file=\"$sh\" process_params=[\"x\"])\n.subckt z a b c d\na1 [a] b c [d] p\n.ends", ".model q filesource(file=\"$inc\")", ".model q file_source (file = \"$inc\")", ".end\n.control\n$cmd\n.endc", ".title x\n.control\r$cmd\r.endc")
        for (t in texts) for (model in listOf(true, false)) { val p = divider().p; val q = if (model) p.copy(models = listOf(ImportedModel("m.lib", ".model DX D(IS=1e-15)\n$t"))) else ed.directive(p, Pt(0, -20), t)
            val r = run(q); assertFalse(mark.exists(), "ran: $t"); assertTrue(r.deck.none { l -> listOf("shell", "control", "incl", "$inc", "$sh").any { it in l.lowercase() } }, "$t reached the engine: ${r.deck}"); if (!r.ok) assertTrue(!model && "has not been imported" in r.problems.toString(), "$t: ${r.problems}") else near(5.0, v(q, "out", r)) }
        for (c in listOf(".sens `$sh`", ".pz in 0 out 0 vol `$sh`", ".op\n.control\n$cmd", ".sens v(out);shell", ".sens v(out)>$mark")) { run(divider().p, c); assertFalse(mark.exists(), "ran: $c") }
        val named = divider().p.let { p -> p.copy(name = "x\n.control\n$cmd\n.endc", circuit = p.circuit.copy(params = listOf(Param("a\n.control\n$cmd\n.endc", "1")))) }; run(named); assertFalse(mark.exists(), "ran from a name")
    }
    @Test fun `the engine itself has no way to start a program`() { val mark = File.createTempFile("bench", "mark").also { it.delete() }; System.loadLibrary("benchsim"); v(divider().p, "out")
        /* touch leaves a file only if a program ran; ngspice's own ">" would leave one too */ for (c in listOf("shell touch $mark", "!touch $mark", "echo `touch $mark`")) NativeSpice.command(c); assertFalse(mark.exists()) }
    @Test fun `a supply is the same net on every sheet`() { val c = C(); val (q, s) = ed.addSheet(c.p, "Sub"); c.p = q
        c.part("R1", "resistor", "1=^5V 2=>o", sheet = s).part("V1", "vsource", "+=^5V -=0", "5").part("X1", "sheet:" + s.v, "o=out").part("R2", "resistor", "1=out 2=0"); near(2.5, v(c.p, "out"))
        val d = C(); val (q2, s2) = ed.addSheet(d.p, "Sub"); d.p = q2 // a plain net of the same name stays separate
        d.part("R1", "resistor", "1=5V 2=>o", sheet = s2).part("R3", "resistor", "1=5V 2=0", sheet = s2).part("V1", "vsource", "+=^5V -=0", "5").part("X1", "sheet:" + s2.v, "o=out").part("R2", "resistor", "1=out 2=0"); near(0.0, v(d.p, "out")) }
    @Test fun `notes stay notes`() { for (n in listOf("Input filter", "Remember to check R5", "Volume in out 3", "Divider: halves the supply", "Low pass stage 1")) near(5.0, v(ed.directive(divider().p, Pt(40, 40), n), "out"))
        near(5.0, v(ed.directive(divider().p, Pt(40, 40), ".subckt half a b\nRx a b 1k\n.ends\nA note"), "out")) }
    @Test fun `ports keep their wires`() { val (q, s) = ed.addSheet(Project("t", "t"), "Sub"); var p = q; listOf("a", "b", "c", "d").forEachIndexed { i, n -> p = ed.label(p, Pt(i * 10, 0), n, LabelKind.PORT, s) }
        p = ed.place(p, PartDefId("sheet:" + s.v), Placement(Pt(0, 0))).first; for ((r, pt) in pinPositions(p.circuit, p.schematic, lib, Sheet.ROOT)) p = ed.label(p, pt, "to_" + r.terminal.v, LabelKind.NET)
        fun wired(x: Project) = x.withNets(lib).circuit.nets.values.filter { it.sheet == Sheet.ROOT }.associate { it.name to it.pins.map { r -> r.terminal.v } }
        fun port(n: String) = p.schematic.labels.first { it.name == n && it.sheet == s }.id
        assertEquals(mapOf("to_a" to listOf("a2"), "to_b" to listOf("b"), "to_c" to listOf("c"), "to_d" to listOf("d")), wired(ed.renameLabel(p, port("a"), "a2")))
        val less = ed.delete(p, setOf(Item.L(port("a")))); assertEquals(mapOf("to_a" to emptyList(), "to_b" to listOf("b"), "to_c" to listOf("c"), "to_d" to listOf("d")), wired(less))
        val more = ed.label(ed.label(less, Pt(50, 0), "e", LabelKind.PORT, s), Pt(60, 0), "f", LabelKind.PORT, s); assertEquals(mapOf("to_a" to listOf("e"), "to_b" to listOf("b"), "to_c" to listOf("c"), "to_d" to listOf("d")), wired(more).filterKeys { it.startsWith("to_") }) }
    @Test fun `falling and double sweeps read correctly`() {
        val p = divider().p; val r = run(p, ".dc V1 5 0 -0.1"); val s = Signals(p.withNets(lib), lib, r.runs.single().plots[0]); near(0.5, Span.at(s.x, s.voltage("out")!!.re, 1.0)); near(2.0, Span.at(s.x, s.voltage("out")!!.re, 4.0))
        val q = divider().part("V2", "vsource", "+=b -=0", "0").part("R3", "resistor", "1=b 2=out").p; val n = run(q, ".dc V1 0 5 0.1 V2 0 5 1"); assertEquals((0..5).map { "V2=$it" }, n.runs.map { it.label.substringBefore('.') })
        n.runs.forEachIndexed { i, u -> val g = Signals(q.withNets(lib), lib, u.plots[0]); near((1.3 + i) / 3, Span.at(g.x, g.voltage("out")!!.re, 1.3)) } }
    @Test fun `a source may have any name`() { val c = C().part("BAT", "vsource", "+=in -=0", "1").part("R1", "resistor", "1=in 2=0"); assertTrue(run(c.p, ".dc BAT 0 5 1").ok); assertTrue(run(c.p, ".tf V(in) BAT").ok) }
    @Test fun `import says what it leaves out`() { fun imp(t: String) = Netlists(lib).import("title\n$t", "x")
        assertTrue("100" in imp("V1 1 0 5\nR1 1 c 1k\nD1 c 0 DX 100\n.model DX D(IS=1e-15)").notConverted.toString()); assertTrue("10" in imp("Q1 c b 0 QN 10\n.model QN NPN(BF=99)").notConverted.toString())
        val a = imp("V1 c 0 AC 1 90\nR1 c 0 1k"); assertEquals("90", a.project.circuit.parts.values.first { it.refDes == "V1" }.values["acphase"]); assertEquals(emptyList(), a.notConverted) }
    @Test fun `formulas take exponents and any net name`() { for ((f, want) in listOf("1e-3*V(in)" to 0.01, "V(in)*1e+1" to 100.0, "V(in)/1e3" to 0.01, "V(5V)*2" to 20.0, "4k7*I(V1)*0+V(1)" to 10.0)) {
        val net = Regex("V\\(([^)]*)").find(f)!!.groupValues[1]; val c = C().part("V1", "vsource", "+=$net -=0", "10").part("R1", "resistor", "1=$net 2=0").part("B1", "bv", "+=b -=0", f).part("R2", "resistor", "1=b 2=0"); near(want, v(c.p, "b")) }
        assertEquals("SIN(0.0 0.0025 4700.0)", NetlistWriter.waveText("SINE(0 2.5e-3 4k7)", ParamScope(emptyList()))) }
    @Test fun `a project that could not be opened again is not saved`() { val dir = java.nio.file.Files.createTempDirectory("st").toFile(); val st = ProjectStore(dir); val good = divider().p; st.save(good)
        assertFailsWith<BadProjectException> { st.save(good.copy(models = listOf(ImportedModel("big", "x".repeat(33 shl 20))))) }; assertEquals(good, st.load("t").project) }
    @Test fun `unnamed nets keep their numbers`() { val c = C().part("V1", "vsource", "-=0", "10").part("R1", "resistor", "2=0"); var p = c.p.withNets(lib); fun pin(x: Project, t: String) = x.circuit.nets.values.first { n -> n.pins.any { it.terminal.v == t && x.circuit.parts[it.part]!!.refDes == if (t == "+") "V1" else "R1" } }.name
        val before = pin(p, "1"); val at = pinPositions(p.circuit, p.schematic, lib, Sheet.ROOT).first { it.first.terminal.v == "+" }.second; p = ed.label(p, at, "vin", LabelKind.NET).withNets(lib); assertEquals("vin", pin(p, "+")); assertEquals(before, pin(p, "1")) }
    @Test fun `an imported MOSFET model runs`() { val c = C(); c.p = c.p.copy(models = listOf(ImportedModel("m.lib", ".model MYN NMOS(LEVEL=1 VTO=1 KP=1m)"))); val e = ModelIndex.entries(c.p.models[0].text)[0]
        c.part("V1", "vsource", "+=vdd -=0", "5").part("R1", "resistor", "1=vdd 2=d").part("M1", "nmos_l1", "D=d G=vdd S=0", model = ModelRef(e.name, e.pins.map(::TerminalId))); assertTrue(v(c.p, "d") in 0.8..1.4) }
    @Test fun `absurd numbers are refused, not fatal`() { for (x in listOf("1e99999999999", "1e2147483647", "1e999999k")) assertNull(Units.parse(x)) }

    @Test fun `a program belongs to its chip, copied, deleted and saved`() { val (a, u) = ed.place(Project("t", "t"), PartDefId("arduino_uno"), Placement(Pt(0, 0))); val p = a.copy(firmware = listOf(Firmware(u, "blink.ino", ":00000001FF", "void loop() { }", listOf(CodeFile("more.h", "int x;"))))); assertTrue(p.firmware[0].stale)
        val sel = setOf<Item>(Item.Sym(u, 0)); val (q, new) = ed.paste(p, ed.copy(p, sel), Pt(40, 40), Sheet.ROOT); val id = (new.first() as Item.Sym).part; assertNotEquals(u, id); assertEquals(p.firmware[0].copy(part = id), q.firmware.single { it.part == id })
        assertEquals(listOf(id), ed.delete(q, sel).firmware.map { it.part }); val out = java.io.ByteArrayOutputStream().also { ProjectFile.write(q, it) }; assertEquals(q.firmware, ProjectFile.read(out.toByteArray().inputStream()).firmware)
        for (bad in listOf(p.firmware + p.firmware, listOf(p.firmware[0].copy(more = listOf(CodeFile("../x", "")))), listOf(p.firmware[0].copy(source = "x".repeat(600_000))))) assertFailsWith<BadProjectException> { ProjectFile.read(java.io.ByteArrayOutputStream().also { ProjectFile.write(p.copy(firmware = bad), it) }.toByteArray().inputStream()) } }

    @Test fun `a board alone on the sheet runs on its USB cable`() { val (a, u) = ed.place(Project("t", "t"), PartDefId("arduino_uno"), Placement(Pt(0, 0))); val d = lib.find(PartDefId("arduino_uno"))!!; val t = Chips.target(d, a.circuit.parts.getValue(u))!!; assertEquals(16_000_000, t.hz)
        val hex = bench.firmware.Compiler.build(t, listOf(bench.firmware.Source("a.ino", "void setup() { Serial.begin(9600); Serial.print(\"hi\"); }\nvoid loop() { }"))).image!!.hex; val r = run(a.copy(firmware = listOf(Firmware(u, "a.ino", hex, "")))
            .drawn().withNets(lib), ".tran 5m"); assertTrue(r.ok, "${r.problems} ${r.log.takeLast(300)}"); assertEquals("hi", r.chips.single().said) }
}
