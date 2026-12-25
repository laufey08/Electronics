package bench.pcb

import bench.library.PartLibrary
import bench.model.*
import kotlin.math.abs
import kotlin.test.*

class PairTest {
    private val lib = PartLibrary.bundled(); private val edit = BoardEdit(lib)
    /** Two plugs of four pins each, joined pin by pin. */
    private fun plugs(turned: Int = 0): Project { val def = lib.parts.values.first { it.id.v == "header_4" }; val names = listOf("0", "USB_D+", "USB_D-", "VBUS"); val parts = listOf("J1", "J2").map { Part(PartId(it), it, def.id) }
        val nets = names.mapIndexed { i, n -> val id = NetId("main/$n"); id to Net(id, n, Sheet.ROOT, parts.mapTo(LinkedHashSet()) { PinRef(it.id, TerminalId("${i + 1}")) }) }.toMap()
        val c = Circuit(parts = parts.associateBy { it.id }, nets = nets); return Project("x", "x", circuit = c, pcb = PcbLayout(outline = BoardEdit.rounded(Box(0, 0, mm(80.0), mm(50.0)), 0), parts = listOf(PcbPart(parts[0].id, Nm(mm(10.0), mm(20.0)), 90_000), PcbPart(parts[1].id, Nm(mm(60.0), mm(30.0)), 90_000 + turned)))) }

    @Test fun `the other half is found by its name`() { assertEquals("D-", twin("D+")); assertEquals("TX_P", twin("TX_N")); assertEquals("CANL", twin("CANH")); assertNull(twin("OUT")); val v = BoardView(plugs(), lib); val plus = v.pads.first { it.net?.v == "main/USB_D+" }; assertEquals("main/USB_D-", v.pairAt(plus)!!.b.net?.v); assertNull(v.pairAt(v.pads.first { it.net?.v == "main/VBUS" }, NetId("main/none"))) }
    @Test fun `a pair runs side by side from plug to plug`() { val p = plugs(); val v = BoardView(p, lib); fun end(part: String) = v.pairAt(v.pads.first { it.net?.v == "main/USB_D+" && it.placed!!.part.refDes == part })!!
        val s = end("J1"); val e = end("J2"); val w = mm(0.3); val g = mm(0.25)
        val middle = Nm(mm(35.0), s.at.y); val line = listOf(s.at) + BoardEdit.bend(s.at, middle, false).drop(1) + BoardEdit.bend(middle, e.at, true).drop(1); val t = assertNotNull(v.pair(line, s, e, w, g, Layer.FRONT)); assertNull(t.why); val q = edit.track(edit.track(p, s.a.net, Layer.FRONT, w, t.a), s.b.net, Layer.FRONT, w, t.b); val z = BoardView(q, lib)
        assertEquals(v.guides.size - 2, z.guides.size); assertEquals(emptyList(), z.faults().filter { it.kind.stops && "still has to be joined" !in it.say }.map { it.say })
        // Away from the pads the distance is exactly what was asked for.
        val inner = t.a.drop(1).dropLast(1).zipWithNext().map { (x, y) -> Blob.line(x, y, w) }; val other = t.b.drop(1).dropLast(1).zipWithNext().map { (x, y) -> Blob.line(x, y, w) }; for (x in inner) assertEquals(0.25, other.minOf { it.gap(x) } / 1e6, 0.002); assertTrue(abs(t.more) < mm(1.0), "${t.more}") }
    @Test fun `a pair that would cross is refused`() { val v = BoardView(plugs(180_000), lib); fun end(part: String) = v.pairAt(v.pads.first { it.net?.v == "main/USB_D+" && it.placed!!.part.refDes == part })!!
        val s = end("J1"); val e = end("J2"); assertContains(assertNotNull(v.pair(BoardEdit.bend(s.at, e.at, false), s, e, mm(0.3), mm(0.25), Layer.FRONT)).why!!, "cross") }
}
