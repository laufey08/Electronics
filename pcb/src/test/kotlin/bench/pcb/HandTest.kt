package bench.pcb

import bench.library.PartLibrary
import bench.model.*
import bench.schematic.Examples
import kotlin.test.*

class HandTest {
    private val lib = PartLibrary.bundled(); private val edit = BoardEdit(lib)
    private val bare by lazy { val p = Examples.all.first { it.id == "mic" }.build(lib).withNets(lib); edit.frame(Arrange(p, lib).place(), mm(8.0)) }
    private val done by lazy { autoroute(bare, lib).first }

    @Test fun `a finger finds pads, tracks, parts and holes`() { val v = BoardView(done, lib); val r = mm(0.8)
        for (p in v.pads) assertEquals(Hit.OfPart(p.placed!!.part.id), v.hit(p.blob.middle(), r, Layer.FRONT)); val t = v.copper.filter { it.kind == Copper.Kind.TRACK }.maxBy { it.blob.core.first().far(it.blob.core.last()) }; assertEquals(t.id, v.hit(t.blob.middle(), r, layer(done.pcb.tracks.first { it.id == t.id }.layer)!!)?.id)
        val o = done.pcb.outline[0]; val q = edit.text(edit.hole(done, Nm(o.x + mm(4.0), o.y + mm(4.0)), mm(3.2)), "Hello", Nm(o.x + mm(20.0), o.y + mm(2.0))); val w = BoardView(q, lib); assertEquals("h1", w.hit(q.pcb.holes[0].at, r, Layer.FRONT)?.id); assertEquals("x1", w.hit(q.pcb.texts[0].at + Nm(mm(2.0), 0), r, Layer.FRONT)?.id); assertNull(v.hit(Nm(o.x - mm(30.0), o.y), r, Layer.FRONT)) }
    @Test fun `a track drawn by hand joins two pads and is refused where it would touch`() { val v = BoardView(bare, lib); val g = v.guides.minBy { it.long }; val a = v.grip(g.a + Nm(mm(0.3), 0), mm(1.0), Layer.BACK); assertEquals(g.a, a.at); assertEquals(g.net, a.copper?.net); val pts = BoardEdit.bend(g.a, g.b, true); assertNull(v.clash(pts, mm(0.3), Layer.BACK, g.net))
        val q = BoardView(edit.track(bare, g.net, Layer.BACK, mm(0.3), pts), lib); assertEquals(v.guides.size - 1, q.guides.size); val other = v.pads.first { it.net != null && it.net != g.net }; assertContains(v.clash(listOf(g.a, other.blob.middle()), mm(0.3), Layer.BACK, g.net)!!, "too near"); assertContains(v.clash(listOf(g.a, done.pcb.outline[0]), mm(0.3), Layer.BACK, g.net)!!, "too near")
        assertNull(v.grip(other.blob.middle(), mm(0.5), Layer.BACK, g.net, true).copper) }
    @Test fun `a moved via keeps its tracks and a track bends without letting go`() { val g = BoardView(bare, lib).guides.maxBy { it.long }; val m = Nm((g.a.x + g.b.x) / 2, (g.a.y + g.b.y) / 2); val p = edit.track(edit.track(edit.via(bare, g.net, m), g.net, Layer.FRONT, mm(0.3), listOf(g.a, m)), g.net, Layer.BACK, mm(0.3), listOf(m, g.b)); val had = BoardView(p, lib).guides.size
        val q = edit.shift(p, setOf("v1"), Nm(mm(2.0), mm(1.0))); assertEquals(had, BoardView(q, lib).guides.size); assertEquals(q.pcb.vias[0].at, q.pcb.tracks[0].points.last())
        val b = edit.bend(q, "t1", q.pcb.tracks[0].points.let { Nm((it[0].x + it[1].x) / 2, (it[0].y + it[1].y) / 2) }, m + Nm(0, mm(5.0))); assertEquals(3, b.pcb.tracks[0].points.size); assertEquals(had, BoardView(b, lib).guides.size); val c = edit.bend(b, "t1", m + Nm(0, mm(5.0)), m + Nm(0, mm(6.0))); assertEquals(3, c.pcb.tracks[0].points.size) }
    @Test fun `ground areas are stitched together without a fault`() { val gnd = done.circuit.nets.keys.first { it.v.endsWith("/0") }; var p = edit.unroute(done, setOf(gnd)); for (l in p.pcb.layers) p = edit.pour(p, gnd, l, p.pcb.outline); val v = BoardView(p, lib).filled(); val q = v.stitched(gnd); assertTrue(q.pcb.vias.size - p.pcb.vias.size >= 4, "${q.pcb.vias.size - p.pcb.vias.size}")
        assertEquals(emptyList(), BoardView(q, lib).filled().faults().filter { it.kind.stops }.map { it.say }); assertEquals(q, BoardView(q, lib).filled().stitched(gnd)) }
}
