package bench.board

import bench.library.PartLibrary
import bench.model.*
import kotlin.test.*

class PlaceTest {
    private val lib = PartLibrary.bundled()
    private fun bench(vararg parts: Triple<String, String, String?>, type: BoardType = BoardType.HALF) = Project("t", "Test", Circuit(parts.associate { (id, def, pkg) -> PartId(id) to Part(PartId(id), id, PartDefId(def), pkg = pkg) }), breadboard = BreadboardLayout(listOf(Board("b", type, 0, 0))))
    private fun Project.put(id: String, x: Float, z: Float, rot: Int = 0): Project { val s = Placer(this, lib).find(circuit.parts.getValue(PartId(id)), x, z, rot)!!; assertNull(s.why, id); return copy(breadboard = breadboard.copy(parts = breadboard.parts.filter { it.part.v != id } + s.part)) }
    private fun Project.spot(id: String, x: Float, z: Float, rot: Int = 0) = Placer(this, lib).find(circuit.parts.getValue(PartId(id)), x, z, rot)!!

    @Test fun `holes and cells are each other's opposite`() { for (t in BoardType.entries) { val b = Board("b", t, 7, -3, true); var n = 0; for (r in t.rows) for (c in 1..t.columns) { val h = Hole("b", r, c); if (b.strip(h) != null) { n++; assertEquals(h, b.hole(b.cell(h))) } }; assertEquals(listOf(170, 400, 830)[t.ordinal], n) } }

    @Test fun `a chip bridges the groove and its pins are numbered as on the real one`() {
        val p = bench(Triple("U1", "NE555", "DIP-8")).put("U1", 6.5f, 5.5f); val l = p.breadboard.parts[0].leads
        assertEquals(Hole("b", "e", 6), l["1"]); assertEquals(Hole("b", "e", 9), l["4"]); assertEquals(Hole("b", "f", 9), l["5"]); assertEquals(Hole("b", "f", 6), l["8"])
        assertEquals(8, p.breadboard.physicalNets(p.circuit, lib).nets.size, "no two pins may touch")
        assertNotNull(bench(Triple("U1", "NE555", "DIP-8")).spot("U1", 6.5f, 9f).warn, "beside the groove opposite pins share a strip")
    }

    @Test fun `a part turned any way can be put down and is drawn where its pins are`() {
        for (r in 0..3) { val p = bench(Triple("U1", "NE555", "DIP-8")).let { q -> if (r % 2 == 0) q.put("U1", 10f, 5.5f, r) else q.put("U1", 10f, 9f, r) }; val b = p.breadboard.parts[0]; val m = Placer(p, lib).pose(b); val legs = shapeOf(lib["NE555"], p.circuit.parts.getValue(PartId("U1"))).legs as Fixed; val bench = Bench(p.breadboard)
            legs.pins.forEachIndexed { i, c -> val want = bench.cell(b.leads.getValue("${i + 1}"))!!.mm(TOP); assertTrue((m.point(c.mm()) - want).length < 0.01f, "rot $r pin ${i + 1}") } }
    }

    @Test fun `nothing goes into a used hole or under a chip`() {
        val p = bench(Triple("U1", "NE555", "DIP-8"), Triple("R1", "resistor", null), Triple("R2", "resistor", null)).put("U1", 6.5f, 5.5f).put("R1", 15f, 9f)
        val a = p.breadboard.parts.last().leads.values.toSet(); val r2 = p.put("R2", 15f, 9f); assertTrue(r2.breadboard.parts.last().leads.values.none { it in a }, "it takes the nearest free place")
        assertNull(Placer(r2, lib).open(r2.breadboard.boards[0].cell(a.first()).x.toFloat(), 9f, 0.4f)); assertEquals("Every pin needs a hole of the breadboard", p.spot("R2", 80f, 60f).why)
    }

    @Test fun `leads bend to another hole, but only so far`() {
        val p = bench(Triple("R1", "resistor", null), Triple("U1", "NE555", null)).put("R1", 10f, 9f).put("U1", 20f, 5.5f); val b = p.breadboard.parts[0]; val pl = Placer(p, lib); val h = b.leads.getValue("2")
        assertTrue(pl.bend(b, "2", h.copy(col = h.col + 5)).ok); assertTrue(pl.bend(b, "2", b.leads.getValue("1").copy(row = "e", col = b.leads.getValue("1").col + 1)).ok); assertFalse(pl.bend(b, "2", h.copy(col = 30)).ok)
        assertFalse(pl.bend(b, "2", b.leads.getValue("1")).ok); assertNotNull(pl.bend(b, "2", b.leads.getValue("1").copy(row = "a")).warn); assertFalse(pl.bend(p.breadboard.parts[1], "2", h).ok)
    }

