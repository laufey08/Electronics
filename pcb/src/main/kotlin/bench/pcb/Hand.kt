package bench.pcb

import bench.model.*
import kotlin.math.*

/** What a finger or pen can take hold of on the board. */
sealed interface Hit { val id: String
    data class OfPart(val part: PartId) : Hit { override val id get() = part.v }
    /** A track or via. */ data class OfCopper(override val id: String, val net: NetId?) : Hit
    /** A copper area, screw hole or text. */ data class OfThing(override val id: String) : Hit }

/** What lies at [at], the smallest things first, because the larger ones can be reached elsewhere. [top] is the layer that is worked on. */
fun BoardView.hit(at: Nm, reach: Long, top: Layer): Hit? { val near = grid.at(Box(at.x, at.y, at.x, at.y).grow(reach)).filter { it.blob.gap(at) <= reach }; fun first(kind: Copper.Kind, bit: Int = -1) = near.filter { it.kind == kind && it.layers and bit != 0 }.minByOrNull { it.blob.gap(at) }
    fun copper(c: Copper) = Hit.OfCopper(c.id, c.net)
        val side = if (top == Layer.BACK) Layer.BACK else Layer.FRONT; val r = layout
    near.filter { it.kind == Copper.Kind.PAD && it.blob.gap(at) <= 0 }.maxByOrNull { it.layers and top.bit }?.let { return Hit.OfPart(it.placed!!.part.id) }
    first(Copper.Kind.VIA)?.let { return copper(it) }; first(Copper.Kind.TRACK, top.bit)?.let { return copper(it) }
    r.holes.firstOrNull { it.at.far(at) <= it.drill / 2 + reach }?.let { return Hit.OfThing(it.id) }
    r.texts.firstOrNull { t -> val a = t.rotMilliDeg / 1000.0 * PI / 180; val d = at - t.at; val u = d.x * cos(a) - d.y * sin(a); val v = d.x * sin(a) + d.y * cos(a); abs(u) <= wide(t.text, t.size) / 2 + reach / 2 && abs(v) <= t.size / 2 + reach / 2 }?.let { return Hit.OfThing(it.id) }
    placed.filter { it.yard.gap(at) <= 0 }.minWithOrNull(compareBy({ it.side != side }, { it.fp.yard.w.mm() * it.fp.yard.h.mm() }))?.let { return Hit.OfPart(it.part.id) }
    first(Copper.Kind.TRACK)?.let { return copper(it) }
    // A copper area fills whole boards, so only its edge can be taken.
    return r.pours.filter { layer(it.layer) == top }.minByOrNull { rim(it.outline, at) }?.takeIf { rim(it.outline, at) <= reach }?.let { Hit.OfThing(it.id) } }
private fun rim(o: List<Nm>, p: Nm) = o.indices.minOf { Blob.toLine(p, o[it], o[(it + 1) % o.size]) }

