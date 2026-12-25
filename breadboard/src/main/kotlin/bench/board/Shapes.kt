package bench.board

import bench.model.*
import kotlin.math.*

/** How a part meets the board. */
sealed interface Legs
/** Stiff pins: pad 1 is at (0, 0) and the others keep their distance. */
class Fixed(val pins: List<Cell>) : Legs
/** Two wire leads that bend: [span] holes apart when new, up to [max] when stretched. */
class Bent(val span: Int, val max: Int) : Legs
/** Too big to plug in: lies on the table and is wired. [posts] are where the wires go, in millimetres from the middle. */
class Free(val posts: List<V3>) : Legs

/** One mesh at one place. Meshes are shared by [key], so forty equal resistors are built once. */
class Piece(val key: String, val at: M4 = M4.ONE, val clear: Boolean = false, /** Light given off, as red, green and blue. */ val glow: V3? = null, val build: Mesher.() -> Unit) { fun moved(m: M4) = Piece(key, m * at, clear, glow, build) }

/** What a shape needs to know to draw itself. [span] is the distance in millimetres between bent leads. [live] holds what the simulation says: how bright, how far turned. */
class Look(val part: Part, val def: PartDefinition, val span: Float, val live: Map<String, Float> = emptyMap(), val screen: Screen? = null) {
    fun text(key: String) = part.values[key] ?: def.fields.firstOrNull { it.key == key }?.default
    fun number(key: String) = text(key)?.let { Units.parse(it)?.value }
    fun live(key: String) = live[key] ?: 0f
    val label get() = def.name.substringBefore(" (").let { if (it.length > 16) def.id.v.uppercase().take(16) else it }
}

/** [size] is the box that a finger can touch: width, height, depth in millimetres, standing on the board. [centre] is its middle, from where the part's position is counted: pad 1 for fixed legs, else the middle. */
class Shape(val legs: Legs, val size: V3, val centre: V3 = V3(0f, 0f, 0f), /** Cells hidden under a stiff body, from pad 1. */ val hides: List<Cell> = emptyList(), /** Where a display shows its picture. */ val pane: Pane? = null, val draw: Look.() -> List<Piece>)

internal const val TIN = 0xC9CDD1; internal const val BLACK = 0x323338; internal const val GOLD = 0xD4A94A; internal const val COPPER = 0xB8703A; internal const val WHITE = 0xF1F0EB
internal fun Mesher.tin() = paint(TIN, 0.32f, 1f)
internal fun Mesher.plastic(c: Int = BLACK, r: Float = 0.45f) = paint(c, r)
internal val codes = intArrayOf(0x17171A, 0x6B3A1E, 0xC4261D, 0xE8741A, 0xF2C91A, 0x2A8A3F, 0x2355B5, 0x7D41A8, 0x85888C, 0xF2F1EC)

/** The colour rings of a resistor: digits, multiplier, tolerance. Four rings, or five for 1 % and 2 %. */
fun rings(ohms: Double, tolerance: Double?): List<Int> {
    if (!(ohms > 0)) return listOf(codes[0])
    val digits = if (tolerance != null && tolerance <= 0.02) 3 else 2; var e = floor(log10(ohms) + 1e-9).toInt() - digits + 1; var n = (ohms / 10.0.pow(e)).roundToInt(); if (n >= 10.0.pow(digits).toInt()) { n /= 10; e++ }
    val last = when { tolerance == null || tolerance == 0.05 -> GOLD; tolerance <= 0.01 -> codes[1]; tolerance <= 0.02 -> codes[2]; tolerance <= 0.1 -> 0xBFC3C7; else -> null }
    return n.toString().padStart(digits, '0').map { codes[it - '0'] } + (when (e) { -1 -> GOLD; -2 -> 0xBFC3C7; else -> codes[e.coerceIn(0, 9)] }) + listOfNotNull(last)
}
/** What is printed on a small capacitor: two digits and the number of zeros, counted in picofarads. 104 is 100 nF. */
fun capCode(farads: Double): String { val pf = farads * 1e12; if (!(pf >= 1)) return ""; if (pf < 100) return "${pf.roundToInt()}"; var e = floor(log10(pf) + 1e-9).toInt() - 1; var n = (pf / 10.0.pow(e)).roundToInt(); if (n >= 100) { n /= 10; e++ }; return "$n$e" }

/** Two leads from the holes up to a body lying between them. Leads that stand closer than the body is long hold it upright instead. */
internal fun lying(name: String, long: Float, r: Float, lift: Float, span: Int, max: Int, wire: Float = 0.3f, body: Look.() -> Piece) = Shape(Bent(span, max), V3(long, lift + r, r * 2)) {
    val h = this.span / 2; val flat = this.span >= long + 1.6f; val b = body()
    if (flat) listOf(Piece("$name-legs-$h-$wire") { tin(); for (s in listOf(-1f, 1f)) tube(listOf(V3(s * h, -3f, 0f), V3(s * h, lift - 0.8f, 0f), V3(s * (h - 0.25f), lift - 0.2f, 0f), V3(s * (h - 0.8f), lift, 0f), V3(s * (long / 2 - 0.4f), lift, 0f)), wire) }, b.moved(M4.move(0f, lift, 0f)))
    else { val y = 1.2f + long / 2; listOf(Piece("$name-up-$h-$wire") { tin(); tube(listOf(V3(-h, -3f, 0f), V3(-h, 1.4f, 0f)), wire); val t = y + long / 2; tube(listOf(V3(-h, t - 0.3f, 0f), V3(-h, t + 0.8f, 0f), V3(-h + 0.4f, t + 1.5f, 0f), V3(h - 0.4f, t + 1.5f, 0f), V3(h, t + 0.8f, 0f), V3(h, -3f, 0f)), wire) }, b.moved(M4.move(-h, y, 0f) * M4.turnZ(PI_F / 2))) }
}
/** Two leads straight down from a body that stands on them, spread to the holes. [own] is their distance at the body. */
private fun standing(name: String, own: Float, size: V3, span: Int, max: Int, wire: Float = 0.27f, square: Boolean = false, /** How far up inside the body the leads go. */ into: Float = 1.2f, body: Look.() -> List<Piece>) = Shape(Bent(span, max), size) {
    val h = this.span / 2; val o = own / 2; val lift = if (abs(h - o) < 0.3f) 0.5f else 1.2f + abs(h - o) * 0.8f
    listOf(Piece("legs-$own-$h-$wire-$into") { tin(); for (s in listOf(-1f, 1f)) tube(if (lift < 1) listOf(V3(s * h, -3f, 0f), V3(s * h, 0.5f + into, 0f)) else listOf(V3(s * h, -3f, 0f), V3(s * h, 0.5f, 0f), V3(s * o, lift, 0f), V3(s * o, lift + into, 0f)), wire, if (square) 4 else 8) }) + body().map { it.moved(M4.move(0f, lift, 0f)) }
}
private fun inline(n: Int, step: Int = 1) = Fixed(List(n) { Cell(it * step, 0) })
private fun Mesher.pins(at: List<Cell>, top: Float, w: Float = 0.5f) { tin(); for (c in at) box(w, -3f, top, 0.45f, x = c.x * PITCH, z = c.z * PITCH) }

/** The coloured band texture of a wound or lathed body lies along x, so lathes are laid on their side. */
private fun Mesher.alongX(f: Mesher.() -> Unit) = at(M4.turnZ(-PI_F / 2), f)

private fun resistor(long: Float, r: Float, span: Int) = lying("R$long", long, r, r + 0.5f, span, span + 8) {
    val v = number("value") ?: 0.0; val rings = rings(v, part.tolerance); val five = rings.size == 5; val key = "R$long-" + rings.joinToString("-")
    Piece(key) { alongX { val base = if (five) 0x6FA8C9 else 0xD8BD8E; val q = r * 0.82f; val h = long / 2; plastic(base, 0.5f); lathe(0f to -h, q * 0.7f to -h, r to -h + r * 0.5f, r to -h + r * 1.2f, q to -h + r * 1.7f, q to h - r * 1.7f, r to h - r * 1.2f, r to h - r * 0.5f, q * 0.7f to h, 0f to h)
        fun band(at: Float, rr: Float, c: Int, w: Float = long * 0.085f) { if (c == GOLD || c == 0xBFC3C7) paint(c, 0.35f, 0.9f) else plastic(c, 0.45f); lathe(rr to at - w / 2, rr + 0.04f to at - w / 2, rr + 0.04f to at + w / 2, rr to at + w / 2) }
        val inner = rings.size - 2; rings.forEachIndexed { i, c -> when (i) { 0 -> band(-h + r * 0.85f, r, c); rings.size - 1 -> band(h - r * 0.85f, r, c); else -> band(-h + r * 2.1f + (long - r * 4.2f) * (if (inner == 1) 0.5f else (i - 1) * (if (five) 0.42f else 0.4f)), q, c) } } } }
}
private fun diode(long: Float, r: Float, span: Int, glass: Boolean) = lying("D$long", long, r, r + 0.6f, span, span + 8, if (r > 2) 0.6f else if (glass) 0.25f else 0.38f) {
    // Pad 1 is the cathode for every diode with a K A order, and the ring marks it. Two-way types have no ring.
    val ring = def.terminals.any { it.v == "K" }
    Piece("D$long$glass$ring") { alongX { val h = long / 2; if (glass) paint(0xB5532A, 0.12f) else plastic(); lathe(0f to -h, r * 0.75f to -h, r to -h + r * 0.3f, r to h - r * 0.3f, r * 0.75f to h, 0f to h)
        if (ring) { if (glass) plastic(0x141416) else paint(0xC8CBCE, 0.4f, 0.3f); val y = -h + long * 0.2f; val w = long * 0.07f; lathe(r to y - w, r + 0.03f to y - w, r + 0.03f to y + w, r to y + w) } } }
}
private fun disc(d: Float, thick: Float, pitch: Float, span: Int, c: Int) = standing("disc$d", min(pitch, d * 0.72f), V3(d, d + 1.5f, thick), span, span + 4, into = if (c == 0xE9DFC4) 2.6f else 0.8f + (d - sqrt(d * d - min(pitch, d * 0.72f).pow(2))) / 2) {
    val t = if (def.prefix == "C") capCode(number("value") ?: 0.0) else ""
    val ldr = def.id.v == "ldr"
    if (ldr) listOf(Piece("ldr") { at(0f, 2.4f, 0f) { plastic(0xE9DFC4); cylinder(d / 2, 0f, 1.6f, 0.2f); plastic(0xC23B2A); for (i in 0..6) { val z = -1.8f + i * 0.6f; val x = sqrt(4f - z * z); box(2 * x, 1.6f, 1.66f, 0.2f, z = z); if (i < 6) box(0.2f, 1.6f, 1.66f, 0.8f, x = if (i % 2 == 0) x else -x, z = z + 0.3f) } } })
    else listOf(Piece("disc$d-$c-$t") { at(0f, 0.6f + d / 2, 0f) { plastic(c, 0.4f); at(M4.turnX(PI_F / 2)) { lathe(0f to -thick / 2, d * 0.3f to -thick / 2, d * 0.44f to -thick * 0.36f, d / 2 to 0f, d * 0.44f to thick * 0.36f, d * 0.3f to thick / 2, 0f to thick / 2, steps = 28); plastic(0x2A1E12); text(t, d * 0.24f, y = thick / 2 + 0.02f, fit = d * 0.6f) } } })
}
private fun film(w: Float, h: Float, d: Float, pitch: Float, span: Int, c: Int) = standing("film$w", pitch, V3(w, h, d), span, span + 1, 0.35f) { val t = capCode(number("value") ?: 0.0)
    listOf(Piece("film$w-$c-$t") { plastic(c, 0.35f); box(w, 0f, h, d, 0.35f); plastic(WHITE); at(M4.move(0f, h / 2, d / 2 + 0.02f) * M4.turnX(PI_F / 2)) { text(t, h * 0.28f, fit = w * 0.7f) } }) }
