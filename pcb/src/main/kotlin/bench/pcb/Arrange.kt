package bench.pcb

import bench.model.*
import kotlin.math.*

/**
 * Finds places for parts. The part with the most pins goes to the middle; each next one goes where its connections become
 * shortest, in the best of four directions. Then every part is taken up and put down again a few times, now that the others are there.
 * Connectors go to the rim, with their opening outwards.
 */
class Arrange(private val p: Project, private val lib: PartSource, /** Places these again, besides the parts that have no place yet. */ private val again: Set<PartId> = emptySet()) {
    private val view = BoardView(p, lib); private val step = mm(0.635)
    private class Item(val id: PartId, val fp: Footprint, val pads: List<Pair<Int, Nm>>, val rim: Boolean, val out: Nm?, val room: Long, var at: PcbPart?, val fixed: Boolean) { var box = Box(0, 0, 0, 0) }
    private val nets = view.nets.values.filter { it.pins.size > 1 }.withIndex().associate { (i, n) -> n.id to i }; private val weight = DoubleArray(nets.size).also { w -> view.nets.values.forEach { n -> nets[n.id]?.let { w[it] = if (n.pins.size > 5) 0.3 else 1.0 } } }
    private fun spin(n: Nm, q: Int) = when (q) { 0 -> n; 1 -> Nm(n.y, -n.x); 2 -> Nm(-n.x, -n.y); else -> Nm(-n.y, n.x) } // against the clock, as Placed.on
    private fun spin(b: Box, q: Int) = listOf(spin(Nm(b.l, b.t), q), spin(Nm(b.r, b.b), q)).let { (a, c) -> Box(min(a.x, c.x), min(a.y, c.y), max(a.x, c.x), max(a.y, c.y)) }
    private val items: List<Item> = run { val here = view.byPart; boardParts(p, lib).map { part -> val def = lib.of(p.circuit, part)!!; val fp = Footprints.of(def, part)!!; val pins = def.physical(part).pads; val at = here[part.id]?.at; val keep = at != null && (at.locked || part.id !in again)
        val centre = fp.pads.filter { it.plated }.let { l -> Nm(l.sumOf { it.x } / l.size, l.sumOf { it.y } / l.size) }; val rim = RIM.containsMatchIn(fp.id) || fp.trust == Trust.LEADS
        Item(part.id, fp, fp.pads.mapNotNull { d -> val t = pins[d.number] ?: return@mapNotNull null; nets[view.net(PinRef(part.id, t))]?.let { it to Nm(d.x, d.y) } }, rim, if (rim && hypot(centre.x.toDouble(), centre.y.toDouble()) > mm(2.0)) Nm(-centre.x, -centre.y) else null, mm(0.4) + min(fp.pads.size, 32) * mm(0.03), if (keep) at else null, keep) } }
    private val board = view.outline?.let(::polygon); private val area = view.outline?.let { o -> Box(o.minOf { it.x }, o.minOf { it.y }, o.maxOf { it.x }, o.maxOf { it.y }) }

    /** Null when some part found no room inside the board edge. */
    fun place(stop: () -> Boolean = { false }): Project { for (i in items) i.at?.let { i.box = around(i, it) }
        val todo = items.filter { !it.fixed }.toMutableList(); if (todo.isEmpty()) return p; val linked = HashSet<Int>(); items.filter { it.at != null }.forEach { i -> i.pads.forEach { linked += it.first } }
        while (todo.isNotEmpty() && !stop()) { val i = todo.maxWith(compareBy<Item>({ !it.rim }, { x -> if (linked.isEmpty()) 0.0 else x.pads.filter { it.first in linked }.sumOf { weight[it.first] } * 4 }, { it.fp.pads.size }, { it.fp.body.w * it.fp.body.h })); todo -= i; settle(i); i.pads.forEach { linked += it.first } }
        repeat(4) { for (i in items.filter { !it.fixed }.sortedByDescending { it.fp.pads.size }) if (!stop() && i.at != null) { val was = i.at; i.at = null; settle(i); if (i.at == null) { i.at = was; i.box = around(i, was!!) } } }
        val new = items.filter { !it.fixed && it.at != null }.associate { it.id to it.at!! }; val e = BoardEdit(lib); return p.pcb.parts.filter { it.part in new }.fold(p.copy(pcb = p.pcb.copy(parts = p.pcb.parts + new.filterKeys { it !in view.byPart }.values))) { q, x -> e.put(q, new.getValue(x.part)) } }
    /** Parts that found no room. */ fun left() = items.filter { it.at == null }.map { it.id }

