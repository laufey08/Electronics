package bench.pcb

import bench.model.*
import com.github.micycle1.clipper2.core.Path64
import kotlin.math.*

class BadGerber(m: String) : Exception(m)
/** What a file for the maker really shows, read from its text and from nothing else. */
class Seen(val area: Area, val holes: List<Blob> = emptyList(), val plated: Boolean = true) { /** The copper or paint in separate pieces, for a picture. */ val pieces by lazy { area.pieces() } }

/** Reads Gerber files (RS-274X and X2) with standard shapes, macros, areas, arcs and both polarities. Repeated blocks are refused rather than shown wrongly. */
fun readGerber(text: String): Seen { if (text.length > 40_000_000) throw BadGerber("This file is too large"); var unit = 1.0; var decimals = 6; val tools = HashMap<Int, (Nm) -> List<Path64>>(); val round = HashMap<Int, Long>(); val macros = HashMap<String, List<String>>(); var clear = false; var area = Area0(); val now = ArrayList<Path64>(); var dark = true
    var tool = 0; var at = Nm(0, 0); var mode = 1; var region = false; var ring = ArrayList<Nm>(); var op = 0
    fun flush() { if (now.isEmpty()) return; val a = area(now); area = if (dark) area.join(a) else area.minus(a.join()); now.clear() }
    fun nm(s: String) = ((s.toDoubleOrNull() ?: throw BadGerber("Not a number: $s")) * unit * MM).roundToLong()
    fun disc(c: Nm, d: Long) = Blob.disc(c, d).path()
        fun rect(c: Nm, w: Long, h: Long) = polygon(listOf(Nm(c.x - w / 2, c.y - h / 2), Nm(c.x + w / 2, c.y - h / 2), Nm(c.x + w / 2, c.y + h / 2), Nm(c.x - w / 2, c.y + h / 2)))
    fun cut(p: List<Path64>, hole: Long, c: Nm): List<Path64> = if (hole <= 0) p else area(p).join().minus(area(listOf(disc(c, hole)))).toList()
    fun macro(name: String, given: List<Double>): (Nm) -> List<Path64> { val vars = HashMap<Int, Double>(); given.forEachIndexed { i, v -> vars[i + 1] = v }; var shape = Area0()
        fun value(e: String): Double = Sum(e, vars).all()
        fun turned(p: List<Pair<Double, Double>>, deg: Double) = polygon(p.map { (x, y) -> val a = deg * PI / 180; Nm(((x * cos(a) - y * sin(a)) * unit * MM).roundToLong(), (-(x * sin(a) + y * cos(a)) * unit * MM).roundToLong()) })
        for (b in macros[name] ?: throw BadGerber("Unknown shape $name")) { if (b.startsWith("0 ") || b.isEmpty()) continue; if (b[0] == '$') { val (k, e) = b.split('=', limit = 2).also { if (it.size < 2) throw BadGerber("Bad macro") }; vars[k.drop(1).toIntOrNull() ?: throw BadGerber("Bad macro")] = value(e); continue }
            val f = b.split(','); val v = f.drop(1).map(::value); fun g(i: Int) = v.getOrElse(i) { 0.0 }
            val p = when (f[0].trim()) { "1" -> { val a = g(4) * PI / 180; disc(Nm(((g(2) * cos(a) - g(3) * sin(a)) * unit * MM).roundToLong(), (-(g(2) * sin(a) + g(3) * cos(a)) * unit * MM).roundToLong()), (g(1) * unit * MM).roundToLong()) }
                "4" -> { val n = g(1).toInt(); if (n !in 3..5000 || v.size < 2 + n * 2) throw BadGerber("Bad outline in shape $name"); turned(List(n) { g(2 + it * 2) to g(3 + it * 2) }, g(2 + (n + 1) * 2)) }
                "20", "2" -> { val dx = g(4) - g(2); val dy = g(5) - g(3); val l = hypot(dx, dy).coerceAtLeast(1e-9); val ox = -dy / l * g(1) / 2; val oy = dx / l * g(1) / 2; turned(listOf(g(2) + ox to g(3) + oy, g(4) + ox to g(5) + oy, g(4) - ox to g(5) - oy, g(2) - ox to g(3) - oy), g(6)) }
                "21" -> turned(listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1).map { (x, y) -> g(3) + x * g(1) / 2 to g(4) + y * g(2) / 2 }, g(5)); "5" -> { val n = g(1).toInt(); if (n !in 3..12) throw BadGerber("Bad polygon"); turned(List(n) { i -> g(2) + g(4) / 2 * cos(2 * PI * i / n) to g(3) + g(4) / 2 * sin(2 * PI * i / n) }, g(5)) }
                else -> throw BadGerber("BENCH cannot read shape ${f[0]} of $name") }
            shape = if (g(0) != 0.0) shape.join(area(listOf(p))) else shape.minus(area(listOf(p)).join()) }
        val done = shape.toList(); return { c -> done.map { r -> Path64(r.points().map { com.github.micycle1.clipper2.core.Point64(it.x + c.x, it.y + c.y) }) } } }
    fun define(s: String) { val m = Regex("ADD(\\d+)([A-Za-z_.$][^,]*),?(.*)").matchEntire(s) ?: throw BadGerber("Bad tool: $s"); val id = m.groupValues[1].toInt(); val p = m.groupValues[3].split('X').filter { it.isNotBlank() }; val kind = m.groupValues[2]; fun g(i: Int) = p.getOrNull(i)?.let(::nm) ?: 0L
        when (kind) { "C" -> { round[id] = g(0); tools[id] = { c -> cut(listOf(disc(c, g(0))), g(1), c) } }; "R" -> tools[id] = { c -> cut(listOf(rect(c, g(0), g(1))), g(2), c) }
            "O" -> tools[id] = { c -> val w = g(0); val h = g(1); val d = abs(w - h) / 2; cut(listOf(Blob.line(if (w > h) Nm(c.x - d, c.y) else Nm(c.x, c.y - d), if (w > h) Nm(c.x + d, c.y) else Nm(c.x, c.y + d), min(w, h)).path()), g(2), c) }
            "P" -> { val n = p.getOrNull(1)?.toDoubleOrNull()?.toInt() ?: 0; if (n !in 3..12) throw BadGerber("Bad polygon"); val a0 = (p.getOrNull(2)?.toDoubleOrNull() ?: 0.0) * PI / 180; tools[id] = { c -> cut(listOf(polygon(List(n) { i -> val a = a0 + 2 * PI * i / n; Nm(c.x + (g(0) / 2 * cos(a)).roundToLong(), c.y - (g(0) / 2 * sin(a)).roundToLong()) })), g(3), c) } }
            else -> { val shape = macro(kind, p.map { it.toDoubleOrNull() ?: throw BadGerber("Bad tool: $s") }); tools[id] = shape } } }
    fun number(s: String): Long { if ('.' in s) return nm(s); return (s.toLongOrNull() ?: throw BadGerber("Bad number $s")).let { (it * unit * 10.0.pow(6 - decimals)).roundToLong() } }
    fun arc(to: Nm, i: Long, j: Long): List<Nm> { val c = Nm(at.x + i, at.y - j); val r = at.far(c); val a0 = atan2(-(at.y - c.y).toDouble(), (at.x - c.x).toDouble()); var a1 = atan2(-(to.y - c.y).toDouble(), (to.x - c.x).toDouble()); if (mode == 3) { if (a1 <= a0 + 1e-9) a1 += 2 * PI } else if (a1 >= a0 - 1e-9) a1 -= 2 * PI
        val n = ceil(abs(a1 - a0) / (PI / 32)).toInt().coerceIn(1, 200); return (1..n).map { if (it == n) to else { val a = a0 + (a1 - a0) * it / n; Nm(c.x + (r * cos(a)).roundToLong(), c.y - (r * sin(a)).roundToLong()) } } }
    fun close() { if (ring.size > 2) now += polygon(ring); ring = ArrayList() }
    fun word(w: String) { if (w.startsWith("G04") || w.isEmpty()) return; val m = Regex("(?:G(\\d+))?(?:X([-+]?[\\d.]+))?(?:Y([-+]?[\\d.]+))?(?:I([-+]?[\\d.]+))?(?:J([-+]?[\\d.]+))?(?:D(\\d+))?").matchEntire(w) ?: if (w == "M02" || w == "M00" || w == "M30") return else throw BadGerber("Not understood: ${w.take(40)}")
        val (g, x, y, i, j) = m.destructured; val d = m.groupValues[6]
        when (g.toIntOrNull()) { null, 54, 55, 74, 75, 90 -> {}; 1, 2, 3 -> mode = g.toInt(); 36 -> region = true; 37 -> { close(); region = false }; 70 -> unit = 25.4; 71 -> unit = 1.0; else -> throw BadGerber("Not understood: G$g") }
        val n = d.toIntOrNull(); if (n != null && n >= 10) { tool = n; return }; if (n != null) op = n; if (x.isEmpty() && y.isEmpty() && n == null) return
        val to = Nm(if (x.isEmpty()) at.x else number(x), if (y.isEmpty()) at.y else -number(y))
        when (op) { 2 -> { if (region) { close(); ring += to } }
            1 -> { val path = if (mode == 1) listOf(to) else arc(to, if (i.isEmpty()) 0 else number(i), if (j.isEmpty()) 0 else number(j)); if (region) { if (ring.isEmpty()) ring += at; ring += path } else { val w0 = round[tool] ?: throw BadGerber("Lines are only read with a round tool"); var a = at; for (q in path) { now += Blob.line(a, q, w0).path(); a = q } } }
            3 -> now += (tools[tool] ?: throw BadGerber("Tool D$tool is missing"))(to) }
        at = to; if (now.size > 4000) flush() }
    var k = 0; while (k < text.length) { val c = text[k]; if (c == '%') { val e = text.indexOf('%', k + 1).takeIf { it > 0 } ?: throw BadGerber("The file ends too early"); val block = text.substring(k + 1, e).replace("\n", "").replace("\r", "").split('*').filter { it.isNotEmpty() }; k = e + 1; val s = block.firstOrNull() ?: continue
            if (s.startsWith("AM")) macros[s.drop(2)] = block.drop(1) else for (q in block) when { q.startsWith("FS") -> { val m = Regex("FSLAX\\d(\\d)Y\\d(\\d)").matchEntire(q) ?: throw BadGerber("Number format not understood: $q"); decimals = m.groupValues[1].toInt() }; q == "MOMM" -> unit = 1.0; q == "MOIN" -> unit = 25.4; q.startsWith("ADD") -> define(q)
                q == "LPD" || q == "LPC" -> { flush(); dark = q == "LPD" }; q.startsWith("T") || q.startsWith("IPPOS") || q.startsWith("LN") || q.startsWith("IN") -> {}; q == "LMN" || q == "LR0" || q == "LR0.0" || q == "LS1" || q == "LS1.0" -> {}; else -> throw BadGerber("BENCH cannot read this Gerber command: ${q.take(20)}") } }
        else if (c.isWhitespace()) k++ else { val e = text.indexOf('*', k).takeIf { it > 0 } ?: throw BadGerber("The file ends too early"); word(text.substring(k, e).filter { !it.isWhitespace() || text.startsWith("G04", k) }); k = e + 1 } }
    flush(); return Seen(area) }
