package bench.board
import bench.sim.*
import kotlin.math.*
import kotlin.random.Random
import kotlin.test.*

class ScopeTest {
    private fun fill(s: Scope, end: Double, f: List<(Double) -> Double>, step: Double = 1e-5) { val r = Random(1); var t = 0.0; while (t < end) { s.add(t) { f.getOrNull(it)?.invoke(t)?.toFloat() ?: Float.NaN }; t += step * (0.5 + r.nextDouble()) } }
    private val sine = { t: Double -> 2 + 3 * sin(2 * PI * 440 * t) }

    @Test fun `the picture stands still on the edge and the numbers are right`() { val s = Scope(); fill(s, 0.1, listOf(sine, { 5.0 })); val set = ScopeSet(level = 2.0); val c = s.sweep(set)!!; assertTrue(c.triggered)
        fun near(t: Double, ch: Int) = c.v[ch]!![c.t.indices.minBy { abs(c.t[it] - t) }]
        assertEquals(2f, near(0.0, 0), 0.15f); assertTrue(near(2e-4, 0) > 2.8f, "rising"); assertTrue(c.t.first() <= -set.window / 2 && c.t.last() >= set.window / 2)
        val m = Scope.measure(c, 0)!!; assertEquals(440.0, m.hertz, 0.5); assertEquals(6.0, m.swing, 0.01); assertEquals(2.0, m.mean, 0.02); assertEquals(sqrt(4 + 4.5), m.rms, 0.02); val d = Scope.measure(c, 1)!!; assertEquals(5.0, d.mean, 1e-6); assertTrue(d.hertz.isNaN()); assertNull(c.v[2])
        val f = s.sweep(set.copy(edge = Edge.FALLING))!!; assertTrue(f.v[0]!![f.t.indices.minBy { abs(f.t[it] - 2e-4) }] < 1.2f) }

    @Test fun `without an edge auto still shows, normal waits, once stays`() { val s = Scope(); fill(s, 0.05, listOf({ 1.0 })); assertNull(s.sweep(ScopeSet(level = 3.0, sweep = Repeat.NORMAL))); assertFalse(s.sweep(ScopeSet(level = 3.0))!!.triggered)
        val o = Scope(); fill(o, 0.05, listOf(sine)); val one = ScopeSet(level = 2.0, sweep = Repeat.SINGLE); val c = o.sweep(one); assertTrue(o.held); o.add(0.2) { 0f }; assertSame(c, o.sweep(one)); o.arm(); assertFalse(o.held) }

