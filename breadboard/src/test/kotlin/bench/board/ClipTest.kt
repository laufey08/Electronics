package bench.board

import bench.library.PartLibrary
import bench.model.*
import bench.schematic.*
import kotlin.math.*
import kotlin.test.*

/** Wires and bodies are solid: nothing on the bench may run through something else. */
class ClipTest {
    private val lib = PartLibrary.bundled()
    /** How deep a wire is inside a body, at its worst. */
    private fun deepest(p: Project, j: Jumper): Pair<Float, String> { val s = Scene(p, lib); val path = s.path(j) ?: return 0f to ""; val o = Obstacles(p, lib); return path.drop(1).dropLast(1).zipWithNext().flatMap { (a, b) -> (0..8).map { lerp(a, b, it / 8f) } }.maxByOrNull { o.depth(it, 0.6f) }!!.let { at -> o.depth(at, 0.6f) to "at ${at - path.first()} of ${path.last() - path.first()} in ${o.what(at, 0.6f)}: ${p.id} ${j.id} ${p.said(j.a)} to ${p.said(j.b)}, ${path.maxOf { it.y }.roundToInt()} mm high" } }

    @Test fun `no wire of an example runs through a part`() { val bad = ArrayList<String>(); var n = 0; var before = 0; val t = System.nanoTime()
        for (e in Examples.all) { val p = e.build(lib).withNets(lib); if (p.circuit.sheets.size > 1) continue; val q = Builder(lib).all(p).copy(id = e.id); for (j in q.breadboard.jumpers) { n++; if (Scene(q, lib).path(j)!!.let { w -> val o = Obstacles(q, lib); hang(w.first(), w.last(), j.id).drop(2).dropLast(2).any { o.depth(it, 0.6f) > 0.05f } }) before++; val (d, name) = deepest(q, j); if (d > 0.05f) bad += "%.1f mm: $name".format(d) } }
        println("$n wires, $before would hang through a part, ${bad.size} do, ${(System.nanoTime() - t) / 1_000_000} ms\n" + bad.joinToString("\n")); assertEquals(emptyList(), bad) }

    @Test fun `no part of an example is inside another`() { val bad = Examples.all.flatMap { e -> val p = e.build(lib).withNets(lib); if (p.circuit.sheets.size > 1) emptyList() else Obstacles(Builder(lib).all(p), lib).merged().map { "${e.id}: $it" } }; println(bad.joinToString("\n")); assertEquals(emptyList(), bad) }

    @Test fun `a wire goes around a tall part and still ends in its holes`() { val ed = BoardEditor(lib); var p = ed.addBoard(Project("t", "t"), BoardType.FULL); val (q, id) = ed.newPart(p, PartDefId("7805")); p = ed.place(q, Placer(q, lib).find(q.circuit.parts.getValue(id), 20f, 9f, 0)!!); val at = Bench(p.breadboard).cell(p.breadboard.parts[0].leads.values.elementAt(1))!!
        val holes = Bench(p.breadboard); val a = holes.hole(at + Cell(0, 2))!!; val b = holes.hole(at + Cell(0, -2))!!; val c = holes.hole(at + Cell(-3, -2))!!; val d = holes.hole(at + Cell(3, 2))!!; p = ed.wire(p, a, b, 1)!!; p = ed.wire(p, c, d, 2)!!; p = ed.bend(p, "w2", listOf(Pt(at.x, at.z)))
        for (j in p.breadboard.jumpers) { val path = Scene(p, lib).path(j)!!; val plain = if (j.bends.isEmpty()) hang(path.first(), path.last(), j.id) else route(path.first(), path.last(), j.bends, j.height.toFloat()); assertTrue(plain.zipWithNext().any { (x, y) -> (0..20).any { Obstacles(p, lib).depth(lerp(x, y, it / 20f), 0.6f) > 0 } }, "the test needs a part in the way")
            assertTrue(deepest(p, j).first < 0.05f, "${deepest(p, j)}"); assertEquals(holes.cell(j.a)!!.mm(TOP), path.first()); assertEquals(holes.cell(j.b)!!.mm(TOP), path.last()) } }

