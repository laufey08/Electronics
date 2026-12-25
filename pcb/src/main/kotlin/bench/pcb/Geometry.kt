package bench.pcb

import bench.model.Nm
import com.github.micycle1.clipper2.Clipper
import com.github.micycle1.clipper2.core.*
import com.github.micycle1.clipper2.engine.PointInPolygonResult
import com.github.micycle1.clipper2.offset.*
import kotlin.math.*

operator fun Nm.plus(o: Nm) = Nm(x + o.x, y + o.y)
operator fun Nm.minus(o: Nm) = Nm(x - o.x, y - o.y)
fun Nm.far(o: Nm) = hypot((x - o.x).toDouble(), (y - o.y).toDouble())

/** A point, line or convex polygon, [core], made fatter by [r] all around. Every pad, track, via and hole is one of these, so one distance function serves all rules. */
class Blob(val core: List<Nm>, val r: Long) {
    val box = Box(core.minOf { it.x } - r, core.minOf { it.y } - r, core.maxOf { it.x } + r, core.maxOf { it.y } + r)
    fun grow(d: Long) = Blob(core, r + d)
    /** The distance between the edges in nanometres. 0 or less when they touch. */
    fun gap(o: Blob): Double = apart(core, o.core) - r - o.r
    fun gap(p: Nm): Double = apart(core, listOf(p)) - r
    /** The outline as a polygon. Round parts are drawn a little outside the true curve, at most two micrometres. */
    fun path(): Path64 = if (r == 0L) Path64(core.map { Point64(it.x, it.y) }) else { val c = middle(); val out = ArrayList<Point64>(); val n = steps(r); val k = r / cos(PI / n)
        // The convex hull of a circle at every corner, taken in order around the core.
        if (core.size == 1) for (i in 0 until n) { val a = 2 * PI * (i + 0.5) / n; out += Point64((c.x + k * cos(a)).roundToLong(), (c.y + k * sin(a)).roundToLong()) }
        else { val ring = if (area(core) < 0) core.reversed() else core; for (i in ring.indices) { val p = ring[i]; val a = ring[(i + ring.size - 1) % ring.size]; val b = ring[(i + 1) % ring.size]; val from = atan2((p.y - a.y).toDouble(), (p.x - a.x).toDouble()) - PI / 2; var to = atan2((b.y - p.y).toDouble(), (b.x - p.x).toDouble()) - PI / 2; while (to < from - 1e-9) to += 2 * PI; val m = max(1, ceil((to - from) / (2 * PI) * n).toInt()); val q = r / cos((to - from) / m / 2); for (j in 0 until m) { val t = from + (to - from) * (j + 0.5) / m; out += Point64((p.x + q * cos(t)).roundToLong(), (p.y + q * sin(t)).roundToLong()) } } }
        Path64(out) }
    fun middle() = Nm(core.sumOf { it.x } / core.size, core.sumOf { it.y } / core.size)
    companion object {
        fun line(a: Nm, b: Nm, width: Long) = Blob(if (a == b) listOf(a) else listOf(a, b), width / 2)
            fun disc(c: Nm, d: Long) = Blob(listOf(c), d / 2)
        private fun steps(r: Long): Int { val e = 2000.0; return ceil(PI / acos(1 / (1 + e / max(r, 4000L)))).toInt().coerceIn(12, 96) }
        private fun area(p: List<Nm>): Double { var s = 0.0; for (i in p.indices) { val a = p[i]; val b = p[(i + 1) % p.size]; s += a.x.toDouble() * b.y - b.x.toDouble() * a.y }; return s }
        private fun cross(o: Nm, a: Nm, b: Nm) = (a.x - o.x).toDouble() * (b.y - o.y) - (a.y - o.y).toDouble() * (b.x - o.x)
        private fun inside(p: Nm, c: List<Nm>): Boolean { if (c.size < 3) return false; var pos = false; var neg = false; for (i in c.indices) { val s = cross(c[i], c[(i + 1) % c.size], p); if (s > 0) pos = true; if (s < 0) neg = true }; return !(pos && neg) }
        fun toLine(p: Nm, a: Nm, b: Nm): Double { val dx = (b.x - a.x).toDouble(); val dy = (b.y - a.y).toDouble(); val l = dx * dx + dy * dy; if (l == 0.0) return p.far(a); val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / l).coerceIn(0.0, 1.0); return hypot(p.x - a.x - t * dx, p.y - a.y - t * dy) }
        fun between(a: Nm, b: Nm, c: Nm, d: Nm): Double { val s1 = cross(a, b, c); val s2 = cross(a, b, d); val s3 = cross(c, d, a); val s4 = cross(c, d, b); if ((s1 > 0) != (s2 > 0) && (s3 > 0) != (s4 > 0) && s1 != 0.0 && s2 != 0.0 && s3 != 0.0 && s4 != 0.0) return 0.0; return min(min(toLine(a, c, d), toLine(b, c, d)), min(toLine(c, a, b), toLine(d, a, b))) }
        private fun apart(p: List<Nm>, q: List<Nm>): Double { if (p.size == 1 && q.size == 1) return p[0].far(q[0]); if (inside(p[0], q) || inside(q[0], p)) return 0.0; var best = Double.MAX_VALUE; val np = if (p.size < 3) 1 else p.size; val nq = if (q.size < 3) 1 else q.size
            for (i in 0 until np) for (k in 0 until nq) { val d = between(p[i], p[(i + 1) % p.size], q[k], q[(k + 1) % q.size]); if (d < best) best = d }; return best }
    }
}

