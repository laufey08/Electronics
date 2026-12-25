package bench.schematic

import bench.library.PartLibrary
import bench.model.*
import bench.sim.*
import java.io.File
import kotlin.math.abs
import kotlin.math.log10
import kotlin.test.*

private val lib = PartLibrary.bundled()
private val ed = Editor(lib)
private val R = PartDefId("resistor")
private fun Project.net(ref: String, t: String): String? { val p = withNets(lib); val id = p.circuit.parts.values.first { it.refDes == ref }.id
    return p.circuit.nets.values.firstOrNull { PinRef(id, TerminalId(t)) in it.pins }?.name }
/** The connections, ignoring automatic names. */
private fun Project.shape() = withNets(lib).circuit.nets.values.map { it.pins }.filter { it.size > 1 }.toSet()

object Sim {
    init { System.loadLibrary("benchsim") }
    private val engine = SpiceEngine(File(System.getProperty("bench.codemodels")).listFiles()!!.filter { it.name.startsWith("libcm_") }.map { it.path }.sorted())
    val runner = DeckRunner { l, c, lt -> engine.run(l, c, lt) }
    val sim = Simulator(lib, runner)
}

class EditTest {
    private fun two(): Pair<Project, Pair<PartId, PartId>> {
        val (a, r1) = ed.place(Project("t", "t"), R, Placement(Pt(0, 0))); val (b, r2) = ed.place(a, R, Placement(Pt(10, 0)))
        return ed.wire(b, ed.route(Pt(0, 3), Pt(10, -3), true)) to (r1 to r2)
    }
    /** The Android packager leaves such files out without a word, so the app would lack what every test here finds. */
    @Test fun `no resource has a name that Android drops`() { val lost = File("..").listFiles()!!.flatMap { m -> listOf("resources", "assets").flatMap { File(m, "src/main/$it").walk().filter { f -> f.isFile && f.name.first() in "_." } } }
        assertEquals(emptyList(), lost.map { it.path }) }
    /** The home screen draws its pictures on several threads at once. */
    @Test fun `many pictures at once`() { val lib = bench.library.PartLibrary.bundled(); val all = Examples.all.map { it.build(lib) }; val bad = java.util.concurrent.ConcurrentLinkedQueue<Throwable>()
        repeat(60) { val d = SchematicDrawing(lib); val go = java.util.concurrent.CyclicBarrier(8); (0 until 8).map { k -> kotlin.concurrent.thread { go.await(); try { for (p in all.shuffled(kotlin.random.Random(k))) d.draw(p, bench.model.Sheet.ROOT, SvgPen(Ink.entries.associateWith { "#000000" })) } catch (e: Throwable) { bad += e } } }.forEach { it.join() } }
        assertEquals(emptyList(), bad.map { it.stackTraceToString().take(500) }.distinct()) }

    @Test fun `parts get the next free name`() { val (p, _) = two(); assertEquals(listOf("R1", "R2"), p.circuit.parts.values.map { it.refDes }) }

