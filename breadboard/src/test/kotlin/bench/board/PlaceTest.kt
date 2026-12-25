package bench.board

import bench.library.PartLibrary
import bench.model.*
import kotlin.test.*

class PlaceTest {
    private val lib = PartLibrary.bundled()
    private fun bench(vararg parts: Triple<String, String, String?>, type: BoardType = BoardType.HALF) = Project("t", "Test", Circuit(parts.associate { (id, def, pkg) -> PartId(id) to Part(PartId(id), id, PartDefId(def), pkg = pkg) }), breadboard = BreadboardLayout(listOf(Board("b", type, 0, 0))))
    private fun Project.put(id: String, x: Float, z: Float, rot: Int = 0): Project { val s = Placer(this, lib).find(circuit.parts.getValue(PartId(id)), x, z, rot)!!; assertNull(s.why, id); return copy(breadboard = breadboard.copy(parts = breadboard.parts.filter { it.part.v != id } + s.part)) }
    private fun Project.spot(id: String, x: Float, z: Float, rot: Int = 0) = Placer(this, lib).find(circuit.parts.getValue(PartId(id)), x, z, rot)!!

    @Test fun `holes and cells are each other's opposite`() { for (t in BoardType.entries) { val b = Board("b", t, 7, -3, true); var n = 0; for (r in t.rows) for (c in 1..t.columns) { val h = Hole("b", r, c); if (b.strip(h) != null) { n++; assertEquals(h, b.hole(b.cell(h))) } }; assertEquals(listOf(170, 400, 830, 400)[t.ordinal], n) } }

    @Test fun `a chip bridges the groove and its pins are numbered as on the real one`() {
        val p = bench(Triple("U1", "NE555", "DIP-8")).put("U1", 6.5f, 5.5f); val l = p.breadboard.parts[0].leads
        assertEquals(Hole("b", "e", 6), l["1"]); assertEquals(Hole("b", "e", 9), l["4"]); assertEquals(Hole("b", "f", 9), l["5"]); assertEquals(Hole("b", "f", 6), l["8"])
        assertEquals(8, p.breadboard.physicalNets(p.circuit, lib).nets.size, "no two pins may touch")
        assertNotNull(bench(Triple("U1", "NE555", "DIP-8")).spot("U1", 6.5f, 9f).warn, "beside the groove opposite pins share a strip")
    }

    @Test fun `a chip dropped a little off the groove still bridges it`() { for (z in listOf(3.6f, 4.4f, 6.6f, 7.4f)) { val s = bench(Triple("U1", "NE555", "DIP-8")).spot("U1", 6.5f, z); assertTrue(s.ok); assertNull(s.warn, "at $z") } }

    @Test fun `a part turned any way can be put down and is drawn where its pins are`() {
        for (r in 0..3) { val p = bench(Triple("U1", "NE555", "DIP-8")).let { q -> if (r % 2 == 0) q.put("U1", 10f, 5.5f, r) else q.put("U1", 10f, 9f, r) }; val b = p.breadboard.parts[0]; val m = Placer(p, lib).pose(b); val legs = shapeOf(lib["NE555"], p.circuit.parts.getValue(PartId("U1"))).legs as Fixed; val bench = Bench(p.breadboard)
            legs.pins.forEachIndexed { i, c -> val want = bench.cell(b.leads.getValue("${i + 1}"))!!.mm(TOP); assertTrue((m.point(c.mm()) - want).length < 0.01f, "rot $r pin ${i + 1}") } }
    }