    @Test fun `the picture moves sideways through what was recorded and never runs empty`() { val s = Scope(); fill(s, 0.1, listOf(sine)); val set = ScopeSet(level = 2.0); s.sweep(set); val r = s.reach(set); assertTrue(r.start < -0.05 && r.endInclusive > 0.04, "$r")
        for (d in listOf(r.start, -0.02, -0.003, 0.004, 0.02, r.endInclusive, -5.0, 5.0)) { val c = s.sweep(set.copy(delay = d))!!; assertTrue(c.t.first() <= c.delay - set.window / 2 + 2e-5 && c.t.last() >= c.delay + set.window / 2 - 2e-5, "$d: ${c.t.first()} ${c.t.last()} ${c.delay}"); if (abs(d) < 0.03) { assertTrue(c.triggered, "$d"); assertEquals(d, c.delay) } }
        val one = set.copy(sweep = Repeat.SINGLE); val c = s.sweep(one)!!; val m = s.sweep(one.copy(delay = -0.01))!!; assertTrue(s.held); assertEquals(c.zero, m.zero); assertEquals(-0.01, m.delay) }
    @Test fun `a trace cannot be pushed off the screen, and one that is off says where`() { val k = Channel(); val m = Measured(4.0, 6.0, 5.0, 5.1, 100.0); assertEquals(1, Scope.out(k.copy(volts = 0.5), m)); assertEquals(0, Scope.out(k.copy(volts = 2.0), m)); assertEquals(-1, Scope.out(k.copy(shift = -20.0), m)); assertEquals(0, Scope.out(k.copy(volts = 0.5, ac = true), m))
        val low = k.copy(shift = -3.0); assertEquals(-0.5, Scope.shift(low, m, 8.0)); assertEquals(-9.5, Scope.shift(low, m, -50.0)); val far = k.copy(volts = 0.1); assertEquals(0.0, Scope.shift(far, m, 3.0), "already above: only back"); assertEquals(-5.0, Scope.shift(far, m, -5.0)) }
    @Test fun `with the ground clip a channel is measured from there, also afterwards`() { val s = Scope(); fill(s, 0.05, listOf({ t -> sine(t) + 100 }, { 1.0 }, { Double.NaN }, { Double.NaN }, { 100.0 })); val c = s.sweep(ScopeSet(level = 2.0, clip = true))!!; assertTrue(c.triggered); val m = Scope.measure(c, 0)!!; assertEquals(2.0, m.mean, 0.03); assertEquals(-99.0, Scope.measure(c, 1)!!.mean, 1e-3)
        assertEquals(102.0, Scope.measure(s.sweep(ScopeSet(level = 102.0))!!, 0)!!.mean, 0.03); val none = Scope(); fill(none, 0.05, listOf(sine)); assertNull(none.sweep(ScopeSet(clip = true))!!.v[0], "a clip in the air measures nothing") }

    @Test fun `ripple does not trigger`() { val s = Scope(); fill(s, 0.1, listOf({ t -> (if ((t * 100) % 1 < 0.5) 5.0 else 0.0) + 0.05 * sin(2 * PI * 20000 * t) })); val c = s.sweep(ScopeSet(level = 5.0))!!; val x = c.zero * 100 % 1; assertTrue(x < 0.02 || x > 0.98, "$x") }

    @Test fun `auto fits every channel on the screen`() { val s = Scope(); fill(s, 0.2, listOf(sine, { t -> 0.02 * sin(2 * PI * 440 * t) })); val c = s.sweep(ScopeSet())!!; val a = Scope.auto(ScopeSet(), List(4) { Scope.measure(c, it) }); assertEquals(1e-3, a.time)
        for (ch in 0..1) { val y = s.sweep(a)!!.v[ch]!!; val k = a.channels[ch]; assertTrue(y.all { it / k.volts + k.shift in -4.0..4.0 }, "$k") } }

    @Test fun `a new run starts a new recording`() { val s = Scope(); fill(s, 0.05, listOf(sine)); s.add(0.0) { 0f }; assertEquals(0.0, s.last) }
    @Test fun `tally weighs steps by their length`() { val t = Tally(); t.add(0.0, 0.0); t.add(3.0, 1.0); t.add(4.0, 5.0); assertEquals(2.0, t.mean); assertEquals(sqrt(3.0), t.ripple, 1e-9) }

