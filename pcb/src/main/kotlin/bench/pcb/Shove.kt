package bench.pcb

import bench.model.*
import com.github.micycle1.clipper2.core.Path64
import kotlin.math.*

/** The board with the tracks moved, and the [moved] ones. */
class Shoved(val project: Project, val moved: List<Track>)

/**
 * Makes room for a track along [path], or for a via when it is one point. Each track of another net that is too near is led
 * around it and pushes its own neighbours in turn. Pads, vias, holes and the edge stay. Null when there is no way, and then nothing moves.
 */
fun BoardView.shove(path: List<Nm>, width: Long, on: List<Layer>, net: NetId?): Shoved? {
    val bare = BoardView(project.copy(pcb = layout.copy(tracks = emptyList(), pours = emptyList())), lib)
    var tracks = layout.tracks; val moved = LinkedHashMap<String, Track>(); val gap = rules.gap
    for (l in on) { if (path.size > 1 && bare.clash(path, width, l, net) != null) return null
        class Push(val line: List<Nm>, width: Long, val net: NetId?) { val blobs = blobs(line, width) }
        val firm = arrayListOf(Push(path, width, net)); val done = HashSet<String>(); var next = 0
        fun near(a: Push, b: List<Blob>, n: NetId?) = if (a.net == n && n != null) emptyList() else a.blobs.filter { x -> b.any { x.box.grow(gap).hits(it.box) && x.gap(it) < gap - 1000 } }
        while (next < firm.size) { val a = firm[next++]
            while (true) { // The nearest one first, because it pushes the others in turn.
                val hit = tracks.filter { it.layer == l.id }.mapNotNull { t -> val b = blobs(t.points, t.width); if (near(a, b, t.net).isEmpty()) null else t to a.blobs.minOf { x -> b.minOf { x.gap(it) } } }.minByOrNull { it.second }?.first ?: break
                if (hit.id in done || firm.size > 80) return null; val (whole, parts) = chain(tracks, hit); val n = whole.net; val r = gap + whole.width / 2
                val touching = bare.copper.filter { it.net == n && it.plated && it.layers and l.bit != 0 }.map { it.blob } + tracks.filter { it.layer == l.id && it.net == n && it.id !in parts }.flatMap { blobs(it.points, it.width) }
                val old = blobs(whole.points, whole.width); val holds = touching.filter { t -> old.any { it.gap(t) <= 0 } }
                /** Everything firm that a track along [p] would be too near to. */
                fun wall(p: List<Nm>): List<Blob> { val b = blobs(p, whole.width); return firm.flatMap { near(it, b, n) } + b.flatMap { x -> bare.grid.at(x.box.grow(gap)).filter { it.layers and l.bit != 0 && !(it.plated && it.net == n && n != null) && it.blob.gap(x) < gap - 1000 }.map { it.blob } } }
                var best: List<Nm>? = null; val open = ArrayDeque(listOf(emptySet<Blob>() to whole.points)); var tries = 0
                while (open.isNotEmpty() && tries++ < 24) { val (known, p) = open.removeFirst(); val wall = wall(p); if (wall.isEmpty()) { val b = blobs(p, whole.width)
                        // What was joined to this track has to stay joined.
                        if (bare.clash(p, whole.width, l, n) == null && holds.all { t -> b.any { it.gap(t) <= 0 } } && (best == null || long(p) < long(best))) best = p; continue }
                    val all = known + wall; if (all.size == known.size) continue; around(whole.points, all, r).forEach { open += all to it } }
                val way = best ?: return null; val t = whole.copy(points = way); tracks = tracks.filter { it.id !in parts } + t; parts.forEach(moved::remove); moved[t.id] = t; done += t.id; firm += Push(way, t.width, n) } } }
    return Shoved(project.copy(pcb = layout.copy(tracks = tracks)), moved.values.toList()) }

private fun blobs(p: List<Nm>, w: Long) = if (p.size == 1) listOf(Blob.disc(p[0], w)) else p.zipWithNext { a, b -> Blob.line(a, b, w) }

