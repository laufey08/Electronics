package bench.board

import bench.library.PartLibrary
import bench.model.*
import bench.schematic.*
import bench.sim.*
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import kotlin.test.*

/** A circuit that someone leaves on, while turning its knobs, keeps running. */
class EnduranceTest {
    private val lib = PartLibrary.bundled()
    /** Null when it lasted, else what the simulator said and when. */
    private fun lasts(id: String, end: Double, every: Double, turns: List<Pair<String, String>>, watch: String?, change: (Project) -> Project = { it }): String? {
        var p = Builder(lib).all(change(Examples.all.first { it.id == id }.build(lib).withNets(lib))); fun set(part: String, v: String) { p = p.copy(circuit = p.circuit.copy(parts = p.circuit.parts.mapValues { (_, x) -> if (x.refDes == part) x.copy(values = x.values + ("wiper" to v)) else x })) }
        if (turns.isNotEmpty()) set(turns[0].first, turns[0].second)
        var plan = LivePlan(p.built(lib), lib); assertEquals(emptyList(), plan.problems); val memory = ByteBuffer.allocateDirect(64 shl 20); val head = LiveMemory(memory); head.rate = 1e6; val orders = LinkedBlockingQueue<String>(); val alive = if (watch == null) Alive(p.built(lib), lib, plan) else null; val reader = alive?.reader(memory) ?: LiveReader(memory, plan.wanted); var k = 0; var lost: Throwable? = null; var low = 9f; var high = -9f
        val run = Thread { try { SameResultTest.engine.live(plan.job(), memory, orders) } catch (e: Throwable) { lost = e } }.apply { start() }
        // The time the simulator itself worked, so that other tests on this computer do not count.
        var worked = 0L; fun ms(): Long { java.lang.management.ManagementFactory.getThreadMXBean().getThreadCpuTime(run.threadId()).let { if (it > 0) worked = it / 1_000_000 }; return worked }
        try { while (reader.time < end) { lost?.let { return "lost: ${it.stackTraceToString().takeLast(1500)}" }; if (reader.poll { _, v -> if (watch == null) return@poll; val x = v(reader.slot.getValue(watch)); low = minOf(low, x); high = maxOf(high, x) }) alive?.update()?.firstOrNull()?.let { return "burned out: ${it.say}" }; if (reader.time > end / 2) alive?.troubles?.firstOrNull()?.let { return "suffers: ${it.say}" }; if (head.state >= LiveMemory.ENDED) return "at ${reader.time} s, $k turns: ${head.message.takeLast(900)}"; if (ms() > 15000) return "stuck at ${reader.time}"
            if (turns.size > 1 && reader.time > (k + 1) * every) { k++; val (a, b) = turns[k % turns.size]; set(a, b); val next = LivePlan(p.built(lib), lib); LivePlan.change(plan, next)!!.takeIf { it.isNotEmpty() }?.let { orders += it.joinToString("\n"); NativeSpice.liveNudge() }; plan = next } }
            ms() }
        finally { while (run.isAlive) { orders += SpiceEngine.END; NativeSpice.liveNudge(); run.join(5) } }
        val ms = worked; println("$id lasted $end s in $ms ms, $k turns, ${reader.time / (ms + 1) * 1000} times real time"); return if (turns.size > 1 && high - low < 4) "the knob did nothing: $low to $high V" else if (ms > end * 1500 + 3000) "too slow: $ms ms" else null }

    @Test fun `the motor keeps running with its knob at any place`() { assertEquals(emptyList(), listOf("0.21", "0.79", "0.02", "0.5", "1", "0", "0.1", "0.35", "0.65", "0.9", "0.97").mapNotNull { w -> lasts("motor", 1.0, 1.0, listOf("RV1" to w), "knob")?.let { "$w: $it" } }) }
    @Test fun `the motor keeps running while its knob turns`() { assertNull(lasts("motor", 6.0, 0.043, List(47) { i -> "RV1" to "%.3f".format((i * 17 % 47) / 46.0) }, "knob")) }
    /** Fast circuits run slower than the clock on the wall, so they get less time. */
    @Test fun `every example keeps running when it is left on`() { val short = mapOf("counter" to 1e-4, "xor" to 1e-4, "dlatch" to 1e-4, "divide" to 1e-4, "buck" to 5e-3, "boost" to 5e-3, "functions" to 0.3, "eye" to 1e-2)
        assertEquals(emptyList(), Examples.all.mapNotNull { e -> lasts(e.id, short[e.id] ?: 1.0, 1.0, emptyList(), null)?.let { "${e.id}: $it" } }) }
}
