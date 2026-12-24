package bench.sim

import bench.firmware.Chip
import bench.firmware.Compiler
import bench.firmware.Source
import bench.firmware.Target
import bench.model.*
import kotlin.math.abs
import kotlin.test.*

/** A program in a chip, in a circuit: what the program does must be seen on the wires, and the other way round. */
class McuTest {
    private fun hex(chip: String, code: String, hz: Int = 16_000_000): String { val b = Compiler.build(Target(Chip.of(chip), hz), listOf(Source("a.ino", code))); return b.image?.hex ?: fail(b.problems.joinToString("\n")) }
    private fun Build.program(ref: String, chip: String, code: String, hz: Int = 16_000_000) = apply { programs += Firmware(PartId(ref), "a.ino", hex(chip, code, hz), code) }
    private fun near(want: Double, got: Double, part: Double) = assertTrue(abs(got - want) <= want * part, "$got is not $want")

    @Test fun `PWM of an Uno has the frequency and the duty of the real one`() {
        val o = Build("uno-pwm").add("U1", "arduino_uno", "GND=0 D9=out D6=fast").add("R1", "resistor", "out 0", "value" to "1k").add("R2", "resistor", "fast 0", "value" to "220").program("U1", "atmega328p", "void setup() { pinMode(9, OUTPUT); analogWrite(9, 64); analogWrite(6, 191); }\nvoid loop() { }").run(".tran 12m")
        val w = o.wave("out"); near(490.196, w.frequency(2.5), 1e-4); val up = w.crossings(2.5).drop(1); val down = w.crossings(2.5, false).first { it > up[0] }; near(0.251, (down - up[0]) / (up[1] - up[0]), 1e-3)
        near(5 * 1000 / 1025.0, w.y.max(), 0.01); val f = o.wave("fast"); near(976.5625, f.frequency(2.5), 1e-4); near(5 * 220 / 245.0, f.y.max(), 0.01) }

    @Test fun `the converter reads a divider`() { val o = Build("uno-adc").add("U1", "arduino_uno", "GND=0 5V=vcc A0=a A1=b 3V3=c").add("R1", "resistor", "vcc a", "value" to "10k").add("R2", "resistor", "a 0", "value" to "10k").add("R3", "resistor", "vcc b", "value" to "30k").add("R4", "resistor", "b 0", "value" to "10k").add("R5", "resistor", "c 0", "value" to "1k")
        .program("U1", "atmega328p", "void setup() { Serial.begin(115200); Serial.println(analogRead(A0)); Serial.println(analogRead(A1)); }\nvoid loop() { }").run(".tran 5m"); val said = o.result.chips.single().said.lines().map { it.trim() }; assertTrue(said[0].toInt() in 511..512 && said[1].toInt() in 255..256, "$said"); assertEquals(3.3, o.wave("c").y.last(), 0.02) }

    @Test fun `a button with the internal pull-up lights an LED`() { val o = Build("uno-button").add("U1", "arduino_uno", "GND=0 D2=key D13=led").add("S1", "vpulse", "p 0", "value" to "5", "delay" to "3m", "width" to "4m", "period" to "1").add("Q1", "2N7000", "D=key G=p S=0").add("R1", "resistor", "led a", "value" to "220").add("D1", "led_red", "a 0")
        .program("U1", "atmega328p", "void setup() { pinMode(2, INPUT_PULLUP); pinMode(13, OUTPUT); }\nvoid loop() { digitalWrite(13, !digitalRead(2)); }").run(".tran 10m"); val w = o.wave("led"); assertTrue(w.at(2.5e-3) < 0.1 && w.at(5e-3) > 4.5 && w.at(8e-3) < 0.1); assertTrue(o.wave("key").at(2e-3) > 4.9)
        val on = w.crossings(2.5).first() - 3e-3; assertTrue(on in 1e-6..2e-5, "it takes one turn of loop(): $on") }

