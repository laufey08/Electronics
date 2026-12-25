package bench.schematic

import bench.model.*
import kotlin.math.*

/** What a stroke or word means. Each output (screen, PNG, PDF, SVG) decides the colour. */
enum class Ink { WIRE, BUS, SYMBOL, FILL, PIN, REF, VALUE, NET, NOTE, JUNCTION, OPEN, SELECTED, LIT, READING, CURRENT, GRID }

/** Coordinates are grid units. */
interface Pen {
    fun line(pts: DoubleArray, ink: Ink, width: Double = 0.16, fill: Boolean = false)
    fun circle(x: Double, y: Double, r: Double, ink: Ink, width: Double = 0.16, fill: Boolean = false)
    fun arc(x: Double, y: Double, r: Double, start: Double, sweep: Double, ink: Ink, width: Double = 0.16)
    /** [anchor] is -1 for left, 0 for centre, 1 for right. [y] is the middle of the text. [over] draws a bar above it. */
    fun text(x: Double, y: Double, s: String, ink: Ink, size: Double = 1.1, anchor: Int = 0, over: Boolean = false)
}

class Box(val x0: Double, val y0: Double, val x1: Double, val y1: Double) {
    val w get() = x1 - x0; val h get() = y1 - y0; val cx get() = (x0 + x1) / 2; val cy get() = (y0 + y1) / 2
    fun grow(d: Double) = Box(x0 - d, y0 - d, x1 + d, y1 + d)
    operator fun contains(p: Pair<Double, Double>) = p.first in x0..x1 && p.second in y0..y1
    fun meets(o: Box) = x0 <= o.x1 && o.x0 <= x1 && y0 <= o.y1 && o.y0 <= y1
    fun holds(o: Box) = x0 <= o.x0 && o.x1 <= x1 && y0 <= o.y0 && o.y1 <= y1
    operator fun plus(o: Box) = Box(min(x0, o.x0), min(y0, o.y0), max(x1, o.x1), max(y1, o.y1))
}

/** Turns "1nCLR" into 1CLR with a bar: a leading small n marks an active-low pin. */
fun pinLabel(name: String): Pair<String, Boolean> = Regex("^(\\d?)n([A-Z].*)$").matchEntire(name)?.let { (it.groupValues[1] + it.groupValues[2]) to true } ?: (name to false)

class SchematicDrawing(private val lib: PartSource) {
    companion object { /** Radius of a knob in grid units. */ const val KNOB = 1.5; /** Instead of a switch position: the part runs, and [alive] draws what turns. */ const val MOVING = -2 }
    /** One drawing command. [only] is the switch position it belongs to, or -1 for always. [name] is what the simulation says about it: '@' is always there and lights up, '~' is only there while it runs, '%' turns with "turn" and '^' points where "angle" says. [key] is the setting that must be [only]. */
    private class Art(val kind: Char, val v: Any, val only: Int, val how: Char, val name: String, val key: String = "state")
    private val arts = java.util.concurrent.ConcurrentHashMap<String, Art>()
    /** Drawing commands, read once per symbol. */
    private fun read(u: SymbolUnit) = u.art.map { a -> arts.getOrPut(a) { val set = setting.find(a); val only = if (set != null) set.groupValues[2].toInt() else if (a[0].isDigit()) a[0].digitToInt() else -1; val how = a[0].takeIf { it in "@~%^" } ?: ' '; val name = if (how == ' ') "" else a.drop(1).substringBefore(' '); val t = if (set != null) a.substring(set.range.last + 1) else if (only >= 0) a.drop(1) else if (how != ' ') a.substringAfter(' ') else a
        Art(t[0], if (t[0] == 'T') t.split(' ', limit = 4).let { w -> Triple(w[1].toDouble(), w[2].toDouble(), w[3]) } else t.substring(2).trim().split(' ').map { it.toDouble() }.toDoubleArray(), only, how, name, set?.groupValues?.get(1) ?: "state") } }
    private val setting = Regex("^(\\w+)=(\\d+) ")

