package bench.library

import kotlin.math.ceil
import bench.model.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable data class RawSymbol(val pins: List<String>, val art: List<String>)
/** [pins] renames symbol pins to part terminals: "+=1IN+ -=1IN-". Left out when the names already match. */
@Serializable data class RawUnit(val symbol: String? = null, val pins: String = "", val left: String = "", val right: String = "", val title: String = "", val name: String = "", /** Width and height of the picture of a display, in grid units. */ val screen: String = "")

/**
 * A part as stored in the data files. Anything left out comes from [base]. See docs/PART_FORMAT.md.
 */
@Serializable data class RawPart(
    val id: String, val base: String? = null, val abstract: Boolean = false,
    val name: String? = null, val category: String? = null, /** Heading inside the category. */ val group: String? = null, val prefix: String? = null, val description: String? = null,
    val fields: List<Field>? = null, val units: List<RawUnit>? = null,
    val spice: List<String>? = null, val quality: ModelQuality? = null,
    /** Which ModelMaker formula to use, and the datasheet figures for it. */
    val maker: String? = null, val data: Map<String, Double> = emptyMap(), val model: String? = null, val uses: List<String>? = null,
    val logic: List<String>? = null, val family: String? = null,
    /** Package name(s) to the terminal on each pin in order; "NC" for none. */
    val packages: Map<String, String>? = null,
    val ratings: Map<String, Double> = emptyMap(), val pinout: PinoutSource? = null, val datasheet: String? = null, val keywords: List<String> = emptyList(), val shows: Map<String, String>? = null,
)
@Serializable data class RawFile(val symbols: Map<String, RawSymbol> = emptyMap(), val parts: List<RawPart> = emptyList(), val subcircuits: Map<String, List<String>> = emptyMap())

class PartLibrary(files: List<RawFile>, private val checked: Set<String> = emptySet()) : PartSource {
    private val symbols = files.flatMap { it.symbols.entries }.associate { it.key to it.value }
    private val subs = files.flatMap { it.subcircuits.entries }.associate { it.key to it.value.joinToString("\n") }
    private val raw = files.flatMap { it.parts }.also { l ->
        l.groupBy { it.id.lowercase() }.values.firstOrNull { it.size > 1 }?.let { error("Part ${it[0].id} is defined twice") }
    }.associateBy { it.id }
    val parts: Map<PartDefId, PartDefinition> = raw.values.filter { !it.abstract }.map { build(merged(it)) }.associateBy { it.id }

    override fun find(id: PartDefId) = parts[id]
    operator fun get(id: String) = parts.getValue(PartDefId(id))
    val categories get() = parts.values.map { it.category }.distinct()

    /** Every word must match somewhere; matches at the start of the name come first. */
    fun search(query: String, category: String? = null): List<PartDefinition> {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return parts.values.filter { category == null || it.category == category }.mapNotNull { p ->
            val name = p.name.lowercase()
            val hay = "$name ${p.category} ${p.description} ${p.keywords.joinToString(" ")} ${p.packages.joinToString(" ") { it.id }}".lowercase()
            if (words.any { it !in hay }) null else p to words.sumOf { w -> if (name == w) 0 else if (name.startsWith(w)) 1 else if (w in name) 2 else 3 as Int }
        }.sortedWith(compareBy({ it.second }, { it.first.name })).map { it.first }
    }

    private fun merged(p: RawPart): RawPart {
        val b = merged(raw[p.base ?: return p] ?: error("${p.id}: unknown base ${p.base}"))
        return p.copy(name = p.name ?: p.id, category = p.category ?: b.category, group = p.group ?: b.group, prefix = p.prefix ?: b.prefix, description = p.description ?: b.description,
            fields = p.fields ?: b.fields, units = p.units ?: b.units, spice = p.spice ?: b.spice, quality = p.quality ?: b.quality, maker = p.maker ?: b.maker,
            data = b.data + p.data, model = p.model ?: b.model, uses = p.uses ?: b.uses, logic = p.logic ?: b.logic, family = p.family ?: b.family, packages = p.packages ?: b.packages,
            ratings = b.ratings + p.ratings, keywords = b.keywords + p.keywords, shows = p.shows ?: b.shows)
    }

    private fun words(s: String) = s.split(Regex("\\s+")).filter { it.isNotEmpty() }

    private fun build(p: RawPart): PartDefinition {
        try {
            val units = (p.units ?: error("no units")).map(::unit)
            val terms = units.flatMap { it.pins }.map { it.t }.toSet()
            val model = p.maker?.let { make(it, p.data) } ?: p.model
            val modelName = "m_" + p.id.lowercase().replace(Regex("[^a-z0-9]"), "_")
            val texts = p.uses.orEmpty().map { subs[it] ?: error("unknown subcircuit $it") } + listOfNotNull(model?.let { ".model $modelName $it" })
            val logic = p.logic?.let { LogicCompiler.compile(modelName, it, p.family ?: error("logic needs a family"), terms.map { t -> t.v }) }
            val lines = logic?.let { listOf(it.call) } ?: p.spice?.map { l ->
                // Datasheet figures may be used directly in the element line as [key].
                Regex("""\[(\w+)]""").replace(l.replace("\$model", modelName)) { (p.data[it.groupValues[1]] ?: error("no figure ${it.value}")).toString() }
            }
            val packs = p.packages.orEmpty().flatMap { (names, order) ->
                val pads = words(order).mapIndexed { i, t -> "${i + 1}" to if (t == "NC") null else TerminalId(t) }.toMap()
                pads.values.filterNotNull().firstOrNull { it !in terms }?.let { error("package $names uses unknown terminal ${it.v}") }
                names.split(",").map { PackageMap(it, pads) }
            }
            return PartDefinition(PartDefId(p.id), p.name ?: p.id, p.category ?: error("no category"), p.prefix ?: error("no prefix"), p.description.orEmpty(), p.fields.orEmpty(), units,
                lines?.let { SpiceBinding(it, texts + listOfNotNull(logic?.text), p.quality ?: error("a model needs a quality label")) }, packs, p.ratings, p.pinout ?: SECOND_SOURCE.takeIf { p.id in checked }, p.datasheet, keywords = p.keywords,
                group = p.group ?: LOGIC.find(p.name ?: p.id)?.value?.let { if (it == "CD4") "CD4000" else it }.orEmpty(), shows = p.shows.orEmpty())
        } catch (e: IllegalStateException) { throw IllegalStateException("${p.id}: ${e.message}", e) }
    }