/** Tracks that only go on from each other become one, so a corner between two of them can move. */
private fun BoardView.chain(all: List<Track>, start: Track): Pair<Track, Set<String>> { val mine = all.filter { it.layer == start.layer && it.net == start.net }; val used = linkedSetOf(start.id); var p = start.points; val bit = layer(start.layer)!!.bit
    fun next(end: Nm): Track? { val at = mine.filter { it.points.first() == end || it.points.last() == end }; val t = at.singleOrNull { it.id !in used } ?: return null; return t.takeIf { at.size == 2 && it.width == start.width && it.points.first() != it.points.last() && grid.at(Box(end.x, end.y, end.x, end.y)).none { c -> c.kind != Copper.Kind.TRACK && c.layers and bit != 0 && c.blob.gap(end) <= 0 } } }
    while (true) { val t = next(p.last()) ?: break; used += t.id; p = p + (if (t.points.first() == p.last()) t.points else t.points.reversed()).drop(1) }
    while (true) { val t = next(p.first()) ?: break; used += t.id; p = (if (t.points.last() == p.first()) t.points else t.points.reversed()).dropLast(1) + p }
    return start.copy(points = p) to used }

private fun long(p: List<Nm>) = p.zipWithNext { a, b -> a.far(b) }.sum()

/** The line [p] led around [all], which it may not come nearer to than [r]: every way there is, on this side or that. */
private fun around(p: List<Nm>, all: Collection<Blob>, r: Long): List<List<Nm>> {
    // Eight sides, turned so that tracks along them run straight or at 45 degrees.
    val zones = area(all.map { b -> val far = (r + b.r) / cos(PI / 8); polygon(hull((0..7).flatMap { val a = PI / 8 + it * PI / 4; b.core.map { c -> Nm(c.x + (far * cos(a)).roundToLong(), c.y + (far * sin(a)).roundToLong()) } })) }).join()
    return zones.filter { it.turn() > 0 }.fold(listOf(p)) { l, z -> l.flatMap { past(it, z) }.sortedBy(::long).take(4) } }
/** Both ways past one zone, or just [p] when it does not go through. */
private fun past(p: List<Nm>, zone: Path64): List<List<Nm>> { val ring = zone.points(); class Cross(val along: Double, val edge: Int, val at: Nm)
    val cross = ArrayList<Cross>(); for (i in 0 until p.size - 1) for (k in ring.indices) meet(p[i], p[i + 1], ring[k], ring[(k + 1) % ring.size])?.let { (t, at) -> cross += Cross(i + t, k, at) }
    val a = cross.minByOrNull { it.along } ?: return listOf(p); val b = cross.maxByOrNull { it.along }!!; if (a.along == b.along) return listOf(p)
    fun walk(step: Int): List<Nm> { val mid = ArrayList<Nm>(); val n = ring.size; val end = if (step > 0) b.edge else (b.edge + 1) % n; var k = if (step > 0) a.edge else (a.edge + 1) % n
        while (k != end) { k = (k + step + n) % n; mid += ring[k] }
        return BoardEdit.tidy(p.take(a.along.toInt() + 1) + a.at + mid + b.at + p.drop(ceil(b.along).toInt().coerceAtLeast(a.along.toInt() + 1))) }
    return listOf(walk(1), walk(-1)) }

/** Where a to b crosses c to d, and how far along a to b that is. */
private fun meet(a: Nm, b: Nm, c: Nm, d: Nm): Pair<Double, Nm>? { val ux = (b.x - a.x).toDouble(); val uy = (b.y - a.y).toDouble(); val vx = (d.x - c.x).toDouble(); val vy = (d.y - c.y).toDouble(); val k = ux * vy - uy * vx; if (k == 0.0) return null
    val t = ((c.x - a.x) * vy - (c.y - a.y) * vx) / k; val s = ((c.x - a.x) * uy - (c.y - a.y) * ux) / k; return if (t in 0.0..1.0 && s in 0.0..1.0) t to Nm(a.x + (ux * t).roundToLong(), a.y + (uy * t).roundToLong()) else null }

private fun hull(l: List<Nm>): List<Nm> { val p = l.distinct().sortedWith(compareBy({ it.x }, { it.y })); fun half(q: List<Nm>): List<Nm> { val o = ArrayList<Nm>(); for (n in q) { while (o.size > 1 && (o[o.size - 1].x - o[o.size - 2].x).toDouble() * (n.y - o[o.size - 2].y) - (o[o.size - 1].y - o[o.size - 2].y).toDouble() * (n.x - o[o.size - 2].x) <= 0) o.removeAt(o.size - 1); o += n }; return o.dropLast(1) }
    return half(p) + half(p.reversed()) }
