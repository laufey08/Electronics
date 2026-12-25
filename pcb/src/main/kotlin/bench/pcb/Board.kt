package bench.pcb

import bench.model.*
import kotlin.math.*

/** A copper layer. The board is seen from above, so the bottom side is seen through it, as in every board program. */
enum class Layer(val id: String, val label: String) { FRONT("F", "Top copper"), IN1("1", "Inner copper 1"), IN2("2", "Inner copper 2"), BACK("B", "Bottom copper"); val bit get() = 1 shl ordinal }
fun layer(id: String) = Layer.entries.firstOrNull { it.id == id }
val PcbLayout.layers get() = when (copperLayers) { 1 -> listOf(Layer.BACK); 4 -> Layer.entries.toList(); else -> listOf(Layer.FRONT, Layer.BACK) }

/** What a board maker can do, and what this board uses. All in nanometres. */
class Rules(private val m: Map<String, Long>) {
    private fun v(k: String) = m[k] ?: START.getValue(k)
    /** By its key in [LABELS]. */ operator fun get(k: String) = v(k)
    /** Between copper of different nets. */ val gap get() = v("gap"); /** A normal track. */ val track get() = v("track"); /** Tracks of ground and supplies. */ val power get() = max(v("power"), track); val thin get() = v("thin")
    val viaHole get() = v("viaHole"); val via get() = v("via"); /** Copper around a hole. */ val ring get() = v("ring"); val hole get() = v("hole"); /** Between the edges of two holes. */ val holes get() = v("holes"); /** Copper to the edge of the board. */ val edge get() = v("edge")
    /** How far the opening in the paint goes beyond a pad. */ val mask get() = v("mask"); val spoke get() = v("spoke"); val name get() = PRESETS.entries.firstOrNull { (_, p) -> p.rules.all { (k, x) -> v(k) == x } }?.key
    fun width(net: Net?): Long = net?.let { m["w:" + it.id.v] } ?: if (net != null && net.isPower()) power else track
    companion object {
        class Preset(val rules: Map<String, Long>, val note: String)
        private fun of(vararg p: Pair<String, Double>) = p.associate { it.first to mm(it.second) }
        val START = of("gap" to 0.25, "track" to 0.3, "power" to 0.6, "thin" to 0.2, "viaHole" to 0.4, "via" to 0.8, "ring" to 0.2, "hole" to 0.3, "holes" to 0.3, "edge" to 0.4, "mask" to 0.05, "spoke" to 0.4)
        val PRESETS = linkedMapOf(
            "Easy" to Preset(START, "Easy to solder, with room to spare for makers of cheap boards. Compare it with your maker's page before you order."),
            "Etched at home" to Preset(of("gap" to 0.4, "track" to 0.6, "power" to 1.0, "thin" to 0.4, "viaHole" to 0.8, "via" to 1.8, "ring" to 0.4, "hole" to 0.7, "holes" to 0.6, "edge" to 0.8, "mask" to 0.1, "spoke" to 0.6), "For boards made with transfer paper or a small mill. A via is a wire soldered on both sides."),
            "Fine" to Preset(of("gap" to 0.16, "track" to 0.2, "power" to 0.4, "thin" to 0.16, "viaHole" to 0.3, "via" to 0.7, "ring" to 0.18, "hole" to 0.3, "holes" to 0.25, "edge" to 0.4, "mask" to 0.05, "spoke" to 0.3), "For chips with pins 0.5 mm apart. Chosen to stay within what JLCPCB and OSH Park listed for two layers in December 2026. Limits change, so compare jlcpcb.com/capabilities or docs.oshpark.com before you order."))
        /** Every rule with its name for people and its sensible limits in millimetres. */
        val LABELS = linkedMapOf("gap" to "Gap between copper", "track" to "Normal track", "power" to "Supply track", "thin" to "Thinnest track allowed", "viaHole" to "Via hole", "via" to "Via copper", "ring" to "Copper around holes", "hole" to "Smallest hole", "holes" to "Between two holes", "edge" to "Copper to board edge", "mask" to "Paint opening around pads", "spoke" to "Spokes to a copper area")
    }
}
val PcbLayout.rule get() = Rules(rules)
fun Net.isPower() = name == GROUND || Regex("(?i)(gnd|vcc|vdd|vss|vee|v[+-]|[+-]?\\d+(\\.\\d+)?v\\d*|vin|vbat|vbus|vmot|vs|\\+.*)").matches(name)

