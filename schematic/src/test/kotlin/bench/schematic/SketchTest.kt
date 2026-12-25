package bench.schematic

import bench.library.PartLibrary
import bench.model.*
import java.io.File
import kotlin.test.*

/** The app draws every example again from nothing but the list of what is joined to what. */
class SketchTest {
    private val lib = PartLibrary.bundled(); private val sketch = Sketch(lib); private val drawing = SchematicDrawing(lib)
    private fun wrong(p: Project, want: List<Set<PinRef>>) = compareNetlists(Netlist(want.mapIndexed { i, s -> "$i" to s }.toMap()), p.withNets(lib).circuit.intent(), p.circuit.parts.keys)
    private fun svg(p: Project, name: String) { val pen = SvgPen(mapOf(Ink.WIRE to "#1f7a4d", Ink.NET to "#8a4b00", Ink.REF to "#111111", Ink.VALUE to "#555555", Ink.SYMBOL to "#9b1c31", Ink.PIN to "#2b5a86", Ink.JUNCTION to "#1f7a4d")); drawing.draw(p, Sheet.ROOT, pen); File("build/svg").mkdirs(); File("build/svg/$name.svg").writeText(pen.document(drawing.extents(p, Sheet.ROOT)!!.grow(3.0), "#ffffff")) }

    /** What the Differences screen does: one pin comes off its net, and goes back. */
    @Test fun `any pin can be freed and joined again`() { val bad = ArrayList<String>(); var n = 0
        for (e in Examples.all) { val p = e.build(lib).withNets(lib); if (p.circuit.sheets.size > 1) continue; val want = p.circuit.intent().nets.values.toList(); for (net in want) if (net.size > 1) for (pin in net) { n++; val name = "${e.id} ${p.circuit.parts.getValue(pin.part).refDes}.${pin.terminal.v}"
            val q = sketch.separate(p, listOf(net - pin, setOf(pin))) ?: continue.also { bad += "$name: stuck" }; val apart = want.filter { it !== net } + listOf(net - pin, setOf(pin)); wrong(q, apart).let { if (it.isNotEmpty()) bad += "$name: not alone ${it.take(2)}" }
            val back = sketch.connect(q, net); wrong(back, want).let { if (it.isNotEmpty()) bad += "$name: not back ${it.take(2)}" } } }
        println("$n pins"); assertEquals(emptyList(), bad) }

    @Test fun `every example is drawn again with the same connections`() { val out = ArrayList<String>()
        for (e in Examples.all) { val p = e.build(lib).withNets(lib); if (p.circuit.sheets.size > 1) continue; val want = p.circuit.intent().nets.values.toList(); val t = System.nanoTime(); val q = sketch.draw(p.copy(schematic = SchematicLayout(), circuit = p.circuit.copy(nets = emptyMap())), p.circuit.parts.keys.toList(), want); val ms = (System.nanoTime() - t) / 1_000_000; svg(q, "again-${e.id}")
            val w = wrong(q, want); val boxes = q.schematic.symbols.map { drawing.box(q, it) }; val over = boxes.indices.sumOf { i -> (0 until i).count { boxes[i].grow(-0.1).meets(boxes[it]) } }
            val solid = q.schematic.symbols.map { drawing.body(q, it) }; val hidden = q.schematic.wires.count { l -> solid.any { b -> val g = b.grow(-0.5); g.w > 0 && g.h > 0 && maxOf(l.a.x, l.b.x) > g.x0 && minOf(l.a.x, l.b.x) < g.x1 && maxOf(l.a.y, l.b.y) > g.y0 && minOf(l.a.y, l.b.y) < g.y1 } }
            out += "${e.id}: ${p.circuit.parts.size} parts, ${q.schematic.wires.size} wires, ${q.schematic.labels.size} signs, $ms ms" + (if (w.isEmpty()) "" else " WRONG ${w.take(4)}") + (if (over > 0) " OVERLAP $over" else "") + if (hidden > 0) " BEHIND $hidden" else "" }
        println(out.joinToString("\n")); assertEquals(emptyList(), out.filter { "WRONG" in it || "OVERLAP" in it || "BEHIND" in it }) }

    /** Parts from the whole library, joined at random: nothing may be joined that should not be, however ugly it gets. */
    @Test fun `random circuits are drawn right`() { val bad = ArrayList<String>(); val all = lib.parts.values.filter { it.units.isNotEmpty() && it.terminals.size <= 40 }.toList(); val e = Editor(lib); var slow = 0L
        for (seed in 1..40) { val r = kotlin.random.Random(seed); var p = Project("r", "r"); repeat(6 + r.nextInt(9)) { p = e.place(p, all[r.nextInt(all.size)].id, Placement(Pt(0, 0))).first }
            val pins = p.circuit.parts.values.flatMap { q -> lib.of(p.circuit, q)!!.terminals.map { PinRef(q.id, it) } }.shuffled(r); val nets = 3 + r.nextInt(maxOf(4, pins.size / 4)); val want = pins.filter { r.nextInt(10) > 1 }.groupBy { r.nextInt(nets) }.values.map { it.toSet() }
            val t = System.nanoTime(); val q = sketch.draw(p.copy(schematic = SchematicLayout(), circuit = p.circuit.copy(nets = emptyMap())), p.circuit.parts.keys.toList(), want); slow = maxOf(slow, (System.nanoTime() - t) / 1_000_000); val w = wrong(q, want + (pins.toSet() - want.flatten().toSet()).map(::setOf)); if (w.isNotEmpty()) { bad += "$seed (${p.circuit.parts.values.map { it.definition.v }}): ${w.size} pins, ${w.take(2)}"; svg(q, "bad-$seed") } }
        println("slowest $slow ms"); assertEquals(emptyList(), bad) }
}
