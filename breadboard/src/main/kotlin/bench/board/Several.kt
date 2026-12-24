package bench.board

import bench.model.*
import kotlin.math.*

/** Several parts at a place, with the wires that hang on them. [why] says what stops them. */
class Batch(val parts: List<BbPart>, val jumpers: List<Jumper>, val why: String? = null, val warn: String? = null) { val ok get() = why == null }

/** Carries several parts as one. [from] is where they are now: the project itself when they are moved, or a clipboard when they are copied. [to] is the bench they go to, without them, but with their names. */
class Mover private constructor(private val from: Project, private val to: Project, private val lib: PartSource, private val parts: List<BbPart>, private val wires: List<Tied>) {
    /** One end of a wire: on a pin that comes along, in a rail or anywhere else, where it stays. */
    private class End(val hole: Hole, val pin: Pair<PartId, String>?)
    private class Tied(val j: Jumper, val a: End, val b: End)
    private val there = Bench(from.breadboard); private val here = Bench(to.breadboard); private val placer = Placer(to, lib)
    private val spots = parts.flatMap { b -> b.leads.values.mapNotNull { there.cell(it) }.ifEmpty { listOf(Cell(b.x, b.y)) } }
    /** The middle, in whole holes: around it everything turns. */
    val middle = Cell((spots.minOf { it.x } + spots.maxOf { it.x }) / 2, (spots.minOf { it.z } + spots.maxOf { it.z }) / 2)
    /** From the middle to the far corner, in holes. */
    val reach = spots.maxOf { hypot((it.x - middle.x).toFloat(), (it.z - middle.z).toFloat()) }

    /** The nearest place where everything fits. Points are in holes. */
    fun at(x: Float, z: Float, rot: Int, search: Int = 3): Batch { val near = Cell(x.roundToInt(), z.roundToInt()); var first: Batch? = null
        for (c in (-search..search).flatMap { a -> (-search..search).map { near + Cell(a, it) } }.sortedBy { hypot(it.x - x, it.z - z) }) { val b = exactly(c, rot); if (b.ok) return b; if (first == null) first = b }; return first!! }
    private fun exactly(c: Cell, rot: Int): Batch { fun go(q: Cell) = c + (q - middle).turned(rot)
        var why: String? = null; var warn: String? = null
        val placed = parts.map { b -> val part = to.circuit.parts.getValue(b.part); val cells = b.leads.values.map { there.cell(it) }
            if (cells.any { it == null }) { val at = go(Cell(b.x, b.y)); val s = placer.find(part, at.x.toFloat(), at.z.toFloat(), b.rot + rot); why = why ?: s?.why; s?.part ?: b }
            else { val s = placer.onto(part, b.leads.keys.toList(), cells.map { go(it!!) }); why = why ?: s.why; warn = warn ?: s.warn; s.part } }
        if (why != null) return Batch(placed, emptyList(), why)
        // The ends of wires go into free holes of the strip where their pin is now, as near as possible to where they were.
        val now = Bench(to.breadboard.copy(parts = to.breadboard.parts + placed)); val used = now.used.keys.toHashSet(); val under = placer.with(placed); val leads = placed.associate { it.part to it.leads }
        fun free(like: Hole, aim: Cell): Hole? { if (like.board.startsWith(ON_TABLE)) return like; val b = to.breadboard.boards.firstOrNull { it.id == like.board } ?: return null; val s = b.strip(like); return b.type.rows.flatMap { r -> (1..b.type.columns).map { Hole(b.id, r, it) } }.filter { b.strip(it) == s && it !in used && b.cell(it) !in under }.minByOrNull { val d = b.cell(it) - aim; abs(d.x) + abs(d.z) }?.also { used += it } }
        val out = wires.map { w -> fun end(e: End, o: End): Hole? = if (e.pin != null) free(leads.getValue(e.pin.first).getValue(e.pin.second), go(there.cell(e.hole) ?: Cell(0, 0))) else if (from === to || from.id == to.id) e.hole else { val at = leads.getValue(o.pin!!.first).getValue(o.pin.second); val b = to.breadboard.boards.firstOrNull { it.id == at.board }?.takeIf { it.type.hasRails } ?: to.breadboard.boards.firstOrNull { it.type.hasRails }; b?.let { x -> val aim = go(there.cell(e.hole)!!); (1..x.type.columns).map { Hole(x.id, e.hole.row, it) }.filter { x.strip(it) != null && it !in used }.minByOrNull { abs(x.cell(it).x - aim.x) }?.also { used += it } } }
            val a = end(w.a, w.b); val b = end(w.b, w.a); if (a == null || b == null) return Batch(placed, emptyList(), "There is no free hole left for one of the wires here")
            w.j.copy(a = a, b = b, bends = if (w.a.pin != null && w.b.pin != null) w.j.bends.map { q -> go(Cell(q.x, q.y)).let { Pt(it.x, it.z) } } else if (from.id == to.id) w.j.bends else emptyList()) }
        return Batch(placed, out, null, warn) }
    /** Where the parts would be, on the bench. */
    fun with(b: Batch): Project = to.copy(breadboard = to.breadboard.copy(parts = to.breadboard.parts + b.parts, jumpers = to.breadboard.jumpers + b.jumpers))

    companion object {
        private fun tied(l: BreadboardLayout, ids: Set<PartId>, all: Boolean): List<Tied> { val b = Bench(l); fun metal(h: Hole): Any = b.strip(h) ?: h
            val on = HashMap<Any, Pair<PartId, String>>(); for (p in l.parts) if (p.part in ids) for ((pad, h) in p.leads) if (!h.onRail) on.putIfAbsent(metal(h), p.part to pad)
            return (if (all) l.jumpers else l.among(ids)).map { j -> Tied(j, End(j.a, on[metal(j.a)]), End(j.b, on[metal(j.b)])) }.filter { it.a.pin != null || it.b.pin != null } }
        /** For parts that are moved. Wires to other things stretch along. */
        fun move(p: Project, lib: PartSource, ids: Set<PartId>): Mover? { val parts = p.breadboard.parts.filter { it.part in ids }; if (parts.isEmpty()) return null; val w = tied(p.breadboard, ids, true); val moved = w.mapTo(HashSet()) { it.j.id }
            return Mover(p, p.copy(breadboard = p.breadboard.copy(parts = p.breadboard.parts - parts.toSet(), jumpers = p.breadboard.jumpers.filter { it.id !in moved })), lib, parts, w) }
        /** For copies. [q] already knows the new parts, [names] says which is which. */
        fun copy(q: Project, clip: Project, lib: PartSource, names: Map<PartId, PartId>): Mover? { val l = clip.breadboard; val parts = l.parts.filter { it.part in names }; if (parts.isEmpty()) return null; val used = q.breadboard.jumpers.mapTo(HashSet()) { it.id }
            fun Hole.named() = if (!board.startsWith(ON_TABLE)) this else names[PartId(board.removePrefix(ON_TABLE))]?.let { copy(board = ON_TABLE + it.v) } ?: this
            val n = l.copy(parts = parts.map { b -> b.copy(part = names.getValue(b.part), locked = false, leads = b.leads.mapValues { it.value.named() }) }, jumpers = l.only(names.keys).jumpers.map { j -> j.copy(id = generateSequence(1) { it + 1 }.map { "w$it" }.first(used::add), a = j.a.named(), b = j.b.named()) })
            val from = clip.copy(id = "clip", circuit = q.circuit, breadboard = n); return Mover(from, q, lib, n.parts, tied(n, n.parts.mapTo(HashSet()) { it.part }, true)) }
    }
}