private fun can(d: Float, h: Float, pitch: Float, span: Int) = standing("can$d", pitch, V3(d, h, d), span, span + 4) { val v = number("value") ?: 0.0; val t = Units.format(v * 1e6).trim() + "µF"
    listOf(Piece("can$d-$t") { val r = d / 2; plastic(0x1D2A44, 0.35f); lathe(0f to 0f, r * 0.9f to 0f, r to r * 0.12f, r to r * 0.4f, r * 0.93f to r * 0.5f, r to r * 0.62f, r to h - 0.3f, r * 0.9f to h, steps = 32)
        paint(0xD5D8DB, 0.4f, 0.9f); lathe(r * 0.9f to h, r * 0.88f to h - 0.15f, 0f to h - 0.15f, steps = 32); plastic(0x55585C); for (k in 0..1) at(M4.turnY(PI_F / 2 * k + 0.4f)) { box(r * 1.5f, h - 0.2f, h - 0.11f, 0.12f) }
        // The pale stripe with minus signs marks the negative lead, which is pad 2, on the right.
        plastic(0xC9D2DE); val n = 5; for (k in 0 until n) { val a = -0.32f + 0.64f * k / n; val b = a + 0.64f / n; face(V3(cos(a) * (r + 0.03f), r * 0.66f, -sin(a) * (r + 0.03f)), V3(cos(b) * (r + 0.03f), r * 0.66f, -sin(b) * (r + 0.03f)), V3(cos(b) * (r + 0.03f), h - 0.35f, -sin(b) * (r + 0.03f)), V3(cos(a) * (r + 0.03f), h - 0.35f, -sin(a) * (r + 0.03f))) }
        plastic(0x1D2A44); for (k in 1..3) at(M4.move(r + 0.05f, h * 0.24f * k, 0f)) { box(0.05f, -0.2f, 0.2f, r * 0.34f) }
        plastic(0xDCE3EC); at(M4.move(0f, h * 0.55f, r + 0.03f) * M4.turnX(PI_F / 2) * M4.turnY(-PI_F / 2)) { text(t, d * 0.24f, fit = h * 0.6f) } }) }
private fun drop() = standing("tant", 2.54f, V3(4.5f, 8f, 3.6f), 1, 5) { val t = capCode(number("value") ?: 0.0); listOf(Piece("tant$t") { plastic(0xE09A2B, 0.35f); at(M4(floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0.75f, 0f, 0f, 0f, 0f, 1f))) { lathe(0f to 0f, 1.5f to 0f, 2.1f to 0.9f, 2.35f to 2.6f, 2.1f to 4.6f, 1.4f to 6.1f, 0.6f to 6.8f, 0f to 7f) }; plastic(0x3A2408); at(M4.move(0f, 3.1f, 1.78f) * M4.turnX(PI_F / 2)) { text(t, 1f) }; at(M4.move(-0.95f, 1.9f, 1.5f) * M4.turnY(-0.42f) * M4.turnX(PI_F / 2 + 0.12f)) { text("+", 1f) } }) }

/** The colour an LED shows, from its name. */
fun ledColour(def: PartDefinition): Int = (def.name + " " + def.id.v).lowercase().let { n -> when { "amber" in n || "orange" in n -> 0xFF8A1E; "yellow" in n -> 0xFFD21E; "blue" in n -> 0x2E6BFF; "white" in n -> 0xF4F7FF; "green" in n -> 0x27E05A; "infra" in n || "_ir" in n -> 0x5A2A8C; "uv" in n -> 0x8A3CFF; "lamp" in n -> 0xFFC46B; "rgb" in n || "_bi" in n || "photo" in n || "bpw" in n -> 0xEDEFF2; else -> 0xFF2A1E } }
internal fun rgb(c: Int, k: Float = 1f): V3 { fun l(v: Int) = (v / 255f).pow(2.2f) * k
    return V3(l(c shr 16 and 255), l(c shr 8 and 255), l(c and 255)) }
/** The colour of the light that a part gives off, and how strong it is from 0 to 1. */
fun light(def: PartDefinition, live: Map<String, Float>): Pair<Int, Float>? { live["light"]?.let { return if (it > 0) ledColour(def) to it else null }; val (r, g, b) = "RGB".map { live["$it"] ?: 0f }; val m = max(r, max(g, b)); if (m <= 0) return null; fun c(x: Float) = (255 * (x / m).pow(1 / 2.2f)).roundToInt()
    return (c(r) shl 16 or (c(g) shl 8) or c(b)) to m }
private fun dome(d: Float, legs: List<Float>, glow: V3?, c: Int): List<Piece> { val r = d / 2; val top = d * 1.7f; return listOf(
    Piece("led-in$d-${legs.size}") { paint(0xB9BDC2, 0.3f, 1f); for ((i, x) in legs.withIndex()) { val cup = i == legs.size / 2 && legs.size > 1 || legs.size == 2 && i == 1; box(0.45f, -0.6f, top * 0.42f, 0.4f, x = x); if (cup) at(x * 0.5f, top * 0.42f, 0f) { lathe(0f to 0f, 0.55f to 0f, 0.8f to 0.45f, 0.6f to 0.45f, 0.4f to 0.12f, 0f to 0.12f, steps = 12) } else box(1f, top * 0.42f, top * 0.52f, 0.4f, x = x * 0.75f) } },
    Piece("lens$d-$c", clear = true, glow = glow) { paint(c, 0.12f, 0f, if (c == 0xEDEFF2 || c == 0xF4F7FF) 110 else 205); lathe(0f to 0f, r * 1.17f to 0f, r * 1.17f to 1f, r to 1f, r to top - r, r * 0.96f to top - r * 0.72f, r * 0.8f to top - r * 0.4f, r * 0.5f to top - r * 0.13f, r * 0.2f to top - r * 0.02f, 0f to top, steps = 28) }) }
private fun led(d: Float) = standing("led$d", 2.54f, V3(d, d * 1.7f + 1, d), 1, 5, 0.25f, square = true) { val c = ledColour(def); val e = live("light"); dome(d, listOf(-1.27f, 1.27f), if (e > 0) rgb(c, e * 2.2f) else null, c) }
private fun ledRow(n: Int) = Shape(inline(n), V3(6f, 10f, 6f), V3((n - 1) * PITCH / 2, 0f, 0f)) { val m = (n - 1) * PITCH / 2; val g = V3(live("R"), live("G"), live("B")); listOf(Piece("led$n-legs") { tin(); for (i in 0 until n) { val o = (i * PITCH - m) * 0.5f + m; tube(listOf(V3(i * PITCH, -3f, 0f), V3(i * PITCH, 0.4f, 0f), V3(o, 2.6f, 0f), V3(o, 4f, 0f)), 0.25f, 4) } }) + dome(5f, List(n) { (it * PITCH - m) * 0.5f }, g.takeIf { it.length > 0 }, 0xEDEFF2).map { it.moved(M4.move(m, 2.8f, 0f)) } }

/** The half-round body of a small transistor, flat side towards the viewer. */
private fun to92(n: Int = 3) = Shape(inline(n), V3(5f, 8.5f, 4.2f), V3((n - 1) * PITCH / 2, 0f, 0f)) { val m = (n - 1) * PITCH / 2; val t = label; listOf(Piece("to92-$n-$t") {
    tin(); for (i in 0 until n) { val o = (i - (n - 1) / 2f) * 1.27f + m; tube(listOf(V3(i * PITCH, -3f, 0f), V3(i * PITCH, 0.6f, 0f), V3(o, 2.4f, 0f), V3(o, 3.8f, 0f)), 0.24f, 4) }
    plastic(); prism(halfRound(m, 2.3f, 1.2f), 3.4f, 8f, 0.12f, smooth = true); plastic(0xB9BBBE); at(M4.move(m, 5.9f, 1.23f) * M4.turnX(PI_F / 2)) { if (t.length > 5) { val k = t.length / 2; text(t.take(k), 1f, z = -0.75f, fit = 3.6f); text(t.drop(k), 1f, z = 0.75f, fit = 3.6f) } else text(t, 1.1f, fit = 3.6f) } }) }
