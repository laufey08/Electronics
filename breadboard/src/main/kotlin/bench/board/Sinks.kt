package bench.board

import bench.model.*

/** A heatsink on the metal back of a power part. [rise] is how many degrees it gets warmer than still air for every watt; it and the sizes in millimetres are typical of what is sold. */
enum class Sink(val title: String, val rise: Double, val w: Float, val h: Float, val d: Float) {
    SMALL("Small", 20.0, 19f, 19f, 10f), MEDIUM("Medium", 10.0, 35f, 38f, 13f), LARGE("Large", 5.0, 42f, 50f, 25f);
    /** Watts until the chip reaches 150 °C at 25 °C around it. 4 °C more per watt are lost inside the part and where it touches the metal. */
    val watts get() = 125 / (4 + rise)
    companion object { const val KEY = "heatsink"; /** How far over the board it hangs. */ const val LIFT = 4.4f
        private val backs = setOf("TO-220", "TO-220-5", "TO-247", "PENTAWATT-5", "MULTIWATT-15")
        fun fits(pack: String) = pack in backs
        fun of(part: Part, pack: String) = part.values[KEY]?.takeIf { fits(pack) }?.let { v -> entries.firstOrNull { it.name == v } } }
}

internal fun Mesher.sink(s: Sink, x: Float, back: Float) { val y = Sink.LIFT; paint(0x2E3035, 0.5f, 0.7f); val n = (s.w / 5).toInt()
    box(s.w, y, y + s.h, 2f, 0.2f, x, back - 1f); for (i in 0..n) box(1f, y, y + s.h, s.d - 1.8f, 0.2f, x - s.w / 2 + 0.6f + i * (s.w - 1.2f) / n, back - s.d / 2 - 0.9f)
    tin(); at(M4.move(x, y + minOf(s.h - 3f, 12.4f), back + 1.3f) * M4.turnX(PI_F / 2)) { cylinder(2.7f, 0f, 1.6f, 0.2f, 6) } }
