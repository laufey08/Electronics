package bench.app

import androidx.compose.ui.graphics.*
import bench.app.design.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.*

@RunWith(RobolectricTestRunner::class) @Config(sdk = [36], application = android.app.Application::class)
class ColoursTest {
    @Test fun `every mix stays readable in light and dark`() { var n = 0
        for (dark in listOf(false, true)) for (h in 0..350 step 25) for (st in listOf(0, 50, 100)) for (ch in listOf(0, 60, 120, 240, 300)) for (cs in listOf(0, 100)) for (b in listOf(0, 50, 100)) { val c = Colours(h, st, ch, cs, b, (h + 90) % 360, st); val p = c.palette(dark); n++
            for ((name, x) in listOf("ink" to p.ink, "ink2" to p.ink2, "accent" to p.accent, "select" to p.select, "danger" to p.danger, "warn" to p.warn, "wire" to p.wire, "symbol" to p.symbol, "pin" to p.pin, "net" to p.net) + p.traces.map { "trace" to it }) for (bg in listOf(p.mat, p.surface, p.field, p.group)) assertTrue(Colours.contrast(x, bg) >= 4.4f, "$name ${Colours.contrast(x, bg)} dark=$dark $c")
            assertTrue(Colours.contrast(p.onAccent, p.accent) >= 4.4f, "onAccent $c"); if (st > 20) { assertNotEquals(p.select, p.accent); assertNotEquals(p.select, p.wire) } }
        assertEquals(2700, n) }
    @Test fun `colours survive saving, and damaged settings are ignored`() { for ((_, c) in Colours.presets) assertEquals(c, Colours.load(c?.save())); for (bad in listOf("", "1,2", "a,b,c,d,e,f,g", "400,0,0,0,0,0,0", "1,2,3,4,5,6,700")) assertNull(Colours.load(bad)) }
}
