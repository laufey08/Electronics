package bench.app.design

import androidx.compose.ui.graphics.*
import kotlin.math.*

/**
 * The user's own colours. They choose hue (0–359), strength and canvas brightness (0–100); BENCH works out how light or dark each
 * shade must be to stay readable, so no choice can hide text or wires.
 */
data class Colours(val accent: Int = 175, val accentStrength: Int = 84, val canvas: Int = 165, val canvasStrength: Int = 35, val canvasBrightness: Int = 50, val wire: Int = 168, val wireStrength: Int = 80) {
    fun save() = listOf(accent, accentStrength, canvas, canvasStrength, canvasBrightness, wire, wireStrength).joinToString(",")

    fun palette(dark: Boolean): Palette {
        val base = if (dark) DarkPalette else LightPalette; val cs = canvasStrength / 100f; val b = canvasBrightness / 100f
        fun tone(l: Float, s: Float) = Color.hsl(canvas.toFloat(), s * cs, l)
        val mat = if (dark) tone(0.03f + 0.17f * b, 0.8f) else tone(0.87f + 0.12f * b, 0.6f); val surface = if (dark) tone(0.07f + 0.11f * b, 0.35f) else Color.White
        val field = if (dark) tone(0.14f + 0.13f * b, 0.3f) else tone(0.91f, 0.3f); val group = if (dark) tone(0.11f + 0.11f * b, 0.32f) else tone(0.955f, 0.4f)
        // Judged against the hardest background each colour is used on.
        val hard = if (dark) listOf(mat, surface, field).maxBy { it.luminance() } else listOf(mat, surface, field).minBy { it.luminance() }
        fun fix(c: Color) = readable(c, hard, dark)
        val acc = fix(Color.hsl(accent.toFloat(), accentStrength / 100f, if (dark) 0.62f else 0.34f)); val w = fix(Color.hsl(wire.toFloat(), wireStrength / 100f, if (dark) 0.66f else 0.32f))
        // "Selected" must never look like "pressable" or like a wire, so it gives way when the user picks its colour.
        val taken = listOfNotNull(accent.takeIf { accentStrength > 20 }, wire.takeIf { wireStrength > 20 }); val sel = listOf(28, 215, 315, 130).maxBy { h -> (taken.minOfOrNull { apart(h, it) } ?: 360).coerceAtMost(45) }
        return Palette(dark, mat, if (dark) mix(mat, Color.White, 0.16f) else mix(mat, Color.Black, 0.14f), surface, group, field, fix(tone(if (dark) 0.95f else 0.1f, 0.4f)), fix(tone(if (dark) 0.7f else 0.36f, 0.25f)), if (dark) mix(surface, Color.White, 0.13f) else mix(group, Color.Black, 0.11f),
            acc, if (contrast(Color.White, acc) >= 4.5f) Color.White else Color(0xFF0A0F0E), if (sel == 28) fix(base.select) else fix(Color.hsl(sel.toFloat(), 0.85f, if (dark) 0.7f else 0.42f)), fix(base.danger), fix(base.warn),
            w, fix(tone(if (dark) 0.92f else 0.14f, 0.35f)), fix(base.pin), fix(base.net), base.traces.map(::fix))
    }

    companion object {
        /** Null for anything that is not seven sensible numbers, so a damaged setting falls back to the standard colours. */
        fun load(s: String?): Colours? { val n = s?.split(",")?.map { it.toIntOrNull() ?: return null } ?: return null; if (n.size != 7 || n[0] !in 0..359 || n[2] !in 0..359 || n[5] !in 0..359 || listOf(n[1], n[3], n[4], n[6]).any { it !in 0..100 }) return null
            return Colours(n[0], n[1], n[2], n[3], n[4], n[5], n[6]) }
        /** Null means the standard palette. */
        val presets = listOf("Bench" to null, "Graphite" to Colours(215, 60, 215, 8, 45, 215, 25), "Blueprint" to Colours(212, 85, 214, 95, 45, 205, 85), "Paper" to Colours(18, 70, 42, 70, 75, 25, 45), "Moss" to Colours(130, 50, 95, 45, 45, 140, 60), "Plum" to Colours(300, 45, 295, 40, 45, 285, 50), "Midnight" to Colours(190, 85, 220, 30, 0, 150, 75))

        fun contrast(a: Color, b: Color): Float { val x = a.luminance() + 0.05f; val y = b.luminance() + 0.05f; return max(x, y) / min(x, y) }
        private fun apart(a: Int, b: Int) = abs(a - b).let { min(it, 360 - it) }
        private fun mix(a: Color, b: Color, t: Float) = Color(a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t)
        /** Moves a colour towards white or black only as far as reading it needs. 4.5 is the usual accessibility limit for text. */
        private fun readable(c: Color, on: Color, dark: Boolean): Color { var x = c; var t = 0f; while (contrast(x, on) < 4.55f && t < 1f) { t += 0.02f; x = mix(c, if (dark) Color.White else Color.Black, t) }; return x }
    }
}
