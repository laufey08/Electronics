package bench.board

import kotlin.math.*

/** Millimetres. x points right, y up and z towards the viewer. */
data class V3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: V3) = V3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: V3) = V3(x - o.x, y - o.y, z - o.z)
    operator fun times(k: Float) = V3(x * k, y * k, z * k)
    infix fun dot(o: V3) = x * o.x + y * o.y + z * o.z
    infix fun cross(o: V3) = V3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    val length get() = sqrt(this dot this)
    fun unit() = length.let { if (it < 1e-9f) V3(0f, 1f, 0f) else this * (1 / it) }
}
fun lerp(a: V3, b: V3, t: Float) = a + (b - a) * t

/** A move and turn, stored column by column as graphics chips want it. */
class M4(val m: FloatArray) {
    operator fun times(o: M4) = M4(FloatArray(16) { i -> val c = i / 4; val r = i % 4; (0..3).sumOf { k -> (m[k * 4 + r] * o.m[c * 4 + k]).toDouble() }.toFloat() })
    fun point(p: V3) = V3(m[0] * p.x + m[4] * p.y + m[8] * p.z + m[12], m[1] * p.x + m[5] * p.y + m[9] * p.z + m[13], m[2] * p.x + m[6] * p.y + m[10] * p.z + m[14])
    fun direction(p: V3) = V3(m[0] * p.x + m[4] * p.y + m[8] * p.z, m[1] * p.x + m[5] * p.y + m[9] * p.z, m[2] * p.x + m[6] * p.y + m[10] * p.z)
    /** Undoes a transform that only moves and turns. */
    fun back() = M4(floatArrayOf(m[0], m[4], m[8], 0f, m[1], m[5], m[9], 0f, m[2], m[6], m[10], 0f, 0f, 0f, 0f, 1f)).let { r -> val t = r.direction(V3(m[12], m[13], m[14])); r.m[12] = -t.x; r.m[13] = -t.y; r.m[14] = -t.z; r }
    override fun equals(other: Any?) = other is M4 && m.contentEquals(other.m)
    override fun hashCode() = m.contentHashCode()
    companion object {
        val ONE = M4(floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f))
        fun move(x: Float, y: Float, z: Float) = M4(floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, x, y, z, 1f))
        fun move(p: V3) = move(p.x, p.y, p.z)
        /** Turns by [a] radians around an axis; around y a positive angle is clockwise seen from above. */
        fun turnY(a: Float): M4 { val c = cos(a); val s = sin(a); return M4(floatArrayOf(c, 0f, s, 0f, 0f, 1f, 0f, 0f, -s, 0f, c, 0f, 0f, 0f, 0f, 1f)) }
        fun turnX(a: Float): M4 { val c = cos(a); val s = sin(a); return M4(floatArrayOf(1f, 0f, 0f, 0f, 0f, c, s, 0f, 0f, -s, c, 0f, 0f, 0f, 0f, 1f)) }
        fun turnZ(a: Float): M4 { val c = cos(a); val s = sin(a); return M4(floatArrayOf(c, s, 0f, 0f, -s, c, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)) }
    }
}
const val PI_F = PI.toFloat()

/** A finished shape: triangles with a colour and a finish at every corner. [clear] ones let light through. */
class Mesh(val positions: FloatArray, val normals: FloatArray, /** Red, green, blue, opacity. */ val colours: ByteArray, /** Roughness and metalness. */ val finish: FloatArray, val indices: IntArray) {
    val corners get() = positions.size / 3
    val low: V3; val high: V3
    init { val lo = FloatArray(3) { Float.MAX_VALUE }; val hi = FloatArray(3) { -Float.MAX_VALUE }; for (i in positions.indices) { val k = i % 3; lo[k] = min(lo[k], positions[i]); hi[k] = max(hi[k], positions[i]) }; low = V3(lo[0], lo[1], lo[2]); high = V3(hi[0], hi[1], hi[2]) }
    /** The turn that carries the z axis onto each normal: the form in which the renderer takes normals. */
    fun tangents(): FloatArray { val q = FloatArray(corners * 4); for (i in 0 until corners) { val x = normals[i * 3]; val y = normals[i * 3 + 1]; val z = normals[i * 3 + 2]
        if (z < -0.9999f) { q[i * 4] = 1f; q[i * 4 + 3] = 1e-4f } else { val w = 1 + z; val n = sqrt(x * x + y * y + w * w); q[i * 4] = -y / n; q[i * 4 + 1] = x / n; q[i * 4 + 3] = w / n } }; return q }
}

