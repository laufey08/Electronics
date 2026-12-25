package bench.sim

import bench.model.*
import kotlin.math.*
import kotlin.test.*

/** Switches, analog sensors, steppers, batteries and plugs against figures worked out by hand. */
class DevicesTest {
    private fun near(want: Double, got: Double, rel: Double, what: String = "") = assertTrue(abs(got - want) <= max(abs(want) * rel, 2e-3 * rel), "$what is ${Units.format(got)}, expected ${Units.format(want)}")
    private fun tested(vararg id: String) = id.forEach(Tested::add)
    private fun joins(id: String, set: Map<String, String>): Set<Set<String>> { val pins = Build.lib[id].terminals.map { it.v }
        // One volt on one pin, and every other pin on its own resistor to ground: a pin that follows is joined to it.
        return pins.flatMap { a -> val r = Build(id).add("V1", "vsource", "${"x$a"} 0", "value" to "1").add("X1", id, pins.joinToString(" ") { "$it=x$it" }, *set.toList().toTypedArray()); pins.filter { it != a }.forEach { r.add("R$it", "resistor", "x$it 0", "value" to "100k") }; val o = r.run(".op"); pins.filter { it != a && o.v("x$it") > 0.99 }.map { setOf(a, it) } }.toSet() }

    @Test fun `switches join the pins they should`() { fun of(vararg p: String) = p.map { it.split('-').toSet() }.toSet()
        for (id in listOf("switch_latching", "switch_toggle", "switch_rocker")) { val c = Build.lib[id].fields[0].choices; assertEquals(emptySet(), joins(id, mapOf("state" to c[0])), id); assertEquals(of("A-B"), joins(id, mapOf("state" to c[1])), id) }
        assertEquals(of("C-A"), joins("switch_slide", mapOf("state" to "A"))); assertEquals(of("C-B"), joins("switch_slide", mapOf("state" to "B")))
        assertEquals(of("C1-A1", "C2-A2"), joins("switch_dpdt", mapOf("state" to "A"))); assertEquals(of("C1-B1", "C2-B2"), joins("switch_dpdt", mapOf("state" to "B")))
        assertEquals(of("C-NC1"), joins("switch_limit", emptyMap())); assertEquals(of("C-NO1"), joins("switch_limit", mapOf("state" to "pushed")))
        assertEquals(emptySet(), joins("switch_reed", emptyMap())); assertEquals(of("A-B"), joins("switch_reed", mapOf("state" to "close"))); assertEquals(emptySet(), joins("jumper", emptyMap())); assertEquals(of("1-2"), joins("jumper", mapOf("state" to "on")))
        assertEquals(of("2-7", "4-5"), joins("dip_4", mapOf("s2" to "on", "s4" to "on"))); assertEquals(of("1-16", "8-9"), joins("dip_8", mapOf("s1" to "on", "s8" to "on")))
        for (k in listOf(1, 7, 12)) assertEquals(of("C-$k"), joins("switch_rotary", mapOf("position" to "$k")))
        assertEquals(emptySet(), joins("keypad_4x4", emptyMap())); assertEquals(of("R1-C1"), joins("keypad_4x4", mapOf("key" to "1"))); assertEquals(of("R4-C2"), joins("keypad_4x4", mapOf("key" to "0"))); assertEquals(of("R3-C4"), joins("keypad_4x4", mapOf("key" to "C")))
        tested("switch_latching", "switch_toggle", "switch_rocker", "switch_slide", "switch_dpdt", "switch_limit", "switch_reed", "jumper", "dip_4", "dip_8", "switch_rotary", "keypad_4x4") }

    @Test fun joystick() { fun at(x: String, y: String, s: String = "Released") = Build("joystick").add("V1", "vsource", "v 0", "value" to "5").add("X1", "joystick", "+5V=v GND=0 VRX=x VRY=y SW=s", "x" to x, "y" to y, "state" to s).add("R1", "resistor", "v s", "value" to "10k").run(".op")
        at("0", "50").let { near(2.5, it.v("x"), 0.001); near(3.75, it.v("y"), 0.001); near(5.0, it.v("s"), 0.001); near(-1e-3, it.i("V1"), 0.01) }; at("100", "-100", "Pressed").let { near(5.0, it.v("x"), 0.001); assertTrue(it.v("y") < 0.01 && it.v("s") < 0.01) }; tested("joystick") }

