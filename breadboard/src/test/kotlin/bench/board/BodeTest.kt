package bench.board

import bench.library.PartLibrary
import bench.model.*
import bench.schematic.*
import bench.sim.*
import kotlin.math.*
import kotlin.test.*

/** The Bode plotter on circuits whose answer is known from formulas. */
class BodeTest {
    private val lib = PartLibrary.bundled()
    private fun sweep(id: String, out: String, input: String?, from: Double, to: Double): Response { val p = Examples.all.first { it.id == id }.build(lib).withNets(lib).let { Builder(lib).all(it) }; val b = p.built(lib); val v = b.circuit.parts.values.first { it.definition.v in SOURCES }.id
        fun net(ref: String, t: String) = b.circuit.nets.values.first { n -> n.pins.any { x -> b.circuit.parts.getValue(x.part).refDes == ref && x.terminal.v == t } }.name.let(Names::node)
        val r = Simulator(lib) { l, c, x -> SameResultTest.engine.run(l, c, x) }.simulate(Bode.prepare(b, v), Bode.command(from, to), wired = true); return assertNotNull(Bode.read(r.runs.first().plots.first(), input?.let { net(it.substringBefore('.'), it.substringAfter('.')) }, net(out.substringBefore('.'), out.substringAfter('.'))), "${r.problems}") }

    @Test fun `RC low-pass falls 3 dB at its corner and 20 dB a decade after it`() { val s = sweep("rc", "C1.1", "R1.1", 1.0, 1e5); println(s.edges); assertEquals(159.155, s.edges.single(), 0.5); val (g, a) = s.at(159.155); assertEquals(-3.01, g, 0.02); assertEquals(-45.0, a, 0.2); assertEquals(-20.0, s.at(1e5).first - s.at(1e4).first, 0.05); assertEquals(0.0, s.top, 0.01) }
    @Test fun `without a probe at the input the sine itself is the measure`() { val a = sweep("rc", "C1.1", null, 1.0, 1e4); val b = sweep("rc", "C1.1", "R1.1", 1.0, 1e4); for (f in listOf(3.0, 200.0, 8e3)) assertEquals(b.at(f).first, a.at(f).first, 0.05) }
    @Test fun `phase runs on instead of jumping`() { val n = 200; val f = DoubleArray(n) { 10.0.pow(it / 50.0) }; val turn = DoubleArray(n) { -3 * Math.PI * it / n }; val s = Bode.read(Plot("ac", mapOf("frequency" to Vec(f), "o" to Vec(DoubleArray(n) { cos(turn[it]) }, DoubleArray(n) { sin(turn[it]) }))), null, "o")!!; assertEquals(-540.0 * (n - 1) / n, s.deg.last(), 0.1); assertTrue((1 until n).all { s.deg[it] < s.deg[it - 1] }) }
    @Test fun `only the chosen source sends a sine`() { val p = Project("x", "x").let { it.copy(circuit = it.circuit.copy(parts = listOf("A" to "SINE(0 1 1k) AC 1", "B" to "5 ac 2 90").associate { (n, v) -> PartId(n) to Part(PartId(n), n, PartDefId("vsource"), values = mapOf("value" to v)) })) }; val q = Bode.prepare(p, PartId("B")).circuit.parts.values.map { it.values }; assertEquals(listOf(mapOf("value" to "SINE(0 1 1k)", "ac" to "0", "acphase" to "0"), mapOf("value" to "5", "ac" to "1", "acphase" to "0")), q) }
}
