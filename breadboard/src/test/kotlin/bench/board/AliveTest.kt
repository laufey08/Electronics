package bench.board

import bench.library.PartLibrary
import bench.model.*
import bench.schematic.*
import bench.sim.*
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import kotlin.math.*
import kotlin.test.*

/** Builds an example on the breadboard, runs it, and looks at what the bench would show. */
class AliveTest {
    private val lib = PartLibrary.bundled()
    private fun live(p: Project, seconds: Double, watch: Boolean = true, each: (Alive, LiveReader) -> Unit) { val built = p.built(lib); val plan = LivePlan(built, lib); val memory = ByteBuffer.allocateDirect(16 shl 20); LiveMemory(memory).rate = 5.0; val orders = LinkedBlockingQueue<String>(); val a = Alive(built, lib, plan); val r = a.reader(memory)
        val t = Thread { SameResultTest.engine.live(plan.job(), memory, orders) }.apply { start() }
        try { val end = System.nanoTime() + 20e9.toLong(); while (r.time < seconds) { if (r.poll()) { a.settle(); if (watch) a.update(); each(a, r) }; check(LiveMemory(memory).state < LiveMemory.ENDED) { LiveMemory(memory).message }; check(System.nanoTime() < end) { "stuck at ${r.time}" }; Thread.sleep(2) } } finally { while (t.isAlive) { orders += SpiceEngine.END; NativeSpice.liveNudge(); t.join(5) } } }
    private fun example(id: String, change: (Part) -> Part = { it }) = Examples.all.first { it.id == id }.build(lib).withNets(lib).let { p -> Builder(lib).all(p.copy(circuit = p.circuit.copy(parts = p.circuit.parts.mapValues { change(it.value) }))) }

    @Test fun `the blinker's LED goes on and off about seven times a second`() { val p = example("blink"); val led = p.circuit.parts.values.first { it.definition.v == "led_red" }.id; var on = false; var turns = 0; var top = 0f; live(p, 1.5) { a, _ -> val l = a.looks[led]?.get("light") ?: 0f; top = max(top, l); if (!on && l > 0.3f) { on = true; turns++ } else if (on && l < 0.2f) on = false; assertEquals(emptyList(), a.troubles) }
        println("LED turned on $turns times, brightest $top"); assertTrue(turns in 8..12, "$turns"); assertTrue(top > 0.4f) }

    @Test fun `too much current is measured, warned about and breaks the part in the end`() { val p = example("blink") { if (it.refDes == "R3") it.copy(values = it.values + ("value" to "10")) else it }; val seen = LinkedHashMap<String, Trouble>(); val broke = ArrayList<Trouble>(); live(p, 5.0, false) { a, _ -> a.update().let { broke += it }; a.troubles.forEach { seen[it.ref + it.what] = it } }
        println(seen.values.joinToString("\n") { it.say }); assertTrue(seen.values.any { it.ref == "D1" && it.unit == "A" && it.measured > 0.03 }); assertTrue(broke.any { it.ref == "D1" }) }

    @Test fun `wires carry what the parts take`() { val p = example("blink"); val built = p.built(lib); var read = 0; val f = Flow(built.benchTracks(lib)); live(p, 0.3) { a, _ -> val now = f.amps(a::steady); val w = p.breadboard.jumpers.map { f.wire(it.id, now) ?: 0f }
        // Both wires of the supply: everything that leaves plus comes back at minus.
        val v = p.circuit.parts.values.first { it.definition.v == "vsource" }.id; val r = a.reading(v) ?: return@live; read++; val out = p.breadboard.jumpers.withIndex().filter { (_, j) -> listOf(j.a, j.b).any { it.board == "$ON_TABLE${v.v}" } }.map { (k, j) -> w[k] * if (j.a.board.startsWith(ON_TABLE)) 1 else -1 }
        assertEquals(2, out.size); assertEquals(0.0, out.sum().toDouble(), 1e-4); assertEquals(abs(r.amps), out.max().toDouble(), 1e-4) } ; assertNotNull(built); assertTrue(read > 3) }