    @Test fun `two boards talk over I2C with real pull-up resistors`() { val o = Build("uno-i2c").add("U1", "arduino_uno", "GND=0 5V=vcc A4=sda A5=scl").add("U2", "arduino_uno", "GND=0 A4=sda A5=scl", "usb" to "Connected").add("R1", "resistor", "vcc sda", "value" to "4.7k").add("R2", "resistor", "vcc scl", "value" to "4.7k").add("C1", "capacitor", "sda 0", "value" to "50p")
        .program("U1", "atmega328p", "#include <Wire.h>\nvoid setup() { Serial.begin(115200); Wire.begin(); delay(1); Wire.beginTransmission(8); Wire.write(\"hi\"); Serial.println(Wire.endTransmission()); Wire.requestFrom(8, 3); while (Wire.available()) Serial.print((char)Wire.read()); Wire.beginTransmission(9); Serial.println(Wire.endTransmission()); }\nvoid loop() { }")
        .program("U2", "atmega328p", "#include <Wire.h>\nint n;\nvoid got(int k) { while (Wire.available()) n += Wire.read(); }\nvoid ask() { Wire.write(n == 'h' + 'i' ? \"yes\" : \"no!\"); }\nvoid setup() { Wire.begin(8); Wire.onReceive(got); Wire.onRequest(ask); }\nvoid loop() { }").run(".tran 4m")
        assertEquals("0\nyes2", o.result.chips.first { it.ref == "u1" }.said.replace("\r", "").trim()); near(100e3, o.wave("scl").after(1.05e-3).let { w -> val c = w.crossings(2.5); 1 / (c[4] - c[3]) }, 0.05) }

    @Test fun `shiftOut fills a 74HC595`() { val o = Build("uno-595").add("U1", "arduino_uno", "GND=0 5V=vcc D11=d D13=c D10=l").add("U2", "74HC595", "SER=d SRCLK=c RCLK=l nOE=0 nSRCLR=vcc GND=0 VCC=vcc QA=qa QB=qb QC=qc QD=qd QE=qe QF=qf QG=qg QH=qh").also { b -> "abcdefgh".forEach { b.add("R$it", "resistor", "q$it 0", "value" to "10k") } }
        .program("U1", "atmega328p", "void setup() { pinMode(11, OUTPUT); pinMode(13, OUTPUT); pinMode(10, OUTPUT); shiftOut(11, 13, MSBFIRST, 0b10110010); digitalWrite(10, HIGH); }\nvoid loop() { }").run(".tran 2m"); assertEquals("10110010", "hgfedcba".map { if (o.wave("q$it").y.last() > 2.5) '1' else '0' }.joinToString("")) }

    @Test fun `an ATtiny85 blinks on a battery and stops when it is flat`() { val o = Build("tiny").add("V1", "vsource", "vcc 0", "value" to "PWL(0 3 10m 3 12m 1 14m 1 15m 3)").add("U1", "ATtiny85", "VCC=vcc GND=0 PB1=out").add("R1", "resistor", "out 0", "value" to "1k").program("U1", "attiny85", "void setup() { pinMode(1, OUTPUT); }\nvoid loop() { digitalWrite(1, HIGH); delay(1); digitalWrite(1, LOW); delay(1); }", 8_000_000).run(".tran 20m")
        val w = o.wave("out"); val c = w.crossings(1.5).filter { it in 1e-4..1e-2 }; near(490.0, (c.size - 1) / (c.last() - c.first()), 0.03); assertTrue(w.after(12e-3).at(13e-3) < 0.1); assertTrue(w.crossings(1.5).any { it > 15e-3 }, "it starts again") }

    @Test fun `without a program nothing happens and that is said`() { val o = Build("blank").add("U1", "arduino_uno", "GND=0 D13=out").add("R1", "resistor", "out 0", "value" to "1k").run(".tran 1m"); assertTrue(o.wave("out").y.max() < 0.01); assertTrue(o.result.notes.any { "no program" in it }) }

