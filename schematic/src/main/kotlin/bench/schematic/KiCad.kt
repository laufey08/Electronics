package bench.schematic

import bench.model.*
import bench.sim.*
import kotlin.math.*

/** Opens schematics of KiCad 6 and later. All sheets go on one drawing below each other, because one board belongs to them. */
class KiCad(private val lib: PartSource) {
    /** [pins] says for every part which of its terminals has which number in KiCad, for the board that belongs to it. */
    class Opened(val project: Project, val notConverted: List<String>, val pins: Map<String, Map<String, TerminalId>>)
    private class Pin(val number: String, val name: String, val x: Double, val y: Double, val turn: Int, val long: Double, val type: String, val hidden: Boolean)
    private class Sym(val units: Map<Pair<Int, Int>, List<Pin>>, val power: Boolean) { val count = units.keys.maxOfOrNull { it.first } ?: 1; fun pins(u: Int, style: Int) = units.filterKeys { (a, b) -> (a == u || a == 0) && (b == style || b == 0) }.values.flatten()
        val all = units.filterKeys { it.second <= 1 }.values.flatten() }
    /** What a symbol of KiCad is here: the part and which terminal each pin number has. */
    private class Match(val def: String, val pins: Map<String, String>, val values: Map<String, String> = emptyMap(), val pkg: String? = null)

