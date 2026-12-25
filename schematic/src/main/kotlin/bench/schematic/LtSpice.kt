package bench.schematic

import bench.model.*
import bench.sim.*

/** Opens drawings of LTspice (.asc). Its symbols are not in the file, only their names, so this knows where the pins of the usual ones are. */
class LtSpice(private val lib: PartSource) {
    /** A symbol: the letter of its line in a netlist and its pins in the order of that line. */
    private class Sym(val letter: Char, val pins: List<Pt>, val value: String = "")

    /** [symbols] are the texts of .asy files that came with the drawing, by name without the ending. */
    fun import(text: String, name: String, symbols: Map<String, String> = emptyMap()): Netlists.Imported {
        require(text.length <= 5_000_000) { "The file is too large to be a drawing" }
        val d = Redraw(lib, 8.0); val own = symbols.entries.associate { (k, v) -> k.lowercase() to asy(v) }
        class S(val sym: String, val at: Pt, val turn: String) { val a = HashMap<String, String>() }
        val list = ArrayList<S>(); val models = StringBuilder(); val analyses = ArrayList<Analysis>()
        fun n(s: String?) = s?.toIntOrNull()?.takeIf { it in -1_000_000..1_000_000 } ?: throw IllegalArgumentException("A line of this drawing is damaged")
        for (raw in text.lineSequence()) { val l = raw.trim(); val w = l.split(Regex("\\s+")); when (w[0].uppercase()) {
            "WIRE" -> d.wires += Pt(n(w.getOrNull(1)), n(w.getOrNull(2))) to Pt(n(w.getOrNull(3)), n(w.getOrNull(4)))
            "FLAG" -> { val at = Pt(n(w.getOrNull(1)), n(w.getOrNull(2))); val t = w.drop(3).joinToString(" "); if (t.isNotEmpty()) d.tags += if (t == "0" || t.equals("gnd", true)) Redraw.Tag(at, GROUND, GROUND, 0, LabelKind.GROUND) else Redraw.Tag(at, t.lowercase(), t.replace(' ', '_'), 1) }
            "SYMBOL" -> { if (w.size < 5) throw IllegalArgumentException("A part of this drawing is damaged"); list += S(w.subList(1, w.size - 3).joinToString(" "), Pt(n(w[w.size - 3]), n(w[w.size - 2])), w.last().uppercase()) }
            "SYMATTR" -> list.lastOrNull()?.let { it.a[w.getOrElse(1) { "" }.lowercase()] = l.split(Regex("\\s+"), 3).getOrElse(2) { "" } }
            "TEXT" -> { val body = l.split(Regex("\\s+"), 6).getOrElse(5) { "" }; val at = Pt(n(w.getOrNull(1)), n(w.getOrNull(2))); val t = body.drop(1).replace("\\n", "\n")
                if (body.startsWith("!")) { val rest = ArrayList<String>(); var inside = false; for (c in DirectiveParser.lines(t)) { val k = c.substringBefore(' ').lowercase(); if (k == ".subckt") inside = true
                    when { inside || k == ".model" -> models.append(c).append('\n'); k.removePrefix(".") in DirectiveParser.ANALYSES -> analyses += Analysis(c); k in KEEP -> rest += c; k in setOf(".end", ".backanno", ".save", ".probe", ".plot") || k in setOf(".lib", ".include", ".inc") && "opamp.sub" in c.lowercase() -> {}; k[0] == 'k' -> d.notes += "$c: these coils are not coupled in BENCH. Use a transformer in their place" ; else -> d.notes += c + if (k in setOf(".lib", ".inc", ".include")) " (open that model file in BENCH as well)" else "" }; if (k == ".ends") inside = false }
                    if (rest.isNotEmpty()) d.texts += at to rest.joinToString("\n") } else if (body.startsWith(";") && t.isNotBlank()) d.texts += at to t.lines().joinToString("\n") { if (it.startsWith(".") || it.startsWith("*")) "; $it" else it } } } }
        val sheet = ModelIndex.entries(models.toString()).associateBy { it.name.lowercase() }; val net = Netlists(lib); var auto = 0; val given = HashSet<String>(); val refs = list.mapNotNullTo(HashSet()) { it.a["instname"]?.uppercase() }; val missing = LinkedHashMap<String, Int>(); val ends = d.wires.flatMapTo(HashSet()) { listOf(it.first, it.second) } + d.tags.map { it.at }
        for (s in list) { val key = s.sym.lowercase().replace('\\', '/').substringAfterLast('/'); val o = own[key]; var k = o ?: SYMBOLS[key] ?: AMPS[key]?.let { Sym('u', it) } ?: if (key == "ne555") Sym('t', TIMER) else null
            val asked = (s.a["instname"] ?: generateSequence { "X${++auto}" }.first { refs.add(it) }).replace("+", "P").replace("-", "N").replace(Regex("[^A-Za-z0-9_]"), "_").ifEmpty { "X" }; val ref = generateSequence(1) { it + 1 }.map { if (it == 1) asked else "${asked}_$it" }.first { given.add(it.uppercase()) }
            fun at(p: Pt): Pt = s.at + when (s.turn) { "R0" -> p; "R90" -> Pt(-p.y, p.x); "R180" -> Pt(-p.x, -p.y); "R270" -> Pt(p.y, -p.x); "M0" -> Pt(-p.x, p.y); "M90" -> Pt(p.y, p.x); "M180" -> Pt(p.x, -p.y); "M270" -> Pt(-p.y, -p.x); else -> throw IllegalArgumentException("A part of this drawing is damaged") }
            // Most op-amps of LTspice share one shape. The lines that end at its pins show whether this is one of them.
            if (k == null && "opamps" in s.sym.lowercase() && five.count { at(it) in ends } >= 4) k = Sym('u', five)
            if (k == null) { missing.merge(s.sym, 1, Int::plus); continue }
            if (k.letter == 't') { d.items += Redraw.Item(ref, "NE555", listOf("GND", "TRIG", "OUT", "RST", "CTRL", "THR", "DIS", "VCC").zip(k.pins).map { (t, p) -> Redraw.Pin(t, at(p)) }); continue }
            if (k.letter == 'u') { val five = k.pins.size == 5; val named = (listOf(s.a["value"], key).mapNotNull { v -> v?.let { lib.find(PartDefId(it.uppercase())) } }).firstOrNull { x -> x.units.size == 1 && x.terminals.mapTo(HashSet()) { it.v }.containsAll(listOf("IN+", "IN-", "V+", "V-", "OUT")) }
                val use = named?.id?.v ?: if (five) "TL081" else "opamp_1pole"; if (named == null) d.notes += if (five) "$ref: BENCH has no ${s.sym.substringAfterLast('\\')}. A TL081 stands in its place" else "$ref: this ideal op-amp became BENCH's simple one, without supply limits"
                d.items += Redraw.Item(ref, use, (if (five) listOf("IN+", "IN-", "V+", "V-", "OUT") else listOf("IN-", "IN+", "OUT")).zip(k.pins).map { (t, p) -> Redraw.Pin(t, at(p)) }); continue }
            val value = listOf("value", "value2", "spiceline", "spiceline2").mapNotNull { s.a[it]?.trim()?.trim('"') }.filter { it.isNotEmpty() && it != "\"\"" }.ifEmpty { listOf(k.value) }.joinToString(" "); val letter = (s.a["prefix"] ?: k.letter.toString()).ifEmpty { "x" }.first().lowercaseChar()
            val model = if (letter == 'x') s.a["spicemodel"].orEmpty() + " " else ""; val head = if (ref[0].lowercaseChar() == letter) ref else letter.uppercase() + ref
            fun line(v: String) = net.element("$head ${k.pins.indices.joinToString(" ") { "$it" }} $v".trim().replace(Regex("\\s+"), " "), sheet, d.notes)
            val stand = STAND[letter.toString() + if (key.startsWith("p")) "p" else ""]?.let { x -> STAND[key] ?: x }
            if (letter == 's' && k.pins.size == 4) { val m = Regex("(?i)\\.model\\s+${Regex.escape(value.substringBefore(' '))}\\s+v?sw\\s*\\(?([^)\n]*)").find(models)?.groupValues?.get(1).orEmpty(); fun v(x: String) = Regex("(?i)\\b$x\\s*=\\s*(\\S+)").find(m)?.groupValues?.get(1)
                if (m.isEmpty()) d.notes += "$ref: the model of this switch was not found, so it has BENCH's usual values"
                d.items += Redraw.Item(ref, "sw_v", listOf("A", "B", "C+", "C-").zip(k.pins).map { (t, p) -> Redraw.Pin(t, at(p)) }, listOf("ron" to v("ron"), "roff" to v("roff"), "vt" to v("vt"), "vh" to v("vh")).mapNotNull { (a, b) -> b?.let { a to it } }.toMap()); continue }
            // The fourth pin of a transistor is its body. BENCH's have it tied to the source.
            if (letter == 'm' && k.pins.size == 4) d.notes += "$ref: its body is tied to its source"
            val f = (if (letter == 'm') net.element("$head 0 1 2 $value", sheet, d.notes) ?: net.element("$head 0 1 2 2 $value", sheet, d.notes) else line(model + value) ?: if (letter in "rcl" && value.isNotEmpty()) line("1k")?.also { d.notes += "$ref: \"$value\" is not a value BENCH can read. It is set to 1k, please correct it" } else null) ?: stand?.let { x -> val type = value.substringBefore(' '); val like = alike(type) ?: x; val called = lib.find(PartDefId(like))?.name ?: like; d.notes += if (type.isEmpty() || type.lowercase() in setOf(key, "d", "npn", "pnp", "nmos", "pmos", "njf", "pjf")) "$ref: it had no type. $called stands in its place" else if (like != x) "$ref: $called takes the place of $type" else "$ref: BENCH has no $type. $called stands in its place"; line(like)?.let { Netlists.Found(it.ref, it.def, it.nodes, emptyMap(), null) } ?: named(head, like, k.pins.size) }
            if (f == null) { missing.merge(s.sym, 1, Int::plus); continue }
            d.items += Redraw.Item(ref, f.def, f.nodes.mapNotNull { (t, i) -> k.pins.getOrNull(i.toIntOrNull() ?: -1)?.let { Redraw.Pin(t, at(it)) } }, f.values, f.model) }
        missing.forEach { (s, c) -> d.notes += "$s, $c times: BENCH does not know this symbol".replace(", 1 times", "") }
        if (d.items.isEmpty()) throw IllegalArgumentException("No part of this drawing is known to BENCH")
        val p = d.project(name, if (models.isEmpty()) emptyList() else listOf(ImportedModel("$name.lib", models.toString())), analyses)
        return Netlists.Imported(p, together(d.notes)) }

