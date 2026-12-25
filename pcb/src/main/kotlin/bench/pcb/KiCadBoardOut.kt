package bench.pcb

import bench.model.*
import bench.schematic.KiCadOut
import java.util.*
import kotlin.math.*

/** The whole project for KiCad 7 and later, packed as one ZIP: schematic, board, rules and the footprints as a library of its own. */
class KiCadProject(private val project: Project, private val lib: PartSource) {
    private val sch = KiCadOut(lib, project); private val v = BoardView(project, lib)
    fun files(): Map<String, String> { val out = LinkedHashMap(sch.files()); out["${sch.name}.kicad_pro"] = settings(); if (v.placed.isEmpty() && v.outline == null) return out
        out["${sch.name}.kicad_pcb"] = board(); out["fp-lib-table"] = "(fp_lib_table\n  (lib (name \"BENCH\")(type \"KiCad\")(uri \"\${KIPRJMOD}/BENCH.pretty\")(options \"\")(descr \"Footprints of this project, written by BENCH\"))\n)\n"
        v.placed.distinctBy { name(it) }.forEach { out["BENCH.pretty/${name(it)}.kicad_mod"] = foot(it, true) }; project.pcb.holes.forEach { out["BENCH.pretty/${hole(it)}.kicad_mod"] = hole(it, true, "REF**") }; return out }
    fun zip(): ByteArray = files().map { (n, t) -> Made(n, "", t.toByteArray()) }.zip()

    private fun n(x: Long) = String.format(Locale.ROOT, "%.6f", x.mm()).trimEnd('0').trimEnd('.').let { if (it == "-0") "0" else it }
    private fun xy(p: Nm) = "${n(p.x)} ${n(p.y)}"
    private fun d(milli: Int) = String.format(Locale.ROOT, "%.3f", milli / 1000.0).trimEnd('0').trimEnd('.')
    private fun q(s: String) = Sexp.quote(s)
    private fun name(p: Placed) = sch.boardName(p.def, p.part) ?: "part_${p.part.refDes}"
    private val nets = LinkedHashMap<NetId, Pair<Int, String>>().also { m -> val used = HashSet<String>(); v.nets.keys.forEach { id -> val s = sch.netName(id); m[id] = m.size + 1 to (if (used.add(s)) s else "$s (${m.size + 1})") } }
    /** A net with one pin joins nothing, and KiCad would ask for a track between the pads that this pin may have. */ private fun net(id: NetId?) = (nets[id]?.takeIf { v.nets.getValue(id!!).pins.size > 1 } ?: (0 to "")).let { "(net ${it.first} ${q(it.second)})" }
    private fun cu(l: Layer) = when (l) { Layer.FRONT -> "F.Cu"; Layer.IN1 -> "In1.Cu"; Layer.IN2 -> "In2.Cu"; Layer.BACK -> "B.Cu" }