    /** [files] are the schematics by file name, [main] the one to begin with. */
    fun import(files: Map<String, String>, main: String, name: String): Opened {
        val d = Redraw(lib, U * 1.27); val pinsOf = LinkedHashMap<String, Map<String, TerminalId>>(); val read = HashMap<String, Sexp>(); val matches = HashMap<String, Match>(); val analyses = ArrayList<Analysis>(); val models = StringBuilder(); var down = 0; var sheets = 0; var symbols = 0; val joints = HashSet<Pt>(); d.joints = joints; val noted = HashSet<String>()
        fun file(f: String): Sexp? = read[f] ?: files.entries.firstOrNull { it.key == f || it.key.substringAfterLast('/') == f.substringAfterLast('/') }?.let { e -> Sexp.read(e.value).also { require(it.name == "kicad_sch") { "${e.key} is not a KiCad schematic" }; read[f] = it } }
        val top = file(main) ?: throw IllegalArgumentException("This is not a KiCad schematic"); val first = top["uuid"]?.word(1).orEmpty(); /** Up to KiCad 7 the pin of a supply symbol named the net, since then its value. */ val early = (top["version"]?.num(1) ?: 0.0) < 20231120; val old = top["symbol_instances"]?.all("path").orEmpty().associate { it.word(1).orEmpty() to (it["reference"]?.word(1).orEmpty() to it["unit"]?.num(1)?.toInt()) }

        fun sheet(s: Sexp, path: String, ids: String, label: String, depth: Int) { require(depth < 12 && ++sheets <= 200) { "The sheets of this schematic contain each other" }; val dy = down; var low = dy
            fun v(x: Double?) = ((x ?: throw IllegalArgumentException("A place in this schematic is damaged")) * U).also { require(abs(it) < 1.5e8) { "A place in this schematic is damaged" } }.roundToInt()
            fun pt(e: Sexp?, i: Int = 1): Pt { val p = Pt(v(e?.num(i)), v(e?.num(i + 1)) + dy); low = max(low, p.y); return p }
            fun local(n: String) = "L$path:$n"
                fun global(n: String) = if (n == "GND" || n == "0") GROUND else "G:$n"
                val here = HashSet<String>()
            /** "D[0..7]" is a bundle of eight nets. */ fun members(n: String): List<String>? = Regex("(.*)\\[(\\d+)\\.\\.(\\d+)](.*)").matchEntire(n)?.let { m -> val (a, x, y, b) = m.destructured; val p = x.toIntOrNull() ?: 0; val q = y.toIntOrNull() ?: 0; if (abs(p - q) > 512) null else (min(p, q)..max(p, q)).map { "$a$it$b" } }
            fun bus(n: String) = '[' in n && members(n) != null || '{' in n && "~{" !in n
            for (w in s.all("wire")) { val p = w["pts"]?.all("xy").orEmpty(); if (p.size >= 2) for ((a, b) in p.zipWithNext()) d.wires += pt(a) to pt(b) }
            for (j in s.all("junction")) joints += pt(j["at"])
            // Bundles that touch each other share their wires by number, whatever they are called.
            val bundles = UnionFind<Any>(); val lines = s.all("bus").flatMap { w -> w["pts"]?.all("xy").orEmpty().zipWithNext().map { (a, b) -> pt(a) to pt(b) } }; lines.forEach { (a, b) -> bundles.join(a, b) }; d.buses += lines
            // An entry is the slanting end of a wire. Where it meets the bus, others may end as well without being joined.
            for (w in s.all("bus_entry")) { val a = pt(w["at"]); val z = w["size"]; val b = a + Pt(v(z?.num(1)), v(z?.num(2))); if (lines.any { (p, q) -> between(a, p, q) || between(b, p, q) }) d.buses += a to b else d.wires += a to b }
            val ties = ArrayList<Pair<Pt, Map<Int, String>>>()
            fun tie(at: Pt, n: String, key: (String) -> String) { val m = members(n) ?: return; val from = Regex("\\[(\\d+)\\.\\.(\\d+)]").find(n)!!.groupValues.drop(1).minOf { it.toInt() }; ties += at to m.withIndex().associate { (i, x) -> from + i to key(x) } }
            for (k in listOf("label", "global_label", "hierarchical_label")) for (l in s.all(k)) { val t = l.word(1).orEmpty(); if (t.isEmpty()) continue; val at = pt(l["at"]); if (bus(t)) { when (k) { "label" -> tie(at, t, ::local); "global_label" -> { tie(at, t, ::global); tie(at, t, ::local) }; else -> { tie(at, t) { "H$path:$it" }; tie(at, t, ::local) } }; continue }
                when (k) { "label" -> { here += t; d.tags += Redraw.Tag(at, local(t), plain(t), 3 + depth) }; "global_label" -> d.tags += Redraw.Tag(at, global(t), plain(t), 1); else -> { d.tags += Redraw.Tag(at, "H$path:$t", plain(t), 4 + depth); d.same += local(t) to "H$path:$t" } } }
            val syms = s["lib_symbols"]?.all("symbol").orEmpty().associate { it.word(1).orEmpty() to symbol(it) }
            for (x in s.all("symbol")) { require(++symbols <= 5000) { "This schematic has more than 5000 parts" }; val id = x["lib_id"]?.word(1).orEmpty(); val sym = syms[x["lib_name"]?.word(1) ?: id] ?: syms[id]; val props = x.all("property").associate { it.word(1).orEmpty() to it.word(2).orEmpty() }; val value = props["Value"].orEmpty()
                val at = pt(x["at"]); val turn = ((x["at"]?.num(3) ?: 0.0) / 90).roundToInt().mod(4); val mirror = x["mirror"]?.word(1); val style = x["convert"]?.num(1)?.toInt() ?: x["body_style"]?.num(1)?.toInt() ?: 1; val uuid = x["uuid"]?.word(1).orEmpty()
                val mine = x["instances"]?.all("project").orEmpty().flatMap { it.all("path") }.let { l -> l.firstOrNull { it.word(1) == "/$first$ids" } ?: l.firstOrNull { it.word(1)?.endsWith(ids) == true && ids.isNotEmpty() } }; val before = old["$ids/$uuid"]
                val ref = mine?.get("reference")?.word(1) ?: before?.first ?: props["Reference"].orEmpty(); val unit = mine?.get("unit")?.num(1)?.toInt() ?: before?.second ?: x["unit"]?.num(1)?.toInt() ?: 1
                if (sym == null) { d.notes += "$ref: the drawing of $id is missing in the file"; continue }
                fun on(p: Pin): Pt { val c = intArrayOf(1, 0, -1, 0)[turn]; val n = intArrayOf(0, 1, 0, -1)[turn]; val px = p.x; val py = -p.y; var a = px * c + py * n; var b = -px * n + py * c; if (mirror == "x") b = -b; if (mirror == "y") a = -a; return at + Pt((a * U).roundToInt(), (b * U).roundToInt()) }
                val pins = sym.pins(unit, style)
                if (sym.power || ref.startsWith("#")) { if ("FLAG" !in id.uppercase() && !ref.startsWith("#FLG")) pins.forEach { val w = if (early && it.name.isNotEmpty() && it.name != "~") it.name else value; d.tags += Redraw.Tag(on(it), global(w), plain(w), 0, if (global(w) == GROUND) LabelKind.GROUND else LabelKind.POWER) }; continue }
                if (sym.all.isEmpty()) continue
                pins.filter { it.hidden && it.type == "power_in" && it.name.isNotEmpty() && it.name != "~" }.forEach { d.tags += Redraw.Tag(on(it), global(it.name), plain(it.name), 2, LabelKind.POWER) }
                val m = matches.getOrPut("$id|$value|${ref.takeWhile { it.isLetter() }}|${props["Sim.Device"]}|${props["Sim.Type"]}|${props["Sim.Params"]}|${props.filterKeys { it.startsWith(KiCadOut.MARK) }}|${sym.all.joinToString { it.number }}") { match(id, value, props, sym) }; val clean = ref.replace(Regex("[^A-Za-z0-9_]"), "_").ifEmpty { "X" }
                m.values[NOTE]?.let { if (noted.add(clean)) d.notes += "$clean: $it" }; if (x["dnp"]?.word(1) == "yes" && noted.add("dnp$clean")) d.notes += "$clean: it is marked as not fitted, but BENCH treats it as fitted"
                // Two pins of one symbol may share a terminal, as the doubled ground pins of a chip do; the drawing keeps the first and joins the rest to it.
                val done = HashMap<String, Pt>(); d.items += Redraw.Item(clean, m.def, pins.mapNotNull { p -> m.pins[p.number]?.let { t -> val o = on(p); val a = done.putIfAbsent(t, o); if (a == null) Redraw.Pin(t, o) else { d.inside += a to o; null } } }, m.values - NOTE, pkg = m.pkg)
                pinsOf[clean] = pinsOf[clean].orEmpty() + m.pins.mapValues { TerminalId(it.value) } }
            for (t in s.all("text")) { val w = t.word(1).orEmpty(); if (w.isBlank()) continue; val at = pt(t["at"]); val l = DirectiveParser.lines(w); if (l.any { it.startsWith(".") }) { val rest = ArrayList<String>(); var inside = false
                for (c in l) { val k = c.substringBefore(' ').lowercase(); if (k == ".subckt") inside = true; when { inside || k == ".model" -> models.append(c).append('\n'); k.removePrefix(".") in DirectiveParser.ANALYSES -> analyses += Analysis(c); k.startsWith(".") && k !in setOf(".end", ".control", ".endc") -> rest += c }; if (k == ".ends") inside = false }; if (rest.isNotEmpty()) d.texts += at to rest.joinToString("\n") } else d.texts += at to w.lines().joinToString("\n") { if (it.startsWith("*") || it.startsWith("+")) " $it" else it } }
            down = low + (30 * U).roundToInt()
            for (x in s.all("sheet")) { val inner = "$path/${x["uuid"]?.word(1).orEmpty()}"
                for (p in x.all("pin")) { val t = p.word(1).orEmpty(); val at = Pt(v(p["at"]?.num(1)), v(p["at"]?.num(2)) + dy); if (bus(t)) tie(at, t) { "H$inner:$it" } else d.tags += Redraw.Tag(at, "H$inner:$t", plain(t), 6 + depth) }
            }
            for ((at, _) in ties) { bundles.add(at); lines.forEach { (a, b) -> if (between(at, a, b)) bundles.join(at, a) } }; lines.forEach { (p, q) -> lines.forEach { (a, b) -> if (between(p, a, b)) bundles.join(p, a); if (between(q, a, b)) bundles.join(q, a) } }
            ties.groupBy { bundles.find(it.first) }.values.forEach { l -> l.drop(1).forEach { (_, m) -> m.forEach { (i, k) -> l[0].second[i]?.let { d.same += it to k } } } }
            for (x in s.all("sheet")) { val props = x.all("property").associate { it.word(1).orEmpty() to it.word(2).orEmpty() }; val f = props["Sheetfile"] ?: props["Sheet file"] ?: ""; val uuid = x["uuid"]?.word(1).orEmpty(); val title = props["Sheetname"] ?: props["Sheet name"] ?: f; val inner = "$path/$uuid"
                val c = file(f); if (c == null) { d.notes += "The sheet \"$title\" is in another file, $f. Pack the whole project (in KiCad: File, Archive Project) and open that ZIP file"; continue }; sheet(c, inner, "$ids/$uuid", title, depth + 1) } }
        sheet(top, "", "", "", 0); if (d.items.isEmpty()) throw IllegalArgumentException("This schematic has no parts")
        val p = d.project(name, if (models.isEmpty()) emptyList() else listOf(ImportedModel("$name.lib", models.toString())), analyses)
        return Opened(p, together(d.notes.distinct()), pinsOf) }

