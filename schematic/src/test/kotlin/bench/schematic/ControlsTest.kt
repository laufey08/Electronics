package bench.schematic

import bench.library.PartLibrary
import bench.model.*
import kotlin.test.*

/** Parts with something to turn, slide or press. */
class ControlsTest {
    private val lib = PartLibrary.bundled(); private val ed = Editor(lib); private val draw = SchematicDrawing(lib)
    private fun one(def: String, rot: Int = 0): Pair<Project, Part> { val (p, id) = ed.place(Project("t", "t"), PartDefId(def), Placement(Pt(10, 10), rot), Sheet.ROOT); return p to p.circuit.parts.getValue(id) }
    private class Lines : Pen { val drawn = ArrayList<List<Double>>(); val words = ArrayList<String>()
        override fun line(pts: DoubleArray, ink: Ink, width: Double, fill: Boolean) { drawn += pts.toList() }
        override fun circle(x: Double, y: Double, r: Double, ink: Ink, width: Double, fill: Boolean) { }
        override fun arc(x: Double, y: Double, r: Double, start: Double, sweep: Double, ink: Ink, width: Double) { }
        override fun text(x: Double, y: Double, s: String, ink: Ink, size: Double, anchor: Int, over: Boolean) { words += s } }

    @Test fun `every part with a moving piece has a control`() {
        for (id in listOf("potentiometer", "rheostat", "trimmer", "trimmer_multiturn", "capacitor_trimmer", "ldr", "ntc", "ptc", "photodiode", "BPW34", "phototransistor")) { val (p, part) = one(id); assertNotNull(dialOf(lib.of(p.circuit, part), part), id) }
        for (id in listOf("switch", "pushbutton", "switch_spdt")) { val (p, part) = one(id); assertNotNull(leverOf(lib.of(p.circuit, part), part), id) }
        for (d in lib.parts.values) { val part = Part(PartId("x"), "X1", d.id); if (d.fields.any { it.key == "wiper" || it.key == "lux" }) assertNotNull(dialOf(d, part), d.id.v); if (d.fields.any { it.key == "state" }) assertNotNull(leverOf(d, part), d.id.v) }
        val (p, r) = one("resistor"); assertNull(dialOf(lib.of(p.circuit, r), r)); assertNull(leverOf(lib.of(p.circuit, r), r)) }
    @Test fun `a dial covers its whole range and comes back to the same place`() { for (id in listOf("potentiometer", "ldr", "ntc")) { val (p, part) = one(id); val d = dialOf(lib.of(p.circuit, part), part)!!
        assertEquals(d.min, Units.parse(d.text(0.0))!!.value, 1e-9 + Math.abs(d.min) * 1e-6, id); assertEquals(d.max, Units.parse(d.text(1.0))!!.value, d.max * 1e-6, id); assertEquals(0.0, d.turn(d.text(-3.0))); assertEquals(1.0, d.turn(d.text(7.0)))
        for (i in 0..100) assertEquals(i / 100.0, d.turn(d.text(i / 100.0))!!, 0.011, "$id $i") }
        val (p, pot) = one("potentiometer"); assertEquals("0.37", dialOf(lib.of(p.circuit, pot), pot)!!.text(0.37)) }
    @Test fun `a position given by a formula is left alone`() { val (p, pot) = one("potentiometer"); assertNull(dialOf(lib.of(p.circuit, pot), pot.copy(values = mapOf("wiper" to "{x}")))) }
    @Test fun `the knob is found where it is drawn, whichever way the part lies`() { for (id in listOf("potentiometer", "ldr", "photodiode", "capacitor_trimmer")) for (rot in 0..3) for (mirror in listOf(false, true)) { var (p, part) = one(id, rot); if (mirror) p = ed.mirror(p, setOf(Item.Sym(part.id, 0)), Sheet.ROOT)
        val k = draw.knobs(p, Sheet.ROOT).single(); assertEquals(part.id, draw.knobAt(p, Sheet.ROOT, k.x, k.y, 1.0)?.part?.id); assertNull(draw.knobAt(p, Sheet.ROOT, k.x + 9, k.y + 9, 1.0))
        // It must not sit on the part itself or on a pin, or the part could not be moved and wired.
        for ((_, at) in pinPositions(p.circuit, p.schematic, lib, Sheet.ROOT)) assertTrue(Math.hypot(at.x - k.x, at.y - k.y) > SchematicDrawing.KNOB + 0.3, "$id $rot $mirror"); assertTrue(Math.hypot(k.x - 10, k.y - 10) > SchematicDrawing.KNOB + 0.5) } }
    @Test fun `a switch is drawn the way it stands`() { for (id in listOf("switch", "pushbutton", "switch_spdt")) { var (p, part) = one(id); fun lines(q: Project) = Lines().also { draw.draw(q, Sheet.ROOT, it) }.drawn
        val f = leverOf(lib.of(p.circuit, part), part)!!; val before = lines(p)
        val q = ed.setValue(p, part.id, f.key, f.next(part)); assertNotEquals(before, lines(q), id); assertEquals(before.size, lines(q).size); assertEquals(before, lines(ed.setValue(q, part.id, f.key, f.next(q.circuit.parts.getValue(part.id)))), id) } }
    @Test fun `a curved plate does not make the body larger`() { val (p, _) = one("capacitor_electrolytic"); val s = p.schematic.symbols.single(); val b = draw.body(p, s); assertEquals(0.78, b.y1 - s.place.at.y, 0.05); assertEquals(-1.7, b.y0 - s.place.at.y, 0.05); assertEquals(2.6, b.w, 0.05) }
    @Test fun `knobs appear only where they can be turned`() { val (p, _) = one("potentiometer"); assertFalse("50 %" in Lines().also { draw.draw(p, Sheet.ROOT, it) }.words); assertTrue("50 %" in Lines().also { draw.draw(p, Sheet.ROOT, it, controls = true) }.words) }
    @Test fun `a typed position is exact and in the unit that is shown`() { val d = Dial("wiper", 0.0, 1.0, 0.01, unit = "%", scale = 100.0) { "$it" }; assertEquals("0.333", d.typed(33.3)); assertEquals(0.0..100.0, d.range); assertEquals("25", Dial("t", -40.0, 125.0, 1.0, unit = "°C") { "$it" }.typed(25.0)) }
    @Test fun `several knobs and switches on one part are found one by one`() { val (p, joy) = one("joystick"); val d = lib.of(p.circuit, joy); assertEquals(listOf("x", "y"), dialsOf(d, joy).map { it.key }); assertEquals("-100", dialsOf(d, joy)[0].text(0.0)); assertEquals("50", dialsOf(d, joy)[1].text(0.75))
        val k = draw.knobs(p, Sheet.ROOT); assertEquals(listOf("x", "y"), k.map { it.dial.key }); for (a in k) assertEquals(a.dial.key, draw.knobAt(p, Sheet.ROOT, a.x, a.y, 1.0)?.dial?.key)
        val (q, dip) = one("dip_4"); val l = leversOf(lib.of(q.circuit, dip), dip); assertEquals(listOf("s1", "s2", "s3", "s4"), l.map { it.key }); assertEquals("on", l[2].next(dip)); val r = ed.setValue(q, dip.id, l[2].key, l[2].next(dip)); assertEquals(mapOf("s1" to 0, "s2" to 0, "s3" to 1, "s4" to 0), positions(lib.of(r.circuit, dip), r.circuit.parts.getValue(dip.id)))
        fun lines(x: Project) = Lines().also { draw.draw(x, Sheet.ROOT, it) }.drawn
            assertNotEquals(lines(q), lines(r)) }
}
