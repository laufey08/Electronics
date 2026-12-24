package bench.schematic

import bench.model.*

/** One thing worth checking. [items] and [at] let the screen jump to it. */
data class Finding(val error: Boolean, val what: String, val fix: String, val items: Set<Item> = emptySet(), val sheet: SheetId = Sheet.ROOT, val at: Pt? = null)

/** Looks for common wiring mistakes before simulating. */
class Erc(private val lib: PartSource) {
    private val blocksDc = setOf("isource", "bi", "vccs", "cccs", "varactor", "sw_v", "sw_i", "sw_t", "switch", "pushbutton")
    private fun sourceLike(d: String) = d in SOURCES

    fun check(project: Project): List<Finding> {
        val p = project.withNets(lib); val out = ArrayList<Finding>(); val parts = p.circuit.parts
        if (parts.isEmpty()) return out
        fun syms(ids: Iterable<PartId>) = ids.toSet().let { s -> p.schematic.symbols.filter { it.part in s }.mapTo(LinkedHashSet<Item>()) { Item.Sym(it.part, it.unit) } }
        fun where(id: PartId) = p.schematic.symbols.firstOrNull { it.part == id }?.place?.at

        parts.values.groupBy { it.refDes.lowercase() }.values.filter { it.size > 1 }.forEach { l -> out += Finding(true, "${l.size} parts are called ${l[0].refDes}", "Give each part its own name.", syms(l.map { it.id }), l[0].sheet, where(l[0].id)) }
        p.circuit.assumedGround()?.let { g -> out += Finding(false, "There is no ground, so ${g.name} counts as 0 V", "Every voltage is measured from there. To choose another point, place a ground symbol on it.", syms(g.pins.map { it.part }), at = where(g.pins.first().part)) }

        for (part in parts.values) {
            val d = lib.of(p.circuit, part)
            if (d == null) { out += Finding(true, "${part.refDes} uses a part this library does not have", "Replace it, or update BENCH.", syms(listOf(part.id)), part.sheet, where(part.id)); continue }
            if (d.spice == null && part.model == null && !part.definition.v.startsWith(Sheet.PREFIX)) out += Finding(true, "${part.refDes} has no simulation model", "It can stay in the drawing, but the circuit cannot be simulated with it.", syms(listOf(part.id)), part.sheet, where(part.id))
        }
        val byPart = HashMap<PartId, HashMap<TerminalId, Net>>(); p.circuit.nets.values.forEach { n -> n.pins.forEach { byPart.getOrPut(it.part) { HashMap() }[it.terminal] = n } }

        // Loose pins, grouped so a chip with ten spare pins gives one message.
        val labelled = p.schematic.labels.map { it.sheet to it.name.lowercase() }.toSet()
        for ((id, pins) in byPart) { val part = parts[id] ?: continue
            val loose = pins.filter { (_, n) -> n.pins.size == 1 && (n.sheet to n.name.lowercase()) !in labelled && n.name != GROUND }.keys
            // An open wiper, an unused switch contact or a spare transformer tap is ordinary wiring.
            if (loose.size <= pins.size - 2 && lib.of(p.circuit, part)?.category in setOf("Passive", "Switches")) continue
            if (loose.isNotEmpty()) out += Finding(false, "${part.refDes}: ${if (loose.size == 1) "pin ${loose.first().v} is" else "pins ${loose.joinToString { it.v }} are"} not connected", "Connect it, or leave it if that is intended. Unused inputs of real chips should be tied to a supply.", syms(listOf(id)), part.sheet, where(id)) }

        for ((id, pins) in byPart) { val part = parts[id] ?: continue
            if (sourceLike(part.definition.v) && pins.size == 2 && pins.values.toSet().size == 1) out += Finding(true, "${part.refDes} is shorted: both ends are on ${pins.values.first().name}", "Remove the wire that joins its two ends.", syms(listOf(id)), part.sheet, where(id)) }
        // A wire hidden behind a part joins both its ends, so the current goes around the part. Reading it off the drawing is nearly impossible.
        for ((id, pins) in byPart) { val part = parts[id] ?: continue
            if (!sourceLike(part.definition.v) && pins.size == 2 && pins.values.toSet().size == 1) out += Finding(false, "${part.refDes} is bypassed: both ends are on ${pins.values.first().name}", "The current takes the wire and ${part.refDes} does nothing. If a wire runs behind it, move ${part.refDes} a little: that puts it into the wire.", syms(listOf(id)), part.sheet, where(id)) }
        parts.values.filter { sourceLike(it.definition.v) }.mapNotNull { s -> byPart[s.id]?.values?.map { it.id }?.toSet()?.takeIf { it.size == 2 }?.let { it to s } }.groupBy({ it.first }, { it.second }).values.filter { it.size > 1 }.forEach { l ->
            out += Finding(true, "${l.joinToString(" and ") { it.refDes }} are connected across the same two points", "Two ideal voltage sources cannot both decide one voltage. Put a small resistor in series with one of them.", syms(l.map { it.id }), l[0].sheet, where(l[0].id)) }

        for (w in p.schematic.wires) for (e in listOf(w.a, w.b)) {
            val touches = p.schematic.wires.any { it.id != w.id && it.sheet == w.sheet && it.contains(e) } || p.schematic.labels.any { it.sheet == w.sheet && it.at == e } || pinPositions(p.circuit, p.schematic, lib, w.sheet).any { it.second == e }
            if (!touches) out += Finding(false, "A wire ends in empty space", "Extend it to a pin, or delete it.", setOf(Item.W(w.id)), w.sheet, e) }

        // Steady current must be able to reach ground from everywhere, or a voltage has no defined value.
        for (sheet in p.circuit.sheets.keys) {
            val nets = p.circuit.nets.values.filter { it.sheet == sheet && it.pins.isNotEmpty() }; if (sheet != Sheet.ROOT || nets.none { it.name == GROUND }) continue
            val uf = UnionFind<NetId>(); nets.forEach { uf.add(it.id) }
            for (part in parts.values.filter { it.sheet == sheet }) {
                val id = part.definition.v; if (id.startsWith("capacitor") || id.startsWith("crystal") || id == "supercapacitor" || id in blocksDc) continue
                val fet = lib.of(p.circuit, part)?.terminals?.any { it.v == "G" } == true && lib.of(p.circuit, part)?.terminals?.any { it.v == "D" } == true
                byPart[part.id]?.filter { !(fet && it.key.v == "G") }?.values?.map { it.id }?.distinct()?.zipWithNext()?.forEach { (a, b) -> uf.join(a, b) }
            }
            val home = nets.first { it.name == GROUND }.let { uf.find(it.id) }
            nets.filter { uf.find(it.id) != home && it.pins.size > 1 }.groupBy { uf.find(it.id) }.values.forEach { g -> val ids = g.flatMap { n -> n.pins.map { it.part } }
                out += Finding(false, "${g.joinToString(" and ") { it.name }} ${if (g.size == 1) "has" else "have"} no path to ground for steady current", "Only a tiny assumed leak (1 TΩ) holds it, so it drifts and depends on everything around it. If the voltage there matters, add a large resistor, for example 10 MΩ, to ground.", syms(ids), sheet, where(ids[0])) }
        }
        return out.sortedByDescending { it.error }
    }
}
