package bench.schematic

import bench.library.PartLibrary
import bench.model.*
import kotlin.math.*
import kotlin.test.*

class ExplainTest {
    private val lib = PartLibrary.bundled(); private val explain = Explain(lib)
    /** In every example: what is recognised, and how far the hand sum lies from the simulation. */
    @Test fun `hand sums agree with the simulation in every example`() { val told = ArrayList<String>(); val seen = StringBuilder(); var checks = 0
        for (e in Examples.all) for (i in explain.ideas(e.build(lib))) { seen.append("${e.id}: ${i.title} [${i.equation}]\n"); if (i.why.isBlank()) told += "${e.id}: ${i.title} explains nothing"
            for (s in i.sums) { val c = s.check?.let { explain.check(s, Sim.sim) }; seen.append("    ${s.label} = ${Units.format(s.value, s.unit)}  (${s.sum})  ${c?.fold({ "simulated ${Units.format(it.simulated, s.unit)}, ${it.error?.let { v -> "%.1f".format(v) }} %" }, { "NOT: ${it.message}" }) ?: ""}\n")
                if (c != null) { checks++; val far = c.getOrNull()?.error?.let(::abs) ?: 1e9; val allowed = if ("at most" in s.label) 45.0 else if ("Gain, size" == s.label && "emitter" in i.title) 20.0 else 8.0; if (far > allowed) told += "${e.id}: ${i.title}, ${s.label}: ${s.value} by hand, ${c.getOrNull()?.simulated ?: c.exceptionOrNull()}" } } }
        java.io.File("build/explain.txt").writeText(seen.toString()); assertTrue(told.isEmpty(), told.joinToString("\n")); assertTrue(checks >= 35, "only $checks sums could be compared") }
    private fun titles(id: String) = explain.ideas(Examples.all.first { it.id == id }.build(lib)).map { it.title.substringBefore(":") }
    @Test fun `known blocks are found`() { for ((id, t) in listOf("divider" to "Voltage divider", "led" to "LED and its resistor", "rc" to "Low-pass filter", "charge" to "Slow charge", "highpass" to "High-pass filter", "rlc" to "Resonance", "blink" to "555 as an oscillator", "monostable" to "555 as a timer", "bridge" to "Bridge rectifier", "psu" to "Voltage regulator", "lm317" to "Adjustable regulator", "zener" to "Zener regulator", "inverting" to "Inverting amplifier", "noninverting" to "Non-inverting amplifier", "summing" to "Adder", "integrator" to "Integrator", "schmitt" to "Switch with two thresholds", "ce" to "Common-emitter amplifier", "mirror" to "Current mirror", "relay" to "Diode that catches the kick", "follower" to "Emitter follower", "motor" to "MOSFET as a switch", "nightlight" to "Sensor turned into a voltage")) assertTrue(t in titles(id), "$id has ${titles(id)}, not $t") }
    @Test fun `nothing is claimed about the active filter's inner parts`() = assertTrue(titles("filter").none { "pass" in it }, "${titles("filter")}")
    @Test fun `every part of the library has something to say, and an empty sheet has nothing`() { assertTrue(explain.ideas(Project("x", "x")).isEmpty()); var mute = 0
        for (d in lib.parts.values) { val (p, id) = Editor(lib).place(Project("x", "x"), d.id, Placement(Pt(0, 0))); val a = explain.about(p, setOf(id)); if (a.isEmpty()) mute++ }; assertTrue(mute == 0, "$mute parts have no words") }
}