    /** What builds the model of a part from datasheet figures: diode, npn, nmos… Op-amps share one model. */
    fun maker(id: PartDefId): String? = raw[id.v]?.let { p -> merged(p).let { it.maker ?: "opamp".takeIf { _ -> it.uses == listOf("opamp") } } }
    /** The datasheet figures that the model of a part was built from. */
    fun data(id: PartDefId): Map<String, Double> = raw[id.v]?.let { merged(it).data }.orEmpty()
    /** The equations of a logic chip, so that two chips with the same job can be told. */
    fun logic(id: PartDefId): Any? = raw[id.v]?.let { merged(it).logic }

    fun make(kind: String, d: Map<String, Double>) = when (kind) {
        "diode" -> ModelMaker.diode(d)
        "zener" -> ModelMaker.zener(d.getValue("vz"), d.getValue("izt"), d.getValue("zzt"), d)
        "npn", "pnp" -> ModelMaker.bjt(kind.uppercase(), d)
        "nmos", "pmos" -> ModelMaker.vdmos(kind == "pmos", d)
        "njf", "pjf" -> ModelMaker.jfet(kind.uppercase(), d)
        else -> error("unknown maker $kind")
    }

    private fun unit(u: RawUnit): SymbolUnit {
        if (u.symbol == null) return box(u.title, words(u.left), words(u.right), u.name, words(u.screen).map { it.toInt() })
        val s = symbols[u.symbol] ?: error("unknown symbol ${u.symbol}")
        val rename = words(u.pins).associate { it.substringBeforeLast("=") to it.substringAfterLast("=") }
        val pins = s.pins.map { l -> val (n, x, y) = words(l); SymbolPin(TerminalId(rename[n] ?: n), x.toInt(), y.toInt()) }
        (rename.keys - s.pins.map { words(it)[0] }.toSet()).firstOrNull()?.let { error("symbol ${u.symbol} has no pin $it") }
        return SymbolUnit(u.name, pins, s.art)
    }

    companion object {
        /** Logic chips are told apart by family first. */
        private val LOGIC = Regex("^(74HCT|74HC|74LS|CD4)(?=\\d)")
        private val json = Json { ignoreUnknownKeys = false }
        /** Order does not matter; parts may refer to anything in any file. */
        val FILES = listOf("symbols", "basic", "discrete", "analog", "mixed", "logic", "io", "digital", "devices")

        /** Pin numbers that tools/check_pinouts.py found to agree with an independent list. */
        private val SECOND_SOURCE = PinoutSource("memory, and it agrees with KiCad's symbol library. Check the datasheet of the exact part you buy", checked = "2026-12-24")
        private fun text(name: String) = PartLibrary::class.java.getResourceAsStream("/library/$name")?.use { it.readBytes().decodeToString() }

        fun bundled() = PartLibrary(FILES.mapNotNull { n -> text("$n.json")?.let(::parse) }, text("pinouts-checked.txt").orEmpty().lines().toSet())
        fun parse(text: String) = json.decodeFromString(RawFile.serializer(), text)

        /** A plain rectangle with pins on both sides, two grid units apart. "-" leaves a gap. */
        fun box(title: String, left: List<String>, right: List<String>, name: String = "", screen: List<Int> = emptyList()): SymbolUnit {
            val rows = maxOf(left.size, right.size); val h = maxOf(rows + 1, if (screen.isEmpty()) 0 else (screen[1] + 3) / 2)
            fun long(l: List<String>) = l.maxOfOrNull { it.length } ?: 0
            val w = maxOf(3, if (screen.isEmpty()) ((long(left) + long(right)) * 0.6 / 2 + 1.5).toInt() + 1 else screen[0] / 2 + ceil(maxOf(long(left), long(right)) * 0.62 + 0.9).toInt())
            val glass = screen.map { it / 2.0 }.takeIf { it.isNotEmpty() }?.let { (x, y) -> "L ${-x} ${-y} $x ${-y} $x $y ${-x} $y ${-x} ${-y}" }
            fun side(l: List<String>, x: Int) = l.mapIndexedNotNull { i, t -> if (t == "-") null else SymbolPin(TerminalId(t), x, 2 * i - rows + 1, t) }
            val pins = side(left, -w - 2) + side(right, w + 2)
            return SymbolUnit(name, pins, listOf("L ${-w} ${-h} $w ${-h} $w $h ${-w} $h ${-w} ${-h}", "T 0 ${-h - 1} $title") + listOfNotNull(glass, glass?.let { "~screen $it" }) +
                pins.map { "L ${it.x} ${it.y} ${if (it.x < 0) -w else w} ${it.y}" })
        }
    }
}
