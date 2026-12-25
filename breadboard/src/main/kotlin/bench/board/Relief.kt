package bench.board

import bench.model.*
import kotlin.math.*

/** What one mesh fills, as columns half a millimetre wide: from [lo] to [hi] in its own upright direction. */
internal class Relief(m: Mesh) {
    val points = m.positions; val low = m.low; val high = m.high; private val w = ((high.x - low.x) / GRID).toInt() + 1; private val d = ((high.z - low.z) / GRID).toInt() + 1; private val lo = FloatArray(w * d) { 1e9f }; private val hi = FloatArray(w * d) { -1e9f }
    init { val p = m.positions; fun at(i: Int) = V3(p[i * 3], p[i * 3 + 1], p[i * 3 + 2])
        for (t in m.indices.indices step 3) { val a = at(m.indices[t]); val u = at(m.indices[t + 1]) - a; val v = at(m.indices[t + 2]) - a; val n = ceil(max(max(u.length, v.length), (u - v).length) / (GRID * 0.8f)).toInt().coerceIn(1, 600)
            for (i in 0..n) for (k in 0..n - i) { val q = a + u * (i / n.toFloat()) + v * (k / n.toFloat()); val c = column(q.x, q.z); if (c < 0) continue; if (q.y < lo[c]) lo[c] = q.y; if (q.y > hi[c]) hi[c] = q.y } } }
    private fun column(x: Float, z: Float): Int { val i = floor((x - low.x) / GRID).toInt(); val k = floor((z - low.z) / GRID).toInt(); return if (i < 0 || k < 0 || i >= w || k >= d) -1 else k * w + i }
    /** How deep a ball is in the column it stands over. */
    private fun depth(x: Float, y: Float, z: Float, r: Float): Float { val c = column(x, z); return if (c < 0 || hi[c] < lo[c]) 0f else min(hi[c] - (y - r), y + r - lo[c]).coerceAtLeast(0f) }
    fun depth(p: V3, r: Float): Float { if (p.x < low.x - r || p.x > high.x + r || p.z < low.z - r || p.z > high.z + r || p.y < low.y - r || p.y > high.y + r) return 0f
        return max(depth(p.x, p.y, p.z, r), max(max(depth(p.x - r, p.y, p.z, 0f), depth(p.x + r, p.y, p.z, 0f)), max(depth(p.x, p.y, p.z - r, 0f), depth(p.x, p.y, p.z + r, 0f)))) }
    companion object { private const val GRID = 0.5f; private val known = java.util.concurrent.ConcurrentHashMap<String, Relief>(); fun of(p: Piece) = known.getOrPut(p.key) { Relief(Mesher().apply(p.build).build()) } }
}