    /** Where a point of a symbol lands on the sheet. */ fun spot(p: Placement, x: Double, y: Double) = p.at(x, y)
    private fun Placement.at(x: Double, y: Double): Pair<Double, Double> { val u = if (mirror) -x else x; return when (rot.mod(4)) { 0 -> at.x + u to at.y + y; 1 -> at.x - y to at.y + u; 2 -> at.x - u to at.y - y; else -> at.x + y to at.y - u } }

    fun unit(p: Project, s: SchSymbol) = p.circuit.parts[s.part]?.let { lib.of(p.circuit, it) }?.units?.getOrNull(s.unit)

    fun box(p: Project, s: SchSymbol): Box {
        val u = unit(p, s) ?: return Box(s.place.at.x - 1.0, s.place.at.y - 1.0, s.place.at.x + 1.0, s.place.at.y + 1.0)
        val b = bounds(u); val (ax, ay) = s.place.at(b.x0, b.y0); val (bx, by) = s.place.at(b.x1, b.y1); return Box(min(ax, bx), min(ay, by), max(ax, bx), max(ay, by))
    }
    private val boundsOf = java.util.concurrent.ConcurrentHashMap<SymbolUnit, Box>()
    fun bounds(u: SymbolUnit): Box = boundsOf.getOrPut(u) {
        val xs = ArrayList<Double>(); val ys = ArrayList<Double>()
        u.pins.forEach { xs += it.x.toDouble(); ys += it.y.toDouble() }
        for (q in read(u)) if (q.v is DoubleArray && q.how != '~') { val v = q.v; when (q.kind) { 'L', 'P' -> for (i in v.indices) (if (i % 2 == 0) xs else ys) += v[i]; else -> { xs += v[0] - v[2]; xs += v[0] + v[2]; ys += v[1] - v[2]; ys += v[1] + v[2] } } }
        Box(xs.minOrNull() ?: -1.0, ys.minOrNull() ?: -1.0, xs.maxOrNull() ?: 1.0, ys.maxOrNull() ?: 1.0)
    }

    /** The part without its legs. */
    fun body(p: Project, s: SchSymbol): Box = unit(p, s)?.let { place(body(it), s.place) } ?: box(p, s)
    fun place(b: Box, at: Placement): Box { val (ax, ay) = at.at(b.x0, b.y0); val (bx, by) = at.at(b.x1, b.y1); return Box(min(ax, bx), min(ay, by), max(ax, bx), max(ay, by)) }
    private val bodyOf = java.util.concurrent.ConcurrentHashMap<SymbolUnit, Box>()
    fun body(u: SymbolUnit): Box = bodyOf.getOrPut(u) { val pins = u.pins.map { it.x.toDouble() to it.y.toDouble() }.toSet()
        val pts = read(u).filter { it.how != '~' }.flatMap { q -> (q.v as? DoubleArray)?.let { v -> if (q.kind == 'L' || q.kind == 'P') v.toList().chunked(2).map { it[0] to it[1] } else if (q.kind == 'A') (0..8).map { k -> val r = Math.toRadians(v[3] + v[4] * k / 8); v[0] + v[2] * cos(r) to v[1] + v[2] * sin(r) } else listOf(v[0] - v[2] to v[1] - v[2], v[0] + v[2] to v[1] + v[2]) }.orEmpty() }.filter { it !in pins }
        if (pts.isEmpty()) bounds(u) else Box(pts.minOf { it.first }, pts.minOf { it.second }, pts.maxOf { it.first }, pts.maxOf { it.second }) }

