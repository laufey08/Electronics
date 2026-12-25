package bench.pcb

import bench.model.*
import java.util.Locale
import java.util.zip.Deflater
import kotlin.math.*

/** One file for the maker. [layer] is what it shows, for people. */
class Made(val name: String, val label: String, val bytes: ByteArray) { constructor(name: String, label: String, text: String) : this(name, label, text.toByteArray()); val text get() = String(bytes) }

/**
 * Writes one layer as Gerber X2. Lengths are millimetres with six decimals, so one step is one nanometre and nothing is rounded.
 * Gerber counts upwards, the board downwards.
 */
private class Gerber(function: String, positive: Boolean = true) { private val tools = LinkedHashMap<String, Int>(); private val macros = StringBuilder(); private val body = StringBuilder(); private var now = 0
    // The attributes stand in comments, a form the format allows, because older viewers complain about them otherwise.
    private val head = "G04 BENCH*\nG04 #@! TF.GenerationSoftware,BENCH,BENCH,1*\nG04 #@! TF.FileFunction,$function*\nG04 #@! TF.FilePolarity,${if (positive) "Positive" else "Negative"}*\nG04 #@! TF.SameCoordinates,Original*\n%FSLAX46Y46*%\n%MOMM*%\nG01*\nG75*\n"
    private fun n(v: Long) = String.format(Locale.ROOT, "%.6f", v.mm())
        private fun xy(p: Nm) = "X${p.x}Y${-p.y}"
    private fun tool(def: String) { val d = tools.getOrPut(def) { tools.size + 10 }; if (d != now) { body.append("D$d*\n"); now = d } }
    fun flash(b: Blob) { val m = b.middle(); if (b.core.size == 1) tool("C,${n(b.r * 2)}") else { val p = b.path().points().map { it - m }; val shape = (p + p[0]).joinToString(",") { "${n(it.x)},${n(-it.y)}" }; val name = shapes.getOrPut(shape) { "M${shapes.size + 1}".also { macros.append("%AM$it*\n4,1,${p.size},$shape,0*%\n") } }; tool(name) }; body.append(xy(m)).append("D03*\n") }
    private val shapes = HashMap<String, String>()
    fun line(p: List<Nm>, w: Long) { tool("C,${n(w)}"); body.append(xy(p[0])).append("D02*\n"); if (p.size == 1) body.append(xy(p[0])).append("D01*\n"); for (q in p.drop(1)) body.append(xy(q)).append("D01*\n") }
    /** Areas from large to small, so that an island in a hole comes after the hole. */
    fun areas(l: List<Piece2>) { fun ring(r: List<Nm>) { body.append("G36*\n").append(xy(r[0])).append("D02*\n"); for (q in r.drop(1) + r[0]) body.append(xy(q)).append("D01*\n"); body.append("G37*\n") }
        for (p in l.sortedByDescending { it.outline.turn() }) { ring(p.outline.points()); if (p.holes.isNotEmpty()) { body.append("%LPC*%\n"); p.holes.forEach { ring(it.points()) }; body.append("%LPD*%\n") } } }
    override fun toString() = head + macros + tools.entries.joinToString("") { "%ADD${it.value}${it.key}*%\n" } + "%LPD*%\n" + body + "M02*\n"
}

private fun BoardView.shown(l: Layer) = when (l) { Layer.FRONT -> "Copper,L1,Top"; Layer.IN1 -> "Copper,L2,Inr"; Layer.IN2 -> "Copper,L3,Inr"; Layer.BACK -> "Copper,L${max(layers.size, 2)},Bot" }
private fun BoardView.drill(plated: Boolean): String { val holes = copper.mapNotNull { c -> c.hole?.takeIf { c.plated == plated } }; val sizes = holes.map { it.r * 2 }.distinct().sorted(); fun n(v: Long) = String.format(Locale.ROOT, "%.4f", v.mm())
    val s = StringBuilder("M48\n; #@! TF.FileFunction,${if (plated) "Plated,1,${max(layers.size, 2)},PTH" else "NonPlated,1,${max(layers.size, 2)},NPTH"}\nFMAT,2\nMETRIC\n")
    sizes.forEachIndexed { i, d -> s.append("T${i + 1}C${String.format(Locale.ROOT, "%.3f", d.mm())}\n") }; s.append("%\nG90\nG05\n")
    sizes.forEachIndexed { i, d -> s.append("T${i + 1}\n"); for (h in holes.filter { it.r * 2 == d }) { val a = h.core.first(); s.append("X${n(a.x)}Y${n(-a.y)}"); if (h.core.size > 1) h.core.last().let { b -> s.append("G85X${n(b.x)}Y${n(-b.y)}") }; s.append("\n") } }; return s.append("M30\n").toString() }

