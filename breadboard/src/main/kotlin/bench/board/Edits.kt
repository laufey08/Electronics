package bench.board

import bench.model.*
import kotlin.math.roundToInt

/** Every change to the breadboard, as project in, project out. The schematic is never touched here. */
class BoardEditor(private val lib: PartSource) {
    private fun Project.bb(f: (BreadboardLayout) -> BreadboardLayout) = copy(breadboard = f(breadboard))
    private fun fresh(prefix: String, used: Set<String>) = generateSequence(1) { it + 1 }.map { "$prefix$it" }.first { it !in used }

    /** Puts a board where there is room: below the others. */
    /** Any number of boards. A new one clicks onto the others, to the right or in front, wherever the whole bench stays most compact. */
    fun addBoard(p: Project, type: BoardType): Project { val l = p.breadboard.boards; val b = Board(fresh("board", l.mapTo(HashSet()) { it.id }), type, l.lastOrNull()?.x ?: 0, 0); fun with(n: Board) = p.bb { it.copy(boards = l + n) }
        fun fits(n: Board) = l.none(n::overlaps) && clear(with(n), n)
        fun size(n: Board): Float { val a = l + n; return maxOf(a.maxOf { it.x + it.type.right } - a.minOf { it.x + it.type.left }, 1.4f * (a.maxOf { it.y + it.type.front } - a.minOf { it.y + it.type.back })) }
        val near = l.flatMap { o -> listOf(b.copy(x = o.x, y = o.y + (o.type.front - type.back).roundToInt()), b.copy(x = o.x + (o.type.right - type.left).roundToInt(), y = o.y)) }.filter(::fits).minByOrNull(::size)
        // Things on the table are in the way everywhere: go forward until there is room.
        return with(near ?: generateSequence(b.copy(y = l.maxOfOrNull { (it.y + it.type.front - type.back).roundToInt() } ?: 0)) { it.copy(y = it.y + 5) }.first(::fits)) }
    /** Things on the table must not end up under a board. */
    private fun clear(p: Project, b: Board): Boolean { val pl = Placer(p, lib); return p.breadboard.parts.none { x -> val s = p.circuit.parts[x.part]?.let(pl::shape); s?.legs is Free && b.covers(x.x.toFloat(), x.y.toFloat(), maxOf(s.size.x, s.size.z) / 2 / PITCH) } }
    /** Moves a board with everything plugged into it. Null when it would lie on something. */
    fun moveBoard(p: Project, id: String, x: Int, y: Int): Project? { val b = p.breadboard.boards.firstOrNull { it.id == id } ?: return null; val n = snapBoard(b.copy(x = x, y = y), p.breadboard.boards - b) ?: return null
        val q = p.bb { l -> l.copy(boards = l.boards.map { if (it.id == id) n else it }, jumpers = l.jumpers.map { j -> if (j.a.board == id && j.b.board == id) j.copy(bends = j.bends.map { Pt(it.x + n.x - b.x, it.y + n.y - b.y) }) else j }) }; if (b.locked || !clear(q, n)) return null
        // Stiff parts and short leads that bridge two boards would be torn off.
        val torn = p.breadboard.parts.any { x2 -> val on = x2.leads.values.map { it.board }.toSet(); id in on && on.size > 1 }; return q.takeIf { !torn || n == b } }
    fun split(p: Project, id: String) = p.bb { l -> l.copy(boards = l.boards.map { if (it.id == id) it.copy(splitRails = !it.splitRails) else it }) }
    /** Takes a board away; what was plugged into it comes off too. */
    fun removeBoard(p: Project, id: String): Project { val q = p.breadboard.parts.filter { b -> b.leads.values.any { it.board == id } }.fold(p) { a, b -> lift(a, b.part) }; return q.bb { l -> l.copy(boards = l.boards.filter { it.id != id }, jumpers = l.jumpers.filter { it.a.board != id && it.b.board != id }, probes = l.probes.filter { it.at.board != id }) } }

    /** Takes several parts off, with the wires that ran only between them. */
    fun liftAll(p: Project, ids: Set<PartId>): Project { val w = p.breadboard.among(ids).filter { !it.a.onRail && !it.b.onRail }.mapTo(HashSet()) { it.id }; return ids.fold(p.bb { l -> l.copy(jumpers = l.jumpers.filter { it.id !in w }) }, ::lift) }
    /** Puts moved parts where [b] says. */
    fun moveAll(p: Project, b: Batch): Project { val at = b.parts.associateBy { it.part }; val w = b.jumpers.associateBy { it.id }; return p.bb { l -> l.copy(parts = l.parts.map { at[it.part] ?: it }, jumpers = l.jumpers.map { w[it.id] ?: it }) } }

    fun note(p: Project, text: String, x: Int, y: Int, part: PartId? = null, color: Int = 0): Pair<Project, String> { val id = fresh("n", p.breadboard.notes.mapTo(HashSet()) { it.id }); return p.bb { it.copy(notes = it.notes + BenchNote(id, text.take(1000), x, y, part, color)) } to id }
    /** Changes a note, or, with null, takes it away. */
    fun note(p: Project, id: String, f: (BenchNote) -> BenchNote?) = p.bb { l -> l.copy(notes = l.notes.mapNotNull { if (it.id == id) f(it) else it }) }

    /** Holds things where they are, or lets them go. A part on a board that moves still goes along in its holes. */
    fun lock(p: Project, things: Set<Thing>, on: Boolean): Project = p.bb { l -> l.copy(parts = l.parts.map { if (Thing.OfPart(it.part) in things) it.copy(locked = on) else it }, boards = l.boards.map { if (Thing.OfBoard(it.id) in things) it.copy(locked = on) else it }) }