private fun halfRound(m: Float, r: Float, flat: Float): List<Pair<Float, Float>> { val a0 = asin(flat / r); return (0..14).map { val a = PI_F - a0 + (PI_F + 2 * a0) * it / 14; m + r * cos(a) to r * sin(a) } }
private fun metalCan() = Shape(inline(3), V3(5.5f, 8f, 5.5f), V3(PITCH, 0f, 0f)) { listOf(Piece("to18") { tin(); for (i in 0..2) tube(listOf(V3(i * PITCH, -3f, 0f), V3(i * PITCH, 0.6f, 0f), V3(PITCH + (i - 1) * 1.27f, 2.4f, 0f), V3(PITCH + (i - 1) * 1.27f, 3.2f, 0f)), 0.23f); paint(0xC4B07A, 0.3f, 1f); at(PITCH, 3f, 0f) { lathe(0f to 0f, 2.75f to 0f, 2.75f to 0.4f, 2.35f to 0.5f, 2.35f to 4.4f, 2.1f to 4.8f, 0f to 4.8f); at(M4.turnY(0.8f)) { box(1f, 0f, 0.4f, 0.9f, x = 3f) } } }) }
/** A power package: black body standing on its pins with the metal tab behind. */
private fun power(n: Int, w: Float, h: Float, tab: Float, pitchMm: Float, zig: Boolean = false, sink: Sink? = null) = Fixed(List(n) { Cell(it, if (zig && it % 2 == 1) -2 else 0) }).let { legs -> val m = (n - 1) * PITCH / 2; val z = if (zig) -PITCH * 1.4f else 0f
    val back = z - 2.33f; val far = if (sink == null) z - 2.5f else back - sink.d
    Shape(legs, V3(maxOf(w, m * 2, sink?.w ?: 0f), maxOf(h + tab + 4, sink?.let { it.h + Sink.LIFT } ?: 0f), z + 2.5f - far), V3(m, 0f, (z + 2.5f + far) / 2)) { val t = label; listOfNotNull(sink?.let { Piece("sink-$it-$m-$back") { sink(it, m, back) } }, Piece("pw$n-$w-$h-$zig-$t") {
        tin(); for ((i, c) in legs.pins.withIndex()) { val o = m + (i - (n - 1) / 2f) * pitchMm; val a = V3(c.x * PITCH, 0f, c.z * PITCH); tube(listOf(a + V3(0f, -3f, 0f), a + V3(0f, 1.2f, 0f), V3(o, 3.2f, z), V3(o, 4.8f, z)), 0.4f, 4) }
        if (tab > 0) { paint(0xB4B8BD, 0.35f, 1f); box(w, 4.6f, 4.4f + h + tab, 1.25f, 0.1f, x = m, z = z - 1.7f); plastic(0x2A2B2E); at(M4.move(m, 4.4f + h + tab * 0.52f, z - 1.06f) * M4.turnX(PI_F / 2)) { cylinder(1.85f, 0f, 0.02f) } }
        plastic(); box(w, 4.4f, 4.4f + h, 3.4f, 0.35f, x = m, z = z + 0.6f); plastic(0xC2C4C7); at(M4.move(m, 4.4f + h * 0.55f, z + 2.32f) * M4.turnX(PI_F / 2)) { text(t, 1.5f, fit = w * 0.8f) } }) } }

fun dipPins(n: Int, wide: Int) = List(n) { if (it < n / 2) Cell(it, 0) else Cell(n - 1 - it, -wide) }
internal fun under(n: Int, wide: Int) = (1 until wide).flatMap { z -> (0 until n / 2).map { Cell(it, -z) } }
private fun dip(n: Int, wide: Int = 3, only: List<Int>? = null, notch: Boolean = true) = dipPins(n, wide).let { all -> val pins = only?.map { all[it - 1] } ?: all; val w = wide * PITCH; val mx = (n / 2 - 1) * PITCH / 2; val long = n / 2 * PITCH - 0.4f
    Shape(Fixed(pins), V3(long, 4.6f, w + 1), V3(mx, 0f, -w / 2), under(n, wide)) { val t = label; listOf(Piece("dip$n-$wide-${only != null}-$notch-$t") {
        tin(); for (c in pins) { val front = c.z == 0; val x = c.x * PITCH; val z = c.z * PITCH; val s = if (front) 1 else -1; box(1.45f, 0.9f, 2.5f, 0.28f, x = x, z = z); box(0.5f, -3f, 0.9f, 0.28f, x = x, z = z); box(1.45f, 2.25f, 2.5f, 0.75f, x = x, z = z - s * 0.4f) }
        plastic(BLACK, 0.55f); val d = w - 1.2f; box(long, 0.6f, 2.3f, d, x = mx, z = -w / 2); box(long, 2.3f, 4.2f, d, 0.35f, x = mx, z = -w / 2)
        plastic(0x0C0C0E, 0.8f); if (notch) at(mx - long / 2 + 0.33f, 4.21f, -w / 2) { prism((0..10).map { val a = PI_F / 2 - PI_F * it / 10; 1.1f * cos(a) to 1.1f * sin(a) }.reversed(), 0f, 0.01f) }; at(0f, 4.21f, -w / 2 + d / 2 - 1.2f) { cylinder(0.5f, 0f, 0.01f) }
        plastic(0xBFC1C4); text(t, 1.7f, mx + 0.6f, 4.23f, -w / 2, fit = long - 4f) }) } }
/** Surface-mount chips are tried out on an adapter board with ordinary pins. The pin numbers stay the same. */
private fun adapter(n: Int, chip: String) = if (n <= 5 && n % 2 == 1 || n <= 3) Shape(inline(n), V3(n * PITCH, 4f, 8f), V3((n - 1) * PITCH / 2, 0f, -2f), (1..2).flatMap { z -> List(n) { Cell(it, -z) } }) { val m = (n - 1) * PITCH / 2; val t = label; listOf(Piece("sip-$n-$t") { carrier(List(n) { Cell(it, 0) }, n * PITCH, 8.6f, m, -2.4f); plastic(); box(4.6f, 2.6f, 4f, 2.6f, 0.15f, x = m, z = -3.4f); tin(); for (k in 0 until n) box(0.5f, 2.6f, 2.9f, 1f, x = m + (k - (n - 1) / 2f) * 4f / n, z = -1.7f); plastic(0xBFC1C4); text(t, 0.9f, m, 4.02f, -3.4f, fit = 4f) }) }
else dipPins(n, 3).let { pins -> val m = (n / 2 - 1) * PITCH / 2; Shape(Fixed(pins), V3(n / 2 * PITCH, 4f, 10f), V3(m, 0f, -3.81f), under(n, 3)) { val t = label; listOf(Piece("adp$n-$t") { carrier(pins, n / 2 * PITCH, 10.2f, m, -3.81f); val l = min(n / 2 * 1.27f, n / 2 * PITCH - 1.5f); plastic(); box(l, 2.6f, 4.2f, 3.9f, 0.2f, x = m, z = -3.81f); tin(); for (c in pins) box(0.42f, 2.6f, 2.95f, 1f, x = m + (c.x * PITCH - m) * l / (n / 2 * PITCH), z = if (c.z == 0) -1.5f else -6.1f); plastic(0xBFC1C4); text(t, 1.1f, m, 4.22f, -3.81f, fit = l * 0.85f) }) } }
/** A small green or blue board on pin headers, with gold rings around the pins. */
internal fun Mesher.carrier(pins: List<Cell>, w: Float, d: Float, x: Float, z: Float, c: Int = 0x1F4E8C, lift: Float = 1f) {
    plastic(0x2C2D31); for (p in pins) box(2.4f, 0f, lift, 2.4f, x = p.x * PITCH, z = p.z * PITCH); plastic(c, 0.35f); rounded(w, lift, lift + 1.6f, d, 0.6f, 0.05f, x, z)
    for (p in pins) { paint(GOLD, 0.3f, 1f); at(p.x * PITCH, lift + 1.61f, p.z * PITCH) { cylinder(0.85f, 0f, 0.02f, steps = 14) }; box(0.6f, -3f, lift + 2.4f, 0.6f, x = p.x * PITCH, z = p.z * PITCH) }
}