    fun symbol(u: SymbolUnit, at: Placement, pen: Pen, ink: Ink = Ink.SYMBOL, small: Boolean = false, state: Int = 0, /** Where its other settings stand, see [positions]. */ set: Map<String, Int> = emptyMap()) {
        for (r in read(u)) if ((r.only < 0 || r.only == if (r.key == "state") state else set[r.key] ?: 0) && r.how != '~' && (r.how != '%' && r.how != '^' || state != MOVING)) stroke(r, at, pen, ink, 0.16, small)
        if (!small) for (q in u.pins) if (q.name.isNotEmpty()) {
            val (s, bar) = pinLabel(q.name); val inner = if (q.x < 0) q.x + 2.4 else q.x - 2.4; val (x, y) = at.at(inner, q.y.toDouble())
            val (px, _) = at.at(q.x.toDouble(), q.y.toDouble()); pen.text(x, y, s, Ink.PIN, 0.95, if (at.rot.mod(2) == 1) 0 else if (px < x) -1 else 1, bar)
        }
    }
    /** Draws what the simulation moves or lights: [pen] gives a pen for a named piece and how bright it is, or null to leave it out. [turned] is an angle in radians for the pieces that turn. */
    fun alive(u: SymbolUnit, at: Placement, turned: Double, pen: (String) -> Pen?) { for (r in read(u)) if (r.how != ' ') { val p = pen(r.name) ?: continue; stroke(if (r.name == "turn" || r.name == "angle") r.turned(turned) else r, at, p, Ink.SELECTED, if (r.how == '@') 0.42 else 0.16, false) } }
    /** Where the picture of a display goes, before the symbol is turned. */
    fun screen(u: SymbolUnit): Box? = (read(u).firstOrNull { it.name == "screen" }?.v as? DoubleArray)?.let { Box(it[0], it[1], it[4], it[5]) }
    fun moves(u: SymbolUnit) = read(u).any { it.how == '%' || it.how == '^' }
    /** The setting and the choice that belong to a place on a part with several switches or keys, as on a keypad. */
    fun tapped(p: Project, s: SchSymbol, x: Double, y: Double): Pair<String, Int>? { val u = unit(p, s) ?: return null; val keys = p.circuit.parts[s.part]?.let { lib.of(p.circuit, it) }?.fields.orEmpty().filter { it.dial == "tap" }.map { it.key }
        return read(u).filter { it.key in keys && it.v is DoubleArray }.map { r -> val v = r.v as DoubleArray; val (a, b) = if (r.kind == 'L' || r.kind == 'P') v.filterIndexed { i, _ -> i % 2 == 0 }.let { (it.min() + it.max()) / 2 } to v.filterIndexed { i, _ -> i % 2 == 1 }.let { (it.min() + it.max()) / 2 } else v[0] to v[1]; val (px, py) = s.place.at(a, b); Triple(r.key, r.only, hypot(px - x, py - y)) }.minByOrNull { it.third }?.let { it.first to it.second } }
    private fun Art.turned(a: Double): Art { val p = v as? DoubleArray ?: return this; if (kind != 'L' && kind != 'P') return this; val c = cos(a); val s = sin(a); return Art(kind, DoubleArray(p.size) { i -> val x = p[i - i % 2]; val y = p[i - i % 2 + 1]; if (i % 2 == 0) x * c - y * s else x * s + y * c }, only, how, name, key) }
    private fun stroke(r: Art, at: Placement, pen: Pen, ink: Ink, width: Double, small: Boolean) { val v = r.v; when (r.kind) {
            'L', 'P' -> { val a = v as DoubleArray; val o = DoubleArray(a.size); for (i in a.indices step 2) { val (x, y) = at.at(a[i], a[i + 1]); o[i] = x; o[i + 1] = y }; pen.line(o, ink, width, r.kind == 'P') }
            'C' -> { val a = v as DoubleArray; val (x, y) = at.at(a[0], a[1]); pen.circle(x, y, a[2], ink, fill = a[2] < 0.2 || width > 0.3) }
            'A' -> { val a = v as DoubleArray; val (x, y) = at.at(a[0], a[1]); pen.arc(x, y, a[2], (if (at.mirror) 180 - a[3] else a[3]) + 90 * at.rot.mod(4), if (at.mirror) -a[4] else a[4], ink, width) }
            'T' -> if (!small) { @Suppress("UNCHECKED_CAST") val t = v as Triple<Double, Double, String>; val (x, y) = at.at(t.first, t.second); if (t.third.isNotBlank()) pen.text(x, y, t.third, ink, 1.0) }
        } }