    /** A part of a board without a schematic: its pads as number, name of the pin and net. */
    class Bare(val ref: String, val value: String, val footprint: String, val pads: List<Triple<String, String, String>>)
    /** Makes a schematic of parts side by side, joined by the names of the nets. */
    fun fromBoard(parts: List<Bare>, name: String): Opened { val d = Redraw(lib, 1.0); val pinsOf = LinkedHashMap<String, Map<String, TerminalId>>(); val used = HashSet<String>(); var x = 0; var y = 0; var low = 0
        for (p in parts) { val ref = generateSequence(1) { it + 1 }.map { if (it == 1) p.ref else "${p.ref}_$it" }.first { used.add(it) }; if (p.pads.isEmpty()) continue; val half = (p.pads.size + 1) / 2; val two = p.pads.size == 2
            val pins = p.pads.mapIndexed { i, (n, f, _) -> val left = i < half; Pin(n, f, if (two) 0.0 else if (left) -6 * 1.27 else 6 * 1.27, (if (two) 3 - 6 * i else 2 * (if (left) -i else i - p.pads.size + 1)) * 1.27, if (two) 3 - 2 * i else if (left) 0 else 2, 1.27 * 2, "passive", false) }
            val letter = ref.takeWhile { it.isLetter() }.uppercase(); val m = match(when (letter) { "R", "C", "L" -> if (two) "Device:$letter" else "Board:${p.footprint.substringAfter(':')}"; "D", "LED" -> "Device:${if ("LED" in p.footprint.uppercase() || letter == "LED") "LED" else "D"}"; else -> "Board:${p.footprint.substringAfter(':')}" }, p.value, mapOf("Reference" to ref), Sym(mapOf((1 to 1) to pins), false))
            m.values[NOTE]?.let { d.notes += "$ref: $it" }; if (x > 200) { x = 0; y = low + 8 }; val at = Pt(x + 12, y); val done = HashMap<String, Pt>()
            d.items += Redraw.Item(ref, m.def, pins.mapNotNull { q -> m.pins[q.number]?.let { t -> val o = at + Pt((q.x / 1.27).roundToInt(), -(q.y / 1.27).roundToInt()); low = max(low, o.y); val a = done.putIfAbsent(t, o); if (a == null) Redraw.Pin(t, o) else { d.inside += a to o; null } } }, m.values - NOTE, pkg = m.pkg)
            pins.forEachIndexed { i, q -> val n = p.pads[i].third; if (n.isNotEmpty()) d.tags += Redraw.Tag(at + Pt((q.x / 1.27).roundToInt(), -(q.y / 1.27).roundToInt()), if (n == "GND" || n == "0") GROUND else "G:$n", plain(n.removePrefix("/")), 1, if (n == "GND" || n == "0") LabelKind.GROUND else LabelKind.NET, if (i < half && !two) 2 else 0) }
            pinsOf[ref] = m.pins.mapValues { TerminalId(it.value) }; x += if (two) 12 else 30 }
        if (d.items.isEmpty()) throw IllegalArgumentException("This board has no parts"); return Opened(d.project(name), together(d.notes.distinct()), pinsOf) }
    private fun between(p: Pt, a: Pt, b: Pt) = p.x in min(a.x, b.x)..max(a.x, b.x) && p.y in min(a.y, b.y)..max(a.y, b.y) && (b.x - a.x).toLong() * (p.y - a.y) == (b.y - a.y).toLong() * (p.x - a.x)
    /** Names in KiCad may have a bar, written as ~{RESET}. */
    private fun plain(n: String) = n.replace(Regex("~\\{([^}]*)\\}"), "$1_n").replace("{slash}", "/").replace(' ', '_').ifEmpty { "net" }.take(60)
    private fun symbol(s: Sexp): Sym { val m = LinkedHashMap<Pair<Int, Int>, MutableList<Pin>>()
        for (u in s.all("symbol")) { val f = u.word(1).orEmpty().split('_'); val k = (f.getOrNull(f.size - 2)?.toIntOrNull() ?: 0) to (f.lastOrNull()?.toIntOrNull() ?: 0)
            for (p in u.all("pin")) m.getOrPut(k) { ArrayList() } += Pin(p["number"]?.word(1).orEmpty(), p["name"]?.word(1).orEmpty(), p["at"]?.num(1) ?: 0.0, p["at"]?.num(2) ?: 0.0, ((p["at"]?.num(3) ?: 0.0) / 90).roundToInt().mod(4), p["length"]?.num(1) ?: 0.0, p.word(1).orEmpty(), p.flag("hide")) }
        return Sym(m, s["power"] != null) }

