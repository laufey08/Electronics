package bench.board

import bench.library.PartLibrary
import bench.model.*
import kotlin.math.abs
import kotlin.test.*

class ShapeTest {
    private val lib = PartLibrary.bundled()
    private fun all() = lib.parts.values.flatMap { d -> (d.packages.map { it.id }.ifEmpty { listOf(null) }).map { d to Part(PartId("x"), "X1", d.id, pkg = it) } }

    @Test fun `every part of the library has a body with one leg for every pad`() {
        for ((d, p) in all()) { val pads = d.physical(p).pads.size
            when (val l = shapeOf(d, p).legs) { is Fixed -> { assertEquals(pads, l.pins.size, "${d.id.v} ${p.pkg}"); assertEquals(pads, l.pins.toSet().size, "${d.id.v}: two pins in one hole"); assertEquals(Cell(0, 0), l.pins[0].takeIf { p.pkg !in setOf("RELAY-SRD", "RELAY-SRD-A") } ?: Cell(0, 0)) }; is Bent -> assertEquals(2, pads, d.id.v); is Free -> assertEquals(pads, l.posts.size, d.id.v) } }
    }

    @Test fun `every surface faces outwards and every mesh is of a sane size`() {
        val seen = HashSet<String>(); var corners = 0; val wrong = ArrayList<String>()
        for ((d, p) in all()) { val s = shapeOf(d, p); val spans = (s.legs as? Bent)?.let { listOf(1, it.span, it.max) } ?: listOf(0)
            for (span in spans) for (piece in s.draw(Look(p, d, span * PITCH))) if (seen.add(piece.key)) { val m = Mesher().apply(piece.build).build(); corners = maxOf(corners, m.corners)
                assertTrue(m.indices.isNotEmpty() && m.positions.all { it.isFinite() } && m.normals.all { it.isFinite() }, piece.key); assertTrue(m.corners < 60_000, "${piece.key} has ${m.corners} corners")
                fun v(a: FloatArray, i: Int) = V3(a[i * 3], a[i * 3 + 1], a[i * 3 + 2])
                var bad = 0
                for (t in m.indices.indices step 3) { val (a, b, c) = List(3) { m.indices[t + it] }; val n = (v(m.positions, b) - v(m.positions, a)) cross (v(m.positions, c) - v(m.positions, a)); if (n.length > 1e-5f && (n.unit() dot v(m.normals, a).let { it + v(m.normals, b) + v(m.normals, c) }.unit()) < 0.2f) bad++ }
                if (bad > 0) wrong += "${piece.key} $bad" } }
        assertEquals(emptyList(), wrong, "faces inside out")
        println("${seen.size} meshes, the largest has $corners corners")
    }

    @Test fun `parts that show something, seen running`() { val out = ArrayList<Drawn>(); fun put(id: String, x: Float, z: Float, live: Map<String, Float>) { val d = lib.find(PartDefId(id))!!; val p = Part(PartId(id), "X1", d.id); val s = shapeOf(d, p); val lift = if (s.legs is Free) 0f else 3f; out += Drawn(Thing.OfPart(p.id), s.draw(Look(p, d, 0f, live)).map { it.moved(M4.move(x - s.centre.x, lift, z - s.centre.z)) }) }
        fun digit(q: String, on: String) = on.associate { "$q$it" to 1f }
        put("seg7_1_cc", -78f, -30f, digit("", "abged") + ("dp" to 1f)); put("seg7_1_ca_green", -60f, -30f, digit("", "acdfg")); put("seg7_2_cc", -35f, -30f, digit("1", "bcfg") + digit("2", "abc")); put("seg7_4_cc", 10f, -30f, digit("1", "bc") + digit("2", "abdeg") + ("2dp" to 1f) + digit("3", "abcdg") + digit("4", "abcdefg")); put("seg7_1_cc_blue", 48f, -30f, digit("", "abcdef")); put("bargraph_green", 72f, -30f, (1..6).associate { "$it" to 1f })
        put("matrix_8x8_cc", -75f, 0f, (1..8).flatMap { r -> (1..8).filter { c -> (r + c) % 3 == 0 }.map { "$r$it" to 1f } }.toMap()); put("lamp", -50f, 0f, mapOf("light" to 0.9f)); put("motor_dc", -15f, 0f, mapOf("turn" to 0.6f)); put("fan_dc", 32f, 0f, mapOf("turn" to 0.3f)); put("speaker", 74f, 2f, emptyMap())
        put("buzzer_active", -78f, 27f, emptyMap()); put("buzzer_passive", -60f, 27f, emptyMap()); put("piezo", -35f, 27f, emptyMap()); put("relay", -5f, 32f, emptyMap()); put("relay_spst_12v", 20f, 32f, emptyMap()); put("relay_dpdt", 45f, 34f, emptyMap())
        assertTrue(out.all { d -> d.pieces.isNotEmpty() }); Dump.write("shown", listOf(Drawn(Thing.OfBoard("table"), listOf(table(0xE9EFED)))) + out, V3(0f, 150f, 130f), V3(0f, 0f, 2f)) }

    @Test fun `normals survive the trip through the renderer's form`() {
        val m = Mesher().apply { cylinder(3f, 0f, 5f, 0.5f) }.build(); val q = m.tangents()
        for (i in 0 until m.corners) { val (x, y, z, w) = List(4) { q[i * 4 + it] }; val n = V3(2 * (x * z + w * y), 2 * (y * z - w * x), 1 - 2 * (x * x + y * y)); assertTrue((n - V3(m.normals[i * 3], m.normals[i * 3 + 1], m.normals[i * 3 + 2])).length < 0.01f, "corner $i") }
    }

