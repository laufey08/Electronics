package bench.app

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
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
import kotlin.test.assertTrue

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
    private fun bench(id: String) = example(id).also { m -> val ed = bench.board.BoardEditor(s.library); m.edit("Board") { ed.addBoard(it, BoardType.HALF) }; m.face = Face.BOARD; val p = m.project.circuit.parts.values.first { it.definition.v == "resistor" }; m.edit("Place") { ed.place(it, bench.board.Placer(it, s.library).find(p, 6f, 9f, 0)!!) }; m.selection = setOf(Item.Sym(p.id, 0)) }
    @Test fun boardTablet() { val m = bench("blink"); show { EditorScreen(m) {} }; shot("board"); rule.onNodeWithContentDescription("Jumper wire").performClick(); shot("board-wire") }
    @Test @Config(qualifiers = UPRIGHT) fun boardUpright() { val m = bench("blink"); show { EditorScreen(m) {} }; shot("board-upright") }
    @Test @Config(qualifiers = PHONE) fun boardPhone() { val m = bench("blink"); show { EditorScreen(m) {} }; shot("board-phone"); rule.onNodeWithContentDescription("Add a part").performClick(); shot("board-phone-library") }
    @Test fun boardEmpty() { val m = example("blink").also { it.face = Face.BOARD }; show { EditorScreen(m) {} }; shot("board-empty"); rule.onNodeWithText("Half size, 400 holes").performClick(); rule.waitForIdle(); rule.onNodeWithText("Start with a breadboard").assertDoesNotExist() }
    @Test fun myParts() { val m = example("bridge"); val d = m.project.circuit.parts.values.first { it.refDes == "D1" }; runBlocking { s.keep(SavedPart.of(m.project, d, "t2", "Bench supply diode")) }; show { LibraryPanel(m) {} }; shot("my-parts"); runBlocking { s.forget(s.myParts.value.single()) } }
    @Test fun libraryIcons() { val m = example("bridge"); show { EditorScreen(m) {} }; rule.onNodeWithContentDescription("Show library").performClick(); shot("library"); rule.onAllNodesWithText("Passive")[0].performClick(); shot("library-inside") }
    @Test fun knobs() { var p = Project("k", "Dimmer"); val e = Editor(s.library); fun put(d: String, x: Int, y: Int, rot: Int = 0, v: String? = null) { p = e.place(p, PartDefId(d), Placement(Pt(x, y), rot), values = v?.let { mapOf("value" to it) }.orEmpty()).first }
        put("vsource", -10, 0, v = "5"); put("potentiometer", 6, 0, v = "10k"); put("switch", 20, 0); put("ldr", 34, 0); p = e.wire(p, listOf(Pt(-10, -3), Pt(-10, -8), Pt(6, -8), Pt(6, -3))); put("led_blue", -2, -8, 3); p = e.label(p, Pt(-10, 3), GROUND, LabelKind.GROUND); p = e.label(p, Pt(6, 3), GROUND, LabelKind.GROUND)
        val m = EditorModel(s, p.withNets(s.library)); m.command = ".op"; show(Look(ThemeChoice.DARK, haptics = false)) { EditorScreen(m) {} }; m.go(); rule.runOnIdle { m.showPart("RV1") }; shot("knobs") }
    @Test fun overlaps() { var p = Project("o", "Laid over each other"); val e = Editor(s.library); fun put(d: String, x: Int, y: Int, rot: Int = 0) { val t = PartDefId(d); p = e.place(p, t, e.onto(p, t, Placement(Pt(x, y), rot), Sheet.ROOT)).first }; fun w(vararg c: Int) { p = e.wire(p, c.toList().chunked(2).map { Pt(it[0], it[1]) }) }
        w(-20, -12, 20, -12); put("resistor", -10, -11); put("led_blue", 0, -12); put("capacitor", 10, -13, 1)
        put("inductor", -10, 0, 3); put("resistor", 6, 0); w(-20, 0, 20, 0); w(-20, 12, 20, 12); put("74HC00", 0, 13)
        show(Look(ThemeChoice.DARK, haptics = false)) { EditorScreen(EditorModel(s, p.withNets(s.library))) {} }; shot("overlaps") }
    @Test fun resultsPlaces() { runBlocking { s.settings.setResultsPlace(Place()) }; val m = example("filter"); m.go(); show { EditorScreen(m) {} }; fun to(name: String) { rule.onNodeWithContentDescription("Move the results").performClick(); rule.onNodeWithText(name).performClick(); rule.waitForIdle() }
        to("On the right"); shot("results-right"); to("On the left"); shot("results-left"); to("In a floating window"); shot("results-float")
        val bar = rule.onNodeWithContentDescription("Move the results window"); val was = bar.getBoundsInRoot().left; bar.performTouchInput { down(center); repeat(6) { moveBy(Offset(-40f, 10f)) }; up() }; rule.waitForIdle(); assertTrue(bar.getBoundsInRoot().left < was)
        val corner = rule.onNodeWithContentDescription("Resize the results window"); val x = bar.getBoundsInRoot(); corner.performTouchInput { down(center); repeat(6) { moveBy(Offset(20f, 10f)) }; up() }; rule.waitForIdle(); val y = bar.getBoundsInRoot(); assertTrue(y.right - y.left > x.right - x.left && kotlin.math.abs((y.left - x.left).value) < 2f, "$x $y")
        rule.waitUntil(5000) { runBlocking { s.settings.resultsPlace.first().let { it.dock == Dock.FLOAT && it.w > 0.45f } } }; to("At the bottom") }
    /** Held upright, the results must still leave the circuit in view, and go to a side or into a window. */
    @Test @Config(qualifiers = UPRIGHT) fun resultsUpright() { runBlocking { s.settings.setResultsPlace(Place()) }; val m = example("filter"); m.go(); show { EditorScreen(m) {} }; fun to(name: String) { rule.onNodeWithContentDescription("Move the results").performClick(); rule.onNodeWithText(name).performClick(); rule.waitForIdle() }
        val grip = rule.onNodeWithContentDescription("Resize results"); val was = grip.getBoundsInRoot().top; assertTrue(was.value > 400f, "the circuit is hidden"); grip.performTouchInput { down(center); repeat(6) { moveBy(Offset(0f, 40f)) }; up() }; rule.waitForIdle(); assertTrue(grip.getBoundsInRoot().top > was + 150.dp); shot("upright-bottom")
        to("On the right"); shot("upright-right"); to("In a floating window"); shot("upright-float"); to("At the bottom") }
    @Test @Config(qualifiers = PHONE) fun resultsPhone() { runBlocking { s.settings.setResultsPlace(Place()) }; val m = example("filter"); m.go(); show { EditorScreen(m) {} }; assertTrue(rule.onNodeWithContentDescription("Resize results").getBoundsInRoot().top.value > 300f); rule.onNodeWithContentDescription("Move the results").performClick(); rule.onNodeWithText("On the right").assertDoesNotExist(); rule.onNodeWithText("In a floating window").performClick(); rule.waitForIdle(); shot("phone-float")
        rule.onNodeWithContentDescription("Close results").performClick(); rule.waitForIdle(); rule.onNodeWithText("Show results").performClick(); rule.waitForIdle(); rule.onNodeWithContentDescription("Close results").assertExists() }
    @Test fun gallery() { show { GalleryScreen {} }; shot("gallery") }
    @Test fun settings() { show(Look(ThemeChoice.DARK, haptics = false)) { SettingsScreen(s, {}) {} }; shot("settings-dark") }

    @Test fun colours() { runBlocking { s.settings.setLook(Look(ThemeChoice.LIGHT, haptics = false, colours = Colours.presets.first { it.first == "Blueprint" }.second)) }; rule.setContent { ThemeScreen(s) {} }; rule.waitUntil(10_000) { rule.onAllNodesWithText("Ready-made").fetchSemanticsNodes().isNotEmpty() }; shot("colours"); rule.onNodeWithText("Plum").performClick(); shot("colours-plum")
        rule.waitUntil(10_000) { runBlocking { s.settings.look.first().colours } == Colours.presets.first { it.first == "Plum" }.second } }
    @Test fun midnight() { show(Look(ThemeChoice.DARK, haptics = false, colours = Colours.presets.last().second)) { EditorScreen(example("bridge")) {} }; shot("editor-midnight") }

    companion object { private val engine by lazy { HostEngine() } }
}
/** The Xiaomi Pad 7: 3200 x 2136 pixels. A picture from the user's tablet shows a scale of about 2.79. */
const val TABLET = "w1147dp-h766dp-land-mdpi"; const val UPRIGHT = "w766dp-h1147dp-port-mdpi"; const val HALF = "w569dp-h766dp-port-mdpi"; const val PHONE = "w393dp-h851dp-port-xhdpi"

/** The desktop build of the same engine, in this process instead of the app's ":sim" process. */
class HostEngine : DeckRunner, LiveRunner { private val e by lazy { System.loadLibrary("benchsim"); SpiceEngine(File(System.getProperty("bench.codemodels")!!).listFiles()!!.filter { it.name.endsWith(".so") && it.name.startsWith("libcm_") || it.name.endsWith(".cm") }.map { it.path }.sorted()) }
    override fun run(lines: List<String>, commands: List<String>, ltspice: Boolean) = synchronized(this) { e.run(lines, commands, ltspice) }
    override fun live(job: LiveJob): LiveLink = LiveRun(e, job, java.nio.ByteBuffer.allocateDirect(4 shl 20), this) }
