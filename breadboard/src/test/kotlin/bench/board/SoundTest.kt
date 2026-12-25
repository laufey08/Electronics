package bench.board

import kotlin.math.*
import kotlin.test.*

class SoundTest {
    @Test fun `the pitch is found, followed and lost again`() { val p = Pitch(); var t = 0.0; fun play(f: Double, s: Double, x: (Double) -> Double) { val t0 = t; while (t < t0 + s) { p.add(t, x((t - t0) * f % 1)); t += 7e-6 } }
        assertEquals(0.0, p.hertz); play(440.0, 0.1) { if (it < 0.5) 0.02 else 0.0 }; assertEquals(440.0, p.hertz, 1.0); play(523.25, 0.1) { sin(2 * PI * it) * 0.01 + 0.3 }; assertEquals(523.25, p.hertz, 1.0)
        play(4000.0, 0.1) { if (it < 0.1) 5.0 else 0.0 }; assertEquals(4000.0, p.hertz, 20.0); play(1.0, 0.2) { 5.0 }; assertEquals(0.0, p.hertz) }
    @Test fun `the mixer plays the pitch it was given and does not click`() { val m = Mixer(48000); val b = ShortArray(48000); assertFalse(m.fill(b)); m.set(mapOf(1 to (440.0 to 1.0))); assertTrue(m.fill(b)); assertEquals(440, (1 until b.size).count { b[it - 1] < 0 && b[it] >= 0 }, "rises through zero in a second")
        assertTrue(b.max() in 8000..12000); val jump = (1 until b.size).maxOf { abs(b[it] - b[it - 1]) }; assertTrue(jump < 2500, "$jump"); m.set(emptyMap()); assertFalse(m.fill(b)); assertEquals(0, b.last().toInt()); m.set(mapOf(1 to (3.0 to 1.0))); assertFalse(m.fill(b)) }
}
