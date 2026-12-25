package bench.pcb

import bench.board.*
import bench.model.*
import kotlin.math.*

const val MM = 1_000_000L
fun mm(v: Double) = (v * MM).roundToLong()
fun Long.mm() = this.toDouble() / MM

/** ROUND has round ends (a circle when both sides are equal), SOFT is a rectangle with rounded corners. */
enum class Form { ROUND, RECT, SOFT }
/** One copper pad, seen from above, in nanometres from the middle of the part. A hole has a size [hw] by [hh]; both 0 is a surface pad. [number] is empty for a bare hole without copper. */
/** [far]: a flat pad on the other face than its part, as on the edge connector of a plug-in card. */
class Pad(val number: String, val x: Long, val y: Long, val w: Long, val h: Long, val form: Form, val hw: Long = 0, val hh: Long = hw, val far: Boolean = false) { val through get() = hw > 0; val plated get() = number.isNotEmpty() }
/** How sure the measurements are. */
enum class Trust(val say: String) {
    STANDARD("Standard package"),
    PINS("Rows of pins 2.54 mm apart, as on the breadboard"),
    LEADS("Stands off the board. These pads take a pin header or its wires"),
    CHECK("Makers differ here. Measure your part before you order"),
}
class Box(val l: Long, val t: Long, val r: Long, val b: Long) { val w get() = r - l; val h get() = b - t; val cx get() = (l + r) / 2; val cy get() = (t + b) / 2
    fun grow(d: Long) = Box(l - d, t - d, r + d, b + d)
        fun hits(o: Box) = l < o.r && o.l < r && t < o.b && o.t < b
        operator fun plus(o: Box) = Box(min(l, o.l), min(t, o.t), max(r, o.r), max(b, o.b))
        operator fun contains(p: Nm) = p.x in l..r && p.y in t..b }
/** The copper, holes and outline of one package. The origin is the middle of the body, and the front (where the breadboard's viewer sits) is down. */
class Footprint(val id: String, val pads: List<Pad>, val body: Box, val round: Boolean, val trust: Trust, /** Millimetres above the board. */ val tall: Double, /** Whether other parts may stand on the same ground, as under a shield. */ val open: Boolean = false) {
    val smd get() = pads.none { it.through && it.plated }
    val copper: Box = pads.map { Box(it.x - it.w / 2, it.y - it.h / 2, it.x + it.w / 2, it.y + it.h / 2) }.reduce(Box::plus)
    /** The ground that belongs to the part. */ val yard: Box = (if (open) copper else copper + body).grow(mm(0.25))
}

/** Footprints for every package of the library, and for more by name. Measured in millimetres in this file. */
object Footprints {
    private val known = java.util.concurrent.ConcurrentHashMap<String, Footprint>()
    /** The footprint of a part. Null only for a thing without any pins. */
    fun of(def: PartDefinition, part: Part): Footprint? { val f = bare(def, part) ?: return null; val s = Sink.of(part, def.physical(part).id) ?: return f; val b = f.body; val w = mm(s.w.toDouble()) / 2; return Footprint(f.id, f.pads, b + Box(b.cx - w, b.t - mm(s.d.toDouble()), b.cx + w, b.t), f.round, f.trust, maxOf(f.tall, (s.h + Sink.LIFT).toDouble()), f.open) }
    private fun bare(def: PartDefinition, part: Part): Footprint? { val own = part.values[OWN]; val pk = def.physical(part); val n = pk.pads.size; if (n == 0) return null
        if (own != null) named(own)?.takeIf { f -> pk.pads.values.filterNotNull().distinct().all { t -> f.pads.any { pk.pads[it.number] == t } } }?.let { return it }
        return known.getOrPut(pk.id + "/" + n) { named(pk.id, n) ?: standing(def, part, pk) ?: leads(pk.id, n) } }
    /** The value of a part that names a footprint other than that of its package. */ const val OWN = "footprint"

    private class P(val number: String, val x: Double, val y: Double, val w: Double, val h: Double = w, val form: Form = Form.ROUND, val hw: Double = 0.0, val hh: Double = hw)
    /** Puts the origin in the middle of the body, which is [w] by [h] with its middle at ([x], [y]). */
    private fun make(id: String, pads: List<P>, w: Double, h: Double, x: Double = 0.0, y: Double = 0.0, round: Boolean = false, trust: Trust = Trust.STANDARD, tall: Double = 5.0, open: Boolean = false) =
        Footprint(id, pads.map { Pad(it.number, mm(it.x - x), mm(it.y - y), mm(it.w), mm(it.h), it.form, mm(it.hw), mm(it.hh)) }, Box(-mm(w / 2), -mm(h / 2), mm(w / 2), mm(h / 2)), round, trust, tall, open)

