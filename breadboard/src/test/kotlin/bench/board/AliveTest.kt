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

    @Test fun `wires carry what the parts take`() { val p = example("blink"); val built = p.built(lib); live(p, 0.3) { a, _ -> val w = a.wires(); assertEquals(p.breadboard.jumpers.size, w.size)
        // Both wires of the supply: everything that leaves plus comes back at minus.
        val v = p.circuit.parts.values.first { it.definition.v == "vsource" }.id; val r = a.reading(v)!!; val out = p.breadboard.jumpers.withIndex().filter { (_, j) -> listOf(j.a, j.b).any { it.board == "$ON_TABLE${v.v}" } }.map { (k, j) -> w[k] * if (j.a.board.startsWith(ON_TABLE)) 1 else -1 }
        assertEquals(2, out.size); assertEquals(0.0, out.sum().toDouble(), 1e-4); assertEquals(abs(r.amps), out.max().toDouble(), 1e-4) } ; assertNotNull(built) }

    @Test fun `parallel wires share and a loose wire carries nothing`() { val ed = BoardEditor(lib); var p = example("rc"); val h = p.breadboard.parts.flatMap { it.leads.values }.first { it.row.length == 1 }; val free = Hole(h.board, "a", 1); val free2 = Hole(h.board, "a", 2); p = ed.wire(p, free, free2, 1)!!; p = ed.wire(p, free.copy(row = "b"), free2.copy(row = "b"), 1)!!; live(p, 0.05) { a, _ -> assertTrue(a.wires().takeLast(2).all { it == 0f }) } }
}
