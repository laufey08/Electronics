package bench.board

import bench.model.*
import bench.sim.*
import kotlin.math.*

/** What a display shows, as a picture: [argb] row by row from the top left. Unlit dots of a dark display are see-through. */
class Screen(val w: Int, val h: Int, val argb: IntArray) { /** The same in the form that the drawing program wants, kept so that it is made only once. */ var made: Any? = null
    override fun equals(other: Any?) = other is Screen && w == other.w && h == other.h && argb.contentEquals(other.argb)
    override fun hashCode() = argb.contentHashCode() }

/** What the displays and servos of a running circuit show. */
class Displays(project: Project, lib: PartSource) { private val parts = project.circuit.parts.values.filter { it.sheet == Sheet.ROOT }.mapNotNull { p -> lib.of(project.circuit, p)?.takeIf { d -> d.spice?.lines.orEmpty().any { kinds.containsMatchIn(it) } }?.let { Names.element(p.refDes) to (p.id to it) } }.toMap()
    var screens: Map<PartId, Screen> = emptyMap(); private set
    /** Where servos point, in radians clockwise from the right. */ var angles: Map<PartId, Float> = emptyMap(); private set
    fun read(memory: java.nio.ByteBuffer, seconds: Double, /** What else the parts show, for the light behind a display. */ looks: Map<PartId, Map<String, Float>> = emptyMap()) { if (parts.isEmpty()) return; val s = HashMap<PartId, Screen>(); val a = HashMap<PartId, Float>()
        for (v in PartView.all(memory)) { val (id, d) = parts[v.ref] ?: continue; val l = v.look; if (d.spice!!.lines.any { it.startsWith("*!part @ servo ") }) { if (l.size == 2) a[id] = -((l[0].toInt() and 255) or (l[1].toInt() and 255 shl 8)) / 100f * PI_F / 180 } else screenOf(d, l, seconds.mod(1.0) < 0.5, (looks[id]?.get("back") ?: 0f) > 0)?.let { n -> s[id] = screens[id]?.takeIf { it == n } ?: n } }
        if (s != screens) screens = s; if (a != angles) angles = a } }

private val kinds = Regex("""^\*!part @ (\S+)""")
private const val LIT = 0xFF000000.toInt()
/** Draws the memory that a display chip reports, see look() in native/chips/gadgets.cpp. Null when the part has no display. */
fun screenOf(def: PartDefinition, look: ByteArray, /** Changes twice a second, for a blinking cursor. */ tick: Boolean = true, lit: Boolean = false): Screen? { val kind = def.spice?.lines.orEmpty().firstNotNullOfOrNull { kinds.find(it)?.groupValues?.get(1) } ?: return null
    fun b(i: Int) = look.getOrElse(i) { 0 }.toInt() and 255
    return when { kind.startsWith("lcd") -> letters(look.size, ::b, tick, lit); kind == "ssd1306" -> { val c = (0.35f + 0.65f * b(1) / 255f).let { k -> LIT or ((0xBF * k).toInt() shl 16) or ((0xE6 * k).toInt() shl 8) or (0xFF * k).toInt() }; Screen(128, 64, IntArray(8192) { if (b(0) != 0 && b(2 + it / 8) shr (7 - it % 8) and 1 == 1) c else 0 }) }
        kind.startsWith("max7219") -> if ("DIGITS" in def.packages.firstOrNull()?.id.orEmpty()) segments(List(8) { b(8 - it) }, b(0) / 16f) else { val n = max(1, look.size / 9); Screen(8 * n, 8, IntArray(64 * n) { val chip = it % (8 * n) / 8; val x = it % 8; val y = it / (8 * n); if (b(chip * 9 + 1 + y) shr (7 - x) and 1 == 1) red(b(chip * 9) / 16f) else 0 }) }
        kind == "tm1637" -> segments(List(4) { b(1 + it) }, b(0) / 8f, colon = b(2) and 128 != 0)
        kind.startsWith("ws2812") -> { val n = look.size / 3; val w = if (n == 64) 8 else n; if (n == 0) null else Screen(w, n / w, IntArray(n) { i -> /* The eye sees a tenth of the light as about a third. */ fun c(k: Int) = (255 * (b(i * 3 + k) / 255f).pow(0.45f)).roundToInt()
            LIT or (c(0) shl 16) or (c(1) shl 8) or c(2) }) }
        else -> null } }