/** A knob turns through 300 degrees. The position comes from the part, so it can be turned by hand. */
private fun Look.turned() = -(PI_F / 180 * (-150f + 300f * ((number("wiper") ?: 0.5).toFloat()).coerceIn(0f, 1f)))
private fun pot() = Shape(Fixed(List(3) { Cell(it * 2, 0) }), V3(11.6f, 17f, 11.4f), V3(PITCH * 2, 0f, -5f), (0..4).flatMap { x -> (-4..-1).map { Cell(x, it) } }) { listOf(Piece("pot") { tin(); for (i in 0..2) box(0.8f, -3f, 1.6f, 0.5f, x = i * 2 * PITCH); plastic(0x2255A4, 0.4f); rounded(11.6f, 1f, 6.5f, 11.3f, 0.7f, 0.3f, PITCH * 2, -5f); tin(); at(PITCH * 2, 6.5f, -5.2f) { cylinder(3.4f, 0f, 1.8f, 0.2f) } }, knob(4.6f, 9f).moved(M4.move(PITCH * 2, 8f, -5.2f) * M4.turnY(-turned()))) }
/** Its pointer looks away from the viewer at the middle position. */
internal fun knob(r: Float, h: Float) = Piece("knob$r-$h") { plastic(0x38393E, 0.55f); lathe(0f to 0f, r to 0f, r * 0.94f to h - 0.5f, r * 0.84f to h, 0f to h, steps = 32); for (k in 0 until 18) at(M4.turnY(2 * PI_F * k / 18)) { box(0.5f, 0f, h * 0.86f, 0.55f, x = r * 0.97f) }; plastic(0xF4F4F1, 0.4f); box(0.8f, h, h + 0.06f, r * 0.75f, z = -r * 0.42f); box(0.8f, h * 0.2f, h - 0.6f, 0.3f, z = -r * 0.98f) }
private fun trimmer(w: Float) = Shape(inline(3), V3(w, 6f, w), V3(PITCH, 0f, -w / 2 + 2), listOf(Cell(0, -1), Cell(1, -1), Cell(2, -1))) { listOf(Piece("trim$w") { pins(List(3) { Cell(it, 0) }, 1f); plastic(0x2A63B8, 0.4f); box(w, 0.4f, 5.4f, w, 0.25f, x = PITCH, z = -w / 2 + 2); plastic(0x1C1D20); at(PITCH, 5.4f, -w / 2 + 2) { cylinder(w * 0.34f, 0f, 0.05f) } },
    Piece("trim-screw$w") { plastic(0xEDEBE4, 0.4f); cylinder(w * 0.3f, 0f, 0.5f, 0.1f); plastic(0x3A3B40); box(w * 0.42f, 0.5f, 0.53f, 0.9f); box(0.9f, 0.5f, 0.53f, w * 0.22f, z = -w * 0.11f) }.moved(M4.move(PITCH, 5.4f, -w / 2 + 2) * M4.turnY(-turned()))) }
private fun manyTurn() = Shape(inline(3), V3(9.6f, 11f, 5f), V3(PITCH, 0f, 0f)) { listOf(Piece("trim3296") { pins(List(3) { Cell(it, 0) }, 1f); plastic(0x2A63B8, 0.4f); box(9.5f, 0.4f, 10.4f, 4.8f, 0.2f, x = PITCH); plastic(WHITE); at(M4.move(PITCH, 5.6f, 2.42f) * M4.turnX(PI_F / 2)) { text(Units.format(number("value") ?: 0.0), 1.8f, fit = 7f) } },
    Piece("brass") { paint(0xCFA54A, 0.3f, 1f); cylinder(1.15f, 0f, 0.9f, 0.1f); plastic(0x3A2F14); box(2.1f, 0.9f, 0.93f, 0.4f) }.moved(M4.move(PITCH + 3.4f, 10.4f, 1f) * M4.turnY(-turned() * 6))) }
private fun slidePot() = Shape(Free(listOf(V3(-33f, 3f, 0f), V3(33f, 3f, 5f), V3(33f, 3f, 0f))), V3(75f, 20f, 14f)) { val x = ((number("wiper") ?: 0.5).toFloat().coerceIn(0f, 1f) - 0.5f) * 56f
    listOf(Piece("slidepot") { paint(0x8D9196, 0.4f, 0.9f); box(75f, 1f, 7f, 9f, 0.4f); plastic(0x111113); box(62f, 7f, 7.05f, 1.6f); post(V3(-33f, 3f, 0f), 0f); post(V3(33f, 3f, 5f), 0f); post(V3(33f, 3f, 0f), 0f) }, Piece("slidecap") { plastic(0x38393E, 0.5f); box(11f, 9f, 16f, 7f, 0.8f); box(1.4f, 5f, 9f, 1f); plastic(0xF4F4F1); box(0.8f, 16f, 16.05f, 6f) }.moved(M4.move(x, 0f, 0f))) }
/** Where a finger takes hold of a part to turn it: the middle and radius of its knob, and for a slider the way from one end to the other. */
class Handle(val at: V3, val r: Float, val rail: V3? = null, /** The larger of two knobs on one box. */ val big: Boolean = true) { fun moved(m: M4) = Handle(m.point(at), r, rail?.let(m::direction), big) }
private val FRONT = M4.move(0f, 21f, -1f) * M4.turnX(atan2(18f, 24f))
/** What the box shows as its setting, when it is the supply whose knobs can be turned. */
fun panelOf(part: Part) = if (part.definition.v == "vsource" && part.model == null) bench.schematic.Signal.of(part.values["value"] ?: "5") else null
fun handlesOf(def: PartDefinition, part: Part): List<Handle> = if (panelOf(part) != null) listOf(Handle(V3(18f, 5f, -5f), 4.4f), Handle(V3(18f, 4f, 6f), 3.2f, big = false)).map { it.moved(FRONT) } else listOfNotNull(handleOf(def, part))
private fun handleOf(def: PartDefinition, part: Part): Handle? { val turn = (part.values["wiper"] ?: def.fields.firstOrNull { it.key == "wiper" }?.default ?: return null).let { Units.parse(it)?.value } ?: 0.5; val s = shapeOf(def, part)
    return when (def.physical(part).id) { "POT-9MM" -> Handle(V3(PITCH * 2, 17f, -5.2f), 4.6f); "TRIM-3386" -> Handle(V3(PITCH, 5.9f, -2.75f), 2.9f); "TRIM-3296" -> Handle(V3(PITCH + 3.4f, 11.3f, 1f), 1.2f)
        "SLIDE-60" -> Handle(V3((turn.toFloat().coerceIn(0f, 1f) - 0.5f) * 56f, 14f, 0f), 6f, V3(56f, 0f, 0f)); else -> Handle(V3(s.centre.x, s.size.y, s.centre.z), min(s.size.x, s.size.z) * 0.35f) } }
/** A key or switch that can be pressed by itself: the setting it belongs to and which choice. */
class Tap(val key: String, val choice: Int, val at: V3)
fun tapsOf(def: PartDefinition, part: Part): List<Tap> { val id = def.physical(part).id; return when { id.startsWith("SW-DIP-") -> List(id.substringAfterLast('-').toInt() / 2) { Tap("s${it + 1}", 1, V3(it * PITCH, 7f, -1.5f * PITCH)) }
    id == "KEYPAD-4X4" -> List(16) { Tap("key", it + 1, key(it)) }; else -> emptyList() } }
/** The middle of a key on the 4x4 keypad. */ internal fun key(i: Int) = V3(-25.5f + 17f * (i % 4), 6f, -27f + 16f * (i / 4))
/** Where a wire can be clipped onto a part on the table. */
internal fun Mesher.post(p: V3, floor: Float = 0f) { paint(GOLD, 0.3f, 1f); at(p.x, 0f, p.z) { cylinder(1.1f, max(floor, p.y - 3f), p.y, 0.2f, 12) } }

private fun tact(d: Float = 6.2f) = Shape(Fixed(listOf(Cell(0, 0), Cell(0, -3), Cell(2, -3), Cell(2, 0))), V3(6.2f, 7f, 7f), V3(PITCH, 0f, -1.5f * PITCH), listOf(Cell(1, 0), Cell(1, -3))) { val down = (text("state") ?: "") == "pressed"; listOf(Piece("tact") { tin(); for (x in listOf(0f, 2 * PITCH)) for (z in listOf(0f, -3 * PITCH)) { box(0.8f, -3f, 1.9f, 0.4f, x = x, z = z); box(0.8f, 1.5f, 1.9f, 1.4f, x = x, z = if (z == 0f) -0.5f else z + 0.5f) }; at(PITCH, 0f, -1.5f * PITCH) { plastic(0x313237); box(d, 0.3f, 3.4f, d); paint(0xBDC1C5, 0.3f, 1f); box(d, 3.4f, 3.75f, d, 0.1f); for (x in listOf(-1f, 1f)) for (z in listOf(-1f, 1f)) { plastic(0x313237); at(x * 2.3f, 3.75f, z * 2.3f) { cylinder(0.5f, 0f, 0.25f, steps = 10) } } } }, Piece("tact-cap") { plastic(0xE4552F, 0.4f); cylinder(1.75f, 0f, 2.4f, 0.2f) }.moved(M4.move(PITCH, if (down) 3f else 3.7f, -1.5f * PITCH))) }
private fun toggle(n: Int, throwTo: (Look) -> Float) = Shape(Fixed(List(n) { Cell(it * 2, 0) }), V3(13f, 22f, 8f), V3((n - 1) * PITCH, 0f, 0f)) { val m = (n - 1) * PITCH; listOf(Piece("toggle$n") { tin(); for (i in 0 until n) box(1f, -3f, 2.5f, 0.6f, x = i * 2 * PITCH); plastic(0xB5342A, 0.45f); box(13f, 2f, 9.5f, 7f, 0.3f, x = m); tin(); at(m, 9.5f, 0f) { cylinder(3f, 0f, 5f, 0.3f, 18); cylinder(4.2f, 1f, 2.2f, 0f, 6) } }, Piece("lever") { tin(); lathe(0f to 0f, 1f to 0f, 1.5f to 8f, 1.4f to 9f, 0.8f to 9.6f, 0f to 9.7f) }.moved(M4.move(m, 13.6f, 0f) * M4.turnZ(-throwTo(this) * 0.35f))) }
private fun slider(n: Int, throwTo: (Look) -> Float) = Shape(inline(n), V3(n * PITCH + 4, 8f, 4.5f), V3((n - 1) * PITCH / 2, 0f, 0f)) { val m = (n - 1) * PITCH / 2; val w = n * PITCH + 3; listOf(Piece("slide$n") { pins(List(n) { Cell(it, 0) }, 1f); paint(0xB8BCC0, 0.35f, 1f); box(w, 0.5f, 4.6f, 4.4f, 0.2f, x = m); plastic(0x101012); box(w * 0.6f, 4.6f, 4.62f, 1.8f, x = m) }, Piece("slide-cap") { plastic(0x38393E); box(2f, 4f, 7.4f, 1.6f, 0.2f) }.moved(M4.move(m + throwTo(this) * w * 0.18f, 0f, 0f))) }

