package bench.pcb

import bench.library.PartLibrary
import bench.model.*
import bench.schematic.Examples
import kotlin.test.*

class ShoveTest {
    private val lib = PartLibrary.bundled(); private val edit = BoardEdit(lib)
    private fun routed(id: String): Project { val p = Examples.all.first { it.id == id }.build(lib).withNets(lib); return autoroute(edit.corners(edit.frame(Arrange(p, lib).place(), mm(8.0))), lib, seconds = 10).first }
    private fun bad(p: Project) = BoardView(p, lib).faults().filter { it.kind.stops }.map { it.say }

    @Test fun `parallel tracks make room one after the other`() { var p = Examples.all.first { it.id == "mic" }.build(lib).withNets(lib); p = p.copy(pcb = p.pcb.copy(outline = BoardEdit.rounded(Box(0, 0, mm(60.0), mm(40.0)), 0))); val nets = p.circuit.nets.keys.toList(); val y = { i: Int -> mm(15.0 + i * 0.55) }
        for (i in 0..3) p = edit.track(p, nets[i], Layer.FRONT, mm(0.3), listOf(Nm(mm(5.0), y(i)), Nm(mm(55.0), y(i)))); val way = listOf(Nm(mm(20.0), mm(5.0)), Nm(mm(20.0), y(0) - mm(0.2)), Nm(mm(40.0), y(0) - mm(0.2)), Nm(mm(40.0), mm(5.0))); val v = BoardView(p, lib); assertNotNull(v.clash(way, mm(0.3), Layer.FRONT, nets[5]))
        val s = assertNotNull(v.shove(way, mm(0.3), listOf(Layer.FRONT), nets[5])); assertEquals(4, s.moved.size); val q = edit.track(s.project, nets[5], Layer.FRONT, mm(0.3), way); assertEquals(emptyList(), BoardView(q, lib).faults().filter { it.kind.stops && it.kind != Fault.Kind.MISSING }.map { it.say })
        for (t in s.moved) { assertEquals(mm(5.0), t.points.first().x); assertEquals(mm(55.0), t.points.last().x); t.points.zipWithNext { a, b -> val dx = kotlin.math.abs(b.x - a.x); val dy = kotlin.math.abs(b.y - a.y); assertTrue(dx < 3 || dy < 3 || kotlin.math.abs(dx - dy) < 10, "$a $b") } }
        // A via between them pushes on both layers.
        val u = assertNotNull(v.shove(listOf(Nm(mm(30.0), y(1))), v.rules.via, v.layers, nets[5])); assertNull(BoardView(u.project, lib).clash(Nm(mm(30.0), y(1)), nets[5])) }
    @Test fun `what stands firm is never pushed`() { val p = routed("mic"); val v = BoardView(p, lib); val a = v.pads.first { it.net != null }; val b = v.pads.first { it.net != a.net && it.net != null }; assertNull(v.shove(listOf(a.blob.middle(), b.blob.middle()), mm(0.3), listOf(Layer.BACK), a.net)) }
    /** Tracks are laid at random through finished boards. Each time it works, the board has no new fault and no connection is lost. */
    @Test fun `random tracks through real boards leave them whole`() { var worked = 0; var tried = 0; var pushed = 0; var slow = 0L
        for (id in listOf("mic", "blink", "psu", "counter").filter { x -> Examples.all.any { it.id == x } }) { val p = routed(id); val r = kotlin.random.Random(id.length); val was = bad(p); val v = BoardView(p, lib); val guides = v.guides.size; val bare = BoardView(p.copy(pcb = p.pcb.copy(tracks = emptyList())), lib); val pads = v.pads.filter { it.net != null }
            repeat(150) { val a = pads.random(r); val o = p.pcb.outline; val to = Nm(r.nextLong(o.minOf { it.x }, o.maxOf { it.x }), r.nextLong(o.minOf { it.y }, o.maxOf { it.y })).onGrid(); val l = v.layers.random(r); if (a.layers and l.bit == 0) return@repeat; val line = BoardEdit.bend(a.blob.middle(), to, r.nextBoolean()); val w = mm(0.3); if (line.size < 2 || v.clash(line, w, l, a.net) == null || bare.clash(line, w, l, a.net) != null) return@repeat
                tried++; val t = System.nanoTime(); val s = v.shove(line, w, listOf(l), a.net); slow = maxOf(slow, System.nanoTime() - t); if (s == null) return@repeat; worked++; pushed += s.moved.size; val q = edit.track(s.project, a.net, l, w, line); assertEquals(was, bad(q), "$id $it"); assertTrue(BoardView(q, lib).guides.size <= guides, "$id $it lost a connection") } }
        println("$worked of $tried worked, $pushed tracks pushed, slowest ${slow / 1_000_000} ms"); assertTrue(worked > 30, "$worked of $tried") }
}
