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
    private fun depth(x: Float, y: Float, z: Float, r: Float): Float { val c = column(x, z); return if (c < 0 || hi[c] < lo[c]) 0f else min(hi[c] - (y - r), y + r - lo[c]) }
    fun depth(p: V3, r: Float): Float { if (p.x < low.x - r || p.x > high.x + r || p.z < low.z - r || p.z > high.z + r || p.y < low.y - r || p.y > high.y + r) return 0f
        return max(depth(p.x, p.y, p.z, r), max(max(depth(p.x - r, p.y, p.z, 0f), depth(p.x + r, p.y, p.z, 0f)), max(depth(p.x, p.y, p.z - r, 0f), depth(p.x, p.y, p.z + r, 0f)))) }
    companion object { private const val GRID = 0.5f; private val known = java.util.concurrent.ConcurrentHashMap<String, Relief>(); fun of(p: Piece) = known.getOrPut(p.key) { Relief(Mesher().apply(p.build).build()) } }
}

/** Every body on the bench, for wires to keep clear of. */
class Obstacles(project: Project, lib: PartSource, placer: Placer = Placer(project, lib)) {
    private class Body(val at: M4, val part: PartId, val name: String, val r: Relief, val back: M4, val mid: V3, val reach: Float)
    private val bodies = project.breadboard.parts.flatMap { b -> val part = project.circuit.parts[b.part] ?: return@flatMap emptyList(); val def = lib.of(project.circuit, part) ?: return@flatMap emptyList(); val pose = placer.pose(b)
        shapeOf(def, part).draw(Look(part, def, placer.span(b))).map { it.moved(pose) }.map { p -> val r = Relief.of(p); Body(p.at, b.part, "${part.refDes} ${p.key}", r, p.at.back(), p.at.point(lerp(r.low, r.high, 0.5f)), (r.high - r.low).length / 2) } }
    /** How far a ball reaches into something solid, or 0. */
    fun depth(p: V3, r: Float): Float = bodies.maxOfOrNull { it.depth(p, r) } ?: 0f
    fun what(p: V3, r: Float) = bodies.maxByOrNull { it.depth(p, r) }?.takeIf { it.depth(p, r) > 0 }?.name
    private fun Body.depth(p: V3, r: Float): Float { val d = p - mid; val far = reach + r; return if (d dot d > far * far) 0f else this.r.depth(back.point(p), r) }
    /** Parts that are inside each other, by more than bodies give way. */
    fun merged(): List<String> = bodies.flatMap { a -> bodies.filter { it.part != a.part && (it.mid - a.mid).let { d -> d dot d < (it.reach + a.reach).pow(2) } }.mapNotNull { b -> val m = a.r.points; val to = a.at; val deep = (m.indices step 3).maxOf { i -> val p = to.point(V3(m[i], m[i + 1], m[i + 2])); b.depth(p + (a.mid - p).unit() * 0.4f, 0f) }; if (deep > 0.5f) "%.1f mm: ${a.name} in ${b.name}".format(deep) else null } }
    /** How much of a path is inside bodies. The ends are in their holes, and do not count. [enough] stops the search early. */
    private fun clash(path: List<V3>, near: List<Body>, enough: Float): Float { var sum = 0f; for (i in 1 until path.size - 2) { val a = path[i]; val b = path[i + 1]; val n = ceil((b - a).length / 0.6f).toInt().coerceAtLeast(1); for (k in 0 until n) { val p = lerp(a, b, k / n.toFloat()); for (o in near) sum += o.depth(p, 0.62f).coerceAtLeast(0f); if (sum > enough) return sum } }; return sum }

    /** Where a wire comes out of its hole, [lip] above it. Next to a body that hangs over the hole, the bare tip is bent away from it. */
    private fun exit(a: V3, lip: Float, near: List<Body>): V3 { val p = a + V3(0f, lip, 0f); fun free(q: V3) = near.none { it.depth(q, 0.62f) > 0 || it.depth(q + V3(0f, 1.6f, 0f), 0.62f) > 0 }
        if (free(p)) return p
        for (r in 1..8) for (k in 0 until 16) { val t = k * PI_F / 8; val q = p + V3(cos(t), 0f, sin(t)) * (r * 0.5f); if (free(q)) return q }; return p }
    /** An arc that hangs clear of everything: as it would hang by itself if it can, otherwise to one side or higher. Wires that are already there, [others], are kept clear of when there is a choice. */
    fun arc(a: V3, b: V3, id: String, others: List<List<V3>> = emptyList()): List<V3> { val m = lerp(a, b, 0.5f); val far = (b - a).length / 2 + 45; val near = bodies.filter { val d = it.mid - m; val r = far + it.reach; d dot d < r * r }
        val p0 = exit(a, 2.2f, near); val q0 = exit(b, 2.2f, near); fun way(side: Float, up: Float, out: Float) = hang(a, b, id, side, up, out, p0, q0)
        var best = way(0f, 1f, 0.12f); var worst = clash(best, near, 1e9f); if (worst == 0f && others.none { cross(best, it) }) return best; var free = best.takeIf { worst == 0f }; val first = lean(id)
        for (h in ways) { val p = way(if (first < 0) -h.side else h.side, h.up, h.out); val c = clash(p, near, worst); if (c == 0f) { if (free == null) { free = p; worst = 1e-6f }; if (others.none { cross(p, it) }) return p } else if (free == null && c < worst) { worst = c; best = p } }
        return free ?: best }
    /** The same for a wire laid by hand: it keeps its course over the board, and goes up as far as it must. */
    fun route(a: V3, b: V3, j: Jumper): List<V3> { val p0 = exit(a, 1.6f, bodies); val q0 = exit(b, 1.6f, bodies); fun at(h: Float) = route(a, b, j.bends, h, p0, q0)
        var h = j.height.toFloat(); while (h < 60 && clash(at(h), bodies, 0f) > 0) h += 1.5f; return at(if (h >= 60) j.height.toFloat() else h) }
    private fun cross(p: List<V3>, q: List<V3>): Boolean { for (i in 2 until p.size - 2) for (k in 2 until q.size - 2) { val d = p[i] - q[k]; if (d dot d < 1.7f) return true }; return false }
    private class Way(val side: Float, val up: Float, val out: Float)
    private companion object { /** Other ways for a wire to go, the least odd first. */ val ways = listOf(1f, 1.5f, 2.2f, 3.2f, 4.5f).flatMap { u -> listOf(0f, 4f, -4f, 8f, -8f, 13f, -13f, 19f, -19f, 27f, -27f).flatMap { s -> listOf(0.12f, 0f, -0.15f).map { Way(s, u, it) } } }.sortedBy { (it.up - 1) * 9 + abs(it.side) * 0.9f + (0.12f - it.out) * 12 } }
}
