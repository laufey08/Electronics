package bench.app

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import bench.app.design.*
import bench.app.editor.*
import bench.app.home.*
import bench.app.wave.View
import bench.library.PartLibrary
import bench.model.*
import bench.schematic.*
import bench.sim.*
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.io.File
import kotlin.test.assertEquals

/** Opens the real screens with the real simulator behind them and keeps a picture of each in build/screens. */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [36], application = Application::class, qualifiers = TABLET)
class ScreensTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var s: Services

    @Before fun start() { s = Services(ApplicationProvider.getApplicationContext(), engine) }
    private fun shot(name: String) { rule.waitForIdle(); rule.onAllNodes(isRoot()).onLast().captureRoboImage("build/screens/$name.png") }
    private fun show(look: Look = Look(ThemeChoice.LIGHT, haptics = false), content: @Composable () -> Unit) = rule.setContent { BenchTheme(look) { content() } }
    private fun example(id: String) = EditorModel(s, Examples.all.first { it.id == id }.build(s.library).copy(id = "t$id"))
    private fun EditorModel.go() { rule.runOnIdle { run() }; rule.waitUntil(60_000) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); running == null && (done.isNotEmpty() || problems.isNotEmpty()) }; assertEquals(emptyList(), problems.filter { it.fatal }); rule.waitForIdle(); Thread.sleep(300) }

    @Test fun home() { runBlocking { Examples.all.take(4).forEach { s.save(it.build(s.library).copy(id = it.id)) }; s.settings.folder("Semester 1", true) }; show { HomeScreen(s, {}, {}) }; rule.waitUntil(20_000) { rule.onAllNodesWithText("RC", true).fetchSemanticsNodes().isNotEmpty() }; Thread.sleep(2500); shot("home") }
    @Test fun editorTablet() { val m = example("ce"); show { EditorScreen(m) {} }; shot("editor"); m.go(); shot("editor-results"); rule.runOnIdle { m.wave.a = 1.2e-3; m.wave.b = 1.7e-3 }; shot("editor-cursors"); rule.runOnIdle { m.wave.view = View.SPECTRUM }; rule.waitForIdle(); Thread.sleep(800); shot("editor-spectrum") }
    @Test fun editorDark() { val m = example("filter"); show(Look(ThemeChoice.DARK, haptics = false)) { EditorScreen(m) {} }; m.go(); shot("editor-dark") }
    @Test @Config(qualifiers = PHONE) fun editorPhone() { val m = example("blink"); show { EditorScreen(m) {} }; shot("phone-editor"); m.go(); shot("phone-results") }
    @Test @Config(qualifiers = UPRIGHT) fun editorUpright() { val m = example("ce"); show { EditorScreen(m) {} }; shot("upright-editor"); m.go(); shot("upright-results") }
    @Test @Config(qualifiers = HALF) fun editorHalfScreen() { val m = example("ce"); show { EditorScreen(m) {} }; shot("half-editor"); m.go(); shot("half-results") }
    @Test fun selection() { val m = example("bridge"); show { EditorScreen(m) {} }; rule.runOnIdle { m.showPart("D1") }; shot("editor-selected"); rule.onNodeWithContentDescription("Analysis setup").performClick(); shot("setup") }
    @Test fun myParts() { val m = example("bridge"); val d = m.project.circuit.parts.values.first { it.refDes == "D1" }; runBlocking { s.keep(SavedPart.of(m.project, d, "t2", "Bench supply diode")) }; show { LibraryPanel(m) {} }; shot("my-parts"); runBlocking { s.forget(s.myParts.value.single()) } }
    @Test fun gallery() { show { GalleryScreen {} }; shot("gallery") }
    @Test fun settings() { show(Look(ThemeChoice.DARK, haptics = false)) { SettingsScreen(s, {}) {} }; shot("settings-dark") }

    @Test fun colours() { runBlocking { s.settings.setLook(Look(ThemeChoice.LIGHT, haptics = false, colours = Colours.presets.first { it.first == "Blueprint" }.second)) }; rule.setContent { ThemeScreen(s) {} }; rule.waitUntil(10_000) { rule.onAllNodesWithText("Ready-made").fetchSemanticsNodes().isNotEmpty() }; shot("colours"); rule.onNodeWithText("Plum").performClick(); shot("colours-plum")
        rule.waitUntil(10_000) { runBlocking { s.settings.look.first().colours } == Colours.presets.first { it.first == "Plum" }.second } }
    @Test fun midnight() { show(Look(ThemeChoice.DARK, haptics = false, colours = Colours.presets.last().second)) { EditorScreen(example("bridge")) {} }; shot("editor-midnight") }

    companion object { private val engine by lazy { HostEngine() } }
}
/** The Xiaomi Pad 7: 3200 x 2136 pixels, 3:2. Its default scale is taken as 2.5; the user can change it. */
const val TABLET = "w1280dp-h854dp-land-mdpi"; const val UPRIGHT = "w854dp-h1280dp-port-mdpi"; const val HALF = "w636dp-h854dp-port-mdpi"; const val PHONE = "w393dp-h851dp-port-xhdpi"

/** The desktop build of the same engine, in this process instead of the app's ":sim" process. */
class HostEngine : DeckRunner { private val e by lazy { System.loadLibrary("benchsim"); SpiceEngine(File(System.getProperty("bench.codemodels")!!).listFiles()!!.filter { it.name.endsWith(".so") && it.name.startsWith("libcm_") || it.name.endsWith(".cm") }.map { it.path }.sorted()) }
    override fun run(lines: List<String>, commands: List<String>, ltspice: Boolean) = synchronized(this) { e.run(lines, commands, ltspice) } }