    private fun sensor(id: String, pins: String, vararg v: Pair<String, String>, supply: String = "5", more: Build.() -> Unit = {}) = Build(id).add("V1", "vsource", "v 0", "value" to supply).add("X1", id, pins, *v).apply(more).run(".op")
    @Test fun `temperature as a voltage`() { for ((t, v) in listOf("25" to 0.25, "100" to 1.0)) near(v, sensor("LM35", "VS=v GND=0 OUT=o", "temperature" to t).v("o"), 0.002, "LM35 at $t"); assertTrue(sensor("LM35", "VS=v GND=0 OUT=o", "temperature" to "-20").v("o") < 0.01)
        for ((t, v) in listOf("-40" to 0.1, "25" to 0.75, "100" to 1.5)) near(v, sensor("TMP36", "VS=v GND=0 OUT=o", "temperature" to t, supply = "3.3").v("o"), 0.002, "TMP36 at $t")
        // It lives on microamperes, and what the output gives comes out of the supply.
        val o = sensor("LM35", "VS=v GND=0 OUT=o", "temperature" to "100") { add("R1", "resistor", "o 0", "value" to "1k") }; near(-1.056e-3, o.i("V1"), 0.01); assertTrue(sensor("LM35", "VS=v GND=0 OUT=o", supply = "0").v("o") < 0.01); tested("LM35", "TMP36") }

    @Test fun `Hall switch comes and goes with the magnet`() { val b = Build("hall").add("V1", "vsource", "v 0", "value" to "5").add("X1", "A3144", "VCC=v GND=0 OUT=o", "field" to "0").add("R1", "resistor", "v o", "value" to "10k"); near(5.0, b.run(".op").v("o"), 0.001)
        assertTrue(sensor("A3144", "VCC=v GND=0 OUT=o", "field" to "30") { add("R1", "resistor", "v o", "value" to "10k") }.v("o") < 0.05); assertTrue(sensor("A3144", "VCC=v GND=0 OUT=o", "field" to "-30") { add("R1", "resistor", "v o", "value" to "10k") }.v("o") > 4.9); tested("A3144") }

    @Test fun `current sensor`() { for ((id, k) in listOf("ACS712_5A" to 0.185, "ACS712_20A" to 0.1, "ACS712_30A" to 0.066)) for (i in listOf(-5.0, 0.0, 3.0)) near(2.5 + k * i, sensor(id, "VCC=v GND=0 OUT=o IP+=p IP-=0") { add("I1", "isource", "0 p", "value" to "$i") }.v("o"), 0.003, "$id at $i A"); near(1.2e-3 * 3, sensor("ACS712_5A", "VCC=v GND=0 OUT=o IP+=p IP-=0") { add("I1", "isource", "0 p", "value" to "3") }.v("p"), 0.01); tested("ACS712_5A", "ACS712_20A", "ACS712_30A") }

    @Test fun `boards with a threshold`() { val pins = "VCC=v GND=0 AO=a DO=d"
        // Soaked, the blades are 3.3 kΩ below 10 kΩ.
        sensor("soil_sensor", pins, "moisture" to "100").let { near(5 * 3.3 / 13.3, it.v("a"), 0.01); assertTrue(it.v("d") < 0.5, "wet: ${it.v("d")}") }; sensor("soil_sensor", pins, "moisture" to "0").let { assertTrue(it.v("a") > 4.9); assertTrue(it.v("d") > 4.5) }
        fun gas(ppm: Double) = 5 * 5.0 / (5 + 10 * min(9.83, (ppm / 574).pow(-0.45)))
            for (p in listOf(1000.0, 10_000.0)) near(gas(p), sensor("MQ-2", pins, "ppm" to "$p").v("a"), 0.01, "$p ppm")
        assertTrue(sensor("MQ-2", pins, "ppm" to "10").v("d") > 4.5); assertTrue(sensor("MQ-2", pins, "ppm" to "5k").v("d") < 0.5); near(-0.152, sensor("MQ-2", pins).i("V1"), 0.08, "heater")
        tested("soil_sensor", "MQ-2") }