    @Test fun `nothing goes into a used hole or under a chip`() {
        val p = bench(Triple("U1", "NE555", "DIP-8"), Triple("R1", "resistor", null), Triple("R2", "resistor", null)).put("U1", 6.5f, 5.5f).put("R1", 15f, 9f)
        val a = p.breadboard.parts.last().leads.values.toSet(); val r2 = p.put("R2", 15f, 9f); assertTrue(r2.breadboard.parts.last().leads.values.none { it in a }, "it takes the nearest free place")
        val near = Placer(r2, lib).open(r2.breadboard.boards[0].cell(a.first()).x.toFloat(), 9f, 0.4f)!!; val used = Bench(r2.breadboard); assertTrue(near !in used.used && used.strip(near) == used.strip(a.first()), "a free hole of the same strip"); assertEquals("Every pin needs a hole of the breadboard", p.spot("R2", 80f, 60f).why)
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

    @Test fun `picking a part up and putting it back changes nothing`() {
        for ((d, pkg) in listOf("NE555" to null, "resistor" to null, "2N3904" to null, "transformer" to null)) for (r in 0..3) { val on = d != "transformer"; val p = bench(Triple("A", d, pkg)).put("A", if (on) 12f else 10f, if (!on) 34f else if (d == "NE555" && r % 2 == 0) 5.5f else 9f, r)
            val b = p.breadboard.parts.single(); val pl = Placer(p, lib); val at = pl.where(b); assertEquals(r, at.rot, "$d turned $r"); assertEquals(b, pl.find(p.circuit.parts.getValue(PartId("A")), at.x, at.z, at.rot, keep = at.leads)!!.part, "$d turned $r") } }

    @Test fun `what is wired is simulated under the names of the schematic`() {
        val ed = BoardEditor(lib); var p = bench(Triple("R1", "resistor", null), Triple("R2", "resistor", null), Triple("R3", "resistor", null)); fun pin(r: String, t: String) = PinRef(PartId(r), TerminalId(t))
        fun net(n: String, vararg q: PinRef) = NetId("root/$n") to Net(NetId("root/$n"), n, Sheet.ROOT, q.toSet())
        val (a, b) = lib.find(PartDefId("resistor"))!!.terminals.map { it.v }
        p = p.copy(circuit = p.circuit.copy(nets = mapOf(net("in", pin("R1", a)), net("out", pin("R1", b), pin("R2", a)), net("0", pin("R2", b), pin("R3", b)))))
        p = p.put("R1", 5f, 9f).put("R2", 12f, 9f); val e = p.breadboard.parts; p = ed.wire(p, e[0].leads.values.last().copy(row = "a"), e[1].leads.values.first().copy(row = "a"), 2)!!; val real = p.built(lib)
        assertEquals(setOf("in", "out", "0"), real.circuit.nets.values.map { it.name }.toSet()); assertEquals(setOf(pin("R1", b), pin("R2", a)), real.circuit.nets.values.first { it.name == "out" }.pins); assertEquals(2, real.circuit.parts.size, "R3 is not plugged in")
        assertEquals(setOf(PartId("R3")), p.drawn().circuit.parts.keys, "none of them is drawn, and only R3 is not on the board") }

    @Test fun `boards join edge to edge and never overlap`() { val a = Board("a", BoardType.FULL, 0, 0); val n = snapBoard(Board("b", BoardType.FULL, 66, 1), listOf(a))!!; assertEquals(65 to 0, n.x to n.y); val f = snapBoard(Board("b", BoardType.HALF, 1, 20), listOf(a))!!; assertEquals(0 to 22, f.x to f.y); assertNull(snapBoard(Board("b", BoardType.HALF, 30, 9), listOf(a))) }

    /** One of everything, for looking at: `./gradlew :breadboard:test`, then tools/scene.sh. */
    @Test fun `a shelf with every package`() {
        val all = lib.parts.values.flatMap { d -> d.packages.map { it.id }.ifEmpty { listOf("") }.map { d to it } }.distinctBy { it.second }.sortedBy { it.second }
        var p = Project("s", "Shelf", breadboard = BreadboardLayout(List(24) { Board("b$it", BoardType.FULL, 0, it * 22) })); var free = -12f; var x = 3f; var row = 0
        for ((d, k) in all) { val id = PartId("p" + p.circuit.parts.size); val part = Part(id, d.prefix + p.circuit.parts.size, d.id, pkg = k.ifEmpty { null }); p = p.copy(circuit = p.circuit.copy(parts = p.circuit.parts + (id to part))); val s = shapeOf(d, part)
            if (s.legs is Free) { val b = Placer(p, lib).find(part, 100f, free + s.size.z / PITCH / 2, 0)!!; assertNull(b.why, d.id.v); free += s.size.z / PITCH + 4; p = p.copy(breadboard = p.breadboard.copy(parts = p.breadboard.parts + b.part)); continue }
            var spot: Spot? = null
            while (spot == null || !spot.ok) { val w = s.size.x / PITCH; if (x + w > 61) { x = 3f; row++ }; assertTrue(row < 24, "$k does not fit anywhere"); spot = Placer(p, lib).find(part, x + w / 2, row * 22 + (if (s.legs is Fixed && s.legs.pins.any { it.z < -2 }) 5.5f else 9f), 0, 1); x += if (spot!!.ok) w + 1.5f else 1f }
            p = p.copy(breadboard = p.breadboard.copy(parts = p.breadboard.parts + spot.part)) }
        assertEquals(all.size, p.breadboard.parts.size); val live = mapOf("light" to 3f, "R" to 2f, "G" to 0.4f, "B" to 0f)
        for (r in 0..row) for (h in 0..1) Dump.write("shelf$r$h", Scene(p.copy(breadboard = p.breadboard.copy(boards = p.breadboard.boards.filter { it.id == "b$r" }, parts = p.breadboard.parts.filter { b -> b.leads.values.first().board == "b$r" })), lib).let { it.boards() + it.parts { live } }, V3(40f + h * 80, 75f, r * 22 * PITCH + 75f), V3(40f + h * 80, 8f, r * 22 * PITCH + 14f))
        Dump.write("table", Scene(p.copy(breadboard = p.breadboard.copy(boards = emptyList(), parts = p.breadboard.parts.filter { b -> b.leads.values.first().board.startsWith("@") })), lib).parts(), V3(205f, 190f, 200f), V3(205f, 0f, free * PITCH / 2 - 10))
    }

    @Test fun `bodies keep out of each other, but resistors lie side by side`() { var p = bench(Triple("A", "potentiometer", null), Triple("B", "potentiometer", null), Triple("R1", "resistor", null), Triple("R2", "resistor", null), Triple("R3", "resistor", null)).put("A", 10f, 9f); val at = Placer(p, lib).where(p.breadboard.parts[0])
        fun at(id: String, x: Float, z: Float, rot: Int = 0) = Placer(p, lib).find(p.circuit.parts.getValue(PartId(id)), x, z, rot, 0)!!
        assertNotNull(at("B", at.x + 3, at.z).why); assertNull(at("B", at.x + 5, at.z).why); val pins = p.breadboard.parts[0].leads.values.map { p.breadboard.boards[0].cell(it) }; assertTrue(pins[1] + Cell(0, -2) in Placer(p, lib).every, "nothing reaches the holes under a potentiometer")
        p = p.put("R1", 22f, 9f); assertNull(at("R2", 22f, 10f).why, "neighbouring rows"); val r = p.breadboard.parts.last().leads.values.toList(); fun across(from: Hole, to: Hole) = Placer(p, lib).legs(p.circuit.parts.getValue(PartId("R3")), from, to)
        val mid = (r[0].col + r[1].col) / 2; val row = r[0].row; assertEquals("c", row); assertEquals("R1 is in the way", across(Hole(r[0].board, "d", mid), Hole(r[0].board, "a", mid)).why)
        assertNull(across(Hole(r[0].board, "a", 1), Hole(r[0].board, "b", 5)).why, "slanting is fine"); assertTrue("reach over" in across(Hole(r[0].board, "a", 1), Hole(r[0].board, "a", 28)).why!!) }
}
