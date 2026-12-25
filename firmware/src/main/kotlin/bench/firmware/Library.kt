package bench.firmware

/** The headers, functions and machine routines that come with the compiler. */
object Library {
    val headers: Set<String> by lazy { (Chip.resource("firmware/index.txt") ?: "").lines().filter { it.isNotBlank() }.toSet() }
    /** Names that people use without the #include they need. */
    internal val owner = mapOf("Servo" to "Servo.h", "LiquidCrystal" to "LiquidCrystal.h", "Wire" to "Wire.h", "SPI" to "SPI.h", "SD" to "SD.h", "File" to "SD.h", "EEPROM" to "EEPROM.h", "SoftwareSerial" to "SoftwareSerial.h", "Stepper" to "Stepper.h", "LiquidCrystal_I2C" to "LiquidCrystal_I2C.h", "Adafruit_SSD1306" to "Adafruit_SSD1306.h", "LedControl" to "LedControl.h", "TM1637Display" to "TM1637Display.h", "Adafruit_NeoPixel" to "Adafruit_NeoPixel.h", "OneWire" to "OneWire.h", "DallasTemperature" to "DallasTemperature.h", "DHT" to "DHT.h", "Adafruit_BMP280" to "Adafruit_BMP280.h", "MPU6050" to "MPU6050.h", "HX711" to "HX711.h", "RTC_DS3231" to "RTClib.h", "RTC_DS1307" to "RTClib.h", "DateTime" to "RTClib.h", "Keypad" to "Keypad.h", "RF24" to "RF24.h", "MFRC522" to "MFRC522.h", "NewPing" to "NewPing.h", "wdt_enable" to "avr/wdt.h", "sleep_mode" to "avr/sleep.h", "set_sleep_mode" to "avr/sleep.h")
    fun file(name: String): String? = if (name in headers || name == "main.h" || name == "builtin.h") Chip.resource("firmware/$name") else null

    internal fun defines(t: Target): Map<String, String> { val c = t.chip; val m = HashMap<String, String>(); m["__AVR__"] = "1"; m["__AVR_${c.title}__"] = "1"; m["F_CPU"] = "${t.hz}UL"; m["ARDUINO"] = "10819"; m["ARDUINO_ARCH_AVR"] = "1"; m["BENCH"] = "1"; m["__cplusplus"] = "201103L"; m["__GNUC__"] = "7"; m["RAMSTART"] = c.ramStart.toString(); m["RAMEND"] = (c.ramStart + c.ram - 1).toString(); m["FLASHEND"] = "${c.flash - 1}UL"; m["E2END"] = (c.eeprom - 1).toString(); m["SPM_PAGESIZE"] = c.page.toString(); m["_VECTORS_SIZE"] = (c.vectorCount * c.vectorSize).toString(); m["__DATE__"] = "\"Jan  1 2026\""; m["__TIME__"] = "\"00:00:00\""
        m["__pin_count"] = c.digital.size.toString(); m["__analog_count"] = c.analog.size.toString(); m["LED_BUILTIN"] = c.led.toString()
        // Which port, bit and timer output belongs to each numbered pin.
        m["__pin_ports"] = c.digital.joinToString(",") { (c.regs["PIN${it[0]}"]!!.first).toString() }; m["__pin_masks"] = c.digital.joinToString(",") { (1 shl (it[1] - '0')).toString() }; m["__pin_timers"] = c.digital.joinToString(",") { p -> c.pins.entries.filter { it.key.startsWith("OC") && it.value == p }.map { it.key }.sortedBy { if (c.id == "atmega2560" && it == "OC1C") 1 else 0 }.firstOrNull()?.let { o -> ((o[2] - '0') * 4 + (o.getOrNull(3)?.minus('A') ?: 0) + 1) }?.toString() ?: "0" }
        // A0, A1… follow each other; the last ones of an ATmega328P (A6, A7) have no digital side.
        m["__analog_channels"] = c.analog.joinToString(",") { p -> c.pins.entries.first { it.key.startsWith("ADC") && it.value == p }.key.drop(3) }; val a0 = c.digital.lastIndexOf(c.analog[0]); for (i in c.analog.indices) m["A$i"] = (a0 + i).toString()
        m["__pin_changes"] = c.digital.joinToString(",") { p -> c.pins.entries.firstOrNull { it.key.startsWith("PCINT") && it.value == p }?.key?.drop(5) ?: "255" }
        for ((n, k) in listOf("MOSI" to "MOSI", "MISO" to "MISO", "SCK" to "SCK", "SS" to "SS", "SDA" to "SDA", "SCL" to "SCL")) c.pins[k]?.let { m["PIN_$n"] = c.digital.indexOf(it).toString(); m[n] = c.digital.indexOf(it).toString() }
        for (i in 0..7) c.pins["INT$i"]?.let { m["__int${i}_pin"] = c.digital.indexOf(it).toString() }; m += t.defines; return m }

    private val routines: Map<String, List<String>> by lazy { val m = HashMap<String, List<String>>(); var l = ArrayList<String>(); for (x in (Chip.resource("firmware/runtime.txt") ?: "").lines()) { val s = x.substringBefore(';').trimEnd(); if (s.isBlank()) continue; if (s[0] == '#') { l = ArrayList(); m[s.drop(1)] = l } else l += s.trim() }; m }
    internal fun routine(n: String, c: Chip): List<String>? = (if (!c.mul) routines["$n small"] else null) ?: routines[n]
}

/** A program to start from. */
class Sample(val id: String, val title: String, val about: String, private val not: Set<String>) {
    val text by lazy { Chip.resource("examples/$id.ino")!! }
    companion object {
        /** What an empty editor starts with. */ const val EMPTY = "void setup() {\n  \n}\n\nvoid loop() {\n  \n}\n"
        private val every by lazy { Chip.resource("examples/index.txt")!!.lines().filter { it.isNotBlank() }.map { l -> val w = l.split('|'); Sample(w[0], w[1], w[2], w.getOrElse(3) { "" }.split(' ').toSet()) } }
        fun of(id: String) = every.first { it.id == id }
        fun forChip(chip: String) = every.filter { chip !in it.not }
    }
}