    /** The text shown beside a part: its value as typed with a unit, or the type number. */
    fun valueText(p: Project, part: Part): String {
        part.model?.let { return it.name }
        val d = lib.of(p.circuit, part) ?: return "?"
        val f = d.fields.firstOrNull { it.key == "value" }
        val v = f?.let { part.values["value"] ?: it.default }
        return when { f?.unit == "text" && v != null && Units.parse(v) != null && d.units[0].pins.size == 2 && part.definition.v in setOf("vsource", "isource") -> spaced(v, if (part.definition.v == "vsource") "V" else "A")
            d.units[0].pins.any { it.name.isNotEmpty() } && v == null -> ""; v == null || f == null -> d.name; f.unit == "text" -> v.replace(Regex("\\s+"), " ").let { if (it.length > 26) it.take(24) + "…" else it }
            v.startsWith("{") || f.unit in setOf("", "V/V", "A/A") || v.isEmpty() || !v.last().isLetter() && v.any { it.isLetter() } -> v // "4k7" already says it all
            else -> spaced(v, f.unit) }
    }
    /** "47k" with "Ω" becomes "47 kΩ". */
    private fun spaced(v: String, unit: String): String { val n = v.trim().trimEnd { it.isLetter() || it == 'µ' }; val p = v.trim().substring(n.length); return "$n " + (if (p == "u") "µ" else if (p.lowercase() == "meg") "M" else p) + if (p.endsWith(unit)) "" else unit }

    fun extents(p: Project, sheet: SheetId): Box? {
        val s = p.schematic
        val l = s.symbols.filter { it.sheet == sheet }.map { box(p, it) } + s.wires.filter { it.sheet == sheet }.map { box(it.a, it.b) } + s.labels.filter { it.sheet == sheet }.map { box(it.at, it.at).grow(1.5) } +
            s.directives.filter { it.sheet == sheet }.map { noteBox(it) } + s.buses.filter { it.sheet == sheet }.map { box(it.a, it.b) }
        return l.reduceOrNull(Box::plus)
    }
    fun noteBox(d: Directive): Box { val l = d.text.lines(); return Box(d.at.x.toDouble(), d.at.y - 0.8, d.at.x + max(3.0, l.maxOf { it.length } * 0.62), d.at.y - 0.8 + l.size * 1.5) }
    fun labelBox(l: Label): Box { val w = max(1.5, l.name.length * 0.66 + 0.8); return when (l.kind) {
        LabelKind.GROUND, LabelKind.POWER -> { val up = (l.kind == LabelKind.POWER) != (l.rot.mod(4) == 2); Box(l.at.x - 1.2, l.at.y - (if (up) 2.6 else 0.3), l.at.x + 1.2, l.at.y + (if (up) 0.3 else 2.0)) }
        else -> if (l.rot.mod(4) == 2) Box(l.at.x - w, l.at.y - 1.5, l.at.x + 0.3, l.at.y + 0.5) else Box(l.at.x - 0.3, l.at.y - 1.5, l.at.x + w, l.at.y + 0.5) } }
    private fun box(a: Pt, b: Pt) = Box(min(a.x, b.x).toDouble(), min(a.y, b.y).toDouble(), max(a.x, b.x).toDouble(), max(a.y, b.y).toDouble())

    /** Places where three or more things meet, drawn as a dot because crossing wires alone do not connect. */
    fun junctions(p: Project, sheet: SheetId): List<Pt> {
        val count = HashMap<Pt, Int>(); val ws = p.schematic.wires.filter { it.sheet == sheet }
        ws.forEach { count.merge(it.a, 1, Int::plus); count.merge(it.b, 1, Int::plus) }
        pinPositions(p.circuit, p.schematic, lib, sheet).forEach { (_, q) -> count.merge(q, 1, Int::plus) }
        return count.keys.filter { q -> count.getValue(q) + (if (ws.any { q != it.a && q != it.b && it.contains(q) }) 2 else 0) >= 3 }
    }

