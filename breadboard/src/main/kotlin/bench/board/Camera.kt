package bench.board

import kotlin.math.*

class Ray(val from: V3, val dir: V3) { fun at(t: Float) = from + dir * t
    /** Where it meets the level plane at height [y]. */
    fun plane(y: Float): V3? = if (abs(dir.y) < 1e-4f) null else ((y - from.y) / dir.y).takeIf { it > 0 }?.let(::at) }

/** A camera that circles around a point on the bench. [yaw] 0 looks from the front; [pitch] 90 degrees looks straight down. */
data class Orbit(val at: V3 = V3(37f, TOP, 14f), val yaw: Float = 0f, val pitch: Float = 1f, val far: Float = 190f, val w: Float = 1f, val h: Float = 1f) {
    // Worked out once: hundreds of points are placed on the screen for every picture.
    /** Points from the middle of the picture towards the camera. */
    private val back = V3(sin(yaw) * cos(pitch), sin(pitch), cos(yaw) * cos(pitch))
    val eye = at + back * far
    val right = V3(cos(yaw), 0f, -sin(yaw))
    val up = back cross right
    private val half = tan(FOV / 2) * if (w < h) h / w * 0.75f else 1f // An upright screen sees the same width of table.
    val fov = 2 * atan(half)
    fun ray(px: Float, py: Float) = Ray(eye, ((back * -1f) + right * ((px / w * 2 - 1) * half * w / h) + up * ((1 - py / h * 2) * half)).unit())
    /** Screen position and distance of a point, or null when it is behind the camera. */
    fun screen(p: V3): V3? { val d = p - eye; val z = -(d dot back); if (z < 1f) return null; return V3((((d dot right) / z / half * h / w) + 1) / 2 * w, (1 - (d dot up) / z / half) / 2 * h, z) }
    /** Screen pixels for one millimetre at a distance. */
    fun scale(z: Float) = h / 2 / half / z

    fun turned(dx: Float, dy: Float) = copy(yaw = (yaw - dx).IEEErem(2 * PI_F), pitch = (pitch + dy).coerceIn(LOW, HIGH))
    /** Keeps the table point that was under one finger position under the other. */
    fun dragged(ax: Float, ay: Float, bx: Float, by: Float): Orbit { val a = ray(ax, ay).plane(at.y); val b = ray(bx, by).plane(at.y); if (a == null || b == null || (a - b).length > far * 2) return this; return moved(a - b) }
    fun moved(d: V3) = copy(at = V3((at.x + d.x).coerceIn(-1500f, 1500f), at.y, (at.z + d.z).coerceIn(-1500f, 1500f)))
    fun zoomed(k: Float, px: Float, py: Float): Orbit { val q = copy(far = (far / k).coerceIn(NEAREST, FARTHEST)); val a = ray(px, py).plane(at.y) ?: return q; val b = q.ray(px, py).plane(at.y) ?: return q; return if ((a - b).length > far * 2) q else q.moved(a - b) }
    /** Moves to show everything between two corners. [margin] is the share of the width and height hidden by panels at the left, top, right and bottom. */
    fun fit(lo: V3, hi: V3, left: Float = 0f, top: Float = 0f, right: Float = 0f, bottom: Float = 0f): Orbit {
        val corners = listOf(lo.x, hi.x).flatMap { x -> listOf(lo.y, hi.y).flatMap { y -> listOf(lo.z, hi.z).map { z -> V3(x, y, z) } } }; var o = copy(at = V3((lo.x + hi.x) / 2, at.y, (lo.z + hi.z) / 2), far = FARTHEST)
        val x0 = w * (left + 0.03f); val x1 = w * (1 - right - 0.03f); val y0 = h * (top + 0.03f); val y1 = h * (1 - bottom - 0.03f); if (x1 - x0 < 10 || y1 - y0 < 10) return this
        repeat(12) { val s = corners.map { o.screen(it) ?: return o }; val ax = s.minOf { it.x }; val bx = s.maxOf { it.x }; val ay = s.minOf { it.y }; val by = s.maxOf { it.y }
            o = o.copy(far = (o.far * max((bx - ax) / (x1 - x0), (by - ay) / (y1 - y0))).coerceIn(NEAREST, FARTHEST)); val t = corners.map { o.screen(it) ?: return o }; o = o.dragged((t.minOf { it.x } + t.maxOf { it.x }) / 2, (t.minOf { it.y } + t.maxOf { it.y }) / 2, (x0 + x1) / 2, (y0 + y1) / 2) }
        return o }
    fun toward(o: Orbit, t: Float): Orbit { val turn = (o.yaw - yaw).IEEErem(2 * PI_F); return copy(at = lerp(at, o.at, t), yaw = yaw + turn * t, pitch = pitch + (o.pitch - pitch) * t, far = far * (o.far / far).pow(t)) }

    companion object { const val FOV = 0.56f; const val LOW = 0.12f; const val HIGH = PI_F / 2 - 0.001f; const val NEAREST = 18f; const val FARTHEST = 1600f
        /** The views on the view button: name, yaw, pitch. */
        val VIEWS = listOf(Triple("From above", 0f, HIGH), Triple("At an angle", 0f, 0.95f), Triple("From the front", 0f, 0.3f), Triple("From the left", -PI_F / 2, 0.75f), Triple("From the right", PI_F / 2, 0.75f)) }
}