private fun Area0() = Area()

/** The little arithmetic that macros may use. */
private class Sum(private val e: String, private val v: Map<Int, Double>) { private var i = 0; fun all(): Double { val x = sum(); if (i < e.length) throw BadGerber("Bad sum $e"); return x }
    private fun sum(): Double { var x = term(); while (i < e.length && e[i] in "+-") { val s = e[i++]; val y = term(); x = if (s == '+') x + y else x - y }; return x }
    private fun term(): Double { var x = one(); while (i < e.length && e[i] in "xX/") { val s = e[i++]; val y = one(); x = if (s == '/') x / y else x * y }; return x }
    private fun one(): Double { while (i < e.length && e[i] == ' ') i++; if (i >= e.length) return 0.0; if (e[i] == '-') { i++; return -one() }; if (e[i] == '+') { i++; return one() }; if (e[i] == '(') { i++; val x = sum(); if (i >= e.length || e[i] != ')') throw BadGerber("Bad sum $e"); i++; return x }
        val dollar = e[i] == '$'; if (dollar) i++; val from = i; while (i < e.length && (e[i].isDigit() || e[i] == '.')) i++; val t = e.substring(from, i); while (i < e.length && e[i] == ' ') i++; return if (dollar) v[t.toIntOrNull()] ?: 0.0 else t.toDoubleOrNull() ?: throw BadGerber("Bad sum $e") } }