/** Builds a [Mesh] from simple solids. Everything is placed through [at], and takes the current colour and finish. */
class Mesher {
    private val p = Floats(); private val n = Floats(); private val f = Floats(); private var c = ByteArray(1024); private var cn = 0; private var ix = IntArray(1024); private var ixn = 0
    private var at = M4.ONE
    var colour = 0x808080; var alpha = 255; var rough = 0.5f; var metal = 0f

    fun paint(rgb: Int, rough: Float = 0.5f, metal: Float = 0f, alpha: Int = 255) = apply { colour = rgb; this.rough = rough; this.metal = metal; this.alpha = alpha }
    fun <T> at(m: M4, f: Mesher.() -> T): T { val old = at; at = old * m; try { return f() } finally { at = old } }
    fun <T> at(x: Float, y: Float, z: Float, f: Mesher.() -> T) = at(M4.move(x, y, z), f)

    private fun corner(v: V3, normal: V3): Int {
        val a = at.point(v); val b = at.direction(normal).unit(); p.add(a.x); p.add(a.y); p.add(a.z); n.add(b.x); n.add(b.y); n.add(b.z); f.add(rough); f.add(metal)
        if (cn + 4 > c.size) c = c.copyOf(c.size * 2); c[cn++] = (colour shr 16).toByte(); c[cn++] = (colour shr 8).toByte(); c[cn++] = colour.toByte(); c[cn++] = alpha.toByte(); return p.size / 3 - 1
    }
    private fun tri(a: Int, b: Int, d: Int) { if (ixn + 3 > ix.size) ix = ix.copyOf(ix.size * 2); ix[ixn++] = a; ix[ixn++] = b; ix[ixn++] = d }

    /** A flat face; corners go anticlockwise as seen from outside. */
    fun face(vararg v: V3) { val m = ((v[1] - v[0]) cross (v[2] - v[0])).unit(); val i = v.map { corner(it, m) }; for (k in 1 until v.size - 1) tri(i[0], i[k], i[k + 1]) }

    /** Turns a side view (radius, height) around the y axis. Corners sharper than 40 degrees stay sharp. */
    fun lathe(vararg side: Pair<Float, Float>, steps: Int = 24, sweep: Float = 2 * PI_F) {
        val s = side.toList(); fun nrm(i: Int): Pair<Float, Float> { val (r0, y0) = s[i]; val (r1, y1) = s[i + 1]; val l = hypot(r1 - r0, y1 - y0).coerceAtLeast(1e-6f); return (y1 - y0) / l to (r0 - r1) / l }
        for (i in 0 until s.size - 1) {
            val me = nrm(i); fun mix(o: Pair<Float, Float>) = if (me.first * o.first + me.second * o.second > 0.76f) (me.first + o.first) to (me.second + o.second) else me
            val n0 = if (i > 0) mix(nrm(i - 1)) else me; val n1 = if (i < s.size - 2) mix(nrm(i + 1)) else me
            var a = -1; var b = -1
            for (k in 0..steps) { val t = sweep * k / steps; val x = cos(t); val z = -sin(t)
                val a1 = corner(V3(s[i].first * x, s[i].second, s[i].first * z), V3(n0.first * x, n0.second, n0.first * z)); val b1 = corner(V3(s[i + 1].first * x, s[i + 1].second, s[i + 1].first * z), V3(n1.first * x, n1.second, n1.first * z))
                if (k > 0) { if (s[i].first > 1e-5f) tri(a, a1, b1); if (s[i + 1].first > 1e-5f) tri(a, b1, b) }; a = a1; b = b1 }
        }
    }
    fun cylinder(r: Float, y0: Float, y1: Float, edge: Float = 0f, steps: Int = 24) = if (edge <= 0) lathe(0f to y0, r to y0, r to y1, 0f to y1, steps = steps) else lathe(0f to y0, r - edge to y0, r to y0 + edge, r to y1 - edge, r - edge to y1, 0f to y1, steps = steps)

