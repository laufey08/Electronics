package bench.pcb

import bench.model.*
import kotlin.math.*

/** Every change to the circuit board, as project in, project out. */
class BoardEdit(private val lib: PartSource) {
    private fun Project.b(f: (PcbLayout) -> PcbLayout) = copy(pcb = f(pcb))
    private fun fresh(prefix: String, used: Collection<String>): String { val u = used.toHashSet(); return generateSequence(u.size + 1) { it + 1 }.map { "$prefix$it" }.first { it !in u } }

    /** Puts a part down, or moves one that is there. Track ends in its pads go along. */
    fun put(p: Project, x: PcbPart): Project { val old = p.pcb.parts.firstOrNull { it.part == x.part }; val q = p.b { l -> l.copy(parts = if (old == null) l.parts + x else l.parts.map { if (it.part == x.part) x else it }) }
        return if (old == null) q else follow(p, q, setOf(x.part)) }
    /** Moves several parts, and with them the tracks between them. */
    fun move(p: Project, ids: Set<PartId>, d: Nm): Project { val go = p.pcb.parts.filter { it.part in ids && !it.locked }.mapTo(HashSet()) { it.part }; val q = follow(p, p.b { l -> l.copy(parts = l.parts.map { if (it.part in go) it.copy(at = it.at + d) else it }) }, go); if (go.size < 2) return q
        // A net that lies only between moved parts goes along with every corner and via.
        val v = BoardView(p, lib); val stay = v.pads.filter { it.placed!!.part.id !in go }.mapTo(HashSet()) { it.net }; val whole = v.copper.filter { it.net != null && it.net !in stay && it.kind != Copper.Kind.PAD }.mapTo(HashSet()) { it.id }; val was = p.pcb.tracks.associateBy { it.id }
        return q.b { l -> l.copy(tracks = l.tracks.map { if (it.id in whole) it.copy(points = was.getValue(it.id).points.map { n -> n + d }) else it }, vias = l.vias.map { if (it.id in whole) it.copy(at = it.at + d) else it }) } }
    /** Turns parts against the clock, each around itself. */
    fun turn(p: Project, ids: Set<PartId>, deg: Int = 90): Project = follow(p, p.b { l -> l.copy(parts = l.parts.map { if (it.part in ids && !it.locked) it.copy(rotMilliDeg = (it.rotMilliDeg + deg * 1000).mod(360_000)) else it }) }, ids)
    /** Takes parts to the other side of the board. */
    fun flip(p: Project, ids: Set<PartId>): Project = follow(p, p.b { l -> l.copy(parts = l.parts.map { if (it.part in ids && !it.locked) it.copy(bottom = !it.bottom, rotMilliDeg = (-it.rotMilliDeg).mod(360_000)) else it }) }, ids)
    fun lock(p: Project, ids: Set<PartId>, on: Boolean) = p.b { l -> l.copy(parts = l.parts.map { if (it.part in ids) it.copy(locked = on) else it }) }
    /** Takes parts off the board. They stay in the schematic. */ fun lift(p: Project, ids: Set<PartId>) = p.b { l -> l.copy(parts = l.parts.filter { it.part !in ids }) }

    private fun follow(old: Project, new: Project, ids: Set<PartId>): Project { fun placed(p: Project) = p.pcb.parts.filter { it.part in ids }.mapNotNull { a -> val part = p.circuit.parts[a.part] ?: return@mapNotNull null; val def = lib.of(p.circuit, part) ?: return@mapNotNull null; Placed(part, def, Footprints.of(def, part) ?: return@mapNotNull null, a) }.associateBy { it.part.id }
        val was = placed(old); val now = placed(new); val pads = was.values.flatMap { w -> w.fp.pads.filter { it.plated }.map { Triple(w, it, w.blob(it)) } }.filter { (w) -> now[w.part.id]!!.at != w.at }; if (pads.isEmpty()) return new
        fun to(n: Nm, layer: Layer?): Nm? = pads.firstOrNull { (w, d, b) -> (d.through || layer == null || w.side(d) == layer) && b.box.contains(n) && b.gap(n) <= 0 }?.let { (w, d) -> val m = w.on(d.x, d.y); val c = now.getValue(w.part.id); c.on(d.x, d.y).let { if (w.at.bottom == c.at.bottom && w.at.rotMilliDeg == c.at.rotMilliDeg) it + n - m else it } }
        return new.b { l -> l.copy(tracks = l.tracks.map { t -> val layer = layer(t.layer); val a = to(t.points.first(), layer); val z = to(t.points.last(), layer); if (a == null && z == null) t else { val d = a?.minus(t.points.first()); val whole = d != null && d == z?.minus(t.points.last())
            t.copy(points = t.points.mapIndexed { i, n -> if (whole) n + d!! else if (i == 0) a ?: n else if (i == t.points.size - 1) z ?: n else n }) } }) } }

