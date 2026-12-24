package bench.board

import bench.library.PartLibrary
import bench.model.*
import kotlin.math.*
import kotlin.test.*

class CameraTest {
    private val o = Orbit(yaw = 0.7f, pitch = 0.8f, w = 1147f, h = 766f)
    private fun near(a: V3, b: V3, d: Float = 0.05f) = assertTrue((a - b).length < d, "$a is not $b")

    @Test fun `a point goes to the screen and back`() { for (c in listOf(o, o.copy(yaw = -2f, pitch = Orbit.HIGH), o.copy(w = 766f, h = 1147f))) { val p = V3(50f, TOP, 20f); val s = c.screen(p)!!; near(p, c.ray(s.x, s.y).plane(TOP)!!) } }
    @Test fun `the picture follows the fingers`() { val p = V3(30f, TOP, 10f); val s = o.screen(p)!!; val q = o.dragged(s.x, s.y, s.x + 90, s.y - 40).screen(p)!!; assertEquals(s.x + 90, q.x, 1f); assertEquals(s.y - 40, q.y, 1f); val z = o.zoomed(1.8f, s.x, s.y); val r = z.screen(p)!!; assertEquals(s.x, r.x, 1f); assertEquals(s.y, r.y, 1f); assertTrue(z.far < o.far) }
    @Test fun `seen from above right is right and row a is at the bottom`() { val t = o.copy(yaw = 0f, pitch = Orbit.HIGH); val a = t.screen(V3(30f, TOP, 10f))!!; assertTrue(t.screen(V3(40f, TOP, 10f))!!.x > a.x + 5); assertTrue(t.screen(V3(30f, TOP, 20f))!!.y > a.y + 5) }
    @Test fun `fit shows the whole board beside the panels`() { val c = o.copy(yaw = 0f, pitch = 0.95f).fit(V3(0f, 0f, 0f), V3(160f, 9f, 50f), left = 0.28f, top = 0.1f); for (p in listOf(V3(0f, 0f, 0f), V3(160f, 9f, 50f), V3(160f, 0f, 0f))) { val s = c.screen(p)!!; assertTrue(s.x > 0.28f * c.w && s.x < c.w && s.y > 0.1f * c.h && s.y < c.h, "$p at $s") }; val s = c.screen(V3(160f, 0f, 50f))!!.x - c.screen(V3(0f, 0f, 50f))!!.x; assertTrue(s > c.w * 0.5f, "it fills the room it has: $s") }

    private val lib = PartLibrary.bundled(); private val ed = BoardEditor(lib)
    private fun scene(): Project { var p = ed.addBoard(Project("t", "T"), BoardType.HALF); for ((d, x, z) in listOf(Triple("NE555", 6f, 5.5f), Triple("resistor", 15f, 9f), Triple("transformer", 10f, 30f))) { val (q, id) = ed.newPart(p, PartDefId(d)); p = ed.place(q, Placer(q, lib).find(q.circuit.parts.getValue(id), x, z, 0)!!) }; return ed.wire(p, Hole("board1", "a", 25), Hole("board1", "j", 28), 1)!! }

    @Test fun `a finger finds parts, wires and the board`() {
        val p = scene(); val pick = Picker(p, lib); val pl = Placer(p, lib); val c = o.copy(yaw = 0.2f, pitch = 0.9f)
        for (b in p.breadboard.parts) { val s = pl.shape(p.circuit.parts.getValue(b.part))!!; val m = pl.pose(b).point(s.centre + V3(0f, s.size.y * 0.6f, 0f)); val at = c.screen(m)!!; assertEquals<Thing?>(Thing.OfPart(b.part), pick.thing(c.ray(at.x, at.y), 1f), b.part.v) }
        val w = Scene(p, lib).path(p.breadboard.jumpers[0])!!; val at = c.screen(w[w.size / 2])!!; assertEquals<Thing?>(Thing.OfWire("w1"), pick.thing(c.ray(at.x, at.y), 1f)); val e = c.screen(V3(22 * PITCH, TOP, 0f))!!; assertEquals<Thing?>(Thing.OfBoard("board1"), pick.thing(c.ray(e.x, e.y), 0f))
    }

    @Test fun `edits keep parts, wires and boards together`() {
        val p = scene(); assertEquals(3, p.breadboard.parts.size); assertNull(ed.wire(p, Hole("board1", "a", 25), Hole("board1", "a", 26), 0), "that hole is taken")
        val t = p.breadboard.parts[2].part; val post = t.post("1"); val q = ed.wire(p, post, Hole("board1", "b", 25), 2)!!; assertTrue(post in q.touching(Hole("board1", "a", 25), lib) || post in q.touching(Hole("board1", "c", 25), lib))
        val r = ed.lift(q, t); assertEquals(1, r.breadboard.jumpers.size, "wires to a part on the table go with it"); assertTrue(t !in r.circuit.parts, "it was nowhere else")
        assertTrue(ed.removeBoard(p, "board1").breadboard.let { it.jumpers.isEmpty() && it.parts.size == 1 && it.boards.isEmpty() }); val two = ed.addBoard(p, BoardType.FULL).breadboard.boards; assertFalse(two[0].overlaps(two[1]))
        assertNotNull(ed.moveBoard(p, "board1", 3, -4)); assertNull(ed.moveBoard(p, "board1", 0, 25), "the transformer is there")
    }
}