    /** A solid with the same outline all the way up. The outline is seen from above, going round clockwise in (x, z), and must be convex. */
    fun prism(outline: List<Pair<Float, Float>>, y0: Float, y1: Float, edge: Float = 0f, smooth: Boolean = false) {
        val o = outline; val m = o.size; val cx = o.map { it.first }.average().toFloat(); val cz = o.map { it.second }.average().toFloat(); val big = o.maxOf { hypot(it.first - cx, it.second - cz) }
        fun inner(k: Int) = o[k].let { (x, z) -> val s = 1 - edge / big; cx + (x - cx) * s to cz + (z - cz) * s }
        val cap = (0 until m).map { if (edge > 0) inner(it) else o[it] }
        val i = cap.map { corner(V3(it.first, y1, it.second), V3(0f, 1f, 0f)) }; for (k in 1 until m - 1) tri(i[0], i[k + 1], i[k])
        val j = o.map { corner(V3(it.first, y0, it.second), V3(0f, -1f, 0f)) }; for (k in 1 until m - 1) tri(j[0], j[k], j[k + 1])
        fun side(k: Int): V3 { val (x0, z0) = o[k]; val (x1, z1) = o[(k + 1) % m]; return V3(z1 - z0, 0f, x0 - x1).unit().let { if (it.x * ((x0 + x1) / 2 - cx) + it.z * ((z0 + z1) / 2 - cz) < 0) it * -1f else it } }
        val top = y1 - edge
        for (k in 0 until m) { val e = (k + 1) % m; val s = side(k); fun soft(q: Int): V3 { val t = side(q); return if (smooth && (t dot s) > 0.7f) (t + s).unit() else s }; val n0 = soft((k + m - 1) % m); val n1 = soft(e)
            val a = V3(o[k].first, y0, o[k].second); val b = V3(o[e].first, y0, o[e].second); val up = V3(0f, top - y0, 0f)
            val q = intArrayOf(corner(a, n0), corner(b, n1), corner(b + up, n1), corner(a + up, n0)); tri(q[0], q[2], q[1]); tri(q[0], q[3], q[2])
            if (edge > 0) { val v = V3(0f, 1f, 0f); val w = intArrayOf(corner(a + up, n0 + v), corner(b + up, n1 + v), corner(V3(cap[e].first, y1, cap[e].second), n1 + v), corner(V3(cap[k].first, y1, cap[k].second), n0 + v)); tri(w[0], w[2], w[1]); tri(w[0], w[3], w[2]) } }
    }
    /** A block standing on y0, centred on x and z. */
    fun box(w: Float, y0: Float, y1: Float, d: Float, edge: Float = 0f, x: Float = 0f, z: Float = 0f) = prism(listOf(x - w / 2 to z - d / 2, x + w / 2 to z - d / 2, x + w / 2 to z + d / 2, x - w / 2 to z + d / 2), y0, y1, edge)
    /** A block with rounded upright corners. */
    fun rounded(w: Float, y0: Float, y1: Float, d: Float, r: Float, edge: Float = 0f, x: Float = 0f, z: Float = 0f) = prism(listOf(1 to 1, -1 to 1, -1 to -1, 1 to -1).flatMapIndexed { q, (sx, sz) -> (0..4).map { k -> val a = PI_F / 2 * (q + k / 4f); x + sx * (w / 2 - r) + r * cos(a) to z + sz * (d / 2 - r) + r * sin(a) } }, y0, y1, edge, smooth = true)

