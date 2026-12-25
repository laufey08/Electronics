package bench.sim

import bench.firmware.IntelHex
import bench.model.*

/** The SPICE text for a circuit, and how to find a pin's current in the results. */
class SpiceDeck(val lines: List<String>, val problems: List<String>, val notes: List<String>, val usesImported: Boolean)

/**
 * What to change for one run of a sweep. [spread] gives a multiplier for a toleranced part.
 */
class RunVariation(
    val params: Map<String, Double> = emptyMap(), val tempC: Double? = null, val models: Map<String, String> = emptyMap(),
    val spread: (Part) -> Double = { 1.0 }, val label: String = "",
)

object Names {
    /** ngspice ignores case and treats many characters as separators. */
    fun node(net: String) = if (net == GROUND) "0" else net.lowercase().replace("+", "_p").replace("-", "_n").replace(Regex("[^a-z0-9_.#]"), "_")
    fun element(ref: String) = ref.lowercase().replace(Regex("[^a-z0-9_]"), "_")
    fun sense(ref: String, t: TerminalId) = "v_i_${element(ref)}_${node(t.v)}"
    /** The point between that ammeter and the part. */
    fun inner(ref: String, t: TerminalId) = "i_${element(ref)}_${node(t.v)}"
    /** The vector holding the current flowing *into* terminal [t] of the part. */
    fun current(ref: String, t: TerminalId) = sense(ref, t) + "#branch"
}

/**
 * Turns the circuit into SPICE. Values are always written as plain numbers, so ngspice never has to interpret "4k7" or "M".
 * Every part gets a 0 V source in series with all pins but the last. That is SPICE's ammeter: it adds no resistance.
 */