/** Every body on the bench, for wires to keep clear of. */
class Obstacles private constructor(private val bodies: List<Body>) {
    constructor(project: Project, lib: PartSource, placer: Placer = Placer(project, lib)) : this(project.breadboard.parts.flatMap { b -> project.circuit.parts[b.part]?.let { bodies(b, it, project, lib, placer) }.orEmpty() })
    /** One part alone, where [b] puts it. */
    internal constructor(b: BbPart, part: Part, project: Project, lib: PartSource, placer: Placer) : this(bodies(b, part, project, lib, placer))
    internal class Body(val at: M4, val part: PartId, val name: String, val r: Relief, val back: M4, val mid: V3, val reach: Float)
    /** Of these places in the board, those where a wire finds no way out, because a body sits on them. */
    fun shades(cells: Collection<Cell>): List<Cell> = cells.filter { val p = it.mm(TOP); exit(p, 2.2f, bodies.filter { b -> (b.mid - p).let { d -> d dot d < (b.reach + 8f).pow(2) } }) == null }
    /** Something hangs over this place, so a wire has to come out sideways. */
    fun roofed(p: V3) = (3..15).any { depth(p + V3(0f, it.toFloat(), 0f), 0.62f) > 0 }
    /** How far a ball reaches into something solid, or 0. */
    fun depth(p: V3, r: Float): Float = bodies.maxOfOrNull { depth(it, p, r) } ?: 0f
    fun what(p: V3, r: Float) = bodies.maxByOrNull { depth(it, p, r) }?.takeIf { depth(it, p, r) > 0 }?.name
    private fun depth(o: Body, p: V3, r: Float): Float { val d = p - o.mid; val far = o.reach + r; return if (d dot d > far * far) 0f else o.r.depth(o.back.point(p), r) }
    /** Parts that are inside each other, by more than bodies give way. */
    fun merged(): List<String> = bodies.flatMap { a -> bodies.filter { it.part != a.part && (it.mid - a.mid).let { d -> d dot d < (it.reach + a.reach).pow(2) } }.mapNotNull { b -> val m = a.r.points; val to = a.at; val deep = (m.indices step 3).maxOf { i -> val p = to.point(V3(m[i], m[i + 1], m[i + 2])); depth(b, p + (a.mid - p).unit() * 0.4f, 0f) }; if (deep > 0.5f) "%.1f mm: ${a.name} in ${b.name}".format(deep) else null } }
    /** How much of a path is inside bodies. The ends are in their holes, and do not count. [enough] stops the search early. */
    private fun clash(path: List<V3>, near: List<Body>, enough: Float, step: Float = 0.6f): Float { var sum = 0f; for (i in 1 until path.size - 2) { val a = path[i]; val b = path[i + 1]; val n = ceil((b - a).length / step).toInt().coerceAtLeast(1); for (k in 0 until n) { val p = lerp(a, b, k / n.toFloat()); for (o in near) sum += depth(o, p, 0.7f); if (sum > enough) return sum } }; return if (sum == 0f && step > 0.3f) clash(path, near, enough, 0.2f) else sum }

