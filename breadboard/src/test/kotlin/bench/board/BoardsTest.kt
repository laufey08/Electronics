package bench.board

import bench.library.PartLibrary
import bench.model.*
import kotlin.test.*

class BoardsTest {
    private val lib = PartLibrary.bundled(); private val ed = BoardEditor(lib)
    private val three get() = (1..3).fold(Project("t", "T")) { p, _ -> ed.addBoard(p, BoardType.HALF) }

    @Test fun `many boards click together without lying on each other`() { var p = Project("t", "T"); for (k in 0 until 12) p = ed.addBoard(p, BoardType.entries[k % 3]); val b = p.breadboard.boards; assertEquals(12, b.map { it.id }.toSet().size)
        for (x in b) for (y in b) if (x != y) assertFalse(x.overlaps(y), "$x $y"); val q = three.breadboard.boards; assertEquals(q[0].x, q[1].x); assertNotEquals(q[0].y, q[1].y); assertNotEquals(q[0].x, q[2].x, "the third goes beside, not further away") }

    @Test fun `a new board does not land on an instrument`() { var p = three; val (q, id) = ed.newPart(p, PartDefId("vsource")); val part = q.circuit.parts.getValue(id); val pl = Placer(q, lib); val b = p.breadboard.boards[2]
        val s = pl.find(part, b.x + 15f, b.y + b.type.front + 14f, 0)!!; assertTrue(s.ok, s.why); p = ed.place(q, s); p = ed.addBoard(p, BoardType.HALF); assertTrue(p.breadboard.boards.last().let { n -> !n.covers(s.part.x.toFloat(), s.part.y.toFloat()) }) }

    @Test fun `each board has its own strips until a wire joins them, and holes say which board`() { var p = three; val (a, b) = p.breadboard.boards; val x = Hole(a.id, "e", 3); val y = Hole(b.id, "e", 3); assertFalse(y in p.touching(x, lib)); p = ed.wire(p, x.copy(row = "a"), y.copy(row = "a"), 1)!!; assertTrue(y in p.touching(x, lib))
        assertEquals("e3 of board 2", p.said(y)); assertEquals("e3", ed.addBoard(Project("t", "T"), BoardType.MINI).let { it.said(Hole(it.breadboard.boards[0].id, "e", 3)) }) }
}