private fun crystal() = standing("hc49", 4.88f, V3(11f, 4.5f, 4.6f), 2, 6) { val t = Units.format(number("f") ?: number("value") ?: 0.0, "Hz"); listOf(Piece("hc49-$t") { paint(0xC9CCD0, 0.25f, 1f); rounded(11.2f, 0f, 0.6f, 4.8f, 2.3f); rounded(10.2f, 0.6f, 4f, 3.8f, 1.8f, 0.4f); plastic(0x4A4D52); text(t, 1.3f, y = 4.02f, fit = 7f) }) }
private fun watchCrystal() = lying("x32", 8f, 1.5f, 1.8f, 4, 8, 0.2f) { Piece("x32") { alongX { paint(0xC9CCD0, 0.25f, 1f); cylinder(1.5f, -4f, 4f, 0.3f) } } }
private fun fuse() = lying("fuse", 20f, 2.6f, 3.2f, 10, 14, 0.4f) { Piece("fuse") { alongX { paint(0xC9CCD0, 0.3f, 1f); cylinder(2.7f, -10f, -4.8f, 0.2f); cylinder(2.7f, 4.8f, 10f, 0.2f); if (live("open") < 0.5f) tube(listOf(V3(0f, -5f, 0f), V3(0f, 5f, 0f)), 0.12f, 5); paint(0xDDEBEE, 0.05f, 0f, 70); lathe(2.5f to -4.8f, 2.5f to 4.8f) } } }
private fun bridgeRound() = Shape(Fixed(listOf(Cell(0, 0), Cell(2, 0), Cell(2, -3), Cell(0, -3))), V3(9f, 8f, 9f), V3(PITCH, 0f, -1.5f * PITCH), listOf(Cell(1, -1), Cell(0, -1), Cell(2, -1), Cell(0, -2), Cell(1, -2), Cell(2, -2), Cell(1, 0), Cell(1, -3))) { listOf(Piece("wob") { tin(); for (c in listOf(Cell(0, 0), Cell(2, 0), Cell(2, -3), Cell(0, -3))) tube(listOf(c.mm(-3f), c.mm(2.6f)), 0.38f); at(PITCH, 2f, -1.5f * PITCH) { plastic(); cylinder(4.6f, 0f, 5.4f, 0.3f, 32); plastic(0xD8D9DB); text("+", 2f, -2f, 5.42f, 2.4f); text("~", 2f, 2f, 5.42f, 2.4f); text("-", 2f, 2f, 5.42f, -2.4f); text("~", 2f, -2f, 5.42f, -2.4f) } }) }
private fun bridgeFlat(w: Float, h: Float, step: Int) = Shape(inline(4, step), V3(w, h + 3, 4f), V3(1.5f * step * PITCH, 0f, 0f)) { val m = 1.5f * step * PITCH; val t = label; listOf(Piece("kbp$w-$t") { pins(List(4) { Cell(it * step, 0) }, 3.2f, 0.8f); plastic(); box(w, 3f, 3f + h, 3.6f, 0.3f, x = m); plastic(0xD8D9DB); at(M4.move(m, 3f + h / 2, 1.83f) * M4.turnX(PI_F / 2)) { text(t, 1.8f, z = -1.5f, fit = w * 0.7f); "+~~-".forEachIndexed { i, c -> text("$c", 1.6f, (i - 1.5f) * step * PITCH, 0f, h * 0.28f) } } }) }
private fun relay(n: Int = 5) = listOf(Cell(1, -4), Cell(0, -2), Cell(1, 0), Cell(6, 0), Cell(6, -4)).take(n).let { legs -> Shape(Fixed(legs), V3(19f, 16f, 15.5f), V3(3 * PITCH, 0f, -2 * PITCH), (0..6).flatMap { x -> (0..4).map { Cell(x, -it) } } - legs.toSet()) { val v = Units.format(number("vcoil") ?: number("value") ?: 5.0); listOf(Piece("relay$n-$v") { pins(legs, 1f, 0.7f); at(3 * PITCH, 0f, -2 * PITCH) { plastic(0x1D6FD1, 0.35f); box(19f, 0.6f, 15.8f, 15.4f, 0.3f); plastic(WHITE); text("RELAY", 2.2f, 0f, 15.83f, -2f); text("${v}V", 2.2f, 0f, 15.83f, 2.4f) } }) } }
/** A double relay as small as a chip: 16 places, of which 8 have a leg. */
private fun smallRelay() = listOf(1, 4, 6, 8, 9, 11, 13, 16).map { dipPins(16, 3)[it - 1] }.let { legs -> Shape(Fixed(legs), V3(20.2f, 12.5f, 10f), V3(3.5f * PITCH, 0f, -1.5f * PITCH), (0..7).flatMap { x -> (0..3).map { Cell(x, -it) } } - legs.toSet()) { val v = Units.format(number("value") ?: 5.0); listOf(Piece("relay-dip$v") { pins(legs, 1f); at(3.5f * PITCH, 0f, -1.5f * PITCH) { plastic(0xE07B28, 0.4f); box(20.2f, 0.5f, 12f, 9.8f, 0.3f); plastic(0x2A2B2E); text("RELAY 2x", 1.8f, 0f, 12.03f, -2f); text("${v}V", 1.8f, 0f, 12.03f, 1.8f); box(0.6f, 12f, 12.03f, 7f, x = -9f) } }) } }

/** One piece that can light up. Unlit it is the milky white of the plastic. */
private fun Look.lamp(key: String, name: String, at: M4, light: Mesher.() -> Unit): Piece { val k = live(name); val c = ledColour(def); return if (k > 0) Piece("$key-$c", at, glow = rgb(c, k * 1.8f)) { paint(c, 0.4f); light() } else Piece(key, at) { plastic(0xB9B7B0, 0.5f); light() } }
/** 14 mm digits that lean a little, as on real ones. Row 1 of the pins is on the side of the viewer. */
private fun digits(n: Int, legs: Int, w: Float, d: Float) = Shape(Fixed(dipPins(legs, 6)), V3(w, 8.2f, d), V3((legs / 2 - 1) * PITCH / 2, 0f, -3 * PITCH), around(w, d, legs, 6)) { val x = (legs / 2 - 1) * PITCH / 2; val z = -3 * PITCH; val lean = 0.17f
    listOf(Piece("digits$n") { pins(dipPins(legs, 6), 1f); at(x, 0f, z) { plastic(0xE4E3DE, 0.6f); box(w, 0.4f, 7.8f, d, 0.1f); plastic(0x17181B, 0.6f); box(w - 0.1f, 7.8f, 8f, d - 0.1f, 0.05f) } }) + (0 until n).flatMap { q -> val cx = x + (q - (n - 1) / 2f) * 12.55f; val name = if (n == 1) "" else "${q + 1}"
        fun at(a: Float, b: Float) = M4.move(cx - 0.6f + a - b * lean, 8f, z + b)
        val flat: Mesher.() -> Unit = { prism(listOf(-3.1f to 0f, -2.4f to -0.7f, 2.4f to -0.7f, 3.1f to 0f, 2.4f to 0.7f, -2.4f to 0.7f), 0f, 0.06f) }
        val h = 6.2f; val side = 3.4f; val up = M4.turnY(lean) * M4.turnY(PI_F / 2)
        listOf("a" to -h, "g" to 0f, "d" to h).map { (s, b) -> lamp("seg", name + s, at(0f, b), flat) } + listOf(Triple("f", -side, -h / 2), Triple("b", side, -h / 2), Triple("e", -side, h / 2), Triple("c", side, h / 2)).map { (s, a, b) -> lamp("seg", name + s, at(a, b) * up, flat) } +
            lamp("seg-dot", name + "dp", M4.move(cx + 4.1f, 8f, z + h)) { cylinder(0.75f, 0f, 0.06f, steps = 14) } } }
/** Holes that a body of this size covers, apart from its own legs. */
private fun around(w: Float, d: Float, legs: Int, wide: Int): List<Cell> { val own = dipPins(legs, wide).toSet(); val x = (legs / 2 - 1) / 2f; val z = -wide / 2f; return (-20..30).flatMap { a -> (-12..6).map { Cell(a, it) } }.filter { abs(it.x - x) * PITCH < w / 2 && abs(it.z - z) * PITCH < d / 2 && it !in own } }
private fun bars() = Shape(Fixed(dipPins(20, 3)), V3(25.4f, 8.2f, 10.1f), V3(4.5f * PITCH, 0f, -1.5f * PITCH), under(20, 3)) { listOf(Piece("bars") { pins(dipPins(20, 3), 1f); at(4.5f * PITCH, 0f, -1.5f * PITCH) { plastic(0x17181B, 0.6f); box(25.3f, 0.4f, 8f, 10f, 0.15f) } }) + (0..9).map { lamp("bar", "${it + 1}", M4.move(it * PITCH, 8f, -1.5f * PITCH)) { box(1.5f, 0f, 0.06f, 5.1f) } } }
private fun dots() = Shape(Fixed(dipPins(16, 6)), V3(20.2f, 7f, 20.2f), V3(3.5f * PITCH, 0f, -3 * PITCH), around(20.2f, 20.2f, 16, 6)) { val x = 3.5f * PITCH; val z = -3 * PITCH; listOf(Piece("dots") { pins(dipPins(16, 6), 1f); at(x, 0f, z) { plastic(0x17181B, 0.6f); box(20.2f, 0.4f, 6.6f, 20.2f, 0.15f) } }) +
    (1..8).flatMap { r -> (1..8).map { c -> lamp("dot", "$r$c", M4.move(x + (c - 4.5f) * 2.5f, 6.6f, z + (r - 4.5f) * 2.5f)) { cylinder(0.95f, 0f, 0.06f, steps = 14) } } } }