    /**
     * Draws a sheet. [view] skips what is off screen. [detail] 0 leaves out all text and pin names, for thumbnails and far zoom.
     * [readings] are voltages or currents to print beside a net or part.
     */
    fun draw(p: Project, sheet: SheetId, pen: Pen, view: Box? = null, selected: Set<Item> = emptySet(), lit: Set<String> = emptySet(), detail: Int = 2, junctions: List<Pt> = junctions(p, sheet), skip: Set<Item> = emptySet(), controls: Boolean = false, /** Where the simulation has put switches, or [MOVING]. */ states: Map<PartId, Int> = emptyMap()) {
        val s = p.schematic; val knobs = if (controls && detail > 0) knobs(p, sheet).groupBy { it.part.id } else emptyMap()
        fun seen(b: Box) = view == null || view.meets(b)
        fun ink(i: Item, normal: Ink) = if (i in selected) Ink.SELECTED else normal
        for (b in s.buses) if (b.sheet == sheet && Item.B(b.id) !in skip && seen(box(b.a, b.b))) pen.line(doubleArrayOf(b.a.x.toDouble(), b.a.y.toDouble(), b.b.x.toDouble(), b.b.y.toDouble()), ink(Item.B(b.id), Ink.BUS), 0.42)
        for (w in s.wires) if (w.sheet == sheet && Item.W(w.id) !in skip && seen(box(w.a, w.b))) pen.line(doubleArrayOf(w.a.x.toDouble(), w.a.y.toDouble(), w.b.x.toDouble(), w.b.y.toDouble()), if (Item.W(w.id) in selected) Ink.SELECTED else if (w.id in lit) Ink.LIT else Ink.WIRE, if (w.id in lit) 0.28 else 0.18)
        if (detail > 0) for (j in junctions) if (view == null || (j.x.toDouble() to j.y.toDouble()) in view) pen.circle(j.x.toDouble(), j.y.toDouble(), 0.28, Ink.JUNCTION, fill = true)
        for (y in s.symbols) {
            val item = Item.Sym(y.part, y.unit); if (y.sheet != sheet || item in skip) continue
            val part = p.circuit.parts[y.part] ?: continue; val b = box(p, y); if (!seen(b.grow(8.0))) continue
            val u = unit(p, y)
            if (u == null) { pen.line(doubleArrayOf(b.x0, b.y0, b.x1, b.y0, b.x1, b.y1, b.x0, b.y1, b.x0, b.y0), Ink.OPEN); pen.text(b.cx, b.y0 - 1, "${part.refDes}?", Ink.OPEN); continue }
            symbol(u, y.place, pen, ink(item, Ink.SYMBOL), detail == 0, states[y.part] ?: leverOf(lib.of(p.circuit, part), part)?.at(part) ?: 0, positions(lib.of(p.circuit, part), part))
            val ks = if (y.unit == 0) knobs[y.part].orEmpty() else emptyList(); for (k in ks) knob(k, pen, detail)
            if (detail < 2) continue
            // Words keep clear of the knob.
            val e = ks.fold(b) { q, k -> q + Box(k.x - KNOB, k.y - KNOB, k.x + KNOB + (k.name?.let { (it + k.dial.label(k.value)).length * 0.6 + 1 } ?: 0.0), k.y + KNOB) }
            val named = u.pins.any { it.name.isNotEmpty() }; val units = lib.of(p.circuit, part)!!.units.size
            val ref = part.refDes + if (units > 1 && u.name.isNotEmpty() && u.name != "Power") u.name.take(2) else if (u.name == "Power") " power" else ""
            val value = if (y.unit == 0) valueText(p, part) else ""
            if (named) { pen.text(b.x0 + 2, b.y0 - 1 - if (y.place.rot.mod(2) == 0) 1.3 else 0.0, ref, ink(item, Ink.REF), 1.1, -1); if (value.isNotEmpty()) pen.text(b.cx, b.y1 + 1, value, Ink.VALUE, 1.0) }
            else if (b.h >= b.w || u.pins.size > 2) {
                val side = u.pins.any { q -> val (x, _) = y.place.at(q.x.toDouble(), q.y.toDouble()); x >= b.x1 - 0.01 && x > y.place.at.x + 2 }
                val pinOnTop = u.pins.map { q -> y.place.at(q.x.toDouble(), q.y.toDouble()) }.firstOrNull { (x, y1) -> y1 <= b.y0 + 0.01 && abs(x - b.cx) <= 1.5 }?.first
                if (side && pinOnTop != null) { pen.text(pinOnTop + 0.9, b.y0 + 0.1, ref, ink(item, Ink.REF), 1.1, -1); pen.text(pinOnTop + 0.9, b.y0 + 1.3, value, Ink.VALUE, 1.0, -1) }
                else if (side) { pen.text(b.cx, e.y0 - 2.2, ref, ink(item, Ink.REF), 1.1); pen.text(b.cx, e.y0 - 0.95, value, Ink.VALUE, 1.0) }
                else { pen.text(e.x1 + 0.5, b.cy - 0.7, ref, ink(item, Ink.REF), 1.1, -1); pen.text(e.x1 + 0.5, b.cy + 0.7, value, Ink.VALUE, 1.0, -1) } }
            else { pen.text(b.cx, e.y0 - 2.2, ref, ink(item, Ink.REF), 1.1); pen.text(b.cx, e.y0 - 0.95, value, Ink.VALUE, 1.0) }
        }
        for (l in s.labels) if (l.sheet == sheet && Item.L(l.id) !in skip && seen(labelBox(l).grow(2.0))) label(l, pen, if (Item.L(l.id) in selected) Ink.SELECTED else Ink.NET, detail)
        if (detail > 0) for (d in s.directives) if (d.sheet == sheet && Item.D(d.id) !in skip && seen(noteBox(d))) d.text.lines().forEachIndexed { i, t -> pen.text(d.at.x.toDouble(), d.at.y + i * 1.5, t, if (Item.D(d.id) in selected) Ink.SELECTED else Ink.NOTE, 1.1, -1) }
    }

