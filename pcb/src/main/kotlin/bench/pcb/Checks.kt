package bench.pcb

import bench.model.*
import kotlin.math.*

/** Something about the board that is wrong, or that a person must look at. [key] stays the same while the fault does, so a written reason stays with it. */
class Fault(val kind: Kind, val say: String, val at: Nm?, val key: String, val parts: Set<PartId> = emptySet()) {
    enum class Kind(val label: String, /** Whether it holds back the files for the maker. */ val stops: Boolean) {
        OUTLINE("Board edge", true), SHORT("Short circuit", true), GAP("Too close", true), OPEN("Not connected", true), WIDTH("Track too thin", true), HOLE("Hole or via", true), EDGE("Too near the edge", true), OVERLAP("Parts overlap", true), SIDE("Wrong side", true), MISSING("Not on the board", true),
        LOOK("Please check", false) }
}
/** The faults that still hold back the files: neither repaired nor excused with a reason. */
fun List<Fault>.open(l: PcbLayout) = filter { it.kind.stops && l.excused[it.key].isNullOrBlank() }

private const val SLACK = 1_000.0 // One micrometre, for rounding.
/** A millimetre value as people write it. */ fun Double.short() = (this * 1000).roundToLong().let { "${it / 1000}.${"%03d".format(abs(it % 1000))}" }.trimEnd('0').trimEnd('.')
fun Long.show() = mm().short() + " mm"

fun BoardView.faults(): List<Fault> { val out = LinkedHashMap<String, Fault>(); val r = rules
    fun add(k: Fault.Kind, say: String, at: Nm?, ids: List<String>, parts: Set<PartId> = emptySet()) { val key = k.name + ":" + ids.sorted().joinToString(","); if (key !in out) out[key] = Fault(k, say, at, key, parts) }
    fun ids(c: Copper) = if (c.kind == Copper.Kind.HOLE && c.placed != null) c.id + "/hole" else c.id
        fun who(vararg c: Copper) = c.mapNotNullTo(HashSet()) { it.placed?.part?.id }
    val edge = outline; val walls = edge?.indices?.map { i -> Blob(listOf(edge[i], edge[(i + 1) % edge.size]).distinct(), 0) }.orEmpty(); val ring = edge?.let(::polygon)
    if (edge == null) add(Fault.Kind.OUTLINE, "The board has no edge yet", null, listOf("none")) else if (abs(area(listOf(ring!!)).join().size()) < abs(area(listOf(ring)).size()) * 0.999 || crosses(edge)) add(Fault.Kind.OUTLINE, "The board edge crosses itself", edge[0], listOf("cross"))
    for (p in waiting) add(Fault.Kind.MISSING, "${p.refDes} is in the schematic but not on the board", null, listOf(p.id.v), setOf(p.id))
    if (layers.size == 1) for (p in placed) if (!p.at.bottom && p.fp.pads.any { !it.through }) add(Fault.Kind.SIDE, "${p.part.refDes} is a surface part on top, but the only copper is below. Flip it to the bottom", p.at.at, listOf(p.part.id.v), setOf(p.part.id))

    val index = copper.withIndex().associate { (i, c) -> c to i }
    for (a in copper) { val i = index.getValue(a)
        for (b in grid.at(a.blob.box.grow(r.gap))) { if (index.getValue(b) <= i || a.layers and b.layers == 0) continue
            // The pads of one part are as far apart as its maker made them.
            if (a.placed != null && a.placed === b.placed || a.kind == Copper.Kind.TRACK && b.kind == Copper.Kind.TRACK && a.id == b.id) continue
            if (a.plated && b.plated && a.net == b.net && (a.net != null || a.kind != Copper.Kind.PAD || b.kind != Copper.Kind.PAD)) continue
            if (!a.plated && !b.plated) continue
            val g = a.blob.gap(b.blob); if (g >= r.gap - SLACK) continue; val at = middle(a, b)
            if (g <= 0 && a.plated && b.plated) add(Fault.Kind.SHORT, "${name(a.net)} touches ${name(b.net)}: ${a.name} and ${b.name}", at, listOf(ids(a), ids(b)), who(a, b)) else add(Fault.Kind.GAP, "${a.name} is ${(max(g, 0.0) / MM).short()} mm from ${b.name}. The rule is ${r.gap.show()}", at, listOf(ids(a), ids(b)), who(a, b)) } }

    val holes = copper.filter { it.hole != null }; val near = Near<Copper>().also { n -> holes.forEach { n.add(it.hole!!.box, it) } }
    for (a in holes) for (b in near.at(a.hole!!.box.grow(r.holes))) if (index.getValue(b) > index.getValue(a) && (a.placed == null || a.placed !== b.placed)) { val g = a.hole.gap(b.hole!!); if (g < r.holes - SLACK) add(Fault.Kind.HOLE, "The holes of ${a.name} and ${b.name} are ${(max(g, 0.0) / MM).short()} mm apart. The drill needs ${r.holes.show()}", middle(a, b), listOf(ids(a), ids(b)), who(a, b)) }
    for (v in layout.vias) { val c = (v.diameter - v.drill) / 2; if (v.drill < r.hole) add(Fault.Kind.HOLE, "A via hole of ${v.drill.show()} is smaller than ${r.hole.show()}", v.at, listOf(v.id)) else if (c < r.ring) add(Fault.Kind.HOLE, "A via has only ${c.show()} of copper around its hole. The rule is ${r.ring.show()}", v.at, listOf(v.id)) }
    for (p in placed) for (d in p.fp.pads) if (d.through && d.plated) { val c = min(d.w - d.hw, d.h - d.hh) / 2; if (c < r.ring) add(Fault.Kind.HOLE, "${p.part.refDes} pad ${d.number} has only ${c.show()} of copper around its hole. The rule is ${r.ring.show()}", p.on(d.x, d.y), listOf(p.part.id.v), setOf(p.part.id)) }
    for (t in layout.tracks) if (t.width < r.thin) add(Fault.Kind.WIDTH, "A track is ${t.width.show()} wide. The thinnest allowed is ${r.thin.show()}", t.points[0], listOf(t.id))

    if (ring != null) { val far = Near<Blob>(5 * MM).also { n -> walls.forEach { n.add(it.box, it) } }
        for (c in copper) { val m = c.blob.middle(); if (!ring.holds(m)) { if (c.placed != null) add(Fault.Kind.EDGE, "${c.placed.part.refDes} is not on the board", c.placed.at.at, listOf(c.placed.part.id.v), who(c)) else add(Fault.Kind.EDGE, "${c.name.replaceFirstChar { it.uppercase() }} runs off the board", m, listOf(c.id)) }
            else { val g = far.at(c.blob.box.grow(r.edge)).minOfOrNull { it.gap(c.blob) } ?: continue; if (g < r.edge - SLACK) add(Fault.Kind.EDGE, "${c.name.replaceFirstChar { it.uppercase() }} is ${(max(g, 0.0) / MM).short()} mm from the edge. The rule is ${r.edge.show()}", m, listOf(ids(c)), who(c)) } } }
    val yards = Near<Placed>(10 * MM); for (p in placed) { for (q in yards.at(p.yard.box)) if ((q.at.bottom == p.at.bottom) && p.yard.gap(q.yard) <= -0.0 && overlap(p, q)) add(Fault.Kind.OVERLAP, "${p.part.refDes} and ${q.part.refDes} are in the same place", p.at.at, listOf(p.part.id.v, q.part.id.v), setOf(p.part.id, q.part.id)); yards.add(p.yard.box, p) }
    for (g in guides) add(Fault.Kind.OPEN, "${name(g.net)}: ${g.from.name} still has to be joined to ${g.to.name}", Nm((g.a.x + g.b.x) / 2, (g.a.y + g.b.y) / 2), listOf(ids(g.from), ids(g.to)), who(g.from, g.to))

    for (p in placed) { val w = mapOf(Trust.CHECK to p.fp.trust.say, Trust.LEADS to null)[p.fp.trust]; if (w != null) add(Fault.Kind.LOOK, "${p.part.refDes}, ${p.fp.id}: $w", p.at.at, listOf("fp", p.part.id.v), setOf(p.part.id))
        if (p.def.pinoutSource == null && p.def.packages.isNotEmpty() && p.pins.size > 2) add(Fault.Kind.LOOK, "${p.part.refDes}, ${p.def.name}: its pin numbers were not compared with a second source. Compare them with the datasheet", p.at.at, listOf("pins", p.part.id.v), setOf(p.part.id)) }
    highest()?.let { (n, v) -> add(Fault.Kind.LOOK, "$n carries up to ${v.roundToInt()} V, which can kill. BENCH does not check the distances that such a board needs. Do not build it without someone who knows the safety rules", null, listOf("mains")) }
    return out.values.sortedBy { it.kind.ordinal } }

