package bench.pcb

import bench.model.Nm
import kotlin.math.*

/** The edge of a board from a DXF drawing: the largest closed line, and the circles in it as screw holes. */
class Drawn(val outline: List<Nm>, val holes: List<Pair<Nm, Long>>, /** What was left out, for the person. */ val note: String?)

/** Reads LINE, ARC, CIRCLE and LWPOLYLINE of an ASCII DXF. Drawings without a unit count as millimetres. */
fun readDxf(text: String): Drawn { require(text.length < 20_000_000) { "This drawing is too large" }; val l = text.split('\n'); val codes = ArrayList<Pair<Int, String>>(); var i = 0; while (i + 1 < l.size) { codes += (l[i].trim().toIntOrNull() ?: throw IllegalArgumentException("This is not a text DXF file")) to l[i + 1].trim(); i += 2 }
    val u = codes.indexOfFirst { it.second == "\$INSUNITS" }.let { if (it < 0) null else codes.getOrNull(it + 1)?.second?.toIntOrNull() }; val k = when (u) { 1 -> 25.4; 5 -> 10.0; 6 -> 1000.0; else -> 1.0 }
    fun nm(x: Double, y: Double): Nm { require(abs(x * k) < 2000 && abs(y * k) < 2000) { "This drawing is larger than two metres" }; return Nm(mm(x * k), -mm(y * k)) }
    val open = ArrayList<List<Nm>>(); val closed = ArrayList<List<Nm>>(); val circles = ArrayList<Pair<Nm, Long>>(); val skipped = sortedSetOf<String>(); val from = codes.indexOfFirst { it == 2 to "ENTITIES" }; require(from >= 0) { "This drawing has no lines" }
    fun arc(c: Nm, r: Double, a0: Double, sweep: Double): List<Nm> { val n = ceil(abs(sweep) / (PI / 24)).toInt().coerceIn(1, 96); return (0..n).map { val a = a0 + sweep * it / n; Nm(c.x + (r * cos(a)).roundToLong(), c.y - (r * sin(a)).roundToLong()) } }
    var q = from + 1; while (q < codes.size) { val (c, name) = codes[q]; if (c != 0) { q++; continue }; if (name == "ENDSEC") break; val e = (q + 1 until codes.size).firstOrNull { codes[it].first == 0 } ?: codes.size; val part = codes.subList(q + 1, e); q = e; fun v(n: Int) = part.firstOrNull { it.first == n }?.second?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0
        when (name) { "LINE" -> open += listOf(nm(v(10), v(20)), nm(v(11), v(21))); "CIRCLE" -> circles += nm(v(10), v(20)) to mm(v(40) * k * 2); "ARC" -> { val s = (v(51) - v(50)).mod(360.0).let { if (it == 0.0) 360.0 else it }; open += arc(nm(v(10), v(20)), mm(v(40) * k).toDouble(), v(50) * PI / 180, s * PI / 180) }
            "LWPOLYLINE" -> { val pts = ArrayList<Triple<Double, Double, Double>>(); for ((n, t) in part) { val d = t.toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue; when (n) { 10 -> pts += Triple(d, 0.0, 0.0); 20 -> if (pts.isNotEmpty()) pts[pts.size - 1] = pts.last().copy(second = d); 42 -> if (pts.isNotEmpty()) pts[pts.size - 1] = pts.last().copy(third = d) } }
                val shut = part.firstOrNull { it.first == 70 }?.second?.toIntOrNull()?.and(1) == 1; val out = ArrayList<Nm>(); val n = pts.size; for (j in 0 until if (shut) n else n - 1) { val a = pts[j]; val b = pts[(j + 1) % n]; val p = nm(a.first, a.second); val r = nm(b.first, b.second); if (a.third == 0.0 || p == r) { out += p; if (j == n - 2 && !shut) out += r } else { // The bulge is the tangent of a quarter of the angle of the arc.
                    val t = 4 * atan(a.third); val d = p.far(r); val rad = d / 2 / sin(t / 2); val mx = (p.x + r.x) / 2.0; val my = (p.y + r.y) / 2.0; val h = rad * cos(t / 2); val ux = (r.x - p.x) / d; val uy = (r.y - p.y) / d; val c0 = Nm((mx + uy * h).roundToLong(), (my - ux * h).roundToLong()); val a0 = atan2(-(p.y - c0.y).toDouble(), (p.x - c0.x).toDouble()); out += arc(c0, abs(rad), a0, t).let { if (j == n - 2 && !shut) it else it.dropLast(1) } } }; if (shut) closed += out else if (out.size > 1) open += out }
            else -> skipped += name } }
    require(open.size <= 20_000) { "This drawing has more than 20,000 loose lines" }; return edgeOf(open, closed, circles, skipped) }

/** The edge of a board from loose lines: the largest closed line, with the circles inside it as holes. */
internal fun edgeOf(open: ArrayList<List<Nm>>, closed: ArrayList<List<Nm>>, circles: List<Pair<Nm, Long>>, skipped: Collection<String>): Drawn {
    // Lines that meet end to end become one.
    val near = 20_000.0; while (open.isNotEmpty()) { var c = open.removeAt(open.size - 1); while (c.first().far(c.last()) > near) { val j = open.indexOfFirst { it.first().far(c.last()) <= near || it.last().far(c.last()) <= near }; if (j < 0) break; val n = open.removeAt(j); c = c + (if (n.first().far(c.last()) <= near) n else n.reversed()).drop(1) }; if (c.size > 3 && c.first().far(c.last()) <= near) closed += c.dropLast(1) }
    val best = closed.maxByOrNull { abs(polygon(it).turn()) }; if (best == null) { val c = circles.maxByOrNull { it.second } ?: throw IllegalArgumentException("No closed line was found in this drawing"); return Drawn((0 until 96).map { val a = 2 * PI * it / 96; Nm(c.first.x + (c.second / 2.0 * cos(a)).roundToLong(), c.first.y - (c.second / 2.0 * sin(a)).roundToLong()) }, circles - c, null) }
    val ring = polygon(best); return Drawn(BoardEdit.tidy(best), circles.filter { ring.holds(it.first) && it.second in mm(0.3)..mm(50.0) }, listOfNotNull(if (closed.size > 1) "${closed.size - 1} inner shapes that are not circles" else null, if (skipped.isNotEmpty()) skipped.joinToString(" and ") else null).joinToString(" and ").ifEmpty { null }) }