    /** Where the bare end of a drawn wire goes through the top of the board, at most this far from the middle of its hole. */
    private fun astray(w: Piece, holes: List<V3>): Float { val m = Mesher().apply(w.build).build(); val p = m.positions; fun at(i: Int) = V3(p[i * 3], p[i * 3 + 1], p[i * 3 + 2])
        var far = 0f; val y = TOP + 0.05f
        for (t in m.indices.indices step 3) for (e in 0..2) { val a = at(m.indices[t + e]); val b = at(m.indices[t + (e + 1) % 3]); if ((a.y - y) * (b.y - y) < 0) { val q = lerp(a, b, (y - a.y) / (b.y - a.y)); far = max(far, holes.minOf { hypot(q.x - it.x, q.z - it.z) }) } }; return far }
    @Test fun `a wire beside a part goes into its hole and not into the part`() { val ed = BoardEditor(lib); val bad = ArrayList<String>(); var n = 0
        for (id in listOf("capacitor_electrolytic", "7805", "led_red", "potentiometer", "pushbutton", "NE555", "resistor", "inductor_toroid", "crystal_16m", "2N3904", "arduino_nano")) for (rot in 0..3) { val (q, x) = ed.newPart(ed.addBoard(Project("t", "t"), BoardType.FULL), PartDefId(id)); val spot = Placer(q, lib).find(q.circuit.parts.getValue(x), 30f, 9f, rot)!!; if (!spot.ok) continue; val p = ed.place(q, spot)
            val holes = Bench(p.breadboard); val pl = Placer(p, lib); val at = p.breadboard.parts[0].leads.values.mapNotNull { holes.cell(it) }
            for (cx in at.minOf { it.x } - 5..at.maxOf { it.x } + 5) for (cz in at.minOf { it.z } - 5..at.maxOf { it.z } + 5) { val h = holes.hole(Cell(cx, cz)) ?: continue; if (pl.open(cx.toFloat(), cz.toFloat(), 0.1f) != h) continue
                val to = (if ((cx + cz) % 2 == 0) holes.hole(Cell(3, 9)) else holes.hole(Cell(58, 9)) ?: holes.hole(Cell(57, 9))) ?: holes.hole(Cell(3, 8))!!; val r = ed.wire(p, h, to, 0) ?: continue; val s = Scene(r, lib); val j = r.breadboard.jumpers[0]; val path = s.path(j)!!; n++; val o = Obstacles(r, lib)
                val off = astray(wire(path, 0), listOf(path.first(), path.last())); val deep = (path.zipWithNext().drop(1).dropLast(1)).maxOf { (a, b) -> (0..8).maxOf { o.depth(lerp(a, b, it / 8f), 0.6f) } }; val bare = (0..10).maxOf { o.depth(lerp(path[0], path[1], it / 10f), 0.3f) }
                if (off > 0.45f || deep > 0.05f || bare > 0.05f) bad += "$id turned $rot, hole ${cx - at[0].x},${cz - at[0].z} from pin 1: %.1f beside the hole, wire %.1f and tip %.1f deep in it".format(off, deep, bare) } }
        println("$n wires, ${bad.size} bad\n" + bad.take(60).joinToString("\n")); assertTrue(n > 500); assertEquals(0, bad.size) }

    @Test fun `a probe leans clear of the parts, the wires and the other probes`() { val ed = BoardEditor(lib); val bad = ArrayList<String>(); var n = 0
        fun check(p: Project, name: String) { val o = Obstacles(p, lib); val s = Scene(p, lib); val paths = p.breadboard.jumpers.map { s.path(it)!! }; for (d in s.probes()) { n++; val piece = d.pieces[0]; val m = Mesher().apply(piece.build).build(); val end = piece.at.point(V3(0f, 0f, 0f)); val v = m.positions
            val pts = (0 until v.size / 3).map { piece.at.point(V3(v[it * 3], v[it * 3 + 1], v[it * 3 + 2])) }.filter { (it - end).length > 3f }; val deep = pts.maxOf { o.depth(it, 0f) }
            val axis = (4..26).map { piece.at.point(V3(0f, it.toFloat(), 0f)) }; val wire = paths.minOfOrNull { w -> w.zipWithNext().minOf { (a, b) -> (0..8).minOf { k -> axis.minOf { (it - lerp(a, b, k / 8f)).length } } } } ?: 9f; if (deep > 0.15f || wire < 1.4f) bad += "$name ${p.said(p.breadboard.probes.first { Thing.OfProbe(it.id) == d.thing }.at)}: %.1f in ${pts.maxByOrNull { o.depth(it, 0f) }?.let { o.what(it, 0f) }}, wire at %.1f".format(deep, wire) } }
        for (id in listOf("capacitor_electrolytic", "7805", "led_red", "potentiometer", "pushbutton", "NE555", "resistor", "crystal_16m", "2N3904", "arduino_nano")) for (rot in 0..3) { val (q, x) = ed.newPart(ed.addBoard(Project("t", "t"), BoardType.FULL), PartDefId(id)); val p = ed.place(q, Placer(q, lib).find(q.circuit.parts.getValue(x), 30f, 9f, rot)!!.also { if (!it.ok) continue })
            for (h in p.breadboard.parts[0].leads.values) check(p.probe("CH1", h), "$id turned $rot") }
        for (e in Examples.all) { val p = e.build(lib).withNets(lib); if (p.circuit.sheets.size > 1) continue; val q = Builder(lib).all(p); val leads = q.breadboard.parts.flatMap { it.leads.values }; for (k in 0 until leads.size step 7) check(q.probe("CH1", leads[k]).probe("CH2", leads[(k + 3) % leads.size]).probe("RED", leads[(k + 5) % leads.size]), e.id) }
        println("$n probes, ${bad.size} bad\n" + bad.take(60).joinToString("\n")); assertTrue(n > 100); assertEquals(0, bad.size) }
}
