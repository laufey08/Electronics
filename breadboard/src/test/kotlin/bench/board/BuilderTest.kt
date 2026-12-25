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

    /** Two of a kind, joined pin by pin: every pin has to stay within reach of a wire, wherever its body lies. */
    @Test fun `every part of the library can be wired`() { val ed = Editor(lib); val bad = ArrayList<String>(); var n = 0; val t = System.nanoTime()
        for (d in lib.parts.values) { if (d.units.isEmpty() || d.packages.isEmpty()) continue; var p = Project("x", "x"); repeat(2) { p = ed.place(p, d.id, Placement(Pt(0, 0))).first }; val (a, b) = p.circuit.parts.values.toList()
            val real = lib.of(p.circuit, a)?.physical(a)?.pads?.values?.filterNotNull()?.distinct().orEmpty()
            p = p.copy(circuit = p.circuit.copy(nets = real.mapIndexed { i, x -> NetId("n$i") to Net(NetId("n$i"), "n$i", Sheet.ROOT, setOf(PinRef(a.id, x), PinRef(b.id, x))) }.toMap()))
            val q = builder.all(p); n++; val w = compareNetlists(p.circuit.intent(), q.breadboard.physicalNets(q.circuit, lib), q.breadboard.parts.mapTo(HashSet()) { it.part }); if (w.isNotEmpty() || q.waiting().isNotEmpty()) bad += "${d.id.v}: ${q.breadboard.parts.size} on ${q.breadboard.boards.size}, ${w.size} pins wrong ${w.take(2).map { it.pin.terminal.v }}" }
        println("$n kinds, ${(System.nanoTime() - t) / 1_000_000_000} s, ${bad.size} bad"); println(bad.joinToString("\n")); assertEquals(emptyList(), bad) }
    @Test fun `closed holes are the same whether found at once or part by part`() { val b = Builder(lib); for (id in listOf("ce", "mic", "blink", "barrier")) { var p = Examples.all.first { it.id == id }.build(lib).withNets(lib); var last: Placer? = null; while (true) { p = b.next(p)?.project ?: break; val x = Placer(p, lib, last); Placer(p, lib).every.let { e -> assertEquals(emptyList(), (e - x.every).map { "missing $it" } + (x.every - e).map { "extra $it" }, "$id after ${p.breadboard.parts.size} parts: ${p.breadboard.parts.lastOrNull()}") }; last = x } } }
}
