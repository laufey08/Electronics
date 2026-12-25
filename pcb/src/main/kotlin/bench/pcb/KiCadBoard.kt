package bench.pcb

import bench.model.*
import bench.schematic.KiCad
import kotlin.math.*

/** Opens boards of KiCad 6 and later. */
class KiCadBoard(private val lib: PartSource) {
    class Opened(val project: Project, val notConverted: List<String>)
    private class Foot(val ref: String, val value: String, val lib: String, val at: Nm, val rot: Double, val bottom: Boolean, val locked: Boolean, val pads: List<Pair<Pad, Sexp>>, val body: Box)
    private fun v(x: Double?): Long { val d = x ?: throw IllegalArgumentException("A place on this board is damaged"); require(abs(d) < 5000) { "A place on this board is damaged" }; return mm(d) }
    private fun pt(e: Sexp?, i: Int = 1) = Nm(v(e?.num(i)), v(e?.num(i + 1)))
    /** One footprint, on a board or in a file of its own. */
    private fun foot(f: Sexp, note: (String) -> Unit): Foot { val at = f["at"]; val rot = at?.num(3) ?: 0.0; val bottom = f["layer"]?.word(1) == "B.Cu"
        fun text(k: String) = f.all("property").firstOrNull { it.word(1) == k }?.word(2) ?: f.all("fp_text").firstOrNull { it.word(1) == k.lowercase() }?.word(2) ?: ""
        fun x(d: Double?) = v(d).let { if (bottom) -it else it }
        val pads = f.all("pad").mapNotNull { p -> val kind = p.word(2); val z = p["size"]; val r = (((p["at"]?.num(3) ?: 0.0) - rot) % 180 + 180) % 180; val flat = r < 45 || r > 135; if (abs(r) > 1 && abs(r - 90) > 1 && abs(r - 180) > 1 && z?.num(1) != z?.num(2)) note("${text("Reference")}: a slanting pad was turned straight")
            val drill = p["drill"]; val oval = drill?.word(1) == "oval"; val hw = drill?.num(if (oval) 2 else 1)?.let(::v) ?: 0; val hh = (if (oval) drill?.num(3)?.let(::v) else null) ?: hw; val w = max(v(z?.num(1)), if (kind == "np_thru_hole") hw else 0); val h = max(v(z?.num(2)), if (kind == "np_thru_hole") hh else 0)
            if (kind != "np_thru_hole" && p["layers"]?.items.orEmpty().none { it.text.orEmpty().endsWith(".Cu") }) return@mapNotNull null // only an opening for paste
            if (w <= 0 || h <= 0) return@mapNotNull null; val on = p["layers"]?.items.orEmpty().mapNotNull { it.text }; val here = if (bottom) "B.Cu" else "F.Cu"; val far = kind != "thru_hole" && kind != "np_thru_hole" && here !in on && "*.Cu" !in on && "F&B.Cu" !in on; if (kind == "smd" && !far && on.size > 1 && (if (bottom) "F.Cu" else "B.Cu") in on) note("${text("Reference")}: a pad on both faces without a hole stays on one face only")
            val form = when (p.word(3)) { "circle", "oval" -> Form.ROUND; "roundrect" -> Form.SOFT; "rect" -> Form.RECT; else -> { note("${text("Reference")}: a pad with a special shape became a rectangle"); Form.RECT } }
            Pad(if (kind == "np_thru_hole") "" else p.word(1).orEmpty().ifEmpty { "0" }, x(p["at"]?.num(1)), v(p["at"]?.num(2)), if (flat) w else h, if (flat) h else w, form, if (kind == "smd" || kind == "connect") 0 else if (flat) hw else hh, if (kind == "smd" || kind == "connect") 0 else if (flat) hh else hw, far) to p }
        val yard = f.items.filter { (it.name == "fp_line" || it.name == "fp_rect") && it["layer"]?.word(1).orEmpty().endsWith("CrtYd") }.flatMap { listOf(it["start"], it["end"]) }.map { Nm(x(it?.num(1)), v(it?.num(2))) }
        val all = pads.map { (p, _) -> Box(p.x - p.w / 2, p.y - p.h / 2, p.x + p.w / 2, p.y + p.h / 2) }; val body = (if (yard.size > 1) Box(yard.minOf { it.x }, yard.minOf { it.y }, yard.maxOf { it.x }, yard.maxOf { it.y }).grow(-mm(0.25)).takeIf { it.w > 0 && it.h > 0 } else null) ?: all.reduceOrNull(Box::plus) ?: Box(-MM, -MM, MM, MM)
        return Foot(text("Reference"), text("Value"), f.word(1).orEmpty(), if (at == null) Nm(0, 0) else pt(at), rot, bottom, f.flag("locked"), pads, body) }

