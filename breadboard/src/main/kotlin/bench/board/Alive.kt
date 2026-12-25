package bench.board

import bench.model.*
import bench.sim.*
import kotlin.math.*

/** Something a part cannot stand for long. [typical] means that the limit belongs to this kind of case, not to a datasheet of this very part. */
data class Trouble(val part: PartId, val ref: String, val what: String, val measured: Double, val limit: Double, val unit: String, val typical: Boolean) {
    val over get() = measured / limit
    val say get() = "$ref: $what ${Units.format(measured, unit)}, the limit is ${Units.format(limit, unit)}" + if (typical) " (typical for this kind)" else ""
}
/** The circuit with these parts burned out: nothing is connected to them any more. */
fun Project.without(gone: Set<PartId>) = if (gone.isEmpty()) this else copy(circuit = circuit.copy(parts = circuit.parts - gone, nets = circuit.nets.mapValues { (_, n) -> n.copy(pins = n.pins.filterTo(LinkedHashSet()) { it.part !in gone }) }))
/** What a meter would show on a part: voltage across it, current through it, power it turns into heat. */
class Reading(val volts: Double, val amps: Double, val watts: Double)

/** Turns the running simulation into what can be seen on the bench: light, heat, damage. One object lasts as long as the circuit stays the same. */
class Alive(private val project: Project, private val lib: PartSource, private val plan: LivePlan) {
    private class Limit(val what: String, val limit: Double, val unit: String, val typical: Boolean, val breaks: Boolean = true, /** Heat needs time. What counts is the average over [WARM] seconds, or a slow run would call every pulse a fire. Of squares, where the current heats a wire. */ val warm: Int = if (unit == "V" || !breaks) 0 else 1, /** Where telling begins, as a part of the limit. */ val from: Double = 1.001, val value: () -> Double)
    private val slot = plan.wanted.withIndex().associate { it.value to it.index }; private val pairs = ArrayList<Pair<Int, Int>>(); private val gaps = ArrayList<Pair<Int, Int>>()
    private inner class One(val part: Part, val def: PartDefinition) { val pins = def.terminals.toList(); val node = pins.map { plan.node(PinRef(part.id, it)) }
        /** Slot of a pin's voltage: -1 is ground, -2 is a pin that hangs in the air. */
        val v = node.map { if (it == null) -2 else if (it == "0") -1 else slot[it] ?: -2 }; val i = pins.dropLast(1).map { slot[Names.current(part.refDes, it)] ?: -2 }
        val plus = ArrayList<Int>(); val minus = ArrayList<Int>()
        init { i.forEachIndexed { k, c -> if (c < 0) return@forEachIndexed; if (v[k] >= 0) { plus += pairs.size; pairs += v[k] to c }; if (v.last() >= 0) { minus += pairs.size; pairs += v.last() to c } } }
        fun watts(r: LiveReader = reader) = plus.sumOf { r.product[it] } - minus.sumOf { r.product[it] }
        fun mean(k: Int, r: LiveReader = reader) = v[k].let { if (it < 0) 0.0 else r.mean[it] }
        private val gap = if (pins.size == 2 && v[0] >= 0 && v[1] >= 0) gaps.size.also { gaps += v[0] to v[1] } else -1
        /** The highest voltage across a part with two pins. */
        fun peak(): Double { if (gap >= 0) return reader.apart[gap].toDouble(); val x = v[0]; val y = v[1]; val hi = (if (x < 0) 0f else reader.high[x]) - (if (y < 0) 0f else reader.low[y]); val lo = (if (x < 0) 0f else reader.low[x]) - (if (y < 0) 0f else reader.high[y])
            return max(abs(hi), abs(lo)).toDouble() }
        /** Average current into a pin. The last one carries what the others do not. */
        fun amps(k: Int, r: LiveReader = reader): Double = if (k < i.size) i[k].let { if (it < 0) 0.0 else r.mean[it] } else -i.sumOf { if (it < 0) 0.0 else r.mean[it] }
        fun rms(k: Int) = i.getOrNull(k)?.takeIf { it >= 0 }?.let { sqrt(reader.square[it]) } ?: 0.0
        val shows = plan.shows[part.id].orEmpty()
        private fun slotOf(n: String) = if (n == "0") -1 else slot[n] ?: -2
            private val ends = shows.values.associateWith { slotOf(it.plus) to slotOf(it.minus) }
        /** What a thing that is shown has reached, on average over the last picture. A sound is what is left without its steady part. */
        fun of(s: Show): Double { val (a, b) = ends.getValue(s); fun m(k: Int) = if (k < 0) 0.0 else reader.mean[k]
            return s.scale * if (s.kind == "sound") (if (a < 0) 0.0 else sqrt(max(0.0, reader.square[a] - reader.mean[a].pow(2)))) else m(a) - m(b) }
        val limits = limits()
        private fun number(k: String) = (part.values[k] ?: def.fields.firstOrNull { it.key == k }?.default)?.let { Units.parse(it)?.value }
        private fun limits(): List<Limit> = buildList { val pack = def.physical(part).id; val two = pins.size == 2
            number("power")?.takeIf { it > 0 }?.let { add(Limit("heat", it, "W", false) { watts() }) } ?: heat(pack, def)?.let { bare -> maxOf(bare, Sink.of(part, pack)?.watts ?: 0.0) }?.let { add(Limit("heat", it, "W", true) { watts() }) }
            if (two) number("vmax")?.takeIf { it > 0 }?.let { add(Limit("voltage", it, "V", false) { peak() }) }
            number("imax")?.takeIf { it > 0 }?.let { add(Limit("current", it, "A", false, warm = 2) { rms(0) }) }
            // A supply holds its own limit, so it only tells. Just below it, because the last bit is never quite reached.
            if (def.fields.any { it.key == "limit" }) add(Limit("is there a short circuit? It gives", number("limit")?.takeIf { it > 0 } ?: LivePlan.BENCH_AMPS.toDouble(), "A", false, false, from = 0.97) { abs(amps(0)) })
            if (def.id.v in setOf("capacitor_electrolytic", "capacitor_tantalum", "supercapacitor")) add(Limit("voltage the wrong way round", 1.0, "V", true) { mean(1) - mean(0) })
            // Parts that show something say themselves what carries their light.
            for ((_, s) in shows) if (s.kind == "light") add(Limit("current in one segment", 0.03, "A", true) { abs(of(s)) })
            if (def.id.v == "lamp") number("watt")?.let { add(Limit("heat", 2 * it, "W", true) { watts() }) }
            if (def.id.v == "speaker") number("watt")?.let { add(Limit("heat", 1.5 * it, "W", true) { watts() }) }
            if (def.id.v == "buzzer_passive") add(Limit("current", 0.15, "A", true, warm = 2) { rms(0) })
            if (def.id.v == "piezo") add(Limit("voltage", 30.0, "V", true) { peak() })
            number("rcoil")?.takeIf { it > 0 }?.let { r -> add(Limit("coil current", 2 * (number("value") ?: 5.0) / r, "A", true, warm = 2) { rms(0) }) }
            if (def.category == "LEDs") def.terminals.forEachIndexed { k, _ -> if (k < i.size || two) add(Limit("current", 0.03, "A", true) { if (two) amps(0) else abs(amps(k)) }) }
            if (def.category == "Diodes" && two) diode(pack)?.let { add(Limit("average current", it, "A", true) { abs(amps(0)) }) }
            val chip = when { def.id.v.startsWith("74") -> 7.0; def.id.v.startsWith("CD4") -> 20.0; def.id.v.startsWith("NE55") -> 18.0; else -> null }; val up = pins.indexOfFirst { it.v in setOf("VCC", "VDD") }; val low = pins.indexOfFirst { it.v in setOf("GND", "VSS") }
            if (chip != null && up >= 0 && low >= 0 && v[up] != -2 && v[low] != -2) add(Limit("supply", chip, "V", true) { mean(up) - mean(low) }) } }
    private lateinit var reader: LiveReader; private lateinit var slow: LiveReader
    private val all = project.circuit.parts.values.filter { it.sheet == Sheet.ROOT }.mapNotNull { p -> lib.of(project.circuit, p)?.let { One(p, it) } }; private val byId = all.associateBy { it.part.id }
    /** Everything that makes a noise, with the slot whose swing is its pitch, or -1 for a buzzer with a tone of its own. */
    val voices: List<Pair<PartId, Int>> = all.mapNotNull { o -> o.shows["sound"]?.let { s -> if (s.kind != "sound") o.part.id to -1 else slot[s.plus]?.let { o.part.id to it } } }
    /** The reader that belongs to this circuit. */
    fun reader(memory: java.nio.ByteBuffer) = LiveReader(memory, plan.wanted, pairs, gaps).also { reader = it; slow = LiveReader(memory, plan.wanted, pairs) }
    /** Numbers for people are averages over a longer time, or nobody could read them. Call this a few times a second. */
    fun settle() = slow.poll()
    fun cool(r: Alive) { strain.putAll(r.strain); glow.putAll(r.glow); age = r.age }
    /** Goes on where [r] was, on the same run. */
    fun keep(r: Alive) { cool(r); if (r.pairs == pairs && r.gaps == gaps) { reader = r.reader; slow = r.slow } }

