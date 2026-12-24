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

    @Test fun `ripple does not trigger`() { val s = Scope(); fill(s, 0.1, listOf({ t -> (if ((t * 100) % 1 < 0.5) 5.0 else 0.0) + 0.05 * sin(2 * PI * 20000 * t) })); val c = s.sweep(ScopeSet(level = 5.0))!!; val x = c.zero * 100 % 1; assertTrue(x < 0.02 || x > 0.98, "$x") }

    @Test fun `auto fits every channel on the screen`() { val s = Scope(); fill(s, 0.2, listOf(sine, { t -> 0.02 * sin(2 * PI * 440 * t) })); val c = s.sweep(ScopeSet())!!; val a = Scope.auto(ScopeSet(), List(4) { Scope.measure(c, it) }); assertEquals(1e-3, a.time)
        for (ch in 0..1) { val y = s.sweep(a)!!.v[ch]!!; val k = a.channels[ch]; assertTrue(y.all { it / k.volts + k.shift in -4.0..4.0 }, "$k") } }

    @Test fun `a new run starts a new recording`() { val s = Scope(); fill(s, 0.05, listOf(sine)); s.add(0.0) { 0f }; assertEquals(0.0, s.last) }
    @Test fun `tally weighs steps by their length`() { val t = Tally(); t.add(0.0, 0.0); t.add(3.0, 1.0); t.add(4.0, 5.0); assertEquals(2.0, t.mean); assertEquals(sqrt(3.0), t.ripple, 1e-9) }
}
