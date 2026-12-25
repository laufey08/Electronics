package bench.schematic

import bench.firmware.Compiler
import bench.firmware.Source
import bench.model.*
import bench.sim.Chips

/** Draws an example with explicit positions, through the same edits a person makes. */
internal class Draft(private val lib: PartSource, id: String, name: String) {
    val e = Editor(lib); private val sketch = Sketch(lib); var p = Project(id, name)
    fun part(ref: String, def: String, x: Int, y: Int, rot: Int = 0, mirror: Boolean = false, vararg v: Pair<String, String>) { p = e.place(p, PartDefId(def), Placement(Pt(x, y), rot, mirror), values = v.toMap(), ref = ref).first }
    /** Moves one unit of a multi-part chip. */
    fun unit(ref: String, unit: Int, x: Int, y: Int, rot: Int = 0, mirror: Boolean = false) { val id = p.circuit.parts.values.first { it.refDes == ref }.id
        p = p.copy(schematic = p.schematic.copy(symbols = p.schematic.symbols.map { if (it.part == id && it.unit == unit) it.copy(place = Placement(Pt(x, y), rot, mirror)) else it })) }
    fun w(vararg c: Int) { p = e.wire(p, c.toList().chunked(2).map { Pt(it[0], it[1]) }) }
    fun gnd(x: Int, y: Int) { p = e.label(p, Pt(x, y), GROUND, LabelKind.GROUND) }
    fun net(n: String, x: Int, y: Int, rot: Int = 0) { p = e.label(p, Pt(x, y), n, LabelKind.NET, rot = rot) }
    fun vcc(n: String, x: Int, y: Int, rot: Int = 0) { p = e.label(p, Pt(x, y), n, LabelKind.POWER, rot = rot) }
    /** Pins by name, such as "R1.2 C1.+". */
    private fun pins(s: String) = s.split(' ').map { x -> val (ref, pin) = x.split('.', limit = 2); val part = p.circuit.parts.values.first { it.refDes == ref }; val t = TerminalId(pin); require(t in lib.of(p.circuit, part)!!.terminals) { "$ref has no pin $pin" }; PinRef(part.id, t) }.toSet()
    /** The next four find their own way, for circuits that are told by what is joined to what. */
    fun wire(s: String) { p = sketch.connect(p, pins(s)) }
    fun tie(name: String, s: String) { p = sketch.tie(p, name, pins(s)) }
    fun gnd(s: String) { p = sketch.signs(p, pins(s), GROUND, LabelKind.GROUND) }
    fun vcc(name: String, s: String) { p = sketch.signs(p, pins(s), name, LabelKind.POWER) }
    fun note(x: Int, y: Int, t: String) { p = e.directive(p, Pt(x, y), t) }
    /** Puts a finished program on a chip. */
    fun program(ref: String, name: String, text: String) { val part = p.circuit.parts.values.first { it.refDes == ref }; val hex = made.getOrPut(text) { Compiler.build(Chips.target(lib.of(p.circuit, part)!!, part)!!, listOf(Source(name, text))).image!!.hex }; p = p.copy(firmware = p.firmware + Firmware(part.id, name, hex, text).let { it.copy(made = it.files.hashCode()) }) }
    fun run(vararg c: String) { p = p.copy(analyses = c.map(::Analysis)) }
    private companion object { /** The pictures of the examples are drawn often, the program is the same each time. */ val made = java.util.concurrent.ConcurrentHashMap<String, String>() }
}

class Example(val group: String, val id: String, val title: String, val about: String, val traces: List<String>, val build: (PartSource) -> Project)

internal fun ex(group: String, id: String, title: String, about: String, traces: List<String>, f: Draft.() -> Unit) = Example(group, id, title, about, traces) { lib -> Draft(lib, id, title).apply(f).p }