/** Areas with holes, as closed outlines: outer ones run one way, holes the other. */
typealias Area = Paths64
fun area(paths: Iterable<Path64>) = Paths64().apply { addAll(paths) }
fun polygon(p: List<Nm>) = Path64(p.map { Point64(it.x, it.y) }).let { if (Clipper.area(it) < 0) Clipper.reversePath(it) else it }
fun Area.join(o: Area = Paths64()): Area = Clipper.union(this, o, FillRule.NonZero)
fun Area.minus(o: Area): Area = Clipper.difference(this, o, FillRule.NonZero)
fun Area.both(o: Area): Area = Clipper.intersect(this, o, FillRule.NonZero)
fun Area.grow(d: Long, sharp: Boolean = false): Area = Clipper.inflatePaths(this, d.toDouble(), if (sharp) JoinType.Miter else JoinType.Round, EndType.Polygon, 2.0, 2000.0)
fun Area.size(): Double = Clipper.area(this) / MM / MM
/** Positive for an outer outline. */ fun Path64.turn(): Double = Clipper.area(this)
fun Path64.points() = map { Nm(it.x, it.y) }
fun Path64.holds(p: Nm) = Clipper.pointInPolygon(Point64(p.x, p.y), this) != PointInPolygonResult.IsOutside
/** One connected piece: its outline and the holes in it. */
class Piece2(val outline: Path64, val holes: List<Path64>) { val box = outline.points().let { p -> Box(p.minOf { it.x }, p.minOf { it.y }, p.maxOf { it.x }, p.maxOf { it.y }) }; val area get() = area(listOf(outline) + holes)
    /** The outline and then the holes, as plain points. */ val rings: List<List<Nm>> get() = (listOf(outline) + holes).map { it.points() }
    fun touches(b: Blob): Boolean { if (!box.hits(b.box)) return false; val m = b.core[0]; if (outline.holds(m) && holes.none { it.holds(m) }) return true; return (listOf(outline) + holes).any { ring -> val p = ring.points(); p.indices.any { i -> val s = Blob(listOf(p[i], p[(i + 1) % p.size]).distinct(), 0); b.gap(s) <= 0 } } } }
fun Area.pieces(): List<Piece2> { val (out, holes) = partition { it.turn() > 0 }; val mine = out.associateWith { ArrayList<Path64>() }; for (h in holes) { val p = h.points().first(); out.filter { it.holds(p) }.minByOrNull { it.turn() }?.let { mine.getValue(it) += h } }; return out.map { Piece2(it, mine.getValue(it)) } }

/** Finds what is near without looking at everything. */
class Near<T>(private val cell: Long = 2 * MM) { private val map = HashMap<Long, ArrayList<Pair<Box, T>>>(); private fun key(x: Long, y: Long) = x * 1_000_003L + y
    private inline fun cells(b: Box, f: (Long) -> Unit) { for (x in Math.floorDiv(b.l, cell)..Math.floorDiv(b.r, cell)) for (y in Math.floorDiv(b.t, cell)..Math.floorDiv(b.b, cell)) f(key(x, y)) }
    fun add(b: Box, t: T) = cells(b) { map.getOrPut(it) { ArrayList() } += b to t }
    fun at(b: Box): Set<T> { val s = LinkedHashSet<T>(); cells(b) { k -> map[k]?.forEach { (o, t) -> if (o.l <= b.r && b.l <= o.r && o.t <= b.b && b.t <= o.b) s += t } }; return s } }