    fun track(p: Project, net: NetId?, layer: Layer, width: Long, points: List<Nm>): Project { val pts = tidy(points); return if (pts.size < 2) p else p.b { l -> l.copy(tracks = l.tracks + Track(fresh("t", l.tracks.map { it.id }), net, layer.id, width, pts)) } }
    fun via(p: Project, net: NetId?, at: Nm, drill: Long = p.pcb.rule.viaHole, wide: Long = p.pcb.rule.via): Project = p.b { l -> l.copy(vias = l.vias + Via(fresh("v", l.vias.map { it.id }), net, at, drill, wide)) }
    /** Moves vias, screw holes and texts. Tracks that end in a moved via stay joined to it. */
    fun shift(p: Project, ids: Set<String>, d: Nm): Project { val go = p.pcb.vias.filter { it.id in ids }; fun at(n: Nm) = if (go.any { it.at.far(n) <= it.diameter / 2 }) n + d else n
        return p.b { l -> l.copy(vias = l.vias.map { if (it.id in ids) it.copy(at = it.at + d) else it }, holes = l.holes.map { if (it.id in ids) it.copy(at = it.at + d) else it }, texts = l.texts.map { if (it.id in ids) it.copy(at = it.at + d) else it },
            tracks = l.tracks.map { t -> t.copy(points = t.points.mapIndexed { i, n -> if (i == 0 || i == t.points.size - 1) at(n) else n }) }) } }
    /** Bends a track: the corner nearest to [from] goes to [to], or a new corner is made where the track is straight. Its ends stay. */
    fun bend(p: Project, id: String, from: Nm, to: Nm): Project { val t = p.pcb.tracks.firstOrNull { it.id == id } ?: return p; val q = t.points; val k = (1 until q.size - 1).minByOrNull { q[it].far(from) }?.takeIf { q[it].far(from) < mm(1.5) }
        val pts = if (k != null) q.toMutableList().also { it[k] = to } else { val i = (0 until q.size - 1).minBy { Blob.toLine(from, q[it], q[it + 1]) }; q.toMutableList().also { it.add(i + 1, to) } }; return p.b { l -> l.copy(tracks = l.tracks.map { if (it.id == id) it.copy(points = tidy(pts)) else it }) } }
    fun via(p: Project, ids: Set<String>, drill: Long, wide: Long) = p.b { l -> l.copy(vias = l.vias.map { if (it.id in ids) it.copy(drill = drill, diameter = wide) else it }) }
    fun hole(p: Project, ids: Set<String>, drill: Long) = p.b { l -> l.copy(holes = l.holes.map { if (it.id in ids) it.copy(drill = drill) else it }) }
    fun width(p: Project, ids: Set<String>, w: Long) = p.b { l -> l.copy(tracks = l.tracks.map { if (it.id in ids) it.copy(width = w) else it }) }
    /** Deletes tracks, vias, copper areas, screw holes and texts. */
    fun drop(p: Project, ids: Set<String>) = p.b { l -> l.copy(tracks = l.tracks.filter { it.id !in ids }, vias = l.vias.filter { it.id !in ids }, pours = l.pours.filter { it.id !in ids }, holes = l.holes.filter { it.id !in ids }, texts = l.texts.filter { it.id !in ids }) }
    /** Deletes every track and via, or only those of some nets. */
    fun unroute(p: Project, nets: Set<NetId>? = null): Project { if (nets == null) return p.b { it.copy(tracks = emptyList(), vias = emptyList()) }; val v = BoardView(p, lib); return drop(p, v.copper.filter { it.net in nets && it.kind in setOf(Copper.Kind.TRACK, Copper.Kind.VIA) }.mapTo(HashSet()) { it.id }) }
    fun pour(p: Project, net: NetId?, layer: Layer, outline: List<Nm>): Project = p.b { l -> l.copy(pours = l.pours + Pour(fresh("a", l.pours.map { it.id }), net, layer.id, outline)) }
    fun pour(p: Project, id: String, f: (Pour) -> Pour) = p.b { l -> l.copy(pours = l.pours.map { if (it.id == id) f(it) else it }) }
    fun hole(p: Project, at: Nm, drill: Long): Project = p.b { l -> l.copy(holes = l.holes + BoardHole(fresh("h", l.holes.map { it.id }), at, drill)) }
    fun text(p: Project, text: String, at: Nm, size: Long = mm(1.5), bottom: Boolean = false): Project = p.b { l -> l.copy(texts = l.texts + BoardText(fresh("x", l.texts.map { it.id }), text.take(200), at, size, 0, bottom)) }
    fun text(p: Project, id: String, f: (BoardText) -> BoardText) = p.b { l -> l.copy(texts = l.texts.map { if (it.id == id) f(it) else it }) }
    fun rules(p: Project, r: Map<String, Long>) = p.b { l -> l.copy(rules = l.rules + r) }
    fun layers(p: Project, n: Int) = p.b { l -> val keep = l.copy(copperLayers = n).layers.map { it.id }; l.copy(copperLayers = n, tracks = l.tracks.filter { it.layer in keep }, pours = l.pours.filter { it.layer in keep }) }
    /** Lets a fault stay, because of [why]. Without a reason it counts again. */
    fun excuse(p: Project, key: String, why: String) = p.b { l -> l.copy(excused = if (why.isBlank()) l.excused - key else l.excused + (key to why.trim().take(1000))) }

