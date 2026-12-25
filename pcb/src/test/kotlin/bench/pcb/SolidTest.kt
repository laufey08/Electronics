package bench.pcb

import bench.board.*
import bench.library.PartLibrary
import bench.model.*
import bench.schematic.Examples
import kotlin.math.*
import kotlin.test.*

class SolidTest {
    private val lib = PartLibrary.bundled(); private val edit = BoardEdit(lib)
    private fun size(t: List<Triple<Nm, Nm, Nm>>) = t.sumOf { (a, b, c) -> abs((b.x - a.x).toDouble() * (c.y - a.y) - (b.y - a.y).toDouble() * (c.x - a.x)) / 2 } / MM / MM
    private fun board(id: String): BoardView { var p = Examples.all.first { it.id == id }.build(lib).withNets(lib); p = edit.corners(edit.frame(Arrange(p, lib).place(), mm(8.0))); val gnd = p.circuit.nets.keys.first { it.v.endsWith("/0") }; p = edit.pour(p, gnd, Layer.BACK, p.pcb.outline); return BoardView(autoroute(p, lib).first, lib).filled() }

    @Test fun `an area with holes is cut into triangles of the same size`() { val b = Box(0, 0, mm(60.0), mm(40.0)); val holes = (0 until 60).map { Blob.disc(Nm(mm(4.0 + it % 10 * 5.5), mm(4.0 + it / 10 * 6)), mm(3.0)).path() }; val a = area(listOf(polygon(BoardEdit.rounded(b, mm(3.0))))).minus(area(holes)); val t = a.pieces().flatMap { triangles(it.outline.points(), it.holes.map { h -> h.points() }) }; assertEquals(a.size(), size(t), a.size() * 1e-6)
        for (id in listOf("mic", "psu")) for (f in board(id).fills) for (p in f.pieces) { val s = p.area.size(); assertEquals(s, size(triangles(p.outline.points(), p.holes.map { it.points() })), s * 1e-4, id) } }
    /** Every body must stand on its own pads. */
    @Test fun `pins of the bodies go through the holes`() { for (id in listOf("mic", "psu", "blink", "barrier")) { val v = board(id); val scene = v.scene(0x1F6B3A); val holes = v.pads.mapNotNull { it.hole }
            val o = v.outline!!; val m = V3((o.minOf { it.x } + o.maxOf { it.x }).mm().toFloat() / 2, 0f, (o.minOf { it.y } + o.maxOf { it.y }).mm().toFloat() / 2); val far = (o.maxOf { it.x } - o.minOf { it.x }).mm().toFloat(); Dump.write("board-$id", listOf(Drawn(Thing.OfBoard("b"), scene.map { it.second })), m + V3(far * 0.25f, far * 0.95f, far * 0.95f), m)
            Dump.write("under-$id", listOf(Drawn(Thing.OfBoard("b"), scene.map { it.second.moved(M4.move(2 * m.x, -THICK, 0f) * M4.turnZ(PI.toFloat())) })), m + V3(0f, far * 1.1f, far * 0.7f), m)
            for ((k, piece) in scene) { val part = (k as? Pair<*, *>)?.first as? PartId ?: continue; val m = Mesher().apply(piece.build).build(); val below = (0 until m.corners).map { piece.at.point(V3(m.positions[it * 3], m.positions[it * 3 + 1], m.positions[it * 3 + 2])) }; val side = v.byPart.getValue(part).at.bottom
                for (q in below) if (if (side) q.y > 0.1f else q.y < -THICK - 0.1f) { val n = Nm(mm(q.x.toDouble()), mm(q.z.toDouble())); assertTrue(holes.any { it.gap(n) <= mm(0.75) }, "$id ${v.byPart.getValue(part).part.refDes} ${piece.key} at ${q.x} ${q.z}") } } } }
    @Test fun `a source is a screw terminal on the board`() { val v = board("blink"); val p = v.placed.first { it.part.refDes == "V1" }; assertEquals(Trust.STANDARD, p.fp.trust); assertTrue(v.scene(0).any { (k, x) -> (k as? Pair<*, *>)?.first == p.part.id && x.key == "screws2" }) }
    @Test fun `parts of every package get a body where their pads are`() { for (d in lib.parts.values) for (k in d.packages) { val part = Part(PartId("p"), "X1", d.id, pkg = k.id); val p = Project("t", "t", Circuit(parts = mapOf(part.id to part)), pcb = PcbLayout(parts = listOf(PcbPart(part.id, Nm(0, 0), 90_000)))); val v = BoardView(p, lib); val s = v.scene(0).filter { it.first is Pair<*, *> }; assertTrue(s.isNotEmpty(), d.id.v); val yard = v.placed[0].yard.box.grow(mm(1.4))
        // The ground that a body covers is the ground that is kept free for it.
        if (v.placed[0].fp.trust != Trust.CHECK && k.id != "USB-A" /* hangs over the edge on purpose */) for ((_, x) in s) { val m = Mesher().apply(x.build).build(); for (i in 0 until m.corners) { val q = x.at.point(V3(m.positions[i * 3], m.positions[i * 3 + 1], m.positions[i * 3 + 2])); if (Nm(mm(q.x.toDouble()), mm(q.z.toDouble())) !in yard) { odd.getOrPut("${k.id} (${v.placed[0].fp.id})") { "${q.x} ${q.z} ${x.key} of ${d.id.v}, ground ${yard.l.mm()} ${yard.t.mm()} ${yard.r.mm()} ${yard.b.mm()}" } } } } }
        println(odd.entries.joinToString("\n")); assertEquals(0, odd.size, "bodies outside their ground") }
    private val odd = sortedMapOf<String, String>()
}
