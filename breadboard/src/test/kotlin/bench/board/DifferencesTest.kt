package bench.board

import bench.library.PartLibrary
import bench.model.*
import bench.schematic.*
import kotlin.random.Random
import kotlin.test.*

class DifferencesTest {
    private val lib = PartLibrary.bundled(); private val diff = Differences(lib); private val ed = BoardEditor(lib)
    private val examples = Examples.all.map { it.id to it.build(lib).withNets(lib) }.filter { it.second.circuit.sheets.size == 1 }.map { (id, p) -> id to Builder(lib).all(p) }
    private fun Project.ref(id: PartId) = circuit.parts.getValue(id).refDes
    /** Removes differences one after the other until none is left. */
    private fun mend(name: String, start: Project, fix: (Project, Difference) -> Project?): String? { var p = start; for (k in 0..40) { val l = diff.list(p); if (l.isEmpty()) return null; p = l.firstNotNullOfOrNull { fix(p, it) } ?: return "$name: stuck at ${l.map { diff.say(p, it) }}" }; return "$name: no end, ${diff.list(p).map { diff.say(p, it) }}" }

    @Test fun `nothing is reported when both sides agree`() { for ((id, p) in examples) assertEquals(emptyList(), diff.list(p), id) }

    @Test fun `it names the pins`() { val p = examples.first { it.first == "rc" }.second; val q = ed.unwire(p, p.breadboard.jumpers.last().id); val l = diff.list(q); println(l.map { diff.say(q, it) }); assertEquals(1, l.size); assertTrue(l[0] is Difference.Apart)
        val c = p.circuit.parts.values.first { it.refDes == "C1" }.id; val off = ed.lift(p, c); println(diff.list(off).map { diff.say(off, it) }); assertEquals(listOf<Difference>(Difference.NotBuilt(c)), diff.list(off).filter { it is Difference.NotBuilt }) }

    /** Wires are pulled out, laid wrongly and parts taken off, then each side is mended to match the other. */
    @Test fun `either side can be mended`() { val bad = ArrayList<String>(); var seen = 0; var slow = 0L
        for ((id, p) in examples) for (seed in 1..10) { val r = Random(seed); var q = p; val free = Bench(p.breadboard).let { b -> p.breadboard.boards.flatMap { d -> d.type.rows.flatMap { row -> (1..d.type.columns).map { Hole(d.id, row, it) } } }.filter { b.strip(it) != null && it !in b.used } }
            if (seed % 2 == 0) q.breadboard.jumpers.randomOrNull(r)?.let { q = ed.unwire(q, it.id) }; if (seed != 1) { val used = p.breadboard.parts.flatMap { it.leads.values }.mapNotNull { Bench(p.breadboard).strip(it) }.toSet(); val near = free.filter { Bench(p.breadboard).strip(it) in used }; if (near.isNotEmpty()) repeat(1 + r.nextInt(2)) { ed.wire(q, near.random(r), near.random(r), 2)?.let { q = it } } }; if (seed == 1 || seed == 3) q = q.copy(breadboard = q.breadboard.without(setOf(q.breadboard.parts.random(r).part)))
            val l = diff.list(q); seen += l.size; for (d in l) assertTrue(diff.say(q, d).length > 10); val t = System.nanoTime(); mend("$id $seed board", q, diff::board)?.let { bad += it }; mend("$id $seed sheet", q, diff::sheet)?.let { bad += it }; diff.list(diff.match(q, true)).let { if (it.isNotEmpty()) bad += "$id $seed match: $it" }; diff.match(q, false).let { x -> if (diff.list(x).any { it !is Difference.NotBuilt }) bad += "$id $seed match sheet"; assertEquals(q.circuit.parts.keys, x.circuit.parts.keys) }; slow = maxOf(slow, (System.nanoTime() - t) / 1_000_000) }
        println("$seen differences, slowest $slow ms"); assertTrue(seen > 40); assertEquals(emptyList(), bad) }

    @Test fun `a part in the wrong strip moves`() { val p = examples.first { it.first == "ce" }.second; val id = p.circuit.parts.values.first { it.refDes == "R3" }.id; val b = p.breadboard.parts.first { it.part == id }; val other = p.breadboard.parts.first { p.ref(it.part) == "Q1" }.leads.values.toList(); val bench = Bench(p.breadboard); val s = other.map { bench.strip(it) }
        val to = p.breadboard.boards.flatMap { d -> d.type.rows.flatMap { row -> (1..d.type.columns).map { Hole(d.id, row, it) } } }.first { bench.strip(it) == s[1] && it !in bench.used }; val q = p.copy(breadboard = p.breadboard.copy(parts = p.breadboard.parts.map { if (it.part == id) b.copy(leads = b.leads.mapValues { (k, h) -> if (k == b.leads.keys.first()) to else h }) else it }))
        val l = diff.list(q); println(l.map { diff.say(q, it) }); assertTrue(l.any { it is Difference.Joined }, "$l"); assertNull(mend("ce", q, diff::board)); assertNull(mend("ce", q, diff::sheet)) }

    @Test fun `a schematic comes from the breadboard alone`() { for ((id, p) in examples) { val bare = p.copy(schematic = SchematicLayout(), circuit = p.circuit.copy(nets = emptyMap())); val q = diff.drawAll(bare)!!; assertEquals(emptyList(), diff.list(q), id); assertEquals(p.breadboard, q.breadboard); assertNull(diff.drawAll(q)) } }
}