    /** Two leads [pitch] apart through holes. */
    private fun two(id: String, pitch: Double, hole: Double, pad: Double, w: Double, h: Double, round: Boolean = false, tall: Double = 3.0, trust: Trust = Trust.STANDARD) =
        make(id, listOf(P("1", -pitch / 2, 0.0, pad, form = Form.RECT, hw = hole), P("2", pitch / 2, 0.0, pad, hw = hole)), w, h, round = round, tall = tall, trust = trust)
    /** Two surface pads with their middles [at] millimetres from the centre. */
    private fun chip(id: String, at: Double, pw: Double, ph: Double, w: Double, h: Double, tall: Double) = make(id, listOf(P("1", -at, 0.0, pw, ph, Form.SOFT), P("2", at, 0.0, pw, ph, Form.SOFT)), w, h, tall = tall)
    /** Pins in a row from left to right. The body is [w] by [h], its middle [y] behind (negative) or before the pins. */
    private fun row(id: String, n: Int, pitch: Double, hole: Double, pw: Double, ph: Double, w: Double, h: Double, y: Double = 0.0, tall: Double = 8.0, trust: Trust = Trust.STANDARD, more: List<P> = emptyList()) =
        make(id, List(n) { P("${it + 1}", (it - (n - 1) / 2.0) * pitch, 0.0, pw, ph, if (it == 0) Form.RECT else Form.ROUND, hole) } + more, w, h, 0.0, y, trust = trust, tall = tall)
    /** Two rows with pin 1 at the left front, numbered against the clock as seen from above. [x] and [y] are half the distances. */
    private fun dual(id: String, n: Int, pitch: Double, half: Double, pw: Double, ph: Double, w: Double, h: Double, hole: Double = 0.0, tall: Double = 1.75, more: List<P> = emptyList()) = make(id, List(n) { val m = n / 2; val front = it < m; val x = (if (front) it else n - 1 - it) - (m - 1) / 2.0
        P("${it + 1}", x * pitch, if (front) half else -half, pw, ph, if (hole == 0.0) Form.SOFT else if (it == 0) Form.RECT else Form.ROUND, hole) } + more, w, h, tall = tall)
    private fun dip(id: String, n: Int, wide: Double, tall: Double = 4.5) = dual(id, n, 2.54, wide / 2, 1.6, 1.6, n / 2 * 2.54, wide - 1.27, 0.8, tall)
    /** Four sides, pin 1 at the left front, against the clock. [mid] is where the pads are, counted from the centre. */
    private fun quad(id: String, n: Int, pitch: Double, mid: Double, long: Double, wide: Double, body: Double, tall: Double, under: Double = 0.0) = make(id, List(n) { val m = n / 4; val o = (it % m - (m - 1) / 2.0) * pitch
        when (it / m) { 0 -> P("${it + 1}", o, mid, wide, long, Form.SOFT); 1 -> P("${it + 1}", mid, -o, long, wide, Form.SOFT); 2 -> P("${it + 1}", -o, -mid, wide, long, Form.SOFT); else -> P("${it + 1}", -mid, o, long, wide, Form.SOFT) } } + listOfNotNull(if (under > 0) P("${n + 1}", 0.0, 0.0, under, form = Form.SOFT) else null), body, body, tall = tall)

    /** Pads that hold a header or wires, for something that does not stand on the board itself. */
    private fun leads(id: String, n: Int): Footprint = if (n == 2) row(id, 2, 5.08, 1.3, 2.6, 2.6, 10.16, 5.0, trust = Trust.LEADS, tall = 0.0) else row(id, n, 2.54, 1.0, 1.7, 1.7, n * 2.54, 2.54, trust = Trust.LEADS, tall = 0.0)
    /** Things with stiff pins have the same pins here as on the breadboard. An Arduino Uno or Mega lies over the board, or the board on it as a shield, so its place stays free for other parts. */
    private fun standing(def: PartDefinition, part: Part, pk: PackageMap): Footprint? { val s = shapeOf(def, part.copy(pkg = pk.id)); val names = pk.pads.keys.toList().let { k -> if (k.all { it.toIntOrNull() != null }) k.sortedBy { it.toInt() } else k }
        return when (val l = s.legs) {
            is Fixed -> { val at = l.pins.map { it.x * 2.54 to it.z * 2.54 }; if (at.size != names.size) null else make(pk.id, at.mapIndexed { i, (x, y) -> P(names[i], x, y, 1.7, form = if (i == 0) Form.RECT else Form.ROUND, hw = 1.0) }, s.size.x.toDouble(), s.size.z.toDouble(), s.centre.x.toDouble(), s.centre.z.toDouble(), trust = Trust.PINS, tall = s.size.y.toDouble()) }
            is Free -> if (pk.id !in SHIELDS) null else make(pk.id, l.posts.mapIndexed { i, p -> P(names[i], p.x.toDouble(), p.z.toDouble(), 1.7, form = if (i == 0) Form.RECT else Form.ROUND, hw = 1.0) }, s.size.x.toDouble(), s.size.z.toDouble(), tall = s.size.y.toDouble(), open = true)
            is Bent -> two(pk.id, l.span * 2.54, 1.0, 2.0, s.size.x.toDouble(), s.size.z.toDouble(), tall = s.size.y.toDouble(), trust = Trust.CHECK) } }
    private val SHIELDS = setOf("MODULE-UNO", "MODULE-MEGA")

    private fun num(id: String, prefix: String): Int? = if (id.startsWith(prefix)) id.removePrefix(prefix).takeWhile { it.isDigit() }.toIntOrNull()?.takeIf { it in 1..256 } else null
    /** The names that [named] understands besides those of the library, for the picker. */
    val more = listOf("0201", "0402", "0603", "0805", "1206", "1210", "2010", "2512", "SMA", "SMB", "SMC", "SOD-123", "SOD-323", "SOT-23", "SOT-23-5", "SOT-23-6", "SOT-223", "SOT-89", "DPAK", "D2PAK", "TO-263-5", "TO-92", "TO-126", "TO-220", "TO-247",
        "SOIC-8", "SOIC-14", "SOIC-16", "SOIC-18", "SOIC-20", "SOIC-24", "SOIC-28", "SSOP-16", "SSOP-20", "SSOP-24", "SSOP-28", "TSSOP-8", "TSSOP-14", "TSSOP-16", "TSSOP-20", "TSSOP-24", "TSSOP-28", "MSOP-8", "MSOP-10",
        "TQFP-32", "TQFP-44", "LQFP-32", "LQFP-48", "LQFP-64", "LQFP-100", "QFN-16", "QFN-20", "QFN-24", "QFN-32", "QFN-48", "DFN-8", "BGA-64", "BGA-100", "DIP-8", "DIP-14", "DIP-16", "DIP-18", "DIP-20", "DIP-28", "DIP-28N", "DIP-40")

