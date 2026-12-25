package bench.sim

import bench.firmware.Chip
import bench.firmware.Target
import bench.model.*
import java.nio.ByteBuffer

/** What a microcontroller sent over its serial port in a finished run, and what there is to say about it. */
class ChipOutput(val ref: String, val said: String, val remarks: List<String>)

/** Microcontrollers in the deck. Their lines begin with *! and are read by us, not by ngspice, for which they are comments. */
object Chips {
    const val CHIP = "*!chip "; const val FLASH = "*!flash "; const val KEEP = "*!keep"; /** Any other digital part, and what is set on it. */ const val PART = "*!part "; const val SET = "*!set "; const val PULL = "*!pull "; private const val MARK = "*!"
    /** Marks the node of a pin that takes no part in the calculation: the chip itself says what voltage it has. */
    const val LOOSE = "~"
    /** What takes no part in the calculation of a live run: wires that join nothing but digital pins, and pins that are not used at all. Without them a run is much faster. */
    class Free(val pins: Set<PinRef>, /** Lines about resistors that pull such a wire up. */ val lines: List<String>)
    /** [watched] are pins that a probe touches; there every edge must be seen exactly as it is, so their wires stay in the circuit. */
    fun loose(p: Project, lib: PartSource, watched: Set<PinRef>): Free {
        val root = p.circuit.parts.values.filter { it.sheet == Sheet.ROOT && it.model == null }.associateBy { it.id }; val digital = root.values.associate { x -> x.id to (lib.of(p.circuit, x)?.let(::digital) ?: Digital.NONE) }
        fun free(r: PinRef) = r !in watched && r.terminal.v in digital[r.part]?.pins.orEmpty()
        val nets = p.circuit.nets.values.filter { it.sheet == Sheet.ROOT }; val joined = nets.filter { it.pins.size > 1 }; val netOf = nets.flatMap { n -> n.pins.map { it to n } }.toMap(); val lines = ArrayList<String>()
        val supplies = joined.filter { n -> n.pins.any { it.terminal.v in digital[it.part]?.supply.orEmpty() } }.toSet()
        val out = digital.flatMapTo(HashSet()) { (id, d) -> d.pins.map { PinRef(id, TerminalId(it)) } }.apply { removeAll(joined.flatMapTo(HashSet()) { it.pins }); removeAll(watched) }
        for (n in joined) { if (n in supplies || Names.node(n.name) == "0") continue; val pulls = ArrayList<Pair<Part, Net>>()
            if (n.pins.all { r -> free(r) || root[r.part]?.takeIf { it.definition.v == "resistor" && r !in watched }?.let { x -> val far = netOf[PinRef(r.part, TerminalId(if (r.terminal.v == "1") "2" else "1"))]; if (far != null && far != n && (far in supplies || Names.node(far.name) == "0")) { pulls += x to far; true } else false } == true } && n.pins.count(::free) > 0) {
                out += n.pins.filter(::free); for ((x, far) in pulls) lines += "$PULL${Names.node(n.name)} ${Names.node(far.name)} ${Units.parse(x.values["value"] ?: "10k")?.value ?: 10e3}" } }
        return Free(out, lines) }
    /** The pins of a part that only know high and low, and its supply pins. */
    private class Digital(val pins: Set<String>, val supply: Set<String>) { companion object { val NONE = Digital(emptySet(), emptySet()) } }
    private fun digital(d: PartDefinition): Digital { val l = d.spice?.lines?.firstOrNull { it.startsWith(CHIP) || it.startsWith(PART) } ?: return Digital.NONE; val w = l.split(' ').filter { '=' in it }.map { it.substringBefore('=') to it.substringAfter('=') }.filter { it.second.startsWith("<") }.map { it.first to it.second.trim('<', '>') }
        return Digital(w.filter { (k, v) -> k[0] in 'A'..'Y' && "RESET" !in v && v != "AREF" }.mapTo(HashSet()) { it.second }, w.filter { it.first == "vcc" || it.first == "gnd" }.mapTo(HashSet()) { it.second }) }

