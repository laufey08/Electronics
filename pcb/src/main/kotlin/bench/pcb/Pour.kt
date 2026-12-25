package bench.pcb

import bench.model.*
import com.github.micycle1.clipper2.core.*
import kotlin.math.*

/** A copper area after everything else has been cut out of it. */
class Fill(val id: String, val net: NetId?, val layer: Layer, val pieces: List<Piece2>)

/** The board with its copper areas filled. */
fun BoardView.filled(): BoardView = if (layout.pours.isEmpty()) this else BoardView(project, lib, fill(this))

/**
 * Fills the copper areas. What belongs to other nets is cut out with the gap of the rules around it. Pads of the own net
 * stand free but for four spokes, because a pad in the middle of solid copper takes the heat away and cannot be soldered.
 * Where two areas overlap, the one that was drawn first wins.
 */
private fun fill(v: BoardView): List<Fill> { val r = v.rules; val out = ArrayList<Fill>(); val board = v.outline?.let { area(listOf(polygon(it))).join().grow(-r.edge, sharp = true) }
    for (p in v.layout.pours) { val layer = layer(p.layer)?.takeIf { it in v.layers } ?: continue; var base = area(listOf(polygon(p.outline))).join(); if (board != null) base = base.both(board)
        val box = p.outline.let { o -> Box(o.minOf { it.x }, o.minOf { it.y }, o.maxOf { it.x }, o.maxOf { it.y }) }.grow(r.gap * 2)
        val here = v.grid.at(box).filter { it.layers and layer.bit != 0 }; val (own, foreign) = here.partition { it.net == p.net && it.net != null && it.plated }
        val away = area(foreign.map { it.blob.grow(r.gap).path() } + out.filter { it.layer == layer && it.net != p.net }.flatMap { f -> area(f.pieces.flatMap { it.area }).grow(r.gap) })
        val pads = own.filter { it.kind == Copper.Kind.PAD }; val free = area(pads.map { it.blob.grow(r.gap).path() })
        // Slivers thinner than a track fall away: shrink, then grow back.
        val half = r.thin / 2; var solid = base.minus(area(away + free)).grow(-half).grow(half).both(base)
        val clear = base.minus(away); val spokes = ArrayList<Path64>()
        for (c in pads) { val m = c.blob.middle(); val d = c.placed!!; val w = min(r.spoke, min(c.pad!!.w, c.pad.h)) ; val reachX = c.pad.w / 2 + r.gap + r.thin; val reachY = c.pad.h / 2 + r.gap + r.thin
            for ((dx, dy) in listOf(reachX to 0L, -reachX to 0L, 0L to reachY, 0L to -reachY)) { val end = d.on(c.pad.x + dx, c.pad.y + dy); val s = Blob.line(m, end, w); if (solid.has(end) && area(listOf(s.path())).minus(clear).size() < 1e-6) spokes += s.path() } }
        solid = solid.join(area(spokes))
        // Copper that hangs on nothing would only act as an aerial.
        val pieces = solid.pieces().filter { it.box.w > r.thin && (p.net == null || own.any { c -> it.touches(c.blob) }) }
        out += Fill(p.id, p.net, layer, pieces) }
    return out }
private fun Area.has(p: Nm): Boolean { var n = 0; for (r in this) if (r.holds(p)) n += if (r.turn() > 0) 1 else -1; return n > 0 }