object Examples {
    /** These come plugged together on the breadboard, and [BOARD] with a finished circuit board as well. */
    val ready = setOf("rc", "rlc", "bridge", "psu", "ce", "filter", "mic", "blink", "counter", "dimmer"); const val BOARD = "mic"
    private const val H = 3 // a two-pin part lying on its side, first pin on the left
    private val first = listOf(
        ex("Filters", "rc", "RC low-pass filter", "Fast changes are smoothed, slow ones pass. Cut-off at 159 Hz.", listOf("V(in)", "V(out)")) {
            part("V1", "vsource", 0, 6, v = arrayOf("value" to "PULSE(0 1 0 1u 1u 5m 10m)", "ac" to "1")); part("R1", "resistor", 7, 0, H, v = arrayOf("value" to "1k")); part("C1", "capacitor", 18, 6, v = arrayOf("value" to "1u"))
            w(0, 3, 0, 0, 4, 0); w(10, 0, 18, 0, 18, 3); gnd(0, 9); gnd(18, 9); net("in", 0, 0); net("out", 18, 0); run(".tran 20m", ".ac dec 50 1 100k") },
        ex("Filters", "rlc", "RLC resonance", "Energy swings between the coil and the capacitor. Resonance at 5.03 kHz, Q of 3.16.", listOf("V(out)")) {
            part("V1", "vsource", 0, 6, v = arrayOf("value" to "PULSE(0 1 0 1u 1u 1m 2m)", "ac" to "1")); part("R1", "resistor", 6, 0, H, v = arrayOf("value" to "10")); part("L1", "inductor", 14, 0, H, v = arrayOf("value" to "1m", "rser" to "0")); part("C1", "capacitor", 20, 6, v = arrayOf("value" to "1u"))
            w(0, 3, 0, 0, 3, 0); w(9, 0, 11, 0); w(17, 0, 20, 0, 20, 3); gnd(0, 9); gnd(20, 9); net("in", 0, 0); net("out", 20, 0); run(".tran 2m", ".ac dec 200 100 100k") },
        ex("Diodes and power", "bridge", "Bridge rectifier", "Four diodes turn 12 V AC into about 15.5 V DC with a small ripple.", listOf("V(ac1,ac2)", "V(out)")) {
            part("V1", "vsine", 0, 6, v = arrayOf("value" to "16.97", "freq" to "50")); val d = "1N4001"
            // Four diodes in a ladder: left pair on ac1, right pair on ac2; all cathodes up to "out".
            part("D1", d, 10, 0, 2); part("D2", d, 18, 0, 2); part("D3", d, 10, 12, 2); part("D4", d, 18, 12, 2)
            part("C1", "capacitor_electrolytic", 28, 6, v = arrayOf("value" to "1000u")); part("R1", "resistor", 36, 6, v = arrayOf("value" to "220", "power" to "2"))
            w(10, -2, 10, -5, 36, -5, 36, 3); w(18, -2, 18, -5); w(28, -5, 28, 3); w(10, 14, 10, 17, 36, 17, 36, 9); w(18, 14, 18, 17); w(28, 9, 28, 17)
            w(10, 2, 10, 10); w(18, 2, 18, 10); w(0, 3, 0, 2, 10, 2); w(0, 9, 0, 21, 23, 21, 23, 10, 18, 10); gnd(32, 17); net("ac1", 0, 2); net("ac2", 0, 21, 2); net("out", 36, -5); run(".tran 100m") },
        ex("Diodes and power", "psu", "5 V power supply", "A 7805 holds a steady 5 V while its input ripples underneath a 100 mA load.", listOf("V(raw)", "V(out)")) {
            part("V1", "vsine", 0, 6, v = arrayOf("value" to "12", "freq" to "50")); part("BR1", "W04", 10, 6); part("C1", "capacitor_electrolytic", 20, 6, v = arrayOf("value" to "2200u")); part("U1", "7805", 29, 0); part("C2", "capacitor", 38, 6, v = arrayOf("value" to "100n")); part("R1", "resistor", 45, 6, v = arrayOf("value" to "50", "power" to "1"))
            w(0, 3, 0, 2, 10, 2); w(0, 9, 0, 10, 10, 10); w(14, 6, 16, 6, 16, 0, 24, 0); w(20, 0, 20, 3); w(6, 6, 6, 14, 45, 14, 45, 9); w(20, 9, 20, 14); w(29, 4, 29, 14); w(38, 9, 38, 14)
            w(34, 0, 45, 0, 45, 3); w(38, 0, 38, 3); gnd(33, 14); net("raw", 20, 0); net("out", 45, 0); run(".tran 100m") },
        ex("Transistors", "ce", "Common-emitter amplifier", "One transistor makes a small signal larger and turns it upside down.", listOf("V(in)", "V(out)")) {
            part("V1", "vsource", 0, 12, v = arrayOf("value" to "SINE(0 2m 1k)", "ac" to "1")); part("C1", "capacitor", 5, 6, H, v = arrayOf("value" to "10u")); part("R1", "resistor", 12, 0, v = arrayOf("value" to "47k")); part("R2", "resistor", 12, 12, v = arrayOf("value" to "10k"))
            part("Q1", "2N3904", 18, 6); part("R3", "resistor", 19, -1, v = arrayOf("value" to "4.7k")); part("R4", "resistor", 19, 13, v = arrayOf("value" to "1k")); part("C3", "capacitor_electrolytic", 26, 13, v = arrayOf("value" to "100u")); part("C2", "capacitor", 26, 3, H, v = arrayOf("value" to "10u")); part("R5", "resistor", 32, 8, v = arrayOf("value" to "100k")); part("V2", "vsource", 40, 2, v = arrayOf("value" to "12"))
            w(0, 9, 0, 6, 2, 6); w(8, 6, 15, 6); w(12, 3, 12, 6); w(12, 9, 12, 6); w(12, -3, 12, -7, 40, -7, 40, -1); w(19, -4, 19, -7); w(19, 2, 19, 3); w(19, 3, 23, 3); w(29, 3, 32, 3, 32, 5); w(19, 9, 19, 10); w(19, 9, 26, 9, 26, 10)
            gnd(0, 15); gnd(12, 15); gnd(19, 16); gnd(26, 16); gnd(32, 11); gnd(40, 5); net("in", 0, 6); net("out", 32, 3); net("vcc", 40, -7); run(".tran 5m", ".ac dec 50 10 10meg", ".op") },
        ex("Filters", "filter", "Op-amp low-pass filter", "A second-order Sallen-Key filter. Flat, then falling 40 dB per decade above 1 kHz.", listOf("V(in)", "V(out)")) {
            part("V1", "vsource", 0, 8, v = arrayOf("value" to "SINE(0 1 1k)", "ac" to "1")); part("R1", "resistor", 6, 2, H, v = arrayOf("value" to "11k")); part("R2", "resistor", 15, 2, H, v = arrayOf("value" to "22k")); part("C2", "capacitor", 20, 8, v = arrayOf("value" to "6.8n")); part("C1", "capacitor", 17, -9, H, v = arrayOf("value" to "15n")); part("U1", "TL071", 28, 1)
            part("V2", "vsource", 44, 0, v = arrayOf("value" to "12")); part("V3", "vsource", 44, 10, v = arrayOf("value" to "12"))
            w(0, 5, 0, 2, 3, 2); w(9, 2, 12, 2); w(18, 2, 24, 2); w(20, 2, 20, 5); w(10, 2, 10, -9, 14, -9); w(20, -9, 34, -9, 34, 1); w(32, 1, 37, 1); w(24, 0, 24, -7, 34, -7)
            w(44, 3, 44, 7); w(44, 5, 48, 5); vcc("+12", 28, -2); vcc("-12", 28, 4, 2); vcc("+12", 44, -3); vcc("-12", 44, 13, 2); gnd(48, 5); gnd(0, 11); gnd(20, 11); net("in", 0, 2); net("out", 37, 1); run(".ac dec 50 10 100k", ".tran 5m") },
        ex("Op-amps", "mic", "Electret microphone preamp", "Lifts a few millivolts from a microphone about 100 times. The current source stands in for the microphone capsule.", listOf("V(mic)", "V(out)")) {
            part("I1", "isource", -6, 8, v = arrayOf("value" to "SINE(300u 5u 1k)", "ac" to "5u")); part("R1", "resistor", -6, -4, v = arrayOf("value" to "2k2")); part("C1", "capacitor", 5, 2, H, v = arrayOf("value" to "1u")); part("R2", "resistor", 11, -4, v = arrayOf("value" to "100k")); part("R3", "resistor", 11, 8, v = arrayOf("value" to "100k"))
            part("U1", "TL071", 24, 1); part("R4", "resistor", 29, -4, H, v = arrayOf("value" to "100k")); part("R5", "resistor", 17, 8, v = arrayOf("value" to "1k")); part("C3", "capacitor_electrolytic", 17, 15, v = arrayOf("value" to "10u")); part("C2", "capacitor", 37, 1, H, v = arrayOf("value" to "10u")); part("R6", "resistor", 42, 6, v = arrayOf("value" to "100k")); part("V1", "vsource", 50, -4, v = arrayOf("value" to "9"))
            w(-6, -7, -6, -9, 50, -9, 50, -7); w(11, -7, 11, -9); w(24, -2, 24, -9); w(-6, -1, -6, 5); w(-6, 2, 2, 2); w(8, 2, 20, 2); w(11, -1, 11, 2); w(11, 5, 11, 2); w(20, 0, 20, -4, 26, -4); w(28, 1, 34, 1); w(32, -4, 32, 1); w(20, 0, 17, 0, 17, 5); w(17, 11, 17, 12); w(40, 1, 42, 1, 42, 3)
            gnd(-6, 11); gnd(11, 11); gnd(17, 18); gnd(24, 4); gnd(42, 9); gnd(50, -1); net("mic", -6, 2); net("out", 42, 1); net("9V", 50, -9); run(".tran 5m", ".ac dec 50 10 100k") },
        ex("Timers and oscillators", "blink", "555 LED blinker", "A capacitor fills and empties between two levels, and the LED follows. About 6.9 Hz.", listOf("V(cap)", "V(out)")) {
            part("U1", "NE555", 14, 6); part("R1", "resistor", 2, 0, v = arrayOf("value" to "1k")); part("R2", "resistor", 2, 9, v = arrayOf("value" to "10k")); part("C1", "capacitor_electrolytic", 2, 16, v = arrayOf("value" to "10u")); part("C2", "capacitor", 24, 11, v = arrayOf("value" to "10n")); part("R3", "resistor", 28, 8, v = arrayOf("value" to "330")); part("D1", "led_red", 28, 14); part("V1", "vsource", 36, 0, v = arrayOf("value" to "5"))
            w(2, -3, 2, -4, 36, -4, 36, -3); w(6, -4, 6, 3, 8, 3); w(22, -4, 22, 3, 20, 3); w(2, 3, 2, 6); w(2, 5, 8, 5); w(8, 7, 5, 7, 5, 12, 2, 12); w(8, 9, 5, 9); w(2, 12, 2, 13); w(20, 7, 24, 7, 24, 8); w(20, 5, 28, 5); w(28, 11, 28, 12)
            gnd(2, 19); gnd(20, 9); gnd(24, 14); gnd(28, 16); gnd(36, 3); net("cap", 5, 12); net("out", 28, 5); net("vcc", 36, -4); run(".tran 0 1 0 0.2m uic") },
        ex("Arduino", "dimmer", "Arduino dimmer", "The Arduino reads a knob and dims an LED by switching it 490 times a second. Open its program and change it.", listOf("V(led)", "V(knob)")) {
            part("U1", "arduino_uno", 0, 0); part("RV1", "potentiometer", -16, -3, 2, true, v = arrayOf("value" to "10k")); part("R1", "resistor", 13, 5, H, v = arrayOf("value" to "330")); part("D1", "led_red", 20, 9)
            w(-13, -3, -6, -3); w(-16, -6, -16, -9, -6, -9); w(-6, -7, -9, -7); w(6, 5, 10, 5); w(16, 5, 20, 5, 20, 7); gnd(-16, 0); gnd(-9, -7); gnd(20, 11); net("knob", -11, -3); net("led", 8, 5)
            program("U1", "dimmer.ino", "// The knob sets how bright the LED is.\nconst int knob = A0;\nconst int led = 9;\n\nvoid setup() {\n  pinMode(led, OUTPUT);\n  Serial.begin(9600);\n}\n\nvoid loop() {\n  int turn = analogRead(knob);   // 0 to 1023\n  analogWrite(led, turn / 4);    // 0 to 255\n  Serial.print(\"knob:\");\n  Serial.println(turn);\n  delay(50);\n}\n"); run(".tran 20m") },
        ex("Arduino", "thermometer", "Thermometer with a display", "A sensor turns warmth into a voltage, the Arduino measures it and writes the number on a display. Press play and move the temperature.", listOf("V(temp)", "V(sda)", "V(scl)")) {
            part("U1", "arduino_uno", 0, 0); part("DS1", "lcd_16x2_i2c", -42, 6); part("U2", "LM35", -20, -2)
            w(-26, 5, -6, 5); w(-26, 7, -6, 7); w(-14, -3, -6, -3); gnd(-14, -1); w(-6, -7, -9, -7); gnd(-9, -7)
            w(-6, -9, -28, -9, -28, -3, -26, -3); w(-28, -9, -64, -9, -64, 7, -58, 7); w(-58, 5, -61, 5, -61, 9); gnd(-61, 9); net("temp", -12, -3); net("sda", -14, 5); net("scl", -10, 7)
            program("U1", "thermometer.ino", "#include <LiquidCrystal_I2C.h>\n\nLiquidCrystal_I2C lcd(0x27, 16, 2);\n\nvoid setup() {\n  lcd.init();\n  lcd.backlight();\n  lcd.print(\"Temperature\");\n}\n\nvoid loop() {\n  // The sensor gives 10 mV for each degree.\n  float volts = analogRead(A0) * 5.0 / 1023;\n  lcd.setCursor(0, 1);\n  lcd.print(volts * 100, 1);\n  lcd.print(\" C   \");\n  delay(200);\n}\n"); run(".tran 150m") },
        ex("Arduino", "barrier", "Barrier with a distance sensor", "The sensor measures how long an echo takes. When something comes close, a servo lifts the arm. Press play and move the distance.", listOf("V(trig)", "V(echo)", "V(arm)")) {
            part("U1", "arduino_uno", 0, 0); part("U2", "hc_sr04", 26, 4, mirror = true); part("M1", "servo_sg90", 28, 13)
            w(6, 3, 20, 3); w(6, 5, 20, 5); w(6, 11, 20, 11); w(-6, -9, -9, -9, -9, -19, 47, -19, 47, 3); w(32, 3, 47, 3); w(20, 13, 17, 13, 17, 19, 47, 19, 47, 3); w(32, 5, 34, 5); gnd(34, 5); gnd(20, 15); w(-6, -7, -9, -7); gnd(-9, -7)
            net("trig", 11, 3); net("echo", 11, 5); net("arm", 11, 11); program("U1", "barrier.ino", "// The barrier opens when something comes closer than 30 cm.\n#include <Servo.h>\n\nconst int trig = 8;\nconst int echo = 9;\nServo arm;\n\nvoid setup() {\n  pinMode(trig, OUTPUT);\n  pinMode(echo, INPUT);\n  arm.attach(12);\n  Serial.begin(9600);\n}\n\nvoid loop() {\n  digitalWrite(trig, HIGH);\n  delayMicroseconds(10);\n  digitalWrite(trig, LOW);\n  // Sound needs 58 microseconds for one centimetre, there and back.\n  long cm = pulseIn(echo, HIGH, 30000) / 58;\n  Serial.print(\"cm:\");\n  Serial.println(cm);\n  if (cm > 0 && cm < 30) {\n    arm.write(90);\n  } else {\n    arm.write(0);\n  }\n  delay(60);\n}\n"); run(".tran 60m") },
        ex("Arduino", "motor", "Motor speed control", "A pin cannot drive a motor, so a transistor switches it. The diode catches the kick of the coil each time it is switched off.", listOf("V(gate)", "V(drain)")) {
            part("U1", "arduino_uno", 0, 0); part("RV1", "potentiometer", -16, -3, 2, true, v = arrayOf("value" to "10k")); part("R1", "resistor", 10, 5, H, v = arrayOf("value" to "220")); part("R2", "resistor", 15, 8, v = arrayOf("value" to "10k")); part("Q1", "IRLZ44N", 20, 5)
            part("M1", "motor_dc", 21, -5); part("D1", "1N4001", 29, -5, 2); part("V1", "vsource", 37, -5, v = arrayOf("value" to "6"))
            w(-13, -3, -6, -3); w(-16, -6, -16, -9, -6, -9); w(-6, -7, -9, -7); gnd(-9, -7); gnd(-16, 0); w(6, 5, 7, 5); w(13, 5, 17, 5); gnd(15, 11); gnd(21, 8); w(21, -1, 21, 2); w(29, -3, 29, 0, 21, 0)
            w(21, -9, 21, -12, 37, -12, 37, -8); w(29, -7, 29, -12); gnd(37, -2); net("knob", -11, -3); net("gate", 15, 5); net("drain", 25, 0); program("U1", "motor.ino", "// The knob sets the speed of the motor.\nconst int knob = A0;\nconst int gate = 9;\n\nvoid setup() {\n  pinMode(gate, OUTPUT);\n}\n\nvoid loop() {\n  int turn = analogRead(knob);   // 0 to 1023\n  analogWrite(gate, turn / 4);   // 0 to 255\n  delay(20);\n}\n"); run(".tran 100m") },
        ex("Logic", "counter", "Logic counter", "A 74HC163 counts clock pulses in binary. The reset line holds it at zero first.", listOf("V(clk)", "V(qa)", "V(qb)", "V(qc)", "V(qd)")) {
            part("U1", "74HC163", 16, 8); part("V1", "vsource", 34, 8, v = arrayOf("value" to "5")); part("V2", "vsource", -13, 18, v = arrayOf("value" to "PULSE(0 5 1u 5n 5n 1u 2u)")); part("V3", "vsource", 6, 20, v = arrayOf("value" to "PULSE(0 5 3.5u 5n 5n 1 2)"))
            w(10, 0, 1, 0, 1, 2); w(7, 0, 7, 6, 10, 6); w(10, 2, 7, 2); w(10, 4, 7, 4); w(10, 8, 4, 8, 4, 12, 10, 12); w(10, 10, 4, 10); w(10, 14, -13, 14, -13, 15); w(10, 16, 6, 16, 6, 17); w(22, 10, 26, 10); w(22, 12, 26, 12, 26, 13)
            listOf("qa", "qb", "qc", "qd").forEachIndexed { i, n -> w(22, 2 * i, 26, 2 * i); net(n, 26, 2 * i) }
            gnd(1, 2); gnd(26, 13); gnd(34, 11); gnd(-13, 21); gnd(6, 23); vcc("5V", 4, 8); vcc("5V", 26, 10); vcc("5V", 34, 5); net("clk", 2, 14); net("reset", 8, 16); run(".tran 40u") },
    )
    private val more = listOf(BASICS, FILTERS, POWER, TRANSISTORS, OPAMPS, TIMERS, LOGIC, ARDUINO)
    /** Group by group, from simple to large. */
    val groups: Map<String, List<Example>> = more.associate { l -> val g = l.first().group; g to first.filter { it.group == g } + l }
    val all = groups.values.flatten()
}