    /** A round wire through the given points. */
    fun tube(path: List<V3>, r: Float, steps: Int = 8, capped: Boolean = true) {
        if (path.size < 2) return
        var side = (path[1] - path[0]).unit().let { d -> (if (abs(d.y) < 0.9f) V3(0f, 1f, 0f) else V3(1f, 0f, 0f)) cross d }.unit(); var last = IntArray(0)
        for (i in path.indices) {
            val d = (path[min(i + 1, path.size - 1)] - path[max(i - 1, 0)]).unit(); side = (side - d * (side dot d)).unit(); val up = d cross side
            val ring = IntArray(steps + 1) { k -> val a = 2 * PI_F * k / steps; val o = side * cos(a) + up * sin(a); corner(path[i] + o * r, o) }
            if (i > 0) for (k in 0 until steps) { tri(last[k], last[k + 1], ring[k + 1]); tri(last[k], ring[k + 1], ring[k]) }
            if (capped && (i == 0 || i == path.size - 1)) { val o = if (i == 0) d * -1f else d; val m = corner(path[i], o); val e = IntArray(steps + 1) { k -> val a = 2 * PI_F * k / steps; corner(path[i] + (side * cos(a) + up * sin(a)) * r, o) }; for (k in 0 until steps) if (i == 0) tri(m, e[k + 1], e[k]) else tri(m, e[k], e[k + 1]) }
            last = ring
        }
    }
    /** A flat strip of metal following a path in one plane; [width] runs across that plane. */
    fun strip(path: List<V3>, width: Float, thick: Float) { for (i in 0 until path.size - 1) { val a = path[i]; val b = path[i + 1]; val d = (b - a).unit(); val s = (if (abs(d.y) > 0.9f) V3(1f, 0f, 0f) else (V3(0f, 1f, 0f) cross d).unit()); bar(a, b, s, width, thick) } }
    private fun bar(a: V3, b: V3, s: V3, w: Float, t: Float) { val d = (b - a).unit(); val u = d cross s; fun q(e: V3, i: Int, j: Int) = e + s * (w / 2 * i) + u * (t / 2 * j)
        face(q(a, -1, 1), q(a, 1, 1), q(b, 1, 1), q(b, -1, 1)); face(q(a, 1, -1), q(a, -1, -1), q(b, -1, -1), q(b, 1, -1)); face(q(a, 1, 1), q(a, 1, -1), q(b, 1, -1), q(b, 1, 1)); face(q(a, -1, -1), q(a, -1, 1), q(b, -1, 1), q(b, -1, -1)); face(q(b, -1, 1), q(b, 1, 1), q(b, 1, -1), q(b, -1, -1)); face(q(a, 1, 1), q(a, -1, 1), q(a, -1, -1), q(a, 1, -1)) }

    /** Letters printed on a level surface at height [y], centred on (x, z), read by someone looking down with z towards them. */
    fun text(s: String, height: Float, x: Float = 0f, y: Float = 0f, z: Float = 0f, fit: Float = 1000f) {
        val w = Letters.width(s) * height / 6; val k = min(1f, fit / w) * height / 6; val t = k * 0.42f; var left = x - Letters.width(s) * k / 2
        for (ch in s) { for (l in Letters.strokes(ch)) for (i in 0 until l.size - 1) { val (x0, y0) = l[i]; val (x1, y1) = l[i + 1]; val a = V3(left + x0 * k, y, z + (3 - y0) * k); val b = V3(left + x1 * k, y, z + (3 - y1) * k); val d = (b - a).unit(); val o = V3(-d.z, 0f, d.x) * t; val e = d * t; face(a - e + o, b + e + o, b + e - o, a - e - o) }; left += Letters.step(ch) * k }
    }
    fun build() = Mesh(p.array(), n.array(), c.copyOf(cn), f.array(), ix.copyOf(ixn))
}

private class Floats { private var a = FloatArray(1024); var size = 0; private set; fun add(x: Float) { if (size == a.size) a = a.copyOf(size * 2); a[size++] = x }; fun array() = a.copyOf(size) }