    @Test fun `moving, turning and mirroring never change what is connected`() {
        var steps = 0
        for (seed in 1..12) for (e in Examples.all) run {
            val rnd = kotlin.random.Random(seed)
            val start = e.build(lib)
            var p = start
            repeat(25) { step ->
                val s = p.schematic.symbols.random(rnd); val sel = setOf<Item>(Item.Sym(s.part, s.unit))
                // Far away from everything else, so nothing new is touched by accident.
                val q = when (step % 3) { 0 -> ed.move(p, sel, Pt(200 + 60 * step, 300 + 60 * step), Sheet.ROOT); 1 -> ed.rotate(p, sel, Sheet.ROOT); else -> ed.mirror(p, sel, Sheet.ROOT) }
                // Dropped on a wire, a part goes into it, which is meant to change the circuit.
                val landed = pinPositions(q.circuit, q.schematic, lib, Sheet.ROOT).any { (pin, at) -> pin.part == s.part && p.schematic.wires.any { it.contains(at) } }
                val lost = start.shape().filter { old -> q.shape().none { it.containsAll(old) } }
                if (landed && lost.isNotEmpty()) return@run
                assertTrue(lost.isEmpty(), "${e.id} step $step ${p.circuit.parts[s.part]!!.refDes} lost $lost")
                // A pin that lands on a wire that was already there does connect. After that this drawing is another circuit.
                val was = p.shape(); val won = q.shape().filter { new -> was.count { old -> old.any(new::contains) } > 1 }; assertTrue(step % 3 != 0 || landed || won.isEmpty(), "${e.id} step $step ${p.circuit.parts[s.part]!!.refDes} joined $won"); assertEquals(won.isNotEmpty(), ed.joined(p, q)); if (won.isNotEmpty()) return@run; steps++; p = q
            }
        }
        assertTrue(steps > 1000, "only $steps steps")
    }
    @Test fun `four turns or two mirrors return to the start`() {
        val (p, ids) = two(); val s = setOf<Item>(Item.Sym(ids.first, 0))
        assertEquals(p.schematic.symbols, (1..4).fold(p) { q, _ -> ed.rotate(q, s, Sheet.ROOT) }.schematic.symbols.map { it.copy(place = it.place.copy(rot = it.place.rot.mod(4))) })
        assertEquals(p.schematic.symbols, ed.mirror(ed.mirror(p, s, Sheet.ROOT), s, Sheet.ROOT).schematic.symbols)
    }
    @Test fun `mirroring a turned part really mirrors it`() {
        val at = Placement(Pt(5, 5), 1); val id = PartId("p1")
        val p = Project("t", "t", Circuit(mapOf(id to Part(id, "Q1", PartDefId("2N3904")))), SchematicLayout(listOf(SchSymbol(id, 0, Sheet.ROOT, at))))
        val before = pinPositions(p.circuit, p.schematic, lib, Sheet.ROOT).toMap(); val after = ed.mirror(p, setOf(Item.Sym(id, 0)), Sheet.ROOT).let { pinPositions(it.circuit, it.schematic, lib, Sheet.ROOT).toMap() }
        for ((k, v) in before) assertEquals(Pt(10 - v.x, v.y), after[k])
    }
    @Test fun `copies get new names and stay connected to each other only`() {
        val (p, _) = two(); val all = p.schematic.symbols.map { Item.Sym(it.part, it.unit) }.toSet<Item>() + p.schematic.wires.map { Item.W(it.id) }
        val (q, sel) = ed.paste(p, ed.copy(p, all), Pt(40, 40), Sheet.ROOT)
        assertEquals(setOf("R1", "R2", "R3", "R4"), q.circuit.parts.values.map { it.refDes }.toSet()); assertEquals(all.size, sel.size)
        assertEquals(q.net("R3", "2"), q.net("R4", "1")); assertNotEquals(q.net("R1", "2"), q.net("R3", "2"))
    }
    @Test fun `deleting everything leaves nothing behind`() {
        for (e in Examples.all) { val p = e.build(lib); val all = SchematicDrawing(lib).inside(p, Sheet.ROOT, Box(-1e4, -1e4, 1e4, 1e4)); val q = ed.delete(p, all)
            assertEquals(SchematicLayout(), q.schematic); assertTrue(q.circuit.parts.isEmpty()) }
    }
    @Test fun `ports follow the labels`() {
        val (p, s) = ed.addSheet(Project("t", "t"), "Amp"); var q = ed.label(p, Pt(0, 0), "in", LabelKind.PORT, s); q = ed.label(q, Pt(9, 0), "out", LabelKind.PORT, s)
        assertEquals(listOf("in", "out"), q.circuit.sheets[s]!!.ports)
        q = ed.renameLabel(q, q.schematic.labels[0].id, "input"); assertEquals(setOf("input", "out"), q.circuit.sheets[s]!!.ports.toSet())
        assertEquals(listOf("", "out"), ed.delete(q, setOf(Item.L(q.schematic.labels[0].id))).circuit.sheets[s]!!.ports)
    }
    @Test fun `a tap finds the small thing under the finger`() {
        val d = SchematicDrawing(lib); val (p, ids) = two()
        assertEquals(Item.Sym(ids.first, 0), d.hit(p, Sheet.ROOT, 0.2, 0.5, 1.0)); assertTrue(d.hit(p, Sheet.ROOT, 5.0, 3.4, 1.0) is Item.W); assertNull(d.hit(p, Sheet.ROOT, 50.0, 50.0, 1.0))
    }
}

class ErcTest {
    private val erc = Erc(lib)
    @Test fun `the examples are clean apart from spare pins`() { for (e in Examples.all) { val f = erc.check(e.build(lib)).filter { "not connected" !in it.what }; assertTrue(f.isEmpty(), "${e.id}: ${f.map { it.what }}") } }
    private fun rc() = Examples.all.first { it.id == "rc" }.build(lib)
    private fun has(p: Project, s: String) = assertTrue(erc.check(p).any { s in it.what }, "expected \"$s\" in ${erc.check(p).map { it.what }}")
    @Test fun `common mistakes are found`() {
        val p = rc(); val id = p.circuit.parts.values.associate { it.refDes to it.id }
        has(p.copy(schematic = p.schematic.copy(labels = p.schematic.labels.filter { it.kind != LabelKind.GROUND })), "no ground")
        has(ed.setPart(p, id.getValue("C1")) { it.copy(refDes = "R1") }, "called R1")
        has(ed.wire(p, listOf(Pt(0, 3), Pt(-3, 3), Pt(-3, 9), Pt(0, 9))), "V1 is shorted")
        has(ed.wire(p, listOf(Pt(14, 0), Pt(30, 0))), "ends in empty space")
        has(ed.place(p, R, Placement(Pt(40, 0))).first, "R2: pins 1, 2 are not connected")
        val (q, c) = ed.place(p, PartDefId("capacitor"), Placement(Pt(30, 0))); val (r, c2) = ed.place(q, PartDefId("capacitor"), Placement(Pt(30, 6))); has(ed.label(ed.label(r, Pt(30, -3), "in", LabelKind.NET), Pt(30, 9), "0", LabelKind.GROUND), "no path to ground")
        val v = ed.place(p, PartDefId("vsource"), Placement(Pt(-10, 6))).first; has(ed.wire(ed.wire(v, listOf(Pt(-10, 3), Pt(0, 3))), listOf(Pt(-10, 9), Pt(0, 9))), "across the same two points")
    }
}