    // ---- What a bench instrument tells about a wave ----
    private fun pulse(t: Double): Double { val x = (t * 1000).mod(1.0); return if (x < 0.05) x / 0.05 * 4 else if (x < 0.3) 4.0 else if (x < 0.4) 4 - (x - 0.3) / 0.1 * 4 else 0.0 } // 1 kHz, up in 50 µs, down in 100 µs
    @Test fun `every number of a pulse agrees with its drawing`() { val s = Scope(); fill(s, 0.05, listOf(::pulse), 1e-6); val m = Scope.measure(s.sweep(ScopeSet(level = 2.0))!!, 0)!!; fun say(g: Gauge, x: Double, by: Double) = assertEquals(x, g.of(m, null), by, g.name)
        say(Gauge.FREQUENCY, 1000.0, 0.5); say(Gauge.PERIOD, 1e-3, 1e-6); say(Gauge.PP, 4.0, 1e-3); say(Gauge.TOP, 4.0, 0.03); say(Gauge.BASE, 0.0, 0.03); say(Gauge.RISE, 40e-6, 1e-6); say(Gauge.FALL, 80e-6, 2e-6)
        say(Gauge.PLUS, 0.325e-3, 1e-6); say(Gauge.MINUS, 0.675e-3, 1e-6); say(Gauge.DUTY, 32.5, 0.1); say(Gauge.MEAN, 1.3, 0.01); say(Gauge.RMS, 4 * sqrt(0.25 + 0.05 / 3 + 0.1 / 3), 0.01); say(Gauge.OVER, 0.0, 0.8); say(Gauge.AREA, 1.3 * 0.01, 1e-4)
        say(Gauge.MID, 2.0, 0.03); say(Gauge.SLEW_UP, 80e3, 2e3); say(Gauge.SLEW_DOWN, -40e3, 1e3); say(Gauge.DUTY_LOW, 67.5, 0.1); say(Gauge.CREST, 4 / m.rms, 1e-3); say(Gauge.CYCLE, 1.3e-3, 1e-5); say(Gauge.RISES, 10.0, 1.0); say(Gauge.FALLS, 10.0, 1.0); assertEquals(m.high, 4.0, 0.01); assertTrue(m.highAt > -5.1e-3 && m.highAt < 5.1e-3)
        assertEquals("80 kV/s", Gauge.SLEW_UP.say(Measured(0.0, 10.0, 5.0, 5.0, Double.NaN, rise = 1e-4), "V")); assertEquals("—", Gauge.PHASE.say(m, "V")); for (g in Gauge.entries) assertTrue(g.say(m, "V", m) != "—", g.name)
        assertEquals("Vpp", Gauge.PP.name("V")); assertEquals("Ipp", Gauge.PP.name("A")); assertEquals("32.5 %", Gauge.DUTY.say(m, "V")); assertEquals("—", Gauge.RISE.say(Measured(5.0, 5.0, 5.0, 5.0, Double.NaN), "V")) }
    @Test fun `ringing counts as overshoot, not as the top`() { val s = Scope(); fill(s, 0.05, listOf({ t -> val x = (t * 100).mod(1.0) / 100; if (x < 5e-3) 5 * (1 - exp(-x / 2e-4) * cos(2 * PI * 5000 * x)) else 5 * exp(-(x - 5e-3) / 2e-4) * cos(2 * PI * 5000 * (x - 5e-3)) }), 1e-6); val m = Scope.measure(s.sweep(ScopeSet(time = 2e-3, level = 2.5))!!, 0)!!
        assertEquals(5.0, m.top, 0.05); assertEquals(0.0, m.base, 0.05); assertEquals(5 * (1 + exp(-1e-4 / 2e-4)), m.high, 0.1); assertEquals(100.0, m.hertz, 0.1) }
    @Test fun `one channel tells how much later another comes`() { val s = Scope(); fill(s, 0.05, listOf({ t -> sin(2 * PI * 500 * t) }, { t -> sin(2 * PI * 500 * t - PI / 3) }), 2e-6); val c = s.sweep(ScopeSet())!!; val (d, deg) = Scope.measure(c, 0)!!.lag(Scope.measure(c, 1)!!)!!; assertEquals(1 / 500.0 / 6, d, 2e-6); assertEquals(60.0, deg, 0.4) }
    @Test fun `formulas are traces like the others`() { val s = Scope(); fill(s, 0.05, listOf({ t -> 3 * sin(2 * PI * 500 * t) }, { 1.0 }, { t -> 0.002 * sin(2 * PI * 500 * t) }), 2e-6)
        val set = ScopeSet(channels = List(4) { Channel(amps = it == 2, on = it != 1) } + listOf("CH1-CH2", "CH1*CH3", "ch1/ch3", "integ(CH1)", "CH1+CH4").map { Channel(math = it) }); val c = s.sweep(set)!!; fun m(i: Int) = Scope.measure(c, 4 + i)!!
        assertNull(c.v[1], "a hidden channel still counts in a formula"); assertEquals(-1.0, m(0).mean, 0.01); assertEquals(6.0, m(0).swing, 0.01); assertEquals(3 * 0.002 / 2, m(1).mean, 1e-5); assertEquals(1000.0, m(1).hertz, 1.0); assertEquals(3 / (PI * 500), m(3).swing, 1e-5); assertTrue("CH4" in c.wrong.getValue(8)); assertNull(c.v[8])
        assertEquals(listOf("V", "V", "A", "V", "V", "W", "Ω", "Vs", "V"), set.channels.indices.map(set::unit)); assertEquals("M2", set.name(5)); assertNull(Scope.check("lp(CH1-CH2, 1k)")); assertNotNull(Scope.check("CH1-")); assertNotNull(Scope.check("CH7")) }
    @Test fun `filters let through what they should`() { val s = Scope(); fill(s, 0.1, listOf({ t -> 2 + sin(2 * PI * 1000 * t) }), 1e-6); val c = s.sweep(ScopeSet(time = 5e-3, level = 2.0, channels = List(4) { Channel() } + Channel(math = "lp(CH1,1k)") + Channel(math = "hp(CH1,1k)")))!!
        assertEquals(2 / sqrt(2.0), Scope.measure(c, 4)!!.swing, 0.4); assertEquals(0.0, Scope.measure(c, 5)!!.mean, 0.05) }
    @Test fun `a pulse is caught by how long it lasts`() { val s = Scope(); fill(s, 0.05, listOf({ t -> if (t in 0.02..0.0201 || (t * 100).mod(1.0) in 0.3..0.7) 5.0 else 0.0 }), 2e-6)
        val short = s.sweep(ScopeSet(level = 2.5, edge = Edge.RISING, pulse = Pulse.SHORTER, than = 1e-3))!!; assertTrue(short.triggered); assertEquals(0.0201, short.zero, 1e-5); val long = s.sweep(ScopeSet(level = 2.5, pulse = Pulse.LONGER, than = 1e-3, sweep = Repeat.NORMAL))!!; assertEquals(0.7, (long.zero * 100).mod(1.0), 0.01)
        assertTrue(s.sweep(ScopeSet(level = 2.5, edge = Edge.BOTH))!!.triggered) }
    @Test fun `held means nothing is overwritten, and the time scale can still change`() { val s = Scope(1000); fill(s, 0.01, listOf(sine)); val a = s.sweep(ScopeSet(time = 1e-4, level = 2.0))!!; s.hold(); fill(s, 1.0, listOf({ 0.0 })); val b = s.sweep(ScopeSet(time = 5e-4, level = 2.0))!!; assertEquals(a.zero, b.zero); assertTrue(b.t.size > a.t.size * 3); assertEquals(6.0, Scope.measure(b, 0)!!.swing, 0.05); s.arm(); s.add(2.0) { 0f }; assertEquals(2.0, s.last) }
    @Test fun `the spectrum finds the tones and their size`() { val s = Scope(); fill(s, 0.2, listOf({ t -> 1 + 2 * sin(2 * PI * 1010 * t) + 0.5 * sin(2 * PI * 3030 * t) }), 5e-6); val c = s.sweep(ScopeSet(time = 5e-3, level = 1.0))!!; for (w in Fourier.Window.entries - Fourier.Window.RECTANGULAR) { val t = Scope.tones(Scope.spectrum(c, 0, w)!!, w)
        assertEquals(2, t.count { it.second > 0.05 }, "$t"); assertEquals(1010.0, t[0].first, 1.0); assertEquals(2.0, t[0].second, 0.06); assertEquals(3030.0, t[1].first, 1.0); assertEquals(0.5, t[1].second, 0.02) } }
}
