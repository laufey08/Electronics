package bench.board

/** Ribbons and discs of light for the 3D scene. The graphics chip turns them to the camera, so they never have to be made again because the view moves. */
class Beads {
    /** For every corner: place, the way along and the share of the full width, the corner's place on the ribbon, and red, green, blue and strength. */
    var data = FloatArray(FLOATS * 4 * 256); private set; var corners = 0; private set
    fun clear() { corners = 0 }
    private fun corner(p: V3, way: V3, wide: Float, x: Float, y: Float, argb: Int) { val i = corners++ * FLOATS; if (i + FLOATS > data.size) data = data.copyOf(data.size * 2)
        data[i] = p.x; data[i + 1] = p.y; data[i + 2] = p.z; data[i + 3] = way.x; data[i + 4] = way.y; data[i + 5] = way.z; data[i + 6] = wide; data[i + 7] = x; data[i + 8] = y; data[i + 9] = (argb shr 16 and 255) / 255f; data[i + 10] = (argb shr 8 and 255) / 255f; data[i + 11] = (argb and 255) / 255f; data[i + 12] = (argb ushr 24) / 255f }
    /** Four corners make two triangles, always in the same order. */
    fun line(path: List<V3>, wide: Float, argb: Int, round: Boolean = false) { val p = path.filterIndexed { i, q -> i == 0 || (q - path[i - 1]).length > 1e-4f }; if (p.size < 2) return
        // At a corner both pieces end on the line between them, so that no gap opens.
        fun way(i: Int): V3 { val a = if (i > 0) (p[i] - p[i - 1]).unit() else null; val b = if (i < p.size - 1) (p[i + 1] - p[i]).unit() else null; return if (a == null) b!! else if (b == null) a else (a + b).let { if (it.length < 0.1f) b else it.unit() } }
        for (i in 0 until p.size - 1) { val a = way(i); val b = way(i + 1); corner(p[i], a, wide, -1f, 0f, argb); corner(p[i], a, wide, 1f, 0f, argb); corner(p[i + 1], b, wide, -1f, 0f, argb); corner(p[i + 1], b, wide, 1f, 0f, argb) }
        if (round) for ((q, w, y) in listOf(Triple(p.first(), way(0), -1f), Triple(p.last(), way(p.size - 1), 1f))) { corner(q, w, wide, -1f, 0f, argb); corner(q, w, wide, 1f, 0f, argb); corner(q, w, wide, -1f, y, argb); corner(q, w, wide, 1f, y, argb) } }
    fun disc(p: V3, wide: Float, argb: Int) { val none = V3(0f, 0f, 0f); for (y in listOf(-1f, 1f)) for (x in listOf(-1f, 1f)) corner(p, none, wide, x, y, argb) }
    companion object { const val FLOATS = 13 }
}