    @Test fun `parallel wires share and a loose wire carries nothing`() { val ed = BoardEditor(lib); var p = example("rc"); val h = p.breadboard.parts.flatMap { it.leads.values }.first { it.row.length == 1 }; val free = Hole(h.board, "a", 1); val free2 = Hole(h.board, "a", 2); p = ed.wire(p, free, free2, 1)!!; p = ed.wire(p, free.copy(row = "b"), free2.copy(row = "b"), 1)!!; val f = Flow(p.built(lib).benchTracks(lib)); live(p, 0.05) { a, _ -> val now = f.amps(a::steady); assertTrue(p.breadboard.jumpers.takeLast(2).all { abs(f.wire(it.id, now)!!) < 1e-7 }) } }

    @Test fun `a short circuit is held by the supply and named`() { val p = example("rc"); val v = p.circuit.parts.values.first { it.definition.v == "vsource" }.id; var q = p.copy(circuit = p.circuit.copy(parts = p.circuit.parts.mapValues { if (it.key == v) it.value.copy(values = it.value.values + ("value" to "5")) else it.value })); val b = p.breadboard.boards[0].id
        val ends = p.breadboard.jumpers.flatMap { j -> listOf(j.a to j.b, j.b to j.a) }.filter { it.first.board == "$ON_TABLE${v.v}" }; val ed = BoardEditor(lib); fun free(h: Hole) = p.touching(h, lib).first { it.board == b && it !in Bench(q.breadboard).used && it != h }
        q = ed.wire(q, free(ends.first { it.first.row == ends[0].first.row }.second), free(ends.first { it.first.row != ends[0].first.row }.second), 1)!!
        val seen = HashSet<String>(); live(q, 0.05) { a, _ -> seen += a.troubles.map { it.say } }; println(seen.take(2)); assertTrue(seen.any { "short circuit" in it && "limit is 10 A" in it }, "$seen") }

    @Test fun `the meter reads a resistor with the power off, and nothing between open ends`() { val p = example("blink"); fun pin(ref: String, t: String) = PinRef(p.circuit.parts.values.first { it.refDes == ref }.id, TerminalId(t))
        fun ohms(a: PinRef, b: PinRef): Double { val r = Simulator(lib) { l, c, x -> SameResultTest.engine.run(l, c, x) }.simulate(Meter.resistance(p.built(lib), a, b), ".op", wired = true); val i = r.runs.firstOrNull()?.plots?.firstOrNull()?.get(Meter.CURRENT)?.re?.lastOrNull(); assertNotNull(i, "${r.problems} ${r.runs.map { x -> x.plots.map { it.vectors.keys } }} ${r.log.takeLast(700)}"); return Meter.ohms(i) }
        assertEquals(330.0, ohms(pin("R3", "1"), pin("R3", "2")), 1.0); assertEquals(Double.POSITIVE_INFINITY, Meter.ohms(1e-12))
        // What counts is the bench: without its wires the resistor's neighbour is not reached, whatever the drawing says.
        val bare = p.copy(breadboard = p.breadboard.copy(jumpers = emptyList())); val now = bare.built(lib).circuit; val (x1, x2) = p.circuit.nets.values.firstNotNullOf { n -> val l = n.pins.filter { it.part in now.parts }; l.flatMap { a -> l.map { a to it } }.firstOrNull { (a, b) -> now.nets.values.none { a in it.pins && b in it.pins } } }
        val joined = ohms(x1, x2); assertTrue(joined < 1, "$joined"); val r = Simulator(lib) { l, c, x -> SameResultTest.engine.run(l, c, x) }.simulate(Meter.resistance(bare.built(lib), x1, x2), ".op", wired = true); assertTrue(Meter.ohms(r.runs[0].plots[0][Meter.CURRENT]!!.re.last()) > 100) }
}