    /** A new part that so far exists only on the breadboard. */
    fun newPart(p: Project, def: PartDefId, values: Map<String, String> = emptyMap()): Pair<Project, PartId> { val d = requireNotNull(lib.of(p.circuit, Part(PartId(""), "", def))) { "This part is not in the library" }; val refs = p.circuit.parts.values.mapTo(HashSet()) { it.refDes.uppercase() }
        val id = PartId(fresh("b", p.circuit.parts.keys.mapTo(HashSet()) { it.v })); val part = Part(id, fresh(d.prefix, refs), def, values = values); return p.copy(circuit = p.circuit.copy(parts = p.circuit.parts + (id to part))) to id }
    fun place(p: Project, s: Spot): Project { require(s.ok); return p.bb { l -> l.copy(parts = l.parts.filter { it.part != s.part.part } + s.part) } }
    /** Takes a part off the breadboard. It stays in the project when the schematic has it. */
    fun lift(p: Project, id: PartId): Project { val q = p.bb { it.without(setOf(id)) }
        return if (p.schematic.symbols.any { it.part == id }) q else q.copy(circuit = q.circuit.copy(parts = q.circuit.parts - id)) }

    /** Some bodies have changed since the first versions, such as the Arduino, which used to be plugged in like a chip. Such a part is put down again nearby, or beside the board. */
    fun refit(p: Project): Project = Placer(p, lib).let { old -> p.breadboard.parts.filter { !old.fits(it) }.fold(p) { q, b -> val part = q.circuit.parts.getValue(b.part); val at = old.where(b); val r = q.bb { it.without(setOf(b.part)) }; val pl = Placer(r, lib)
        val s = pl.find(part, at.x, at.z, at.rot, 8)?.takeIf { it.ok } ?: pl.table(part).takeIf { pl.shape(part)?.legs is Free }; if (s == null) lift(q, b.part) else place(r, Spot(s.part.copy(locked = b.locked))) } }

    /** Another package has other pins: the part is put down again in the same place, or comes off when it no longer fits. */
    fun repack(p: Project, id: PartId, pkg: String): Project { val part = p.circuit.parts.getValue(id).copy(pkg = pkg); val q = p.copy(circuit = p.circuit.copy(parts = p.circuit.parts + (id to part))); val b = p.breadboard.parts.firstOrNull { it.part == id } ?: return q; val at = Placer(p, lib).where(b)
        val s = Placer(q, lib).find(part, at.x, at.z, at.rot) ?: return q; return if (s.ok) q.bb { l -> l.without(setOf(id)).let { it.copy(parts = it.parts + s.part.copy(locked = b.locked)) } } else q.bb { it.without(setOf(id)) } }

    /** Lays a wire. Null when both ends are the same hole or one is taken. */
    fun wire(p: Project, a: Hole, b: Hole, colour: Int): Project? { val used = p.breadboard.jumpers.flatMapTo(HashSet()) { listOf(it.a, it.b) } + p.breadboard.parts.flatMap { it.leads.values }; if (a == b || listOf(a, b).any { !it.board.startsWith(ON_TABLE) && it in used }) return null
        val id = fresh("w", p.breadboard.jumpers.mapTo(HashSet()) { it.id }); return p.bb { it.copy(jumpers = it.jumpers + Jumper(id, a, b, colour)) } }
    fun moveEnd(p: Project, id: String, first: Boolean, to: Hole): Project { val j = p.breadboard.jumpers.firstOrNull { it.id == id } ?: return p; val n = if (first) j.copy(a = to) else j.copy(b = to); return if (n.a == n.b) p else p.bb { l -> l.copy(jumpers = l.jumpers.map { if (it.id == id) n else it }) } }
    fun bend(p: Project, id: String, bends: List<Pt>) = p.bb { l -> l.copy(jumpers = l.jumpers.map { if (it.id == id) it.copy(bends = bends) else it }) }
    fun raise(p: Project, id: String, height: Int) = p.bb { l -> l.copy(jumpers = l.jumpers.map { if (it.id == id) it.copy(height = height.coerceIn(1, 40)) else it }) }
    fun paint(p: Project, id: String, colour: Int) = p.bb { l -> l.copy(jumpers = l.jumpers.map { if (it.id == id) it.copy(color = colour) else it }) }
    fun unwire(p: Project, id: String) = p.bb { l -> l.copy(jumpers = l.jumpers.filter { it.id != id }) }
}

/** What a hole or terminal is joined to, for the coloured glow around a strip: every hole and pin of its net. */
fun Project.touching(h: Hole, lib: PartSource): Set<Hole> { val uf = UnionFind<Any>(); val b = Bench(breadboard); fun s(x: Hole): Any = b.strip(x) ?: x
    breadboard.jumpers.forEach { uf.join(s(it.a), s(it.b)) }; val here = uf.find(s(h)); val strips = breadboard.boards.flatMap { d -> d.type.rows.flatMap { r -> (1..d.type.columns).map { Hole(d.id, r, it) } }.filter { d.strip(it) != null } }
    // Two pads of one part with the same terminal, such as the legs of a push button, are one piece of metal.
    breadboard.parts.forEach { p -> val part = circuit.parts[p.part] ?: return@forEach; val map = lib.of(circuit, part)?.physical(part)?.pads ?: return@forEach; p.leads.entries.groupBy { map[it.key] }.forEach { (t, l) -> if (t != null) l.zipWithNext().forEach { (x, y) -> uf.join(s(x.value), s(y.value)) } } }
    val root = uf.find(here); return strips.filterTo(LinkedHashSet()) { uf.find(s(it)) == root } + breadboard.parts.flatMap { it.leads.values }.filter { uf.find(s(it)) == root } }