    /** The same part in another grade or package: BC547B for BC547, 2N2222 for 2N2222A. */
    private fun alike(asked: String): String? { val a = asked.uppercase().trim('{', '}'); if (a.length < 4) return null; return listOf(a + "A", a.substringBefore('-'), a.dropLast(1), a.dropLast(2)).filter { it.length >= 4 && it.any(Char::isDigit) }.firstOrNull { x -> lib.find(PartDefId(x)) != null } }
    /** Pins of a stand-in by the letters of its line: C B E, D G S, A K. */
    private fun named(ref: String, def: String, n: Int): Netlists.Found? { val d = lib.find(PartDefId(def)) ?: return null; val t = d.terminals.map { it.v }; val order = listOf(listOf("A", "K"), listOf("C", "B", "E"), listOf("D", "G", "S")).firstOrNull { t.containsAll(it) } ?: return null; return Netlists.Found(ref, def, order.take(n).mapIndexed { i, x -> x to "$i" }, emptyMap(), null) }
    private fun asy(t: String): Sym { val pins = ArrayList<Pair<Int, Pt>>(); var letter = 'x'; var value = ""
        for (l in t.lineSequence()) { val w = l.trim().split(Regex("\\s+")); when { w[0] == "PIN" && w.size > 2 -> pins += pins.size + 1 to Pt(w[1].toIntOrNull() ?: 0, w[2].toIntOrNull() ?: 0); w[0] == "PINATTR" && w.getOrNull(1) == "SpiceOrder" && pins.isNotEmpty() -> pins[pins.size - 1] = (w.getOrNull(2)?.toIntOrNull() ?: pins.size) to pins.last().second
            w[0] == "SYMATTR" && w.getOrNull(1) == "Prefix" -> letter = w.getOrNull(2)?.firstOrNull()?.lowercaseChar() ?: 'x'; w[0] == "SYMATTR" && w.getOrNull(1) == "Value" -> value = w.drop(2).joinToString(" ") } }
        return Sym(letter, pins.sortedBy { it.first }.map { it.second }, value) }
    private companion object {
        val KEEP = setOf(".param", ".ic", ".nodeset", ".options", ".option", ".temp", ".meas", ".measure", ".step", ".global", ".func")
        /** What takes the place of a semiconductor that BENCH does not have, by letter and by symbol. */
        val STAND = mapOf("d" to "1N4148", "schottky" to "1N5819", "zener" to "1N4733A", "led" to "led_red", "q" to "2N3904", "qp" to "2N3906", "m" to "2N7000", "mp" to "BS250", "j" to "2N3819", "jp" to "2N5460")
        /** Places of the pins, compared with symbol files and with 170 drawings found in public collections. */
        val SYMBOLS: Map<String, Sym> = """
            res r 16,16 16,96;res2 r 16,0 16,64;cap c 16,0 16,64;polcap c 16,0 16,64;ind l 16,16 16,96;ind2 l 16,16 16,96;voltage v 0,16 0,96;battery v 0,16 0,96;cell v 0,0 0,64;current i 0,0 0,80;load i 0,0 0,80
            diode d 16,0 16,64;zener d 16,0 16,64;schottky d 16,0 16,64;led d 16,0 16,64;varactor d 16,0 16,64
            npn q 64,0 0,48 64,96;npn2 q 64,0 0,48 64,96;npn3 q 64,0 0,48 64,96;pnp q 64,0 0,48 64,96;pnp2 q 64,0 0,48 64,96
            nmos m 48,0 0,80 48,96;pmos m 48,0 0,80 48,96;nmos4 m 48,0 0,80 48,96 48,48;pmos4 m 48,0 0,80 48,96 48,48;njf j 48,0 0,64 48,96;pjf j 48,0 0,64 48,96
            bv b 0,16 0,96;bi b 0,0 0,80;bi2 b 0,80 0,0;e e 0,16 0,96 -48,32 -48,80;e2 e 0,16 0,96 -48,80 -48,32;g g 0,96 0,16 -48,32 -48,80;g2 g 0,96 0,16 -48,80 -48,32;sw s 0,16 0,96 -48,80 -48,32
        """.trim().split('\n').flatMap { it.trim().split(';') }.associate { l -> val w = l.split(' '); w[0] to Sym(w[1][0], w.drop(2).map { p -> p.split(',').let { Pt(it[0].toInt(), it[1].toInt()) } }) }
        private val three = listOf(Pt(-32, 48), Pt(-32, 80), Pt(32, 64)); private val five = listOf(Pt(-32, 80), Pt(-32, 48), Pt(0, 32), Pt(0, 96), Pt(32, 64)); private val middle = listOf(Pt(-32, 16), Pt(-32, -16), Pt(0, -32), Pt(0, 32), Pt(32, 0))
        private val TIMER = listOf(Pt(-112, -96), Pt(-112, -32), Pt(-112, 32), Pt(-112, 96), Pt(112, 96), Pt(112, 32), Pt(112, -32), Pt(112, -96))
        val AMPS = mapOf("opamp" to three, "opamp2" to five, "universalopamp2" to middle, "universalopamp" to middle)
    }
}