    /** How close each part is to breaking, from 0 to 1. Twice the limit takes about a second and a half, ten times a sixth of one. It cools down more slowly, so that pulses add up. */
    val strain = HashMap<PartId, Double>(); private val glow = HashMap<Pair<PartId, String>, Double>(); private var age = 0.0
    /** At the start the average reaches back to the beginning, so that a steady fault is told at once. */
    private fun warmed(id: PartId, i: Int, l: Limit): Double { val x = l.value(); if (l.warm == 0 || !x.isFinite()) return x; val k = id to "warm $i"; val was = glow[k]; val y = x.pow(l.warm)
        val now = if (was == null) y else was + (y - was) * max(1 - exp(-reader.span / WARM), reader.span / age.coerceAtLeast(1e-12)).coerceAtMost(1.0); glow[k] = now; return if (l.warm == 2) sqrt(now) else now }
    var troubles: List<Trouble> = emptyList(); private set
    var looks: Map<PartId, Map<String, Float>> = emptyMap(); private set
    /** Call after every successful poll. Returns the parts that broke just now. */
    fun update(): List<Trouble> { val dt = reader.span; age += dt; val bad = ArrayList<Trouble>(); val broke = ArrayList<Trouble>(); val out = HashMap<PartId, Map<String, Float>>()
        for (o in all) { val id = o.part.id
            val top = o.limits.mapIndexed { i, l -> l to warmed(id, i, l) }.filter { (l, x) -> x.isFinite() && x > l.limit * l.from }.maxByOrNull { (l, x) -> x / l.limit }; val worst = top?.let { (l, x) -> Trouble(id, o.part.refDes, l.what, x, l.limit, l.unit, l.typical) }
            val s = strain[id] ?: 0.0; val t = (if (worst != null && top.first.breaks) s + dt * (worst.over - 1) / 1.5 else s - dt / 5).coerceIn(0.0, 1.0); if (t > 0) strain[id] = t else strain.remove(id)
            if (worst != null) { bad += worst; if (t >= 1 && s < 1) broke += worst }
            if (o.def.category == "LEDs") out[id] = if (o.pins.size == 2) mapOf("light" to light(id, "", o.amps(0), dt)) else o.pins.withIndex().filter { it.value.v in "RGB" }.associate { (k, p) -> p.v to light(id, p.v, abs(o.amps(k)), dt) }
            else if (o.shows.isNotEmpty()) out[id] = o.shows.mapValues { (n, s) -> shown(id, n, s.kind, o.of(s), dt) } }
        troubles = bad.sortedByDescending { it.over }; if (out != looks) looks = out; return broke }
    private fun shown(id: PartId, name: String, kind: String, x: Double, dt: Double): Float = if (!x.isFinite()) 0f else when (kind) {
        "light" -> light(id, name, x, dt)
        // A wire at half its temperature already gives almost no light.
        "hot" -> steps(((x - 0.45) / 0.55).coerceIn(0.0, 1.0).pow(1.6))
        // [x] is in turns a second. Fast ones are slowed down, or the eye would see them stand still or run backwards.
        "turn" -> { val was = glow[id to name] ?: 0.0; val now = (was + dt * 2 * PI * x / (1 + abs(x) / 2.5)).mod(2 * PI); glow[id to name] = now; now.toFloat() }
        // [x] is where it points, in radians.
        "angle" -> ((x.mod(2 * PI) * 500).roundToInt() / 500f)
        "sound" -> steps(sqrt(x.coerceIn(0.0, 1.0)))
        else -> steps(x.coerceIn(0.0, 1.0)) }
    private fun steps(x: Double) = (x * 24).roundToInt() / 24f
    /** The eye sees roughly the square root of the light, and blends what flickers fast. In steps, so that nothing is redrawn for a change nobody can see. */
    private fun light(id: PartId, pin: String, amps: Double, dt: Double): Float { val was = glow[id to pin] ?: 0.0; val now = was + (max(0.0, amps) - was) * (1 - exp(-dt / 0.02)); glow[id to pin] = now; return if (now < 2e-5) 0f else (sqrt(now / 0.02).coerceIn(0.0, 1.0) * 24).roundToInt() / 24f }

