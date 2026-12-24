package bench.sim
import bench.model.ParamScope
import kotlin.test.*

class FormsTest {
    @Test fun `every form writes a command that reads back the same and that the engine side accepts`() {
        for (f in AnalysisForm.all) { val d = f.fields.associate { it.key to it.default }; val c = f.command(d); assertEquals(d, f.read(c), c); if (f.kind != "op") Commands.forEngine(c, ParamScope(emptyList())); assertSame(f, AnalysisForm.of(c)) }
        val t = AnalysisForm.all[0]; for (v in listOf(mapOf("stop" to "5m", "start" to "1m", "max" to "", "uic" to "yes"), mapOf("stop" to "5m", "start" to "", "max" to "1u", "uic" to "no"))) assertEquals(v, t.read(t.command(v)))
    }
    @Test fun `a command the form cannot show is left alone`() { assertNull(AnalysisForm.all[0].read(".tran 1u 5m")); assertNull(AnalysisForm.of(".ac")!!.read(".ac wrong 1 2 3")); assertNull(AnalysisForm.of(".nonsense 1")) }
}
class DecimateTest {
    @Test fun `a one-sample glitch in a million points survives`() {
        val n = 1_000_000; val x = DoubleArray(n) { it.toDouble() }; val y = DoubleArray(n); y[777_777] = 5.0; y[123_456] = -3.0
        val d = Decimate.columns(x, y, 0.0, n - 1.0, 1000); val v = d.filterIndexed { i, _ -> i % 2 == 1 }; assertTrue(5.0 in v && -3.0 in v); assertTrue(d.size <= 1002 * 8)
        val xs = d.filterIndexed { i, _ -> i % 2 == 0 }; assertEquals(xs.sorted(), xs)
    }
    @Test fun `zoomed in, the real points are used and the line leaves the screen`() { val d = Decimate.columns(DoubleArray(100) { it.toDouble() }, DoubleArray(100) { it * 2.0 }, 10.5, 12.5, 500); assertEquals(listOf(10.0, 20.0, 11.0, 22.0, 12.0, 24.0, 13.0, 26.0), d.toList()) }
    @Test fun ticks() { assertEquals(listOf(-400.0, -200.0, 0.0, 200.0, 400.0), Ticks.linear(-480.0, 490.0, 4)); assertEquals(listOf(0.0, 2.0, 4.0, 6.0, 8.0, 10.0), Ticks.linear(0.0, 10.0, 5)); assertEquals(listOf(1.0, 10.0, 100.0), Ticks.log(1.0, 100.0).first) }
}
