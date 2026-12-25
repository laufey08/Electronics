package bench.board

import bench.model.*
import bench.schematic.*

/** One thing that is not the same on the breadboard and in the schematic. */
sealed interface Difference { /** The pins it is about, to light them up. */ val pins: Set<PinRef>
    /** In the schematic only. */ data class NotBuilt(val part: PartId) : Difference { override val pins get() = emptySet<PinRef>() }
    /** On the breadboard only. */ data class NotDrawn(val part: PartId) : Difference { override val pins get() = emptySet<PinRef>() }
    /** The schematic joins these; on the breadboard they fall into [pieces]. */ data class Apart(val net: String, val pieces: List<Set<PinRef>>) : Difference { override val pins get() = pieces.flatten().toSet() }
    /** The breadboard joins these; in the schematic they are the separate nets [pieces]. */ data class Joined(val pieces: List<Set<PinRef>>) : Difference { override val pins get() = pieces.flatten().toSet() } }

/** Compares what is drawn on the main sheet with what is plugged in, and changes either side to match the other. */
class Differences(private val lib: PartSource) {
    private val ed = BoardEditor(lib); private val sheet = Editor(lib); private val sketch = Sketch(lib); private val builder = Builder(lib)
    private fun drawn(p: Project) = p.schematic.symbols.filter { it.sheet == Sheet.ROOT }.mapTo(HashSet()) { it.part }
    private fun built(p: Project) = p.breadboard.parts.mapTo(HashSet()) { it.part }
    fun list(project: Project): List<Difference> { val p = project.withNets(lib); val drawn = drawn(p); val built = built(p); val both = drawn intersect built
        fun kept(n: Netlist) = n.nets.values.map { s -> s.filterTo(LinkedHashSet()) { it.part in both } }.filter { it.isNotEmpty() }
            val real = kept(p.breadboard.physicalNets(p.circuit, lib)); val plan = kept(p.circuit.intent())
        val names = p.circuit.nets.values.filter { it.sheet == Sheet.ROOT }.flatMap { n -> n.pins.map { it to n.name } }.toMap()
        fun split(all: List<Set<PinRef>>, by: List<Set<PinRef>>): List<List<Set<PinRef>>> { val of = HashMap<PinRef, Int>(); by.forEachIndexed { i, s -> s.forEach { of[it] = i } }; return all.map { s -> s.groupBy { of[it] ?: it }.values.map { it.toSet() }.sortedByDescending { it.size } }.filter { it.size > 1 } }
        return split(real, plan).map { Difference.Joined(it) } + split(plan, real).map { Difference.Apart(names[it[0].first()] ?: "", it) } + p.waiting().map { Difference.NotBuilt(it.id) } + p.circuit.parts.keys.filter { it in built && it !in drawn }.map { Difference.NotDrawn(it) } }

    /** Pins by name, a long list cut short. */
    private fun say(p: Project, s: Set<PinRef>, most: Int = 3) = s.take(most).joinToString(", ") { p.said(it, lib) } + if (s.size > most) " and ${s.size - most} more" else ""
    fun say(p: Project, d: Difference): String = when (d) { is Difference.NotBuilt -> "${p.circuit.parts[d.part]?.refDes} is drawn, but not on the breadboard"; is Difference.NotDrawn -> "${p.circuit.parts[d.part]?.refDes} is on the breadboard, but not drawn"
        is Difference.Apart -> "${say(p, d.pieces.last())} should be joined to ${say(p, d.pieces.dropLast(1).flatten().toSet())}, but ${if (d.pieces.size > 2) "they are in ${d.pieces.size} pieces" else "is not"}"; is Difference.Joined -> "${say(p, d.pieces.last())} touches ${say(p, d.pieces.dropLast(1).flatten().toSet())}, but the schematic keeps them apart" }

    /** The project with the breadboard changed to match the schematic, or null when there is no room for it. */
    fun board(p: Project, d: Difference): Project? { val n = p.withNets(lib); val q = when (d) {
        is Difference.NotBuilt -> { var q = n; repeat(3) { q = builder.place(q, d.part)?.project ?: return null; if (d.part in built(q)) return@repeat }; if (d.part in built(q)) wired(q, n.nets(listOf(d.part))) else return null }
        is Difference.NotDrawn -> ed.lift(n, d.part)
        is Difference.Apart -> wired(n, setOf(d.net))
        is Difference.Joined -> apart(n, d) }; return q?.takeIf { better(n, it, d) } }
    /** The project with the schematic changed to match the breadboard. */
    fun sheet(p: Project, d: Difference): Project? { val n = p.withNets(lib); val q = when (d) {
        is Difference.NotBuilt -> sheet.delete(n, n.schematic.symbols.filter { it.part == d.part }.mapTo(HashSet<Item>()) { Item.Sym(it.part, it.unit) })
        is Difference.NotDrawn -> draw(n, listOf(d.part))
        is Difference.Apart -> sketch.separate(n, d.pieces)
        is Difference.Joined -> sketch.connect(n, d.pins) }; return q?.withNets(lib)?.takeIf { better(n, it, d) } }
    /** Everything that is only on the breadboard, drawn and joined as it is there. */
    fun drawAll(p: Project): Project? { val n = p.withNets(lib); val todo = n.circuit.parts.keys.filter { it in built(n) && it !in drawn(n) }; if (todo.isEmpty()) return null; return draw(n, todo).withNets(lib) }
    /** Changes one side until nothing is left that can be changed. It adds what is missing there, but takes no part away: that is for a person to say. */
    fun match(p: Project, board: Boolean): Project { var q = if (board) p else drawAll(p) ?: p; repeat(200) { q = list(q).filter { it !is Difference.NotDrawn && (board || it !is Difference.NotBuilt) }.firstNotNullOfOrNull { if (board) board(q, it) else sheet(q, it) } ?: return q }; return q }
    private fun draw(p: Project, parts: List<PartId>): Project { val known = drawn(p) + parts; val want = p.breadboard.physicalNets(p.circuit, lib).nets.values.map { s -> s.filterTo(LinkedHashSet()) { it.part in known } }.filter { s -> s.any { it.part in parts } }
        // Where the two sides differ already, only one of the nets is joined; the other difference stays on the list.
        val nets = p.circuit.nets.values.filter { it.sheet == Sheet.ROOT }.flatMap { n -> n.pins.map { it to n.id } }.toMap(); return sketch.draw(p, parts, want.map { s -> val first = s.firstOrNull { it.part !in parts }?.let(nets::get); s.filterTo(LinkedHashSet()) { it.part in parts || nets[it] == first } }) }
    /** The difference is gone and no pin is wrong that was right before. */
    private fun better(a: Project, b: Project, d: Difference): Boolean { val now = list(b); return d !in now && now.count { it is Difference.Joined } <= list(a).count { it is Difference.Joined } }

