package bench.schematic
import kotlin.math.abs
import kotlin.test.*
class SignalTest {
    @Test fun `every setting survives being written and read`() { for (w in Waveform.entries) for (f in listOf(0.5, 50.0, 1000.0, 2.5e6)) for (d in listOf(0.1, 0.25, 0.8)) { val s = Signal(w, 1.25, 2.5, f, d); val r = assertNotNull(Signal.of(s.text()), s.text()); assertEquals(w, r.shape, s.text()); assertEquals(1.25, r.level, 1e-4)
        if (w != Waveform.DC) { assertEquals(2.5, r.swing, 1e-4); assertTrue(abs(r.hertz / f - 1) < 1e-4, "${s.text()} gives ${r.hertz}") }; if (w == Waveform.PULSE) assertEquals(d, r.duty, 0.002) } }
    @Test fun `the text is what SPICE expects`() { assertEquals("5", Signal(Waveform.DC, 5.0).text()); assertEquals("SINE(0 1 1k)", Signal(Waveform.SINE).text()); assertTrue(Signal(Waveform.SINE, hertz = 2e6).text().endsWith("2Meg)")); assertEquals("PULSE(0 5 0 1u 1u 499u 1m)", Signal(Waveform.SQUARE, 2.5, 2.5).text()) }
    @Test fun `the examples open in the panel and fancy text does not`() { assertEquals(Waveform.SQUARE, Signal.of("PULSE(0 1 0 1u 1u 5m 10m)")!!.shape); assertEquals(Waveform.SINE, Signal.of("SINE(0 2m 1k)")!!.shape); assertNull(Signal.of("PWL(0 0 1 5)")); assertNull(Signal.of("PULSE(0 5 1u 5n 5n 1u 2u)"), "it starts late"); assertNull(Signal.of("{Vcc}")) }
    @Test fun `turning the switch keeps the top voltage`() { val s = Signal(Waveform.DC, 5.0).to(Waveform.SQUARE); assertEquals(2.5, s.level); assertEquals(2.5, s.swing); assertEquals(5.0, s.to(Waveform.DC).level); assertEquals(1.0, Signal(Waveform.DC, 0.0).to(Waveform.SINE).swing) }
}
