package bench.sim

import bench.firmware.Chip
import bench.firmware.Target
import bench.model.*
import java.nio.ByteBuffer

/** What a microcontroller sent over its serial port in a finished run, and what there is to say about it. */
class ChipOutput(val ref: String, val said: String, val remarks: List<String>)

/** Microcontrollers in the deck. Their lines begin with *! and are read by us, not by ngspice, for which they are comments. */
object Chips {
    const val CHIP = "*!chip "; const val FLASH = "*!flash "; const val KEEP = "*!keep"; private const val MARK = "*!"
    /** Marks the node of a pin that takes no part in the calculation: the chip itself says what voltage it has. */
    const val LOOSE = "~"
    /** A board has many pins, and most are not used. Without them a live run is much faster. [watched] are pins that a probe touches; an edge there must be seen exactly. */
    fun loose(p: Project, lib: PartSource, watched: Set<PinRef>): Set<PinRef> { val joined = p.circuit.nets.values.filter { it.pins.size > 1 }.flatMapTo(HashSet()) { it.pins }
        return p.circuit.parts.values.filter { it.sheet == Sheet.ROOT }.flatMap { x -> lib.of(p.circuit, x)?.let { inside(it) }?.pins?.filterKeys { it[0] != 'Z' }?.values.orEmpty().map { PinRef(x.id, TerminalId(it)) } }.filterTo(HashSet()) { it !in joined && it !in watched && !it.terminal.v.contains("RESET") && it.terminal.v != "AREF" } }

    /** The line `*!chip ref chip hertz name=node…`, see world.h for the names. */
    class Use(val ref: String, val chip: Chip, val hz: Double, val spec: String, private val nodes: Map<String, String>) {
        val vcc get() = nodes.getValue("vcc"); val gnd get() = nodes.getValue("gnd"); val reset get() = nodes["reset"]
        /** The digital pins: B5 to its node. */
        val pins get() = nodes.filterKeys { it.length == 2 && it[0] in 'A'..'Y' }
        companion object { fun of(line: String): Use { val w = line.removePrefix(CHIP).trim().split(' ', limit = 4); return Use(w[0], Chip.of(w[1]), w[2].toDouble(), w[3], w[3].split(' ').filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }) } }
    }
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
        own.filter { it.startsWith("${MARK}breaks ") }.forEach(::order)
    }
    internal fun output(): List<ChipOutput> = generateSequence(0) { it + 1 }.map { NativeSpice.chipSaid(it) }.takeWhile { it != null }.map { b -> val s = String(b!!, Charsets.ISO_8859_1); val (ref, rest) = s.split('\n', limit = 2); ChipOutput(ref, rest.substringAfter('\u0000'), rest.substringBefore('\u0000').lines().filter { it.isNotEmpty() }) }.toList()
    /** An order for one chip while it runs: *!type u1 48690a, *!reset u1, *!go u1. */
    internal fun order(line: String) { val w = line.removePrefix(MARK).trim().split(' ', limit = 3); NativeSpice.chipOrder(w[1], w[0], bytes(w.getOrElse(2) { "" })) }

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
    companion object { const val SIZE = 32768; const val COUNT = 8; private const val PINS = 64; private const val REF = 272; private const val REMARKS = 304; private const val SERIAL = 1024; private const val SERIAL_SIZE = 8192; private const val DATA = 9216; private const val EEPROM = 17920
        fun all(memory: ByteBuffer) = List(COUNT) { ChipView(memory, it) }.filter { it.ref.isNotEmpty() } }
}