    @Test fun microphones() { val w = Build("mic").add("V1", "vsource", "v 0", "value" to "5").add("R1", "resistor", "v m", "value" to "2.2k").add("X1", "electret_mic", "+=m -=0", "loud" to "94", "freq" to "1k").run(".tran 10u 5m").wave("m")
        // 94 dB is 1 Pa, and -44 dB below a volt is 6.3 mV; the peak of a sine is 1.41 times that.
        val v = (100..500).map { w.at(it * 1e-5) }; near(5 - 2200 * 0.25e-3, (v.max() + v.min()) / 2, 0.01); near(1.4142 * 10.0.pow(-44 / 20.0), (v.max() - v.min()) / 2, 0.03)
        val s = Build("sound").add("V1", "vsource", "v 0", "value" to "5").add("X1", "sound_sensor", "VCC=v GND=0 AO=a DO=d", "loud" to "94", "freq" to "1k").run(".tran 10u 5m"); val a = (100..500).map { s.wave("a").at(it * 1e-5) }; near(0.63 * 1.4142, (a.max() - a.min()) / 2, 0.03); assertTrue((100..500).map { s.wave("d").at(it * 1e-5) }.let { it.max() > 4.5 && it.min() < 0.5 }); tested("electret_mic", "sound_sensor") }

    @Test fun `light that comes back`() { fun at(mm: String, k: String) = sensor("TCRT5000", "A=a K=0 C=c E=0", "distance" to mm, "reflects" to k) { add("R1", "resistor", "v a", "value" to "220"); add("R2", "resistor", "v c", "value" to "1k") }
        val o = at("2.5", "10"); val i = (5 - o.v("a")) / 220; near(1.2, o.v("a"), 0.08, "LED"); near(0.36 * 0.1 * i, (5 - o.v("c")) / 1000, 0.02); near((2 * 4 / 17.0).pow(1.4) * 0.36 * 0.1 * i, (5 - at("10", "10").v("c")) / 1000, 0.03); assertTrue(at("3", "90").v("c") < 0.5); tested("TCRT5000") }

    /** What is left in the LED has nowhere to go but through the LED itself, so its voltage falls slowly and never swings below zero. */
    @Test fun `an LED that a contact cuts off fades`() { for (pause in listOf(25, 26, 27, 31, 33)) { val w = Build("cut").add("V2", "vsource", "c 0", "value" to "PULSE(0 5 5m 10u 10u ${pause}m 70m)").add("K1", "relay", "L1=c L2=0 COM=l NO1=v").add("V1", "vsource", "v 0", "value" to "5").add("R1", "resistor", "l a", "value" to "330").add("D1", "led_green", "a 0").run(".tran 100m").wave("a")
        val y = (100..1000).map { w.at(it * 1e-4) }; assertTrue(y.max() > 2 && y.min() > -0.01, "$pause ms: ${y.min()} to ${y.max()} V"); assertTrue(w.at(0.06) in 1.0..1.7, "$pause ms: ${w.at(0.06)} V later") } }

    @Test fun `load cell`() { for (w in listOf(0.0, 2.5, 5.0)) sensor("load_cell", "E+=v E-=0 S+=p S-=n", "weight" to "$w").let { near(5 * 0.001 * w / 5, it.v("p") - it.v("n"), 0.001, "$w kg"); near(-5e-3, it.i("V1"), 0.01) }; tested("load_cell") }

    @Test fun `level shifter both ways`() { fun at(more: Build.() -> Unit) = Build("shifter").add("V1", "vsource", "v 0", "value" to "5").add("V2", "vsource", "w 0", "value" to "3.3").add("X1", "level_shifter", "LV=w HV=v GND=0 " + (1..4).joinToString(" ") { "LV$it=l$it HV$it=h$it" }).apply(more).run(".op")
        val o = at { add("R1", "resistor", "l1 0", "value" to "100"); add("R2", "resistor", "h2 0", "value" to "100") }; assertTrue(o.v("h1") < 0.3, "low to high: ${o.v("h1")}"); assertTrue(o.v("l2") < 0.3, "high to low: ${o.v("l2")}"); near(5.0, o.v("h3"), 0.01); near(3.3, o.v("l3"), 0.01); tested("level_shifter") }

