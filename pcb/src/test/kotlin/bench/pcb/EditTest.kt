package bench.pcb

import bench.library.PartLibrary
import bench.model.*
import bench.schematic.Examples
import kotlin.math.*
import kotlin.test.*

class EditTest {
    private val lib = PartLibrary.bundled(); private val edit = BoardEdit(lib)
    private val done by lazy { val p = Examples.all.first { it.id == "mic" }.build(lib).withNets(lib); autoroute(edit.frame(Arrange(p, lib).place(), mm(8.0)), lib).first }
    private fun part(p: Project, r: String) = p.circuit.parts.values.first { it.refDes == r }.id
    private fun kinds(p: Project) = BoardView(p, lib).filled().faults().filter { it.kind.stops }.map { it.kind }.distinct()

    @Test fun `tracks follow a part that is moved, turned or flipped`() { val r = part(done, "R6"); assertEquals(emptyList(), kinds(done)); for (q in listOf(edit.move(done, setOf(r), Nm(mm(0.5), mm(-1.0))), edit.turn(done, setOf(r), 180), edit.flip(done, setOf(r)))) { assertNotEquals(done.pcb.tracks, q.pcb.tracks); assertEquals(emptyList(), BoardView(q, lib).guides) }
        val all = done.circuit.parts.keys; val q = edit.move(done, all, Nm(mm(1.0), 0)); assertEquals(done.pcb.tracks.map { t -> t.points.map { it + Nm(mm(1.0), 0) } }, q.pcb.tracks.map { it.points }); assertEquals(done, edit.move(edit.lock(done, all, true), all, Nm(5, 5)).let { edit.lock(it, all, false) }) }
    @Test fun `every rule finds what breaks it`() { val v = BoardView(done, lib); val t = done.pcb.tracks[0]; val a = v.pads.first { it.net != null }; val b = v.pads.first { it.net != null && it.net != a.net }; fun has(k: Fault.Kind, q: Project) = assertContains(BoardView(q, lib).filled().faults().map { it.kind }, k)
        has(Fault.Kind.SHORT, edit.track(done, null, Layer.BACK, mm(0.3), listOf(a.blob.middle(), b.blob.middle()))); has(Fault.Kind.OPEN, edit.drop(done, setOf(t.id))); has(Fault.Kind.WIDTH, edit.width(done, setOf(t.id), mm(0.1))); has(Fault.Kind.GAP, edit.rules(done, mapOf("gap" to mm(0.8)))); has(Fault.Kind.OUTLINE, edit.outline(done, emptyList()))
        val o = done.pcb.outline; val l = o.minOf { it.x }; val y = o.minOf { it.y }; has(Fault.Kind.EDGE, edit.track(done, null, Layer.FRONT, mm(0.3), listOf(Nm(l + mm(0.3), y + mm(4.0)), Nm(l + mm(0.3), y + mm(6.0))))); has(Fault.Kind.HOLE, edit.via(edit.via(done, null, Nm(l + mm(3.0), y + mm(3.0))), null, Nm(l + mm(3.5), y + mm(3.0)))); has(Fault.Kind.HOLE, edit.via(done, null, Nm(l + mm(3.0), y + mm(3.0)), mm(0.4), mm(0.5)))
        val r1 = done.pcb.parts.first { it.part == part(done, "R1") }; has(Fault.Kind.OVERLAP, edit.put(done, done.pcb.parts.first { it.part == part(done, "R2") }.copy(at = r1.at))); has(Fault.Kind.MISSING, edit.lift(done, setOf(r1.part))); has(Fault.Kind.OUTLINE, edit.outline(done, listOf(Nm(0, 0), Nm(mm(9.0), mm(9.0)), Nm(mm(9.0), 0), Nm(0, mm(9.0)))))
        val small = done.copy(circuit = done.circuit.copy(parts = done.circuit.parts.mapValues { (_, x) -> if (x.refDes == "R1") x.copy(pkg = "0805") else x })); has(Fault.Kind.SIDE, edit.layers(small, 1))
        val f = BoardView(edit.lift(done, setOf(r1.part)), lib).faults().first { it.kind == Fault.Kind.MISSING }; val e = edit.excuse(done, f.key, "Left empty on purpose"); assertEquals(emptyList(), listOf(f).open(e.pcb)); assertEquals(1, listOf(f).open(edit.excuse(e, f.key, " ").pcb).size) }
    @Test fun `a copper area keeps its distance and holds its pads by spokes`() { val o = done.pcb.outline; val gnd = done.circuit.nets.keys.first { it.v.endsWith("/0") }; val q = edit.pour(edit.unroute(done, setOf(gnd)), gnd, Layer.BACK, o); val v = BoardView(q, lib).filled(); assertEquals(emptyList(), kinds(q)); val fill = v.fills.single().pieces; val r = v.rules
        for (c in v.copper) if (c.net != gnd && c.layers and Layer.BACK.bit != 0) assertTrue(fill.none { it.touches(c.blob.grow(r.gap - 5000)) }, c.name)
        // Around a ground pad there is copper on four sides only, so less than half of its rim is joined.
        for (c in v.pads.filter { it.net == gnd }) { val m = c.blob.middle(); val e = c.pad!!.w / 2 + r.gap / 2; val hit = (0 until 72).count { i -> val a = i * PI / 36 + 0.01; val p = Nm(m.x + (e * cos(a)).roundToLong(), m.y + (e * sin(a)).roundToLong()); fill.any { it.outline.holds(p) && it.holes.none { h -> h.holds(p) } } }; assertTrue(hit in 5..36, "${c.name}: $hit of 72") } }
    @Test fun `supply voltages that can kill are pointed out`() { fun warned(v: String): Boolean { val p = done.copy(circuit = done.circuit.copy(parts = done.circuit.parts.mapValues { (_, x) -> if (x.refDes == "V1") x.copy(values = x.values + ("value" to v)) else x })); return BoardView(p, lib).faults().any { "kill" in it.say } }; assertFalse(warned("12")); assertFalse(warned("SINE(0 5 1k)")); assertTrue(warned("SINE(0 325 50)")); assertTrue(warned("230")) }
    @Test fun `a board edge comes from a drawing`() { fun dxf(vararg e: String) = "0\nSECTION\n2\nHEADER\n9\n\$INSUNITS\n70\n4\n0\nENDSEC\n0\nSECTION\n2\nENTITIES\n" + e.joinToString("") { it.trim().replace(' ', '\n') + "\n" } + "0\nENDSEC\n0\nEOF\n"
        val d = readDxf(dxf("0 LINE 10 0 20 0 11 40 21 0", "0 LINE 10 40 20 30 11 40 21 0", "0 ARC 10 20 20 30 40 20 50 0 51 180", "0 LINE 10 0 20 0 11 0 21 30", "0 CIRCLE 10 5 20 5 40 1.6", "0 TEXT 1 hello")); assertEquals(40 * 30 + PI * 200, abs(polygon(d.outline).turn()) / MM / MM, 2.0); assertEquals(listOf(Nm(mm(5.0), -mm(5.0)) to mm(3.2)), d.holes); assertEquals("TEXT", d.note)
        val b = readDxf(dxf("0 LWPOLYLINE 90 4 70 1 10 0 20 0 10 10 20 0 42 1 10 10 20 10 10 0 20 10")); assertEquals(100 + PI * 12.5, abs(polygon(b.outline).turn()) / MM / MM, 0.3); assertFailsWith<IllegalArgumentException> { readDxf("hello") }; assertFailsWith<IllegalArgumentException> { readDxf(dxf("0 LINE 10 0 20 0 11 40 21 0")) } }
    @Test fun `damaged drawings are refused with words`() { val good = "0\nSECTION\n2\nENTITIES\n0\nLWPOLYLINE\n90\n4\n70\n1\n10\n0\n20\n0\n10\n10\n20\n0\n42\n1\n10\n10\n20\n10\n10\n0\n20\n10\n0\nARC\n10\n20\n20\n30\n40\n20\n50\n0\n51\n180\n0\nCIRCLE\n10\n5\n20\n5\n40\n1.6\n0\nENDSEC\n0\nEOF\n".split("\n"); val r = kotlin.random.Random(3)
        repeat(3000) { n -> val l = good.toMutableList(); repeat(1 + r.nextInt(3)) { val i = r.nextInt(l.size); when (r.nextInt(4)) { 0 -> l.removeAt(i); 1 -> l[i] = listOf("NaN", "1e300", "-1e18", "", "x", "Infinity", "99999999999").random(r); 2 -> l.add(i, l[r.nextInt(l.size)]); else -> l[i] = l[r.nextInt(l.size)] } }; val text = l.joinToString("\n")
            val t = System.nanoTime(); try { readDxf(text) } catch (e: IllegalArgumentException) { assertNotNull(e.message, text) } ; assertTrue(System.nanoTime() - t < 2e9, "too slow, round $n:\n$text") } }
    @Test fun `track current as in the published charts`() { assertEquals(0.95, trackAmps(mm(0.3)), 0.15); assertEquals(1.0, trackOhms(mm(0.25), mm(508.0).toDouble()), 0.05) }
}