    fun outline(p: Project, o: List<Nm>) = p.b { it.copy(outline = o) }
    /** A board edge around everything, with [margin] to spare. */
    fun frame(p: Project, margin: Long = mm(3.0), radius: Long = mm(2.0)): Project { val v = BoardView(p, lib); val b = (v.placed.map { it.yard.box } + v.copper.map { it.blob.box }).ifEmpty { return p }.reduce(Box::plus).grow(margin); val s = MM / 2
        return outline(p, rounded(Box(Math.floorDiv(b.l, s) * s, Math.floorDiv(b.t, s) * s, -Math.floorDiv(-b.r, s) * s, -Math.floorDiv(-b.b, s) * s), radius)) }
    /** Four copper-free holes in the corners for screws of 3 mm. */
    fun corners(p: Project, drill: Long = mm(3.2)): Project { val b = p.pcb.outline.ifEmpty { return p }.let { o -> Box(o.minOf { it.x }, o.minOf { it.y }, o.maxOf { it.x }, o.maxOf { it.y }) }; val d = drill / 2 + mm(1.9); return listOf(Nm(b.l + d, b.t + d), Nm(b.r - d, b.t + d), Nm(b.r - d, b.b - d), Nm(b.l + d, b.b - d)).fold(p) { q, n -> hole(q, n, drill) } }

    companion object {
        /** A rectangle, clockwise from the top left, with round corners. */
        fun rounded(b: Box, radius: Long): List<Nm> { val r = radius.coerceIn(0, min(b.w, b.h) / 2); if (r < 1000) return listOf(Nm(b.l, b.t), Nm(b.r, b.t), Nm(b.r, b.b), Nm(b.l, b.b)); val n = 8
            return listOf(Nm(b.l + r, b.t + r) to 180, Nm(b.r - r, b.t + r) to 270, Nm(b.r - r, b.b - r) to 0, Nm(b.l + r, b.b - r) to 90).flatMap { (c, from) -> (0..n).map { val a = (from + 90.0 * it / n) * PI / 180; Nm(c.x + (r * cos(a)).roundToLong(), c.y + (r * sin(a)).roundToLong()) } }.distinct() }
        /** From one point to another in at most one straight and one 45-degree stretch. */
        fun bend(a: Nm, b: Nm, slantFirst: Boolean): List<Nm> { val dx = b.x - a.x; val dy = b.y - a.y; val d = min(abs(dx), abs(dy)); val m = if (slantFirst) Nm(a.x + d * dx.sign, a.y + d * dy.sign) else Nm(b.x - d * dx.sign, b.y - d * dy.sign); return if (m == a || m == b) listOf(a, b) else listOf(a, m, b) }
        /** Drops double points and points in the middle of a straight line. */
        fun tidy(l: List<Nm>): List<Nm> { val o = ArrayList<Nm>(); for (n in l) { if (o.lastOrNull() == n) continue; while (o.size > 1 && straight(o[o.size - 2], o.last(), n)) o.removeAt(o.size - 1); o += n }; return o }
        private fun straight(a: Nm, b: Nm, c: Nm): Boolean { val ux = (b.x - a.x).toDouble(); val uy = (b.y - a.y).toDouble(); val vx = (c.x - b.x).toDouble(); val vy = (c.y - b.y).toDouble(); return abs(ux * vy - uy * vx) <= 10 * (hypot(ux, uy) + hypot(vx, vy)) && ux * vx + uy * vy > 0 }
    }
}
val Long.sign get() = if (this > 0) 1 else if (this < 0) -1 else 0