    @Test fun `it runs live, takes typed text, a new program and a reset, and goes on after a change of the circuit`() {
        val echo = "int n = 0;\nvoid setup() { Serial.begin(9600); Serial.println(\"start\"); pinMode(8, OUTPUT); digitalWrite(8, HIGH); }\nvoid loop() { if (Serial.available()) { Serial.write(Serial.read() + 1); n++; Serial.print(n); } }"
        fun b(code: String, r: String = "1k") = Build("live-uno").add("U1", "arduino_uno", "GND=0 D8=out").add("R1", "resistor", "out 0", "value" to r).program("U1", "atmega328p", code)
        val one = LivePlan(b(echo).project(), Build.lib); assertEquals(emptyList(), one.problems)
        LiveTest.Live(one).use { l -> val chip = ChipView(l.memory, 0); var said = ""; fun wait(what: String) { val end = l.r.time + 1.0; while (what !in said) { l.until(l.r.time + 0.01); said += String(chip.said()); check(l.r.time < end) { "$what is not in $said" } } }
            wait("start"); assertEquals("u1", chip.ref); assertTrue(l.v("out") > 4.8); Thread.sleep(80); assertEquals(true to 3, chip.pin("B0")); l.order(listOf(Chips.type("U1", "ab".toByteArray()))); wait("b1c2")
            l.order(listOf(Chips.reset("U1"))); said = ""; wait("start"); val two = LivePlan(b("void setup() { Serial.begin(9600); Serial.println(\"other\"); }\nvoid loop() { }").project(), Build.lib); said = ""; l.order(LivePlan.change(one, two)!!); wait("other"); l.until(l.r.time + 0.01); assertTrue(l.v("out") < 0.1)
            l.order(LivePlan.change(two, one)!!); said = ""; wait("start"); l.order(listOf(Chips.type("U1", "a".toByteArray()))); wait("b1") }
        // A wire is moved: a new run, but the same program goes on counting.
        LiveTest.Live(one, from = mapOf("out" to 5.0)).use { l -> val chip = ChipView(l.memory, 0); l.until(0.01); l.order(listOf(Chips.type("U1", "x".toByteArray()))); var said = ""; while ("y2" !in said) { l.until(l.r.time + 0.01); said += String(chip.said()); check(l.r.time < 1) { said } }; assertTrue(said.trim().endsWith("y2"), said) } }

    @Test fun `SPI fills a 74HC595 and reads back what comes in`() { val o = Build("uno-spi").add("U1", "arduino_uno", "GND=0 5V=vcc D11=d D13=c D10=l D12=back").add("U2", "74HC595", "SER=d SRCLK=c RCLK=l nOE=0 nSRCLR=vcc GND=0 VCC=vcc QA=qa QB=qb QC=qc QD=qd QE=qe QF=qf QG=qg QH=qh QHS=back").also { b -> "abcdefgh".forEach { b.add("R$it", "resistor", "q$it 0", "value" to "10k") } }
        .program("U1", "atmega328p", "#include <SPI.h>\nvoid setup() { Serial.begin(115200); pinMode(10, OUTPUT); SPI.begin(); SPI.beginTransaction(SPISettings(1000000, MSBFIRST, SPI_MODE0)); SPI.transfer(0xB2); Serial.println(SPI.transfer(0x65), HEX); digitalWrite(10, HIGH); }\nvoid loop() { }").run(".tran 2m")
        assertEquals("01100101", "hgfedcba".map { if (o.wave("q$it").y.last() > 2.5) '1' else '0' }.joinToString("")); assertEquals("B2", o.result.chips.single().said.trim()) }

    /** What an HD44780 display would take in at each falling edge of its E pin. */
    @Test fun `LiquidCrystal sends what a text display understands`() { val o = Build("uno-lcd").add("U1", "arduino_uno", "GND=0 D12=rs D11=e D5=d4 D4=d5 D3=d6 D2=d7").program("U1", "atmega328p", "#include <LiquidCrystal.h>\nLiquidCrystal lcd(12, 11, 5, 4, 3, 2);\nvoid setup() { lcd.begin(16, 2); lcd.print(\"Hi\"); lcd.setCursor(3, 1); lcd.print(42); }\nvoid loop() { }").run(".tran 70m")
        val e = o.wave("e"); val falls = e.crossings(2.5, false); val n = falls.map { t -> (if (o.wave("rs").at(t - 2e-7) > 2.5) 16 else 0) + (0..3).sumOf { b -> if (o.wave("d${b + 4}").at(t - 2e-7) > 2.5) 1 shl b else 0 } }
        assertEquals(listOf(3, 3, 3, 2), n.take(4)); assertTrue(falls[0] > 40e-3 && falls[1] - falls[0] > 4.1e-3, "the display needs time to wake up: ${falls.take(3)}"); val bytes = n.drop(4).chunked(2).map { (a, b) -> (a and 15 shl 4 or (b and 15)) to (a > 15) }
        assertEquals(0x28 to false, bytes[0]); assertTrue(0x01 to false in bytes && 0x06 to false in bytes && 0x0C to false in bytes, "$bytes"); assertEquals(listOf('H'.code to true, 'i'.code to true, 0xC3 to false, '4'.code to true, '2'.code to true), bytes.takeLast(5)) }