/** Reads an Excellon drill file in millimetres or inches with decimal points. */
fun readDrill(text: String): Seen { val size = HashMap<Int, Long>(); val out = ArrayList<Blob>(); var unit = 1.0; var tool = 0; var head = true; var at = Nm(0, 0); var plated = true; fun nm(s: String): Long { if ('.' !in s) throw BadGerber("BENCH reads drill files with decimal points only"); return (s.toDouble() * unit * MM).roundToLong() }
    for (raw in text.lineSequence()) { val l = raw.trim(); if (l.isEmpty()) continue; if (l[0] == ';') { if ("NonPlated" in l) plated = false; continue }
        if (l.startsWith("METRIC")) unit = 1.0 else if (l.startsWith("INCH")) unit = 25.4 else if (l == "%" || l == "M95") head = false
        else if (l[0] == 'T') { val m = Regex("T(\\d+)(?:.*?C([\\d.]+))?.*").matchEntire(l) ?: throw BadGerber("Not understood: ${l.take(30)}"); val n = m.groupValues[1].toInt(); if (m.groupValues[2].isNotEmpty()) size[n] = (m.groupValues[2].toDouble() * unit * MM).roundToLong(); if (!head) tool = n }
        else if (l[0] == 'X' || l[0] == 'Y') { val d = size[tool] ?: throw BadGerber("Drill T$tool has no size"); val p = l.split("G85").map { q -> val m = Regex("(?:X([-+]?[\\d.]+))?(?:Y([-+]?[\\d.]+))?").matchEntire(q) ?: throw BadGerber("Not understood: ${l.take(30)}"); at = Nm(if (m.groupValues[1].isEmpty()) at.x else nm(m.groupValues[1]), if (m.groupValues[2].isEmpty()) at.y else -nm(m.groupValues[2])); at }; out += Blob.line(p.first(), p.last(), d) }
        else if (l !in setOf("M48", "FMAT,2", "G90", "G05", "M30", "M71", "M72", "G81")) throw BadGerber("Not understood: ${l.take(30)}") }
    return Seen(area(out.map { it.path() }), out, plated) }

