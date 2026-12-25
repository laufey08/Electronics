package bench.sim

import bench.model.*
import java.nio.ByteBuffer
import java.util.concurrent.*
import kotlin.math.*
import kotlin.test.*

/** Runs circuits the way the breadboard does: without an end, next to real time, and changed on the way. */
class LiveTest {
    class Live(val plan: LivePlan, rate: Double = 1.0, from: Map<String, Double> = emptyMap()) : AutoCloseable {
        val memory: ByteBuffer = ByteBuffer.allocateDirect(4 shl 20); val head = LiveMemory(memory).also { it.rate = rate }; val orders = LinkedBlockingQueue<String>(); val r = LiveReader(memory, plan.wanted)
        private val t = Thread { Build.sim; Build.engine.live(plan.job(from), memory, orders) }.apply { isDaemon = true; start() }
        fun order(l: List<String>) { orders += l.joinToString("\n"); NativeSpice.liveNudge() }
        fun settle() = repeat(3) { r.poll(); Thread.sleep(1) }
        fun v(net: String) = r.now[r.slot.getValue(net)].toDouble()
        /** Reads until simulated time reaches [t]. */
        fun until(t: Double, limit: Double = 20.0, each: ((Double, (Int) -> Float) -> Unit)? = null) { val end = System.nanoTime() + (limit * 1e9).toLong(); while (r.time < t) { r.poll(each); check(head.state < LiveMemory.ENDED) { head.message }; check(System.nanoTime() < end) { "stuck at ${r.time}, state ${head.state} ${head.message}" }; Thread.sleep(2) } }
        override fun close() { while (t.isAlive) { orders += SpiceEngine.END; NativeSpice.liveNudge(); t.join(20) } }
    }
    private fun plan(b: Build) = LivePlan(b.project(), Build.lib).also { assertEquals(emptyList(), it.problems) }
    private fun Build.set(ref: String, k: String, v: String) = apply { val id = PartId(ref); parts[id] = parts.getValue(id).let { it.copy(values = it.values + (k to v)) } }

    @Test fun `it keeps time with the clock`() { Live(plan(Build("pace").add("V1", "vsource", "a 0", "value" to "5").add("R1", "resistor", "a 0", "value" to "1k"))).use { l -> l.until(0.05); val t = l.r.time; val w = System.nanoTime(); Thread.sleep(600); l.settle(); val real = (System.nanoTime() - w) / 1e9; assertEquals(real, l.r.time - t, 0.05) } }
    @Test fun `slow motion and standing still`() { Live(plan(Build("slow").add("V1", "vsource", "a 0").add("R1", "resistor", "a 0")), 0.01).use { l -> l.until(0.002); val t = l.r.time; Thread.sleep(500); l.settle(); assertEquals(0.005, l.r.time - t, 0.003); l.head.rate = 0.0; Thread.sleep(50); l.settle(); val s = l.r.time; Thread.sleep(100); l.settle(); assertEquals(s, l.r.time); l.head.rate = 1.0; l.until(s + 0.02) } }

    @Test fun `a capacitor charges from zero and a turned knob takes effect in the same run`() {
        val b = Build("knob").add("V1", "vsource", "in 0", "value" to "10").add("RV1", "potentiometer", "1=in W=out 2=0", "value" to "10k", "wiper" to "0.5").add("C1", "capacitor", "out 0", "value" to "1u"); val one = plan(b)
        Live(one).use { l -> var first = 99.0; l.until(0.1) { _, v -> if (first == 99.0) first = v(l.r.slot.getValue("out")).toDouble() }; assertTrue(first < 0.5, "starts empty: $first"); assertEquals(5.0, l.v("out"), 0.05)
            val two = plan(b.set("RV1", "wiper", "0.8")); val o = LivePlan.change(one, two); assertNotNull(o); val t = l.r.time; l.order(o); l.until(t + 0.2); val high = l.v("out"); assertTrue(abs(high - 5) > 2, "$high $o")
            l.order(LivePlan.change(two, one)!!); l.until(l.r.time + 0.2); assertEquals(5.0, l.v("out"), 0.05); assertTrue(l.r.time > t + 0.35, "one run, no restart") } }

    /** Java answers some processor signals itself. An engine that takes them away ends the whole process later, at random. */
    @Test fun `the engine leaves the signals of the program around it alone`() { val b = Build("signals").add("V1", "vsource", "in 0", "value" to "10").add("R1", "resistor", "in 0", "value" to "1k"); val one = plan(b); val v = one.lines.first { it.startsWith("v", true) }.substringBefore(' ')
        Live(one).use { l -> l.until(0.01); l.order(listOf("alter $v dc = 3 - 5")); l.until(l.r.time + 0.05) }
        val caught = java.io.File("/proc/self/status").readLines().first { it.startsWith("SigCgt") }.split(Regex("\\s+"))[1].toULong(16); for ((n, name) in listOf(4 to "ILL", 7 to "BUS", 8 to "FPE", 11 to "SEGV")) assertEquals(1UL, caught shr (n - 1) and 1UL, "SIG$name") }

    @Test fun `a new run goes on from the voltages of the old one`() { val b = Build("carry").add("V1", "vsource", "in 0", "value" to "5").add("R1", "resistor", "in out", "value" to "1MEG").add("C1", "capacitor_electrolytic", "out 0", "value" to "10u"); val p = plan(b)
        Live(p, from = mapOf("out" to 3.0, "in" to 5.0)).use { l -> l.until(0.05); assertEquals(3.01, l.v("out"), 0.02) } }