    @Test fun `stepper, pulse length, interrupts and EEPROM work together`() { val o = Build("uno-mix").add("U1", "arduino_uno", "GND=0 D8=s1 D9=s2 D10=s3 D11=s4 D2=p D7=p").add("V1", "vpulse", "p 0", "value" to "5", "delay" to "1m", "width" to "700u", "period" to "2m")
        .program("U1", "atmega328p", "#include <Stepper.h>\n#include <EEPROM.h>\nStepper m(200, 8, 9, 10, 11);\nvolatile int n;\nvoid up() { n++; }\nvoid setup() { Serial.begin(115200); EEPROM.put(10, 3.25f); float f; EEPROM.get(10, f); Serial.println(f); attachInterrupt(digitalPinToInterrupt(2), up, RISING); unsigned long w = pulseIn(7, HIGH, 100000); Serial.println(w); delay(8); detachInterrupt(digitalPinToInterrupt(2)); int k = n; delay(5); Serial.println(n - k); Serial.println(k); m.setSpeed(300); m.step(4); }\nvoid loop() { }").run(".tran 60m")
        val said = o.result.chips.single().said.replace("\r", "").trim().lines(); assertEquals("3.25", said[0]); assertTrue(said[1].toInt() in 690..710, "$said"); assertEquals("0", said[2]); assertTrue(said[3].toInt() in 4..6, "$said")
        val t = (1..4).flatMap { o.wave("s$it").crossings(2.5) }.sorted(); val steps = t.fold(ArrayList<Double>()) { a, x -> if (a.isEmpty() || x - a.last() > 1e-4) a.add(x); a }; assertEquals(4, steps.size, "$steps"); near(1e-3, steps[2] - steps[1], 0.1) }

    @Test fun `a Mega talks over its second serial port and an ATmega32A blinks`() { val o = Build("mega").add("U1", "arduino_mega", "GND=0 D18=t D53=out D44=pwm").add("U2", "arduino_uno", "GND=0 D0=t").add("R1", "resistor", "out 0", "value" to "1k").add("R2", "resistor", "pwm 0", "value" to "1k")
        .program("U1", "atmega2560", "void setup() { Serial.begin(115200); Serial1.begin(9600); Serial1.print(\"m\"); pinMode(53, OUTPUT); analogWrite(44, 64); digitalWrite(53, HIGH); Serial.print(analogRead(A15)); }\nvoid loop() { }").program("U2", "atmega328p", "void setup() { Serial.begin(9600); }\nvoid loop() { if (Serial.available()) Serial.println(Serial.read()); }").run(".tran 12m")
        assertEquals("109", o.result.chips.first { it.ref == "u2" }.said.trim()); assertTrue(o.wave("out").y.last() > 4.5); val c = o.wave("pwm").after(1e-3).crossings(2.5); near(490.0, 1 / (c[2] - c[1]), 0.02); near(64 / 255.0, (o.wave("pwm").crossings(2.5, false).first { it > c[1] } - c[1]) / (c[2] - c[1]), 0.03)
        val b = Build("mega32").add("V1", "vsource", "vcc 0", "value" to "5").add("U1", "ATmega32A", "VCC=vcc AVCC=vcc GND=0 AGND=0 PD0=o PA0=in", "clock" to "8Meg").add("R1", "resistor", "o 0", "value" to "1k").add("R2", "resistor", "vcc in", "value" to "10k").add("R3", "resistor", "in 0", "value" to "10k").program("U1", "atmega32a", "void setup() { pinMode(8, OUTPUT); }\nvoid loop() { digitalWrite(8, analogRead(A0) > 500); delay(1); digitalWrite(8, LOW); delay(1); }", hz = 8_000_000).run(".tran 20m")
        val w = b.wave("o").crossings(2.5); near(490.0, (w.size - 1) / (w.last() - w.first()), 0.06) }

