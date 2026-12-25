package bench.board

import bench.library.PartLibrary
import bench.model.*
import bench.schematic.*
import kotlin.test.*

class SweptTest {
    private val lib = PartLibrary.bundled()
    private fun of(id: String, vararg v: Pair<String, String>): List<Swept> { val d = lib.find(PartDefId(id))!!; val p = Part(PartId("x"), "X1", d.id, values = mapOf(*v)); return swept(d, p, dialOf(d, p)?.key ?: "state") }
    @Test fun `one side of a potentiometer grows as the other shrinks`() { val s = of("potentiometer", "value" to "10k", "wiper" to "0.3"); assertEquals(listOf("1–W", "W–2"), s.map { it.pins }); assertEquals(listOf(3000.0, 7000.0), s.map { Math.round(it.value).toDouble() }); assertEquals(listOf(1, -1), s.map { it.rises })
        val log = of("potentiometer", "value" to "10k", "taper" to "log"); assertEquals(1000.0, log[0].value, 1.0); assertEquals(listOf(1, -1), of("potentiometer", "wiper" to "1").map { it.rises }) }
    @Test fun `sensors go the way they go in reality`() { assertEquals(-1, of("ldr").single().rises); assertEquals(-1, of("ntc").single().rises); assertEquals(1, of("ptc").single().rises); assertEquals("A", of("photodiode").single().unit); assertEquals(1, of("phototransistor").single().rises); assertEquals("F", of("capacitor_trimmer").single().unit) }
    @Test fun `every part with a knob says what it does`() { val silent = lib.parts.values.filter { d -> d.spice!!.lines.none { "*!part" in it } && dialOf(d, Part(PartId("x"), "X1", d.id))?.key in setOf("wiper", "lux", "t") }.filter { of(it.id.v).isEmpty() }.map { it.id.v }; assertEquals(emptyList(), silent) }
    @Test fun `switches are open or closed`() { for (d in lib.parts.values.filter { x -> x.category == "Switches" && x.spice!!.lines.none { "*!part" in it } && x.fields.none { it.dial.isNotEmpty() } && x.fields.any { it.key == "state" } }) { val c = d.fields.first { it.key == "state" }.choices; val all = c.map { of(d.id.v, "state" to it).map { s -> s.say } }; println("${d.id.v} $all"); assertTrue(all.distinct().size > 1 && all.flatten().all { it == "open" || it == "closed" }, d.id.v) } }
}