private fun lamp() = listOf(V3(-7f, 5f, 8f), V3(7f, 5f, 8f)).let { posts -> Shape(Free(posts), V3(20f, 30f, 20f)) { val k = live("light"); val c = ledColour(def); listOf(Piece("lamp-base") { plastic(0x2B2C30, 0.5f); cylinder(9.6f, 0f, 3f, 0.4f, 32); for (p in posts) post(p); paint(0xC9A85A, 0.3f, 1f); for (i in 0 until 5) at(0f, 3f + i * 1.3f, 0f) { lathe(4.4f to 0f, 5f to 0.65f, 4.4f to 1.3f) }; plastic(0x2B2C30); cylinder(4.4f, 3f, 9.4f) },
    Piece("filament", glow = if (k > 0) rgb(c, k * 6f) else null) { paint(0x8A8D92, 0.4f, 1f); for (s in listOf(-1f, 1f)) tube(listOf(V3(s * 1.6f, 9f, 0f), V3(s * 2.6f, 17f, 0f)), 0.12f, 5); tube((0..60).map { i -> val a = 2 * PI_F * i / 6; V3(-2.6f + 5.2f * i / 60, 17f + 0.4f * sin(a), 0.4f * cos(a)) }, 0.09f, 5) },
    Piece("bulb", clear = true, glow = if (k > 0) rgb(c, k * 0.9f) else null) { paint(0xE8F0F2, 0.05f, 0f, 60); lathe(4.2f to 9.3f, 4.6f to 11f, 6.6f to 14f, 7.4f to 17.5f, 6.6f to 21.5f, 4.2f to 24.4f, 1.6f to 25.6f, 0f to 25.8f, steps = 32) }) } }
/** A blade that reaches out along x and turns around y: its width and how steep it is change from root to tip. */
private fun Mesher.vane(from: Float, to: Float, w0: Float, w1: Float, t0: Float, t1: Float) { val n = 8; fun at(j: Int, side: Float, up: Float): V3 { val k = j / n.toFloat(); val t = t0 + (t1 - t0) * k; val w = (w0 + (w1 - w0) * k) / 2 * side; val r = from + (to - from) * k; return V3(r, w * sin(t) + up, w * cos(t) + (r - from) * 0.12f) }
    for (j in 0 until n) for (up in listOf(0.25f, -0.25f)) { val q = arrayOf(at(j, -1f, up), at(j, 1f, up), at(j + 1, 1f, up), at(j + 1, -1f, up)); if (up < 0) q.reverse(); face(*q) }
    for (side in listOf(-1f, 1f)) for (j in 0 until n) { val q = arrayOf(at(j, side, -0.25f), at(j, side, 0.25f), at(j + 1, side, 0.25f), at(j + 1, side, -0.25f)); if (side < 0) q.reverse(); face(*q) }; face(at(n, -1f, -0.25f), at(n, -1f, 0.25f), at(n, 1f, 0.25f), at(n, 1f, -0.25f)) }
/** The size that is sold as "130". The little propeller shows how it turns. */
private fun motor() = listOf(V3(-19f, 6f, -4f), V3(-19f, 6f, 4f)).let { posts -> Shape(Free(posts), V3(46f, 24f, 24f)) { listOf(Piece("motor") { at(0f, 11f, 0f) { alongX { paint(0xB9BDC2, 0.3f, 1f); lathe(0f to -12.5f, 9f to -12.5f, 10f to -11.5f, 10f to 12.5f, 5f to 12.5f, 5f to 13.8f, 0f to 13.8f, steps = 40); plastic(0xEDEBE4); cylinder(8.6f, -14.5f, -12.4f, 0.3f, 32); tin(); cylinder(1f, 13f, 21f) } }
    plastic(0x3A3D42, 0.5f); box(24f, 0f, 1.6f, 22f, 0.2f); for (z in listOf(-10f, 10f)) box(20f, 0f, 9f, 1.4f, z = z); for (p in posts) post(p); paint(0xC4742E, 0.4f, 0.6f); for (p in posts) tube(listOf(p, V3(-16f, 11f, p.z), V3(-14f, 11f, p.z)), 0.35f, 6) },
    Piece("propeller") { alongX { plastic(0xE8B21E, 0.4f); cylinder(2.4f, 17f, 21.5f, 0.4f, 20) }; alongX { plastic(0xE8B21E, 0.4f); for (k in 0..1) at(M4.move(0f, 19.2f, 0f) * M4.turnY(PI_F * k)) { vane(1.8f, 10.5f, 4.6f, 2.6f, 0.7f, 0.3f) } } }.moved(M4.move(0f, 11f, 0f) * M4.turnX(live("turn")))) } }
private fun fan() = listOf(V3(-6f, 5f, 24f), V3(6f, 5f, 24f)).let { posts -> Shape(Free(posts), V3(40f, 11f, 54f)) { listOf(Piece("fan") { plastic(0x26282C, 0.5f); val r = 18.6f; for (k in 0 until 4) at(M4.turnY(PI_F / 2 * k)) { prism(listOf(20f to 20f, 12f to 20f, 14.6f to 14.6f, 20f to 12f), 0f, 10f); box(24f, 0f, 10f, 1.2f, z = 19.4f); at(M4.turnY(0.3f)) { box(20f, 0f, 1.4f, 1.6f, x = 10f) } }
    lathe(r + 0.8f to 0f, r + 0.8f to 10f, r to 10f, r to 0f, steps = 48); cylinder(6f, 0f, 2f, 0f, 24); for (p in posts) { post(p) }; for ((p, c) in posts.zip(listOf(0xC9281F, 0x1B1C1F))) { plastic(c, 0.5f); tube(listOf(p, V3(p.x * 0.7f, 5f, 21f), V3(p.x * 0.5f, 3f, 19.5f)), 0.5f, 6) } },
    Piece("rotor") { plastic(0x33363B, 0.45f); cylinder(7.6f, 2.4f, 9.6f, 0.6f, 32); plastic(0xD9DCDD); at(0f, 9.62f, 0f) { cylinder(5f, 0f, 0.03f, steps = 24) }; plastic(0x4A4E55, 0.45f); for (k in 0 until 7) at(M4.turnY(2 * PI_F * k / 7)) { at(0f, 6f, 0f) { vane(7f, 18f, 7f, 10f, 0.75f, 0.45f) } } }.moved(M4.turnY(live("turn")))) } }

private fun buzzer() = Shape(Fixed(listOf(Cell(0, 0), Cell(3, 0))), V3(12f, 10f, 12f), V3(1.5f * PITCH, 0f, 0f), (-1..4).flatMap { x -> (-2..2).map { Cell(x, it) } }.filter { hypot(it.x - 1.5f, it.z.toFloat()) * PITCH < 5.8f && it != Cell(0, 0) && it != Cell(3, 0) }) { val a = def.id.v; listOf(Piece("$a-body") { pins(listOf(Cell(0, 0), Cell(3, 0)), 1f); at(1.5f * PITCH, 0f, 0f) { plastic(0x1B1C1F, 0.45f); lathe(0f to 0.5f, 5.8f to 0.5f, 6f to 0.8f, 6f to 9.2f, 5.6f to 9.6f, 1.2f to 9.6f, 1.2f to 8f, 0f to 8f, steps = 40); plastic(WHITE); text("+", 2.4f, -3.8f, 9.62f, 0f); if (a == "buzzer_active") { plastic(0xE8E6DF); at(0f, 9.6f, 3.4f) { box(4f, 0f, 0.05f, 1.6f) } } } }) }
private fun speaker() = listOf(V3(-5f, 5f, 23f), V3(5f, 5f, 23f)).let { posts -> Shape(Free(posts), V3(40f, 12f, 48f)) { listOf(Piece("speaker") { paint(0x9DA2A8, 0.35f, 1f); lathe(0f to 0f, 9f to 0f, 9f to 5f, 13f to 5.5f, 18f to 9.5f, 20f to 9.5f, 20f to 10.6f, 18.4f to 10.6f, steps = 48); plastic(0x1E1F22, 0.7f); lathe(18.4f to 10.6f, 17.4f to 11.4f, 16.2f to 10.6f, 8f to 7f, 7f to 7f, steps = 48); plastic(0x2C2E33, 0.4f); lathe(7f to 7f, 5.6f to 8.4f, 3f to 9.2f, 0f to 9.5f, steps = 32); for (p in posts) post(p); plastic(0xB4572B, 0.5f); box(16f, 1f, 2.6f, 18f, 0.2f, z = 16f); plastic(WHITE); text("+", 2.6f, -1.6f, 2.63f, 23.4f) }) } }
private fun piezo() = listOf(V3(-5f, 5f, 18f), V3(5f, 5f, 18f)).let { posts -> Shape(Free(posts), V3(27f, 5f, 38f)) { listOf(Piece("piezo") { paint(0xD3AE52, 0.25f, 1f); cylinder(13.5f, 0f, 0.5f, 0f, 48); plastic(0xE9E6DD, 0.4f); cylinder(10f, 0.5f, 0.75f, 0f, 40); for (p in posts) post(p); tin(); at(4f, 0.7f, 7f) { cylinder(1.1f, 0f, 0.5f, 0.2f, 12) }; at(-6f, 0.5f, 10.6f) { cylinder(1.1f, 0f, 0.5f, 0.2f, 12) }
    for ((k, p) in posts.withIndex()) { plastic(if (k == 0) 0xC9281F else 0x1B1C1F, 0.5f); val to = if (k == 0) V3(-6f, 1.2f, 10.6f) else V3(4f, 1.2f, 7f); tube(listOf(p, V3(p.x, 4f, p.z - 2.5f), to), 0.45f, 6) } }) } }
