package bench.schematic

import bench.library.PartLibrary
import bench.model.*
import bench.sim.*
import kotlin.math.*
import kotlin.test.*

/** Every example against the numbers a person gets with pencil and paper. */
class HandCalculationTest {
    private val lib = PartLibrary.bundled(); private val told = ArrayList<String>()
    private inner class Seen(val id: String, k: Int, change: (Part) -> Part) { private val p = Examples.all.first { it.id == id }.build(lib).let { p -> p.copy(circuit = p.circuit.copy(parts = p.circuit.parts.mapValues { (_, v) -> change(v) })) }.withNets(lib); private val r = Sim.sim.simulate(p, p.analyses[k].command).also { assertTrue(it.ok, "$id: ${it.problems} ${it.log.takeLast(400)}") }
        private val plot = r.runs[0].plots.first { it.sweep != null }; private val s = Signals(p, lib, plot); val x = plot.sweep!!
        operator fun get(e: String): DoubleArray = Trace.eval(e, s).let { v -> if (v.im == null) v.re else DoubleArray(v.size) { i -> v.mag(i) } }
        fun at(e: String, t: Double) = Span.at(x, this[e], t)
        fun span(e: String, a: Double = 0.0, b: Double = x.last()) = Span(x, this[e], a, b)
        fun hertz(e: String, a: Double = 0.0) = Span.crossings(x, this[e], 1).filter { it > a }.let { (it.size - 1) / (it.last() - it.first()) } }
    private fun look(id: String, k: Int = 0, change: (Part) -> Part = { it }, f: Seen.() -> Unit) { try { Seen(id, k, change).f() } catch (e: Throwable) { told += "$id: ${e.message?.take(600)}" } }
    private fun Seen.near(want: Double, got: Double, by: Double, what: String = "") { if (!(abs(got - want) <= by)) told += "$id $what: $got instead of $want" }
    private fun Part.with(ref: String, vararg v: Pair<String, String>) = if (refDes == ref) copy(values = values + v) else this
    private fun done() = assertTrue(told.isEmpty(), told.joinToString("\n"))