    /** A footprint by name. [n] is how many pads the part has, where the name does not say. */
    fun named(id: String, n: Int = 0): Footprint? { if (id.startsWith(MADE)) return made(id); fun d(p: String) = num(id, p)
        d("DIP-")?.let { k -> when { id == "DIP-4-BRIDGE" -> return dual(id, 4, 5.08, 3.81, 1.6, 1.6, 8.5, 6.4, 0.8, 3.3); id == "DIP-8-OSC" -> return corners(id); id == "DIP-28N" -> return dip(id, 28, 7.62); id == "DIP-$k" && k in 4..64 && k % 2 == 0 -> return dip(id, k, if (k >= 24) 15.24 else 7.62) } }
        d("SW-DIP-")?.let { return dip(id, it, 7.62, 7.0) }
        (d("SOIC-") ?: d("SOP-"))?.let { k -> if (k % 2 == 0 && k in 6..32) return if (k <= 16) dual(id, k, 1.27, 2.475, 0.6, 1.95, k / 2 * 1.27 - 0.1, 3.9) else dual(id, k, 1.27, 4.65, 0.6, 2.05, k / 2 * 1.27 + 0.1, 7.5, tall = 2.65) }
        d("SSOP-")?.let { k -> if (k % 2 == 0) return dual(id, k, 0.65, 3.5, 0.4, 1.9, k / 2 * 0.65 + 0.7, 5.3, tall = 2.0) }
        d("TSSOP-")?.let { k -> if (k % 2 == 0) return dual(id, k, 0.65, 2.8625, 0.4, 1.475, k / 2 * 0.65 + 0.35, 4.4, tall = 1.2) }
        d("MSOP-")?.let { k -> if (k % 2 == 0) return dual(id, k, if (k == 8) 0.65 else 0.5, 2.1, if (k == 8) 0.4 else 0.35, 1.5, 3.0, 3.0, tall = 1.1) }
        (d("LQFP-") ?: d("TQFP-"))?.let { k -> QFP[k]?.let { (p, b) -> return quad(id, k, p, b / 2 + 0.6625, 1.5, if (p >= 0.8) 0.5 else 0.3, b, if (id[0] == 'T') 1.0 else 1.4) } }
        d("QFN-")?.let { k -> QFN[k]?.let { (b, ep) -> return quad(id, k, 0.5, b / 2 - 0.05, 0.825, 0.25, b, 0.9, ep) } }
        if (id == "DFN-8") return dual(id, 8, 0.65, 1.45, 0.3, 0.85, 3.0, 3.0, tall = 0.8, more = listOf(P("9", 0.0, 0.0, 2.15, 1.2, Form.SOFT)))
        d("BGA-")?.let { k -> val s = sqrt(k.toDouble()).roundToInt(); if (s * s == k && s <= 16) return make(id, List(k) { P("ABCDEFGHJKLMNPRT"[it / s].toString() + (it % s + 1), (it % s - (s - 1) / 2.0) * 0.8, (it / s - (s - 1) / 2.0) * 0.8, 0.5) }, s * 0.8 + 1, s * 0.8 + 1, tall = 1.2) }
        d("HEADER-")?.let { return row(id, it, 2.54, 1.0, 1.7, 1.7, it * 2.54, 2.54, tall = 8.5) }; d("SOCKET-")?.let { return row(id, it, 2.54, 1.0, 1.7, 1.7, it * 2.54, 2.54, tall = 8.5) }
        // What is no real part, such as a source, gets a terminal for wires.
        (d("SCREW-") ?: n.takeIf { id == "BLOCK" && it in 2..4 })?.let { return row(id, it, 5.08, 1.3, 2.6, 2.6, it * 5.08, 9.8, -0.3, 10.0) }
        d("JST-XH-")?.let { return row(id, it, 2.5, 0.95, 1.7, 1.95, (it - 1) * 2.5 + 4.9, 5.75, 0.525, 7.0) }; d("JST-PH-")?.let { return row(id, it, 2.0, 0.75, 1.2, 1.75, (it - 1) * 2.0 + 3.9, 4.5, 0.55, 6.0) }
        return when (id) {
            "0201" -> chip(id, 0.32, 0.46, 0.4, 0.6, 0.3, 0.3); "0402" -> chip(id, 0.51, 0.54, 0.64, 1.0, 0.5, 0.4); "0603" -> chip(id, 0.825, 0.8, 0.95, 1.6, 0.8, 0.5); "0805" -> chip(id, 0.9125, 1.025, 1.4, 2.0, 1.25, 0.6); "1206" -> chip(id, 1.4625, 1.125, 1.75, 3.2, 1.6, 0.6)
            "1210" -> chip(id, 1.4625, 1.125, 2.65, 3.2, 2.5, 1.2); "2010" -> chip(id, 2.3125, 1.225, 2.65, 5.0, 2.5, 0.6); "2512" -> chip(id, 2.9625, 1.225, 3.35, 6.3, 3.2, 0.6)
            "TANT-A" -> chip(id, 1.3525, 1.415, 1.4, 3.2, 1.6, 1.8); "TANT-B" -> chip(id, 1.54, 1.34, 2.4, 3.5, 2.8, 2.1); "TANT-C" -> chip(id, 2.47, 2.07, 2.4, 6.0, 3.2, 2.8); "TANT-D" -> chip(id, 3.12, 2.07, 2.6, 7.3, 4.3, 3.1)
            "CAN-6.3" -> chip(id, 2.7, 3.5, 1.6, 6.6, 6.6, 7.7); "SMD-L-6" -> chip(id, 2.75, 1.5, 2.4, 6.3, 6.3, 3.0); "SMD-L-12" -> chip(id, 4.95, 2.9, 5.4, 12.0, 12.0, 8.0)
            "SMA" -> chip(id, 2.0, 2.5, 1.8, 4.3, 2.6, 2.3); "SMB" -> chip(id, 2.15, 2.5, 2.3, 4.4, 3.6, 2.3); "SMC" -> chip(id, 3.4, 2.5, 3.3, 6.9, 5.9, 2.3); "SOD-123" -> chip(id, 1.65, 0.9, 1.2, 2.8, 1.8, 1.2); "SOD-323" -> chip(id, 1.05, 0.6, 0.45, 1.8, 1.3, 1.0)
            "AXIAL-10.16" -> two(id, 10.16, 0.8, 1.6, 6.3, 2.5); "AXIAL-7.62" -> two(id, 7.62, 0.8, 1.6, 3.6, 1.8, tall = 2.0)
            "DISC-2.54" -> two(id, 2.54, 0.8, 1.6, 5.0, 2.4, tall = 6.5); "DISC-5.08" -> two(id, 5.08, 0.8, 1.6, 6.0, 2.8, tall = 7.5); "DISC-3.4" -> two(id, 3.4, 0.8, 1.6, 5.1, 4.3, tall = 6.0); "DISC-7.5" -> two(id, 7.5, 1.0, 2.0, 9.0, 4.0, tall = 11.0); "DISC-10" -> two(id, 10.0, 1.0, 2.0, 11.0, 4.0, tall = 13.0)
            "RADIAL-2.5" -> two(id, 2.5, 0.8, 1.6, 6.3, 6.3, true, 11.0); "RADIAL-5.0" -> two(id, 5.0, 1.0, 2.0, 10.0, 10.0, true, 16.0)
            "BOX-5.08" -> two(id, 5.0, 0.8, 1.6, 7.2, 3.5, tall = 7.0); "BOX-10" -> two(id, 10.0, 1.0, 2.0, 13.0, 5.0, tall = 11.0); "BOX-15" -> two(id, 15.0, 1.2, 2.4, 18.0, 7.0, tall = 13.0); "BOX-22.5" -> two(id, 22.5, 1.2, 2.4, 26.5, 9.0, tall = 17.0)
            "TOROID-10" -> two(id, 5.08, 1.0, 2.0, 11.0, 5.0, tall = 12.0, trust = Trust.CHECK); "TOROID-20" -> two(id, 10.16, 1.2, 2.4, 22.0, 9.0, tall = 23.0, trust = Trust.CHECK); "TRIM-C" -> two(id, 5.0, 1.0, 2.0, 6.0, 6.0, true, 5.0, Trust.CHECK)
            "XTAL-3x8" -> two(id, 1.9, 0.5, 1.0, 3.2, 3.2, true, 8.5); "HC-49" -> two(id, 4.88, 0.8, 1.5, 11.0, 4.65, tall = 4.5)
            "DO-35", "DO-7" -> two(id, 7.62, 0.8, 1.6, 4.0, 2.0, tall = 2.2); "DO-41" -> two(id, 10.16, 1.1, 2.2, 5.2, 2.7); "DO-15" -> two(id, 12.7, 1.2, 2.4, 7.6, 3.6, tall = 4.0); "DO-201AD" -> two(id, 15.24, 1.6, 3.2, 9.5, 5.3, tall = 5.8)
            "LED-3MM" -> two(id, 2.54, 0.9, 1.8, 3.8, 3.8, true, 5.5); "LED-5MM" -> two(id, 2.54, 0.9, 1.8, 5.8, 5.8, true, 9.0); "LED-10MM" -> two(id, 2.54, 0.9, 1.8, 11.0, 11.0, true, 14.0)
            "LED-5MM-3" -> row(id, 3, 2.54, 0.9, 1.8, 1.8, 5.8, 5.8, tall = 9.0); "LED-5MM-4" -> row(id, 4, 2.54, 0.9, 1.8, 1.8, 5.8, 5.8, tall = 9.0)
            "PD-BPW34" -> two(id, 5.08, 0.8, 1.6, 5.4, 4.3); "REED-15" -> two(id, 17.78, 0.8, 1.6, 14.0, 2.8, tall = 3.5, trust = Trust.CHECK); "MIC-9.7" -> two(id, 2.54, 0.8, 1.6, 9.7, 9.7, true, 7.0); "BUZZER-12" -> two(id, 7.6, 1.0, 2.0, 12.0, 12.0, true, 9.5)
            "HOLDER-CR2032" -> two(id, 20.5, 1.5, 2.5, 24.0, 24.0, true, 7.0, Trust.CHECK); "TESTPOINT" -> row(id, 1, 2.54, 1.0, 2.0, 2.0, 2.5, 2.5, tall = 2.0); "JUMPER-2" -> row(id, 2, 2.54, 1.0, 1.7, 1.7, 5.08, 2.54, tall = 11.0)
            "FUSE-5x20" -> make(id, listOf(P("1", 0.0, 0.0, 2.2, form = Form.RECT, hw = 1.17), P("1", 0.0, 5.0, 2.2, form = Form.RECT, hw = 1.17), P("2", 17.8, 0.0, 2.2, hw = 1.17), P("2", 17.8, 5.0, 2.2, hw = 1.17)), 23.0, 9.0, 8.9, 2.5, tall = 11.0, trust = Trust.CHECK)
            "TO-92" -> row(id, 3, 2.54, 0.8, 1.5, 1.5, 5.0, 4.2, -0.4, 8.0); /* the lens stands out in front */ "TO-92-IR" -> row(id, 3, 2.54, 0.8, 1.5, 1.5, 6.0, 5.8, 0.9, 9.6); "TO-18" -> make(id, listOf(P("1", 0.0, 0.0, 1.2, form = Form.RECT, hw = 0.7), P("2", 1.27, 1.27, 1.2, hw = 0.7), P("3", 2.54, 0.0, 1.2, hw = 0.7)), 5.8, 5.8, 1.27, 0.0, true, tall = 6.0)
            "TO-126" -> row(id, 3, 2.28, 1.0, 1.7, 1.8, 8.0, 3.25, -0.4, 16.0); "TO-220" -> row(id, 3, 2.54, 1.1, 1.9, 2.0, 10.2, 4.5, -0.9, 19.0); "TO-247" -> row(id, 3, 5.45, 1.5, 2.5, 4.5, 15.9, 5.0, -0.5, 25.0)
            "TO-220-5", "PENTAWATT-5" -> zig(id, 5, 1.7, 3.7, 1.1, 1.8, 10.2, 4.5, -5.6, 21.0); "MULTIWATT-15" -> zig(id, 15, 1.27, 5.08, 1.0, 1.8, 20.0, 5.0, -7.5, 22.0)
            // Pins 1 and 2 stand upright in the middle; the metal case, held by two screws, is pin 3.
            "TO-3" -> make(id, listOf(P("1", 0.0, 0.0, 2.6, form = Form.RECT, hw = 1.3), P("2", 0.0, 10.92, 2.6, hw = 1.3), P("3", -13.3, 5.46, 6.35, hw = 4.0), P("3", 16.9, 5.46, 6.35, hw = 4.0)), 39.5, 26.0, 1.8, 5.46, tall = 9.0)
            "SOT-23" -> make(id, listOf(P("1", -0.95, 0.9375, 0.6, 1.475, Form.SOFT), P("2", 0.95, 0.9375, 0.6, 1.475, Form.SOFT), P("3", 0.0, -0.9375, 0.6, 1.475, Form.SOFT)), 2.9, 1.3, tall = 1.1)
            "SOT-23-5" -> make(id, listOf(-0.95 to 1, 0.0 to 1, 0.95 to 1, 0.95 to -1, -0.95 to -1).mapIndexed { i, (x, s) -> P("${i + 1}", x, s * 1.1375, 0.6, 1.325, Form.SOFT) }, 2.9, 1.6, tall = 1.2)
            "SOT-23-6" -> dual(id, 6, 0.95, 1.1375, 0.6, 1.325, 2.9, 1.6, tall = 1.2)
            "SOT-223" -> make(id, listOf(-2.3, 0.0, 2.3).mapIndexed { i, x -> P("${i + 1}", x, 3.15, 1.5, 2.0, Form.SOFT) } + P("2", 0.0, -3.15, 3.8, 2.0, Form.SOFT), 6.5, 3.5, tall = 1.7)
            "SOT-89" -> make(id, listOf(P("1", -1.5, 1.95, 0.9, 1.3, Form.SOFT), P("2", 0.0, 1.8625, 0.9, 1.475, Form.SOFT), P("3", 1.5, 1.95, 0.9, 1.3, Form.SOFT), P("2", 0.0, -0.3, 1.8, 3.0, Form.SOFT)), 4.5, 2.5, tall = 1.5)
            "DPAK" -> tab(id, listOf(-2.28, 2.28), 5.04, 1.2, 2.2, -1.26, 5.8, 6.4, 6.5, 6.1); "D2PAK" -> tab(id, listOf(-2.54, 2.54), 7.65, 1.1, 4.6, -1.5, 10.8, 9.4, 10.0, 9.2); "TO-263-5" -> tab(id, listOf(-3.4, -1.7, 0.0, 1.7, 3.4), 7.65, 1.1, 4.6, -1.5, 10.8, 9.4, 10.0, 9.2)
            "LED-5050" -> dual(id, 4, 3.3, 2.45, 0.9, 1.5, 5.0, 5.0, tall = 1.6); "SIP-9" -> row(id, 9, 2.54, 0.8, 1.6, 1.6, 22.9, 2.5, tall = 5.0)
            "BRIDGE-WOB" -> make(id, listOf(-1 to 1, 1 to 1, 1 to -1, -1 to -1).mapIndexed { i, (x, y) -> P("${i + 1}", x * 2.54, y * 2.54, 2.0, form = if (i == 0) Form.RECT else Form.ROUND, hw = 1.0) }, 9.5, 9.5, round = true, tall = 6.0)
            "KBP" -> row(id, 4, 3.81, 1.1, 2.2, 2.2, 14.5, 3.7, tall = 15.0); "GBJ" -> make(id, listOf(0.0, 10.0, 17.5, 25.0).mapIndexed { i, x -> P("${i + 1}", x, 0.0, 3.0, form = if (i == 0) Form.RECT else Form.ROUND, hw = 1.5) }, 30.0, 4.6, 12.5, 0.0, tall = 23.0, trust = Trust.CHECK)
            "SW-TOGGLE-2" -> row(id, 2, 4.7, 1.5, 2.6, 2.6, 13.0, 8.0, tall = 20.0, trust = Trust.CHECK)
            "TACT-6x6" -> make(id, listOf(P("1", 0.0, 0.0, 2.0, form = Form.RECT, hw = 1.1), P("2", 0.0, -6.5, 2.0, hw = 1.1), P("3", 4.5, -6.5, 2.0, hw = 1.1), P("4", 4.5, 0.0, 2.0, hw = 1.1)), 6.0, 6.0, 2.25, -3.25, tall = 5.0)
            // One end of the coil, the moving contact, the other end of the coil, normally open, normally closed.
            "RELAY-SRD", "RELAY-SRD-A" -> make(id, listOf(P("1", 1.95, -5.95, 2.5, form = Form.RECT, hw = 1.0), P("2", 0.0, 0.0, 3.0, hw = 1.3), P("3", 1.95, 6.05, 2.5, hw = 1.0), P("4", 14.15, 6.05, 3.0, hw = 1.3)) + listOfNotNull(if (id == "RELAY-SRD") P("5", 14.2, -6.0, 3.0, hw = 1.3) else null), 19.0, 15.5, 8.1, 0.0, tall = 16.0)
            "POT-9MM" -> row(id, 3, 2.5, 1.0, 1.8, 1.8, 9.7, 11.4, -5.3, 17.0, more = listOf(P("M", -4.4, -7.0, 3.0, 4.0, Form.RECT, 1.8, 2.1), P("M", 4.4, -7.0, 3.0, 4.0, Form.RECT, 1.8, 2.1)))
            "TRIM-3386" -> make(id, listOf(P("1", 0.0, 0.0, 1.44, form = Form.RECT, hw = 0.8), P("2", 2.54, 2.54, 1.44, hw = 0.8), P("3", 5.08, 0.0, 1.44, hw = 0.8)), 9.53, 9.53, 2.54, 0.0, tall = 5.0); "TRIM-3296" -> row(id, 3, 2.54, 0.8, 1.44, 1.44, 9.53, 4.83, tall = 10.0)
            "BARREL-JACK" -> make(id, listOf(P("1", 0.0, 0.0, 3.5, form = Form.RECT, hw = 3.0, hh = 1.0), P("2", 0.0, -6.0, 3.5, 3.0, Form.RECT, 3.0, 1.0), P("3", 4.7, -3.0, 3.5, form = Form.RECT, hw = 1.0, hh = 3.0)), 9.0, 14.4, 0.0, -6.5, tall = 11.0)
            "USB-A" -> make(id, listOf(0.0, 2.5, 4.5, 7.0).mapIndexed { i, x -> P("${i + 1}", x, 0.0, 1.6, form = if (i == 0) Form.RECT else Form.ROUND, hw = 0.92) } + listOf(-3.07, 10.07).map { P("S", it, 2.71, 3.0, hw = 2.3) }, 14.5, 14.0, 3.5, 5.0, tall = 7.0)
            "USB-MICRO" -> make(id, List(5) { P("${it + 1}", (it - 2) * 0.65, -1.4625, 0.4, 1.35, Form.SOFT) } + listOf(-1, 1).flatMap { s -> listOf(P("S", s * 3.5, 1.2375, 1.2, 1.9, hw = 0.6, hh = 1.3), P("S", s * 2.5, -1.4625, 1.45, hw = 0.85), P("S", s * 1.0, 1.2375, 1.5, 1.9, Form.SOFT)) }, 7.5, 5.0, 0.0, 1.0, tall = 2.6)
            // Each signal is there twice, so that the plug works both ways round. VBUS CC1 CC2 D+ D- GND.
            "USB-C" -> make(id, listOf(P("1", -2.4, 0.0, 0.6, 1.15, Form.SOFT), P("1", 2.4, 0.0, 0.6, 1.15, Form.SOFT), P("2", -1.25, 0.0, 0.3, 1.15, Form.SOFT), P("3", 1.75, 0.0, 0.3, 1.15, Form.SOFT), P("4", -0.25, 0.0, 0.3, 1.15, Form.SOFT), P("4", 0.75, 0.0, 0.3, 1.15, Form.SOFT), P("5", 0.25, 0.0, 0.3, 1.15, Form.SOFT), P("5", -0.75, 0.0, 0.3, 1.15, Form.SOFT),
                P("N", 1.25, 0.0, 0.3, 1.15, Form.SOFT), P("N", -1.75, 0.0, 0.3, 1.15, Form.SOFT), P("6", -3.2, 0.0, 0.6, 1.15, Form.SOFT), P("6", 3.2, 0.0, 0.6, 1.15, Form.SOFT)) + listOf(-4.32, 4.32).flatMap { x -> listOf(P("S", x, 0.575, 1.0, 2.1, hw = 0.6, hh = 1.7), P("S", x, 4.755, 1.0, 1.8, hw = 0.6, hh = 1.4)) } + listOf(-2.89, 2.89).map { P("", it, 1.075, 0.65, hw = 0.65) }, 8.94, 7.35, 0.0, 3.68, tall = 3.2)
            "AUDIO-3.5" -> make(id, listOf(P("1", 2.0, 2.4, 2.8, 1.8, hw = 2.0, hh = 1.0), P("2", 2.0, 7.9, 2.8, 1.8, hw = 2.0, hh = 1.0), P("3", 0.0, 0.0, 2.8, 1.8, hw = 2.0, hh = 1.0)), 6.0, 11.5, 0.0, 5.5, tall = 5.0, trust = Trust.CHECK)
            "BNC" -> make(id, listOf(P("1", 0.0, 0.0, 1.6, 2.5, hw = 0.89), P("2", -2.54, 0.0, 1.6, 2.5, hw = 0.89), P("2", -5.08, -5.08, 3.5, 7.0, hw = 2.01), P("2", 5.08, -5.08, 3.5, 7.0, hw = 2.01)), 14.5, 21.0, 0.0, -10.0, tall = 16.0, trust = Trust.CHECK)
            "DB9" -> make(id, List(9) { if (it < 5) P("${it + 1}", (it - 2) * 2.77, 0.0, 1.6, form = if (it == 0) Form.RECT else Form.ROUND, hw = 1.0) else P("${it + 1}", (it - 6.5) * 2.77, 2.84, 1.6, hw = 1.0) } + listOf(P("S", -12.5, 1.42, 4.0, hw = 3.2), P("S", 12.5, 1.42, 4.0, hw = 3.2)), 31.0, 19.0, 0.0, 9.5, tall = 12.5)
            "IDC-10" -> make(id, List(10) { P("${it + 1}", (it / 2 - 2) * 2.54, if (it % 2 == 0) 1.27 else -1.27, 1.7, form = if (it == 0) Form.RECT else Form.ROUND, hw = 1.0) }, 20.3, 9.1, tall = 9.0)
            "RELAY-DIP" -> make(id, listOf(0.0, 7.62, 12.7, 17.78).let { r -> r.map { it to 3.81 } + r.reversed().map { it to -3.81 } }.mapIndexed { i, (x, y) -> P("${i + 1}", x, y, 1.6, form = if (i == 0) Form.RECT else Form.ROUND, hw = 0.8) }, 20.5, 10.1, 8.89, 0.0, tall = 11.5)
            // Primary at the ends of one side, secondary at the ends of the other. Transformers differ a lot.
            "TRAFO-EI30", "TRAFO-EI30-CT", "TRAFO-EI14", "TRAFO-EE16", "TRAFO-PULSE" -> { val big = "EI30" in id; val a = if (big) 10.0 else 5.0; val b = if (big) 10.0 else 5.0; val side = if (id.endsWith("CT")) listOf(b, 0.0, -b) else listOf(b, -b)
                make(id, (listOf(-a to b, -a to -b) + side.map { a to it }.reversed()).mapIndexed { i, (x, y) -> P("${i + 1}", x, y, if (big) 3.0 else 2.0, form = if (i == 0) Form.RECT else Form.ROUND, hw = if (big) 1.3 else 1.0) }, if (big) 27.0 else 15.0, if (big) 32.0 else 15.0, tall = if (big) 24.0 else 12.0, trust = Trust.CHECK) }
            else -> null
        } }
    private val QFP = mapOf(32 to (0.8 to 7.0), 44 to (0.8 to 10.0), 48 to (0.5 to 7.0), 64 to (0.5 to 10.0), 100 to (0.5 to 14.0)); private val QFN = mapOf(16 to (3.0 to 1.75), 20 to (4.0 to 2.5), 24 to (4.0 to 2.65), 32 to (5.0 to 3.1), 48 to (7.0 to 5.15))
    /** An oscillator can: only the corners of a DIP-8 have pins. */ private fun corners(id: String) = make(id, listOf(-3.81 to 3.81, 3.81 to 3.81, 3.81 to -3.81, -3.81 to -3.81).mapIndexed { i, (x, y) -> P("${i + 1}", x, y, 1.6, form = if (i == 0) Form.RECT else Form.ROUND, hw = 0.8) }, 13.2, 13.2, tall = 5.0).let { f -> Footprint(id, f.pads, f.body, false, Trust.STANDARD, 5.0) }
    /** Pins that step back every second one, below a power package. */
    private fun zig(id: String, n: Int, pitch: Double, back: Double, hole: Double, pad: Double, w: Double, h: Double, y: Double, tall: Double) = make(id, List(n) { P("${it + 1}", (it - (n - 1) / 2.0) * pitch, if (it % 2 == 0) 0.0 else -back, pad, form = if (it == 0) Form.RECT else Form.ROUND, hw = hole) }, w, h, 0.0, y, tall = tall)
    /** Leads in front and a large metal tab behind, which is the middle pin. */
    private fun tab(id: String, x: List<Double>, at: Double, pw: Double, ph: Double, ty: Double, tw: Double, th: Double, w: Double, h: Double) = make(id, x.mapIndexed { i, v -> P(if (x.size == 2) "${i * 2 + 1}" else "${i + 1}", v, at, pw, ph, Form.SOFT) } + P(if (x.size == 2) "2" else "${x.size / 2 + 1}", 0.0, ty, tw, th, Form.SOFT), w, h, 0.0, ty, tall = if (w > 8) 4.4 else 2.3)

