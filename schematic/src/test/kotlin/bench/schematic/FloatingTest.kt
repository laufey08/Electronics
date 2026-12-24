package bench.schematic

import bench.library.PartLibrary
import bench.model.*
import bench.sim.*
import java.io.File
import kotlin.test.*

/** What would work on a real bench has to work here: loose pins, spare parts, circuits without a ground symbol. */
class FloatingTest {
    private val lib = PartLibrary.bundled(); private val ed = Editor(lib)
    private val sim by lazy { System.loadLibrary("benchsim"); val e = SpiceEngine(File(System.getProperty("bench.codemodels")).listFiles()!!.filter { it.name.startsWith("libcm_") }.map { it.path }.sorted()); Simulator(lib) { l, s, lt -> e.run(l, s, lt) } }
    private inner class C(var p: Project = Project("t", "t")) { var y = 0
        fun part(ref: String, def: String, nets: String, value: String? = null) = apply { val (q, id) = ed.place(p, PartDefId(def), Placement(Pt(0, y)), Sheet.ROOT, value?.let { mapOf("value" to it) }.orEmpty(), ref); y += 60; p = q; val pos = pinPositions(p.circuit, p.schematic, lib, Sheet.ROOT).toMap()
            for (n in nets.split(' ').filter { it.isNotEmpty() }) { val t = n.substringBeforeLast('='); val name = n.substringAfterLast('='); p = ed.label(p, pos.getValue(PinRef(id, TerminalId(t))), name, if (name == "0") LabelKind.GROUND else LabelKind.NET) } } }
    private fun divider() = C().part("V1", "vsource", "+=in -=0", "10").part("R1", "resistor", "1=in 2=out").part("R2", "resistor", "1=out 2=0")
    private fun sig(p: Project, c: String = ".op"): Signals { val e = Erc(lib).check(p).filter { it.error }; assertTrue(e.isEmpty(), "$e"); val r = sim.simulate(p, c); assertTrue(r.ok, "${r.problems} ${r.log.takeLast(500)}"); return Signals(p.withNets(lib), lib, r.runs[0].plots[0]) }
    private fun v(p: Project, n: String) = sig(p).voltage(n)!!.re.last()
    private val simulated = lib.parts.values.filter { d -> d.spice != null && d.fields.none { it.unit == "part" } && d.id.v != "loopprobe" }

    @Test fun `a spare part lying on the sheet changes nothing`() { val bad = simulated.mapNotNull { d -> val c = divider(); runCatching { c.part("X9", d.id.v, ""); assertEquals(5.0, v(c.p, "out"), 0.001) }.exceptionOrNull()?.let { "${d.id.v}: ${it.message?.take(110)}" } }; assertTrue(bad.isEmpty(), "${bad.size} of ${simulated.size}\n" + bad.take(25).joinToString("\n")) }
    @Test fun `any pin may be left open`() { val bad = ArrayList<String>(); var n = 0
        for (d in simulated) { val t = d.terminals.toList(); for (open in setOf(t.first(), t[t.size / 2], t.last())) { n++
            val r = runCatching { val c = divider(); c.part("X9", d.id.v, t.filter { it != open }.withIndex().joinToString(" ") { (i, x) -> "${x.v}=n$i" }); t.indices.drop(1).forEach { i -> c.part("R1$i", "resistor", "1=n${i - 1} 2=0", "10k") }; assertEquals(5.0, v(c.p, "out"), 0.001) }
            r.exceptionOrNull()?.let { bad += "${d.id.v} without ${open.v}: ${it.message?.take(110)}" } } }
        assertTrue(bad.isEmpty(), "${bad.size} of $n\n" + bad.take(40).joinToString("\n")) }
    @Test fun `an open wiper leaves the whole resistance`() { val c = C().part("V2", "vsource", "+=a -=0", "5").part("D1", "led_blue", "A=a K=b").part("RV1", "potentiometer", "1=b 2=0"); assertEquals(-0.24e-3, sig(c.p).current("V2")!!.re.last(), 0.01e-3) }
    @Test fun `a loop without a ground symbol works`() { val c = C().part("V1", "vsource", "+=a -=b", "9").part("R1", "resistor", "1=a 2=m", "1k").part("R2", "resistor", "1=m 2=b", "2k"); val s = sig(c.p); assertEquals(3e-3, s.current("R1")!!.re.last(), 1e-6); assertEquals(6.0, s.voltage("m")!!.re.last() - s.voltage("b")!!.re.last(), 1e-3) }
    @Test fun `parts that only capacitors or a transformer connect still work`() {
        val a = divider().part("C1", "capacitor", "1=out 2=mid").part("C2", "capacitor", "1=mid 2=0"); assertEquals(5.0, v(a.p, "out"), 1e-3)
        val b = C().part("V1", "vsine", "+=in -=0", "10").part("T1", "transformer_ideal", "").p; val t = lib["transformer_ideal"].terminals.map { it.v }; val c = C().part("V1", "vsource", "+=in -=0", "SINE(0 10 1k)").part("T1", "transformer_ideal", "${t[0]}=in ${t[1]}=0 ${t[2]}=s1 ${t[3]}=s2").part("R1", "resistor", "1=s1 2=s2", "100"); assertNotNull(b)
        val s = sig(c.p, ".tran 2m"); assertEquals(0.01, s.current("R1")!!.re.max(), 2e-4) }

