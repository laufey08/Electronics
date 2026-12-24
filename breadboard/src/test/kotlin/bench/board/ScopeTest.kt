package bench.board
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
}
