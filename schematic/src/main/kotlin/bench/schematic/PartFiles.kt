package bench.schematic

import bench.model.*
import bench.sim.ModelIndex
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Parts as files: packs of the user's own parts, and symbols and models that other programs wrote. */
class PartFiles(private val lib: PartSource) {
    @Serializable private class Pack(val bench: String = "", val version: Int = 0, val parts: List<SavedPart> = emptyList())
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    fun pack(parts: List<SavedPart>): ByteArray = json.encodeToString(Pack.serializer(), Pack("parts", 1, parts)).encodeToByteArray()

    /** All parts of a file. Throws an [IllegalArgumentException] in words when there is none. */
    fun open(name: String, bytes: ByteArray): List<SavedPart> { val text = ModelIndex.decode(bytes); val head = text.trimStart().take(400); val stem = name.substringBeforeLast('.').take(40)
        val found = when { head.startsWith("{") -> pack(text); head.startsWith("(kicad_symbol_lib") -> KiCad(lib).symbols(text); head.startsWith("(") -> throw IllegalArgumentException("This KiCad file holds no symbols. Open drawings and boards from the home screen, and footprints on the board")
            Regex("(?i)^version \\S+\\s+symboltype").containsMatchIn(head) -> listOf(asy(text, stem)); else -> models(name, text) }
        require(found.size <= MOST) { "This file has ${found.size} parts, and BENCH opens up to $MOST at once" }; return found.filter(::sound).also { require(it.isNotEmpty()) { "BENCH cannot use any part of this file" } } }

    private fun pack(text: String): List<SavedPart> { val p = runCatching { json.decodeFromString(Pack.serializer(), text) }.getOrNull(); require(p?.bench == "parts") { "This is not a part pack" }; require(p!!.version == 1) { "This pack comes from a newer BENCH. Update the app first" }; return p.parts }

    /** Whether a part can be placed and saved. A pack may come from anywhere. */
    private fun sound(s: SavedPart): Boolean = runCatching { require(s.name.isNotBlank() && s.name.length <= 80 && s.values.size <= 100 && s.values.all { it.key.length <= 60 && it.value.length <= 200_000 } && (s.file?.text?.length ?: 0) <= 5_000_000 && (s.file?.file?.length ?: 1) in 1..200 && (s.tolerance ?: 0.0) in 0.0..1.0)
        require(!s.definition.v.startsWith(Sheet.PREFIX)); val (p, id) = Editor(lib).place(Project("x", "x"), s.definition, Placement(Pt(0, 0))); val q = s.fill(p, id); val d = lib.of(q.circuit, q.circuit.parts.getValue(id))!!; require(d.terminals.isNotEmpty() && (s.pkg == null || d.packages.any { it.id == s.pkg })); s.model?.let { m -> require(m.nodes.all { it in d.terminals } && ModelIndex.kindOf(q.models, m.name) != null) }; ProjectFile.check(q) }.isSuccess

    /** A symbol of LTspice becomes a box with its pins at the same places. */
    private fun asy(text: String, name: String): SavedPart { class P(val at: Pt, var name: String = "", var order: Int = 0); val pins = ArrayList<P>(); fun n(s: String?) = s?.toIntOrNull()?.takeIf { it in -20_000..20_000 } ?: throw IllegalArgumentException("A pin of this symbol is damaged")
        for (l in text.lineSequence()) { val w = l.trim().split(Regex("\\s+"), 3); if (w[0] == "PIN") { val x = l.trim().split(Regex("\\s+")); pins += P(Pt(Math.floorDiv(n(x.getOrNull(1)) + 4, 8), Math.floorDiv(n(x.getOrNull(2)) + 4, 8))) } else if (w[0] == "PINATTR" && w.size == 3) pins.lastOrNull()?.let { if (w[1] == "PinName") it.name = w[2] else if (w[1] == "SpiceOrder") it.order = w[2].toIntOrNull() ?: 0 } }
        require(pins.isNotEmpty()) { "This symbol has no pins" }; val used = HashSet<String>(); val l = pins.sortedBy { it.order }.mapIndexed { i, p -> val base = p.name.replace(Regex("[|~/,<>\\s]"), "_").ifEmpty { "${i + 1}" }; Boxed(generateSequence(1) { it + 1 }.map { if (it == 1) base else "${base}_$it" }.first(used::add), "${i + 1}", p.at, p.at) }
        return SavedPart("", name, boxId(name, listOf(l))) }

    /** Every subcircuit of a SPICE file becomes a box with its pins, and every plain model the part of its kind. */
    private fun models(name: String, text: String): List<SavedPart> { val l = ModelIndex.entries(text); require(l.isNotEmpty()) { "BENCH found no parts in $name. It opens part packs, KiCad symbols (.kicad_sym), LTspice symbols (.asy) and SPICE models" }; val file = ImportedModel(name.take(100), text)
        return l.mapNotNull { e -> if (e.element == 'x') { val pins = e.pins.map { it.replace(Regex("[|~/,<>\\s]"), "_") }; if (pins.isEmpty() || pins.toSet().size != pins.size) null else SavedPart("", e.name, PartDefId("$BOX${e.name.replace('|', '_')}|${pins.joinToString(",")}"), model = ModelRef(e.name, pins.map(::TerminalId)), file = file) }
            else { val (def, nodes) = KIND[e.type] ?: return@mapNotNull null; SavedPart("", e.name, PartDefId(def), model = ModelRef(e.name, nodes.split(' ').map(::TerminalId)), file = file) } } }

    private companion object { const val MOST = 1000
        /** The part whose drawing and body a plain model takes, and its terminals in the order of the netlist. */
        val KIND = mapOf("d" to ("1N4148" to "A K"), "npn" to ("2N3904" to "C B E"), "pnp" to ("2N3906" to "C B E"), "vdmos" to ("2N7000" to "D G S"), "nmos" to ("2N7000" to "D G S S"), "pmos" to ("BS250" to "D G S S"), "njf" to ("2N3819" to "D G S"), "pjf" to ("2N5460" to "D G S")) }
}