private fun red(k: Float) = if (k <= 0) 0 else LIT or ((0x80 + 0x7F * k.coerceIn(0f, 1f)).toInt() shl 16) or ((0x28 * k).toInt() shl 8) or (0x20 * k).toInt()

/** Seven segments for each digit on a grid of 9 by 13 dots: bits 6 to 0 are A to G and bit 7 is the point; for the clock bits 0 to 6 are A to G. */
private fun segments(digits: List<Int>, light: Float, colon: Boolean? = null): Screen { val cell = 9; val w = digits.size * cell; val dots = IntArray(w * 13); val c = red(light)
    digits.forEachIndexed { d, v -> fun on(k: Int) = v shr (if (colon != null) k else 6 - k) and 1 == 1
        fun put(x: Int, y: Int) { dots[y * w + d * cell + x] = c }
        for (i in 2..5) { if (on(0)) put(i, 0); if (on(6)) put(i, 6); if (on(3)) put(i, 12) }
        for (i in 1..5) { if (on(5)) put(1, i); if (on(1)) put(6, i); if (on(4)) put(1, i + 6); if (on(2)) put(6, i + 6) }
        if (colon == null && v and 128 != 0) put(8, 12) }
    if (colon == true) for (y in listOf(4, 8)) dots[y * w + 2 * cell - 1] = c
    return Screen(w, 13, dots) }

private val font: List<IntArray> by lazy { bench.schematic.SchematicDrawing::class.java.getResourceAsStream("/font5x7.txt")!!.bufferedReader().readLines().filter { it.isNotBlank() }.map { l -> IntArray(5) { l.substring(2 * it, 2 * it + 2).toInt(16) } } }
private fun letters(size: Int, b: (Int) -> Int, tick: Boolean, lit: Boolean): Screen? { if (size < 7) return null; val flags = b(0); val on = flags and 3 == 3; val cols = b(5); val rows = b(6); if (cols == 0 || rows == 0) return null; val w = cols * 6 + 1; val h = rows * 9 + 1; val glyphs = 7 + cols * rows
    // Without light behind it the glass is darker, but a dark letter can still be read.
    val back = if (lit || b(2) > 0) 0xB7D631 else 0x5E7327; val dark = 0x1D2A0C; val ink = min(1f, b(1) / 100f); fun mix(k: Float): Int { fun c(s: Int) = ((back shr s and 255) * (1 - k) + (dark shr s and 255) * k).toInt() shl s
        return LIT or c(16) or c(8) or c(0) }
    val none = mix(0f); val black = mix(ink * 0.92f); val dots = IntArray(w * h) { none }
    if (on) for (r in 0 until rows) for (c in 0 until cols) { val ch = b(7 + r * cols + c); val here = b(3) == c && b(4) == r
        for (y in 0..7) for (x in 0..4) { val lit = when { here && flags and 8 != 0 && tick -> true; here && flags and 4 != 0 && y == 7 -> true; ch < 16 -> b(glyphs + (ch and 7) * 8 + y) shr (4 - x) and 1 == 1; ch in 32..126 -> font.getOrNull(ch - 32)?.get(x)?.let { it shr y and 1 == 1 } == true; ch == 0xDF -> x in 0..2 && y in 0..2 && !(x == 1 && y == 1); else -> ch > 126 && (x + y) % 2 == 0 }; if (lit) dots[(1 + r * 9 + y) * w + 1 + c * 6 + x] = black } }
    return Screen(w, h, dots) }