    // ---- Your own ----
    const val MADE = "own:"
    enum class Kind(val label: String) { TWO("Two pads"), ROW("One row"), DUAL("Two rows"), QUAD("Four sides"), GRID("Grid") }
    /** Measurements of a footprint made by hand, in millimetres. [across] is from the middle of one row of pads to the middle of the other. A [hole] of 0 makes surface pads. */
    class Own(val kind: Kind, val pins: Int, val pitch: Double, val across: Double, val padW: Double, val padH: Double, val hole: Double, val w: Double, val h: Double) {
        /** What is wrong with it, or null. */
        val fault: String? get() = when { pins !in 1..400 -> "Between 1 and 400 pins"; kind == Kind.TWO && pins != 2 -> "Two pads means 2 pins"; kind == Kind.DUAL && pins % 2 != 0 -> "Two rows need an even number of pins"; kind == Kind.QUAD && pins % 4 != 0 -> "Four sides need a multiple of 4"
            listOf(padW, padH, w, h).any { !(it in 0.1..200.0) } || !(pitch in 0.2..100.0) || !(across in 0.0..200.0) || !(hole in 0.0..10.0) -> "A measurement is outside what a board can have"; hole > 0 && hole + 0.2 > min(padW, padH) -> "The pad must be at least 0.2 mm wider than its hole"
            kind != Kind.TWO && pins > 1 && padW >= pitch -> "The pads would touch each other"; else -> null }
        val id get() = MADE + listOf(kind.name, pins, pitch, across, padW, padH, hole, w, h).joinToString("/") }
    fun own(id: String): Own? { val f = id.removePrefix(MADE).split('/'); if (f.size != 9) return null; val d = f.drop(2).map { it.toDoubleOrNull()?.takeIf { v -> v.isFinite() } ?: return null }; return Own(Kind.entries.firstOrNull { it.name == f[0] } ?: return null, f[1].toIntOrNull() ?: return null, d[0], d[1], d[2], d[3], d[4], d[5], d[6]).takeIf { it.fault == null } }
    /** A footprint exactly as it was drawn in another program, written into its name. */
    fun kept(pads: List<Pad>, body: Box) = KEPT + listOf(body.l, body.t, body.r, body.b).joinToString(",") + "/" + pads.joinToString(";") { p -> listOf(p.number.replace(Regex("[,;/]"), "_"), p.x, p.y, p.w, p.h, p.form.ordinal, p.hw, p.hh, if (p.far) 1 else 0).joinToString(",") }
    private const val KEPT = MADE + "pads/"; private val keptOnes = java.util.concurrent.ConcurrentHashMap<String, Footprint>()
    private fun read(id: String): Footprint? = keptOnes[id] ?: run { val f = id.removePrefix(KEPT).split('/'); if (f.size != 2) return null; val far = 500 * MM; fun n(s: String) = s.toLongOrNull()?.takeIf { it in -far..far }
        val b = f[0].split(',').map { n(it) ?: return null }; if (b.size != 4 || b[0] > b[2] || b[1] > b[3]) return null
        val pads = f[1].split(';').take(3000).map { t -> val w = t.split(','); if (w.size != 9) return null; val v = w.drop(1).map { n(it) ?: return null }; if (v[2] <= 0 || v[3] <= 0 || v[5] < 0 || v[6] < 0) return null; Pad(w[0], v[0], v[1], v[2], v[3], Form.entries.getOrNull(v[4].toInt()) ?: return null, v[5], v[6], v[7] == 1L) }
        Footprint(id, pads, Box(b[0], b[1], b[2], b[3]), false, Trust.CHECK, 3.0).also { if (keptOnes.size > 2000) keptOnes.clear(); keptOnes[id] = it } }
    private fun made(id: String): Footprint? { if (id.startsWith(KEPT)) return read(id); val o = own(id) ?: return null; val form = if (o.hole > 0) Form.ROUND else Form.SOFT
        return when (o.kind) {
            Kind.TWO -> make(id, listOf(P("1", -o.pitch / 2, 0.0, o.padW, o.padH, if (o.hole > 0) Form.RECT else form, o.hole), P("2", o.pitch / 2, 0.0, o.padW, o.padH, form, o.hole)), o.w, o.h, trust = Trust.CHECK)
            Kind.ROW -> if (o.hole > 0) row(id, o.pins, o.pitch, o.hole, o.padW, o.padH, o.w, o.h, trust = Trust.CHECK) else make(id, List(o.pins) { P("${it + 1}", (it - (o.pins - 1) / 2.0) * o.pitch, 0.0, o.padW, o.padH, form) }, o.w, o.h, trust = Trust.CHECK)
            Kind.DUAL -> dual(id, o.pins, o.pitch, o.across / 2, o.padW, o.padH, o.w, o.h, o.hole).let { Footprint(id, it.pads, it.body, false, Trust.CHECK, 3.0) }
            Kind.QUAD -> quad(id, o.pins, o.pitch, o.across / 2, o.padH, o.padW, o.w, 1.4).let { Footprint(id, it.pads, it.body, false, Trust.CHECK, 1.4) }
            Kind.GRID -> { val c = ceil(sqrt(o.pins.toDouble())).toInt(); make(id, List(o.pins) { P("${it + 1}", (it % c - (c - 1) / 2.0) * o.pitch, (it / c - (c - 1) / 2.0) * o.pitch, o.padW, o.padH, Form.ROUND, o.hole) }, o.w, o.h, trust = Trust.CHECK) } } }
}