    /** The knobs on a sheet. A single one stands beside its part, away from the middle pin; several, or one on a part with pins there, make a list with words on a side without pins. */
    fun knobs(p: Project, sheet: SheetId): List<Knob> = p.schematic.symbols.filter { it.sheet == sheet && it.unit == 0 }.flatMap { y ->
        val part = p.circuit.parts[y.part] ?: return@flatMap emptyList(); val d = lib.of(p.circuit, part) ?: return@flatMap emptyList(); val dials = dialsOf(d, part); if (dials.isEmpty()) return@flatMap emptyList(); val u = d.units[0]; val own = bounds(u)
        fun field(q: Dial) = d.fields.first { it.key == q.key }
            fun value(q: Dial) = part.values[q.key] ?: field(q).default
        if (dials.size == 1 && u.pins.none { it.x <= own.x0 }) { val (x, yy) = y.place.at(own.x0 - KNOB - 0.6, 0.0); return@flatMap listOf(Knob(part, dials[0], x, yy, value(dials[0]))) }
        val b = box(p, y); val pins = u.pins.map { y.place.at(it.x.toDouble(), it.y.toDouble()) }; val row = 2 * KNOB + 0.5; val tall = row * (dials.size - 1)
        val (x, yy) = when { pins.none { it.second >= b.y1 } -> b.x0 + KNOB to b.y1 + KNOB + if (valueText(p, part).isEmpty()) 0.8 else 2.2; pins.none { it.first >= b.x1 } -> b.x1 + KNOB + 0.8 to b.cy - tall / 2; else -> b.x0 + 1 to b.y1 - 1 }
        dials.mapIndexed { i, q -> Knob(part, q, x, yy + i * row, value(q), if (dials.size > 1) field(q).label else "") } }
    fun knobAt(p: Project, sheet: SheetId, x: Double, y: Double, reach: Double): Knob? = knobs(p, sheet).minByOrNull { hypot(it.x - x, it.y - y) }?.takeIf { hypot(it.x - x, it.y - y) <= max(KNOB, reach) }

    /** A ring that fills as it is turned, from lower left round to lower right like a real knob. */
    private fun knob(k: Knob, pen: Pen, detail: Int) { val a = Math.toRadians(135 + 270 * k.turn)
        pen.arc(k.x, k.y, KNOB, 135.0, 270.0, Ink.GRID, 0.3); if (k.turn > 0) pen.arc(k.x, k.y, KNOB, 135.0, 270 * k.turn, Ink.LIT, 0.3)
        pen.circle(k.x, k.y, KNOB * 0.62, Ink.LIT, 0.16); pen.line(doubleArrayOf(k.x + cos(a) * 0.25, k.y + sin(a) * 0.25, k.x + cos(a) * KNOB * 0.62, k.y + sin(a) * KNOB * 0.62), Ink.LIT, 0.3)
        val say = k.dial.label(k.value); if (detail > 1) { if (k.name == null) pen.text(k.x, k.y + KNOB + 0.5, say, Ink.LIT, 0.95) else pen.text(k.x + KNOB + 0.5, k.y, "${k.name} $say".trim(), Ink.LIT, 0.95, -1) } }