/** A part on the board, with its pads where they really are. */
class Placed(val part: Part, val def: PartDefinition, val fp: Footprint, val at: PcbPart) {
    private val a = at.rotMilliDeg / 1000.0 * PI / 180; private val c = cos(a).let { if (abs(it) < 1e-12) 0.0 else it }; private val s = sin(a).let { if (abs(it) < 1e-12) 0.0 else it }
    /** From the part to the board. A part on the bottom is turned over left to right. Turning counts against the clock. */
    fun on(x: Long, y: Long): Nm { val u = (if (at.bottom) -x else x).toDouble(); val v = y.toDouble(); return Nm(at.at.x + (u * c + v * s).roundToLong(), at.at.y + (v * c - u * s).roundToLong()) }
    fun on(b: Box) = listOf(on(b.l, b.t), on(b.r, b.t), on(b.r, b.b), on(b.l, b.b))
    fun blob(p: Pad): Blob = shape(p.x, p.y, p.w, p.h, p.form)
        fun hole(p: Pad): Blob = shape(p.x, p.y, p.hw, p.hh, Form.ROUND)
    private fun shape(x: Long, y: Long, w: Long, h: Long, form: Form): Blob { fun box(dx: Long, dy: Long, r: Long) = Blob(listOf(on(x - dx, y - dy), on(x + dx, y - dy), on(x + dx, y + dy), on(x - dx, y + dy)), r)
        val m = min(w, h)
        return when (form) { Form.RECT -> box(w / 2, h / 2, 0); Form.SOFT -> (min(m / 4, mm(0.25))).let { box(w / 2 - it, h / 2 - it, it) }; Form.ROUND -> if (w == h) Blob(listOf(on(x, y)), w / 2) else if (w > h) Blob(listOf(on(x - (w - h) / 2, y), on(x + (w - h) / 2, y)), h / 2) else Blob(listOf(on(x, y - (h - w) / 2), on(x, y + (h - w) / 2)), w / 2) } }
    val yard = Blob(on(fp.yard), 0); val side get() = if (at.bottom) Layer.BACK else Layer.FRONT; fun side(d: Pad) = if (at.bottom != d.far) Layer.BACK else Layer.FRONT
    val pins: Map<String, TerminalId?> = def.physical(part).pads
}
/** One piece of copper. [index] counts within the track it is a part of. */
class Copper(val kind: Kind, val id: String, val index: Int, val blob: Blob, val layers: Int, val net: NetId?, val hole: Blob? = null, val plated: Boolean = true, val placed: Placed? = null, val pad: Pad? = null) { enum class Kind { PAD, TRACK, VIA, HOLE }
    val name get() = when (kind) { Kind.PAD -> "${placed!!.part.refDes} pad ${pad!!.number}"; Kind.TRACK -> "a track"; Kind.VIA -> "a via"; Kind.HOLE -> placed?.let { "a hole of ${it.part.refDes}" } ?: "a screw hole" } }

/** A connection that is still missing, from one piece of copper to another. */
class Guide(val net: NetId, val a: Nm, val b: Nm, val from: Copper, val to: Copper) { val long get() = a.far(b) }