class NetlistWriter(private val project: Project, private val lib: PartSource, private val nets: Map<NetId, Net> = project.circuit.nets,
    /** Pins of microcontrollers that are connected to nothing and are left out of the calculation. */ private val loose: Set<PinRef> = emptySet()) {
    private val circuit = project.circuit
    private val problems = ArrayList<String>()
    private val notes = ArrayList<String>()
    private val models = LinkedHashSet<String>()

    fun write(d: Directives, v: RunVariation = RunVariation(), currents: Boolean = true): SpiceDeck {
        val scope = ParamScope(circuit.params + d.params, v.params)
        val out = ArrayList<String>()
        out += "* ${project.name.replace('\n', ' ')}"
        val used = circuit.parts.values.mapNotNullTo(HashSet()) { it.definition.v.takeIf { d -> d.startsWith(Sheet.PREFIX) }?.removePrefix(Sheet.PREFIX) }
        for (sheet in circuit.sheets.values) {
            if (sheet.id != Sheet.ROOT && sheet.id.v !in used) continue
            val body = sheet(sheet.id, scope, v, currents)
            if (sheet.id == Sheet.ROOT) out += body else {
                out += ".subckt ${sheetName(sheet)} ${sheet.ports.filter { it.isNotEmpty() }.joinToString(" ") { node(sheet.id, it) }}"; out += body; out += ".ends"
            }
        }
        if (circuit.sheets.size > 1) supplies.sorted().forEach { out += ".global $it" }
        // Every point leaks a little to ground, as in reality. Without it a loose pin or a point between two capacitors has no defined voltage, and the engine fails or guesses.
        out += ".options rshunt=1e12"
        circuit.assumedGround()?.let { g -> out += "v_assumed_ground ${Names.node(g.name)} 0 0"; notes += "No ground is drawn, so voltages are measured from ${g.name}." }
        out += models.flatMap { it.lines() }
        (circuit.params + d.params).forEach { p ->
            runCatching { scope.param(p.name) }.onSuccess { out += ".param ${p.name}=$it" }.onFailure { problems += it.message.orEmpty() }
        }
        v.params.filterKeys { k -> (circuit.params + d.params).none { it.name.equals(k, true) } }.forEach { (k, x) -> out += ".param $k=$x" }
        v.tempC?.let { out += ".temp $it" }
        val imported = project.models.associateBy { it.file.lowercase() }
        for (l in d.circuit) {
            val word = l.substringBefore(' ').lowercase()
            if (word == ".include" || word == ".inc" || word == ".lib") {
                val name = l.substringAfter(' ').trim().trim('"').substringAfterLast('/').substringAfterLast('\\').lowercase()
                if (name !in imported) problems += "The file \"$name\" has not been imported into this project"
            } else if (DirectiveParser.safe(l) && (word != ".temp" || v.tempC == null)) out += l
        }
        imported.values.forEach { m -> out += safeModelText(m.text) }
        out += ".end"
        // A line break hidden in a name or value would start a new instruction.
        for (i in out.indices) if (out[i].any { it < ' ' }) out[i] = out[i].map { if (it < ' ') ' ' else it }.joinToString("")
        // ngspice pastes {a+b} into formulas without brackets, so x/{a+b} would silently become x/a+b. Only B lines hold formulas.
        for (i in 1 until out.size) if (out[i].startsWith("b", true) && '{' in out[i]) out[i] = out[i].replace("{", "({").replace("}", "})")
        return SpiceDeck(out, problems.distinct(), notes.distinct(), project.models.isNotEmpty())
    }

    /** Supply names, which mean the same net on every sheet. */
    private val supplies = project.schematic.labels.filter { it.kind == LabelKind.POWER }.mapTo(HashSet()) { Names.node(it.name) } - "0"
    private val supplyOn = project.schematic.labels.filter { it.kind == LabelKind.POWER }.mapTo(HashSet()) { it.sheet to Names.node(it.name) }
    /** A plain net on a sub-sheet that happens to be called like a supply stays local. */
    private fun node(sheet: SheetId, name: String) = Names.node(name).let { if (sheet != Sheet.ROOT && it in supplies && (sheet to it) !in supplyOn) it + "_local" else it }

    private fun sheetName(s: Sheet) = "sheet_" + Names.element(s.id.v)

    private fun sheet(id: SheetId, scope: ParamScope, v: RunVariation, currents: Boolean): List<String> {
        val nodeOf = HashMap<PinRef, String>()
        nets.values.filter { it.sheet == id }.groupBy { Names.node(it.name) }.values.filter { it.size > 1 }.forEach { same ->
            problems += "The nets ${same.joinToString(" and ") { it.name }} would be joined, because SPICE ignores capitals and symbols. Rename one" }
        nets.values.filter { it.sheet == id }.forEach { n -> n.pins.forEach { nodeOf[it] = node(id, n.name) } }
        val out = ArrayList<String>()
        for (part in circuit.parts.values.filter { it.sheet == id }.sortedBy { it.refDes }) {
            val def = lib.of(circuit, part)
            if (def == null) { problems += "${part.refDes}: this part is not in the library"; continue }
            val terms = def.terminals.toList()
            val raw = terms.associateWith { t -> nodeOf[PinRef(part.id, t)] ?: "nc_${Names.element(part.refDes)}_${Names.node(t.v)}" }
            if (terms.none { PinRef(part.id, it) in nodeOf } && terms.isNotEmpty()) continue
            val sub = part.definition.v.startsWith(Sheet.PREFIX)
            if (!sub && def.spice == null && part.model == null) { problems += "${part.refDes}: ${def.name} has no simulation model"; continue }
            val inner = HashMap(raw)
            if (currents) terms.dropLast(1).filter { PinRef(part.id, it) !in loose }.forEach { t ->
                inner[t] = Names.inner(part.refDes, t)
                out += "${Names.sense(part.refDes, t)} ${raw[t]} ${inner[t]} 0"
            }
            if (sub) {
                val s = circuit.sheets.getValue(SheetId(part.definition.v.removePrefix(Sheet.PREFIX)))
                out += "x_${Names.element(part.refDes)} ${s.ports.filter { it.isNotEmpty() }.joinToString(" ") { inner.getValue(TerminalId(it)) }} ${sheetName(s)}"
            } else element(part, def, inner.mapValues { (t, n) -> if (PinRef(part.id, t) in loose) Chips.LOOSE + n else n }, scope, v).forEach { l -> if (l.startsWith(Chips.CHIP) || l.startsWith(Chips.PART)) { if (id == Sheet.ROOT) out += if (l.startsWith(Chips.PART)) digital(l) else chip(l, part) else problems += "${part.refDes}: ${def.name} can only be simulated on the main sheet" } else out += l }
        }
        return out
    }

    /** A microcontroller lives outside ngspice (native/chips/world.h). Here it leaves two resistors for every pin, one for its supply current, and its program. */
    private fun chip(line: String, part: Part): List<String> {
        val c = Chips.Use.of(line); val ref = Names.element(part.refDes); val out = arrayListOf(line)
        for ((pin, node) in c.pins) if (!node.startsWith(Chips.LOOSE)) { val n = pin.lowercase(); out += "rh_${ref}_$n ${c.vcc} $node 1e8"; out += "rl_${ref}_$n $node ${c.gnd} 1e8" }
        out += "rcc_$ref ${c.vcc} ${c.gnd} 1e8"; if (c.reset != null) out += "rr_$ref ${c.vcc} ${c.reset} 45k"
        val f = project.firmware.firstOrNull { it.part == part.id && it.hex.isNotBlank() }; if (f == null) notes += "${part.refDes} has no program yet, so it does nothing"
        val code = try { f?.let { IntelHex.read(it.hex, c.chip.flash) } } catch (e: IllegalArgumentException) { problems += "${part.refDes}: ${e.message}"; null }
        out += "${Chips.FLASH}$ref ${code?.joinToString("") { "%02x".format(it) }.orEmpty()}"; return out
    }

    /** A display, sensor or module does the same, with the resistors that sit on it. */
    private fun digital(line: String): List<String> { val c = Chips.Other(line); val out = arrayListOf(line)
        for ((pin, node) in c.pins) if (!node.startsWith(Chips.LOOSE)) { val n = pin.lowercase(); out += "rh_${c.ref}_$n ${c.top} $node 1e8"; out += "rl_${c.ref}_$n $node ${c.gnd} 1e8"; c.pulls.firstOrNull { it.first == pin }?.let { out += "rp_${c.ref}_$n ${c.top} $node ${it.second}" } }
        c.vcc?.let { out += "rcc_${c.ref} $it ${c.gnd} 1e8" }; return out }

    private fun element(part: Part, def: PartDefinition, node: Map<TerminalId, String>, scope: ParamScope, v: RunVariation): List<String> {
        val ref = Names.element(part.refDes)
        part.model?.let { m ->
            val name = v.models[m.name.lowercase()] ?: m.name
            val kind = ModelIndex.kindOf(project.models, name)
            if (kind == null) { problems += "${part.refDes}: the model \"$name\" was not found in the imported files"; return emptyList() }
            return listOf("$kind$ref ${m.nodes.joinToString(" ") { node[it] ?: "0" }} $name")
        }
        val s = def.spice!!
        s.models.forEach { models += it }
        if (s.quality != ModelQuality.MANUFACTURER) notes += "${def.name}: ${qualityNote(s.quality)}"
        val values = HashMap<String, String>()
        fun number(name: String): Double {
            val f = def.fields.firstOrNull { it.key == name } ?: return scope.param(name)
            return if (f.choices.isNotEmpty()) f.choices.indexOf(part.values[name] ?: f.default).toDouble() else values.getValue(name).toDouble()
        }
        for (f in def.fields) {
            val text = part.values[f.key] ?: f.default
            values[f.key] = when {
                f.choices.isNotEmpty() -> text
                f.unit == TEXT -> try { waveText(text, scope) } catch (e: ExprException) { problems += "${part.refDes} ${f.label}: ${e.message}"; "0" }
                f.unit in PLAIN -> text
                else -> try {
                    val x = scope.value(text)
                    (if (f.key == "value") x * v.spread(part) else x).toString()
                } catch (e: ExprException) { problems += "${part.refDes} ${f.label}: ${e.message}"; "0" }
            }
        }
        val known by lazy { nets.values.mapTo(HashSet()) { Names.node(it.name) } + "0" }
        for (f in def.fields) if (f.unit == TEXT) Regex("(?i)\\bv\\(([^()]+)\\)").findAll(values.getValue(f.key)).flatMap { it.groupValues[1].split(',') }
            .map { it.trim() }.filter { Names.node(it) !in known }.forEach { problems += "${part.refDes}: its formula uses V($it), but no net is called $it" }
        // "?limit " in front of a line keeps it only when that field is not zero, "!limit " only when it is. "?<VIN> " and "!<VIN> " ask whether anything is connected to that pin.
        fun wired(t: String) = nets.values.any { n -> PinRef(part.id, TerminalId(t)) in n.pins && n.pins.size > 1 }
        val lines = s.lines.mapNotNull { l -> val m = only.find(l) ?: return@mapNotNull l; l.substring(m.value.length).takeIf { (if (m.groupValues[3].isNotEmpty()) wired(m.groupValues[3]) else number(m.groupValues[2]) != 0.0) == (m.groupValues[1] == "?") } }
        return lines.map { l -> fill(powers(tables(l, part, values), part, values), ref, node, values, ::number) }
    }

    /** `{bits field bit size}`: bit number `bit` of every hex digit in a field, as a lookup table of `size` entries. Missing digits count as 0. */
    private fun tables(line: String, part: Part, values: Map<String, String>) = table.replace(line) { m ->
        val (f, bit, size) = m.destructured; val digits = values.getValue(f).filterNot { it.isWhitespace() || it == ',' }
        if (digits.any { it.digitToIntOrNull(16) == null } || digits.length > size.toInt()) problems += "${part.refDes}: the table must be at most $size digits, each 0 to 9 or A to F"
        (0 until size.toInt()).joinToString("") { i -> ((digits.getOrNull(i)?.digitToIntOrNull(16) ?: 0) shr bit.toInt() and 1).toString() }
    }

    /** `{power field}`: the power lost in the part that the field names, from the voltage and current of each of its pins. */
    private fun powers(line: String, part: Part, values: Map<String, String>) = power.replace(line) { m ->
        val other = circuit.parts.values.firstOrNull { it.refDes.equals(values.getValue(m.groupValues[1]).trim(), true) && it.sheet == part.sheet && it.id != part.id }
        val pins = other?.let { lib.of(circuit, it) }?.terminals?.toList().orEmpty(); val nets = nets.values.filter { it.sheet == part.sheet }
        fun node(t: TerminalId) = nets.firstOrNull { n -> PinRef(other!!.id, t) in n.pins }?.let { Names.node(it.name) }
        val last = pins.lastOrNull()?.let(::node)
        if (last == null) { problems += "${part.refDes}: there is no connected part called \"${values[m.groupValues[1]]}\" on this sheet"; return@replace "0" }
        pins.dropLast(1).filter { node(it) != null }.joinToString("+", "(", ")") { "v(${node(it)},$last)*i(${Names.sense(other!!.refDes, it)})" }
    }

    private fun qualityNote(q: ModelQuality) = when (q) {
        ModelQuality.GENERIC -> "typical behaviour, not one manufacturer's exact part"
        ModelQuality.FUNCTIONAL -> "does the ideal job; real-world detail is left out"
        ModelQuality.FITTED -> "fitted to datasheet curves"
        ModelQuality.MANUFACTURER -> ""
    }

    companion object {
        /** Marks a field whose value is SPICE text (a waveform, for example) and not a number. */
        const val TEXT = "text"
        /** Fields that are neither numbers nor waveforms: a table of hex digits, or the name of another part. */
        val PLAIN = setOf("hex", "part", "words")
        private val table = Regex("""\{bits (\w+) (\d+) (\d+)\}""")
        private val power = Regex("""\{power (\w+)\}""")
        private val only = Regex("""^([?!])(?:(\w+)|<([^>]+)>) """)
        private val token = Regex("""<([^>]+)>|\{(\w+)\}|\{=([^}]*)\}|\b([a-z])@|@""")

        /**
         * `r@` becomes the element name: R1 stays r1, and a part called T1 becomes rt1, because SPICE reads the first letter as the kind.
         * `{=...}` is worked out from the part's own values.
         */
        fun fill(template: String, ref: String, node: Map<TerminalId, String>, values: Map<String, String>, number: (String) -> Double) = token.replace(template) { m ->
            when {
                m.value == "@" -> ref
                m.groupValues[4].isNotEmpty() -> if (ref.startsWith(m.groupValues[4])) ref else m.groupValues[4] + ref
                m.groupValues[3].isNotEmpty() -> Expr.eval(m.groupValues[3], number).toString()
                m.groupValues[1].isNotEmpty() -> node[TerminalId(m.groupValues[1])] ?: error("Unknown terminal ${m.value} in \"$template\"")
                else -> values[m.groupValues[2]] ?: error("Unknown value ${m.value} in \"$template\"")
            }
        }

        private val insideWave = Regex("""(?i)\{[^}]*\}|\b[vi]\([^()]*\)|(?<![\w.])[-+]?(?:\d+\.?\d*|\.\d+)(?:e[-+]?\d+)?[a-z0-9µμ]*""")

        private val wave = Regex("(?i)^(sine?|pulse|pwl|exp|sffm|am|trnoise|trrandom|bits)\\b")

        /** A waveform such as SINE(0 {A} 4k7) with every number written plainly. A bare value is a DC level. */
        fun waveText(text: String, scope: ParamScope): String {
            val t = text.replace('\n', ' ').trim()
            Units.parse(t)?.let { return it.value.toString() }
            if (t.startsWith("{") && t.endsWith("}")) return scope.value(t).toString()
            // In a formula V(a)-{x} must stay correct when x is negative; in a waveform such as SINE(...) brackets are not needed.
            fun plain(x: Double) = if (wave.containsMatchIn(t)) "$x" else "($x)"
            return insideWave.replace(t) { m -> if (m.value.startsWith("{")) plain(scope.value(m.value)) else if (m.value[0].isLetter()) m.value else Units.parse(m.value)?.value?.toString() ?: m.value }
                .replace(Regex("(?i)\\bsine\\s*\\("), "SIN(").let { w -> bits.matchEntire(w)?.let { pattern(it.groupValues[1]) } ?: w }
        }
        private val bits = Regex("(?i)\\s*bits\\s*\\(([^)]*)\\)\\s*")
        /** BITS(low high bits-per-second) becomes 127 bits in an order without a pattern (PRBS-7), over and over. Every run gets the same ones. */
        private fun pattern(args: String): String { val a = args.trim().split(Regex("[\\s,]+")).map { it.toDoubleOrNull() }; if (a.size != 3 || a.any { it == null || !it.isFinite() } || a[2]!! <= 0) throw ExprException("Random bits need three numbers: BITS(low high bits per second)")
            val t = 1 / a[2]!!; val seq = prbs7(); val o = StringBuilder("PWL(0 ${a[seq[0]]} ${0.001 * t} ${a[seq[0]]}"); for (i in 1..seq.size) { val b = seq[i % seq.size]; val was = seq[i - 1]; if (b != was || i == seq.size) o.append(" ${i * t} ${a[was]} ${(i + 0.001) * t} ${a[b]}") }; return "$o) r=${0.001 * t}" }
        /* The simulator starts again only at one of the listed times. */
        /** The bits of x^7 + x^6 + 1: in 127 steps every row of seven bits comes once, except seven zeros. */
        fun prbs7(): List<Int> { var s = 0x7F; return List(127) { val b = (s shr 6 xor (s shr 5)) and 1; s = (s shl 1 or b) and 0x7F; b } }

        /** Imported text may only define models. Everything else, above all what could run a command or open a file, is dropped. */
        fun safeModelText(text: String): List<String> {
            var control = false
            return DirectiveParser.lines(text).filter { l ->
                val w = l.takeWhile { !it.isWhitespace() }.lowercase()
                if (w.startsWith(".control")) control = true
                val keep = !control && DirectiveParser.safe(l) && w != ".options" && w != ".option"
                if (w.startsWith(".endc")) control = false
                keep
            }
        }
    }
}