    fun label(l: Label, pen: Pen, ink: Ink, detail: Int = 2) {
        val x = l.at.x.toDouble(); val y = l.at.y.toDouble(); val flip = if (l.rot.mod(4) == 2) -1 else 1
        when (l.kind) {
            LabelKind.GROUND -> { pen.line(doubleArrayOf(x, y, x, y + flip), ink); pen.line(doubleArrayOf(x - 1, y + flip, x + 1, y + flip), ink, 0.2); pen.line(doubleArrayOf(x - 0.6, y + 1.4 * flip, x + 0.6, y + 1.4 * flip), ink, 0.2); pen.line(doubleArrayOf(x - 0.2, y + 1.8 * flip, x + 0.2, y + 1.8 * flip), ink, 0.2) }
            LabelKind.POWER -> { pen.line(doubleArrayOf(x, y, x, y - 1.1 * flip), ink); pen.line(doubleArrayOf(x - 0.9, y - 1.1 * flip, x + 0.9, y - 1.1 * flip), ink, 0.24); if (detail > 0) pen.text(x, y - 2 * flip, l.name, ink, 1.05) }
            LabelKind.PORT -> { val w = max(1.5, l.name.length * 0.66 + 0.6); pen.line(doubleArrayOf(x, y, x + 0.7 * flip, y - 0.8, x + (0.7 + w) * flip, y - 0.8, x + (0.7 + w) * flip, y + 0.8, x + 0.7 * flip, y + 0.8, x, y), ink); if (detail > 0) pen.text(x + (0.7 + w / 2) * flip, y, l.name, ink, 1.0) }
            LabelKind.NET, LabelKind.BUS -> { pen.circle(x, y, 0.16, ink, fill = true); if (detail > 0) pen.text(x + 0.2 * flip, y - 0.85, l.name, ink, 1.05, -flip) }
        }
    }

    // ---- Finding things under a finger ----

    fun wireDistance(w: Wire, x: Double, y: Double) = segment(w.a, w.b, x, y)
    private fun segment(a: Pt, b: Pt, x: Double, y: Double): Double { val dx = (b.x - a.x).toDouble(); val dy = (b.y - a.y).toDouble(); val l = dx * dx + dy * dy; val t = if (l == 0.0) 0.0 else (((x - a.x) * dx + (y - a.y) * dy) / l).coerceIn(0.0, 1.0); return hypot(x - a.x - t * dx, y - a.y - t * dy) }

    /** The item at a point. [reach] is how far off the finger may be, in grid units. Small things win over large ones. */
    fun hit(p: Project, sheet: SheetId, x: Double, y: Double, reach: Double): Item? {
        val s = p.schematic; val at = x to y
        s.labels.filter { it.sheet == sheet && at in labelBox(it).grow(reach * 0.3) }.minByOrNull { hypot(it.at.x - x, it.at.y - y) }?.let { return Item.L(it.id) }
        s.symbols.filter { it.sheet == sheet && at in box(p, it) }.minByOrNull { box(p, it).let { b -> b.w * b.h } }?.let { q -> val b = box(p, q); if (b.w * b.h < 200 || at in b.grow(-0.5)) return Item.Sym(q.part, q.unit) }
        s.wires.filter { it.sheet == sheet }.minByOrNull { wireDistance(it, x, y) }?.takeIf { wireDistance(it, x, y) <= reach }?.let { return Item.W(it.id) }
        s.symbols.filter { it.sheet == sheet && at in box(p, it).grow(reach) }.minByOrNull { box(p, it).let { b -> hypot(b.cx - x, b.cy - y) } }?.let { return Item.Sym(it.part, it.unit) }
        s.directives.firstOrNull { it.sheet == sheet && at in noteBox(it).grow(reach * 0.3) }?.let { return Item.D(it.id) }
        s.buses.firstOrNull { it.sheet == sheet && segment(it.a, it.b, x, y) <= reach }?.let { return Item.B(it.id) }
        return null
    }