/**
 * Reads the finished files back and compares them with the board: the same copper on every layer, and every pin joined to exactly the
 * pins it should be joined to, going only by the copper and holes in the files. An empty list means that both agree.
 */
fun BoardView.compare(files: List<Made>): List<String> { val out = ArrayList<String>(); val seen = HashMap<Layer, List<Piece2>>(); val uf = UnionFind<Any>()
    val drills = try { files.filter { it.name.endsWith(".drl") }.map { readDrill(it.text) } } catch (e: BadGerber) { return listOf(e.message ?: "The drill file cannot be read") }
    for (l in layers) { val f = files.firstOrNull { it.label == l.label } ?: return listOf("${l.label} is missing"); val a = try { readGerber(f.text).area } catch (e: BadGerber) { return listOf("${f.name}: ${e.message}") }; val d = solid(l); val off = abs(d.minus(a).size()) + abs(a.minus(d).size()); if (off > 0.05 + 0.0005 * abs(d.size())) out += "${l.label}: ${off.short()} mm² differ from the design"
        // What the drill takes away can cut a thin piece in two.
        seen[l] = a.minus(area(drills.filter { !it.plated }.flatMap { q -> q.holes.map { it.path() } })).pieces().onEach { uf.add(it) } }
    val near = seen.mapValues { (_, p) -> Near<Piece2>(5 * MM).also { n -> p.forEach { n.add(it.box, it) } } }
    for (h in drills.filter { it.plated }.flatMap { it.holes }) { uf.add(h); for (n in near.values) for (p in n.at(h.box)) if (p.touches(h)) uf.join(h, p) }
    val want = drills.sumOf { it.holes.size }; val have = copper.count { it.hole != null }; if (want != have) out += "The drill files have $want holes and the board has $have"
    val group = HashMap<Copper, Any>(); for (c in pads) { if (!c.plated) continue; val m = c.pad!!.let { p -> Nm(c.placed!!.on(p.x, p.y).x, c.placed.on(p.x, p.y).y) }; val l = layers.firstOrNull { c.layers and it.bit != 0 } ?: continue; val p = near.getValue(l).at(c.blob.box).firstOrNull { it.touches(Blob(listOf(m), 1)) || it.touches(c.blob) }; if (p == null) out += "${c.name} has no copper in the files" else group[c] = uf.find(p) }
    // Two pads belong together in the files exactly when they belong together in the design.
    val mine = HashMap<Any, Any>(); val theirs = HashMap<Any, Copper>(); for ((c, f) in group) { val d = groups.find(c); val o = mine.put(d, f); if (o != null && o != f) out += "${name(c.net)}: ${c.name} is cut off in the files"; val q = theirs.put(f, c); if (q != null && groups.find(q) != d) out += "In the files ${c.name} touches ${q.name}" }
    return out.distinct() }