private fun transformer(n: Int, s: Float) = Shape(Free(listOf(V3(-s * 0.35f, 5f, s * 0.75f), V3(-s * 0.35f, 5f, -s * 0.75f)) + if (n == 5) listOf(V3(s * 0.35f, 5f, -s * 0.75f), V3(s * 0.35f, 5f, 0f), V3(s * 0.35f, 5f, s * 0.75f)) else listOf(V3(s * 0.35f, 5f, -s * 0.75f), V3(s * 0.35f, 5f, s * 0.75f))), V3(s * 1.5f, s, s * 1.5f)) { val posts = (def.physical(part).let { shapeOf(def, part).legs } as Free).posts
    listOf(Piece("trafo$n-$s") { paint(0x6E7278, 0.5f, 0.8f); val w = s * 1.1f; box(w, 1f, s, s * 0.46f, 0.3f); plastic(0xD8A93A, 0.5f); rounded(w * 0.62f, s * 0.18f, s * 0.82f, s * 1.02f, s * 0.12f, 0.5f); plastic(0xEDE8DA); box(w * 0.66f, s * 0.12f, s * 0.18f, s * 1.1f); box(w * 0.66f, s * 0.82f, s * 0.88f, s * 1.1f); plastic(0x2B2C30, 0.5f); box(s * 0.7f + 4f, 0.4f, 2.6f, s * 1.5f + 3f, 0.2f); for (p in posts) post(p) }) }
private fun toroid(d: Float, span: Int) = standing("toroid$d", span * PITCH, V3(d, d, d * 0.4f), span, span + 3, 0.4f) { listOf(Piece("toroid$d") { at(0f, d / 2, 0f) { at(M4.turnX(PI_F / 2)) { val r = d * 0.36f; val t = d * 0.13f; plastic(0xD9B93B, 0.5f); lathe(r - t to -t, r + t to -t, r + t to t, r - t to t, r - t to -t, steps = 32); paint(COPPER, 0.3f, 1f); val turns = 22; tube((0..turns * 10).map { k -> val a = -1.9f + 5.4f * k / (turns * 10) + PI_F / 2 + 1.2f; val b = 2 * PI_F * k / 10; val q = t * 1.45f; V3((r + q * cos(b)) * cos(a), q * sin(b), (r + q * cos(b)) * sin(a)) }, d * 0.028f, 6) } } }) }
private fun coil(l: Float) = lying("L$l", l, l * 0.2f, l * 0.2f + 0.5f, 4, 12) { val rings = rings((number("value") ?: 0.0) * 1e6, 0.1); Piece("L$l" + rings.joinToString("-")) { alongX { plastic(0x4E9C6B, 0.4f); val r = l * 0.2f; val h = l / 2; lathe(0f to -h, r * 0.7f to -h, r to -h + r * 0.6f, r to h - r * 0.6f, r * 0.7f to h, 0f to h); rings.forEachIndexed { i, c -> plastic(c); val y = -h * 0.55f + i * h * 0.32f; val w = l * 0.035f; lathe(r to y - w, r + 0.04f to y - w, r + 0.04f to y + w, r to y + w) } } } }

private fun rowOfResistors(n: Int) = Shape(inline(n), V3(n * PITCH, 7f, 2.5f), V3((n - 1) * PITCH / 2, 0f, 0f)) { val m = (n - 1) * PITCH / 2; val t = "A" + capCode((number("value") ?: 0.0) * 1e-12 ); listOf(Piece("sip$n-$t") { pins(List(n) { Cell(it, 0) }, 1.6f); plastic(0xD9BC45, 0.4f); box(n * PITCH, 1.4f, 6.4f, 2.2f, 0.4f, x = m); plastic(0x26231A); at(M4.move(m, 3.9f, 1.13f) * M4.turnX(PI_F / 2)) { text(t, 2f); at(-m, 0f, 0f) { cylinder(0.5f, 0f, 0.02f) } } }) }
private fun to3() = Shape(Free(listOf(V3(-5.5f, 4f, 9f), V3(5.5f, 4f, 9f), V3(14f, 4f, 0f))), V3(39f, 12f, 25f)) { val t = label; listOf(Piece("to3-$t") { paint(0xB4B8BD, 0.3f, 1f); prism((0 until 32).map { val a = 2 * PI_F * it / 32; val r = 10f + 9.5f * abs(cos(a)).pow(3); r * cos(a) to max(-12.5f, min(12.5f, 12.5f * sin(a))) }, 1f, 3f, 0.2f, true); at(0f, 3f, 0f) { lathe(11f to 0f, 11f to 5.5f, 10.2f to 6.8f, 0f to 6.8f, steps = 32) }; plastic(0x33363A); text(t, 2.4f, 0f, 9.82f, 0f, 14f); for (p in listOf(V3(-5.5f, 4f, 9f), V3(5.5f, 4f, 9f), V3(14f, 4f, 0f))) post(p) }) }
private fun squareCap() = Shape(Bent(2, 3), V3(6f, 5f, 6f)) { listOf(Piece("trimc$span") { tin(); for (s in listOf(-1f, 1f)) { box(0.6f, -3f, 1.5f, 0.4f, x = s * span / 2); box(max(0.6f, span / 2 - 2.4f), 1.1f, 1.5f, 0.4f, x = s * (span / 2 + 0.3f - max(0.6f, span / 2 - 2.4f) / 2)) }; plastic(0x3FA34D); cylinder(3.2f, 0.8f, 4f, 0.2f) }, Piece("trimc-screw") { paint(0xCFA54A, 0.3f, 1f); cylinder(2f, 0f, 0.6f, 0.1f); plastic(0x3A2F14); box(3.4f, 0.6f, 0.63f, 0.6f) }.moved(M4.move(0f, 4f, 0f) * M4.turnY(-turned()))) }
private fun photo() = standing("bpw", 5.08f, V3(5.4f, 4.6f, 4.3f), 2, 5) { listOf(Piece("bpw") { paint(0xDFE3E6, 0.1f, 0f, 255); box(5.4f, 0f, 3.2f, 4.3f, 0.2f); plastic(0x15161A, 0.15f); box(2.9f, 3.2f, 3.23f, 2.9f) }) }
private fun irEye() = Shape(inline(3), V3(6f, 10f, 5f), V3(PITCH, 0f, 0f)) { listOf(Piece("vs1838") { pins(List(3) { Cell(it, 0) }, 3f); plastic(0x2B2C30, 0.3f); box(5.8f, 2.8f, 9.6f, 3.6f, 0.3f, x = PITCH); at(M4.move(PITCH, 6.6f, 1.6f) * M4.turnX(PI_F / 2)) { lathe(2.2f to 0f, 2.1f to 0.8f, 1.5f to 1.6f, 0.8f to 2f, 0f to 2.1f) } }) }

private val oneShot = SOURCES - "vsource" + "bi"
private fun isSource(d: PartDefinition) = d.id.v in SOURCES || d.id.v == "isource" || d.id.v == "bi"
/** Ideal sources are what stands on the bench: a power supply, or a generator for anything that changes with time. Red is plus. */
private fun console(def: PartDefinition): Shape { val wave = def.id.v in oneShot; val w = 58f; val posts = listOf(V3(-9f, 15f, 17f), V3(9f, 15f, 17f))
    return Shape(Free(posts), V3(w, 32f, 46f)) { val v = text("value").orEmpty(); val unit = if (def.id.v == "isource" || def.id.v == "bi") "A" else "V"
        // "SINE(0 5 1k)" and "PULSE(0 5 0 1n 1n 1m 2m)" carry their size and speed inside.
        val call = Regex("(?i)^\\s*(sin|sine|pulse|exp|sffm|am|pwl|bits)\\s*\\(([^)]*)").find(v); val a = call?.groupValues?.get(2)?.trim()?.split(Regex("[\\s,]+"))?.map { Units.parse(it)?.value }; val kind = call?.groupValues?.get(1)?.lowercase(); val moving = wave || call != null
        val high = if (call != null) a!!.getOrNull(1).takeIf { kind != "pwl" } else Units.parse(v)?.value; val f = when { kind == "sin" || kind == "sine" || kind == "bits" -> a!!.getOrNull(2); kind == "pulse" -> a!!.getOrNull(6)?.takeIf { it > 0 }?.let { 1 / it }; wave -> number("freq") ?: number("fc") ?: number("period")?.takeIf { it > 0 }?.let { 1 / it }; else -> null }
        val t = high?.let { Units.format(it, unit) } ?: "wave"; val u = f?.let { Units.format(it, "Hz") } ?: if (moving) kind ?: def.name.substringBefore(' ').lowercase() else "DC"
        listOf(Piece("console-$moving-$t-$u") { val h = w / 2; fun prof(x: Float) = listOf(V3(x, 0f, 22f), V3(x, 11f, 22f), V3(x, 12f, 11f), V3(x, 30f, -13f), V3(x, 30f, -22f), V3(x, 0f, -22f))
            val l = prof(-h); val r = prof(h)
            plastic(if (moving) 0x2F5D73 else 0x4A5158, 0.5f); for (k in 0 until 5) if (k != 2) face(l[k], r[k], r[k + 1], l[k + 1]); plastic(0xD9DCDD, 0.5f); face(l[2], r[2], r[3], l[3]); plastic(0x2C3136, 0.5f); face(r[0], r[5], r[3], r[2]); face(r[0], r[2], r[1]); face(r[5], r[4], r[3]); face(l[0], l[3], l[5]); face(l[0], l[2], l[3]); face(l[0], l[1], l[2]); face(l[5], l[3], l[4]); face(l[0], l[5], r[5], r[0])
            for (x in listOf(-22f, 22f)) for (z in listOf(-17f, 17f)) { plastic(0x18191B); at(x, 0f, z) { cylinder(2f, -0.5f, 0.5f, 0f, 10) } }
            // The sloping front faces the person at the bench.
            at(FRONT) { plastic(0x10261F, 0.15f); box(34f, 0f, 0.4f, 17f, 0.2f, x = -9f); plastic(0x7CF0B0, 0.6f); text(t, 6.4f, -9f, 0.42f, -3.4f, 31f); text(u, 4f, -9f, 0.42f, 4.6f, 30f) }
            for ((i, p) in posts.withIndex()) { plastic(if (i == 0) 0xC9281F else 0x1B1C1F, 0.35f); at(p.x, 11f, p.z) { lathe(3.4f to 0f, 3.4f to 1f, 2.6f to 1.4f, 2.6f to 2.6f, 0f to 2.6f) }; post(p, 13f); plastic(WHITE); text(if (i == 0) "+" else "-", 3.4f, p.x + if (i == 0) -7f else 7f, 11.65f, p.z) } }) + panelOf(part).let { s -> fun spin(big: Boolean) = M4.turnY(-(PI_F / 180) * (-150f + 300f * (s?.turn(big)?.toFloat() ?: 0.5f)))
            listOf(Piece("console-big") { plastic(0x2C3136); cylinder(4.4f, 0f, 5f, 0.6f, 24); plastic(WHITE); box(0.7f, 5f, 5.03f, 3f, z = -2.2f) }.moved(FRONT * M4.move(18f, 0f, -5f) * spin(true)), Piece("console-small") { plastic(0x2C3136); cylinder(3.2f, 0f, 4f, 0.5f, 24); plastic(WHITE); box(0.6f, 4f, 4.03f, 2.2f, z = -1.5f) }.moved(FRONT * M4.move(18f, 0f, 6f) * spin(false))) } } }

