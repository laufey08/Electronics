package bench.board

import kotlin.math.*
import kotlin.random.Random
import kotlin.test.*

/** Messages written the way the standards say, read back by the analyser. */
class LogicTest {
    /** Lines that can be pulled up and down at a time of their own. */
    private class Pins(var state: Int = 0, val high: Float = 5f) { val log = Logic(1 shl 14); var t = 0.0; fun put(threshold: Double = 0.0) = log.add(t, threshold) { if (it > 5) Float.NaN else if (state shr it and 1 == 1) high else 0.1f }
        fun wait(s: Double) { put(); t += s; put() }; fun set(line: Int, on: Boolean) { state = if (on) state or (1 shl line) else state and (1 shl line).inv() } }
    private fun say(l: Logic, s: LogicSet) = l.words(s).map { it.text }
    private fun roles(vararg r: Role) = LogicSet(roles = List(Logic.LINES) { r.getOrElse(it) { Role.NONE } })

    @Test fun `serial letters, with the speed found out`() { for (baud in listOf(9600, 115200)) { val p = Pins(1); p.wait(1e-3); for (c in "Hi 7\r\n\u0080") { p.set(0, false); p.wait(1.0 / baud); for (i in 0..7) { p.set(0, c.code shr i and 1 == 1); p.wait(1.0 / baud) }; p.set(0, true); p.wait(1.3 / baud) }; p.wait(20.0 / baud)
            assertEquals(baud.toDouble(), p.log.baud(0)); assertEquals(listOf("H", "i", "space", "7", "CR", "LF", "0x80"), say(p.log, roles(Role.SERIAL))); assertTrue(p.log.words(roles(Role.SERIAL)).none { it.bad })
            assertTrue(p.log.words(roles(Role.SERIAL).copy(baud = baud * 2)).any { it.bad }, "the wrong speed shows") } }

    @Test fun `I2C with address, restart and a chip that is not there`() { val p = Pins(3); val q = 2.5e-6; fun sda(b: Boolean) = p.set(0, b)
        fun scl(b: Boolean) = p.set(1, b)
        p.wait(1e-4)
        fun start() { sda(true); p.wait(q); scl(true); p.wait(q); sda(false); p.wait(q); scl(false); p.wait(q) }; fun stop() { sda(false); p.wait(q); scl(true); p.wait(q); sda(true); p.wait(4 * q) }
        fun bit(b: Boolean) { sda(b); p.wait(q); scl(true); p.wait(2 * q); scl(false); p.wait(q) }; fun byte(x: Int, ack: Boolean = true) { for (i in 7 downTo 0) bit(x shr i and 1 == 1); bit(!ack) }
        start(); byte(0x3C shl 1); byte(0xA5); start(); byte(0x3C shl 1 or 1); byte(0x42, false); stop(); start(); byte(0x50 shl 1, false); stop()
        val w = p.log.words(roles(Role.SDA, Role.SCL)); assertEquals(listOf("Start", "0x3C write", "0xA5", "Restart", "0x3C read", "0x42 NAK", "Stop", "Start", "0x50 write NAK", "Stop"), w.map { it.text }); assertEquals(listOf("0x50 write NAK"), w.filter { it.bad }.map { it.text }) }

    @Test fun `SPI in all four modes, with and without a select line`() { for (mode in 0..3) for (select in listOf(true, false)) { val p = Pins(8 or if (mode > 1) 1 else 0); val rest = mode > 1; val q = 1e-6; p.wait(1e-4); if (select) p.set(3, false)
            for ((a, b) in listOf(0x9F to 0x00, 0x01 to 0xE7)) { for (i in 7 downTo 0) { if (mode % 2 == 0) { p.set(1, a shr i and 1 == 1); p.set(2, b shr i and 1 == 1); p.wait(q); p.set(0, !rest); p.wait(q); p.set(0, rest) } else { p.set(0, !rest); p.set(1, a shr i and 1 == 1); p.set(2, b shr i and 1 == 1); p.wait(q); p.set(0, rest); p.wait(q) } }; p.wait(20 * q) }; p.set(3, true); p.wait(1e-5)
            val w = p.log.words(roles(Role.SCK, Role.MOSI, Role.MISO, if (select) Role.CS else Role.NONE).copy(mode = mode)); assertEquals(listOf("0x9F", "0x01"), w.filter { it.line == 1 }.map { it.text }, "mode $mode, $select"); assertEquals(listOf("0x00", "0xE7"), w.filter { it.line == 2 }.map { it.text }, "mode $mode, $select") } }

    @Test fun `1-Wire reset, answer and a byte`() { val p = Pins(1); p.wait(1e-3); fun low(us: Double, rest: Double) { p.set(0, false); p.wait(us * 1e-6); p.set(0, true); p.wait(rest * 1e-6) }; low(480.0, 30.0); low(120.0, 330.0); for (i in 0..7) if (0xCC shr i and 1 == 1) low(6.0, 64.0) else low(60.0, 10.0); assertEquals(listOf("Reset", "Present", "0xCC"), say(p.log, roles(Role.ONE_WIRE))) }

    @Test fun `duty cycle, edges, trigger and what is kept`() { val p = Pins(); p.set(1, true); val s = LogicSet(trigger = 0, edge = Edge.RISING); p.log.arm(s); repeat(40) { p.set(0, false); p.wait(0.75e-3); p.set(0, true); p.wait(0.25e-3) }
        val (f, d) = p.log.measure(0, 0.0, 0.0401)!!; assertEquals(1000.0, f, 1.0); assertEquals(0.25, d, 1e-3); assertEquals(0.75e-3, p.log.hit, 1e-9); assertNull(p.log.measure(1, 0.0, 0.04)); assertEquals(1.75e-3, p.log.next(0, 1.2e-3, true)!!, 1e-9); assertEquals(1e-3, p.log.next(0, 1.2e-3, false)!!, 1e-9)
        assertEquals(63, p.log.present, "six probes"); val small = Logic(64); small.keep = 0.0; var t = 0.0; for (i in 0 until 500) { small.add(t, 2.5) { if (i % 2 == 0) 5f else 0f }; t += 1e-3 }; assertEquals(0.0, small.oldest, 2e-3); small.keep = Double.NaN; for (i in 0 until 500) { small.add(t, 2.5) { if (i % 2 == 0) 5f else 0f }; t += 1e-3 }; assertTrue(small.oldest > 0.9) }

    @Test fun `a slow or noisy edge is one edge`() { val l = Logic(); val r = Random(1); var n = 0; for (i in 0..2000) l.add(i * 1e-6, 2.5) { if (it == 0) (5 * i / 2000f + r.nextFloat() * 0.2f - 0.1f) else Float.NaN }; l.edges(0, 0.0, 1.0) { _, _ -> n++ }; assertEquals(2, n) }
}