    @Test fun basics() {
        look("divider") { near(6.0, at("V(out)", 9.0), 1e-3) }
        look("led") { near(14.0e-3, at("I(D1)", 5.0), 1e-3) }
        look("charge") { near(9 * (1 - exp(-1.0)), at("V(cap)", 1.0), 0.1); near(9 * (1 - exp(-3.0)), at("V(cap)", 3.0), 0.1) }
        look("superposition") { near(5.0, at("V(mid)", 5.0), 1e-3); near(10 / 3.0, at("V(mid)", 0.0), 1e-3) }
        look("wheatstone") { near(5 * (0.5 - 10 / (10 + 6.506)), at("V(a,b)", 5.0), 0.02) }
        look("transformer") { near(8.5, span("V(out)", 0.02).max, 0.3) }
        done() }
    @Test fun filters() {
        look("eye") { val e = Eye.of(x, this["V(far)"])!!; val left = exp(-1 / 0.4); near(1e-6, e.period, 1e-9, "bit"); near(1 - 2 * left, e.height, 0.01, "height"); near(-0.4e-6 * ln(1 - left), e.jitter, 3e-9, "jitter"); near(0.5, e.middle, 0.01)
            val sent = Eye.of(x, this["V(in)"])!!; near(1.0, sent.height, 1e-3, "sent"); near(0.0, sent.jitter, 2e-9, "sent jitter"); near(1e-6, Eye.of(x, this["V(far)"], 1e-6)!!.period, 0.0) }
        look("highpass") { near(-3.0, at("dB(V(out))", 159.2), 0.1); near(-20.0, at("dB(V(out))", 15.92), 0.2) }
        look("bandpass") { val v = this["V(out)"]; val top = v.indices.maxBy { v[it] }; near(5033.0, x[top], 60.0); val pass = x.indices.filter { v[it] > sqrt(0.5) }; near(3.16, x[top] / (x[pass.last()] - x[pass.first()]), 0.15, "Q") }
        look("notch") { near(0.0, this["V(out)"].min(), 0.01); near(60.0, x[this["V(out)"].let { v -> v.indices.minBy { v[it] } }], 1.0); near(1.0, at("V(out)", 1000.0), 0.05) }
        look("pi") { near(-6.0, at("dB(V(out))", 1000.0), 0.1); near(-9.0, at("dB(V(out))", 10e3), 0.3); near(-66.0, at("dB(V(out))", 100e3), 1.0) }
        done() }
    @Test fun power() {
        look("halfwave") { val s = span("V(out)", 0.06); near(9.2, s.max, 0.2); near(0.37, s.pp, 0.08, "ripple") }
        look("doubler") { near(18.6, span("V(out)", 0.35).avg, 0.7) }
        look("clipper") { val s = span("V(out)"); near(0.67, s.max, 0.1); near(-0.67, s.min, 0.1) }
        look("clamp") { val s = span("V(out)", 3e-3); near(-0.55, s.min, 0.2); near(10.0, s.pp, 0.2) }
        look("zener") { near(5.1, at("V(out)", 12.0), 0.15); near(4 / 1.47, at("V(out)", 4.0), 0.05, "divider") }
        look("lm317") { near(5.0, at("V(out)", 12.0), 0.15) }
        look("buck") { val s = span("V(out)", 2.5e-3); near(5.8, s.avg, 0.3); near(0.58, span("I(L1)", 2.5e-3).avg, 0.05, "coil") }
        look("boost") { near(9.5, span("V(out)", 4.5e-3).avg, 0.6) }
        done() }
    @Test fun transistors() {
        look("relay") { near(0.1, at("V(coil)", 0.025), 0.2); near(5.0, at("V(lamp)", 0.025), 0.1); near(0.0, at("I(R2)", 0.045), 1e-5); near(5.7, span("V(coil)").max, 0.4, "kick") }
        look("follower") { val s = span("V(out)"); near(4.0, s.pp, 0.1); near(4.5 - 0.69, s.avg, 0.1) }
        look("mirror") { near(1.02e-3, at("I(R1)", 9.0), 0.03e-3); near(1.0, at("I(R2)/I(R1)", 9.0), 0.06, "ratio") }
        look("diffpair") { near(100.0, span("V(out)").pp / span("V(in)").pp, 15.0) }
        look("pushpull") { near(10.0, span("V(out)", 1e-3).pp, 0.5) }
        look("astable") { near(1.8, hertz("V(a)-2.5", 0.5), 0.1) }
        look("nightlight") { near(0.6, at("V(sense)", 5.0), 0.15); if (at("I(D1)", 5.0) < 5e-3) told += "nightlight is dark in the dark: ${at("I(D1)", 5.0)}" }
        look("nightlight", change = { it.with("RL1", "lux" to "500") }) { near(0.0, at("I(D1)", 5.0), 1e-4, "by day") }
        done() }
    @Test fun amplifiers() {
        look("inverting", 1) { near(10.0, at("V(out)", 1000.0), 0.1) }; look("inverting") { near(-5.0, at("V(out)", 2.25e-3), 0.1) }
        look("noninverting", 1) { near(11.0, at("V(out)", 1000.0), 0.1) }; look("noninverting") { near(5.5, at("V(out)", 2.25e-3), 0.1) }
        look("summing") { near(0.0, span("V(out)+V(a)+V(b)", 1e-3).rms, 0.02) }
        look("integrator") { val s = span("V(out)", 55e-3); near(0.5, s.pp, 0.03) }
        look("instrument") { near(0.51, span("V(out)", 0.02).pp, 0.01); near(51.0, at("V(out)", 0.025) / at("V(a,b)", 0.025), 0.3) }
        look("schmitt") { val v = this["V(out)"]; val i = this["V(in)"]; val up = (1 until v.size).filter { v[it - 1] < 0 && v[it] >= 0 }; val down = (1 until v.size).filter { v[it - 1] >= 0 && v[it] < 0 }; if (up.isEmpty() || down.size < 2) told += "schmitt does not switch" else { near(-3.4, i[up.last()], 0.3); near(3.4, i[down.last()], 0.3) } }
        look("rectifier") { val s = span("V(out)", 0.01); near(0.2, s.max, 0.01); near(0.2 / PI, s.avg, 0.01) }
        done() }
    @Test fun oscillators() {
        look("monostable") { val v = this["V(out)-2"]; val a = Span.crossings(x, v, 1).last(); val b = Span.crossings(x, v, -1).last(); near(1.1, b - a, 0.05) }
        fun knob(w: String) = { p: Part -> p.with("RV1", "wiper" to w) }
        for (w in listOf("0.2", "0.8")) look("pwm", change = knob(w)) { near(1121.0, hertz("V(out)-2", 2e-3), 40.0, "wiper $w") }
        look("pwm", change = knob("0.2")) { val a = span("V(out)", 3e-3).avg; look("pwm", change = knob("0.8")) { val b = span("V(out)", 3e-3).avg; if (b - a < 1.5) told += "pwm: turning right must make it brighter, $a and $b" } }
        look("tone") { near(986.0, hertz("V(out)-2", 1e-3), 40.0) }
        look("wien") { near(1590.0, hertz("V(out)", 0.03), 40.0); val s = span("V(out)", 0.03); near(3.5, s.max, 1.0, "size"); near(0.0, s.avg, 0.05) }
        look("functions") { near(500.0, hertz("V(square)", 20e-3), 10.0) }
        look("gate") { near(1 / (1e-2 * ln(0.54 / 0.36 * (1 - 0.36) / (1 - 0.54))), hertz("V(out)-2.5", 1e-2), 2.0) }
        done() }
    @Test fun logic() {
        look("xor") { for (t in listOf(1e-6, 3e-6, 5e-6, 7e-6, 9e-6)) near(if ((at("V(a)", t) > 2.5) != (at("V(b)", t) > 2.5)) 5.0 else 0.0, at("V(y)", t), 0.2, "at $t") }
        look("dlatch") { val on = Span.crossings(x, this["V(enable)-2.5"], -1); for (t in on) { val d = at("V(data)", t - 5e-8); near(d, at("V(q)", t + 5e-7), 0.3, "kept at $t") }; if (on.map { at("V(q)", it + 5e-7) > 2.5 }.toSet().size < 2) told += "dlatch keeps only one kind of bit" }
        look("divide") { val c = hertz("V(clk)-2.5"); near(c / 2, hertz("V(half)-2.5"), c / 50); near(c / 4, hertz("V(quarter)-2.5"), c / 50) }
        look("adder") { val s = listOf("s1", "s2", "s4", "s8", "s16").withIndex().sumOf { (i, n) -> if (at("V($n)", 5.0) > 2.5) 1 shl i else 0 }; near(9.0, s.toDouble(), 0.0) }
        look("chaser") { val c = Span.crossings(x, this["V(clk)-2.5"], 1); val beat = 1 / hertz("V(clk)-2.5", 0.15); near(0.095, beat, 0.01, "beat"); val a = Span.crossings(x, this["V(q0)-2"], -1).first(); val b = Span.crossings(x, this["V(q9)-2"], 1).first(); /* The first beat is longer: the capacitor starts empty. */ near(8 * beat + 0.0285, b - a, beat / 10, "from the first to the tenth") }
        look("digit") { near(1 / (0.693 * 67e3 * 10e-6), hertz("V(clk)-2.5", 0.6), 0.2) }
        done() }
    /** What the programs do is seen in the first moments; how they go on is a matter for the live tests. */
    @Test fun arduino() {
        look("traffic") { near(4.8, at("V(red)", 0.018), 0.4); near(0.0, at("V(yellow)", 0.018), 0.1); near(0.0, at("V(green)", 0.018), 0.1) }
        look("presses") { near(5.0, at("V(button)", 0.018), 0.2) }
        look("melody") { near(262.0, hertz("V(tone)-1", 2e-3), 6.0) }
        look("steer") { val v = this["V(arm)-2.5"]; val a = Span.crossings(x, v, 1); val b = Span.crossings(x, v, -1); near(1.5e-3, b.last() - a.last { it < b.last() }, 0.1e-3) }
        look("shift") { if (Span.crossings(x, this["V(clock)-2.5"], 1).size != 8) told += "shift: ${Span.crossings(x, this["V(clock)-2.5"], 1).size} clocks" }
        look("weather") { if (Span.crossings(x, this["V(bus)-2.5"], -1).size < 40) told += "weather: the sensor does not answer, ${Span.crossings(x, this["V(bus)-2.5"], -1).size}" }
        look("clock") { if (Span.crossings(x, this["V(scl)-2.5"], 1).size < 60) told += "clock: ${Span.crossings(x, this["V(scl)-2.5"], 1).size}" }
        look("rainbow") { if (Span.crossings(x, this["V(din)-2.5"], 1).size < 192) told += "rainbow: ${Span.crossings(x, this["V(din)-2.5"], 1).size}" }
        look("stepper") { if ((1..4).none { Span.crossings(x, this["V(in$it)-2.5"], 1).isNotEmpty() }) told += "stepper stands" }
        look("direction") { near(6.0, this["V(m1)-V(m2)"].let { v -> v.sorted()[v.size * 8 / 10] }, 1.5) }
        look("alarm") { near(0.0, at("V(lamp)", 0.055), 0.1, "quiet") }
        done() }
}