    fun reading(id: PartId): Reading? { val o = byId[id] ?: return null; if (o.pins.size < 2 || slow.time == 0.0) return null; val two = o.pins.size == 2; return Reading(if (two) o.mean(0, slow) - o.mean(1, slow) else Double.NaN, if (two) o.amps(0, slow) else Double.NaN, o.watts(slow)) }
    /** Average voltage of a net, named as in the netlist. */
    fun volts(net: String): Double? = if (net == "0") 0.0 else slot[net]?.let { slow.mean[it] }

    /** Average current into a pin during the last picture. */
    fun amps(p: PinRef): Double = byId[p.part]?.let { o -> val k = o.pins.indexOf(p.terminal); if (k < 0) 0.0 else o.amps(k) } ?: 0.0
    /** The signals that add up to the current into a pin, each with its sign, to follow it step by step. */
    fun signals(p: PinRef): List<Pair<Int, Double>> { val o = byId[p.part] ?: return emptyList(); val k = o.pins.indexOf(p.terminal); return if (k in o.i.indices) listOf(o.i[k] to 1.0) else if (k == o.i.size) o.i.map { it to -1.0 } else emptyList() }
    /** The same over a longer time, for numbers. */
    fun steady(p: PinRef): Double = if (slow.time == 0.0) 0.0 else byId[p.part]?.let { o -> val k = o.pins.indexOf(p.terminal); if (k < 0) 0.0 else o.amps(k, slow) } ?: 0.0
    /** Average voltage of a net during the last picture. */
    fun glance(net: String): Double? = if (net == "0") 0.0 else slot[net]?.let { reader.mean[it] }

    /** A new part takes the place of a broken one: it is cold and whole. */
    fun replace(id: PartId) { strain.remove(id); glow.keys.removeAll { it.first == id } }
    private companion object {
        const val WARM = 0.02
        /** Heat that common cases get rid of in still air, without a heatsink. */
        fun heat(pack: String, d: PartDefinition): Double? = if (d.category == "Sources") null else when { pack.startsWith("TO-92") -> 0.625; pack.startsWith("TO-220") -> 2.0; pack.startsWith("TO-247") || pack.startsWith("TO-3") -> 3.0; pack.startsWith("SOT-23") -> 0.35; pack.startsWith("DO-35") -> 0.5; pack.startsWith("TO-126") -> 1.25; d.category == "Diodes" && pack.startsWith("DO-41") -> 1.0; Regex("DIP-(\\d+).*").matches(pack) && d.category != "Switches" -> 1.0; pack.startsWith("POT") || pack.startsWith("TRIM") -> 0.25; else -> null }
        fun diode(pack: String): Double? = when { pack.startsWith("DO-35") -> 0.2; pack.startsWith("DO-41") -> 1.0; pack.startsWith("DO-201") -> 3.0; else -> null }
    }
}