/** Where a track that is being drawn takes hold: the middle of a pad or via, the end or line of a track, or a grid point. */
class Grip(val at: Nm, val copper: Copper?)
/** Steps of 0.635 mm, a quarter of the distance between chip pins. */ const val STEP = 635_000L
fun Nm.onGrid(step: Long = STEP) = Nm((x.toDouble() / step).roundToLong() * step, (y.toDouble() / step).roundToLong() * step)
/** [net] is the net of the track so far; other copper is not offered then. */
fun BoardView.grip(at: Nm, reach: Long, top: Layer, net: NetId? = null, drawing: Boolean = false): Grip { val c = grid.at(Box(at.x, at.y, at.x, at.y).grow(reach)).filter { it.plated && it.layers and top.bit != 0 && (!drawing || it.net == net) && it.blob.gap(at) <= reach }.minWithOrNull(compareBy({ it.kind == Copper.Kind.TRACK }, { it.blob.gap(at) })) ?: return Grip(at.onGrid(), null)
    if (c.kind != Copper.Kind.TRACK) return Grip(c.blob.middle(), c); c.blob.core.minBy { it.far(at) }.let { if (it.far(at) <= reach) return Grip(it, c) }
    val a = c.blob.core.first(); val b = c.blob.core.last(); val dx = (b.x - a.x).toDouble(); val dy = (b.y - a.y).toDouble(); val t = (((at.x - a.x) * dx + (at.y - a.y) * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0); return Grip(Nm(a.x + (dx * t).roundToLong(), a.y + (dy * t).roundToLong()), c) }

/** The first piece of copper, hole or edge that is too near to a track along [points]. Null when the track may lie there. */
fun BoardView.clash(points: List<Nm>, width: Long, top: Layer, net: NetId?): String? { for (i in 0 until max(1, points.size - 1)) blocked(Blob.line(points[i], points.getOrElse(i + 1) { points[i] }, width), top.bit, net)?.let { return it }; return null }
/** The same for a via. */
fun BoardView.clash(at: Nm, net: NetId?): String? { val hole = Blob.disc(at, rules.viaHole); val near = grid.at(hole.box.grow(rules.holes)).firstOrNull { it.hole != null && it.hole.gap(hole) < rules.holes }; return if (near != null) "too near the hole of ${near.name}" else blocked(Blob.disc(at, rules.via), layers.sumOf { it.bit }, net) }
private fun BoardView.blocked(b: Blob, bits: Int, net: NetId?): String? { grid.at(b.box.grow(rules.gap)).firstOrNull { it.layers and bits != 0 && !(it.plated && it.net == net && net != null) && it.blob.gap(b) < rules.gap - 1000 }?.let { return "too near ${it.name}" + if (it.net != null) " of ${name(it.net)}" else "" }
    val o = outline ?: return null; return if (!polygon(o).holds(b.core[0]) || o.indices.any { Blob(listOf(o[it], o[(it + 1) % o.size]).distinct(), 0).gap(b) < rules.edge - 1000 }) "too near the edge of the board" else null }

/** How long the tracks of a net are together, in nanometres. */
fun BoardView.long(net: NetId?): Double = copper.filter { it.kind == Copper.Kind.TRACK && it.net == net }.sumOf { it.blob.core.first().far(it.blob.core.last()) }

/** Vias that tie the copper areas of one net together, about every [step], wherever there is room in all of them. */
fun BoardView.stitched(net: NetId, step: Long = mm(10.0)): Project { val mine = fills.filter { it.net == net }; val on = mine.groupBy { it.layer }.values.map { l -> l.flatMap { it.pieces } }; if (on.size < 2) return project; val b = outline?.let { o -> Box(o.minOf { it.x }, o.minOf { it.y }, o.maxOf { it.x }, o.maxOf { it.y }) } ?: return project
    val rim = (0 until 12).map { val a = it * PI / 6; Nm((rules.via * 0.55 * cos(a)).roundToLong(), (rules.via * 0.55 * sin(a)).roundToLong()) } + Nm(0, 0); fun solid(p: List<Piece2>, n: Nm) = p.any { q -> n in q.box && q.outline.holds(n) && q.holes.none { it.holds(n) } }
    val edit = BoardEdit(lib); var out = project; val had = layout.vias.filter { it.net == net }.mapTo(ArrayList()) { it.at }; val nx = max(1L, b.w / step); val ny = max(1L, b.h / step)
    for (iy in 0..ny) for (ix in 0..nx) { val want = Nm(b.l + b.w * ix / nx, b.t + b.h * iy / ny); if (had.any { it.far(want) < step * 0.63 }) continue
        // The nearest place that is free, up to half a step away.
        val spot = (-4L..4L).flatMap { y -> (-4L..4L).map { x -> Nm(want.x + x * step / 9, want.y + y * step / 9).onGrid() } }.sortedBy { it.far(want) }.firstOrNull { n -> had.none { it.far(n) < step * 0.6 } && on.all { l -> rim.all { solid(l, n + it) } } && clash(n, net) == null } ?: continue
        out = edit.via(out, net, spot); had += spot }
    return out }
