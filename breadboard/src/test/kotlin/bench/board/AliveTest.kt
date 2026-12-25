package bench.board

import bench.library.PartLibrary
import bench.model.*
import bench.schematic.*
import bench.sim.*
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import kotlin.math.*
import kotlin.test.*

/** Builds an example on the breadboard, runs it, and looks at what the bench would show. */
class AliveTest {
    private val lib = PartLibrary.bundled()
    private fun live(p: Project, seconds: Double, watch: Boolean = true, each: (Alive, LiveReader) -> Unit) { val built = p.built(lib); val plan = LivePlan(built, lib); val memory = ByteBuffer.allocateDirect(16 shl 20); LiveMemory(memory).rate = 5.0; val orders = LinkedBlockingQueue<String>(); val a = Alive(built, lib, plan); val r = a.reader(memory)
        val t = Thread { SameResultTest.engine.live(plan.job(), memory, orders) }.apply { start() }
        try { val end = System.nanoTime() + 20e9.toLong(); while (r.time < seconds) { if (r.poll()) { a.settle(); if (watch) a.update(); each(a, r) }; check(LiveMemory(memory).state < LiveMemory.ENDED) { LiveMemory(memory).message }; check(System.nanoTime() < end) { "stuck at ${r.time}" }; Thread.sleep(2) } } finally { while (t.isAlive) { orders += SpiceEngine.END; NativeSpice.liveNudge(); t.join(5) } } }
    private fun example(id: String, change: (Part) -> Part = { it }) = Examples.all.first { it.id == id }.build(lib).withNets(lib).let { p -> Builder(lib).all(p.copy(circuit = p.circuit.copy(parts = p.circuit.parts.mapValues { change(it.value) }))) }

    @Test fun `the blinker's LED goes on and off about seven times a second`() { val p = example("blink"); val led = p.circuit.parts.values.first { it.definition.v == "led_red" }.id; var on = false; var turns = 0; var top = 0f; live(p, 1.5) { a, _ -> val l = a.looks[led]?.get("light") ?: 0f; top = max(top, l); if (!on && l > 0.3f) { on = true; turns++ } else if (on && l < 0.2f) on = false; assertEquals(emptyList(), a.troubles) }
        println("LED turned on $turns times, brightest $top"); assertTrue(turns in 8..12, "$turns"); assertTrue(top > 0.4f) }

    @Test fun `too much current is measured, warned about and breaks the part in the end`() { val p = example("blink") { if (it.refDes == "R3") it.copy(values = it.values + ("value" to "10")) else it }; val seen = LinkedHashMap<String, Trouble>(); val broke = ArrayList<Trouble>(); live(p, 5.0, false) { a, _ -> a.update().let { broke += it }; a.troubles.forEach { seen[it.ref + it.what] = it } }
        println(seen.values.joinToString("\n") { it.say }); assertTrue(seen.values.any { it.ref == "D1" && it.unit == "A" && it.measured > 0.03 }); assertTrue(broke.any { it.ref == "D1" }) }

    /** Both ends of the first capacitor swing by 10 V and more, but it never holds more than 10 V. */
    @Test fun `voltage limits look at both legs at the same moment, and pulses are not taken for heat`() { val p = example("doubler") { if (it.refDes == "C1") it.copy(values = it.values + ("vmax" to "12")) else it }; val seen = HashSet<String>(); live(p, 0.3, false) { a, r -> a.update(); /* The first half wave does charge it backwards. */ if (r.time > 0.1) a.troubles.forEach { seen += it.say } }; assertEquals(emptySet(), seen)
        val q = example("doubler") { if (it.refDes == "C1") it.copy(values = it.values + ("vmax" to "8")) else it }; live(q, 0.3, false) { a, r -> a.update(); if (r.time > 0.1) a.troubles.forEach { seen += it.ref } }; assertEquals(setOf("C1"), seen) }

    @Test fun `wires carry what the parts take`() { val p = example("blink"); val built = p.built(lib); var read = 0; val f = Flow(built.benchTracks(lib)); live(p, 0.3) { a, _ -> val now = f.amps(a::steady); val w = p.breadboard.jumpers.map { f.wire(it.id, now) ?: 0f }
        // Both wires of the supply: everything that leaves plus comes back at minus.
        val v = p.circuit.parts.values.first { it.definition.v == "vsource" }.id; val r = a.reading(v) ?: return@live; read++; val out = p.breadboard.jumpers.withIndex().filter { (_, j) -> listOf(j.a, j.b).any { it.board == "$ON_TABLE${v.v}" } }.map { (k, j) -> w[k] * if (j.a.board.startsWith(ON_TABLE)) 1 else -1 }
        assertEquals(2, out.size); assertEquals(0.0, out.sum().toDouble(), 1e-4); assertEquals(abs(r.amps), out.max().toDouble(), 1e-4) } ; assertNotNull(built); assertTrue(read > 3) }

