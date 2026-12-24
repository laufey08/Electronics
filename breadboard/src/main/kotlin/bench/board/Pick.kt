package bench.board

import bench.model.*
import kotlin.math.*

/** Finds what a finger points at. Near misses count, because fingers are wide: [slack] is in millimetres at the distance of the thing. */
class Picker(private val project: Project, private val lib: PartSource) {
    private val placer = Placer(project, lib); private val scene = Scene(project, lib)
    private class Solid(val id: PartId, val back: M4, val lo: V3, val hi: V3)
    private val solids = project.breadboard.parts.mapNotNull { b -> val s = project.circuit.parts[b.part]?.let(placer::shape) ?: return@mapNotNull null; val long = max(s.size.x, if (s.legs is Bent) placer.span(b) else 0f) / 2
        val standing = s.legs is Bent && s.size.x > s.size.z * 1.6f && placer.span(b) < s.size.x + 1.6f && s.size.x < 21f && s.size.y < s.size.x * 0.7f; val c = s.centre
        val lo = V3(c.x - long, 0f, c.z - s.size.z / 2); val hi = V3(c.x + long, if (standing) s.size.x + 3f else s.size.y, c.z + s.size.z / 2); Solid(b.part, placer.pose(b).back(), lo, hi) }
    /** The corners of the box around a part, to draw a frame around it. */
    fun box(id: PartId): List<V3> = solids.firstOrNull { it.id == id }?.let { s -> val b = project.breadboard.parts.first { it.part == id }; val m = placer.pose(b); listOf(s.lo.x, s.hi.x).flatMap { x -> listOf(s.lo.y, s.hi.y).flatMap { y -> listOf(s.lo.z, s.hi.z).map { z -> m.point(V3(x, y, z)) } } } }.orEmpty()
    private val wires by lazy { project.breadboard.jumpers.mapNotNull { j -> scene.path(j)?.let { j.id to it } } }

    fun part(r: Ray, slack: Float = 0f): Pair<PartId, Float>? = solids.mapNotNull { s -> val o = s.back.point(r.from); val d = s.back.direction(r.dir); var t0 = 0f; var t1 = Float.MAX_VALUE
        fun slab(o: Float, d: Float, a: Float, b: Float) { val lo = a - slack; val hi = b + slack; if (abs(d) < 1e-6f) { if (o < lo || o > hi) t1 = -1f } else { val u = (lo - o) / d; val v = (hi - o) / d; t0 = max(t0, min(u, v)); t1 = min(t1, max(u, v)) } }
        slab(o.x, d.x, s.lo.x, s.hi.x); slab(o.y, d.y, s.lo.y, s.hi.y); slab(o.z, d.z, s.lo.z, s.hi.z); if (t0 <= t1) s.id to t0 else null }.minByOrNull { it.second }
    fun wire(r: Ray, slack: Float = 1.2f): Pair<String, Float>? = wires.mapNotNull { (id, p) -> (0 until p.size - 1).mapNotNull { i -> close(r, p[i], p[i + 1]) }.filter { it.first < 0.75f + slack }.minByOrNull { it.first }?.let { id to it.second } }.minByOrNull { it.second }
    /** Smallest distance between the ray and a piece of wire, and how far along the ray. */
    private fun close(r: Ray, a: V3, b: V3): Pair<Float, Float>? { val u = b - a; val w = a - r.from; val bb = u dot r.dir; val c = u dot u; val d = u dot w; val e = r.dir dot w; val den = c - bb * bb; val s = (if (den < 1e-6f) 0f else (bb * e - d) / den).coerceIn(0f, 1f); val p = a + u * s; val t = (p - r.from) dot r.dir; return if (t < 0) null else (p - r.at(t)).length to t }
    private val probes = scene.pens.map { (id, p) -> Triple(id, p.at.point(V3(0f, 0f, 0f)), p.at.point(V3(0f, 26f, 0f))) }
    /** Where the tip of each probe is. */
    val tips = probes.associate { it.first to it.second }
    fun thing(r: Ray, slack: Float): Thing? { probes.mapNotNull { (id, a, b) -> close(r, a, b)?.takeIf { it.first < 2f + slack / 2 }?.let { id to it.second } }.minByOrNull { it.second }?.let { return Thing.OfProbe(it.first) }
        val exact = part(r); val w = wire(r, 0.4f); val hit = if (exact != null && (w == null || exact.second <= w.second)) Thing.OfPart(exact.first) else w?.let { Thing.OfWire(it.first) }
        if (hit != null) return hit; wire(r, slack)?.let { return Thing.OfWire(it.first) }; part(r, slack)?.let { return Thing.OfPart(it.first) }; val p = r.plane(TOP) ?: return null; return project.breadboard.boards.firstOrNull { it.covers(p.x / PITCH, p.z / PITCH) }?.let { Thing.OfBoard(it.id) } }
}
