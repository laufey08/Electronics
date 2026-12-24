package bench.board

import bench.library.PartLibrary
import bench.model.*
import kotlin.math.*
import kotlin.test.*

/** Nothing of a part may float beside it: pins, knobs and print all touch the body. */
class WholeTest {
    private val lib = PartLibrary.bundled()
    private class Lump(val name: String, val tris: List<List<V3>>) { val pts = tris.flatten(); val lo = V3(pts.minOf { it.x }, pts.minOf { it.y }, pts.minOf { it.z }); val hi = V3(pts.maxOf { it.x }, pts.maxOf { it.y }, pts.maxOf { it.z })
        val dots by lazy { tris.flatMap { (a, b, c) -> val n = ceil(max(max((b - a).length, (c - a).length), (c - b).length) / 0.25f).toInt().coerceIn(1, 60); (0..n).flatMap { i -> (0..n - i).map { k -> a + (b - a) * (i / n.toFloat()) + (c - a) * (k / n.toFloat()) } } } }
        fun near(o: Lump, d: Float) = lo.x < o.hi.x + d && hi.x > o.lo.x - d && lo.y < o.hi.y + d && hi.y > o.lo.y - d && lo.z < o.hi.z + d && hi.z > o.lo.z - d
        fun holds(o: Lump) = lo.x <= o.lo.x && lo.y <= o.lo.y && lo.z <= o.lo.z && hi.x >= o.hi.x && hi.y >= o.hi.y && hi.z >= o.hi.z
        fun touches(o: Lump) = near(o, TOUCH) && (holds(o) || o.holds(this) || close(o) || o.close(this))
        fun close(o: Lump) = dots.any { p -> p.x > o.lo.x - TOUCH && p.y > o.lo.y - TOUCH && p.z > o.lo.z - TOUCH && p.x < o.hi.x + TOUCH && p.y < o.hi.y + TOUCH && p.z < o.hi.z + TOUCH && o.tris.any { apart(p, it) < TOUCH } } }
    /** Separate surfaces of a mesh, found by the corners they share. */
    private fun lumps(p: Piece): List<Lump> { val m = Mesher().apply(p.build).build(); val v = m.positions; fun at(i: Int) = p.at.point(V3(v[i * 3], v[i * 3 + 1], v[i * 3 + 2]))
        val uf = UnionFind<Any>(); fun key(q: V3) = Triple((q.x * 200).roundToInt(), (q.y * 200).roundToInt(), (q.z * 200).roundToInt())
        val t = m.indices.toList().chunked(3).map { it.map(::at) }; t.forEach { (a, b, c) -> uf.join(key(a), key(b)); uf.join(key(b), key(c)) }; return t.groupBy { uf.find(key(it[0])) }.values.map { Lump(p.key, it) } }

    @Test fun `every part hangs together`() { val seen = HashSet<String>(); val bad = ArrayList<String>()
        for (d in lib.parts.values) for (k in d.packages.ifEmpty { listOf(null) }) { if (!seen.add((k?.id ?: d.id.v) + if (d.category in setOf("Sources", "Switches", "Microcontrollers")) d.id.v else "")) continue; val part = Part(PartId("x"), "X1", d.id, pkg = k?.id); val s = shapeOf(d, part)
            val l = s.legs; for (span in if (l is Bent) (l.span..l.max).toList() else listOf(0)) { val all = s.draw(Look(part, d, span * PITCH)).flatMap(::lumps); val uf = UnionFind<Int>(); val boxes = all.indices.toList()
                for (i in boxes) for (j in i + 1 until all.size) if (uf.find(i) != uf.find(j) && all[i].touches(all[j])) uf.join(i, j)
                val groups = boxes.groupBy { uf.find(it) }.values.sortedByDescending { g -> g.sumOf { all[it].tris.size } }; if (groups.size > 1) bad += "${d.id.v} in ${k?.id}, span $span: " + groups.drop(1).joinToString("; ") { g -> g.joinToString { val o = all[it]; "${o.name} at %.1f %.1f %.1f to %.1f %.1f %.1f".format(o.lo.x, o.lo.y, o.lo.z, o.hi.x, o.hi.y, o.hi.z) }.take(160) }.take(400) } }
        println("${seen.size} bodies, ${bad.size} fall apart\n" + bad.joinToString("\n")); assertTrue(seen.size > 60); assertEquals(0, bad.size) }
    private companion object { const val TOUCH = 0.15f
        fun apart(p: V3, t: List<V3>): Float { val (a, b, c) = t; val ab = b - a; val ac = c - a; val n = ab cross ac; val nn = n dot n
            if (nn > 1e-12f) { val d = p - a; val g = ((ab cross d) dot n) / nn; val e = ((d cross ac) dot n) / nn; if (g >= 0 && e >= 0 && g + e <= 1) return abs(d dot n) / sqrt(nn) }
            fun edge(u: V3, v: V3): Float { val w = v - u; val k = w dot w; val s = if (k < 1e-12f) 0f else (((p - u) dot w) / k).coerceIn(0f, 1f); return (p - (u + w * s)).length }; return min(edge(a, b), min(edge(b, c), edge(a, c))) } }
}