    /** One footprint, on the board or [alone] for the library. A part below is written as seen from above, as KiCad does it. */
    private fun foot(p: Placed, alone: Boolean): String { val b = StringBuilder(); val low = p.at.bottom && !alone; val s = if (low) "B" else "F"
        // KiCad turns a part over top to bottom, BENCH left to right. Half a turn makes it the same.
        val turn = if (alone) 0 else (p.at.rotMilliDeg + if (low) 180_000 else 0).mod(360_000); fun y(v: Long) = if (low) -v else v
        fun id(k: String) = sch.id("foot/${p.part.id.v}/$k")
        val body = p.fp.body; fun mark(kind: String, text: String, down: Long, layer: String) = "    (fp_text $kind ${q(text)} (at 0 ${n(y(down))} ${d(turn)}) (layer ${q(layer)}) (effects (font (size 1 1) (thickness 0.15))${if (low) " (justify mirror)" else ""}))\n"
        b.append("  (footprint ${q(if (alone) name(p) else "BENCH:" + name(p))}${if (p.at.locked && !alone) " locked" else ""} (layer \"$s.Cu\")${if (alone) " (version 20221018) (generator bench)" else ""}\n")
        if (!alone) b.append("    (tstamp ${id("")}) (at ${xy(p.at.at)}${if (turn == 0) "" else " " + d(turn)})\n    (path \"/${sch.id(p.part.id.v + "/0")}\")\n")
        b.append("    (attr ${if (p.fp.smd) "smd" else "through_hole"})\n" + mark("reference", if (alone) "REF**" else p.part.refDes, body.t - mm(1.0), "$s.SilkS") + mark("value", if (alone) name(p) else p.def.name, body.b + mm(1.0), "$s.Fab"))
        val c = listOf(Nm(body.l, body.t), Nm(body.r, body.t), Nm(body.r, body.b), Nm(body.l, body.b)); fun line(a: Nm, z: Nm, layer: String, w: Double) = b.append("    (fp_line (start ${n(a.x)} ${n(y(a.y))}) (end ${n(z.x)} ${n(y(z.y))}) (stroke (width $w) (type solid)) (layer ${q("$s.$layer")}))\n")
        val pads = p.fp.pads.map { Box(it.x - it.w / 2, it.y - it.h / 2, it.x + it.w / 2, it.y + it.h / 2).grow(mm(0.25)) }
        for (i in 0..3) { val a = c[i]; val z = c[(i + 1) % 4]; line(a, z, "Fab", 0.1); if (pads.none { max(it.l, min(a.x, z.x)) <= min(it.r, max(a.x, z.x)) && max(it.t, min(a.y, z.y)) <= min(it.b, max(a.y, z.y)) }) line(a, z, "SilkS", 0.12) }
        val yard = p.fp.yard; val ring = listOf(Nm(yard.l, yard.t), Nm(yard.r, yard.t), Nm(yard.r, yard.b), Nm(yard.l, yard.b)); for (i in 0..3) line(ring[i], ring[(i + 1) % 4], "CrtYd", 0.05)
        for (o in p.fp.pads) { val kind = if (!o.plated) "np_thru_hole" else if (o.through) "thru_hole" else "smd"; val form = when { !o.plated && o.hw == o.hh -> "circle"; o.form == Form.ROUND -> if (o.w == o.h) "circle" else "oval"; o.form == Form.SOFT -> "roundrect"; else -> "rect" }; val w = if (o.plated) o.w else o.hw; val h = if (o.plated) o.h else o.hh; val m = min(w, h)
            val face = if (low != o.far) "B" else "F"; val on = when { !o.plated -> "\"*.Cu\" \"*.Mask\""; o.through -> "\"*.Cu\" \"*.Mask\""; else -> "\"$face.Cu\" \"$face.Paste\" \"$face.Mask\"" }; val t = p.pins[o.number]
            b.append("    (pad ${q(o.number)} $kind $form (at ${n(o.x)} ${n(y(o.y))}${if (turn == 0) "" else " " + d(turn)}) (size ${n(w)} ${n(h)})${if (!o.through) "" else if (o.hw == o.hh) " (drill ${n(o.hw)})" else " (drill oval ${n(o.hw)} ${n(o.hh)})"} (layers $on)${if (form == "roundrect") " (roundrect_rratio ${String.format(Locale.ROOT, "%.4f", min(m / 4, mm(0.25)).toDouble() / m)})" else ""}${if (alone || !o.plated) "" else t?.let { v.net(PinRef(p.part.id, it)) }?.let { " " + net(it) } ?: ""})\n") }
        return b.append("  )\n").toString() }

    private fun hole(h: BoardHole, alone: Boolean, ref: String) = "  (footprint ${q(if (alone) hole(h) else "BENCH:" + hole(h))} (layer \"F.Cu\")${if (alone) " (version 20221018) (generator bench)" else " (tstamp ${sch.id("board/${h.id}")}) (at ${xy(h.at)})"}\n    (attr exclude_from_pos_files exclude_from_bom)\n    (fp_text reference ${q(ref)} (at 0 ${n(-h.drill / 2 - MM)}) (layer \"F.Fab\") hide (effects (font (size 1 1) (thickness 0.15))))\n    (pad \"\" np_thru_hole circle (at 0 0) (size ${n(h.drill)} ${n(h.drill)}) (drill ${n(h.drill)}) (layers \"*.Cu\" \"*.Mask\"))\n  )\n"
    private fun hole(h: BoardHole) = "Hole_${n(h.drill)}mm"

