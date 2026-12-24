package bench.board

import bench.library.PartLibrary
import bench.model.*
import kotlin.math.*
import kotlin.test.*

class WiresTest {
    private val lib = PartLibrary.bundled(); private val ed = BoardEditor(lib)
    private val base = ed.addBoard(Project("t", "T"), BoardType.HALF); private val board = base.breadboard.boards[0].id
    private fun with(def: String, x: Float, z: Float): Pair<Project, PartId> { val (q, id) = ed.newPart(base, PartDefId(def)); return ed.place(q, Placer(q, lib).find(q.circuit.parts.getValue(id), x, z, 0)!!) to id }

    @Test fun `a finger on a pin finds a hole of that pin, never the next row`() { val (p, id) = with("NE555", 8f, 5.5f); val pl = Placer(p, lib); val b = Bench(p.breadboard)
        for ((pad, h) in p.breadboard.parts.single().leads) for (dx in listOf(-0.4f, 0f, 0.4f)) { val c = b.cell(h)!!; val got = pl.open(c.x + dx, c.z.toFloat(), 1.1f)!!; assertEquals(b.strip(h), b.strip(got), "pin $pad"); assertNotEquals(h, got); assertEquals(listOf(id), p.beside(got, lib).map { it.part }); assertTrue("U1 pin" in p.named(got, lib), p.named(got, lib)) } }

    @Test fun `a full strip has no room`() { val (p, _) = with("NE555", 8f, 5.5f); val h = p.breadboard.parts.single().leads.getValue("1"); var q = p; var n = 0; while (true) { val f = Placer(q, lib).beside(h) ?: break; q = ed.wire(q, f, Hole(board, "j", 20 + n++), 1)!! }; assertTrue(n in 3..4, "$n"); assertNull(Placer(q, lib).open(Bench(q.breadboard).cell(h)!!.x.toFloat(), Bench(q.breadboard).cell(h)!!.z.toFloat())) }

    @Test fun `a wire follows its bends, lies level and has no sharp kink`() { val a = Cell(0, 0).mm(TOP); val b = Cell(10, 6).mm(TOP); val p = route(a, b, listOf(Pt(10, 0)), 6f); assertEquals(a, p.first()); assertEquals(b, p.last())
        assertTrue(p.any { hypot(it.x - 10 * PITCH, it.z) < 1f }, "passes the corner"); assertEquals(TOP + 6, p.maxOf { it.y }, 1e-3f); assertTrue(p.zipWithNext().all { (x, y) -> (y - x).length > 1e-4f }, "no doubled points")
        val turn = p.windowed(3).maxOf { (x, y, z) -> acos((((y - x).unit()) dot ((z - y).unit())).coerceIn(-1f, 1f)) }; assertTrue(turn < 0.6f, "$turn") }

    @Test fun `pulling makes, moves and takes away bends`() { val a = Cell(0, 0); val b = Cell(10, 0); val x = a.mm(TOP); val y = b.mm(TOP); val g = grip(x, y, emptyList(), V3(5 * PITCH, 0f, 0f)); assertTrue(g.fresh); val one = pull(a, b, emptyList(), g, Pt(5, 4)); assertEquals(listOf(Pt(5, 4)), one)
        val h = grip(x, y, one, V3(8 * PITCH, 0f, 1.6f * PITCH)); assertTrue(h.fresh); assertEquals(1, h.at); val two = pull(a, b, one, h, Pt(9, 4)); assertEquals(listOf(Pt(5, 4), Pt(9, 4)), two); val m = grip(x, y, two, V3(5.2f * PITCH, 0f, 4 * PITCH)); assertFalse(m.fresh); assertEquals(0, m.at); assertEquals(listOf(Pt(9, 4)), pull(a, b, two, m, Pt(0, 0))); assertEquals(emptyList(), pull(a, b, one, Hold(0, false), Pt(5, 0))) }

    @Test fun `bends move with the board, survive saving, and broken ones are refused`() { var p = ed.wire(base, Hole(board, "a", 1), Hole(board, "a", 9), 2)!!; val id = p.breadboard.jumpers[0].id; p = ed.raise(ed.bend(p, id, listOf(Pt(3, 12))), id, 11); val b = p.breadboard.boards[0]; val q = ed.moveBoard(p, board, b.x + 7, b.y - 2)!!; assertEquals(listOf(Pt(10, 10)), q.breadboard.jumpers[0].bends)
        fun again(x: Project) = java.io.ByteArrayOutputStream().also { ProjectFile.write(x, it) }.toByteArray().inputStream().let(ProjectFile::read)
        assertEquals(q.breadboard, again(q).breadboard); for (bad in listOf(Int.MAX_VALUE, Int.MIN_VALUE)) assertFailsWith<BadProjectException> { again(ed.bend(p, id, listOf(Pt(bad, 0)))) } }

    @Test fun `a pull along one line moves nothing else, from any side`() { val at = V3(30f, 25f, 10f); for ((_, yaw, pitch) in Orbit.VIEWS) { val o = Orbit(at = V3(30f, 8f, 10f), yaw = yaw, pitch = pitch, w = 1200f, h = 800f); val s = o.screen(at)!!; fun ray(dx: Float, dy: Float) = o.ray(s.x + dx, s.y + dy)
            for (a in Axis.entries) { val p = pulled(at, ray(5f, 5f), ray(65f, -35f), a); val d = p - at; assertEquals(0f, (at - pulled(at, ray(5f, 5f), ray(5f, 5f), a)).length, 0.01f); when (a) { Axis.FREE -> assertEquals(0f, d.y, 0.01f); Axis.ALONG -> assertTrue(kotlin.math.abs(d.y) + kotlin.math.abs(d.z) < 0.01f); Axis.ACROSS -> assertTrue(kotlin.math.abs(d.y) + kotlin.math.abs(d.x) < 0.01f); Axis.HEIGHT -> { assertTrue(kotlin.math.abs(d.x) + kotlin.math.abs(d.z) < 0.01f); assertTrue(d.y >= 0) } } } } }
}
