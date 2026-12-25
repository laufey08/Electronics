package bench.app

import android.app.Application
import android.os.Looper
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import bench.app.design.*
import bench.app.editor.*
import bench.model.*
import bench.schematic.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import kotlin.random.Random

/** Presses whatever can be pressed, types nonsense into whatever takes text, and taps and drags all over the screen. BENCH_USE=2000 makes it longer. */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [36], application = Application::class, qualifiers = TABLET)
class MonkeyTest {
    @get:Rule val rule = createComposeRule()
    /** FileProvider remembers its folders for the whole process, but every test here gets new ones. */ @Before fun forget() { androidx.core.content.FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.let { (it.get(null) as MutableMap<*, *>).clear() } }
    private fun use(id: String, face: Face, seed: Int) { val s = Services(ApplicationProvider.getApplicationContext(), engine); val m = EditorModel(s, Examples.all.first { it.id == id }.build(s.library).copy(id = "t$id")); m.face = face; val r = Random(seed + (System.getenv("BENCH_SEED")?.toInt() ?: 0)); var left = 0; val steps = ArrayDeque<String>()
        rule.mainClock.autoAdvance = false; rule.setContent { BenchTheme(Look(haptics = false)) { EditorScreen(m) { left++ } } }
        try { repeat(System.getenv("BENCH_USE")?.toInt() ?: 120) { n -> org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle(); rule.mainClock.advanceTimeBy(if (n % 5 == 0) 600 else 50)
            val all = rule.onAllNodes(SemanticsMatcher("can be used") { q -> SemanticsActions.OnClick in q.config || SemanticsActions.SetText in q.config || SemanticsActions.SetProgress in q.config || SemanticsActions.OnLongClick in q.config }); val nodes = all.fetchSemanticsNodes(); if (nodes.isEmpty()) return@repeat
            val i = r.nextInt(nodes.size); val q = nodes[i].config; val what = (q.getOrNull(SemanticsProperties.ContentDescription)?.joinToString() ?: "") + "|" + (q.getOrNull(SemanticsProperties.Text)?.joinToString { it.text } ?: ""); if (steps.size > 12) steps.removeFirst(); steps += "$n $what"
            try { when { SemanticsActions.SetText in q && r.nextInt(3) > 0 -> all[i].performSemanticsAction(SemanticsActions.SetText) { it(androidx.compose.ui.text.AnnotatedString(listOf("1k", "", "-1e99", "é{x}", "12", "\"", "0")[r.nextInt(7)])) }
                    SemanticsActions.SetProgress in q -> all[i].performSemanticsAction(SemanticsActions.SetProgress) { it(r.nextFloat() * 2 - 0.5f) }
                    SemanticsActions.OnLongClick in q && r.nextInt(3) == 0 -> all[i].performSemanticsAction(SemanticsActions.OnLongClick)
                    what.startsWith("Schematic") || what.startsWith("Breadboard,") || what.startsWith("Circuit board") -> all[i].performTouchInput { val a = Offset(r.nextFloat() * width, r.nextFloat() * height); if (r.nextBoolean()) click(a) else swipe(a, Offset(r.nextFloat() * width, r.nextFloat() * height), 200) }
                    SemanticsActions.OnClick in q -> all[i].performSemanticsAction(SemanticsActions.OnClick) }
                rule.mainClock.advanceTimeByFrame(); ProjectFile.check(m.project) }
            catch (e: AssertionError) { if ("Failed to perform" !in (e.message ?: "") && "no longer in the tree" !in (e.message ?: "") && "could not find" !in (e.message ?: "").lowercase()) throw AssertionError("after $steps", e) }
            catch (e: Throwable) { throw AssertionError("after $steps", e) } } }
        catch (e: Throwable) { throw if (e is AssertionError) e else AssertionError("after $steps", e) }
        rule.runOnIdle { m.close() }; println("$id: left the screen $left times, ${m.project.circuit.parts.size} parts") }

    @Test fun schematic() = use("ce", Face.SCHEMATIC, 1)
    @Test fun breadboard() = use("blink", Face.BOARD, 2)
    @Test fun pcb() = use("rc", Face.PCB, 3)
    @Test @Config(qualifiers = "w600dp-h900dp-port-mdpi") /* The layout of a phone. Below 600 dp a text field in a window never comes to rest in this test environment. */ fun phone() = use("counter", Face.SCHEMATIC, 4)
    @Test @Config(qualifiers = UPRIGHT) fun chip() = use("blink", Face.SCHEMATIC, 5)
    companion object { private val engine by lazy { HostEngine() } }
}