/** Finds .model and .subckt definitions inside imported files. */
object ModelIndex {
    data class Entry(val name: String, val element: Char, val pins: List<String>, val type: String)

    private val elementFor = mapOf("npn" to 'q', "pnp" to 'q', "nmos" to 'm', "pmos" to 'm', "vdmos" to 'm', "njf" to 'j', "pjf" to 'j',
        "nmf" to 'z', "pmf" to 'z', "d" to 'd', "r" to 'r', "c" to 'c', "l" to 'l', "sw" to 's', "csw" to 'w')

    fun entries(text: String): List<Entry> {
        var depth = 0
        return DirectiveParser.lines(text).mapNotNull { l ->
            val t = l.split(Regex("""[\s()]+""")).filter { it.isNotEmpty() }
            when (t.firstOrNull()?.lowercase()) {
                ".subckt" -> if (depth++ == 0 && t.size > 1)
                    Entry(t[1], 'x', t.drop(2).takeWhile { !it.equals("params:", true) && '=' !in it }, "subckt") else null
                ".ends" -> { depth--; null }
                ".model" -> if (depth == 0 && t.size > 2) elementFor[t[2].lowercase()]?.let { Entry(t[1], it, if (it == 'm' && !t[2].equals("vdmos", true)) listOf("D", "G", "S", "S") else defaultPins(it), t[2].lowercase()) } else null
                else -> null
            }
        }
    }

