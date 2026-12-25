package bench.schematic

import bench.library.*
import bench.model.*
import kotlin.math.*

/** Something that is not the same in two parts. [worse] says that the other one stands less. */
class Unlike(val what: String, val here: String, val there: String, val worse: Boolean = false)
class Likeness(val def: PartDefinition, val unlike: List<Unlike>)

/** Library parts that could take the place of another one: the same drawing with the same pins, and figures that lie near. */
class Similar(private val lib: PartLibrary) {
    fun of(d: PartDefinition, most: Int = 8): List<Likeness> { if (lib.find(d.id) == null) return emptyList(); val maker = lib.maker(d.id); val logic = lib.logic(d.id); if (maker == null && logic == null && d.ratings.isEmpty()) return emptyList()
        val a = lib.data(d.id); val shape = d.units.map { u -> u.pins.map { Triple(it.t, it.x, it.y) } }
        return lib.parts.values.filter { o -> o.id != d.id && o.category == d.category && o.prefix == d.prefix && lib.maker(o.id) == maker && lib.logic(o.id) == logic && (logic != null || o.group == d.group) && o.units.map { u -> u.pins.map { Triple(it.t, it.x, it.y) } } == shape }
            .map { o -> val b = lib.data(o.id); val far = (MAIN.keys.filter { it in a && it in b }.map { a.getValue(it) to b.getValue(it) } + d.ratings.keys.filter { it in o.ratings }.map { d.ratings.getValue(it) to o.ratings.getValue(it) }).filter { it.first > 0 && it.second > 0 }.map { min(abs(ln(it.second / it.first)), 3.0) }; Likeness(o, differences(d, o)) to if (far.isEmpty()) 0.0 else far.average() }
            .filter { it.second < 1.2 }.sortedBy { it.second }.take(most).map { it.first } }

    private fun differences(d: PartDefinition, o: PartDefinition): List<Unlike> { val out = ArrayList<Unlike>(); val a = lib.data(d.id); val b = lib.data(o.id); fun close(x: Double, y: Double) = abs(x - y) <= 0.02 * max(abs(x), abs(y))
        fun s(v: Double?, unit: String) = v?.let { Units.format(it, unit) } ?: "not given"
        for (k in (d.ratings.keys + o.ratings.keys)) { val x = d.ratings[k]; val y = o.ratings[k]; if (x != null && y != null && close(x, y)) continue; val (n, u) = LIMITS[k] ?: (k to ""); out += Unlike(n, s(x, u), s(y, u), x != null && y != null && y < x) }
        if (lib.maker(d.id) != null) for ((k, v) in MAIN) { val x = a[k]; val y = b[k]; if (x == null && y == null || x != null && y != null && close(x, y)) continue; out += Unlike(v.first, s(x, v.second), s(y, v.second)) }
        if (lib.logic(d.id) != null) { val x = LOGIC[d.group]; val y = LOGIC[o.group]; if (x != null && y != null && x !== y) LOGIC.getValue("").forEachIndexed { i, n -> if (x[i] != y[i]) out += Unlike(n, x[i], y[i]) } }
        val same = d.packages.map { it.id }.intersect(o.packages.map { it.id }.toSet()); fun order(p: PartDefinition, k: String) = p.packages.first { it.id == k }.pads.values.joinToString(" ") { it?.v ?: "–" }
        for (k in same) if (order(d, k) != order(o, k)) out += Unlike("Order of the pins, $k", order(d, k), order(o, k), true); if (same.isEmpty() || d.packages.size != same.size) out += Unlike("Packages", d.packages.joinToString { it.id }.ifEmpty { "none" }, o.packages.joinToString { it.id }.ifEmpty { "none" })
        return out }

    /** Puts [to] in the place of a part. Its wires stay, because the pins are the same. */
    fun swap(p: Project, id: PartId, to: PartDefinition): Project { val part = p.circuit.parts.getValue(id); val keys = to.fields.mapTo(HashSet()) { it.key }
        return p.copy(circuit = p.circuit.copy(parts = p.circuit.parts + (id to part.copy(definition = to.id, values = part.values.filterKeys { it in keys }, model = null, pkg = part.pkg?.takeIf { k -> to.packages.any { it.id == k } })))) }

    companion object {
        /** What a figure is called, and its unit. */ val LIMITS = mapOf("IF" to ("Highest forward current" to "A"), "IFpeak" to ("Highest short current" to "A"), "VR" to ("Highest reverse voltage" to "V"), "P" to ("Highest power" to "W"), "PTOT" to ("Highest power" to "W"), "Ppk" to ("Highest short power" to "W"), "VCEO" to ("Highest collector voltage" to "V"), "VCES" to ("Highest collector voltage" to "V"), "IC" to ("Highest collector current" to "A"), "VDS" to ("Highest drain voltage" to "V"), "ID" to ("Highest drain current" to "A"), "VGS" to ("Highest gate voltage" to "V"), "IT" to ("Highest current" to "A"), "VDRM" to ("Highest blocking voltage" to "V"),
            "IOUT" to ("Highest output current" to "A"), "ISW" to ("Highest switch current" to "A"), "VIN" to ("Highest input voltage" to "V"), "VCC" to ("Highest supply voltage" to "V"), "VDD" to ("Highest supply voltage" to "V"), "V+" to ("Highest supply voltage" to "V"), "VM" to ("Highest motor voltage" to "V"), "VMOT" to ("Highest motor voltage" to "V"), "VS" to ("Highest motor voltage" to "V"))
        private val MAIN = mapOf("vz" to ("Zener voltage" to "V"), "zzt" to ("Impedance" to "Ω"), "v2" to ("Forward voltage" to "V"), "cj" to ("Capacitance at 0 V" to "F"), "trr" to ("Recovery time" to "s"), "hfe" to ("Current gain" to ""), "vsat" to ("Saturation voltage" to "V"), "ft" to ("Transition frequency" to "Hz"), "vth" to ("Gate threshold" to "V"), "ron" to ("Resistance when on" to "Ω"), "ciss" to ("Input capacitance" to "F"), "idss" to ("Current with gate at source" to "A"), "vp" to ("Gate cut-off voltage" to "V"),
            "gbw" to ("Gain-bandwidth" to "Hz"), "sr" to ("Slew rate" to "V/s"), "aol" to ("Gain without feedback" to ""), "vos" to ("Input offset" to "V"), "isc" to ("Short-circuit current" to "A"), "vo" to ("Output voltage" to "V"), "vdo" to ("Needs above the output" to "V"), "ilim" to ("Current limit" to "A"))
        /** The logic families; "" names the columns. */
        private val LOGIC = mapOf("" to listOf("Supply", "An input is high above", "Output current", "Delay"), "74HC" to listOf("2 to 6 V", "70 % of the supply", "4 mA", "9 ns"), "74HCT" to listOf("4.5 to 5.5 V", "2 V", "4 mA", "10 ns"), "74LS" to listOf("4.75 to 5.25 V", "2 V", "8 mA low, 0.4 mA high", "10 ns"), "CD4000" to listOf("3 to 15 V", "70 % of the supply", "about 1 mA at 5 V", "125 ns"))
    }
}