    @Test fun `relay module and solenoid`() { val r = Build("relay-module").add("V1", "vsource", "v 0", "value" to "5").add("V2", "vsource", "in 0", "value" to "PULSE(5 0 20m 1u 1u 50m 1)").add("V3", "vsource", "c 0", "value" to "12").add("X1", "relay_module", "VCC=v GND=0 IN=in COM=c NO1=o NC1=n").add("R1", "resistor", "o 0", "value" to "100").add("R2", "resistor", "n 0", "value" to "100").run(".tran 50u 140m")
        near(12.0, r.wave("n").at(0.019), 0.01); assertTrue(r.wave("o").at(0.019) < 0.01); near(12.0, r.wave("o").at(0.06), 0.01); assertTrue(r.wave("n").at(0.06) < 0.01); near(12.0, r.wave("n").at(0.13), 0.01); near(-(5 - 0.05) / 70, r.flow("V1", "+").at(0.06), 0.12, "coil")
        val s = Build("solenoid").add("V1", "vsource", "v 0", "value" to "PULSE(0 12 10m 1u 1u 1)").add("X1", "solenoid", "1=v 2=0").run(".tran 50u 60m"); near(0.3, s.flow("X1", "1").at(0.059), 0.01); near(0.3 * (1 - exp(-1.0)), s.flow("X1", "1").at(11e-3), 0.03, "after L/R"); tested("relay_module", "solenoid") }

    @Test fun batteries() { fun volts(id: String, amps: String, vararg v: Pair<String, String>) = Build(id).add("X1", id, "+=p -=0", *v).add("I1", "isource", "p 0", "value" to amps).run(".op").v("p")
        near(1.58, volts("battery_aa", "0"), 0.001); near(1.58 - 0.15, volts("battery_aa", "1"), 0.01); near(6 * 1.58, volts("battery_9v", "0"), 0.001); near(6 * 1.58 - 0.1 * 6 * 0.28, volts("battery_9v", "0.1"), 0.01); near(1.26, volts("battery_aa", "0", "charge" to "50"), 0.001); for (n in 2..4) near(n * 1.58, volts("battery_aa$n", "0"), 0.001)
        near(4.2, volts("battery_18650", "0"), 0.001); near(4.2, volts("battery_lipo", "0"), 0.001); near(3.15 - 0.12, volts("battery_cr2032", "10m"), 0.01); near(1.58, volts("battery_aaa", "0"), 0.001)
        // 2.6 Ah given away at 2.6 A takes an hour. A thousand times faster that is 3.6 s, and half of it leaves 3.75 V less what the inside takes.
        val w = Build("run-down").add("X1", "battery_18650", "+=p -=0", "faster" to "1000").add("I1", "isource", "p 0", "value" to "2.6").run(".tran 5m 3.7").wave("p"); near(3.75 - 2.6 * 0.05 * 1.25, w.at(1.8), 0.01, "half empty"); assertTrue(w.at(3.65) < 0.1, "empty: ${w.at(3.65)}")
        tested("battery_aa", "battery_aa2", "battery_aa3", "battery_aa4", "battery_aaa", "battery_9v", "battery_18650", "battery_lipo", "battery_cr2032") }

    @Test fun `supplies through a plug`() { fun at(id: String, pins: String, ohm: String, vararg v: Pair<String, String>, more: Build.() -> Unit = {}) = Build(id).add("X1", id, pins, *v).add("R1", "resistor", "p 0", "value" to ohm).apply(more).run(".op").v("p")
        near(9.0, at("barrel_jack", "DC+=p DC-=0", "1k"), 0.001); near(1.0 * 2, at("barrel_jack", "DC+=p DC-=0", "2"), 0.02, "limited to 1 A"); assertTrue(at("barrel_jack", "DC+=p DC-=0", "1k", "state" to "unplugged") < 0.01)
        for (id in listOf("usb_a", "usb_micro")) { near(5.0, at(id, "VBUS=p GND=0", "1k"), 0.001); near(4.0, at(id, "VBUS=p GND=0", "1"), 0.8); assertTrue(at(id, "VBUS=p GND=0", "1") < 2.05); assertTrue(at(id, "VBUS=p GND=0", "1k", "state" to "unplugged") < 0.01) }
        assertTrue(at("usb_c", "VBUS=p GND=0", "1k") < 0.05, "a USB-C charger waits"); near(5.0, at("usb_c", "VBUS=p GND=0 CC1=c", "1k") { add("R2", "resistor", "c 0", "value" to "5.1k") }, 0.001)
        for ((v, five, three) in listOf(Triple("9", 5.0, 3.3), Triple("5", 3.8, 2.9), Triple("0", 0.0, 0.0))) { val o = Build("mb102").add("X1", "supply_module", "5V=p GND=0 3.3V=q", "value" to v).add("R1", "resistor", "p 0", "value" to "1k").add("R2", "resistor", "q 0", "value" to "1k").run(".op"); near(five, o.v("p"), 0.01); near(three, o.v("q"), 0.01) }
        tested("barrel_jack", "usb_a", "usb_micro", "usb_c", "supply_module") }