    /** Where the covered part of a wire starts, [lip] above its hole. Next to a body that hangs over the hole, the bare tip is bent away from it. Null when a body leaves no way at all. */
    private fun exit(a: V3, lip: Float, near: List<Body>, /** Bend it at least so many half millimetres. */ least: Int = 0): V3? { val p = a + V3(0f, lip, 0f); fun free(q: V3, c: Float) = near.none { o -> depth(o, q, c) > 0 || depth(o, q + V3(0f, 1.6f, 0f), c) > 0 || (1..9).any { depth(o, lerp(a, q, it / 10f), 0.32f) > 0 } }
        // With a little air around it if there is room, for the bend that follows; close beside the body if not.
        for (air in listOf(1f, 0.7f)) { if (least == 0 && free(p, air)) return p
        for (r in max(least, 1)..5) for (k in 0 until 16) { val t = k * PI_F / 8; val q = p + V3(cos(t), 0f, sin(t)) * (r * 0.5f); if (free(q, air)) return q } }; return null }
    /** An arc that hangs clear of everything: as it would hang by itself if it can, otherwise to one side or higher. Wires that are already there, [others], are kept clear of when there is a choice. */
    fun arc(a: V3, b: V3, id: String, others: List<List<V3>> = emptyList()): List<V3> { val m = lerp(a, b, 0.5f); val far = (b - a).length / 2 + 45; val near = bodies.filter { val d = it.mid - m; val r = far + it.reach; d dot d < r * r }
        var best = emptyList<V3>(); var worst = Float.MAX_VALUE; var free: List<V3>? = null; val first = lean(id);
        for (least in 0..4) { val p0 = exit(a, 2.2f, near, least) ?: (a + V3(0f, 2.2f, 0f)); val q0 = exit(b, 2.2f, near, least) ?: (b + V3(0f, 2.2f, 0f)); fun way(side: Float, up: Float, out: Float) = hang(a, b, id, side, up, out, p0, q0)
            for (h in ways) { val p = way(if (first < 0) -h.side else h.side, h.up, h.out); val c = clash(p, near, if (free == null) worst else 1e-6f); if (c == 0f) { if (others.none { cross(p, it) }) return p; if (free == null) free = p } else if (free == null && c < worst) { worst = c; best = p } }
            if (free != null) return free
            // No arc fits between parts that stand close: straight up, over them, and straight down.
            for (h in 6..40 step 2) { val p = route(a, b, emptyList(), h.toFloat(), p0, q0); if (clash(p, near, 1e-6f) == 0f) return p } }
        return best }
    /** The same for a wire laid by hand: it keeps its course over the board, and goes up as far as it must. */
    fun route(a: V3, b: V3, j: Jumper): List<V3> { val p0 = exit(a, 1.6f, bodies) ?: (a + V3(0f, 1.6f, 0f)); val q0 = exit(b, 1.6f, bodies) ?: (b + V3(0f, 1.6f, 0f)); fun at(h: Float) = route(a, b, j.bends, h, p0, q0)
        var h = j.height.toFloat(); while (h < 60 && clash(at(h), bodies, 0f) > 0) h += 1.5f; return at(if (h >= 60) j.height.toFloat() else h) }
    /** How much of a probe that stands like this is inside bodies. Its tip may touch the part it measures. */
    fun pen(at: M4): Float { val end = at.point(V3(0f, 0f, 0f)); val near = bodies.filter { (it.mid - end).length < it.reach + 27f }; var sum = 0f; for ((y, thick) in PEN) for (k in 0 until 12) { val r = thick + 0.2f; val p = at.point(V3(r * cos(k * PI_F / 6), y, r * sin(k * PI_F / 6))); for (o in near) sum += depth(o, p, 0f) }; return sum }
    /** A thin lead straight up from a hole that a probe cannot reach by itself, [rise] high, or null when it would run into something. */
    fun stalk(a: V3, rise: Float): List<V3>? { val p = exit(a, 2.2f, bodies) ?: return null; val way = listOf(a, p, p + V3(0f, rise / 2, 0f), p + V3(0f, rise, 0f)); return way.takeIf { clash(listOf(a) + way + way.last(), bodies, 0f) == 0f } }
    private fun cross(p: List<V3>, q: List<V3>): Boolean { for (i in 2 until p.size - 2) for (k in 2 until q.size - 2) { val d = p[i] - q[k]; if (d dot d < 1.7f) return true }; return false }
    private class Way(val side: Float, val up: Float, val out: Float)
    private companion object {
        /** The thickness of a probe along its length. */ val PEN = (listOf(3f, 3.6f, 4.5f, 5.5f, 6.5f, 7.5f, 8f, 8.6f, 9f) + (10..26 step 2).map { it.toFloat() }).map { it to when { it < 3.6f -> 0.6f; it < 5f -> 1.6f; it < 7.5f -> 2f; it < 9.5f -> 2.6f; else -> 1.7f } }
       
        fun bodies(b: BbPart, part: Part, project: Project, lib: PartSource, placer: Placer): List<Body> { val def = lib.of(project.circuit, part) ?: return emptyList(); val pose = placer.pose(b)
            return shapeOf(def, part).draw(Look(part, def, placer.span(b))).map { it.moved(pose) }.map { p -> val r = Relief.of(p); Body(p.at, b.part, "${part.refDes} ${p.key}", r, p.at.back(), p.at.point(lerp(r.low, r.high, 0.5f)), (r.high - r.low).length / 2) } }
        /** Other ways for a wire to go, the least odd first. */ val ways = listOf(1f, 1.5f, 2.2f, 3.2f, 4.5f).flatMap { u -> listOf(0f, 4f, -4f, 8f, -8f, 13f, -13f, 19f, -19f, 27f, -27f).flatMap { s -> listOf(0.12f, 0f, -0.15f).map { Way(s, u, it) } } }.sortedBy { (it.up - 1) * 9 + abs(it.side) * 0.9f + (0.12f - it.out) * 12 } }
}
