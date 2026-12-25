package bench.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** How far a model can be trusted. Shown on every part. */
@Serializable enum class ModelQuality { MANUFACTURER, FITTED, GENERIC, FUNCTIONAL }

@Serializable data class SymbolPin(val t: TerminalId, val x: Int, val y: Int, val name: String = "", val number: String = "")

/**
 * One drawable unit. [art] is a list of small drawing commands, so symbols stay data:
 * "L x1 y1 x2 y2 ..." line, "P ..." filled polygon, "C x y r" circle, "A x y r start sweep" arc, "T x y text".
 * A digit in front, as in "1L 0 1 0 -1", draws the command only while the part's switch is in that position.
 */
@Serializable data class SymbolUnit(val name: String = "", val pins: List<SymbolPin>, val art: List<String>)

/**
 * SPICE text for one part. Tokens: `@` is the element name, `<X>` the node on terminal X, `{key}` an evaluated value,
 * `$model` the model name. [models] is text included once per netlist.
 */
@Serializable data class SpiceBinding(val lines: List<String>, val models: List<String> = emptyList(), val quality: ModelQuality)

/** Pad number to terminal. A null terminal is a pad with no connection. */
@Serializable data class PackageMap(val id: String, val pads: Map<String, TerminalId?>, val smd: Boolean = false)

@Serializable data class PinoutSource(val document: String, val url: String? = null, val checked: String)

/** An editable value. [unit] is for display; [choices] limits it to a list. */
@Serializable data class Field(val key: String, val label: String, val default: String, val unit: String = "", val choices: List<String> = emptyList(),
    /** A knob from the first number to the second in steps of the third; "log" at the end spreads it evenly over the decades. */ val dial: String = "")

@Serializable data class PartDefinition(
    val id: PartDefId,
    val name: String,
    val category: String,
    val prefix: String,
    val description: String = "",
    val fields: List<Field> = emptyList(),
    val units: List<SymbolUnit>,
    val spice: SpiceBinding? = null,
    val packages: List<PackageMap> = emptyList(),
    val ratings: Map<String, Double> = emptyMap(),
    val pinoutSource: PinoutSource? = null,
    val datasheet: String? = null,
    val footprintReady: Boolean = false,
    val keywords: List<String> = emptyList(),
    /** Heading inside the category, or empty. */
    val group: String = "",
    /** What can be seen or heard while it runs: a name to "kind node node scale". See docs/PART_FORMAT.md. */
    val shows: Map<String, String> = emptyMap(),
) {
    val terminals: Set<TerminalId> get() = units.flatMapTo(LinkedHashSet()) { u -> u.pins.map { it.t } }

    /** Badges are computed from what exists, so a badge can never promise something missing. */
    val badges: Set<Badge> get() = buildSet {
        if (spice != null) add(Badge.SIMULATE)
        if (packages.isNotEmpty()) add(Badge.BREADBOARD)
        if (footprintReady && packages.isNotEmpty() && pinoutSource != null) add(Badge.PCB)
    }
}

@Serializable enum class Badge(val label: String) {
    @SerialName("simulate") SIMULATE("Simulate"), @SerialName("breadboard") BREADBOARD("Breadboard"), @SerialName("pcb") PCB("PCB")
}

fun interface PartSource { fun find(id: PartDefId): PartDefinition? }

/** The definition of a part, building one on the fly for a part that is an instance of a sheet. */
fun PartSource.of(circuit: Circuit, part: Part): PartDefinition? {
    if (part.definition.v.startsWith(BOX)) return boxPart(part.definition)
    if (!part.definition.v.startsWith(Sheet.PREFIX)) return find(part.definition)
    val sheet = circuit.sheets[SheetId(part.definition.v.removePrefix(Sheet.PREFIX))] ?: return null
    return sheet.asPart()
}

/** A part that exists only through an imported model: "box:NAME|pin,pin,pin". */
const val BOX = "box:"
private fun boxPart(id: PartDefId): PartDefinition? {
    val (name, pins) = id.v.removePrefix(BOX).split('|').takeIf { it.size == 2 } ?: return null
    val ports = pins.split(',').filter { it.isNotEmpty() }.distinct(); if (ports.isEmpty() || ports.size > 200) return null
    return Sheet(SheetId(name), name, ports).asBox().copy(id = id, category = "Imported", prefix = "U")
}

/** Ports go left, right, left, right from a fixed top edge, so adding one never moves the others. An empty name is a gap. */
fun Sheet.asPart(): PartDefinition {
    val pins = ports.mapIndexedNotNull { i, p -> if (p.isEmpty()) null else SymbolPin(TerminalId(p), if (i % 2 == 0) -5 else 5, i / 2 * 2, p) }
    return sheetSymbol(this, pins, -1, maxOf((ports.size + 1) / 2, 1) * 2 - 1)
}

/** An imported model's pins never change, so they are shared evenly between the sides. */
private fun Sheet.asBox(): PartDefinition {
    val left = ports.take((ports.size + 1) / 2); val right = ports.drop(left.size); val h = maxOf(left.size, right.size, 1) * 2
    fun side(l: List<String>, x: Int) = l.mapIndexed { i, p -> SymbolPin(TerminalId(p), x, i * 2 - h / 2 + 1, p) }
    return sheetSymbol(this, side(left, -5) + side(right, 5), -h / 2, h / 2)
}

private fun sheetSymbol(s: Sheet, pins: List<SymbolPin>, top: Int, bottom: Int): PartDefinition {
    val art = listOf("L -4 $top 4 $top 4 $bottom -4 $bottom -4 $top", "T 0 ${top - 1} ${s.name}") +
        pins.map { "L ${it.x} ${it.y} ${if (it.x < 0) -4 else 4} ${it.y}" }
    return PartDefinition(PartDefId(Sheet.PREFIX + s.id.v), s.name, "Sheets", "X", units = listOf(SymbolUnit("", pins, art)))
}