    /** The pads and body of a .kicad_mod file, as the value of a part that names its own footprint, and what became different. */
    fun footprint(text: String): Pair<String, List<String>> { val f = Sexp.read(text); require(f.name == "footprint" || f.name == "module") { "This is not a KiCad footprint" }; val notes = ArrayList<String>(); val o = foot(f) { if (it.substringAfter(": ") !in notes) notes += it.substringAfter(": ") }
        require(o.pads.any { it.first.number.isNotEmpty() }) { "This footprint has no pads with a number" }; require(o.pads.size <= 3000) { "This footprint has more than 3000 pads" }; return Footprints.kept(o.pads.map { it.first }, o.body) to notes }

    /** Puts the board into the project of the schematic it belongs to, or makes parts and nets from the board itself when there is none. */
    fun import(text: String, name: String, drawing: KiCad.Opened? = null): Opened {
        val b = Sexp.read(text); require(b.name == "kicad_pcb") { "This is not a KiCad board" }; val notes = ArrayList<String>(); fun note(s: String) { if (notes.size < 200 && s !in notes) notes += s }
        val copper = b["layers"]?.items.orEmpty().mapNotNull { it.items.getOrNull(1)?.text }.filter { it.endsWith(".Cu") }.sortedBy { when (it) { "F.Cu" -> 0; "B.Cu" -> 99; else -> it.removePrefix("In").removeSuffix(".Cu").toIntOrNull() ?: 50 } }
        val ours = HashMap<String, String>(); copper.forEachIndexed { i, l -> when { l == "F.Cu" -> ours[l] = "F"; l == "B.Cu" -> ours[l] = "B"; i <= 2 -> ours[l] = "$i" } }; if (copper.size > 4) note("The board has ${copper.size} copper layers. BENCH has up to 4, so the tracks on ${copper.drop(3).dropLast(1).joinToString()} are left out")
        val netNames = b.all("net").associate { it.word(1).orEmpty() to it.word(2).orEmpty() }; /** Before KiCad 10 things point to a net by its number, since then by its name. */ fun net(e: Sexp) = e["net"]?.let { it.word(2) ?: netNames[it.word(1)] ?: it.word(1) }.orEmpty()

        val feet = b.all("footprint").plus(b.all("module")).also { require(it.size <= 5000) { "This board has more than 5000 parts" } }.map { foot(it, ::note) }

        // A footprint with nothing but bare or unconnected holes is a screw hole.
        val (screws, real) = feet.partition { f -> f.pads.isNotEmpty() && f.pads.all { (p, e) -> p.through && net(e).isEmpty() && (p.number.isEmpty() || f.pads.map { it.first.number }.distinct().size == 1) } && (drawing == null || f.ref !in drawing.pins) }
        fun clean(s: String) = s.replace(Regex("[^A-Za-z0-9_]"), "_")
        val open = drawing ?: KiCad(lib).fromBoard(real.filter { f -> f.pads.any { it.first.number.isNotEmpty() } }.map { f -> KiCad.Bare(clean(f.ref).ifEmpty { "X" }, f.value, f.lib, f.pads.filter { it.first.number.isNotEmpty() }.distinctBy { it.first.number }.map { (p, e) -> Triple(p.number, e["pinfunction"]?.word(1).orEmpty(), net(e)) }) }, name).also { o -> o.notConverted.forEach(::note) }
        var project = open.project; val byRef = project.circuit.parts.values.associateBy { it.refDes }; val places = ArrayList<PcbPart>(); val nets = HashMap<String, NetId>(); val netOf = project.circuit.nets.values.flatMap { n -> n.pins.map { it to n.id } }.toMap(); val seen = HashSet<PartId>()
        val parts = HashMap(project.circuit.parts)
        for (f in real) { val part = byRef[clean(f.ref)]; if (part == null || !seen.add(part.id)) { if (f.pads.isNotEmpty()) note("${f.ref.ifEmpty { f.lib }}: it is on the board but not in the schematic, so it is left out"); continue }
            val def = lib.of(project.circuit, part) ?: continue; val keys = def.physical(part).pads; if (keys.isEmpty()) { note("${f.ref} has no place on a board in BENCH"); continue }; val map = open.pins[clean(f.ref)].orEmpty(); val free = keys.entries.groupBy({ it.value }, { it.key }).mapValues { it.value.toMutableList() }
            // The pads get the numbers that this part has in BENCH.
            val pads = f.pads.map { (p, e) -> val t = map[p.number]; val no = if (p.number.isEmpty()) "" else if (t == null) "x" + p.number else free[t].orEmpty().let { l -> if (p.number in l) p.number else l.firstOrNull() ?: keys.entries.first { it.value == t }.key }.also { free[t]?.remove(it) }
                if (t != null && net(e).isNotEmpty()) netOf[PinRef(part.id, t)]?.let { nets.putIfAbsent(net(e), it) }; Pad(no, p.x, p.y, p.w, p.h, p.form, p.hw, p.hh, p.far) }
            parts[part.id] = part.copy(values = part.values + (Footprints.OWN to Footprints.kept(pads, f.body))); places += PcbPart(part.id, f.at, (f.rot * 1000).roundToInt().mod(360_000), f.bottom, f.locked) }
        project = project.copy(circuit = project.circuit.copy(parts = LinkedHashMap(project.circuit.parts.mapValues { parts.getValue(it.key) })))

        fun arc(a: Nm, m: Nm, z: Nm): List<Nm> { val ax = (a.x - m.x).toDouble(); val ay = (a.y - m.y).toDouble(); val bx = (z.x - m.x).toDouble(); val by = (z.y - m.y).toDouble(); val d = 2 * (ax * by - ay * bx); if (abs(d) < 1e6) return listOf(a, z)
            val ux = (by * (ax * ax + ay * ay) - ay * (bx * bx + by * by)) / d; val uy = (ax * (bx * bx + by * by) - bx * (ax * ax + ay * ay)) / d; val r = hypot(ux, uy); if (r > 5e9) return listOf(a, z); val cx = m.x + ux; val cy = m.y + uy; val a0 = atan2(a.y - cy, a.x - cx); var s = atan2(z.y - cy, z.x - cx) - a0; val sm = atan2(m.y - cy, m.x - cx) - a0; fun up(q: Double) = (q % (2 * PI) + 2 * PI) % (2 * PI)
            s = up(s); if (up(sm) > s) s -= 2 * PI; val n = ceil(abs(s) / (PI / 24)).toInt().coerceIn(1, 96); return (0..n).map { if (it == 0) a else if (it == n) z else Nm((cx + r * cos(a0 + s * it / n)).roundToLong(), (cy + r * sin(a0 + s * it / n)).roundToLong()) } }
        val tracks = ArrayList<Track>(); fun track(e: Sexp, p: List<Nm>) { val l = ours[e["layer"]?.word(1)] ?: return; val w = v(e["width"]?.num(1)); if (w <= 0) { note("Tracks without a width are left out"); return }; if (p.distinct().size > 1) tracks += Track("t${tracks.size + 1}", nets[net(e)], l, w, p) }
        require(b.items.size < 400_000) { "This board is too large" }; b.all("segment").forEach { track(it, listOf(pt(it["start"]), pt(it["end"]))) }; b.all("arc").forEach { track(it, arc(pt(it["start"]), pt(it["mid"]), pt(it["end"]))) }
        val vias = b.all("via").mapIndexed { i, e -> if (e.flag("blind") || e.flag("micro")) note("Vias that do not go all the way through became normal ones"); Via("v${i + 1}", nets[net(e)], pt(e["at"]), e["drill"]?.num(1)?.let(::v) ?: mm(0.4), v(e["size"]?.num(1))) }
        val pours = ArrayList<Pour>(); for (z in b.all("zone")) { if (z["keepout"] != null) { note("Areas where copper is forbidden are left out"); continue }; val l = z["layers"]?.items?.drop(1)?.mapNotNull { it.text } ?: listOfNotNull(z["layer"]?.word(1)); val p = z["polygon"]?.get("pts")?.all("xy").orEmpty().map { pt(it) }; if (p.size < 3) continue
            for (x in l.flatMap { if (it == "F&B.Cu") listOf("F.Cu", "B.Cu") else if (it == "*.Cu") copper else listOf(it) }) ours[x]?.let { pours += Pour("p${pours.size + 1}", nets[net(z)], it, p) } }

        // The edge may be drawn on the board or inside a footprint.
        val loose = ArrayList<List<Nm>>(); val closed = ArrayList<List<Nm>>(); val circles = ArrayList<Pair<Nm, Long>>(); 
        fun edge(e: Sexp, on: (Nm) -> Nm) {
            if (e["layer"]?.word(1) != "Edge.Cuts") return
            fun points() = e["pts"]?.all("xy").orEmpty().map { pt(it) }
            when (e.name!!.substringAfter('_')) {
                "line" -> loose.add(listOf(on(pt(e["start"])), on(pt(e["end"]))))
                "rect" -> { val p = pt(e["start"]); val q = pt(e["end"]); closed.add(listOf(p, Nm(q.x, p.y), q, Nm(p.x, q.y)).map(on)) }
                "circle" -> { val c = pt(e["center"]); circles.add(on(c) to (2 * c.far(pt(e["end"]))).roundToLong()) }
                "poly" -> points().map(on).let { if (it.size > 2) closed.add(it) }
                "arc" -> { val m = e["mid"]
                    if (m != null) loose.add(arc(pt(e["start"]), pt(m), pt(e["end"])).map(on))
                    else { val c = pt(e["start"]); val s = pt(e["end"]); val a = (e["angle"]?.num(1) ?: 90.0) * PI / 180
                        fun at(f: Double): Nm { val x = (s.x - c.x).toDouble(); val y = (s.y - c.y).toDouble(); return Nm(c.x + (x * cos(a * f) - y * sin(a * f)).roundToLong(), c.y + (x * sin(a * f) + y * cos(a * f)).roundToLong()) }
                        loose.add(arc(s, at(0.5), at(1.0)).map(on)) } }
                "curve" -> { val p = points(); if (p.size == 4) loose.add((0..16).map { i -> val t = i / 16.0; val u = 1 - t
                    fun f(g: (Nm) -> Long) = (u * u * u * g(p[0]) + 3 * u * u * t * g(p[1]) + 3 * u * t * t * g(p[2]) + t * t * t * g(p[3])).roundToLong()
                    on(Nm(f { it.x }, f { it.y })) }) }
            } }
        b.items.filter { it.name?.startsWith("gr_") == true }.forEach { edge(it) { p -> p } }
        for (f in b.all("footprint") + b.all("module")) { val at = pt(f["at"]); val a = (f["at"]?.num(3) ?: 0.0) * PI / 180; f.items.filter { it.name?.startsWith("fp_") == true }.forEach { e -> edge(e) { p -> Nm(at.x + (p.x * cos(a) + p.y * sin(a)).roundToLong(), at.y + (p.y * cos(a) - p.x * sin(a)).roundToLong()) } } }
        val drawn = runCatching { edgeOf(loose, closed, circles, emptyList()) }.getOrNull(); if (drawn == null) note("The board has no closed edge, so draw one with the Outline tool"); drawn?.note?.let { note("Left out of the edge: $it") }

        val holes = ArrayList<BoardHole>(); drawn?.holes?.forEach { (at, d) -> holes += BoardHole("h${holes.size + 1}", at, d) }; for (f in screws) for ((p, _) in f.pads) { val a = f.rot * PI / 180; val x = if (f.bottom) -p.x else p.x; holes += BoardHole("h${holes.size + 1}", Nm(f.at.x + (x * cos(a) + p.y * sin(a)).roundToLong(), f.at.y + (p.y * cos(a) - x * sin(a)).roundToLong()), max(p.hw, p.hh)) }; if (screws.any { f -> f.pads.any { it.first.number.isNotEmpty() } }) note("Screw holes with a copper ring are now holes without copper")
        val texts = b.all("gr_text").filter { it["layer"]?.word(1).orEmpty().endsWith("SilkS") }.mapIndexed { i, e -> BoardText("x${i + 1}", e.word(1).orEmpty().take(200), pt(e["at"]), e["effects"]?.get("font")?.get("size")?.num(1)?.let(::v) ?: mm(1.0), ((e["at"]?.num(3) ?: 0.0) * 1000).roundToInt(), e["layer"]?.word(1)!!.startsWith("B")) }
        // The corner of the board becomes the origin.
        val all = drawn?.outline ?: places.map { it.at }; val o = Nm(all.minOfOrNull { it.x } ?: 0, all.minOfOrNull { it.y } ?: 0); fun Nm.home() = this - o
            val fine = tracks.any { it.width < mm(0.25) } || vias.any { it.diameter < mm(0.7) }
        val layout = PcbLayout(if (copper.size > 2) 4 else 2, drawn?.outline.orEmpty().map { it.home() }, places.map { it.copy(at = it.at.home()) }, tracks.map { t -> t.copy(points = t.points.map { it.home() }) }, vias.map { it.copy(at = it.at.home()) }, pours.map { p -> p.copy(outline = p.outline.map { it.home() }) }, if (fine) Rules.PRESETS.getValue("Fine").rules else emptyMap(), holes.map { it.copy(at = it.at.home()) }, texts.map { it.copy(at = it.at.home()) })
        return Opened(project.copy(pcb = layout), (drawing?.notConverted.orEmpty() + bench.schematic.together(notes)).distinct()) }
}