    private fun match(id: String, value: String, props: Map<String, String>, s: Sym): Match { 
        // A part that BENCH wrote itself comes back as it was.
        props[KiCadOut.MARK]?.let { lib.find(PartDefId(it)) }?.let { d -> val pkg = props["${KiCadOut.MARK} package"]?.takeIf { k -> d.packages.any { it.id == k } }; val values = props.filterKeys { it.startsWith(KiCadOut.MARK + " ") && it != "${KiCadOut.MARK} package" }.mapKeys { it.key.removePrefix(KiCadOut.MARK + " ") }.filterKeys { k -> d.fields.any { it.key == k } }
            return Match(d.id.v, KiCadOut.numbers(d, Part(PartId("x"), "X1", d.id, Sheet.ROOT, values, pkg = pkg)).mapValues { it.value.v }, values, pkg) }
        val letter = props["Reference"].orEmpty().takeWhile { it.isLetter() }.uppercase(); val n = id.substringAfter(':').uppercase(); val lab = id.substringBefore(':').uppercase(); val num = s.all.map { it.number }.distinct(); val by = s.all.associate { it.name.uppercase() to it.number }
        fun two(def: String, a: String, b: String, values: Map<String, String> = emptyMap()) = if (num.size == 2 && "1" in num && "2" in num) Match(def, mapOf("1" to a, "2" to b), values) else null
        fun amount(def: String, unit: String, start: String, a: String = "1", b: String = "2"): Match? { val v = number(value, unit); return two(def, a, b, mapOf("value" to (v ?: start)) + if (v == null && value.isNotBlank() && value != "~") mapOf(NOTE to "\"$value\" is not a value BENCH can read, so it is set to $start$unit") else emptyMap()) }
        fun named(def: String, vararg t: String, note: Boolean = true): Match? { val m = t.associate { x -> (by[x] ?: return null) to x }; val known = known(value) ?: known(n); val use = known?.takeIf { k -> k.terminals.map { it.v }.toSet() == t.toSet() }?.id?.v ?: def; return Match(use, m, if (use == def && note) mapOf(NOTE to "BENCH has no ${value.ifBlank { n }}. ${lib.find(PartDefId(def))?.name ?: def} stands in its place") else emptyMap()) }
        source(lab, n, value, props, num)?.let { return it }
        val r = when {
            n in setOf("R", "R_SMALL", "R_US", "R_SMALL_US", "RESISTOR") -> amount("resistor", "", "1k"); n.startsWith("R_POTENTIOMETER") || n.startsWith("R_TRIM") && num.size == 3 -> if (num.toSet() == setOf("1", "2", "3")) Match("potentiometer", mapOf("1" to "1", "2" to "W", "3" to "2"), mapOf("value" to (number(value, "") ?: "10k"))) else null
            n in setOf("C", "C_SMALL", "CAP") -> amount("capacitor", "F", "100n"); n.startsWith("C_POLARIZED") || n in setOf("CP", "CP1", "CP_SMALL") -> amount("capacitor_electrolytic", "F", "10u", "+", "-")
            n == "L" || n.startsWith("L_") && num.size == 2 || n == "INDUCTOR" -> amount("inductor", "H", "10u"); n.startsWith("FERRITEBEAD") -> two("ferrite", "1", "2"); n in setOf("FUSE", "FUSE_SMALL", "POLYFUSE") -> two("fuse", "1", "2")
            n.startsWith("LED") && num.size == 2 -> named(value.lowercase().let { v -> listOf("green", "blue", "white", "yellow", "orange").firstOrNull { it in v } ?: "red" }.let { "led_$it" }, "A", "K", note = false)
            n.startsWith("D_ZENER") -> named("1N4733A", "A", "K"); n.startsWith("D_SCHOTTKY") -> named("1N5819", "A", "K"); num.size == 2 && by.keys.containsAll(listOf("A", "K")) && (n.startsWith("D_") || n == "D" || n == "DIODE" || lab == "DIODE") -> named("1N4148", "A", "K")
            num.size == 3 && by.keys.containsAll(listOf("B", "C", "E")) -> named(if ("PNP" in n) "2N3906" else if ("NPN" in n || known(value) != null || known(n) != null) "2N3904" else return box(id, value, s), "C", "B", "E")
            num.size == 3 && by.keys.containsAll(listOf("G", "D", "S")) -> named(if ("PMOS" in n) "BS250" else if ("NJFET" in n) "2N3819" else if ("PJFET" in n) "2N5460" else if ("NMOS" in n || known(value) != null || known(n) != null) "2N7000" else return box(id, value, s), "D", "G", "S")
            n.startsWith("SW_PUSH") && num.size == 2 -> two("pushbutton", "A", "B"); n == "SW_SPST" -> two("switch", "A", "B"); n == "SW_SPDT" -> if (num.toSet() == setOf("1", "2", "3")) Match("switch_spdt", mapOf("1" to "A", "2" to "C", "3" to "B")) else null
            n == "SPEAKER" -> two("speaker", "1", "2"); n in setOf("BATTERY", "BATTERY_CELL") -> two("vsource", "+", "-", mapOf("value" to (number(value, "V") ?: if (n == "BATTERY") "9" else "1.5")))
            Regex("CONN_01X0*(\\d+)(_.*)?").matches(n) -> pads("header_${num.size}", num); Regex("SCREW_TERMINAL_01X0*(\\d+)").matches(n) -> pads("screw_${num.size}", num)
            else -> (known(value) ?: known(n))?.let { k -> pads(k.id.v, num) } } ?: if (num.size != 2 || "1" !in num || "2" !in num || by.keys.any { it in setOf("A", "K", "+", "-") }) null else when (letter) { "R" -> if (number(value, "") != null) amount("resistor", "", "1k") else null; "C" -> if (number(value, "F") != null) amount("capacitor", "F", "100n") else null; "L" -> if (number(value, "H") != null) amount("inductor", "H", "10u") else null; else -> null }
        return r?.takeIf { m -> val t = lib.find(PartDefId(m.def))?.terminals.orEmpty().toSet(); m.pins.values.all { TerminalId(it) in t } } ?: box(id, value, s) }
    /** A chip that BENCH has, when one of its packages has the same pin numbers. */
    private fun pads(def: String, num: List<String>): Match? { val d = lib.find(PartDefId(def)) ?: return null; val k = d.packages.firstOrNull { it.pads.keys == num.toSet() } ?: d.packages.firstOrNull { p -> num.containsAll(p.pads.filterValues { it != null }.keys) && num.all { it in p.pads || it.toIntOrNull()?.let { x -> x == p.pads.size + 1 } == true } } ?: return null; return Match(d.id.v, k.pads.filterValues { it != null }.mapValues { it.value!!.v }, pkg = k.id) }
    /** The same part by its name, also when a grade or a package is added to it: NE555P, LM358DR, BC547B. */
    private fun known(name: String): PartDefinition? { var a = name.uppercase().trim(); if (a.length < 4 || a.none(Char::isDigit)) return null; val tries = generateSequence(a) { it.dropLast(1).takeIf { x -> x.length >= max(4, a.length - 3) } } + listOf(a + "A", a.substringBefore('-'), a.substringBefore('_')); return tries.filter { it.length >= 4 }.firstNotNullOfOrNull { lib.find(PartDefId(it)) } }
    /** A source or other simulation symbol, from its own settings or from its name. */
    private fun source(lab: String, n: String, value: String, p: Map<String, String>, num: List<String>): Match? { val dev = p["Sim.Device"]?.uppercase(); val v = dev == "V" || lab in setOf("SIMULATION_SPICE", "PSPICE") && n.startsWith("V") && n !in setOf("VCVS"); val i = dev == "I" || lab in setOf("SIMULATION_SPICE", "PSPICE") && n.startsWith("I") && n != "INDUCTOR"; if (!v && !i || num.toSet() != setOf("1", "2")) return null
        val a = Regex("([A-Za-z0-9]+)\\s*=\\s*\"?([^\\s\"]+)").findAll(p["Sim.Params"].orEmpty()).associate { it.groupValues[1].lowercase() to it.groupValues[2] }; fun g(k: String, s: String = "0") = a[k] ?: s
            val type = (p["Sim.Type"] ?: n.drop(1)).uppercase(); var note: String? = null
        val t = when { type == "SIN" && a.isNotEmpty() -> "SIN(${g("dc")} ${g("ampl", "1")} ${g("f", "1k")} ${g("td")} ${g("theta")} ${g("phase")})"; type == "PULSE" && a.isNotEmpty() -> "PULSE(${g("y1")} ${g("y2", "1")} ${g("td")} ${g("tr", "1n")} ${g("tf", "1n")} ${g("tw", "1m")} ${g("per", "2m")})"
            type == "PWL" && p["Sim.Params"].orEmpty().contains("pwl") -> "PWL(" + Regex("pwl=\"([^\"]*)\"").find(p["Sim.Params"].orEmpty())?.groupValues?.get(1).orEmpty() + ")"; a["dc"] != null -> a["dc"]!!
            else -> value.trim().removePrefix("dc ").removePrefix("DC ").let { w -> if (Units.parse(w) != null || Regex("(?i)(dc|ac|sin|sine|pulse|pwl|exp|sffm|am)\\b.*").matches(w)) w else number(w, if (v) "V" else "A") ?: "0".also { note = "its setting \"$value\" could not be read, so it gives 0" } } }
        val ac = a["ac"] ?: Regex("(?i)\\bac\\s+([\\d.]+\\w*)").find(t)?.groupValues?.get(1); return Match(if (v) "vsource" else "isource", mapOf("1" to "+", "2" to "-"), mapOf("value" to t.replace(Regex("(?i)\\bac\\s+[\\d.]+\\w*"), "").replace(Regex("(?i)^dc\\s+"), "").trim().ifEmpty { "0" }) + (ac?.let { mapOf("ac" to it) } ?: emptyMap()) + (note?.let { mapOf(NOTE to it) } ?: emptyMap())) }
    /** A part BENCH does not know becomes a box with the same pins at the same places. */
    private fun box(id: String, value: String, s: Sym): Match { val used = HashSet<String>(); val name = HashMap<String, String>(); fun g(v: Double) = (v / 1.27).roundToInt()
        fun word(p: Pin): String = name.getOrPut(p.number.ifEmpty { "${p.name}@${p.x},${p.y}" }) { val b = plain(p.name.ifEmpty { "~" }).let { if (it == "~" || it.isBlank()) p.number.ifEmpty { "P" } else it }.replace(Regex("[|~/,<>\\s]"), "_"); generateSequence(1) { it + 1 }.map { if (it == 1) b else "${b}_${if (it == 2 && p.number.isNotEmpty()) p.number else "$it"}" }.first { used.add(it) } }
        val units = (1..s.count.coerceAtLeast(1)).map { u -> s.pins(u, 1).distinctBy { it.number.ifEmpty { it } }.let { l -> val seen = HashSet<String>(); l.map { p -> Boxed(word(p), p.number, Pt(g(p.x), -g(p.y)), Pt(g(p.x + p.long * intArrayOf(1, 0, -1, 0)[p.turn]), -g(p.y + p.long * intArrayOf(0, 1, 0, -1)[p.turn]))) }.filter { seen.add(it.t) } } }.filter { it.isNotEmpty() }
        return Match(boxId(value.ifBlank { id.substringAfter(':') }, units).v, s.all.associate { it.number to word(it) }, mapOf(NOTE to "BENCH has no ${value.ifBlank { id.substringAfter(':') }}. It is a box with its pins, for the drawing and the board, without a simulation")) }

