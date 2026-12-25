package bench.board

import bench.library.PartLibrary
import bench.model.*
import bench.schematic.*
import kotlin.test.*

class SinkTest {
    private val lib = PartLibrary.bundled(); private val builder = Builder(lib); private val ed = BoardEditor(lib)
    private fun wrong(p: Project) = compareNetlists(p.circuit.intent(), p.breadboard.physicalNets(p.circuit, lib), p.breadboard.parts.mapTo(HashSet()) { it.part })
    private fun show(name: String, p: Project) { val o = Orbit(w = 1200f, h = 750f, pitch = 0.95f); val (lo, hi) = Scene(p, lib).extent(); val c = o.fit(lo, hi); Dump.write(name, listOf(Drawn(Thing.OfBoard("table"), listOf(table(0xE9ECEB)))) + Scene(p, lib).all(), c.eye, c.at) }

    @Test fun `a solder board joins what the half-size breadboard joins`() { val a = Board("b", BoardType.HALF, 0, 0); val b = a.copy(type = BoardType.SOLDER)
        for (r in BoardType.HALF.rows) for (c in 1..30) assertEquals(a.strip(Hole("b", r, c)), b.strip(Hole("b", r, c))); assertEquals(400, b.type.rows.sumOf { r -> (1..30).count { b.strip(Hole("b", r, it)) != null } })
        val p = builder.all(ed.addBoard(Examples.all.first { it.id == "blink" }.build(lib).withNets(lib), BoardType.SOLDER)); assertEquals(emptyList(), wrong(p)); assertEquals(listOf(BoardType.SOLDER), p.breadboard.boards.map { it.type }); show("solder", p) }

    @Test fun `power parts keep their place and their wires with every heatsink`() { for (id in listOf("lm317", "psu")) for (s in Sink.entries) { var p = Examples.all.first { it.id == id }.build(lib).withNets(lib); var n = 0
        p = p.copy(circuit = p.circuit.copy(parts = p.circuit.parts.mapValues { (_, x) -> if (Sink.fits(lib.of(p.circuit, x)?.physical(x)?.id ?: "")) x.copy(values = x.values + (Sink.KEY to s.name)).also { n++ } else x })); assertTrue(n > 0, id)
        val q = builder.all(p); assertEquals(emptyList(), wrong(q), "$id $s"); assertEquals(emptyList(), q.waiting().map { it.refDes }); if (s == Sink.MEDIUM) show("sink-$id", q)
        val x = q.circuit.parts.values.first { Sink.KEY in it.values }; val shape = shapeOf(lib.of(q.circuit, x)!!, x); assertTrue(shape.size.z > s.d && shape.size.y > s.h) } }
}
