package bench.schematic

import bench.model.*
import bench.sim.*

/** Puts notes that say the same about several parts in one line: "D1, D2: it had no type". */
internal fun together(notes: List<String>): List<String> = notes.groupBy({ it.substringAfter(": ", "") + if (": " in it) "" else it }, { it }).values.map { l -> if (l.size == 1 || ": " !in l[0]) l[0] else l.map { it.substringBefore(": ") }.distinct().let { r -> r.take(8).joinToString() + if (r.size > 8) " and ${r.size - 8} more" else "" } + ": " + l[0].substringAfter(": ") }

/** Reading and writing plain SPICE text. */
class Netlists(private val lib: PartSource) {
    private val editor = Editor(lib)

    fun export(p: Project, analyses: List<String> = emptyList()): String {
        val d = DirectiveParser.parse(p.schematic.directives.map { it.text })
        val deck = NetlistWriter(p.withNets(lib), lib).write(d, currents = false)
        return (deck.lines.dropLast(1) + analyses.map { if (it.startsWith(".")) it else ".$it" } + ".end").joinToString("\n") + "\n"
    }

    class Imported(val project: Project, val notConverted: List<String>)

    /** Rebuilds a drawing from a netlist. Parts are laid out in rows and joined by net names, since a netlist holds no positions. */
    fun import(text: String, name: String): Imported {
        if (text.length > 5_000_000) throw IllegalArgumentException("The file is too large to be a netlist")
        val raw = text.lines(); val skipped = ArrayList<String>()
        // SPICE treats the first line as a title, whatever it says.
        val body = DirectiveParser.lines(raw.drop(1).joinToString("\n"))
        val defs = ArrayList<String>(); val main = ArrayList<String>(); var depth = 0
        for (l in body) { val w = l.substringBefore(' ').lowercase(); if (w == ".subckt") depth++; if (depth > 0 || w == ".model") defs += l else main += l; if (w == ".ends") depth-- }
        val entries = ModelIndex.entries(defs.joinToString("\n")).associateBy { it.name.lowercase() }
        var p = Project("import", name, models = if (defs.isEmpty()) emptyList() else listOf(ImportedModel("$name.lib", defs.joinToString("\n"))))
        var n = 0; val texts = ArrayList<String>()

        fun add(ref: String, def: String, nodes: List<Pair<String, String>>, values: Map<String, String> = emptyMap(), model: ModelRef? = null) {
            val at = Pt((n % 6) * 18, (n / 6) * 16); n++
            val (q, id) = editor.place(p, PartDefId(def), Placement(at), values = values, ref = ref); p = editor.setPart(q, id) { it.copy(model = model) }
            val pos = pinPositions(p.circuit, p.schematic, lib, Sheet.ROOT).toMap()
            for ((t, net) in nodes) { val pt = pos[PinRef(id, TerminalId(t))] ?: continue; val ground = net == "0" || net.equals("gnd", true)
                val low = pt.y > at.y; p = editor.label(p, pt, if (ground) GROUND else net, if (ground) LabelKind.GROUND else LabelKind.NET, rot = if (ground && !low) 2 else if (!ground && pt.x < at.x) 2 else 0) }
        }
        for (l in main) {
            val t = l.split(Regex("\\s+")); val k = t[0][0]
            if (k == '.') { val w = t[0].lowercase(); if (w == ".end") continue
                when { w.removePrefix(".") in DirectiveParser.ANALYSES -> p = p.copy(analyses = p.analyses + Analysis(l)); w in setOf(".param", ".ic", ".nodeset", ".options", ".option", ".temp", ".meas", ".measure", ".step", ".global", ".func") -> texts += l; else -> skipped += l }; continue }
            element(l, entries, skipped)?.let { add(it.ref, it.def, it.nodes, it.values, it.model) } ?: run { skipped += l }
        }
        texts.forEachIndexed { i, s -> p = editor.directive(p, Pt(0, -12 - 2 * (texts.size - i)), s) }
        return Imported(p, skipped)
    }
    /** One line of a netlist as a part of BENCH. [nodes] joins its pins to the names in the line. */
    internal class Found(val ref: String, val def: String, val nodes: List<Pair<String, String>>, val values: Map<String, String>, val model: ModelRef?)
    /** Null when there is no such part. What had to be left out is added to [skipped]. */
    internal fun element(l: String, entries: Map<String, ModelIndex.Entry>, skipped: MutableList<String>): Found? { var out: Found? = null
            val t = l.split(Regex("\\s+")); val ref = if (t[0] == t[0].lowercase()) t[0].uppercase() else t[0]; val k = ref[0].lowercaseChar()
            fun add(ref: String, def: String, nodes: List<Pair<String, String>>, values: Map<String, String> = emptyMap(), model: ModelRef? = null) { out = Found(ref, def, nodes, values, model) }
            fun value(t: List<String>) = t.joinToString(" ").trim()
            fun modelled(count: Int, terms: List<String>): Boolean {
                val m = t.getOrNull(count + 1) ?: return false; val nodes = t.subList(1, count + 1); val e = entries[m.lowercase()]
                val known = lib.find(PartDefId(m)) ?: lib.find(PartDefId(m.uppercase()))
                if (known != null || e != null) t.drop(count + 2).takeIf { it.isNotEmpty() }?.let { skipped += "$ref: \"${value(it)}\" was dropped" }
                if (known != null && e == null) { add(ref, known.id.v, terms.zip(nodes)); return true }
                if (e == null) return false
                val sym = mapOf("npn" to "2N3904", "pnp" to "2N3906", "nmos" to "nmos_l1", "pmos" to "pmos_l1", "njf" to "2N3819", "pjf" to "2N5460", "d" to "1N4148", "nmf" to "mesfet")[e.type] ?: if (e.type == "vdmos") "2N7000" else return false
                val spice = if (k == 'm' && e.type != "vdmos") terms + "S" else terms
                add(ref, sym, terms.zip(nodes), model = ModelRef(e.name, spice.map(::TerminalId))); return true
            }
            val done: Boolean = when {
                t.size < 4 && k !in "x" -> false
                k in "rcl" && t.size >= 4 && Units.parse(t[3]) != null || k in "rcl" && t.getOrNull(3)?.startsWith("{") == true -> { add(ref, mapOf('r' to "resistor", 'c' to "capacitor", 'l' to "inductor")[k]!!, listOf("1" to t[1], "2" to t[2]), mapOf("value" to t[3]) + known(k, t.drop(4))); val rest = t.drop(4).filter { it.substringBefore('=').lowercase() !in EXTRA.getValue(k) }; if (rest.isNotEmpty()) skipped += "$ref: \"${value(rest)}\" was dropped"; true }
                k in "vi" -> { val rest = value(t.drop(3)); val ac = Regex("(?i)\\bac\\s+(\\S+)(?:\\s+([-+\\d.]+))?").find(rest); val dc = rest.replace(ac?.value ?: "\u0000", "").replace(Regex("(?i)^dc\\s+"), "").trim().ifEmpty { "0" }
                    add(ref, if (k == 'v') "vsource" else "isource", listOf("+" to t[1], "-" to t[2]), mapOf("value" to dc) + (ac?.let { mapOf("ac" to it.groupValues[1]) + if (it.groupValues[2].isEmpty()) emptyMap() else mapOf("acphase" to it.groupValues[2]) } ?: emptyMap())); true }
                k == 'd' -> modelled(2, listOf("A", "K"))
                k == 'q' -> modelled(3, listOf("C", "B", "E")) || (t.size > 5 && modelled(4, listOf("C", "B", "E")).also { if (it) skipped += "$ref: the substrate connection was dropped" })
                k == 'j' || k == 'z' -> modelled(3, listOf("D", "G", "S"))
                k == 'm' -> if (t.size > 5 && entries[t[5].lowercase()]?.type != "vdmos") { val ok = t[4] == t[3] && run { val m = t[5]; modelled4(t, m, entries) }; if (ok) { add(ref, if (entries.getValue(t[5].lowercase()).type == "nmos") "nmos_l1" else "pmos_l1", listOf("D" to t[1], "G" to t[2], "S" to t[3]), model = ModelRef(entries.getValue(t[5].lowercase()).name, listOf("D", "G", "S", "S").map(::TerminalId))); if (t.size > 6) skipped += "$ref: \"${value(t.drop(6))}\" was dropped" }; ok } else modelled(3, listOf("D", "G", "S"))
                k == 'b' -> { val m = Regex("(?i)^([vi])\\s*=\\s*(.*)$").find(value(t.drop(3))); if (m == null) false else { add(ref, if (m.groupValues[1].lowercase() == "v") "bv" else "bi", listOf("+" to t[1], "-" to t[2]), mapOf("value" to m.groupValues[2])); true } }
                k in "eg" && t.size == 6 && Units.parse(t[5]) != null -> { add(ref, if (k == 'e') "vcvs" else "vccs", listOf("+" to t[1], "-" to t[2], "C+" to t[3], "C-" to t[4]), mapOf("value" to t[5])); true }
                k == 'x' -> { val args = t.drop(1).takeWhile { '=' !in it && !it.equals("params:", true) }; val e = args.lastOrNull()?.let { entries[it.lowercase()] }
                    if (e == null || e.element != 'x' || e.pins.size != args.size - 1) false else { add(ref, BOX + e.name + "|" + e.pins.joinToString(","), e.pins.zip(args), model = ModelRef(e.name, e.pins.map(::TerminalId))); if (args.size < t.size - 1) skipped += "$ref: its parameters were dropped"; true } }
                else -> false
            }
            return out.takeIf { done }
    }
    private fun known(k: Char, t: List<String>) = t.filter { '=' in it && it.substringBefore('=').lowercase() in EXTRA.getValue(k) }.associate { it.substringBefore('=').lowercase() to it.substringAfter('=') }
    private val EXTRA = mapOf('r' to setOf("tc1", "tc2"), 'c' to setOf("ic"), 'l' to setOf("ic"))
    private fun modelled4(t: List<String>, m: String, e: Map<String, ModelIndex.Entry>) = e[m.lowercase()]?.type in setOf("nmos", "pmos") && t.size > 5
}
