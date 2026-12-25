package bench.firmware

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Whole programs, compiled by our compiler and run on the simulated chip. */
class ProgramTest {
    /** What avr-gcc's version of the same program prints is kept in resources/expected. */
    private fun same(name: String, vararg chips: String) { val (a, b) = Run.program(name); for (c in chips) assertEquals(Run.expected(name).trimEnd(), Run.world(6000, listOf(c to Run.build(c, listOf(a, b)))).removePrefix("[0] ").trimEnd(), "$name on $c") }
    @Test fun numbers() = same("numbers", "atmega328p", "atmega2560", "atmega32a")
    @Test fun floats() = same("floats", "atmega328p", "atmega2560")
    @Test fun language() = same("language", "atmega328p", "atmega2560", "atmega32a")
    @Test fun texts() = same("texts", "atmega328p", "atmega2560")

    @Test fun string() = assertEquals(Run.expected("sketch-text").trimEnd(), Run.sketch("atmega328p", "text", 100).trimEnd())

    private fun hertz(s: String, pin: String) = Regex("0\\.$pin: .*?now \\w+, ([\\d.]+) Hz, high for ([\\d.]+) us \\(([\\d.]+) %").find(s)!!.groupValues.drop(1).map { it.toDouble() }
    private fun near(want: Double, got: Double, part: Double = 0.005) = assertTrue(abs(got - want) <= want * part, "$got is not $want")
    @Test fun pins() {
        val s = Run.sketch("atmega328p", "pins", 400, "volt 0.C0 2.5 volt 0.C1 1 watch 0.D6 watch 0.B1 watch 0.B0 high 0.D2 60 70 type 0 \"123 -45 \"")
        for (x in listOf("512\n204\n1\n", "got 246", "got -90")) assertTrue(x in s, s)
        hertz(s, "D6").let { near(976.5625, it[0]); near(100 * 65 / 256.0, it[2]) }; hertz(s, "B1").let { near(490.196, it[0]); near(50.2, it[2]) }; hertz(s, "B0").let { near(440.0, it[0]); near(50.0, it[2]) }
    }
    @Test fun servo() { for ((c, a, b) in listOf(Triple("atmega328p", "D3", "D4"), Triple("atmega2560", "E5", "G5"), Triple("atmega32a", "B3", "B4"), Triple("attiny85", "B3", "B4"))) { val s = Run.sketch(c, "servo", 200, "watch 0.$a watch 0.$b"); hertz(s, a).let { near(50.0, it[0]); near(1472.0, it[1], .01) }; hertz(s, b).let { near(50.0, it[0]); near(1000.0, it[1], .015) } } }
    /** Two chips on I2C and on a serial line made by the program. */
    @Test fun together() {
        val slave = Run.build("atmega328p", listOf(Source("slave.ino", Run.sketch("slave"))))
        for ((c, sda, scl, rx, tx) in listOf(listOf("atmega328p", "C4", "C5", "B2", "B3"), listOf("atmega2560", "D1", "D0", "B4", "B5"), listOf("atmega32a", "C1", "C0", "D2", "D3"))) {
            val s = Run.world(200, listOf(c to Run.build(c, listOf(Source("master.ino", Run.sketch("master")))), "atmega328p" to slave), "wire 0.$sda 1.C4 wire 0.$scl 1.C5 wire 0.$rx 1.B3 wire 0.$tx 1.B2")
            assertEquals(Run.expected("sketch-together").trimEnd(), s.trimEnd(), c)
        }
    }
    @Test fun everyLibraryOnEveryChip() { for (c in listOf("atmega328p", "atmega2560", "atmega32a", "attiny85")) assertTrue(Run.build(c, listOf(Source("a.ino", Run.sketch("libraries")))).flash.size > 1000) }

    /** The libraries for modules, on the chips that have room for them. */
    @Test fun everyModule() { for (c in listOf("atmega328p", "atmega2560", "atmega32a")) assertTrue(Run.build(c, listOf(Source("a.ino", Run.sketch("modules")))).flash.size > 10000, c) }
    /** The screen keeps its picture in memory, a full kilobyte, so it gets a program of its own. */
    @Test fun screen() { for (c in listOf("atmega328p", "atmega2560", "atmega32a")) Run.build(c, listOf(Source("a.ino", "#include <Adafruit_SSD1306.h>\nAdafruit_SSD1306 d(128, 64, &Wire, -1);\nvoid setup() { d.begin(SSD1306_SWITCHCAPVCC, 0x3C); d.clearDisplay(); d.drawCircle(20, 20, 9, WHITE); d.display(); }\nvoid loop() { }"))) }

    @Test fun hexFile() { val i = Run.build("atmega328p", listOf(Source("a.ino", Run.sketch("servo")))); assertContentEquals(i.flash, IntelHex.read(i.hex, 32768).copyOf(i.flash.size)) }
    /** Every header is in the list that #include looks at. */
    @Test fun index() { val dir = java.io.File("src/main/resources/firmware"); assertEquals(dir.walk().filter { it.extension == "h" }.map { it.relativeTo(dir).path }.filter { it != "main.h" && it != "builtin.h" }.toSet(), Library.headers) }
}
