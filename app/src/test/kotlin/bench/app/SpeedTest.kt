package bench.app

import android.app.Application
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.*
import androidx.test.core.app.ApplicationProvider
import bench.app.board.*
import bench.app.editor.*
import bench.board.*
import bench.model.*
import bench.schematic.*
import kotlinx.coroutines.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import kotlin.test.*

/** What the app has to work out for every picture of a running bench. */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [36], application = Application::class, qualifiers = TABLET)
class SpeedTest {
    @Test fun `a running bench leaves time for its picture`() { val out = ArrayList<String>(); val slow = ArrayList<String>()
        for (id in listOf("motor", "counter", "mic")) { val s = Services(ApplicationProvider.getApplicationContext(), engine); val lib = s.library
            val p = Builder(lib).all(Examples.all.first { it.id == id }.build(lib).withNets(lib)); val m = EditorModel(s, p); m.face = Face.BOARD; val b = BoardModel(m); b.orbit = b.orbit.copy(w = 3048f, h = 2032f); val (lo, hi) = b.extent; b.orbit = b.orbit.fit(lo, hi, 0f, 0f, 0f, 0f)
            var pictures = 0; var spent = 0L; var at = 0L; b.live.power()
            runBlocking { withTimeoutOrNull(4000) { b.live.run { val now = System.nanoTime(); if (at != 0L) { spent += now - at; pictures++ }; Snapshot.sendApplyNotifications(); delay(8); at = System.nanoTime(); if (pictures == 200) { val w = b.live.march!!; val l = b.live.looks
                fun ms(n: Int, f: () -> Unit): Double { repeat(20) { f() }; val t = System.nanoTime(); repeat(n) { f() }; return (System.nanoTime() - t) / 1e6 / n }
                val scene = ms(60) { b.shown(0, 1, 2) }; val o = b.orbit; val d = CanvasDrawScope(); val size = Size(3048f, 2032f)
                val flow = ms(100) { val pic = android.graphics.Picture(); d.draw(Density(2.6f), LayoutDirection.Ltr, Canvas(pic.beginRecording(3048, 2032)), size) { current(w, b.live.look, { q -> o.screen(q)?.let { Offset(it.x, it.y) } }) { Vein(4f, 1f) } }; pic.endRecording() }
                val rest = spent / 1e6 / pictures; out += "%-8s pieces %.2f ms, current %.2f ms (%d ways), the circuit %.2f ms".format(id, scene, flow, w.flow.paths.size, rest); if (scene + flow + rest > 12) slow += id; at = System.nanoTime() } } } } }
        java.io.File("build/speed.txt").writeText(out.joinToString("\n")); println(out.joinToString("\n")); assertEquals(3, out.size); assertEquals(emptyList(), slow, out.joinToString()) }
    companion object { private val engine by lazy { HostEngine() } }
}