/** Anything without a body of its own, such as an ideal block: a plain labelled module. */
private fun block(n: Int): Shape { val even = n + n % 2; val pins = if (n <= 3) List(n) { Cell(it, 0) } else dipPins(even, 3).let { p -> List(n) { p[it] } }
    if (n > 40) return Shape(Free(List(n) { V3((it % (n / 2 + 1) - n / 4f) * PITCH, 4f, if (it <= n / 2) 8f else -8f) }), V3(n / 2 * PITCH + 4, 5f, 20f)) { listOf(Piece("bigblock$n-$label") { plastic(0x40464F); box(n / 2 * PITCH + 4, 0f, 3f, 20f, 0.4f); plastic(WHITE); text(label, 4f, 0f, 3.02f) ; for (p in (shapeOf(def, part).legs as Free).posts) post(p) }) }
    val w = (pins.maxOf { it.x } + 1) * PITCH; val m = pins.maxOf { it.x } * PITCH / 2; val wide = n > 3; val z = if (wide) -3.81f else 0f; val d = if (wide) 9.6f else 4.5f
    return Shape(Fixed(pins), V3(w, 7f, d), V3(m, 0f, z), if (wide) under(even, 3) else emptyList()) { val t = label; listOf(Piece("block$n-$t") { pins(pins, 1f); plastic(0x3E5C76, 0.5f); rounded(w, 0.6f, 6.4f, d, 0.9f, 0.4f, m, z); plastic(WHITE); text(t, 2f, m, 6.42f, z, w * 0.82f) }) } }

private val dipName = Regex("DIP-(\\d+)(N|W)?"); private val smallOutline = Regex("(SO|TSSOP|SSOP|MSOP|QFN|LQFP|TQFP|DFN|TO-263|TO-252|SMA|SMB|SMC|SOD|LED-5050|SMD|MELF|\\d{4}$).*")
private val memory = java.util.concurrent.ConcurrentHashMap<String, Shape>()
/** The body for a package. Sizes come from the usual package outlines, so the pins land exactly on the hole grid where real ones do. */
fun shapeOf(def: PartDefinition, part: Part): Shape { val k = def.physical(part); val sink = Sink.of(part, k.id); return memory.getOrPut("${k.id}/${k.pads.size}/${sink ?: ""}/${if (k.id == "DISC-5.08" || k.id.startsWith("BOX") || k.id == "MODULE-LM393") def.id.v else if (isSource(def)) "source${def.id.v}" else ""}") { (if (k.id == "BLOCK" && isSource(def)) console(def) else null) ?: module(k.id) ?: (if (k.id == "MODULE-LM393") sensorBoard(def) else device(k.id, k.pads.size)) ?: make(k.id, k.pads.size, def, sink) } }

private fun make(id: String, n: Int, def: PartDefinition, sink: Sink?): Shape {
    fun state(on: String): (Look) -> Float = { if (it.text("state") == on) 1f else -1f }
    dipName.matchEntire(id)?.let { m -> val k = m.groupValues[1].toInt(); return dip(k, if (m.groupValues[2] == "N" || k < 24) 3 else 6) }
    return when {
        id == "AXIAL-10.16" -> if (def.prefix == "L") coil(7f) else resistor(6.3f, 1.2f, 4); id == "AXIAL-7.62" -> resistor(3.4f, 0.9f, 3)
        id == "DO-35" || id == "DO-7" -> diode(4f, 0.95f, 3, true); id == "DO-41" -> diode(5.2f, 1.3f, 4, false); id == "DO-15" -> diode(7.2f, 1.7f, 5, false); id == "DO-201AD" -> diode(9.2f, 2.6f, 6, false)
        id == "DISC-2.54" -> disc(5f, 2.4f, 2.54f, 1, 0xD98A3D); id == "DISC-3.4" -> disc(5.1f, 2f, 3.4f, 1, 0xE9DFC4); id == "DISC-7.5" -> disc(9f, 4f, 7.5f, 3, 0x2F6FB0); id == "DISC-10" -> disc(11f, 4f, 10f, 4, 0x2F6FB0)
        id == "DISC-5.08" -> disc(6f, 2.8f, 5.08f, 2, when (def.id.v) { "ntc" -> 0x2B2C2F; "ptc" -> 0xC9A227; else -> 0xD98A3D })
        id == "BOX-5.08" -> film(7.2f, 7f, 3.5f, 5.08f, 2, 0xB4352B); id == "BOX-10" -> film(13f, 10f, 5f, 10f, 4, 0xB4352B); id == "BOX-15" -> film(18f, 13f, 7f, 15f, 6, 0xE8C32E); id == "BOX-22.5" -> film(26f, 17f, 9f, 22.5f, 9, 0xE8C32E)
        id == "RADIAL-2.5" -> can(6.3f, 11f, 2.5f, 1); id == "RADIAL-5.0" -> can(10f, 16f, 5f, 2); id == "CAN-6.3" -> can(6.3f, 7f, 2.5f, 1); id.startsWith("TANT") -> drop()
        id == "LED-3MM" -> led(3f); id == "LED-5MM" -> led(5f); id == "LED-10MM" -> led(10f); id == "LED-5MM-3" -> ledRow(3); id == "LED-5MM-4" -> ledRow(4)
        id == "TO-92" -> to92(); id == "TO-92-IR" -> irEye(); id == "TO-18" -> metalCan(); id == "TO-126" -> power(3, 7.8f, 10.5f, 0f, 2.28f); id == "TO-220" -> power(3, 10f, 9f, 6.4f, 2.54f, sink = sink); id == "TO-220-5" -> power(5, 10f, 9f, 6.4f, 1.7f, sink = sink); id == "TO-247" -> power(3, 15.8f, 15f, 5.5f, 5.4f, sink = sink); id == "TO-3" -> to3()
        id == "PENTAWATT-5" -> power(5, 10f, 9f, 6.4f, 1.7f, true, sink); id == "MULTIWATT-15" -> power(15, 19.8f, 10.7f, 6.8f, 1.27f, true, sink)
        id == "DIP-4-BRIDGE" -> dip(4, notch = false); id == "DIP-8-OSC" -> dip(8, only = listOf(1, 4, 5, 8), notch = false); id == "SIP-9" -> rowOfResistors(9)
        id == "HC-49" -> crystal(); id == "XTAL-3x8" -> watchCrystal(); id == "FUSE-5x20" -> fuse(); id == "PD-BPW34" -> photo(); id == "TRIM-C" -> squareCap()
        id == "POT-9MM" -> pot(); id == "TRIM-3386" -> trimmer(9.5f); id == "TRIM-3296" -> manyTurn(); id == "SLIDE-60" -> slidePot()
        id == "TACT-6x6" -> tact(); id == "SW-TOGGLE-2" -> toggle(2, state("closed")); id == "SW-SLIDE-2" -> slider(2, state("closed")); id == "SW-SPDT-3" -> slider(3, state("B"))
        id == "SEG7-1" -> digits(1, 10, 12.7f, 19f); id == "SEG7-2" -> digits(2, 18, 25.2f, 19f); id == "SEG7-4" -> digits(4, 12, 50.3f, 19f); id == "BAR-10" -> bars(); id == "DOT-8x8" -> dots()
        id == "LAMP-E10" -> lamp(); id == "MOTOR-130" -> motor(); id == "FAN-40" -> fan(); id == "BUZZER-12" -> buzzer(); id == "SPEAKER-40" -> speaker(); id == "PIEZO-27" -> piezo()
        id == "RELAY-SRD" -> relay(); id == "RELAY-SRD-A" -> relay(4); id == "RELAY-DIP" -> smallRelay(); id == "BRIDGE-WOB" -> bridgeRound(); id == "KBP" -> bridgeFlat(14.5f, 11f, 1); id == "GBJ" -> bridgeFlat(30f, 20f, 3)
        id.startsWith("TRAFO") -> transformer(n, when { "EI30" in id -> 30f; "PULSE" in id -> 11f; else -> 16f }); id == "TOROID-10" -> toroid(10f, 2); id == "TOROID-20" -> toroid(20f, 4)
        smallOutline.matches(id) -> adapter(n, id)
        else -> block(n)
    }
}