/** Everything on the board of a project, worked out from the saved layout. */
class BoardView(val project: Project, val lib: PartSource, /** Copper areas, if they are already filled. */ val fills: List<Fill> = emptyList()) {
    val layout = project.pcb; val layers = layout.layers; val rules = layout.rule; private val all = layers.sumOf { it.bit }
    val nets: Map<NetId, Net> = project.circuit.nets.filterValues { it.sheet == Sheet.ROOT }; private val netOf = HashMap<PinRef, NetId>().also { m -> nets.values.forEach { n -> n.pins.forEach { p -> m[p] = n.id } } }
    fun net(pin: PinRef) = netOf[pin]
    val placed: List<Placed> = layout.parts.mapNotNull { a -> val part = project.circuit.parts[a.part] ?: return@mapNotNull null; val def = lib.of(project.circuit, part) ?: return@mapNotNull null; Placed(part, def, Footprints.of(def, part) ?: return@mapNotNull null, a) }
    val byPart = placed.associateBy { it.part.id }
    /** Parts of the drawing that still have to go on the board. */
    val waiting: List<Part> = boardParts(project, lib).filter { it.id !in byPart }
    val pads: List<Copper> = placed.flatMap { p -> p.fp.pads.map { d -> val t = p.pins[d.number]; if (!d.plated) Copper(Copper.Kind.HOLE, p.part.id.v, 0, p.hole(d), all, null, p.hole(d), false, p, d) else Copper(Copper.Kind.PAD, p.part.id.v + "/" + d.number, 0, p.blob(d), if (d.through) all else p.side(d).bit, t?.let { netOf[PinRef(p.part.id, it)] }, if (d.through) p.hole(d) else null, true, p, d) } }
    private val laid: List<Copper> = layout.tracks.flatMap { t -> val l = layer(t.layer) ?: return@flatMap emptyList(); if (l !in layers) emptyList() else (0 until t.points.size - 1).map { i -> Copper(Copper.Kind.TRACK, t.id, i, Blob.line(t.points[i], t.points[i + 1], t.width), l.bit, t.net) } } +
        layout.holes.map { h -> Copper(Copper.Kind.HOLE, h.id, 0, Blob.disc(h.at, h.drill), all, null, Blob.disc(h.at, h.drill), false) } + layout.vias.map { v -> Copper(Copper.Kind.VIA, v.id, 0, Blob.disc(v.at, v.diameter), all, v.net, Blob.disc(v.at, v.drill)) }
    private val near = Near<Copper>().also { n -> pads.forEach { n.add(it.blob.box, it) } }
    /** Tracks and vias belong to the net of the pads they touch. Only copper that touches none, or several, keeps the net it was drawn with. */
    val copper: List<Copper> = run { val n = Near<Copper>(); (pads + laid).forEach { n.add(it.blob.box, it) }; val uf = UnionFind<Copper>(); laid.forEach { a -> uf.add(a); n.at(a.blob.box).forEach { b -> if (b !== a && a.layers and b.layers != 0 && a.plated && b.plated && a.blob.gap(b.blob) <= 0) uf.join(a, b) } }
        val own = HashMap<Copper, NetId?>(); for (g in uf.groups()) { val s = g.filter { it.kind == Copper.Kind.PAD }.map { it.net }.distinct(); if (s.size == 1) g.forEach { own[it] = s[0] } }
        pads + laid.map { c -> if (c in own && own[c] != c.net) Copper(c.kind, c.id, c.index, c.blob, c.layers, own[c], c.hole, c.plated) else c } }
    val grid = Near<Copper>().also { n -> copper.forEach { n.add(it.blob.box, it) } }
    /** What hangs together, over tracks, vias and copper areas. Different nets are never joined, even where they wrongly touch. */
    val groups: UnionFind<Any> by lazy { val uf = UnionFind<Any>(); for (a in copper) { if (!a.plated) continue; uf.add(a); for (b in grid.at(a.blob.box)) if (b !== a && b.plated && a.net == b.net && a.layers and b.layers != 0 && a.blob.gap(b.blob) <= 0) uf.join(a, b) }
        for (f in fills) for (p in f.pieces) { uf.add(p); for (c in grid.at(p.box)) if (c.plated && c.net == f.net && c.layers and f.layer.bit != 0 && p.touches(c.blob)) uf.join(c, p) }; uf }
    /** The shortest set of straight lines that would finish every net. */
    val guides: List<Guide> by lazy { copper.filter { it.kind != Copper.Kind.HOLE && it.net != null }.groupBy { it.net!! }.flatMap { (net, l) -> if ((nets[net]?.pins?.size ?: 0) < 2) emptyList() else guide(net, l) } }
    private fun guide(net: NetId, all: List<Copper>): List<Guide> { val sets = all.groupBy { groups.find(it) }.values.filter { s -> s.any { it.kind == Copper.Kind.PAD } }.toMutableList(); if (sets.size < 2) return emptyList()
        // Prim: the nearest piece that is not yet reached, again and again.
        val out = ArrayList<Guide>(); val best = arrayOfNulls<Guide>(sets.size); val done = BooleanArray(sets.size); fun line(a: List<Copper>, b: List<Copper>): Guide { var g: Guide? = null; var d = Double.MAX_VALUE; for (x in a) for (y in b) { val (p, q) = ends(x, y); val l = p.far(q); if (l < d) { d = l; g = Guide(net, p, q, x, y) } }; return g!! }
        var cur = 0; done[0] = true; repeat(sets.size - 1) { for (i in sets.indices) if (!done[i]) { val g = line(sets[cur], sets[i]); if (best[i] == null || g.long < best[i]!!.long) best[i] = g }; val n = sets.indices.filter { !done[it] }.minBy { best[it]!!.long }; done[n] = true; out += best[n]!!; cur = n }; return out }
    private fun ends(a: Copper, b: Copper): Pair<Nm, Nm> { val p = if (a.kind == Copper.Kind.TRACK) a.blob.core else listOf(a.blob.middle()); val q = if (b.kind == Copper.Kind.TRACK) b.blob.core else listOf(b.blob.middle()); var r = p[0] to q[0]; for (x in p) for (y in q) if (x.far(y) < r.first.far(r.second)) r = x to y; return r }
    /** The outline of the board, or null when it has none yet. */ val outline: List<Nm>? = layout.outline.takeIf { it.size >= 3 }
    fun name(n: NetId?) = n?.let { nets[it]?.name }.let { if (it == GROUND) "ground" else it ?: "no net" }
}

/** What belongs on a circuit board: everything on the main sheet that has pins. A supply or signal source becomes a connector, because it stands beside the board. A sheet or a bare model has no body. */
fun boardParts(project: Project, lib: PartSource): List<Part> = project.circuit.parts.values.filter { p -> p.sheet == Sheet.ROOT && !p.definition.v.startsWith(Sheet.PREFIX) && (!p.definition.v.startsWith(BOX) || Footprints.OWN in p.values) && lib.of(project.circuit, p)?.let { it.terminals.isNotEmpty() && Footprints.of(it, p) != null } == true }.sortedWith(compareBy({ it.refDes.takeWhile { c -> !c.isDigit() } }, { it.refDes.dropWhile { c -> !c.isDigit() }.toIntOrNull() ?: 0 }))