    @Test fun `parallel wires share and a loose wire carries nothing`() { val ed = BoardEditor(lib); var p = example("rc"); val h = p.breadboard.parts.flatMap { it.leads.values }.first { it.row.length == 1 }; val free = Hole(h.board, "a", 1); val free2 = Hole(h.board, "a", 2); p = ed.wire(p, free, free2, 1)!!; p = ed.wire(p, free.copy(row = "b"), free2.copy(row = "b"), 1)!!; val f = Flow(p.built(lib).benchTracks(lib)); live(p, 0.05) { a, _ -> val now = f.amps(a::steady); assertTrue(p.breadboard.jumpers.takeLast(2).all { abs(f.wire(it.id, now)!!) < 1e-7 }) } }

    @Test fun `a short circuit is held by the supply and named`() { val p = example("rc"); val v = p.circuit.parts.values.first { it.definition.v == "vsource" }.id; var q = p.copy(circuit = p.circuit.copy(parts = p.circuit.parts.mapValues { if (it.key == v) it.value.copy(values = it.value.values + ("value" to "5")) else it.value })); val b = p.breadboard.boards[0].id
        val ends = p.breadboard.jumpers.flatMap { j -> listOf(j.a to j.b, j.b to j.a) }.filter { it.first.board == "$ON_TABLE${v.v}" }; val ed = BoardEditor(lib); fun free(h: Hole) = p.touching(h, lib).first { it.board == b && it !in Bench(q.breadboard).used && it != h }
        q = ed.wire(q, free(ends.first { it.first.row == ends[0].first.row }.second), free(ends.first { it.first.row != ends[0].first.row }.second), 1)!!
        val seen = HashSet<String>(); live(q, 0.05) { a, _ -> seen += a.troubles.map { it.say } }; println(seen.take(2)); assertTrue(seen.any { "short circuit" in it && "limit is 10 A" in it }, "$seen") }

    @Test fun `the meter reads a resistor with the power off, and nothing between open ends`() { val p = example("blink"); fun pin(ref: String, t: String) = PinRef(p.circuit.parts.values.first { it.refDes == ref }.id, TerminalId(t))
        fun ohms(a: PinRef, b: PinRef): Double { val r = Simulator(lib) { l, c, x -> SameResultTest.engine.run(l, c, x) }.simulate(Meter.resistance(p.built(lib), a, b), ".op", wired = true); val i = r.runs.firstOrNull()?.plots?.firstOrNull()?.get(Meter.CURRENT)?.re?.lastOrNull(); assertNotNull(i, "${r.problems} ${r.runs.map { x -> x.plots.map { it.vectors.keys } }} ${r.log.takeLast(700)}"); return Meter.ohms(i) }
        assertEquals(330.0, ohms(pin("R3", "1"), pin("R3", "2")), 1.0); assertEquals(Double.POSITIVE_INFINITY, Meter.ohms(1e-12))
        // What counts is the bench: without its wires the resistor's neighbour is not reached, whatever the drawing says.
        val bare = p.copy(breadboard = p.breadboard.copy(jumpers = emptyList())); val now = bare.built(lib).circuit; val (x1, x2) = p.circuit.nets.values.firstNotNullOf { n -> val l = n.pins.filter { it.part in now.parts }; l.flatMap { a -> l.map { a to it } }.firstOrNull { (a, b) -> now.nets.values.none { a in it.pins && b in it.pins } } }
        val joined = ohms(x1, x2); assertTrue(joined < 1, "$joined"); val r = Simulator(lib) { l, c, x -> SameResultTest.engine.run(l, c, x) }.simulate(Meter.resistance(bare.built(lib), x1, x2), ".op", wired = true); assertTrue(Meter.ohms(r.runs[0].plots[0][Meter.CURRENT]!!.re.last()) > 100) }