    private fun board(): String { val b = StringBuilder(); val l = v.layout; val r = v.rules; fun u(k: String) = sch.id("board/$k")
        val all = if (v.layers.size == 1) listOf(Layer.FRONT, Layer.BACK) else v.layers
        b.append("(kicad_pcb (version 20221018) (generator bench)\n  (general (thickness 1.6))\n  (paper \"A4\")\n  (title_block (title ${q(project.name)}))\n  (layers\n")
        for (x in all) b.append("    (${when (x) { Layer.FRONT -> 0; Layer.IN1 -> 1; Layer.IN2 -> 2; Layer.BACK -> 31 }} ${q(cu(x))} signal)\n")
        listOf("B.Paste" to 34, "F.Paste" to 35, "B.SilkS" to 36, "F.SilkS" to 37, "B.Mask" to 38, "F.Mask" to 39, "Dwgs.User" to 40, "Edge.Cuts" to 44, "Margin" to 45, "B.CrtYd" to 46, "F.CrtYd" to 47, "B.Fab" to 48, "F.Fab" to 49).forEach { (x, i) -> b.append("    ($i ${q(x)} user)\n") }
        b.append("  )\n  (setup (pad_to_mask_clearance ${n(r.mask)}))\n  (net 0 \"\")\n"); nets.values.forEach { b.append("  (net ${it.first} ${q(it.second)})\n") }
        v.placed.forEach { b.append(foot(it, false)) }
        for (h in l.holes) b.append(hole(h, false, h.id.uppercase()))
        v.outline?.let { o -> o.indices.forEach { i -> b.append("  (gr_line (start ${xy(o[i])}) (end ${xy(o[(i + 1) % o.size])}) (stroke (width 0.1) (type solid)) (layer \"Edge.Cuts\") (tstamp ${u("edge$i")}))\n") } }
        for (t in l.texts) b.append("  (gr_text ${q(t.text)} (at ${xy(t.at)} ${d(t.rotMilliDeg)}) (layer ${q(if (t.bottom) "B.SilkS" else "F.SilkS")}) (tstamp ${u(t.id)}) (effects (font (size ${n(t.size)} ${n(t.size)}) (thickness ${n(max(t.size / 8, mm(0.15)))}))${if (t.bottom) " (justify mirror)" else ""}))\n")
        for (t in l.tracks) { val y = layer(t.layer)?.takeIf { it in all } ?: continue; t.points.zipWithNext().forEachIndexed { i, (a, z) -> if (a != z) b.append("  (segment (start ${xy(a)}) (end ${xy(z)}) (width ${n(t.width)}) (layer ${q(cu(y))}) (net ${nets[t.net]?.first ?: 0}) (tstamp ${u("${t.id}/$i")}))\n") } }
        for (x in l.vias) b.append("  (via (at ${xy(x.at)}) (size ${n(x.diameter)}) (drill ${n(x.drill)}) (layers \"F.Cu\" \"B.Cu\") (net ${nets[x.net]?.first ?: 0}) (tstamp ${u(x.id)}))\n")
        // In BENCH the area drawn first wins where two overlap. In KiCad the highest number wins.
        l.pours.forEachIndexed { i, x -> val y = layer(x.layer)?.takeIf { it in all } ?: return@forEachIndexed; val k = nets[x.net] ?: (0 to ""); b.append("  (zone (net ${k.first}) (net_name ${q(k.second)}) (layer ${q(cu(y))}) (tstamp ${u(x.id)}) (hatch edge 0.5)\n    (priority ${l.pours.size - i})\n    (connect_pads (clearance ${n(r.gap)}))\n    (min_thickness ${n(r.thin)}) (filled_areas_thickness no)\n    (fill yes (thermal_gap ${n(r.gap)}) (thermal_bridge_width ${n(max(r.spoke, r.thin))}))\n    (polygon (pts ${x.outline.joinToString(" ") { "(xy ${xy(it)})" }}))\n  )\n") }
        return b.append(")\n").toString() }

    /** The rules of the board, so that KiCad checks the same things. */
    private fun settings(): String { val r = v.rules; fun m(x: Long) = n(x)
        return """{
  "board": { "design_settings": { "defaults": { "board_outline_line_width": 0.1 }, "rules": { "min_clearance": ${m(min(r.gap, r.thin))}, "min_copper_edge_clearance": ${m(r.edge)}, "min_hole_to_hole": ${m(r.holes)}, "min_through_hole_diameter": ${m(r.hole)}, "min_track_width": ${m(r.thin)}, "min_via_annular_width": ${m(r.ring)}, "min_via_diameter": ${m(min(r.via, r.viaHole + 2 * r.ring))} } } },
  "meta": { "filename": "${sch.name}.kicad_pro", "version": 1 },
  "net_settings": { "classes": [ { "name": "Default", "clearance": ${m(r.gap)}, "track_width": ${m(r.track)}, "via_diameter": ${m(r.via)}, "via_drill": ${m(r.viaHole)}, "bus_width": 12, "wire_width": 6, "line_style": 0, "diff_pair_gap": ${m(r.gap)}, "diff_pair_width": ${m(r.track)}, "microvia_diameter": 0.3, "microvia_drill": 0.1, "pcb_color": "rgba(0, 0, 0, 0.000)", "schematic_color": "rgba(0, 0, 0, 0.000)" } ], "meta": { "version": 3 } },
  "sheets": [ [ "${sch.id("root")}", "" ] ], "text_variables": {}
}
""" }
}
