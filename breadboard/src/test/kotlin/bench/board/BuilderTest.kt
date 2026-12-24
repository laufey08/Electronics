package bench.board

import bench.library.PartLibrary
import bench.model.*
import bench.schematic.*
import kotlin.test.*

class BuilderTest {
    private val lib = PartLibrary.bundled(); private val builder = Builder(lib)
    private fun wrong(p: Project) = compareNetlists(p.circuit.intent(), p.breadboard.physicalNets(p.circuit, lib), p.breadboard.parts.mapTo(HashSet()) { it.part })

    @Test fun `every example is built on the breadboard exactly as drawn`() { val out = ArrayList<String>()
        for (e in Examples.all) { val p = e.build(lib).withNets(lib); if (p.circuit.sheets.size > 1) continue; val t = System.nanoTime(); val q = builder.all(p); val ms = (System.nanoTime() - t) / 1_000_000
            val w = wrong(q); val left = q.waiting(); out += "${e.id}: ${q.breadboard.boards.size} boards, ${q.breadboard.parts.size} parts, ${q.breadboard.jumpers.size} wires, $ms ms" + if (w.isEmpty() && left.isEmpty()) "" else "  WRONG ${w.take(3)} left ${left.map { it.refDes }}"; if (w.isEmpty()) { val o = Orbit(w = 1200f, h = 750f, pitch = 0.95f); val (lo, hi) = Scene(q, lib).extent(); val c = o.fit(lo, hi); Dump.write("build-${e.id}", listOf(Drawn(Thing.OfBoard("table"), listOf(table(0xE9EFED)))) + Scene(q, lib).all(), c.eye, c.at) } }
        println(out.joinToString("\n")); assertEquals(emptyList(), out.filter { "WRONG" in it }) }

    @Test fun `it carries on from where a person left off`() { val p = Examples.all.first { it.id == "blink" }.build(lib).withNets(lib); val ed = BoardEditor(lib); var q = ed.addBoard(p, BoardType.FULL); val u = q.waiting().first { "555" in it.definition.v }
        q = ed.place(q, Placer(q, lib).find(u, 40f, 5.5f, 2)!!); val steps = generateSequence(builder.next(q)) { builder.next(it.project) }.toList(); assertTrue(steps.none { it.thing is Thing.OfBoard }); assertEquals(emptyList(), wrong(steps.last().project)); assertEquals(q.breadboard.parts[0], steps.last().project.breadboard.parts[0], "what the person did stays")
        println(steps.joinToString("\n") { it.say }) }
}