/** A small set of letters made of straight strokes on a grid 4 wide and 6 high. Each pair of digits is a point. */
internal object Letters {
    private val shapes = mapOf(
        '0' to "10 30 41 45 36 16 05 01 10", '1' to "15 26 20|10 30", '2' to "05 16 36 45 44 00 40", '3' to "05 16 36 45 44 33 42 41 30 10 01|13 33", '4' to "30 36 02 42", '5' to "46 06 03 33 42 41 30 10 01", '6' to "36 16 05 01 10 30 41 42 33 03", '7' to "06 46 10", '8' to "13 04 05 16 36 45 44 33 13 02 01 10 30 41 42 33", '9' to "10 30 41 45 36 16 05 04 13 43",
        'A' to "00 26 40|12 32", 'B' to "03 33 42 41 30 00 06 36 45 44 33", 'C' to "45 36 16 05 01 10 30 41", 'D' to "00 06 26 44 42 20 00", 'E' to "40 00 06 46|03 33", 'F' to "00 06 46|03 33", 'G' to "45 36 16 05 01 10 30 41 43 23", 'H' to "00 06|40 46|03 43", 'I' to "20 26", 'J' to "46 41 30 10 01", 'K' to "00 06|46 02|13 40", 'L' to "06 00 40", 'M' to "00 06 23 46 40", 'N' to "00 06 40 46", 'O' to "10 30 41 45 36 16 05 01 10", 'P' to "00 06 36 45 44 33 03", 'Q' to "10 30 41 45 36 16 05 01 10|22 40", 'R' to "00 06 36 45 44 33 03|23 40", 'S' to "45 36 16 05 04 13 33 42 41 30 10 01", 'T' to "06 46|26 20", 'U' to "06 01 10 30 41 46", 'V' to "06 20 46", 'W' to "06 10 24 30 46", 'X' to "00 46|06 40", 'Y' to "06 23 46|23 20", 'Z' to "06 46 00 40",
        'a' to "40 44|43 34 14 03 01 10 30 41", 'b' to "06 00|03 14 34 43 41 30 10 01", 'c' to "43 34 14 03 01 10 30 41", 'd' to "46 40|43 34 14 03 01 10 30 41", 'e' to "02 42 43 34 14 03 01 10 30", 'f' to "36 25 20|04 34", 'g' to "44 41 30 10|43 34 14 03 02 11 31 42", 'h' to "06 00|03 14 34 43 40", 'i' to "20 24|25 26", 'j' to "10 30 34|35 36", 'k' to "06 00|02 34|12 40",
        'u' to "04 01 10 30 41|44 40", 'n' to "00 04|03 14 34 43 40", 'p' to "00 04|03 14 34 43 41 30 10 01", 'm' to "00 04|03 14 23 20|23 34 43 40", 'o' to "10 30 41 43 34 14 03 01 10", 'r' to "00 04|02 24 34", 't' to "25 21 30|14 34", 'v' to "04 20 44", 's' to "43 34 14 03 12 32 41 30 10 01", 'l' to "20 26", 'q' to "44 40|43 34 14 03 01 10 30 41", 'w' to "04 10 23 30 44", 'x' to "00 44|04 40", 'y' to "04 20|44 10", 'z' to "04 44 00 40",
        '.' to "20 21", '-' to "13 33", '+' to "03 43|21 25", '/' to "00 46", '~' to "02 14 32 44", '=' to "02 42|04 44", '(' to "30 21 25 36", ')' to "10 21 25 16", '%' to "00 46|05 06|40 41", ':' to "21 22|24 25", '>' to "01 43 05", '<' to "41 03 45", '_' to "00 40", ',' to "21 10", '*' to "21 25|02 44|04 42", '#' to "10 16|30 36|02 42|04 44", 'Ω' to "00 10 03 05 16 36 45 43 30 40", 'µ' to "00 04 01 10 30 41 44").mapValues { (_, v) -> v.split('|').map { l -> l.split(' ').map { (it[0] - '0').toFloat() to (it[1] - '0').toFloat() } } }
    fun strokes(c: Char) = shapes[c] ?: shapes[c.uppercaseChar()].orEmpty()
    fun step(c: Char) = if (c == ' ') 3.5f else if (c in ".,:" || c == 'I') 3f else 5.6f
    fun width(s: String) = s.sumOf { step(it).toDouble() }.toFloat().coerceAtLeast(1f)
}
