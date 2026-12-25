package bench.schematic

import bench.model.*
import java.util.*
import kotlin.math.*

/** Writes schematics that KiCad 7 and later open. The symbols are inside the file, so no library is needed. */
class KiCadOut(private val lib: PartSource, project: Project) {
    private val p = project.withNets(lib); private val nets: Map<NetId, Net>; private val where: Map<SheetId, Map<Pt, NetId>>
    init { netMap(p.circuit, p.schematic, lib).let { nets = it.first; where = it.second } }
    /** A name that is safe as a file name and inside KiCad. */ val name = project.name.replace(Regex("[^A-Za-z0-9_-]+"), "_").trim('_').take(40).ifEmpty { "project" }
    private val root = id("root"); private val used = p.circuit.parts.values.mapTo(HashSet()) { it.refDes }
    fun id(key: String) = UUID.nameUUIDFromBytes("${p.id}/$key".toByteArray()).toString()

    /** The files by name; the first one is the main sheet. Each sheet of BENCH is a file of its own. */
    fun files(): Map<String, String> { val out = LinkedHashMap<String, String>(); val places = LinkedHashMap<SheetId, ArrayList<String>>(); val refs = HashMap<Pair<String, PartId>, String>()
        // A sheet that is used twice has two paths, and its parts have two names.
        fun walk(sheet: SheetId, path: String, depth: Int) { require(depth < 20 && refs.size < 20_000) { "The sheets of this project are nested too deeply for KiCad" }; val l = places.getOrPut(sheet) { ArrayList() }; val first = l.isEmpty(); l += path
            for (q in p.circuit.parts.values.filter { it.sheet == sheet }) { val inner = inner(q); if (inner != null) walk(inner, "$path/${id(q.id.v)}", depth + 1) else refs[path to q.id] = if (first) tidy(q.refDes) else { val letters = q.refDes.trimEnd { it.isDigit() }.ifEmpty { "X" }; generateSequence(1) { it + 1 }.map { "$letters$it" }.first { used.add(it) } } } }
        walk(Sheet.ROOT, "/$root", 0); for ((sheet, paths) in places) out[file(sheet)] = one(sheet, paths, refs); return out }
    private fun tidy(ref: String) = if (ref.lastOrNull()?.isDigit() == true) ref else "${ref}1".takeIf { used.add(it) } ?: ref
    private fun file(s: SheetId) = (if (s == Sheet.ROOT) name else name + "-" + s.v.replace(Regex("[^A-Za-z0-9_-]+"), "_")) + ".kicad_sch"
    private fun inner(q: Part) = q.definition.v.takeIf { it.startsWith(Sheet.PREFIX) }?.let { SheetId(it.removePrefix(Sheet.PREFIX)) }

    /** What KiCad will call a net of the main sheet. */
    fun netName(net: NetId): String { val n = nets[net] ?: return ""; if (n.name == GROUND) return "GND"; val here = p.schematic.labels.filter { it.sheet == Sheet.ROOT && it.kind != LabelKind.BUS && where[Sheet.ROOT]?.get(it.at) == net }
        here.firstOrNull { it.kind == LabelKind.POWER }?.let { return said(it.name) }; here.minByOrNull { it.name }?.let { return "/" + said(it.name) }
        val pin = n.pins.minByOrNull { p.circuit.parts.getValue(it.part).refDes + it.terminal.v } ?: return ""; val q = p.circuit.parts.getValue(pin.part); val d = lib.of(p.circuit, q); return "Net-(${tidy(q.refDes)}-Pad${d?.let { numbers(it, q).entries.firstOrNull { e -> e.value == pin.terminal }?.key } ?: pin.terminal.v})" }
    /** Capitals make a difference in KiCad but not here, so every name is written the way it appears first. */
    private val spelled = HashMap<String, String>().also { m -> p.schematic.labels.forEach { m.putIfAbsent(it.name.lowercase(), it.name) } }
    private fun said(s: String) = if (isGround(s)) "GND" else (spelled[s.lowercase()] ?: s).replace(Regex("[{}\\s]"), "_").ifEmpty { "_" }