/** The value of a part as a list shows it. */
private fun BoardView.value(p: Placed) = p.def.fields.firstOrNull { it.key == "value" }?.let { p.part.values["value"] ?: it.default }?.takeIf { p.def.units.isNotEmpty() && it.length < 40 } ?: p.def.name
private fun csv(rows: List<List<String>>) = rows.joinToString("\r\n", postfix = "\r\n") { r -> r.joinToString(",") { c -> // A leading = + - @ would be a formula in a spreadsheet.
    val t = if (c.isNotEmpty() && c[0] in "=+-@" && c.toDoubleOrNull() == null) "'$c" else c; if (t.any { it in ",\"\r\n" }) "\"" + t.replace("\"", "\"\"") + "\"" else t } }

/** Everything a maker of boards needs, and the lists for buying and placing the parts. Call it on a board whose copper areas are filled. */
fun BoardView.files(): List<Made> { val name = project.name.replace(Regex("[^A-Za-z0-9_-]+"), "_").trim('_').take(40).ifEmpty { "board" }; val out = ArrayList<Made>(); fun add(ext: String, label: String, g: Gerber) { out += Made("$name.$ext", label, g.toString()) }
    for (l in layers) add(mapOf(Layer.FRONT to "gtl", Layer.IN1 to "g2", Layer.IN2 to "g3", Layer.BACK to "gbl").getValue(l), l.label, Gerber(shown(l)).also { g -> g.areas(fills.filter { it.layer == l }.flatMap { it.pieces }); for (t in layout.tracks) if (t.layer == l.id) g.line(t.points, t.width); for (c in copper) if (c.plated && c.kind != Copper.Kind.TRACK && c.layers and l.bit != 0) g.flash(c.blob) })
    for ((bottom, l) in listOf(false to Layer.FRONT, true to Layer.BACK)) { val s = if (bottom) "b" else "t"; val side = if (bottom) "Bot" else "Top"; val word = if (bottom) "Bottom" else "Top"; val here = pads.filter { it.plated && it.layers and l.bit != 0 }
        add("g${s}s", "$word paint openings", Gerber("Soldermask,$side", false).also { g -> here.forEach { g.flash(it.blob.grow(rules.mask)) }; layout.holes.forEach { g.flash(Blob.disc(it.at, it.drill + rules.mask * 2)) } }); val paste = here.filter { it.hole == null }; if (paste.isNotEmpty()) add("g${s}p", "$word solder paste", Gerber("Paste,$side").also { g -> paste.forEach { g.flash(it.blob) } })
        add("g${s}o", "$word printing", Gerber("Legend,$side").also { g -> silk(bottom).forEach { g.line(if (it.a == it.b) listOf(it.a) else listOf(it.a, it.b), it.width) } }) }
    outline?.let { o -> add("gko", "Board edge", Gerber("Profile,NP").also { it.line(o + o[0], mm(0.1)) }) }
    out += Made("$name-PTH.drl", "Plated holes", drill(true)); if (copper.any { !it.plated }) out += Made("$name-NPTH.drl", "Bare holes", drill(false))
    val parts = placed.filter { p -> !p.part.definition.v.startsWith("testpoint") }
    out += Made("$name-parts.csv", "Parts list", csv(listOf(listOf("Quantity", "Parts", "Value", "Name", "Footprint", "Note")) + parts.groupBy { Triple(value(it), it.def.id, it.fp.id) }.values.map { l -> l.sortedBy { it.part.refDes.dropWhile { c -> !c.isDigit() }.toIntOrNull() ?: 0 }.let { g -> listOf("${g.size}", g.joinToString(" ") { it.part.refDes }, value(g[0]), g[0].def.name, g[0].fp.id, if (g[0].fp.trust == Trust.STANDARD) "" else g[0].fp.trust.say) } }.sortedBy { it[1] }))
    fun n(v: Long) = String.format(Locale.ROOT, "%.3f", v.mm())
    out += Made("$name-positions.csv", "Places for a machine", csv(listOf(listOf("Designator", "Val", "Package", "Mid X", "Mid Y", "Rotation", "Layer")) + parts.map { p -> listOf(p.part.refDes, value(p), p.fp.id, n(p.at.at.x), n(-p.at.at.y), String.format(Locale.ROOT, "%.1f", p.at.rotMilliDeg / 1000.0), if (p.at.bottom) "bottom" else "top") }))
    return out }