    private fun Project.nets(parts: Collection<PartId>) = circuit.nets.values.filter { n -> n.sheet == Sheet.ROOT && n.pins.any { it.part in parts } }.mapTo(LinkedHashSet()) { it.name }
    private fun wired(p: Project, nets: Set<String>): Project { var q = p; repeat(200) { q = builder.wire(q, nets)?.project ?: return q }; return q }
    /** Takes away as few wires as separate the nets again. Parts that sit in one strip with another net move elsewhere. */
    private fun apart(p: Project, d: Difference.Joined): Project? { val bench = Bench(p.breadboard); fun strip(h: Hole): Any = bench.strip(h) ?: h
        val net = HashMap<PinRef, Int>(); d.pieces.forEachIndexed { i, s -> s.forEach { net[it] = i } }; val on = HashMap<Any, HashSet<Int>>(); val parts = HashMap<Any, HashSet<PartId>>()
        fun pins(b: BbPart) = p.circuit.parts[b.part]?.let { x -> lib.of(p.circuit, x)?.physical(x)?.pads }.orEmpty().let { map -> b.leads.mapNotNull { (pad, h) -> map[pad]?.let { PinRef(b.part, it) to strip(h) } } }
        val uf = UnionFind<Any>(); for (b in p.breadboard.parts) for ((pin, s) in pins(b)) net[pin]?.let { on.getOrPut(s) { HashSet() } += it; parts.getOrPut(s) { HashSet() } += b.part }
        val bad = on.filterValues { it.size > 1 }.keys; val move = LinkedHashSet<PartId>(); for (s in bad) { val here = parts.getValue(s).sortedBy { id -> p.breadboard.parts.first { it.part == id }.let { if (it.locked) 1000 else it.leads.size } }; if (p.breadboard.parts.any { it.locked && it.part in here.take(1) }) return null
            // The smallest parts leave until one net is left.
            var left = here.filter { it !in move }; while (left.flatMap { id -> pins(p.breadboard.parts.first { it.part == id }).filter { it.second == s }.mapNotNull { net[it.first] } }.toSet().size > 1) { move += left.first(); left = left.drop(1) } }
        var q = move.fold(p) { a, id -> a.copy(breadboard = a.breadboard.without(setOf(id))) }; on.clear(); for (b in q.breadboard.parts) for ((pin, s) in pins(b)) { net[pin]?.let { on.getOrPut(uf.find(s)) { HashSet() } += it } }
        // Two pads of one pin are joined inside the part.
        for (b in q.breadboard.parts) pins(b).groupBy({ it.first }, { it.second }).values.forEach { l -> l.zipWithNext().forEach { (a, c) -> val n = on[uf.find(a)].orEmpty() + on[uf.find(c)].orEmpty(); uf.join(a, c); on[uf.find(a)] = n.toHashSet() } }
        val gone = HashSet<String>(); fun same(j: Jumper) = on[uf.find(strip(j.a))]?.takeIf { it.isNotEmpty() } == on[uf.find(strip(j.b))]
        for (j in q.breadboard.jumpers.sortedBy { !same(it) }) { val a = uf.find(strip(j.a)); val b = uf.find(strip(j.b)); val n = on[a].orEmpty() + on[b].orEmpty(); if (a != b && n.size > 1) gone += j.id else { uf.join(a, b); on[uf.find(a)] = n.toHashSet() } }
        q = gone.fold(q) { a, id -> ed.unwire(a, id) }; for (id in move) { var t = 0; while (id !in built(q) && t++ < 3) q = builder.place(q, id)?.project ?: return null }
        return wired(q, d.pieces.flatten().mapNotNull { x -> p.circuit.nets.values.firstOrNull { it.sheet == Sheet.ROOT && x in it.pins }?.name }.toSet() + q.nets(move)) }
}