    private var box = Box4(0, 0); private class Box4(val dx: Int, val dy: Int)
    private fun n(v: Double) = String.format(Locale.ROOT, "%.4f", v).trimEnd('0').trimEnd('.').let { if (it == "-0") "0" else it }
    private fun xy(q: Pt) = "${n((q.x + box.dx) * G)} ${n((q.y + box.dy) * G)}"

    private fun one(sheet: SheetId, paths: List<String>, refs: Map<Pair<String, PartId>, String>): String { val s = p.schematic; val b = StringBuilder(); val symbols = s.symbols.filter { it.sheet == sheet }; val wires = s.wires.filter { it.sheet == sheet }; val labels = s.labels.filter { it.sheet == sheet }; val buses = s.buses.filter { it.sheet == sheet }; val texts = s.directives.filter { it.sheet == sheet }
        val pins = pinPositions(p.circuit, s, lib, sheet); val points = wires.flatMap { listOf(it.a, it.b) } + labels.map { it.at } + pins.map { it.second } + symbols.map { it.place.at } + buses.flatMap { listOf(it.a, it.b) } + texts.map { it.at }
        val x0 = points.minOfOrNull { it.x } ?: 0; val y0 = points.minOfOrNull { it.y } ?: 0; box = Box4(16 - x0, 16 - y0); val w = ((points.maxOfOrNull { it.x } ?: 0) - x0 + 32) * G; val h = ((points.maxOfOrNull { it.y } ?: 0) - y0 + 48) * G
        val page = listOf("A4" to (297 to 210), "A3" to (420 to 297), "A2" to (594 to 420), "A1" to (841 to 594), "A0" to (1189 to 841)).firstOrNull { (_, d) -> w <= d.first && h <= d.second }; val paper = page?.let { "\"${it.first}\"" } ?: "\"User\" ${n(ceil(w))} ${n(ceil(h))}"
        page?.let { (_, d) -> box = Box4(box.dx + ((d.first - w) / 2 / G).toInt(), box.dy + ((d.second - h) / 3 / G).toInt()) }
        b.append("(kicad_sch (version 20230121) (generator bench)\n  (uuid ${if (sheet == Sheet.ROOT) root else id("file/${sheet.v}")})\n  (paper $paper)\n  (title_block (title ${Sexp.quote(p.name)}))\n  (lib_symbols\n")
        val parts = symbols.mapNotNull { y -> p.circuit.parts[y.part]?.takeIf { inner(it) == null } }.distinct(); for (l in parts.mapNotNull { q -> lib.of(p.circuit, q)?.let { symbolName(it, q) to (it to q) } }.distinctBy { it.first }) b.append(symbol("BENCH:" + l.first, l.second.first, l.second.second))
        val power = labels.filter { it.kind != LabelKind.BUS && (isGround(it.name) || it.kind == LabelKind.GROUND || it.kind == LabelKind.POWER && sheet == Sheet.ROOT) }; for (v in power.map { if (it.kind == LabelKind.GROUND) "GND" else said(it.name) }.distinct()) b.append(supply(v)); b.append("  )\n")

        // Here a wire that ends on another wire is joined to it. KiCad wants a dot there, and the wire cut in two.
        val ends = HashMap<Pt, Int>(); val touch = wires.flatMapTo(HashSet()) { listOf(it.a, it.b) }; labels.forEach { touch += it.at }; pins.forEach { touch += it.second; ends.merge(it.second, 1, Int::plus) }; val pieces = LinkedHashSet<Pair<Pt, Pt>>()
        for (z in wires) (touch.filter { it != z.a && it != z.b && z.contains(it) }.sortedBy { abs(it.x - z.a.x) + abs(it.y - z.a.y) } + z.b).fold(z.a) { from, to -> if (from != to && to to from !in pieces && pieces.add(from to to)) { ends.merge(from, 1, Int::plus); ends.merge(to, 1, Int::plus) }; to }
        for ((q, k) in ends) if (k > 2) b.append("  (junction (at ${xy(q)}) (diameter 0) (color 0 0 0 0) (uuid ${id("${sheet.v}/dot/$q")}))\n")
        for ((q, z) in pieces) b.append("  (wire (pts (xy ${xy(q)}) (xy ${xy(z)})) (stroke (width 0) (type default)) (uuid ${id("${sheet.v}/wire/$q/$z")}))\n")
        for (z in buses) b.append("  (polyline (pts (xy ${xy(z.a)}) (xy ${xy(z.b)})) (stroke (width 0.5) (type default)) (uuid ${id("${sheet.v}/bus/${z.id}")}))\n")
        for (t in texts) b.append("  (text ${Sexp.quote(t.text)} (at ${xy(t.at)} 0) (effects (font (size 1.27 1.27)) (justify left bottom)) (uuid ${id("${sheet.v}/text/${t.id}")}))\n")
        for (l in labels) { val u = id("${sheet.v}/label/${l.id}"); val turn = intArrayOf(0, 270, 180, 90)[l.rot.mod(4)]; val side = if (turn == 180 || turn == 270) "right" else "left"; val f = "(effects (font (size 1.27 1.27)) (justify $side"
            when { l.kind == LabelKind.BUS -> b.append("  (text ${Sexp.quote(l.name)} (at ${xy(l.at)} 0) $f bottom)) (uuid $u))\n")
                l in power -> { val v = if (l.kind == LabelKind.GROUND) "GND" else said(l.name); b.append("  (symbol (lib_id ${Sexp.quote("BENCH:PWR_$v")}) (at ${xy(l.at)} 0) (unit 1) (in_bom no) (on_board no) (dnp no) (uuid $u)\n" + prop("Reference", "#PWR${labels.indexOf(l) + 1}", l.at, true) + prop("Value", v, l.at + Pt(0, if (v == "GND") 3 else -2), false) + "    (pin \"1\" (uuid ${id("$u/1")}))\n" + instances(paths) { "#PWR0${abs((it + u).hashCode())}" } + "  )\n") }
                l.kind == LabelKind.PORT -> b.append("  (hierarchical_label ${Sexp.quote(said(l.name))} (shape passive) (at ${xy(l.at)} $turn) $f)) (uuid $u))\n")
                else -> b.append("  (label ${Sexp.quote(said(l.name))} (at ${xy(l.at)} $turn) $f bottom)) (uuid $u))\n") } }
        for (y in symbols) { val q = p.circuit.parts[y.part] ?: continue; val d = lib.of(p.circuit, q) ?: continue; val c = inner(q); val unit = d.units.getOrNull(y.unit) ?: continue
            if (c != null) { val at = unit.pins.map { y.place.apply(Pt(it.x, it.y)) }; val l = listOf(y.place.apply(Pt(-4, unit.pins.minOf { it.y } - 1)), y.place.apply(Pt(4, unit.pins.maxOf { it.y } + 1))); val tl = Pt(l.minOf { it.x }, l.minOf { it.y }); val br = Pt(l.maxOf { it.x }, l.maxOf { it.y })
                // The pins of a sheet sit on its edge, so the box is as wide as the pins are apart.
                val a = Pt(minOf(tl.x, at.minOf { it.x }), minOf(tl.y, at.minOf { it.y })); val z = Pt(maxOf(br.x, at.maxOf { it.x }), maxOf(br.y, at.maxOf { it.y }))
                b.append("  (sheet (at ${xy(a)}) (size ${n((z.x - a.x) * G)} ${n((z.y - a.y) * G)}) (stroke (width 0.15) (type solid)) (fill (color 0 0 0 0)) (uuid ${id(q.id.v)})\n" + prop("Sheetname", q.refDes + " " + d.name, a + Pt(0, -1), false) + prop("Sheetfile", file(c), z, true))
                unit.pins.forEachIndexed { i, pin -> val t = at[i]; val turn = if (t.x == a.x) 180 else if (t.x == z.x) 0 else if (t.y == a.y) 90 else 270; b.append("    (pin ${Sexp.quote(said(pin.t.v))} passive (at ${xy(t)} $turn) (effects (font (size 1.27 1.27)) (justify ${if (turn == 180) "left" else "right"})) (uuid ${id("${q.id.v}/${pin.t.v}")}))\n") }
                b.append("    (instances (project ${Sexp.quote(name)}" + paths.joinToString("") { " (path ${Sexp.quote(it)} (page \"${paths.indexOf(it) + 2}\"))" } + "))\n  )\n"); continue }
            val turn = if (y.place.mirror) y.place.rot.mod(4) else (4 - y.place.rot.mod(4)) % 4; val ref = refs[paths[0] to q.id] ?: q.refDes
            b.append("  (symbol (lib_id ${Sexp.quote("BENCH:" + symbolName(d, q))}) (at ${xy(y.place.at)} ${turn * 90})${if (y.place.mirror) " (mirror y)" else ""} (unit ${y.unit + 1}) (in_bom yes) (on_board ${if (boardName(d, q) == null) "no" else "yes"}) (dnp no) (uuid ${id("${q.id.v}/${y.unit}")})\n")
            // Names go beside a part that stands and above and below one that lies or is wide.
            val pc2 = around(unit).let { (tl, br) -> listOf(y.place.apply(tl), y.place.apply(br)) }; val l = pc2.minOf { it.x }; val r = pc2.maxOf { it.x }; val t = pc2.minOf { it.y }; val low = pc2.maxOf { it.y }; val tall = unit.pins.size < 4 && low - t >= r - l; val lean = if (turn % 2 == 1) 90 else 0; val mid = (t + low) / 2
            val just = if (!tall) "" else if (y.place.mirror != (turn == 2 || turn == 3)) "right" else "left"; val left = ref to if (tall) Pt(r + 1, mid - 1) else Pt((l + r) / 2, t - 1); val right = value(d, q) to if (tall) Pt(r + 1, mid + 1) else Pt((l + r) / 2, low + 1)
            b.append(prop("Reference", left.first, left.second, false, lean, just) + prop("Value", right.first, right.second, false, lean, just) + prop("Footprint", boardName(d, q)?.let { "BENCH:$it" }.orEmpty(), y.place.at, true) + prop("Datasheet", d.datasheet ?: "~", y.place.at, true) + prop(MARK, d.id.v, y.place.at, true))
            q.pkg?.let { b.append(prop("$MARK package", it, y.place.at, true)) }; d.fields.forEach { f -> b.append(prop("$MARK ${f.key}", q.values[f.key] ?: f.default, y.place.at, true)) }
            numbers(d, q).forEach { (k, t) -> if (unit.pins.any { it.t == t }) b.append("    (pin ${Sexp.quote(k)} (uuid ${id("${q.id.v}/${y.unit}/$k")}))\n") }
            b.append(instances(paths, y.unit + 1) { refs[it to q.id] ?: q.refDes }); b.append("  )\n") }
        if (sheet == Sheet.ROOT) b.append("  (sheet_instances (path \"/\" (page \"1\")))\n"); return b.append(")\n").toString() }

