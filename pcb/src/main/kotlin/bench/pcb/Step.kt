package bench.pcb

import bench.model.*
import java.util.Locale
import kotlin.math.*

/** A corner in millimetres, y upwards, and how the edge goes on from it: straight, or on an arc around [mid]. */
private class Turn(val x: Double, val y: Double, val mid: Pair<Double, Double>? = null, val left: Boolean = true)

/**
 * The finished board as solid bodies for a CAD program (STEP, ISO 10303-21, AP214), in millimetres: the board with its holes, and for every
 * part a plain body of the right place, size and height. The underside of the board lies at height 0.
 */
fun BoardView.step(paint: Int = layout.paint): String { val f = StepFile(project.name); val high = THICK.toDouble(); val o = outline ?: throw IllegalArgumentException("The board has no edge yet")
    val drills = copper.mapNotNull { it.hole }.distinctBy { it.core to it.r }; fun x(n: Nm) = n.x / 1e6
        fun y(n: Nm) = -n.y / 1e6
        val edge = polygon(o)
    // Holes that touch each other or the edge are cut out as polygons. All others stay true circles.
    val odd = drills.filter { h -> drills.any { it !== h && it.gap(h) <= 1000 } || !edge.holds(h.middle()) || o.indices.any { Blob(listOf(o[it], o[(it + 1) % o.size]).distinct(), 0).gap(h) <= 1000 } }; val clean = drills - odd.toSet()
    fun loop(p: List<Nm>, ccw: Boolean): List<Turn> { val t = p.map { Turn(x(it), y(it)) }; val s = t.indices.sumOf { val a = t[it]; val b = t[(it + 1) % t.size]; a.x * b.y - b.x * a.y }; return if ((s > 0) == ccw) t else t.reversed() }
    fun round(h: Blob): List<Turn> { val a = h.core.first(); val b = h.core.last(); val r = h.r / 1e6; val l = a.far(b); val ux = if (l == 0.0) 1.0 else (b.x - a.x) / l; val uy = if (l == 0.0) 0.0 else -(b.y - a.y) / l
        // Around a hole the material lies on the left, so it is walked clockwise.
        val p = Turn(x(a) - uy * r, y(a) + ux * r); val q = Turn(x(b) - uy * r, y(b) + ux * r, x(b) to y(b), false); val s = Turn(x(b) + uy * r, y(b) - ux * r); val t = Turn(x(a) + uy * r, y(a) - ux * r, x(a) to y(a), false)
        return if (l == 0.0) listOf(Turn(p.x, p.y, x(a) to y(a), false), t) else listOf(p, q, s, t) }
    val board = area(listOf(edge)).let { a -> if (odd.isEmpty()) a else a.minus(area(odd.map { it.path() }).join()) }.pieces()
    for ((i, b) in board.withIndex()) f.solid(if (i == 0) "Board" else "Board ${i + 1}", listOf(loop(b.outline.points(), true)) + b.holes.map { loop(it.points(), false) } + clean.filter { b.outline.holds(it.middle()) && b.holes.none { h -> h.holds(it.middle()) } }.map(::round), 0.0, high, paint)
    for (p in placed) { val b = p.fp.body; val t = p.fp.tall; if (t <= 0 || b.w <= 0 || b.h <= 0) continue; val c = p.on(b).map { Turn(x(it), y(it)) }; val r = max(b.w, b.h) / 2e6; val m = (c[0].x + c[2].x) / 2 to (c[0].y + c[2].y) / 2
        val l = if (p.fp.round) listOf(Turn(m.first + r, m.second, m), Turn(m.first - r, m.second, m)) else loop(p.on(b), true); f.solid(p.part.refDes, listOf(l), if (p.at.bottom) -t else high, if (p.at.bottom) 0.0 else high + t, 0x35383D) }
    return f.text() }

