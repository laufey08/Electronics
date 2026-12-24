package bench.board

import bench.library.PartLibrary
import bench.model.*
import bench.schematic.*
import bench.sim.*
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import kotlin.math.*
import kotlin.test.*

/** The acceptance test of the brief: a circuit drawn on the schematic and the same circuit plugged together on the breadboard behave alike. */
class SameResultTest {
    private val lib = PartLibrary.bundled()
    private val seconds = mapOf("rc" to 5e-3, "rlc" to 3e-3, "bridge" to 0.1, "psu" to 0.1, "ce" to 0.02, "filter" to 0.02, "mic" to 0.05, "blink" to 1.2, "counter" to 4e-5)

    @Test fun `schematic and breadboard give the same voltages`() { val out = ArrayList<String>()
        for (e in Examples.all) { val drawn = e.build(lib).withNets(lib); if (drawn.circuit.sheets.size > 1) continue; val end = seconds[e.id] ?: 0.02; val built = Builder(lib).all(drawn).built(lib); val plan = LivePlan(built, lib); assertEquals(emptyList(), plan.problems, e.id); java.io.File("build/live-${e.id}.cir").writeText((plan.lines + plan.job().starts[0].command).joinToString("\n"))
            val memory = ByteBuffer.allocateDirect(64 shl 20); val head = LiveMemory(memory); head.rate = 1e6; val orders = LinkedBlockingQueue<String>(); val reader = LiveReader(memory, plan.wanted); val sum = HashMap<String, Stat>(); val t0 = System.nanoTime()
            val names = /* A pin that touches nothing has no voltage of its own. */ drawn.circuit.nets.values.filter { it.pins.size > 1 }.map { it.name }.filter { Names.node(it) in plan.wanted }
            val run = Thread { engine.live(plan.job(), memory, orders) }.apply { start() }
            while (reader.time < end) { reader.poll { t, v -> if (t <= end) names.forEach { n -> sum.getOrPut(n) { Stat(end) }.add(t, v(reader.slot.getValue(Names.node(n))).toDouble()) } }; check(head.state < LiveMemory.ENDED) { e.id + ": " + head.message.takeLast(600) }; check(System.nanoTime() - t0 < 60e9.toLong()) { "${e.id} stuck at ${reader.time}" } }
            while (run.isAlive) { orders += SpiceEngine.END; NativeSpice.liveNudge(); run.join(5) }; val ms = (System.nanoTime() - t0) / 1e6
            val r = Simulator(lib) { l, c, lt -> engine.run(l, c, lt) }.simulate(drawn, ".tran ${plan.step} $end 0 ${plan.step} uic"); check(r.ok) { "${e.id} ${r.problems}" }
            val sig = Signals(drawn, lib, r.runs[0].plots.first { it.kind == "tran" }); val worst = names.map { n -> val y = sig.voltage(n)!!.re; val w = Stat(end); sig.x.forEachIndexed { i, t -> w.add(t, y[i]) }; val b = sum.getValue(n); Triple(n, w, b) }.maxBy { (_, w, b) -> w.off(b).let { if (it.isNaN()) 9e9 else it } }
            out += "%-8s %3d nets, %.0f ms for %.3f s (%.1fx real time); largest difference %s: %s and %s = %.2f %%".format(e.id, names.size, ms, end, end * 1000 / ms, worst.first, worst.second, worst.third, worst.second.off(worst.third) * 100) }
        println(out.joinToString("\n")); assertTrue(out.size >= 9); assertEquals(emptyList(), out.filter { it.substringAfterLast("= ").substringBefore(" %").toDoubleOrNull().let { d -> d == null || !(d <= 2) } }) }

    /** Average and effective value over the second half of the time, when the start has died down. */
    class Stat(private val end: Double) { private var t0 = Double.NaN; private var y0 = 0.0; private var w = 0.0; private var m = 0.0; private var s = 0.0; private var lo = 1e9; private var hi = -1e9
        fun add(t: Double, y: Double) { if (t > end / 2 && !t0.isNaN() && t > t0) { val d = t - t0; w += d; m += d * (y + y0) / 2; s += d * (y * y + y * y0 + y0 * y0) / 3; lo = min(lo, y); hi = max(hi, y) }; t0 = t; y0 = y }
        val mean get() = m / w; val rms get() = sqrt(s / w); fun off(o: Stat): Double = max(abs(mean - o.mean), abs(rms - o.rms)) / max(0.05, max(hi, o.hi) - min(0.0, min(lo, o.lo)))
        override fun toString() = "%.4f V avg %.4f V rms".format(mean, rms) }
    internal companion object { init { System.loadLibrary("benchsim") }; val engine = SpiceEngine(java.io.File(System.getProperty("bench.codemodels")).listFiles()!!.filter { it.name.startsWith("libcm_") }.map { it.path }.sorted()) }
}