    private fun instances(paths: List<String>, unit: Int = 1, ref: (String) -> String) = "    (instances (project ${Sexp.quote(name)}" + paths.joinToString("") { " (path ${Sexp.quote(it)} (reference ${Sexp.quote(ref(it))}) (unit $unit))" } + "))\n"
    private fun prop(k: String, v: String, at: Pt, hidden: Boolean, lean: Int = 0, just: String = "") = "    (property ${Sexp.quote(k)} ${Sexp.quote(v)} (at ${xy(at)} $lean) (effects (font (size 1.27 1.27))${if (just.isEmpty()) "" else " (justify $just)"}${if (hidden) " hide" else ""}))\n"
    private fun value(d: PartDefinition, q: Part) = (d.fields.firstOrNull { it.key == "value" }?.let { q.values["value"] ?: it.default } ?: d.name).replace("Ω", "").ifBlank { d.name }
    private fun around(u: SymbolUnit): Pair<Pt, Pt> { val x = u.pins.mapTo(ArrayList()) { it.x.toDouble() }; val y = u.pins.mapTo(ArrayList()) { it.y.toDouble() }; for (a in u.art) { val w = a.trim().split(Regex("\\s+")); val v = w.drop(1).takeWhile { it.toDoubleOrNull() != null }.map { it.toDouble() }; if (w[0].last() in "LP") v.chunked(2).forEach { if (it.size == 2) { x += it[0]; y += it[1] } } else if (w[0].last() == 'T' && v.size > 1) y += v[1] - 0.5 else if (w[0].last() in "CA" && v.size > 2) { x += v[0] - v[2]; x += v[0] + v[2]; y += v[1] - v[2]; y += v[1] + v[2] } }
        return if (x.isEmpty()) Pt(-2, -2) to Pt(2, 2) else Pt(floor(x.min()).toInt(), floor(y.min()).toInt()) to Pt(ceil(x.max()).toInt(), ceil(y.max()).toInt()) }