    @Test fun `resistor rings and capacitor codes`() {
        fun c(vararg i: Int) = i.map { codes[it] }
        assertEquals(c(4, 7, 2) + GOLD, rings(4700.0, null)); assertEquals(c(1, 0, 0, 2, 1), rings(10_000.0, 0.01)); assertEquals(c(2, 2) + GOLD + GOLD, rings(2.2, 0.05)); assertEquals(c(1, 0, 5) + GOLD, rings(999_999.0, null))
        assertEquals("104", capCode(100e-9)); assertEquals("22", capCode(22e-12)); assertEquals("103", capCode(9.99e-9 + 0.01e-9)); assertEquals("471", capCode(470e-12))
    }

    @Test fun `a move and a turn can be undone`() { val m = M4.move(3f, 4f, 5f) * M4.turnY(1f) * M4.turnX(0.4f); val p = V3(1f, 2f, 3f); assertTrue((m.back().point(m.point(p)) - p).length < 1e-4f); assertTrue(abs(M4.turnY(PI_F / 2).point(V3(1f, 0f, 0f)).z - 1) < 1e-5f, "clockwise from above") }

    @Test fun `microcontroller boards have bodies of their own, and old projects are refitted to them`() { val lib = bench.library.PartLibrary.bundled(); val ed = BoardEditor(lib); var p = ed.addBoard(Project("m", "m"), BoardType.FULL); val ids = ArrayList<PartId>()
        fun shape(k: String) = lib.find(PartDefId(k))!!.let { shapeOf(it, Part(PartId("x"), "U1", it.id)) }
        assertEquals(32, (shape("arduino_uno").legs as Free).posts.size); assertTrue(shape("arduino_uno").size.x > 68); assertEquals(86, (shape("arduino_mega").legs as Free).posts.size); assertEquals(6, (shape("arduino_nano").legs as Fixed).pins.maxOf { -it.z }); assertEquals(5, (shape("A4988").legs as Fixed).pins.maxOf { -it.z }); assertEquals(3, (shape("ATmega328P").legs as Fixed).pins.maxOf { -it.z }, "0.3 inch wide")
        for ((k, x) in listOf("arduino_uno" to 0f, "arduino_nano" to 12f, "ATmega328P" to 34f, "ATtiny85" to 46f, "A4988" to 54f)) { val (q, id) = ed.newPart(p, PartDefId(k)); ids += id; val part = q.circuit.parts.getValue(id); val pl = Placer(q, lib); val s = if (x == 0f) pl.table(part)!! else pl.find(part, x, if (k == "arduino_nano" || k == "A4988") 5.5f else 5.5f, 0, 3)!!; assertNull(s.why, k); p = ed.place(q, s) }
        val uno = p.breadboard.parts[0]; val nano = p.breadboard.parts[1]; val b = p.breadboard.boards[0].id
        p = ed.wire(p, uno.leads.getValue("20"), Hole(b, "a", nano.leads.values.first().col + 3), 3)!!; p = ed.wire(p, uno.leads.getValue("5"), Hole(b, "T+", 12), 1)!!; p = ed.wire(p, uno.leads.getValue("6"), Hole(b, "T-", 14), 0)!!
        assertEquals(p, ed.refit(p), "what fits stays"); assertEquals(emptyList(), Obstacles(p, lib).merged())
        val w = Orbit(w = 1200f, h = 750f, pitch = 0.95f); val (lo, hi) = Scene(p, lib).extent(); val c = w.fit(lo, hi); Dump.write("modules", listOf(Drawn(Thing.OfBoard("table"), listOf(table(0xE9EFED)))) + Scene(p, lib).all(), c.eye, c.at); Dump.write("uno", listOf(Drawn(Thing.OfBoard("table"), listOf(table(0xE9EFED)))) + Scene(p, lib).all(), V3(uno.x * PITCH + 20, 80f, uno.y * PITCH + 75), V3(uno.x * PITCH, 5f, uno.y * PITCH)); val n = Placer(p, lib).where(nano); Dump.write("nano", Scene(p, lib).all(), V3(n.x * PITCH + 20, 62f, n.z * PITCH + 50), V3(n.x * PITCH + 14, 9f, n.z * PITCH))
        var q = Project("g", "g"); for ((k, x) in listOf("arduino_mega" to 0f, "arduino_uno" to 50f)) { val (r, id) = ed.newPart(q, PartDefId(k)); q = ed.place(r, Placer(r, lib).table(r.circuit.parts.getValue(id))!!) }; val s = Scene(q, lib).extent().let { (a, b) -> w.fit(a, b) }; Dump.write("mega", listOf(Drawn(Thing.OfBoard("table"), listOf(table(0xE9EFED)))) + Scene(q, lib).all(), s.eye, s.at)
        // As 0.2.1 kept them: the big board plugged in like a chip.
        val old = p.copy(breadboard = p.breadboard.copy(parts = listOf(uno.copy(leads = uno.leads.keys.zip(dipPins(32, 3).map { c2 -> Bench(p.breadboard).hole(c2 + Cell(40, 7))!! }).toMap(), x = 0, y = 0)), jumpers = emptyList())); val new = ed.refit(old); assertTrue(new.breadboard.parts[0].leads.values.all { it.board.startsWith(ON_TABLE) }); assertTrue(Placer(new, lib).fits(new.breadboard.parts[0])) }
}