    /** Everything completely inside a drawn rectangle. */
    fun inside(p: Project, sheet: SheetId, r: Box): Set<Item> = with(p.schematic) {
        symbols.filter { it.sheet == sheet && r.holds(box(p, it)) }.map { Item.Sym(it.part, it.unit) } + wires.filter { it.sheet == sheet && r.holds(box(it.a, it.b)) }.map { Item.W(it.id) } +
            labels.filter { it.sheet == sheet && (it.at.x.toDouble() to it.at.y.toDouble()) in r }.map { Item.L(it.id) } + directives.filter { it.sheet == sheet && r.holds(noteBox(it)) }.map { Item.D(it.id) } + buses.filter { it.sheet == sheet && r.holds(box(it.a, it.b)) }.map { Item.B(it.id) } }.toSet()

    /** The net at any point of the drawing, also in the middle of a wire. */
    fun netAt(p: Project, sheet: SheetId, at: Pt): Net? { val (nets, where) = netMap(p.circuit, p.schematic, lib); val w = where[sheet] ?: return null
        return nets[w[at] ?: p.schematic.wires.firstOrNull { it.sheet == sheet && it.contains(at) }?.let { w[it.a] }] }
    fun wireNets(p: Project, sheet: SheetId): Map<String, NetId> { val w = netMap(p.circuit, p.schematic, lib).second[sheet].orEmpty(); return p.schematic.wires.filter { it.sheet == sheet }.associate { it.id to w.getValue(it.a) } }
}

/** Writes the drawing as an SVG file. */
class SvgPen(private val colours: Map<Ink, String>, private val scale: Double = 10.0) : Pen {
    private val out = StringBuilder()
    private fun n(v: Double) = "%.2f".format(java.util.Locale.ROOT, v * scale).trimEnd('0').trimEnd('.')
    private fun c(i: Ink) = colours[i] ?: "#222222"
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    override fun line(pts: DoubleArray, ink: Ink, width: Double, fill: Boolean) { out.append("<poly${if (fill) "gon" else "line"} points=\"${(pts.indices step 2).joinToString(" ") { n(pts[it]) + "," + n(pts[it + 1]) }}\" ${if (fill) "fill=\"${c(ink)}\"" else "fill=\"none\" stroke=\"${c(ink)}\" stroke-width=\"${n(width)}\""}/>\n") }
    override fun circle(x: Double, y: Double, r: Double, ink: Ink, width: Double, fill: Boolean) { out.append("<circle cx=\"${n(x)}\" cy=\"${n(y)}\" r=\"${n(r)}\" ${if (fill) "fill=\"${c(ink)}\"" else "fill=\"none\" stroke=\"${c(ink)}\" stroke-width=\"${n(width)}\""}/>\n") }
    override fun arc(x: Double, y: Double, r: Double, start: Double, sweep: Double, ink: Ink, width: Double) { val a = Math.toRadians(start); val b = Math.toRadians(start + sweep)
        out.append("<path d=\"M${n(x + r * cos(a))} ${n(y + r * sin(a))}A${n(r)} ${n(r)} 0 ${if (abs(sweep) > 180) 1 else 0} ${if (sweep > 0) 1 else 0} ${n(x + r * cos(b))} ${n(y + r * sin(b))}\" fill=\"none\" stroke=\"${c(ink)}\" stroke-width=\"${n(width)}\"/>\n") }
    override fun text(x: Double, y: Double, s: String, ink: Ink, size: Double, anchor: Int, over: Boolean) { out.append("<text x=\"${n(x)}\" y=\"${n(y + size * 0.35)}\" font-size=\"${n(size)}\" fill=\"${c(ink)}\" text-anchor=\"${listOf("start", "middle", "end")[anchor + 1]}\"${if (over) " text-decoration=\"overline\"" else ""}>${esc(s)}</text>\n") }
    fun document(b: Box, background: String?) = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"${n(b.x0)} ${n(b.y0)} ${n(b.w)} ${n(b.h)}\" width=\"${n(b.w)}\" height=\"${n(b.h)}\" font-family=\"Inter, sans-serif\" stroke-linecap=\"round\" stroke-linejoin=\"round\">\n" +
        (background?.let { "<rect x=\"${n(b.x0)}\" y=\"${n(b.y0)}\" width=\"100%\" height=\"100%\" fill=\"$it\"/>\n" } ?: "") + out + "</svg>\n"
}