    private fun around(i: Item, a: PcbPart): Box { val q = (a.rotMilliDeg / 90_000).mod(4); val y = if (a.bottom) Box(-i.fp.yard.r, i.fp.yard.t, -i.fp.yard.l, i.fp.yard.b) else i.fp.yard; val b = spin(y, q); return Box(b.l + a.at.x, b.t + a.at.y, b.r + a.at.x, b.b + a.at.y).let { if (a.rotMilliDeg % 90_000 == 0) it else Placed(p.circuit.parts.getValue(i.id), lib.of(p.circuit, p.circuit.parts.getValue(i.id))!!, i.fp, a).yard.box } }
    private fun settle(i: Item) { val others = items.filter { it !== i && it.at != null }; val low = p.pcb.copperLayers == 1 && i.fp.smd; val n = nets.size
        // Where the other pads of each net are.
        val l = LongArray(n) { Long.MAX_VALUE }; val t = LongArray(n) { Long.MAX_VALUE }; val r = LongArray(n) { Long.MIN_VALUE }; val b = LongArray(n) { Long.MIN_VALUE }
        for (o in others) { val a = o.at!!; val q = (a.rotMilliDeg / 90_000).mod(4); for ((k, d) in o.pads) { val s = spin(if (a.bottom) Nm(-d.x, d.y) else d, q); val x = s.x + a.at.x; val y = s.y + a.at.y; l[k] = min(l[k], x); r[k] = max(r[k], x); t[k] = min(t[k], y); b[k] = max(b[k], y) } }
        val inner = others.filter { !it.rim }.ifEmpty { others }.map { it.box }.reduceOrNull(Box::plus); val zone = area ?: (others.map { it.box }.reduceOrNull(Box::plus) ?: Box(0, 0, 0, 0)).grow(max(i.fp.yard.w, i.fp.yard.h) + i.room + step * 4)
        var best: PcbPart? = null; var cost = Double.MAX_VALUE
        for (q in 0..3) { val yard = spin(if (low) Box(-i.fp.yard.r, i.fp.yard.t, -i.fp.yard.l, i.fp.yard.b) else i.fp.yard, q); val pads = i.pads.map { (k, d) -> k to spin(if (low) Nm(-d.x, d.y) else d, q) }; val out = i.out?.let { spin(if (low) Nm(-it.x, it.y) else it, q) }
            var y = Math.floorDiv(zone.t, step) * step; while (y <= zone.b) { var x = Math.floorDiv(zone.l, step) * step; while (x <= zone.r) { var c = 0.0; val me = Box(yard.l + x, yard.t + y, yard.r + x, yard.b + y)
                for ((k, d) in pads) if (l[k] <= r[k]) { val px = x + d.x; val py = y + d.y; c += weight[k] * (max(0L, l[k] - px) + max(0L, px - r[k]) + max(0L, t[k] - py) + max(0L, py - b[k])) }
                if (inner != null) { val far = hypot((me.cx - inner.cx).toDouble(), (me.cy - inner.cy).toDouble()); if (!i.rim) c += 0.12 * far else { c += 0.05 * far
                    // Inside the ring of other parts a plug cannot be reached.
                    val deep = min(min(me.r - inner.l, inner.r - me.l), min(me.b - inner.t, inner.b - me.t)); if (deep > 0) c += 3.0 * deep
                    if (out != null) { val s = hypot(out.x.toDouble(), out.y.toDouble()); val side = listOf(Nm(-1, 0) to inner.l - me.cx, Nm(1, 0) to me.cx - inner.r, Nm(0, -1) to inner.t - me.cy, Nm(0, 1) to me.cy - inner.b).maxBy { it.second }.first; c += mm(25.0) * (1 - (out.x * side.x + out.y * side.y) / s) } } }
                if (c < cost && free(me, i, others)) { cost = c; best = PcbPart(i.id, Nm(x, y), q * 90_000, low) }
                x += step }; y += step } }
        i.at = best; if (best != null) i.box = around(i, best) }
    private fun free(me: Box, i: Item, others: List<Item>): Boolean { for (o in others) if (me.grow((i.room + o.room) / 2).hits(o.box)) return false
        if (board != null) { val e = me.grow(view.rules.edge); if (listOf(Nm(e.l, e.t), Nm(e.r, e.t), Nm(e.r, e.b), Nm(e.l, e.b)).any { !board.holds(it) }) return false }
        return p.pcb.holes.none { h -> me.hits(Box(h.at.x, h.at.y, h.at.x, h.at.y).grow(h.drill / 2 + mm(1.0))) } }
    private companion object { val RIM = Regex("^(HEADER|SOCKET|SCREW|JST|BARREL|USB|BNC|DB9|AUDIO|IDC|BLOCK)") }
}