    @Test fun `a part dropped on a wire goes into it, and a wire drawn through a part stops at its pins`() {
        fun base() = ed.wire(C().part("V2", "vsource", "+=a -=0", "5").part("RV1", "potentiometer", "1=b 2=0").p, listOf(Pt(100, 0), Pt(130, 0))).let { ed.label(ed.label(it, Pt(100, 0), "a", LabelKind.NET), Pt(130, 0), "b", LabelKind.NET) }
        val led = PartDefId("led_blue"); for (rot in listOf(1, 3)) { val on = ed.place(base(), led, Placement(Pt(115, 0), rot)).first; assertEquals(if (rot == 3) -0.24e-3 else -10e-6, sig(on).current("V2")!!.re.last(), 0.012e-3, "placed $rot") }
        val (beside, id) = ed.place(base(), led, Placement(Pt(115, 10), 3)); val moved = ed.move(beside, setOf(Item.Sym(id, 0)), Pt(0, -10), Sheet.ROOT); assertEquals(-0.24e-3, sig(moved).current("V2")!!.re.last(), 0.012e-3, "moved")
        val bare = ed.delete(base(), base().schematic.wires.map { Item.W(it.id) }.toSet()); val drawn = ed.wire(ed.place(bare, led, Placement(Pt(115, 0), 3)).first, listOf(Pt(100, 0), Pt(130, 0))); assertEquals(-0.24e-3, sig(drawn).current("V2")!!.re.last(), 0.012e-3, "drawn") }
    @Test fun `ordinary loose pins raise no warning`() { val c = C().part("V2", "vsource", "+=a -=0", "5").part("RV1", "potentiometer", "1=a 2=0"); assertEquals(emptyList(), Erc(lib).check(c.p)) }
    @Test fun `an old drawing with a wire behind a part is healed by moving the part`() { val led = PartDefId("led_blue"); val (p, id) = ed.place(C().part("V2", "vsource", "+=a -=0", "5").part("RV1", "potentiometer", "1=b 2=0").p, led, Placement(Pt(115, 0), 3))
        val old = ed.label(ed.label(p.copy(schematic = p.schematic.copy(wires = p.schematic.wires + Wire("old", Sheet.ROOT, Pt(100, 0), Pt(130, 0)))), Pt(100, 0), "a", LabelKind.NET), Pt(130, 0), "b", LabelKind.NET); assertTrue(Erc(lib).check(old).any { "D1 is bypassed" in it.what })
        val now = ed.move(old, setOf(Item.Sym(id, 0)), Pt(1, 0), Sheet.ROOT); assertEquals(emptyList(), Erc(lib).check(now)); assertEquals(-0.24e-3, sig(now).current("V2")!!.re.last(), 0.012e-3) }
    @Test fun `tying neighbouring pins together stays possible`() { val (p, id) = ed.place(Project("t", "t"), PartDefId("74HC00"), Placement(Pt(0, 0))); val at = pinPositions(p.circuit, p.schematic, lib, Sheet.ROOT).toMap(); val a = at.getValue(PinRef(id, TerminalId("1A"))); val b = at.getValue(PinRef(id, TerminalId("1B")))
        val q = ed.wire(p, listOf(a, b)).withNets(lib); assertTrue(q.circuit.nets.values.any { n -> n.pins.map { it.terminal.v }.containsAll(listOf("1A", "1B")) }) }
    @Test fun `a part with both ends joined is pointed out`() { val c = divider().part("D1", "led_blue", "A=in K=in"); assertTrue(Erc(lib).check(c.p).any { "D1" in it.what && "bypass" in it.what }) }
}