    /** Parts straight on nets, without a bench: "name part net net ... key=value". */
    private fun wired(vararg l: String): Project { val nets = LinkedHashMap<String, MutableSet<PinRef>>(); val parts = l.map { x -> val w = x.split(' '); val d = lib.find(PartDefId(w[1]))!!; val v = w.drop(2).filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=').replace('_', ' ') }; val n = w.drop(2).filter { '=' !in it }; val part = Part(PartId(w[0]), w[0], d.id, values = v)
            assertEquals(d.terminals.size, n.size, "$x: ${d.terminals.map { it.v }}"); d.terminals.zip(n).forEach { (t, k) -> if (k != "-") nets.getOrPut(k) { LinkedHashSet() } += PinRef(part.id, t) }; part }
        return Project("t", "t").let { it.copy(circuit = it.circuit.copy(parts = parts.associateBy { q -> q.id }, nets = nets.entries.associate { (k, v) -> NetId(k) to Net(NetId(k), if (k == "0") GROUND else k, Sheet.ROOT, v) })) } }
    /** What the parts show at the end, and the reader. */
    private fun shows(p: Project, seconds: Double, hear: (Alive, Double, (Int) -> Float) -> Unit = { _, _, _ -> }, each: (Alive, LiveReader, LivePlan) -> Unit = { _, _, _ -> }): Map<String, Map<String, Float>> { val plan = LivePlan(p, lib); val memory = ByteBuffer.allocateDirect(16 shl 20); LiveMemory(memory).rate = 5.0; val orders = LinkedBlockingQueue<String>(); val a = Alive(p, lib, plan); val r = a.reader(memory); val t = Thread { SameResultTest.engine.live(plan.job(), memory, orders) }.apply { start() }
        try { val end = System.nanoTime() + 25e9.toLong(); while (r.time < seconds) { if (r.poll { t, v -> hear(a, t, v) }) { a.update(); each(a, r, plan) }; check(LiveMemory(memory).state < LiveMemory.ENDED) { LiveMemory(memory).message }; check(System.nanoTime() < end) { "stuck at ${r.time}" }; Thread.sleep(2) } } finally { while (t.isAlive) { orders += SpiceEngine.END; NativeSpice.liveNudge(); t.join(5) } }
        return a.looks.mapKeys { it.key.v } }

    @Test fun `a digit lights the segments that carry current, and only those`() { val pins = lib.find(PartDefId("seg7_1_cc"))!!.terminals.map { it.v }
        val s = shows(wired("V1 vsource p 0 value=5", "R1 resistor p x value=330", "R2 resistor p y value=330", "DS1 seg7_1_cc " + pins.joinToString(" ") { mapOf("b" to "x", "c" to "y", "CC" to "0")[it] ?: "-" }), 0.3).getValue("DS1")
        println(s); assertEquals(setOf("b", "c"), s.filter { it.value > 0 }.keys); assertTrue(s.getValue("b") > 0.5f)
        val m = lib.find(PartDefId("matrix_8x8_cc"))!!.terminals.map { it.v }; val one = shows(wired("V1 vsource p 0 value=5", "R1 resistor p x value=330", "DS1 matrix_8x8_cc " + m.joinToString(" ") { mapOf("C3" to "x", "R2" to "0")[it] ?: "-" }), 0.3).getValue("DS1"); assertEquals(setOf("23"), one.filter { it.value > 0 }.keys) }
    @Test fun `a motor reaches its speed, turns backwards the other way round, and slows down under load`() { fun speed(vararg l: String): Double { var w = 0.0; shows(wired(*l), 0.6) { _, r, plan -> w = r.mean[r.slot.getValue(plan.shows.getValue(PartId("M1")).getValue("turn").plus)] }; return w * 60 }
        val free = speed("V1 vsource p 0 value=6", "M1 motor_dc p 0"); assertEquals(9000.0, free, 200.0); assertEquals(-free, speed("V1 vsource p 0 value=6", "M1 motor_dc 0 p"), 100.0); val held = speed("V1 vsource p 0 value=6", "M1 motor_dc p 0 load=0.5"); println("$free $held"); assertTrue(held in 3000.0..6000.0) }
    @Test fun `a relay pulls in, a buzzer sounds, a lamp glows`() { for ((id, n) in listOf("relay" to 1, "relay_spst" to 1, "relay_dpdt" to 2)) for (v in listOf(5, 1)) { val pins = lib.find(PartDefId(id))!!.terminals.map { it.v }
                var out = 0.0; val s = shows(wired("V1 vsource p 0 value=$v", "V2 vsource q 0 value=9", "R1 resistor o 0 value=1k", "K1 $id " + pins.joinToString(" ") { mapOf("L1" to "p", "L2" to "0", (if (n == 2) "COM2" else "COM") to "q", "NO$n" to "o")[it] ?: "-" }), 0.1) { a, _, _ -> out = a.glance("o") ?: out }.getValue("K1"); assertEquals(if (v == 5) 1f else 0f, s["state"], id); assertEquals(if (v == 5) 9.0 else 0.0, out, 0.1, "$id at $v V") }
        fun one(id: String, what: String, v: String, r: String = "1") = shows(wired("V1 vsource p 0 value=$v", "R1 resistor p x value=$r", "X1 $id x 0"), 0.4).getValue("X1").getValue(what)
        val sq = "PULSE(0_5_0_1u_1u_250u_500u)"; val r = mapOf("active" to one("buzzer_active", "sound", "5"), "active, too little" to one("buzzer_active", "sound", "1"), "passive, wave" to one("buzzer_passive", "sound", sq, "47"), "passive, steady" to one("buzzer_passive", "sound", "5", "47"), "speaker" to one("speaker", "sound", sq, "10"), "piezo" to one("piezo", "sound", sq, "100"), "lamp" to one("lamp", "light", "12", "10m"), "lamp, dim" to one("lamp", "light", "1", "10m")); println(r)
        assertEquals(listOf(true, false, true, false, true, true, true, false), r.values.map { it > 0.3f }); assertEquals(0f, r["passive, steady"]); assertEquals(0f, r["lamp, dim"]) }