    @Test fun `a breakpoint stops the time of the whole circuit`() { val code = "volatile int x;\nvoid setup() { }\nvoid loop() {\n  x++;\n  delay(1);\n}"; val b = Compiler.build(Target(Chip.of("atmega328p"), 16_000_000), listOf(Source("a.ino", code))).image!!
        val p = Build("break").add("U1", "arduino_uno", "GND=0 D8=out").add("R1", "resistor", "out 0").program("U1", "atmega328p", code); val at = b.lines.filter { it.second == "a.ino" && it.third == 4 }.minOf { it.first }; val x = b.globals.first { it.name == "x" }.address
        LiveTest.Live(LivePlan(p.project(), Build.lib)).use { l -> val chip = ChipView(l.memory, 0); l.until(0.01); fun stopped(): Int { val end = System.nanoTime() + 5e9.toLong(); Thread.sleep(60); while (chip.state != ChipView.State.STOPPED) { Thread.sleep(5); l.settle(); check(System.nanoTime() < end) { "${chip.state}" } }; Thread.sleep(50); l.settle(); return chip.data(x) or (chip.data(x + 1) shl 8) }
            l.order(listOf(Chips.breaks("U1", listOf(at)))); val first = stopped(); assertEquals(at, chip.pc); val t = l.r.time; Thread.sleep(100); l.settle(); assertEquals(t, l.r.time, 1e-5); l.order(listOf(Chips.go("U1"))); assertEquals(first + 1, stopped()); assertEquals(1e-3, l.r.time - t, 1e-4); l.order(listOf(Chips.breaks("U1", emptyList()), Chips.go("U1"))); l.until(l.r.time + 0.05) } }

    /** How much faster than real time a live board can go on this computer; a tablet has perhaps a third of it. */
    @Test fun `a live board keeps up with the clock`() { val code = mapOf("idle" to "void setup() { }\nvoid loop() { }", "blink" to "void setup() { pinMode(8, OUTPUT); }\nvoid loop() { digitalWrite(8, HIGH); delay(5); digitalWrite(8, LOW); delay(5); }",
        "pwm" to "void setup() { analogWrite(9, 80); analogWrite(6, 90); analogWrite(3, 100); }\nvoid loop() { analogRead(A0); }", "busy" to "void setup() { pinMode(8, OUTPUT); }\nvoid loop() { digitalWrite(8, HIGH); digitalWrite(8, LOW); }")
        val speed = code.mapValues { (n, c) -> LiveTest.Live(LivePlan(Build("speed-$n").add("U1", "arduino_uno", "GND=0 D8=a D9=b D6=c D3=d A0=b").apply { for ((r, x) in listOf("R1" to "a", "R2" to "b", "R3" to "c", "R4" to "d")) { add(r, "resistor", "$x l$x", "value" to "220"); add("D${r[1]}", "led_red", "l$x 0") } }.program("U1", "atmega328p", c).project(), Build.lib).also { java.io.File("build/decks/live-$n.cir").apply { parentFile.mkdirs() }.writeText((it.job().lines.dropLast(1) + ".save none" + ".end" + it.job().starts[0].command).joinToString("\n")) }, 1000.0).use { l -> l.until(0.005); val t = l.r.time; val w = System.nanoTime(); Thread.sleep(1500); l.settle(); println("$n steps ${l.head.written} at ${l.head.time}"); (l.r.time - t) / ((System.nanoTime() - w) * 1e-9) } }
        println("SPEED $speed"); assertTrue(speed.getValue("pwm") > 0.5, "$speed") }
}