    @Test fun `big parts lie beside the board and wires reach their terminals`() {
        var p = bench(Triple("T1", "transformer", null), Triple("R1", "resistor", null)); assertNotNull(p.spot("T1", 10f, 5f).why); p = p.put("T1", 10f, 28f, 1).put("R1", 10f, 9f)
        val post = Hole("@T1", "1", 0); val e = Placer(p, lib).end(post)!!; assertEquals(post, Placer(p, lib).open(e.x / PITCH, e.z / PITCH))
        val r = p.breadboard.parts.last().leads.getValue("1"); p = p.copy(breadboard = p.breadboard.copy(jumpers = listOf(Jumper("w", post, r.copy(row = "a"), 1)))); val n = p.breadboard.physicalNets(p.circuit, lib)
        assertTrue(n.nets.values.any { it == setOf(PinRef(PartId("T1"), TerminalId("P1")), PinRef(PartId("R1"), TerminalId("1"))) }, "$n"); assertEquals(1, Scene(p, lib).wires().size)
        java.io.ByteArrayOutputStream().let { o -> ProjectFile.write(p, o); assertEquals(p.breadboard, ProjectFile.read(o.toByteArray().inputStream()).breadboard) }
    }

    @Test fun `boards join edge to edge and never overlap`() { val a = Board("a", BoardType.FULL, 0, 0); val n = snapBoard(Board("b", BoardType.FULL, 66, 1), listOf(a))!!; assertEquals(65 to 0, n.x to n.y); val f = snapBoard(Board("b", BoardType.HALF, 1, 20), listOf(a))!!; assertEquals(0 to 22, f.x to f.y); assertNull(snapBoard(Board("b", BoardType.HALF, 30, 9), listOf(a))) }

    /** One of everything, for looking at: `./gradlew :breadboard:test`, then tools/scene.sh. */
    @Test fun `a shelf with every package`() {
        val all = lib.parts.values.flatMap { d -> d.packages.map { it.id }.ifEmpty { listOf("") }.map { d to it } }.distinctBy { it.second }.sortedBy { it.second }
        var p = Project("s", "Shelf", breadboard = BreadboardLayout(List(12) { Board("b$it", BoardType.FULL, 0, it * 22) })); var free = -12f; var x = 3f; var row = 0
        for ((d, k) in all) { val id = PartId("p" + p.circuit.parts.size); val part = Part(id, d.prefix + p.circuit.parts.size, d.id, pkg = k.ifEmpty { null }); p = p.copy(circuit = p.circuit.copy(parts = p.circuit.parts + (id to part))); val s = shapeOf(d, part)
            if (s.legs is Free) { val b = Placer(p, lib).find(part, 80f, free + s.size.z / PITCH / 2, 0)!!; assertNull(b.why, d.id.v); free += s.size.z / PITCH + 4; p = p.copy(breadboard = p.breadboard.copy(parts = p.breadboard.parts + b.part)); continue }
            var spot: Spot? = null
            while (spot == null || !spot.ok) { val w = s.size.x / PITCH; if (x + w > 61) { x = 3f; row++ }; assertTrue(row < 12, "$k does not fit anywhere"); spot = Placer(p, lib).find(part, x + w / 2, row * 22 + (if (s.legs is Fixed && s.legs.pins.any { it.z < -2 }) 5.5f else 9f), 0, 1); x += if (spot!!.ok) w + 1.5f else 1f }
            p = p.copy(breadboard = p.breadboard.copy(parts = p.breadboard.parts + spot.part)) }
        assertEquals(all.size, p.breadboard.parts.size); val live = mapOf("light" to 3f, "R" to 2f, "G" to 0.4f, "B" to 0f)
        for (r in 0..row) for (h in 0..1) Dump.write("shelf$r$h", Scene(p.copy(breadboard = p.breadboard.copy(boards = p.breadboard.boards.filter { it.id == "b$r" }, parts = p.breadboard.parts.filter { b -> b.leads.values.first().board == "b$r" })), lib).let { it.boards() + it.parts { live } }, V3(40f + h * 80, 75f, r * 22 * PITCH + 75f), V3(40f + h * 80, 8f, r * 22 * PITCH + 14f))
        Dump.write("table", Scene(p.copy(breadboard = p.breadboard.copy(boards = emptyList(), parts = p.breadboard.parts.filter { b -> b.leads.values.first().board.startsWith("@") })), lib).parts(), V3(205f, 190f, 200f), V3(205f, 0f, free * PITCH / 2 - 10))
    }
}