    /** LTspice saves in UTF-16 or Windows-1252, other tools in UTF-8. */
    fun decode(b: ByteArray): String = when {
        b.size > 1 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16LE)
        b.size > 1 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16BE)
        b.size > 3 && b[1] == 0.toByte() && b[3] == 0.toByte() -> String(b, Charsets.UTF_16LE)
        else -> try { Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(b)).toString() } catch (e: java.nio.charset.CharacterCodingException) { String(b, charset("windows-1252")) }
    }.removePrefix("\uFEFF")

    /** Lines that LTspice understands and ngspice does not: its built-in logic and op-amp devices. */
    fun unsupported(text: String): List<String> = DirectiveParser.lines(text).filter { l -> val w = l.substringBefore(' ').lowercase(); (w[0] == 'a' && "%" !in l && Regex("(?i)\\b(and|or|xor|schmitt\\w*|buf\\w*|inv|dflop|srflop|varistor|modulat\\w*|sampleholder|phasedet|counter|ota)\\b").containsMatchIn(l)) || w in setOf(".machine", ".wave", ".ferret", ".stimulus") }

    private fun defaultPins(e: Char) = when (e) { 'q' -> listOf("C", "B", "E"); 'm' -> listOf("D", "G", "S"); 'j', 'z' -> listOf("D", "G", "S"); 's' -> listOf("+", "-", "C+", "C-"); else -> listOf("+", "-") }

    fun kindOf(files: List<ImportedModel>, name: String): Char? =
        files.firstNotNullOfOrNull { f -> entries(f.text).firstOrNull { it.name.equals(name, true) }?.element }
}