class ExamplesTest {
    private fun run(id: String, k: Int = 0): Pair<Project, SimResult> { val p = Examples.all.first { it.id == id }.build(lib).withNets(lib); val r = Sim.sim.simulate(p, p.analyses[k].command); assertTrue(r.ok, "$id: ${r.problems}\n${r.log.takeLast(800)}\n${r.deck.joinToString("\n")}"); return p to r }
    private fun trace(id: String, expr: String, k: Int = 0): Pair<DoubleArray, Vec> { val (p, r) = run(id, k); val plot = r.runs[0].plots.first { it.sweep != null }; return plot.sweep!! to Trace.eval(expr, Signals(p, lib, plot)) }

    @Test fun `every analysis runs and every suggested trace exists`() {
        for (e in Examples.all) e.build(lib).analyses.indices.forEach { k -> val (p, r) = run(e.id, k); if (r.runs[0].plots[0].kind != "op") for (t in e.traces) assertTrue(Trace.eval(t, Signals(p, lib, r.runs[0].plots.first { it.sweep != null })).size > 10, "${e.id} $t") }
    }
    @Test fun `power supply holds five volts`() { val (t, v) = trace("psu", "V(out)"); val s = Span(t, v.re, 0.06, 0.1); assertEquals(5.0, s.avg, 0.1); assertTrue(s.pp < 0.02, "ripple ${s.pp}"); val (t2, raw) = trace("psu", "V(raw)"); assertTrue(Span(t2, raw.re, 0.06, 0.1).pp > 0.2) }
    @Test fun `transistor amplifier inverts and amplifies`() { val (t, o) = trace("ce", "V(out)"); val (_, i) = trace("ce", "V(in)"); val k = t.indexOfFirst { it >= 2.25e-3 }; assertTrue(i.re[k] > 0.0015 && o.re[k] < -0.2, "${i.re[k]} ${o.re[k]}") }
    @Test fun `filter is flat, then falls 40 dB per decade`() {
        val (f, v) = trace("filter", "dB(V(out))"); fun at(x: Double) = v.re[f.indexOfFirst { it >= x * 0.999 }]
        assertEquals(0.0, at(50.0), 0.1); assertEquals(-3.0, at(1013.0), 0.4); assertEquals(-40.0, at(10e3) , 1.0) }
    @Test fun `microphone preamp has a gain near 100`() { val (p, r) = run("mic", 1); val s = Signals(p, lib, r.runs[0].plots.first { it.sweep != null }); val g = Trace.eval("V(out)/V(mic)", s); val f = r.runs[0].plots.first { it.sweep != null }.sweep!!; assertEquals(100.0, g.mag(f.indexOfFirst { it >= 999.0 }), 3.0) }
    @Test fun `blinker runs at the textbook speed`() { val (t, v) = trace("blink", "V(out)-2"); val c = Span.crossings(t, v.re, 1).drop(1); assertEquals(6.87, (c.size - 1) / (c.last() - c.first()), 0.35) }
    @Test fun `counter counts`() {
        val (p, r) = run("counter"); val plot = r.runs[0].plots.first { it.sweep != null }; val s = Signals(p, lib, plot); val t = plot.sweep!!
        fun value(at: Double) = listOf("qa", "qb", "qc", "qd").withIndex().sumOf { (i, n) -> if (Span.at(t, s.voltage(n)!!.re, at) > 2.5) 1 shl i else 0 }
        // Reset ends at 3.5 µs, so the edge at 5 µs is the first one counted.
        for (n in 0..17) assertEquals(n % 16, value(4.5e-6 + n * 2e-6), "after $n clocks") }