    @Test fun `a coil keeps its current in a new run`() { val b = Build("coil").add("V1", "vsource", "in 0", "value" to "10").add("R1", "resistor", "in m", "value" to "1k").add("L1", "inductor", "m 0", "value" to "100"); val i = Names.current("L1", TerminalId("1")); Live(plan(b), from = mapOf("in" to 10.0, "m" to 4.0, i to 6e-3)).use { l -> l.until(0.002); assertEquals(10e-3 - 4e-3 * kotlin.math.exp(-10 * l.r.time), l.r.now[l.r.slot.getValue(i)].toDouble(), 2e-5) } }

    @Test fun `a waveform that names something unknown is a problem in words`() { for (v in listOf("{x}", "SINE(0 {x} 1k)", "SINE(0 {1/} 1k)", "BITS(1 2)", "BITS(0 5 -1)")) { val b = Build("w").add("V1", "vsource", "a 0", "value" to v).add("R1", "resistor", "a 0", "value" to "1k"); assertTrue(LivePlan(b.project(), Build.lib).problems.any { it.startsWith("V1 ") }, v) } }
    @Test fun `random bits come at their pace, over and over`() { val b = Build("bits").add("V1", "vsource", "a 0", "value" to "BITS(0 4 1k)").add("R1", "resistor", "a 0", "value" to "1k"); val one = plan(b); assertEquals(64, NetlistWriter.prbs7().sum()); assertEquals(127, NetlistWriter.prbs7().let { q -> q.indices.map { i -> (0..6).map { q[(i + it) % 127] } }.toSet().size })
        Live(one).use { l -> fun mean(): Double { var m = 0.0; var w = 0.0; val i = l.r.slot.getValue("a"); l.until(l.r.time + 0.02); val end = l.r.time + 0.254; while (l.r.time < end) { if (l.r.poll()) { m += l.r.mean[i] * l.r.span; w += l.r.span }; Thread.sleep(3) }; return m / w }; assertEquals(4 * 64 / 127.0, mean(), 0.1); assertNull(LivePlan.change(one, plan(b.set("V1", "value", "BITS(0 8 1k)")))) } }
    @Test fun `averages are weighted by time`() { Live(plan(Build("duty").add("V1", "vpulse", "a 0", "value" to "4", "period" to "2m", "width" to "0.5m").add("R1", "resistor", "a 0", "value" to "1k"))).use { l -> l.until(0.1); var m = 0.0; var s = 0.0; var w = 0.0; val end = l.r.time + 0.4; val i = l.r.slot.getValue("a"); val c = l.r.slot.getValue(Names.current("R1", TerminalId("1"))); var a = 0.0
        while (l.r.time < end) { if (l.r.poll()) { m += l.r.mean[i] * l.r.span; s += l.r.square[i] * l.r.span; a += l.r.mean[c] * l.r.span; w += l.r.span }; Thread.sleep(3) }; assertEquals(1.0, m / w, 0.03); assertEquals(2.0, sqrt(s / w), 0.04); assertEquals(1e-3, a / w, 3e-5) } }

    @Test fun `two supplies that fight are held by their limits`() { Live(plan(Build("clash").add("V1", "vsource", "a 0", "value" to "5").add("V2", "vsource", "a 0", "value" to "9").add("R1", "resistor", "a 0"))).use { l -> l.until(0.01); assertTrue(l.v("a") in 4.9..9.1); assertTrue(abs(l.r.now[l.r.slot.getValue(Names.current("V1", TerminalId("+")))]) > 9) } }
    @Test fun `a circuit that cannot work says so`() { val m = ByteBuffer.allocateDirect(1 shl 20); LiveMemory(m).rate = 1.0; val p = plan(Build("clash").add("B1", "bv", "a 0", "value" to "5").add("B2", "bv", "a 0", "value" to "9").add("R1", "resistor", "a 0")); Build.sim
        // With a deadline, or a circuit that does work would run here for ever.
        val orders = LinkedBlockingQueue<String>(); val t = Thread { Build.engine.live(p.job(), m, orders) }.apply { isDaemon = true; start() }; t.join(15_000); while (t.isAlive) { orders += SpiceEngine.END; NativeSpice.liveNudge(); t.join(20) }; assertEquals(LiveMemory.FAILED, LiveMemory(m).state); assertTrue(LiveMemory(m).message.isNotEmpty())
        assertEquals(5.0, Build("after").add("V1", "vsource", "a 0", "value" to "5").add("R1", "resistor", "a 0").run(".op").v("a"), "and the engine is still fine") }

    @Test fun `every knob and switch works while running`() { val out = ArrayList<String>()
        for (d in Build.lib.parts.values) { val f = d.fields.firstOrNull { it.key in setOf("wiper", "lux", "t", "state") } ?: continue; if (d.spice == null) continue; val to = if (f.choices.size > 1) f.choices.first { it != f.default } else if (f.key == "wiper") "0.3" else if (f.key == "lux") "300" else "60"
            fun p(v: String): LivePlan { val b = Build(d.id.v); val t = d.terminals.toList(); return plan(b.add("X1", d.id.v, t.mapIndexed { i, _ -> if (i == 0) "a" else "n$i" }.joinToString(" "), f.key to v).also { t.indices.drop(1).forEach { i -> b.add("R$i", "resistor", "n$i 0") } }.add("V1", "vsource", "a 0")) }
            out += "${d.id.v}.${f.key}: ${LivePlan.change(p(f.default), p(to)) ?: "NEW RUN"}" }; println(out.joinToString("\n")); assertTrue(out.size > 5); assertEquals(emptyList(), out.filter { ".wiper" in it && "NEW" in it || ".state" in it && "NEW" in it }) }
}