    /** The same part in another package has other pin numbers, so it is another symbol for KiCad. */
    private fun symbolName(d: PartDefinition, q: Part) = d.name.replace(Regex("[^A-Za-z0-9_.+-]+"), "_").take(40) + "_" + Integer.toHexString((d.id.v + "|" + (if (d.packages.isEmpty()) "" else d.physical(q).id)).hashCode())
    /** The name of the footprint of a part, the same in the schematic and on the board. */
    fun boardName(d: PartDefinition, q: Part): String? = if (d.packages.isEmpty() || d.physical(q).pads.isEmpty()) null else (q.values["footprint"]?.takeIf { !it.startsWith("own:pads/") } ?: d.physical(q).id).replace(Regex("[^A-Za-z0-9_.+-]+"), "_").take(60) + "_" + Integer.toHexString((d.id.v + "|" + d.physical(q).id + "|" + q.values["footprint"]).hashCode())

    private fun text(x: Double, y: Double, t: String) = "        (text ${Sexp.quote(t)} (at ${n(x * G)} ${n(-y * G)} 0) (effects (font (size 1 1))))\n"
    private fun symbol(full: String, d: PartDefinition, q: Part): String { val b = StringBuilder("    (symbol ${Sexp.quote(full)}${if (d.terminals.size < 4) " (pin_numbers hide)" else ""} (pin_names (offset 0.5)${if (d.terminals.size < 4 || d.units.size > 1 || d.units.any { u -> u.pins.any { q -> u.art.any { it.startsWith("T ") && it.endsWith(" " + q.name.ifEmpty { q.t.v }) } } }) " hide" else ""}) (in_bom yes) (on_board yes)\n"); val short = full.substringAfter(':')
        fun hidden(k: String, v: String) = b.append("      (property ${Sexp.quote(k)} ${Sexp.quote(v)} (at 0 0 0) (effects (font (size 1.27 1.27))${if (k == "Reference" || k == "Value") "" else " hide"}))\n")
            hidden("Reference", d.prefix.ifEmpty { "X" }); hidden("Value", d.name); hidden("Footprint", ""); hidden("Datasheet", d.datasheet ?: "~"); hidden("ki_description", d.description)
        val numbers = numbers(d, q)
        d.units.forEachIndexed { u, unit -> b.append("      (symbol ${Sexp.quote("${short}_${u + 1}_1")}\n");
            // The straight line that begins at a pin is the pin itself in KiCad, and its name stands behind it.
            val stubs = unit.pins.associateWith { pin -> unit.art.firstNotNullOfOrNull { a -> val w = a.trim().split(Regex("\\s+")); val v = w.drop(1).mapNotNull { it.toIntOrNull() }; if (w[0] != "L" || v.size != 4 || (v[0] != v[2]) == (v[1] != v[3])) null else if (v[0] == pin.x && v[1] == pin.y) a to Pt(v[2] - v[0], v[3] - v[1]) else if (v[2] == pin.x && v[3] == pin.y) a to Pt(v[0] - v[2], v[1] - v[3]) else null } }
            for (a in unit.art - stubs.values.mapNotNull { it?.first }.toSet()) art(a)?.let { b.append(it) }
            for (pin in unit.pins) numbers.filterValues { it == pin.t }.keys.forEachIndexed { i, k -> val way = stubs[pin]?.second ?: Pt(0, 0); val turn = if (way.x < 0) 180 else if (way.y < 0) 90 else if (way.y > 0) 270 else 0; b.append("        (pin passive line (at ${n(pin.x * G)} ${n(-pin.y * G)} $turn) (length ${n((abs(way.x) + abs(way.y)) * G)})${if (i > 0) " hide" else ""} (name ${Sexp.quote(pin.name.ifEmpty { pin.t.v })} (effects (font (size 1 1)))) (number ${Sexp.quote(k)} (effects (font (size 1 1)))))\n") }
            b.append("      )\n") }
        return b.append("    )\n").toString() }
    private fun art(command: String): String? { val w = command.trim().split(Regex("\\s+")); val head = w[0]; if (head.length > 1 && head[0].isDigit() && head[0] != '0') return null; val c = head.last(); val v = w.drop(1); fun d(i: Int) = v.getOrNull(i)?.toDoubleOrNull() ?: 0.0
        fun poly(l: List<Pair<Double, Double>>, fill: String) = "        (polyline (pts ${l.joinToString(" ") { (x, y) -> "(xy ${n(x * G)} ${n(-y * G)})" }}) (stroke (width 0.2) (type default)) (fill (type $fill)))\n"
        return when (c) { 'L', 'P' -> v.chunked(2).filter { it.size == 2 }.map { (it[0].toDoubleOrNull() ?: 0.0) to (it[1].toDoubleOrNull() ?: 0.0) }.takeIf { it.size > 1 }?.let { poly(if (c == 'P' && it.first() != it.last()) it + it.first() else it, if (c == 'P') "outline" else "none") }
            'C' -> "        (circle (center ${n(d(0) * G)} ${n(-d(1) * G)}) (radius ${n(d(2) * G)}) (stroke (width 0.2) (type default)) (fill (type none)))\n"
            'A' -> poly((0..12).map { i -> val a = (d(3) + d(4) * i / 12) * PI / 180; d(0) + d(2) * cos(a) to d(1) + d(2) * sin(a) }, "none")
            'T' -> text(d(0), d(1), v.drop(2).joinToString(" ")).takeIf { v.size > 2 }; else -> null } }
    private fun supply(v: String): String { val l = if (v == "GND") listOf("0 0 0 -1.27", "-1.27 -1.27 1.27 -1.27", "-0.76 -1.78 0.76 -1.78", "-0.25 -2.29 0.25 -2.29") else listOf("0 0 0 1.27", "-1.27 1.27 1.27 1.27")
        return "    (symbol ${Sexp.quote("BENCH:PWR_$v")} (power) (pin_names (offset 0)) (in_bom no) (on_board no)\n      (property \"Reference\" \"#PWR\" (at 0 0 0) (effects (font (size 1.27 1.27)) hide))\n      (property \"Value\" ${Sexp.quote(v)} (at 0 2.5 0) (effects (font (size 1.27 1.27))))\n      (property \"Footprint\" \"\" (at 0 0 0) (effects (font (size 1.27 1.27)) hide))\n      (property \"Datasheet\" \"\" (at 0 0 0) (effects (font (size 1.27 1.27)) hide))\n      (symbol ${Sexp.quote("PWR_${v}_0_1")}\n" +
            l.joinToString("") { t -> val c = t.split(' '); "        (polyline (pts (xy ${c[0]} ${c[1]}) (xy ${c[2]} ${c[3]})) (stroke (width 0.2) (type default)) (fill (type none)))\n" } + "      )\n      (symbol ${Sexp.quote("PWR_${v}_1_1")}\n        (pin power_in line (at 0 0 ${if (v == "GND") 270 else 90}) (length 0) hide (name ${Sexp.quote(v)} (effects (font (size 1.27 1.27)))) (number \"1\" (effects (font (size 1.27 1.27)))))\n      )\n    )\n" }

    companion object { private const val G = 1.27
        /** The fields with this in front let BENCH find its own part again. */ internal const val MARK = "BENCH"
        /** The pin numbers a part has in KiCad: those of its package, or 1, 2, 3 when it has none. */
        fun numbers(d: PartDefinition, q: Part): Map<String, TerminalId> { val pads = if (d.packages.isEmpty()) emptyMap() else d.physical(q).pads.entries.mapNotNull { (k, t) -> t?.let { k to it } }.toMap(LinkedHashMap()); val rest = d.terminals.filter { it !in pads.values }; var i = 0; return pads + rest.associateBy { var k: String; do { k = "${++i}" } while (k in pads); k } }
    }
}