private fun middle(a: Copper, b: Copper): Nm { val s = if (a.kind == Copper.Kind.TRACK) b else a; return s.blob.middle() }
private fun overlap(p: Placed, q: Placed) = area(listOf(polygon(p.yard.core))).both(area(listOf(polygon(q.yard.core)))).size() > 1e-3
private fun crosses(o: List<Nm>): Boolean { if (o.size > 400) return false; for (i in o.indices) for (k in i + 2 until o.size) if (!(i == 0 && k == o.size - 1) && Blob.between(o[i], o[(i + 1) % o.size], o[k], o[(k + 1) % o.size]) == 0.0) return true; return false }

/** The highest voltage of a source in the circuit when it is above what is safe to touch: 60 V, or an amplitude above 42 V. */
private fun BoardView.highest(): Pair<String, Double>? = project.circuit.parts.values.filter { it.definition.v in SOURCES }.mapNotNull { p -> val d = lib.of(project.circuit, p) ?: return@mapNotNull null
    // A waveform such as SINE(0 325 50) says its voltages first; after them come times.
    val v = d.fields.flatMap { f -> val t = p.values[f.key] ?: f.default; when (f.unit) { "V" -> listOf(t); "text" -> t.uppercase().split(' ', '(', ')', ',').filter { it.isNotEmpty() }.let { w -> if (w.any { Units.parse(it) == null }) w.filter { Units.parse(it) != null }.take(2) else w.take(1) }; else -> emptyList() } }.mapNotNull { Units.parse(it)?.value }.maxOfOrNull { abs(it) } ?: return@mapNotNull null; p.refDes to v }.maxByOrNull { it.second }?.takeIf { it.second > 42.5 }

/** The current in amperes that warms an outside track by [rise] degrees, from the formula of IPC-2221 for copper 35 micrometres thick. Inner tracks cool worse and carry half. */
fun trackAmps(width: Long, inner: Boolean = false, rise: Double = 10.0): Double { val mils2 = width.mm() * 0.035 / 0.0254 / 0.0254; return (if (inner) 0.024 else 0.048) * rise.pow(0.44) * mils2.pow(0.725) }
/** Resistance in ohms of a copper track at 20 degrees. */
fun trackOhms(width: Long, long: Double) = 1.72e-8 * (long / 1e9) / (width / 1e9 * 35e-6)