    /** The line `*!chip ref chip hertz name=node…`, see world.h for the names. */
    class Use(val ref: String, val chip: Chip, val hz: Double, val spec: String, private val nodes: Map<String, String>) {
        val vcc get() = nodes.getValue("vcc"); val gnd get() = nodes.getValue("gnd"); val reset get() = nodes["reset"]
        /** The digital pins: B5 to its node. */
        val pins get() = nodes.filterKeys { it.length == 2 && it[0] in 'A'..'Y' }
        companion object { fun of(line: String): Use { val w = line.removePrefix(CHIP).trim().split(' ', limit = 4); return Use(w[0], Chip.of(w[1]), w[2].toDouble(), w[3], w[3].split(' ').filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }) } }
    }
    /** The line `*!part ref kind name=node…`: a display, a sensor. Pins in capitals are digital. */
    class Other(line: String) { private val w = line.removePrefix(PART).trim().split(' '); val ref = w[0]; val kind = w[1]; val spec = w.drop(2).joinToString(" "); private val nodes = w.drop(2).filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
        val vcc get() = nodes["vcc"]; val gnd get() = nodes.getValue("gnd"); /** Where its outputs get their high level. */ val top get() = nodes["plus"] ?: nodes["vcc"] ?: gnd
        val pins get() = nodes.filterKeys { it[0] in 'A'..'Z' }; /** Resistors on the part itself: pins and ohms. */ val pulls get() = nodes["pull"]?.let { p -> p.substringBefore(':').split(',').map { it to p.substringAfter(':') } }.orEmpty() }
    /** The chip inside a library part, with the names of the part's own pins in place of nodes: B5 to D13. */
    class Inside(val chip: Chip, val pins: Map<String, String>)
    fun inside(d: PartDefinition): Inside? { val l = d.spice?.lines?.firstOrNull { it.startsWith(CHIP) } ?: return null; val w = l.removePrefix(CHIP).split(' '); return Inside(Chip.of(w[1]), w.drop(3).filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=').trim('<', '>') }) }

    /** What a program for this part has to be made for; null when the part has no chip that runs programs. */
    fun target(d: PartDefinition, part: Part): Target? { val i = inside(d) ?: return null; val w = d.spice!!.lines.first { it.startsWith(CHIP) }.removePrefix(CHIP).split(' ')[2]
        val hz = if (w.startsWith("{")) w.trim('{', '}').let { k -> part.values[k]?.let { Units.parse(it)?.value } ?: Units.parse(d.fields.first { it.key == k }.default)!!.value } else w.toDouble()
        return Target(i.chip, hz.toInt().coerceIn(1000, 40_000_000), boards[d.id.v]?.let { mapOf(it to "1") }.orEmpty()) }
    private val boards = mapOf("arduino_uno" to "ARDUINO_AVR_UNO", "arduino_nano" to "ARDUINO_AVR_NANO", "arduino_mega" to "ARDUINO_AVR_MEGA2560")
    internal fun mine(line: String) = line.startsWith(MARK)
    internal fun load(lines: List<String>) {
        val own = lines.filter(::mine); NativeSpice.chipsClear(own.any { it == KEEP }); if (own.isEmpty()) return
        val flash = own.filter { it.startsWith(FLASH) }.associate { l -> l.removePrefix(FLASH).split(' ', limit = 2).let { it[0] to bytes(it[1]) } }
        for (l in own) if (l.startsWith(CHIP)) { val c = Use.of(l); NativeSpice.chip(c.ref, Chip.text(c.chip.id), c.hz, c.spec, flash[c.ref] ?: ByteArray(0)) }
        for (l in own) if (l.startsWith(PULL)) l.removePrefix(PULL).split(' ').let { NativeSpice.pull(it[0], it[1], it[2].toDouble()) } else if (l.startsWith(PART)) { val c = Other(l); NativeSpice.part(c.ref, c.kind, c.spec) }
        own.filter { it.startsWith("${MARK}breaks ") || it.startsWith(SET) }.forEach(::order)
    }
    internal fun output(): List<ChipOutput> = generateSequence(0) { it + 1 }.map { NativeSpice.chipSaid(it) }.takeWhile { it != null }.map { b -> val s = String(b!!, Charsets.ISO_8859_1); val (ref, rest) = s.split('\n', limit = 2); ChipOutput(ref, rest.substringAfter('\u0000'), rest.substringBefore('\u0000').lines().filter { it.isNotEmpty() }) }.toList()
    /** An order for one chip while it runs: *!type u1 48690a, *!reset u1, *!go u1. */
    internal fun order(line: String) { val w = line.removePrefix(MARK).trim().split(' ', limit = 3); NativeSpice.chipOrder(w[1], w[0], if (line.startsWith(SET)) w.getOrElse(2) { "" }.toByteArray() else bytes(w.getOrElse(2) { "" })) }

    private fun bytes(hex: String) = ByteArray(hex.length / 2) { hex.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    fun type(ref: String, text: ByteArray) = "${MARK}type ${Names.element(ref)} ${hex(text)}"
    fun reset(ref: String) = "${MARK}reset ${Names.element(ref)}"
    fun go(ref: String) = "${MARK}go ${Names.element(ref)}"
    /** Where to stop, as addresses in words of the flash. [step] also leaves the place where the chip stands now. */
    fun breaks(ref: String, at: Collection<Int>, step: Boolean = false) = "$MARK${if (step) "step" else "breaks"} ${Names.element(ref)} ${hex(ByteArray(at.size * 3).also { b -> at.forEachIndexed { i, p -> for (k in 0..2) b[3 * i + k] = (p shr 8 * k).toByte() } })}"
}

/** Looks at one running chip in the shared memory; ChipView in native/chips/world.h has the same layout. */
class ChipView(memory: ByteBuffer, index: Int) {
    private val b = LiveMemory(memory).b; private val at = b.capacity() - (COUNT - index) * SIZE; private var read = 0
    enum class State { OFF, RUNNING, SLEEPING, HALTED, STOPPED, RESET }
    val ref: String get() = text(REF, 32); val state get() = State.entries.getOrElse(b.getInt(at + 4)) { State.OFF }; val pc get() = b.getInt(at + 8); val sp get() = b.getInt(at + 12); val lowestSp get() = b.getInt(at + 16); val resets get() = b.getInt(at + 20); val sreg get() = b.getInt(at + 24); val typed get() = b.getInt(at + 28)
    val cycles get() = b.getLong(at + 32); val dataSize get() = b.getInt(at + 48).coerceIn(0, 8704); val eepromSize get() = b.getInt(at + 52).coerceIn(0, 4096)
    val remarks: List<String> get() = text(REMARKS, 720).lines().filter { it.isNotEmpty() }
    /** The pin with this name (B5): whether it reads high, and how it is driven: 0 not, 1 pull-up, 2 low, 3 high. */
    fun pin(name: String): Pair<Boolean, Int> { val v = b.get(at + PINS + (name[0] - 'A') * 8 + (name[1] - '0')).toInt(); return (v and 1 == 1) to (v shr 1 and 3) }
    fun data(address: Int) = b.get(at + DATA + address).toInt() and 255
    fun eeprom(address: Int) = b.get(at + EEPROM + address).toInt() and 255
    /** What the chip has sent since the last call. [lost] tells that more came than there was room for. */
    fun said(lost: () -> Unit = {}): ByteArray { val n = b.getInt(at); if (n < read) read = 0; if (n - read > SERIAL_SIZE) { lost(); read = n - SERIAL_SIZE }; val r = ByteArray(n - read) { b.get(at + SERIAL + (read + it) % SERIAL_SIZE) }; read = n; return r }
    private fun text(from: Int, size: Int) = ByteArray(size) { b.get(at + from + it) }.let { x -> String(x, 0, x.indexOf(0).let { if (it < 0) size else it }, Charsets.UTF_8) }
    companion object { const val SIZE = 32768; const val ALL = 8 * SIZE + 32 * PartView.SIZE; const val COUNT = 8; private const val PINS = 64; private const val REF = 272; private const val REMARKS = 304; private const val SERIAL = 1024; private const val SERIAL_SIZE = 8192; private const val DATA = 9216; private const val EEPROM = 17920
        fun all(memory: ByteBuffer) = List(COUNT) { ChipView(memory, it) }.filter { it.ref.isNotEmpty() } }
}

/** What another digital part shows while it runs; PartView in native/chips/world.h. [look] is described at each part's look() in native/chips/gadgets.cpp. */
class PartView(memory: ByteBuffer, index: Int) {
    private val b = LiveMemory(memory).b; private val at = b.capacity() - ChipView.ALL + index * SIZE
    val ref: String get() = text(8, 32); val on get() = b.getInt(at) != 0; val remarks: List<String> get() = text(40, 472).lines().filter { it.isNotEmpty() }
    val look: ByteArray get() = ByteArray(b.getInt(at + 4).coerceIn(0, 1536)) { b.get(at + 512 + it) }
    private fun text(from: Int, size: Int) = ByteArray(size) { b.get(at + from + it) }.let { x -> String(x, 0, x.indexOf(0).let { if (it < 0) size else it }, Charsets.UTF_8) }
    companion object { const val SIZE = 2048; fun all(memory: ByteBuffer) = List(32) { PartView(memory, it) }.filter { it.ref.isNotEmpty() } }
}