    /** The symbols of a .kicad_sym file, as parts that are boxes with the same pins at the same places. */
    fun symbols(text: String): List<SavedPart> { val top = Sexp.read(text); require(top.name == "kicad_symbol_lib") { "This is not a KiCad symbol library" }; val all = top.all("symbol").associateBy { it.word(1).orEmpty() }
        return all.mapNotNull { (n, s) -> var from = s; repeat(5) { from["extends"]?.word(1)?.let(all::get)?.let { from = it } }; val sym = symbol(from); if (sym.power || sym.all.isEmpty()) null else SavedPart("", plain(n), PartDefId(box("", plain(n), sym).def)) }.also { require(it.isNotEmpty()) { all.values.firstNotNullOfOrNull { s -> s["extends"]?.word(1)?.takeIf { p -> p !in all } }?.let { p -> "This symbol builds on $p, which is in another file. Open the whole library instead" } ?: "This library has no parts" } } }

    companion object { /** Whole numbers in a millimetre. */ private const val U = 10_000.0; private const val NOTE = "\u0000note"
        /** A value as people write it on a schematic: "100nF/50V", "4k7", "10 uF", "1M" (mega here, not milli). Null when it is none. */
        fun number(text: String, unit: String): String? { val t = text.trim().replace('Ω', ' ').replace("µ", "u").replace("μ", "u").replace(Regex("(?i)ohms?"), " ").trim(); val m = Regex("^(\\d+(?:[.,]\\d+)?|[.,]\\d+)\\s*(meg|[pnumkKMGgR])?(\\d+)?\\s*([A-Za-z]*).*$").find(t) ?: return null; val (a, s, frac, _) = m.destructured
            if (unit.isEmpty() && s == "" && m.groupValues[4].isNotEmpty() && m.groupValues[4].uppercase() !in setOf("R", "OHM")) return null
            val k = when (s) { "M", "meg" -> "Meg"; "K" -> "k"; "g" -> "G"; "R" -> ""; else -> s }; return a.replace(',', '.') + (if (frac.isNotEmpty() && '.' !in a) ".$frac" else "") + k } }
}
