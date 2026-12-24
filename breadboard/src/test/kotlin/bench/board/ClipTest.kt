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
}