    /** Draws every example, so a person can look at them. */
    @Test fun `draw examples`() { val d = SchematicDrawing(lib); File("build/svg").mkdirs(); for (e in Examples.all) { val p = e.build(lib); val pen = SvgPen(mapOf(Ink.WIRE to "#1f7a4d", Ink.NET to "#8a4b00", Ink.REF to "#111111", Ink.VALUE to "#555555", Ink.SYMBOL to "#9b1c31", Ink.PIN to "#2b5a86", Ink.JUNCTION to "#1f7a4d")); d.draw(p, Sheet.ROOT, pen); File("build/svg/${e.id}.svg").writeText(pen.document(d.extents(p, Sheet.ROOT)!!.grow(5.0), "#ffffff")) } }
}

class NetlistTextTest {
    @Test fun `an exported circuit comes back the same, unless a part expands into several`() {
        for (e in Examples.all) {
            val p = e.build(lib); val text = Netlists(lib).export(p, p.analyses.map { it.command }); val i = Netlists(lib).import(text, e.id)
            if (e.id in setOf("rc")) {
                assertTrue(i.notConverted.isEmpty(), "${e.id}: ${i.notConverted}\n$text")
                fun norm(q: Project) = q.withNets(lib).circuit.let { c -> c.nets.values.map { n -> n.pins.map { c.parts[it.part]!!.refDes + "." + it.terminal.v }.toSet() }.filter { it.size > 1 }.toSet() }
                assertEquals(norm(p), norm(i.project).map { s -> s.map { it }.toSet() }.toSet(), text)
            }
        }
    }
    @Test fun `a hand-written netlist simulates`() {
        val i = Netlists(lib).import("""my amp
            |V1 in 0 DC 0 AC 1
            |R1 in x 1k
            |Xa x out amp
            |Rl out 0 10k
            |.subckt amp a b
            |E1 b 0 a 0 10
            |R1 a 0 1meg
            |.ends
            |.ac dec 10 1 1k
            |.end""".trimMargin(), "amp")
        assertTrue(i.notConverted.isEmpty(), "${i.notConverted}"); val p = i.project.withNets(lib); val r = Sim.sim.simulate(p, p.analyses[0].command); assertTrue(r.ok, r.problems.toString() + r.deck)
        assertEquals(9.99, Trace.eval("V(out)", Signals(p, lib, r.runs[0].plots[0])).mag(0), 0.01)
    }
    @Test fun `lines that cannot be drawn are listed, not lost silently`() { val i = Netlists(lib).import("t\nR1 a 0 1k\nT1 a 0 b 0 Z0=50 TD=1n\nQ9 a b c NOSUCH\n.end", "t"); assertEquals(2, i.notConverted.size, "${i.notConverted}") }
}

class NetLookupTest {
    @Test fun `any point of a wire knows its net`() { val p = Examples.all.first { it.id == "rc" }.build(lib); val d = SchematicDrawing(lib)
        assertEquals("out", d.netAt(p, Sheet.ROOT, Pt(12, 0))?.name); assertEquals("in", d.netAt(p, Sheet.ROOT, Pt(0, 1))?.name); assertEquals(GROUND, d.netAt(p, Sheet.ROOT, Pt(0, 9))?.name); assertNull(d.netAt(p, Sheet.ROOT, Pt(50, 50)))
        assertEquals(p.schematic.wires.size, d.wireNets(p, Sheet.ROOT).size) }

    @Test fun `a saved part brings its values and model along`() {
        val lib = bench.library.PartLibrary.bundled(); val ed = Editor(lib); val dir = java.nio.file.Files.createTempDirectory("parts").toFile(); val store = SavedParts(dir)
        val file = ImportedModel("my.lib", ".model MYNPN NPN(BF=321)"); val (a, q) = ed.place(Project("a", "a", models = listOf(file)), PartDefId("2N3904"), Placement(Pt(0, 0)))
        val part = a.circuit.parts.getValue(q).copy(model = ModelRef("MYNPN", listOf("C", "B", "E").map(::TerminalId)))
        store.save(SavedPart.of(a, part, "x1", "Hot transistor")); java.io.File(dir, "bad.json").writeText("{"); val back = store.all().single()
        fun put(p: Project) = ed.place(p, back.definition, Placement(Pt(0, 0))).let { (n, id) -> back.fill(n, id) to id }
        val (b, id) = put(Project("b", "b")); assertEquals(listOf(file), b.models); assertEquals(part.model, b.circuit.parts.getValue(id).model)
        assertEquals(1, put(b).first.models.size, "a second copy shares the file")
        assertFailsWith<IllegalArgumentException> { put(Project("c", "c", models = listOf(ImportedModel("my.lib", ".model OTHER NPN")))) }
        assertFailsWith<IllegalArgumentException> { put(Project("d", "d", models = listOf(ImportedModel("z.lib", ".model mynpn NPN")))) }
        store.remove("x1"); assertEquals(0, store.all().size)
    }
}