/** Writes upright bodies: loops of lines and arcs, pulled up from one height to another. */
private class StepFile(val name: String) { private val out = StringBuilder(); private var n = 0; private val solids = ArrayList<Int>(); private val styles = ArrayList<Int>()
    private fun put(s: String): Int { out.append('#').append(++n).append('=').append(s).append(";\n"); return n }
    private fun v(d: Double) = String.format(Locale.ROOT, "%.6f", if (abs(d) < 5e-7) 0.0 else d)
    private fun said(s: String) = "'" + s.filter { it in ' '..'~' }.replace("\\", "\\\\").replace("'", "''").take(80) + "'"
    private fun l(ids: Iterable<Int>) = ids.joinToString(",", "(", ")") { "#$it" }
    private fun point(x: Double, y: Double, z: Double) = put("CARTESIAN_POINT('',(${v(x)},${v(y)},${v(z)}))")
    private fun way(x: Double, y: Double, z: Double) = put("DIRECTION('',(${v(x)},${v(y)},${v(z)}))")
    private val up = way(0.0, 0.0, 1.0); private val down = way(0.0, 0.0, -1.0); private val along = way(1.0, 0.0, 0.0)
    private fun axes(p: Int, z: Int, x: Int) = put("AXIS2_PLACEMENT_3D('',#$p,#$z,#$x)")
    private fun corner(x: Double, y: Double, z: Double) = point(x, y, z).let { it to put("VERTEX_POINT('',#$it)") }
    private fun line(a: Pair<Int, Int>, b: Pair<Int, Int>, dx: Double, dy: Double, dz: Double): Int { val k = sqrt(dx * dx + dy * dy + dz * dz); return put("EDGE_CURVE('',#${a.second},#${b.second},#${put("LINE('',#${a.first},#${put("VECTOR('',#${way(dx / k, dy / k, dz / k)},1.)")})")},.T.)") }
    private fun face(surface: Int, same: Boolean, loops: List<List<Pair<Int, Boolean>>>) = put("ADVANCED_FACE('',${l(loops.mapIndexed { i, e -> put("${if (i == 0) "FACE_OUTER_BOUND" else "FACE_BOUND"}('',#${put("EDGE_LOOP('',${l(e.map { (c, f) -> put("ORIENTED_EDGE('',*,*,#$c,.${if (f) "T" else "F"}.)") })})")},.T.)") })},#$surface,.${if (same) "T" else "F"}.)")

    fun solid(what: String, loops: List<List<Turn>>, z0: Double, z1: Double, rgb: Int) { val faces = ArrayList<Int>(); val low = ArrayList<List<Pair<Int, Boolean>>>(); val high = ArrayList<List<Pair<Int, Boolean>>>()
        for (p in loops) { val k = p.size; val a = p.map { corner(it.x, it.y, z0) }; val b = p.map { corner(it.x, it.y, z1) }; val post = p.indices.map { line(a[it], b[it], 0.0, 0.0, 1.0) }
            fun edges(c: List<Pair<Int, Int>>, z: Double) = p.indices.map { i -> val s = p[i]; val e = p[(i + 1) % k]; val m = s.mid; if (m == null) line(c[i], c[(i + 1) % k], e.x - s.x, e.y - s.y, 0.0) else put("EDGE_CURVE('',#${c[i].second},#${c[(i + 1) % k].second},#${put("CIRCLE('',#${axes(point(m.first, m.second, z), up, along)},${v(hypot(s.x - m.first, s.y - m.second))})")},.${if (s.left) "T" else "F"}.)") }
            val e0 = edges(a, z0); val e1 = edges(b, z1); low += e0.reversed().map { it to false }; high += e1.map { it to true }
            for (i in p.indices) { val j = (i + 1) % k; val s = p[i]; val m = s.mid; val e = p[j]; val h = hypot(e.x - s.x, e.y - s.y); val surface = if (m == null) put("PLANE('',#${axes(a[i].first, way((e.y - s.y) / h, -(e.x - s.x) / h, 0.0), way((e.x - s.x) / h, (e.y - s.y) / h, 0.0))})") else put("CYLINDRICAL_SURFACE('',#${axes(point(m.first, m.second, z0), up, along)},${v(hypot(s.x - m.first, s.y - m.second))})")
                faces += face(surface, m == null || s.left, listOf(listOf(e0[i] to true, post[j] to true, e1[i] to false, post[i] to false))) } }
        faces += face(put("PLANE('',#${axes(point(0.0, 0.0, z0), down, along)})"), true, low); faces += face(put("PLANE('',#${axes(point(0.0, 0.0, z1), up, along)})"), true, high)
        val id = put("MANIFOLD_SOLID_BREP(${said(what)},#${put("CLOSED_SHELL('',${l(faces)})")})"); solids += id; fun c(s: Int) = v((rgb shr s and 255) / 255.0)
        styles += put("STYLED_ITEM('',(#${put("PRESENTATION_STYLE_ASSIGNMENT((#${put("SURFACE_STYLE_USAGE(.BOTH.,#${put("SURFACE_SIDE_STYLE('',(#${put("SURFACE_STYLE_FILL_AREA(#${put("FILL_AREA_STYLE('',(#${put("FILL_AREA_STYLE_COLOUR('',#${put("COLOUR_RGB('',${c(16)},${c(8)},${c(0)})")})")}))")})")}))")})")}))")}),#$id)") }

    fun text(): String { val app = put("APPLICATION_CONTEXT('automotive design')"); put("APPLICATION_PROTOCOL_DEFINITION('international standard','automotive_design',2000,#$app)"); val product = put("PRODUCT(${said(name)},${said(name)},'',(#${put("PRODUCT_CONTEXT('',#$app,'mechanical')")}))"); put("PRODUCT_RELATED_PRODUCT_CATEGORY('part',\$,(#$product))")
        val shape = put("PRODUCT_DEFINITION_SHAPE('','',#${put("PRODUCT_DEFINITION('design','',#${put("PRODUCT_DEFINITION_FORMATION('','',#$product)")},#${put("PRODUCT_DEFINITION_CONTEXT('part definition',#$app,'design')")})")})")
        val mm = put("(LENGTH_UNIT()NAMED_UNIT(*)SI_UNIT(.MILLI.,.METRE.))"); val rad = put("(NAMED_UNIT(*)PLANE_ANGLE_UNIT()SI_UNIT(\$,.RADIAN.))"); val sr = put("(NAMED_UNIT(*)SI_UNIT(\$,.STERADIAN.)SOLID_ANGLE_UNIT())"); val near = put("UNCERTAINTY_MEASURE_WITH_UNIT(LENGTH_MEASURE(1.E-05),#$mm,'distance_accuracy_value','')")
        val space = put("(GEOMETRIC_REPRESENTATION_CONTEXT(3)GLOBAL_UNCERTAINTY_ASSIGNED_CONTEXT((#$near))GLOBAL_UNIT_ASSIGNED_CONTEXT((#$mm,#$rad,#$sr))REPRESENTATION_CONTEXT('',''))"); val whole = put("ADVANCED_BREP_SHAPE_REPRESENTATION('',${l(solids + axes(point(0.0, 0.0, 0.0), up, along))},#$space)"); put("SHAPE_DEFINITION_REPRESENTATION(#$shape,#$whole)"); put("MECHANICAL_DESIGN_GEOMETRIC_PRESENTATION_REPRESENTATION('',${l(styles)},#$space)")
        return "ISO-10303-21;\nHEADER;\nFILE_DESCRIPTION(('Board from BENCH, plain bodies for the parts'),'2;1');\nFILE_NAME(${said("$name.step")},'',(''),(''),'BENCH','BENCH','');\nFILE_SCHEMA(('AUTOMOTIVE_DESIGN { 1 0 10303 214 1 1 1 1 }'));\nENDSEC;\nDATA;\n$out" + "ENDSEC;\nEND-ISO-10303-21;\n" } }