/** All files in one, as makers want them uploaded. */
fun List<Made>.zip(): ByteArray = java.io.ByteArrayOutputStream().also { o -> java.util.zip.ZipOutputStream(o).use { z -> forEach { f -> z.putNextEntry(java.util.zip.ZipEntry(f.name)); z.write(f.bytes); z.closeEntry() } } }.toByteArray()

// ---- Paper ----

/** A page at true size, in nanometres from its top left. */
class Page(val title: String, val w: Long, val h: Long) { class Ink(val area: List<List<Nm>>, val grey: Double); val inks = ArrayList<Ink>(); val lines = ArrayList<Stroke>()
    fun fill(a: Area, grey: Double) { inks += Ink(a.map { it.points() }, grey) } }

/** The board on paper at 1:1: both copper sides as toner transfer needs them, and a drawing for placing the parts. */
fun BoardView.pages(): List<Page> { val b = (outline?.let { o -> Box(o.minOf { it.x }, o.minOf { it.y }, o.maxOf { it.x }, o.maxOf { it.y }) } ?: copper.map { it.blob.box }.reduceOrNull(Box::plus) ?: return emptyList()); val room = mm(18.0)
    val (w, h) = listOf(mm(210.0) to mm(297.0), mm(297.0) to mm(210.0), mm(297.0) to mm(420.0), mm(420.0) to mm(297.0)).firstOrNull { (w, h) -> b.w + room <= w && b.h + room * 2 <= h } ?: (max(b.w + room, mm(120.0)) to b.h + room * 3)
    fun page(title: String, mirror: Boolean, f: (Page, (Nm) -> Nm) -> Unit) = Page(title, w, h).also { p -> val dx = (w - b.w) / 2; val dy = room + (min(h - room * 2 - b.h, mm(30.0)) / 2).coerceAtLeast(0); f(p) { n -> Nm(if (mirror) dx + b.r - n.x else dx + n.x - b.l, dy + n.y - b.t) }
        p.lines += write(title, Nm(w / 2, mm(9.0)), mm(3.0)); val y = h - mm(12.0); val x = (w - mm(100.0)) / 2; p.lines += Stroke(Nm(x, y), Nm(x + mm(100.0), y), mm(0.2)); for (i in 0..100) p.lines += Stroke(Nm(x + i * MM, y), Nm(x + i * MM, y - (if (i % 10 == 0) 3 else if (i % 5 == 0) 2 else 1) * MM), mm(0.15)); p.lines += write("This ruler must be 100 mm long. Print at 100 %", Nm(w / 2, y + mm(4.0)), mm(2.2)) }
    fun Area.to(m: (Nm) -> Nm) = area(map { r -> polygon(r.points().map(m)) }.let { l -> forEachIndexed { i, r -> if (r.turn() < 0) l[i].reverse() }; l })
    fun copper(l: Layer) = page("${project.name}, ${l.label.lowercase()}" + if (l == Layer.BACK) ", seen from above" else ", mirrored", l != Layer.BACK) { p, m -> p.fill(solid(l).minus(area(pads.mapNotNull { it.hole }.map { it.path() } + layout.vias.map { Blob.disc(it.at, it.drill).path() })).to(m), 0.0); outline?.let { o -> o.indices.forEach { i -> p.lines += Stroke(m(o[i]), m(o[(i + 1) % o.size]), mm(0.1)) } } }
    fun plan(bottom: Boolean) = page("${project.name}, parts ${if (bottom) "below, seen from below" else "on top"}", bottom) { p, m -> p.fill(area(pads.filter { it.plated && (it.pad!!.through || (it.placed!!.at.bottom != it.pad!!.far) == bottom) }.map { it.blob.path() }).join().minus(area(pads.mapNotNull { it.hole }.map { it.path() })).to(m), 0.75); silk(bottom).forEach { p.lines += Stroke(m(it.a), m(it.b), it.width) }; outline?.let { o -> o.indices.forEach { i -> p.lines += Stroke(m(o[i]), m(o[(i + 1) % o.size]), mm(0.2)) } } }
    return layers.filter { it == Layer.BACK || it == Layer.FRONT }.map(::copper) + plan(false) + listOfNotNull(if (placed.any { it.at.bottom }) plan(true) else null) }
