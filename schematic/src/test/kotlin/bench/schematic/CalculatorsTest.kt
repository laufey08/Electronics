package bench.schematic

import kotlin.math.abs
import kotlin.test.*

class CalculatorsTest {
    private fun of(id: String, vararg v: Pair<String, String>) = Calculators.all.first { it.id == id }.solve(v.toMap()).getOrThrow()
    private fun near(want: Double, got: Double, part: Double = 0.01) = assertTrue(abs(got - want) <= abs(want) * part, "$got instead of $want")

    @Test fun `every calculator answers with its start values and says no in words`() { for (c in Calculators.all) { assertTrue(c.solve(emptyMap()).isSuccess, "${c.id}: ${c.solve(emptyMap()).exceptionOrNull()}"); assertTrue(c.formula.isNotBlank() && c.limits.isNotBlank())
        for (i in c.inputs.filter { it.choices.isEmpty() }) for (bad in listOf("", "abc", "0", "-3", "1e300", "1e-300")) c.solve(mapOf(i.key to bad)).exceptionOrNull()?.let { e -> assertTrue(e is Impossible && e.message!!.isNotBlank(), "${c.id} ${i.key}=$bad: $e") } }; assertEquals(Calculators.all.size, Calculators.all.map { it.id }.toSet().size) }
    /** Against numbers worked out or published elsewhere. */
    @Test fun `known answers`() {
        near(3.836, of("divider", "a" to "10k", "b" to "4.7k")[0].value, 0.001); near(300.0, of("led")[0].value); near(159.15, of("rc", "c" to "1u")[1].value); near(5033.0, of("rlc")[0].value); near(3.16, of("rlc")[1].value)
        near(7.18, of("astable")[0].value); near(1.1, of("monostable", "c" to "10u")[0].value, 0.002); near(833e-6, of("ripple")[0].value)
        // One ampere, 10 K, one ounce: 0.3 mm outside and 0.78 mm inside is what every IPC-2221 table says.
        near(0.30e-3, of("track")[0].value, 0.03); near(0.78e-3, of("track", "w" to "Inside")[0].value, 0.03)
        // 50 ohms on 1.6 mm FR-4 is a little under 3 mm wide.
        near(51.0, of("impedance")[0].value, 0.03); near(50.0, of("impedance", "w" to "1", "h" to "0.512", "t" to "1e-9", "e" to "4.4")[0].value, 0.03)
        near(2.5e-3, of("clearance")[0].value); near(1.5e-3 + 0.1 * 3.05e-3, of("clearance", "u" to "600", "w" to "Bare legs and pads")[0].value); near(78.55, of("heat")[1].value) }
    @Test fun rings() { fun said(r: String, t: String = "5 %") = of("rings", "r" to r, "t" to t)[0].text
        assertEquals("yellow, violet, red, gold", said("4.7k")); assertEquals("brown, black, brown, gold", said("100")); assertEquals("yellow, violet, black, brown, brown", said("4.7k", "1 %")); assertEquals("red, red, silver, gold", said("0.22")); assertEquals("brown, black, blue, gold", said("10meg")); assertEquals("orange, orange, black, gold", said("33"))
        assertTrue(Calculators.all.first { it.id == "rings" }.solve(mapOf("r" to "0.001")).isFailure) }
    @Test fun `shops sell E24`() { assertEquals(330.0, Calculators.sold(320.0)); assertEquals(330.0, Calculators.sold(301.0, true)); assertEquals(1000.0, Calculators.sold(980.0)); assertEquals(4700.0, Calculators.sold(4700.0, true)); assertEquals(100.0, Calculators.sold(93.0, true)) }
}
