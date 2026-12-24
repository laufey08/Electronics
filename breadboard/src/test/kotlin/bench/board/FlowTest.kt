package bench.board

import bench.library.PartLibrary
import bench.model.*
import bench.schematic.*
import kotlin.math.*
import kotlin.random.Random
import kotlin.test.*

class FlowTest {
    private val lib = PartLibrary.bundled()
    private fun example(id: String) = Examples.all.first { it.id == id }.build(lib).withNets(lib)
    /** Made-up pin currents that obey the law: every net and every part sums to zero as far as possible is not needed, only every net. */
    private fun currents(p: Project): Map<PinRef, Double> { val r = Random(4); return p.circuit.nets.values.filter { it.sheet == Sheet.ROOT }.flatMap { n -> val l = n.pins.toList(); val x = l.dropLast(1).map { r.nextDouble(-1.0, 1.0) }; l.zip(x + -x.sum()) }.toMap() }
    /** At every node what arrives through the lanes is what the pins there take. */
    private fun lawful(f: Flow, i: Map<PinRef, Double>) { val a = f.amps { i[it] ?: 0.0 }; val sum = HashMap<Any, Double>(); f.tracks.lanes.forEachIndexed { k, l -> sum.merge(l.to, a[k].toDouble(), Double::plus); sum.merge(l.from, -a[k].toDouble(), Double::plus) }; f.tracks.taps.forEach { (pin, n) -> sum.merge(n, -(i[pin] ?: 0.0), Double::plus) }; for ((n, x) in sum) assertEquals(0.0, x, 1e-4, "$n") }

    @Test fun `nothing is lost on the way, in every example and both views`() { for (e in Examples.all) { val p = example(e.id); lawful(Flow(p.sheetTracks(lib)), currents(p)) }
        for (id in listOf("blink", "rc", "bridge")) { val p = Builder(lib).all(example(id)); val b = p.built(lib); lawful(Flow(b.benchTracks(lib)), currents(b)) } }

    @Test fun `corners do not break a path, branches do`() { val e = Editor(lib); var p = Project("t", "T"); p = e.wire(p, listOf(Pt(0, 0), Pt(10, 0), Pt(10, 10), Pt(20, 10))); val t = p.sheetTracks(lib); assertEquals(1, t.lanes.size); assertEquals(4, t.lanes[0].path.size); assertEquals(3, t.lanes[0].wires.size); p = e.wire(p, listOf(Pt(10, 5), Pt(0, 5))); assertEquals(3, p.sheetTracks(lib).lanes.size) }

    @Test fun `marks are evenly spaced and pass from one path into the next without a gap`() { val f = Flow(example("blink").sheetTracks(lib)); val m = March(f, 2.4f)
        for (k in f.paths.indices) if (f.lengths[k] > 2.4f) { val n = f.lengths[k] / m.gaps[k]; assertEquals(n.roundToInt().toFloat(), n, 1e-3f); assertEquals(2.4f, m.gaps[k], 0.8f) }
        repeat(37) { step -> m.step(FloatArray(f.paths.size) { 0.01f }, 0.03f, 1f); for (k in f.paths.indices) { val full = f.lengths[k] > 2.4f; var on = 0f; var n = 0; m.trails(k, 0.45f, 3) { _, p -> on += p.zipWithNext { a, b -> (b - a).length }.sum() }; m.marks(k) { _, _ -> n++ }; if (full) { assertEquals(f.lengths[k] * 0.45f, on, 1e-2f, "$step"); assertEquals((f.lengths[k] / m.gaps[k]).roundToInt(), n) } } } }

    @Test fun `the light takes little of a frame`() { val f = Flow(Builder(lib).all(example("blink")).built(lib).benchTracks(lib)); val i = FloatArray(f.paths.size) { 0.01f }; val m = March(f, 8f); var n = 0
        fun frame() { m.step(i, 0.008f, 1f); for (k in f.paths.indices) if (f.paths[k].isNotEmpty()) m.trails(k, 0.66f, 6) { _, l -> n += l.size } }; repeat(3000) { frame() }; val each = (1..20).minOf { val t = System.nanoTime(); repeat(50) { frame() }; (System.nanoTime() - t) / 5e7 } / f.paths.size; println("one path of light: ${each * 1000} us"); assertTrue(each * 400 < 4, "$each ms for one path; a board with 100 parts has about 400") }
    @Test fun `a trail follows its mark, whichever way that goes`() { val e = Editor(lib); val f = Flow(e.wire(Project("t", "T"), listOf(Pt(0, 0), Pt(12, 0))).sheetTracks(lib)); val m = March(f, 12f)
        for ((i, pace) in listOf(0.01f to 1f, -0.01f to 1f, 0.01f to -1f)) { m.step(floatArrayOf(i), 0.4f, pace); m.marks(0) { p, way -> assertEquals(if (i * pace > 0) 1f else -1f, way.x); m.trails(0, 0.2f, 2) { part, l -> if (part == 1 && l.any { (it - p).length < 1e-3f }) assertTrue(l.all { (it.x - p.x) * way.x <= 1e-3f }, "$i $pace") } } } }

    @Test fun `marks go with the current and turn round with it`() { val e = Editor(lib); var p = Project("t", "T"); fun put(x: Int): PartId { val (q, id) = e.place(p, PartDefId("resistor"), Placement(Pt(x, 0))); p = q; return id }; put(0); put(12); p = e.wire(p, listOf(Pt(0, -3), Pt(0, -8), Pt(12, -8), Pt(12, -3))).withNets(lib); val f = Flow(p.sheetTracks(lib)); val (a, b) = f.tracks.taps.filter { it.second == Pt(0, -3) || it.second == Pt(12, -3) }.sortedBy { (it.second as Pt).x }.map { it.first }
        val k = f.tracks.lanes.indexOfFirst { it.wires.isNotEmpty() }; val m = March(f, 3f); fun go(i: Double): Pair<List<V3>, V3> { m.step(f.amps { if (it == a) i else if (it == b) -i else 0.0 }, 0.05f, 1f); val at = ArrayList<V3>(); var way = V3(0f, 0f, 0f); m.marks(k) { q, w -> at += q; if (q.y == -8f) way = w }; return at to way }
        // Taken out at the right resistor, so it runs from left to right.
        val (one, right) = go(-0.01); assertEquals(1f, right.x, 1e-3f); assertTrue(one.size in 6..8); assertEquals(-1f, go(0.01).second.x, 1e-3f); go(0.0).first.let { assertEquals(0, it.size) }; m.step(f.amps { if (it == a) 1.0 else if (it == b) -1.0 else 0.0 }, 0.05f, 1f); assertEquals(0f, m.speed(1e-5f), "a leak beside an ampere"); m.step(f.amps { 0.0 }, 60f, 1f); assertTrue(m.speed(1f) > m.speed(1e-3f) && m.speed(1e-3f) > m.speed(1e-6f)); assertEquals(0.01f, abs(f.wire(p.schematic.wires[0].id, f.amps { if (it == a) 0.01 else if (it == b) -0.01 else 0.0 })!!), 1e-6f) }
}