    /** Volts on the coils of a stepper, one step every [ms]; [steps] of them, each a pattern of coils that are on. */
    private fun steps(n: Int, ms: Double, order: List<String>, coil: Int, volts: Int = 1) = buildString { fun at(k: Int) = order[k % order.size][coil].digitToInt() * volts
        append("PWL(0 "); var was = at(0); append(was); for (k in 1 until n) { val now = at(k); if (now != was) append(" ${k * ms}m $was ${k * ms + 0.01}m $now"); was = now }; append(")") }
    private fun angle(b: Build, ref: String, ms: Double, per: Double): Double { val p = b.project(); val plan = LivePlan(p, Build.lib); assertEquals(emptyList(), plan.problems); val s = plan.shows.values.single().getValue("angle"); LiveTest.Live(plan, 1000.0).use { l -> l.until(ms / 1000, 60.0); val v = l.r.now; return v[plan.wanted.indexOf(s.plus)] * s.scale * 180 / PI / per } }
    @Test fun `steppers count their steps`() { val full = listOf("1100", "0110", "0011", "1001")
        fun small(order: List<String>, n: Int, ms: Double) = Build("stepper").add("V9", "vsource", "v 0", "value" to "5").apply { for (i in 0..3) add("V$i", "vsource", "g$i 0", "value" to steps(n, ms, order, i, 5)) }
            .add("U1", "ULN2003", "1B=g0 2B=g1 3B=g2 4B=g3 5B=0 6B=0 7B=0 GND=0 COM=v 1C=c0 2C=c1 3C=c2 4C=c3").add("M1", "stepper_28byj", "RED=v ORANGE=c0 YELLOW=c1 PINK=c2 BLUE=c3")
        val each = 360.0 / (4 * 8 * 63.684); val on = angle(small(full, 41, 2.0), "M1", 130.0, each); val back = angle(small(full.reversed(), 41, 2.0), "M1", 130.0, each); println("28BYJ-48: $on steps, backwards $back")
        // 40 steps, and before them the way from where the rotor stood to between the first two coils: 2.5 steps forwards or half a step back.
        near(-37.5, on, 0.01); near(39.5, back, 0.01)
        // Far too fast it does not follow.
        val fast = angle(small(full, 400, 0.2), "M1", 85.0, each); println("too fast: $fast"); assertTrue(abs(fast) < 200, "$fast")
        val b = Build("nema17"); listOf("A+", "A-", "B+", "B-").forEachIndexed { i, _ -> b.add("V$i", "vsource", "x$i 0", "value" to steps(41, 5.0, listOf("1010", "0110", "0101", "1001"), i)) }; b.add("M1", "stepper_nema17", "A+=y0 A-=x1 B+=y2 B-=x3"); for (i in listOf(0, 2)) { b.add("E$i", "vcvs", "z$i x${i + 1} x$i x${i + 1}", "value" to "11"); b.add("R$i", "resistor", "z$i y$i", "value" to "6") }
        val n = angle(b, "M1", 210.0, 1.8); println("NEMA 17: $n steps"); assertTrue(abs(abs(n) - 40) < 1.1, "$n"); tested("stepper_28byj", "stepper_nema17") }

    @Test fun `plugs and sockets leave their pins alone`() { val l = Build.lib.parts.values.filter { it.category == "Connectors" && it.fields.isEmpty() }; assertTrue(l.size > 25)
        for (d in l) { val t = d.terminals.map { it.v }; val b = Build(d.id.v).add("V1", "vsource", "v 0", "value" to "5").add("X1", d.id.v, t.joinToString(" ") { "$it=n$it" }); t.forEachIndexed { i, p -> b.add("R$i", "resistor", "v n$p", "value" to "10k") }; val o = b.run(".op"); for (p in t) near(5.0, o.v("n$p"), 1e-6, d.name); Tested.add(d.id.v) } }
}