/** All copper of a layer as one shape. */
fun BoardView.solid(l: Layer): Area = area(copper.filter { it.plated && it.layers and l.bit != 0 }.map { it.blob.path() } + fills.filter { it.layer == l }.flatMap { f -> f.pieces.flatMap { it.area } }).join()

fun Page.svg(): String { fun n(v: Long) = String.format(Locale.ROOT, "%.4f", v.mm())
    val s = StringBuilder("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"${n(w)}mm\" height=\"${n(h)}mm\" viewBox=\"0 0 ${n(w)} ${n(h)}\">\n<rect width=\"100%\" height=\"100%\" fill=\"#fff\"/>\n")
    for (i in inks) { val g = "%02x".format((i.grey * 255).roundToInt()); s.append("<path fill=\"#$g$g$g\" fill-rule=\"evenodd\" d=\"").append(i.area.joinToString("") { r -> r.joinToString("L", "M", "Z") { "${n(it.x)} ${n(it.y)}" } }).append("\"/>\n") }
    s.append("<g fill=\"none\" stroke=\"#000\" stroke-linecap=\"round\">\n"); for ((w, l) in lines.groupBy { it.width }) s.append("<path stroke-width=\"${n(w)}\" d=\"").append(l.joinToString("") { "M${n(it.a.x)} ${n(it.a.y)}L${n(it.b.x)} ${n(it.b.y)}" }).append("\"/>\n"); return s.append("</g>\n</svg>\n").toString() }

/** A small PDF: one page object and one compressed drawing each. A point is 1/72 inch. */
fun List<Page>.pdf(): ByteArray { val o = java.io.ByteArrayOutputStream(); val at = ArrayList<Int>(); fun put(s: String) = o.write(s.toByteArray(Charsets.ISO_8859_1))
    fun obj(body: () -> Unit) { at += o.size(); put("${at.size} 0 obj\n"); body(); put("\nendobj\n") }; put("%PDF-1.4\n%\u00e2\u00e3\u00cf\u00d3\n")
    val k = 72 / 25.4; fun f(v: Double) = String.format(Locale.ROOT, "%.4f", v)
        obj { put("<</Type/Catalog/Pages 2 0 R/ViewerPreferences<</PrintScaling/None>>>>") }; obj { put("<</Type/Pages/Count $size/Kids[${indices.joinToString(" ") { "${3 + it * 2} 0 R" }}]>>") }
    forEachIndexed { i, p -> fun x(n: Nm) = f(n.x.mm() * k) + " " + f((p.h - n.y).mm() * k)
        obj { put("<</Type/Page/Parent 2 0 R/MediaBox[0 0 ${f(p.w.mm() * k)} ${f(p.h.mm() * k)}]/Resources<<>>/Contents ${4 + i * 2} 0 R>>") }
        val s = StringBuilder("1 J 1 j\n"); for (q in p.inks) { s.append("${f(q.grey)} g\n"); for (r in q.area) r.forEachIndexed { j, n -> s.append(x(n)).append(if (j == 0) " m\n" else " l\n").also { if (j == r.size - 1) s.append("h\n") } }; s.append("f*\n") }
        for ((w, l) in p.lines.groupBy { it.width }) { s.append("${f(w.mm() * k)} w\n"); for (t in l) s.append("${x(t.a)} m ${x(t.b)} l\n"); s.append("S\n") }
        val z = Deflater(9).run { setInput(s.toString().toByteArray(Charsets.ISO_8859_1)); finish(); val b = java.io.ByteArrayOutputStream(); val c = ByteArray(8192); while (!finished()) b.write(c, 0, deflate(c)); end(); b.toByteArray() }; obj { put("<</Length ${z.size}/Filter/FlateDecode>>stream\n"); o.write(z); put("\nendstream") } }
    val x = o.size(); put("xref\n0 ${at.size + 1}\n0000000000 65535 f \n"); at.forEach { put("%010d 00000 n \n".format(it)) }; put("trailer<</Size ${at.size + 1}/Root 1 0 R>>\nstartxref\n$x\n%%EOF\n"); return o.toByteArray() }
