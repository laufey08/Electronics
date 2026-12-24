package bench.firmware

/** What the compiler knows about a microcontroller; the text is written by tools/avr_chips.py. */
class Chip private constructor(val id: String, text: String) {
    val regs = HashMap<String, Pair<Int, Int>>(); val vectors = HashMap<String, Int>(); val bits = HashMap<String, Int>(); val pins = HashMap<String, String>()
    var title = id; private set
    var flash = 0; private set
    var ramStart = 0; private set
    var ram = 0; private set
    var eeprom = 0; private set
    var page = 128; private set
    var vectorSize = 4; private set
    var vectorCount = 1; private set
    var mul = true; private set
    var pcBytes = 2; private set
    var digital = listOf<String>(); private set
    var analog = listOf<String>(); private set
    var led = 13; private set

    init {
        for (l in text.lines()) { val w = l.split(' '); when (w[0]) {
            "title" -> title = w[1]; "flash" -> flash = w[1].toInt(); "ram" -> { ramStart = w[1].toInt(); ram = w[2].toInt() }; "eeprom" -> eeprom = w[1].toInt(); "page" -> page = w[1].toInt(); "vector" -> vectorSize = w[1].toInt(); "vectors" -> vectorCount = w[1].toInt()
            "mul" -> mul = w[1] == "1"; "pc" -> pcBytes = w[1].toInt(); "digital" -> digital = w.drop(1); "analog" -> analog = w.drop(1); "led" -> led = w[1].toInt()
            "reg" -> regs[w[1]] = w[2].toInt() to w[3].toInt(); "vec" -> vectors[w[1]] = w[2].toInt(); "bit" -> bits[w[1]] = w[2].toInt(); "pin" -> pins[w[1]] = w[2]
        } }
    }
    /** The jump tables fill the start of the flash; LDS and STS always take a full address on these chips. */
    val long get() = vectorSize == 4

    companion object {
        val ids = listOf("atmega328p", "atmega2560", "atmega32a", "attiny85")
        private val made = HashMap<String, Chip>()
        fun of(id: String): Chip = synchronized(made) { made.getOrPut(id) { Chip(id, text(id)) } }
        fun text(id: String) = resource("chips/$id.txt") ?: error("No chip called $id")
        internal fun resource(path: String): String? = Chip::class.java.classLoader!!.getResourceAsStream(path)?.use { it.readBytes().decodeToString() }
    }
}