    @Test fun `what is heard has the pitch of the circuit`() { fun hertz(id: String, us: Int): Double { val p = Pitch(); shows(wired("V1 vsource p 0 value=PULSE(0_5_0_1u_1u_${us / 2}u_${us}u)", "R1 resistor p x value=47", "X1 $id x 0"), 0.3, { a, t, v -> p.add(t, v(a.voices.single().second).toDouble()) }); return p.hertz }
        for (id in listOf("buzzer_passive", "speaker", "piezo")) { assertEquals(2000.0, hertz(id, 500), 20.0, id); assertEquals(440.5, hertz(id, 2270), 5.0, id) }
        shows(wired("V1 vsource p 0 value=5", "X1 buzzer_active p 0"), 0.05) { a, _, _ -> assertEquals(-1, a.voices.single().second) } }

    /** One Arduino, six things that show something, and a picture of them all for people to look at. */
    @Test fun `displays show what the program writes, and a servo points there`() { fun part(ref: String, id: String, vararg n: Pair<String, String>) = "$ref $id " + lib.find(PartDefId(id))!!.terminals.joinToString(" ") { n.toMap()[it.v] ?: "-" }
        val p0 = wired("V1 vsource v 0 value=5", part("U1", "arduino_uno", "5V" to "v", "GND" to "0", "A4" to "sda", "A5" to "scl", "D2" to "clk", "D3" to "dio", "D6" to "px", "D9" to "sig", "D10" to "cs", "D11" to "ck", "D12" to "din"), part("DS1", "lcd_16x2_i2c", "VCC" to "v", "GND" to "0", "SDA" to "sda", "SCL" to "scl"), part("DS2", "oled_ssd1306", "VCC" to "v", "GND" to "0", "SDA" to "sda", "SCL" to "scl"),
            part("DS3", "tm1637_clock", "VCC" to "v", "GND" to "0", "CLK" to "clk", "DIO" to "dio"), part("DS4", "max7219_digits", "VCC" to "v", "GND" to "0", "DIN" to "din", "CS" to "cs", "CLK" to "ck", "DOUT" to "d2"), part("DS5", "ws2812_ring", "5V" to "v", "GND" to "0", "DIN" to "px"), part("DS6", "max7219_matrix", "VCC" to "v", "GND" to "0", "DIN" to "d2", "CS" to "cs", "CLK" to "ck"), part("M1", "servo_sg90", "SIG" to "sig", "VCC" to "v", "GND" to "0"))
        val text = """#include <Wire.h>
#include <LiquidCrystal_I2C.h>
#include <Adafruit_GFX.h>
#include <Adafruit_SSD1306.h>
#include <TM1637Display.h>
#include <LedControl.h>
#include <Adafruit_NeoPixel.h>
#include <Servo.h>
LiquidCrystal_I2C lcd(0x27, 16, 2); Adafruit_SSD1306 oled(128, 64, &Wire, -1); TM1637Display clk(2, 3); LedControl lc = LedControl(12, 11, 10, 2); Adafruit_NeoPixel px(16, 6, NEO_GRB + NEO_KHZ800); Servo s;
const byte face[8] = {0x3C, 0x42, 0xA5, 0x81, 0xA5, 0x99, 0x42, 0x3C};
void setup() { lcd.init(); lcd.backlight(); lcd.print("Hello, bench!"); lcd.setCursor(0, 1); lcd.print("T = 23.5"); lcd.write(0xDF); lcd.print("C");
  oled.begin(SSD1306_SWITCHCAPVCC, 0x3C); oled.clearDisplay(); oled.setTextSize(2); oled.setTextColor(SSD1306_WHITE); oled.setCursor(8, 6); oled.print("BENCH"); oled.drawRect(0, 0, 128, 64, SSD1306_WHITE); oled.fillCircle(104, 40, 12, SSD1306_WHITE); oled.display();
  clk.setBrightness(5); clk.showNumberDecEx(1234, 0b01000000);
  for (int i = 0; i < 2; i++) { lc.shutdown(i, false); lc.setIntensity(i, 8); lc.clearDisplay(i); } for (int i = 0; i < 8; i++) { lc.setDigit(0, 7 - i, i + 1, i == 3); lc.setRow(1, i, face[i]); }
  px.begin(); for (int i = 0; i < 16; i++) px.setPixelColor(i, px.Color(i * 4, 60 - i * 4, i < 8 ? 20 : 0)); px.show(); s.attach(9); s.write(45); }
void loop() { }"""
        val made = bench.firmware.Compiler.build(Chips.target(lib.find(PartDefId("arduino_uno"))!!, p0.circuit.parts.getValue(PartId("U1")))!!, listOf(bench.firmware.Source("t.ino", text))); assertNotNull(made.image, "${made.problems}")
        val p = p0.copy(firmware = listOf(Firmware(PartId("U1"), "t.ino", made.image!!.hex, text))); val plan = LivePlan(p, lib); assertEquals(emptyList(), plan.problems); val memory = ByteBuffer.allocateDirect(16 shl 20); LiveMemory(memory).rate = 5.0; val orders = LinkedBlockingQueue<String>(); val d = Displays(p, lib); val r = Alive(p, lib, plan).reader(memory)
        val t = Thread { SameResultTest.engine.live(plan.job(), memory, orders) }.apply { start() }
        try { val end = System.nanoTime() + 60e9.toLong(); while (r.time < 0.6) { r.poll(); check(LiveMemory(memory).state < LiveMemory.ENDED) { LiveMemory(memory).message }; check(System.nanoTime() < end) { "stuck at ${r.time}" }; Thread.sleep(5) }; d.read(memory, 0.0) } finally { while (t.isAlive) { orders += SpiceEngine.END; NativeSpice.liveNudge(); t.join(5) } }
        fun s(ref: String) = d.screens.getValue(PartId(ref))
            fun show(x: Screen, dark: Boolean) = (0 until x.h).joinToString("\n") { y -> (0 until x.w).joinToString("") { val c = x.argb[y * x.w + it]; if (if (dark) c == 0x000000 else (c shr 8 and 255) > 128) "." else "#" } }
        for ((k, v) in d.screens) if (v.h < 40) println("${k.v}\n${show(v, k.v != "DS1")}"); assertEquals(6, d.screens.size); assertEquals(97 to 19, s("DS1").w to s("DS1").h); assertEquals("#...#", show(s("DS1"), false).lines()[1].substring(1, 6), "the H of Hello")
        assertEquals(-45f * PI_F / 180, d.angles.getValue(PartId("M1")), 0.03f); assertEquals("..####...#....#.", show(s("DS6"), true).lines().take(2).joinToString("")); assertEquals(16, s("DS5").w); assertTrue(s("DS2").argb.take(128).all { it != 0 })
        val looks = p.circuit.parts.values.filter { it.refDes[0] in "DM" }; Dump.write("screens", looks.mapIndexed { i, q -> val def = lib.of(p.circuit, q)!!; val shape = shapeOf(def, q); Drawn(Thing.OfPart(q.id), shape.draw(Look(q, def, 10f, d.angles[q.id]?.let { mapOf("angle" to it) }.orEmpty(), d.screens[q.id])).map { it.moved(M4.move(i % 3 * 95f - shape.centre.x, 0f, i / 3 * 62f - shape.centre.z)) }) }, V3(95f, 230f, 260f), V3(95f, 0f, 62f)) }
}
