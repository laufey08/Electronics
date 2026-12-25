package bench.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import bench.app.board.BoardModel
import bench.app.board.BoardTool
import bench.app.design.*
import bench.app.editor.*
import bench.board.Thing
import bench.board.sheetProbe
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

    @Test fun home() { runBlocking { Examples.all.filter { it.id in setOf("rc", "ce", "blink", "bridge") }.forEach { s.save(it.build(s.library).copy(id = it.id)) }; s.settings.folder("Semester 1", true) }; show { HomeScreen(s, {}, {}) }; rule.waitUntil(20_000) { rule.onAllNodesWithText("RC", true).fetchSemanticsNodes().isNotEmpty() }; Thread.sleep(2500); shot("home") }
    @Test fun editorTablet() { val m = example("ce"); show { EditorScreen(m) {} }; shot("editor"); m.go(); shot("editor-results"); rule.runOnIdle { m.wave.a = 1.2e-3; m.wave.b = 1.7e-3 }; shot("editor-cursors"); rule.runOnIdle { m.wave.view = View.MEASURE }; rule.waitForIdle(); Thread.sleep(500); shot("editor-measure"); rule.onNodeWithText("Vpp").assertExists(); rule.onNodeWithText("Phase").assertExists(); rule.runOnIdle { m.wave.view = View.SPECTRUM }; rule.waitForIdle(); Thread.sleep(800); shot("editor-spectrum") }
    @Test fun eye() { val m = example("eye"); show { EditorScreen(m) {} }; m.go(); rule.runOnIdle { m.wave.view = View.EYE }; rule.waitUntil(20_000) { rule.onAllNodesWithText("Open by", true).fetchSemanticsNodes().isNotEmpty() }; shot("editor-eye"); rule.runOnIdle { m.wave.eye = "V(in)" }; rule.waitUntil(20_000) { rule.onAllNodesWithText("Open by 1 V", true).fetchSemanticsNodes().isNotEmpty() } }
    @Test @Config(qualifiers = UPRIGHT) fun explain() { val m = example("ce"); show { EditorScreen(m) {} }; rule.runOnIdle { m.learn = Learn.About(emptySet()) }; rule.waitUntil(20_000) { rule.onAllNodesWithText("Compare with the simulation").fetchSemanticsNodes().isNotEmpty() }; rule.onNodeWithText("Compare with the simulation").performClick()
        rule.waitUntil(60_000) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); rule.onAllNodesWithText("Compare again").fetchSemanticsNodes().isNotEmpty() }; assertTrue(rule.onAllNodesWithText("Simulated").fetchSemanticsNodes().size >= 3); shot("explain") }
    @Test @Config(qualifiers = PHONE) fun calculators() { show { androidx.compose.foundation.layout.Column { CalculatorList() } }; shot("calculators"); rule.onNodeWithText("Rings on a resistor").performClick(); rule.onNodeWithText("yellow, violet, red, gold").assertExists(); shot("calculator-rings"); rule.onNode(hasSetTextAction()).performTextReplacement("nonsense"); rule.onNodeWithText("Resistance needs a number").assertExists() }
    @Test fun editorDark() { val m = example("filter"); show(Look(ThemeChoice.DARK, haptics = false)) { EditorScreen(m) {} }; m.go(); shot("editor-dark") }
    @Test @Config(qualifiers = PHONE) fun editorPhone() { val m = example("blink"); show { EditorScreen(m) {} }; shot("phone-editor"); m.go(); shot("phone-results") }
    @Test @Config(qualifiers = UPRIGHT) fun editorUpright() { val m = example("ce"); show { EditorScreen(m) {} }; shot("upright-editor"); m.go(); shot("upright-results") }
    @Test @Config(qualifiers = HALF) fun editorHalfScreen() { val m = example("ce"); show { EditorScreen(m) {} }; shot("half-editor"); m.go(); shot("half-results") }
    @Test fun selection() { val m = example("bridge"); show { EditorScreen(m) {} }; rule.runOnIdle { m.showPart("D1") }; shot("editor-selected"); rule.onNodeWithContentDescription("Analysis setup").performClick(); shot("setup") }
    private fun bench(id: String) = example(id).also { m -> val ed = bench.board.BoardEditor(s.library); m.edit("Board") { ed.addBoard(it, BoardType.HALF) }; m.face = Face.BOARD; val p = m.project.circuit.parts.values.first { it.definition.v == "resistor" }; m.edit("Place") { ed.place(it, bench.board.Placer(it, s.library).find(p, 6f, 9f, 0)!!) }; m.selection = setOf(Item.Sym(p.id, 0)) }
    /** Every bar that can stand above the breadboard's tools: with one part, a group, a note, a copy in the hand. */
    @Test @Config(qualifiers = PHONE) fun boardBars() { val m = example("blink"); m.edit("Build") { bench.board.Builder(s.library).all(it) }; m.face = Face.BOARD; val b = BoardModel(m); val ids = m.project.breadboard.parts.map { it.part }; m.edit("t") { bench.board.BoardEditor(s.library).note(it, "Note", 3, 3).first.group(ids.takeLast(2).toSet()) }
        show { androidx.compose.foundation.layout.Column { bench.app.board.BoardTools(b, androidx.compose.ui.Modifier, false, true, {}, {}) {} } }; fun see(t: String) = rule.onAllNodesWithContentDescription(t).onFirst().assertExists()
        rule.runOnIdle { b.select(Thing.OfNote("n1")) }; see("Delete the text"); see("Purple"); rule.runOnIdle { b.select(Thing.OfPart(ids[0])) }; see("Highlight"); rule.runOnIdle { b.select(Thing.OfPart(ids.last())) }; see("Ungroup"); see("Duplicate them"); rule.runOnIdle { b.duplicate() }; rule.onNodeWithText("Set it in").assertExists(); rule.runOnIdle { b.choose(BoardTool.Write) }; rule.onNodeWithText("Tap where the text should stand").assertExists() }
    @Test @Config(qualifiers = SHARP) fun groups() { val m = example("ce"); val ids = m.project.circuit.parts.values.filter { it.refDes in setOf("R1", "R2", "C1") }.map { it.id }.toSet(); m.edit("t") { p -> p.group(ids).let { q -> q.regroup(q.circuit.groups[0].id) { it.copy(name = "Bias", color = HIGHLIGHTS[1].second) } }.mark(p.circuit.parts.values.filter { it.refDes == "Q1" }.map { it.id }.toSet(), HIGHLIGHTS[0].second) }; m.selection = m.ed.whole(m.project, ids); show { EditorScreen(m) {} }; shot("groups"); rule.runOnIdle { m.prompt = Prompt.Highlight }; shot("groups-colour") }
    @Test fun boardTablet() { val m = bench("blink"); show { EditorScreen(m) {} }; shot("board"); rule.onNodeWithContentDescription("Jumper wire").performClick(); shot("board-wire") }
    @Test @Config(qualifiers = UPRIGHT) fun boardUpright() { val m = bench("blink"); show { EditorScreen(m) {} }; shot("board-upright") }
    @Test @Config(qualifiers = PHONE) fun boardPhone() { val m = bench("blink"); show { EditorScreen(m) {} }; shot("board-phone"); rule.onNodeWithContentDescription("Add a part").performClick(); shot("board-phone-library") }
    private fun run(ms: Long) { val end = System.nanoTime() + ms * 1_000_000; rule.mainClock.autoAdvance = false; while (System.nanoTime() < end) { rule.mainClock.advanceTimeByFrame(); org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(8) } }
    private fun running(name: String, look: Look = Look(ThemeChoice.LIGHT, haptics = false)) { runBlocking { s.settings.setResultsPlace(Place()); s.settings.setRun(RunSetup()) }; val m = example("blink"); fun pin(ref: String, t: String) = pinPositions(m.project.circuit, m.project.schematic, s.library, Sheet.ROOT).first { (p, _) -> p.terminal.v == t && m.project.circuit.parts[p.part]?.refDes == ref }.second
        fun chip(t: String) = m.project.circuit.parts.values.first { it.refDes == "U1" }.let { u -> s.library.of(m.project.circuit, u)!!.physical(u).pads.getValue(t)!!.v }
        m.edit("Probes") { it.sheetProbe("RED", pin("U1", chip("3"))).sheetProbe("BLACK", pin("U1", chip("1"))) }; show(look) { EditorScreen(m) {} }; rule.onNodeWithContentDescription("Run the circuit").performClick(); if (name != "phone") rule.runOnUiThread { m.leads.open(true) }; run(3000); if (name != "phone") rule.runOnUiThread { m.fitRequest++; m.live.look = m.live.look.copy(volts = name != "dark", names = name != "dark", marks = if (name == "tablet") Marks.BALLS else Marks.LIGHT) }; run(700); assertTrue(m.live.running, "${m.message}"); shot("live-$name")
        rule.onNodeWithContentDescription(if (name == "phone") "Pause" else "Start again").performClick(); run(200); if (name == "tablet") { rule.onNode(hasClickLabel("Speed and run settings")).performClick(); run(600); shot("live-settings") }; rule.mainClock.autoAdvance = true }
    private fun hasClickLabel(l: String) = SemanticsMatcher("click label $l") { SemanticsActions.OnClick in it.config && it.config[SemanticsActions.OnClick].label == l }
    @Test fun sheetRunning() = running("tablet")
    @Test @Config(qualifiers = SHARP) fun sheetRunningDark() = running("dark", Look(ThemeChoice.DARK, haptics = false))
    @Test @Config(qualifiers = PHONE) fun sheetRunningPhone() = running("phone")
    @Test @Config(qualifiers = SHARP) fun currentColour() { val l = LiveLook(marks = Marks.DASHES, volts = true, hue = 190, strength = 80); assertEquals(l, LiveLook.load(l.save())); assertEquals(LiveLook(), LiveLook.load("true;false;true;1.0;x")); assertEquals(LiveLook(hue = 42), LiveLook.load("true;false;LIGHT;1.0;false;true;false;999;100"))
        var look by androidx.compose.runtime.mutableStateOf(LiveLook()); rule.mainClock.autoAdvance = false; show { LookPanel(look) { look = it } }; run(700); rule.onNodeWithContentDescription("Colour").performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.53f, height / 2f)) }; run(500); assertTrue(look.hue in 150..230, "$look"); shot("current-colour"); rule.mainClock.autoAdvance = true }
    @Test @Config(qualifiers = SHARP) fun lightAndTable() { val r = Studio(20, 80, 10, false, 212, 45, 40); assertEquals(r, Studio.load(r.save())); assertEquals(Studio(), Studio.load("1;2")); assertEquals(Studio(), Studio.load("900;x;-1;true;150;8;84")); var room by androidx.compose.runtime.mutableStateOf(Studio()); var saved = 0
        rule.mainClock.autoAdvance = false; show(Look(ThemeChoice.DARK, haptics = false)) { bench.app.board.RoomPanel(room) { x, done -> room = x; if (done) saved++ } }; run(700); rule.onNodeWithText("Wood").performClick(); run(300); assertEquals(30, room.hue); assertEquals(70, room.light); assertEquals(1, saved)
        rule.onNodeWithContentDescription("Brightness").performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.9f, height / 2f)) }; run(500); assertTrue(room.light > 80, "$room"); assertEquals(30, room.hue); shot("room"); rule.mainClock.autoAdvance = true }
    /** A drag used to carry the trace off the screen, and a pinch without power wiped it. */
    @Test @Config(qualifiers = SHARP) fun scopeScreen() { val m = example("blink"); val l = m.live; m.leads.pick(null); m.edit("Probe") { it.copy(schematic = it.schematic.copy(probes = listOf(SheetProbe("CH1", it.schematic.wires[0].a)))) }
        var t = 0.0; while (t < 0.2) { l.scope.add(t) { i -> if (i == 0) (2.5 + 2 * kotlin.math.sin(2 * Math.PI * 300 * t)).toFloat() else if (i == 4) 2.5f else Float.NaN }; t += 1e-5 }; l.tune(bench.board.ScopeSet(level = 2.5)); rule.mainClock.autoAdvance = false
        val mod = androidx.compose.ui.Modifier; var size by androidx.compose.runtime.mutableStateOf(900.dp to 560.dp); show { bench.app.board.Instruments(m.leads, false, {}, mod.size(size.first, size.second), mod, null, false, {}, {}) }; run(700); val screen = rule.onNodeWithContentDescription("Oscilloscope screen", substring = true); fun ch() = l.set.channels[0]
        fun seen() = bench.board.Scope.measure(l.capture!!, 0)!!
        fun drag(x: Float, y: Float) { screen.performTouchInput { val c = androidx.compose.ui.geometry.Offset(width / 2f, height / 2f); down(c); for (i in 1..10) moveTo(c + androidx.compose.ui.geometry.Offset(x, y) * (i / 10f)); up() }; run(200) }
        drag(0f, 200f); assertTrue(ch().shift < -0.8, "${ch()}"); repeat(6) { drag(0f, 250f) }; assertEquals(0, bench.board.Scope.out(ch(), seen()), "${ch()}"); repeat(9) { drag(0f, -250f) }; assertEquals(0, bench.board.Scope.out(ch(), seen()), "${ch()}"); shot("scope-dragged")
        drag(-300f, 0f); assertTrue(l.set.delay > 1e-3, "${l.set}"); repeat(20) { drag(500f, 0f) }; assertTrue(l.set.delay < -0.05); assertEquals(4.0, seen().swing, 0.1, "still a full picture"); assertTrue(l.capture != null)
        screen.performTouchInput { pinch(androidx.compose.ui.geometry.Offset(300f, 200f), androidx.compose.ui.geometry.Offset(100f, 200f), androidx.compose.ui.geometry.Offset(400f, 200f), androidx.compose.ui.geometry.Offset(700f, 200f)) }; run(300); assertTrue(l.capture != null, "the power is off, and the picture stays")
        l.auto(); run(400); assertEquals(0.0, l.set.delay); rule.onNodeWithText("Ground: 0 V").assertExists(); rule.onNodeWithText("Ground: probe").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }; run(500); assertTrue(l.set.clip); assertEquals(0.0, seen().mean, 0.05); assertEquals(Tool.Touch("GND"), m.tool); shot("scope-ground")
        // A second trace from the first, the numbers, the lines to measure with, and the other two pictures.
        l.tune(l.set.copy(clip = false, level = 2.5)); rule.onNodeWithText("Add a trace").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }; run(500); rule.onAllNodesWithText("CH1")[0].performClick(); run(200); rule.onNodeWithText("÷").performClick(); run(200); rule.onAllNodesWithText("CH1")[1].performClick(); run(200); shot("scope-add"); rule.onNodeWithText("Slope").performClick(); run(200);
        rule.onNode(hasSetTextAction()).performTextReplacement("d(CH1)"); run(200); rule.onNodeWithText("Add").performClick(); run(900); assertEquals("d(CH1)", l.set.channels[4].math); assertEquals("V/s", l.set.unit(4)); assertEquals(2 * 2 * Math.PI * 300 * 2, bench.board.Scope.measure(l.capture!!, 4)!!.swing, 100.0)
        rule.onNodeWithText("Measure").performClick(); run(500); shot("scope-measure"); rule.onNodeWithText("Cursors").performClick(); run(300); rule.onNodeWithText("Time").performClick(); run(300); val before = l.desk.a; screen.performTouchInput { val from = androidx.compose.ui.geometry.Offset(width * before, height / 2f); down(from); for (i in 1..10) moveTo(from + androidx.compose.ui.geometry.Offset(-12f * i, 0f)); up() }; run(300); assertTrue(l.desk.a < before - 0.03f); shot("scope-cursors")
        rule.onNodeWithText("Trigger").performClick(); run(300); rule.onNodeWithText("Pulse longer than").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }; run(300); shot("scope-trigger"); rule.onNodeWithText("Any edge").performClick(); rule.onNodeWithText("View").performClick(); run(300); l.desk = l.desk.copy(trace = 0); rule.onNodeWithText("Spectrum").performClick(); run(500); shot("scope-spectrum"); rule.onNodeWithText("X-Y").performClick(); l.desk = l.desk.copy(trace = 4); run(500); shot("scope-xy"); l.desk = l.desk.copy(face = bench.app.board.ScopeFace.TIME, page = bench.app.board.ScopePage.MEASURE); size = 1147.dp to 300.dp; run(500); shot("scope-low"); size = 380.dp to 640.dp; l.desk = l.desk.copy(page = bench.app.board.ScopePage.TRACE, trace = 0); run(500); shot("scope-slim")
        rule.mainClock.autoAdvance = true }
    @Test fun twoWavesTogether() { val m = example("ce"); show(Look(ThemeChoice.DARK, haptics = false)) { EditorScreen(m) {} }; m.go(); rule.onNodeWithContentDescription("Add a trace").performClick(); rule.onNodeWithText("Two waves together, or a formula").performClick(); rule.waitForIdle()
        fun tap(t: String, k: Int) = rule.onAllNodes(hasText(t) and hasClickAction() and hasAnyAncestor(isDialog()))[k].performClick()
            tap("V(out)", 0); tap("V(in)", 1); shot("combine"); tap("÷", 0); tap("−", 0); rule.onNodeWithText("Show").performClick(); rule.waitForIdle()
        assertTrue(m.wave.all.any { it.text == "V(out)-V(in)" }, "${m.wave.all.map { it.text }}"); shot("combine-shown") }
    @Test @Config(qualifiers = PHONE) fun scopeDarkPhone() { val m = example("blink"); val l = m.live; m.leads.pick(null); m.edit("Probe") { it.copy(schematic = it.schematic.copy(probes = listOf(SheetProbe("CH1", it.schematic.wires[0].a)))) }
        var t = 0.0; while (t < 0.2) { l.scope.add(t) { i -> if (i == 0) (2.5 + 2 * kotlin.math.sin(2 * Math.PI * 300 * t)).toFloat() else if (i == 4) 2.5f else Float.NaN }; t += 1e-5 }; l.auto(); l.desk = l.desk.copy(page = bench.app.board.ScopePage.MEASURE); rule.mainClock.autoAdvance = false
        val mod = androidx.compose.ui.Modifier; show(Look(ThemeChoice.DARK, haptics = false)) { bench.app.board.Instruments(m.leads, false, {}, mod.fillMaxSize(), mod, null, false, {}, {}) }; run(900); shot("scope-dark-phone"); rule.mainClock.autoAdvance = true }
    @Test @Config(qualifiers = SHARP) fun logicAndBode() { val m = example("rc"); val l = m.live; m.leads.pick(null); fun pin(ref: String, t: String) = pinPositions(m.project.circuit, m.project.schematic, m.lib, Sheet.ROOT).first { (p, _) -> m.project.circuit.parts.getValue(p.part).refDes == ref && p.terminal.v == t }.second
        m.edit("Probe") { it.copy(schematic = it.schematic.copy(probes = listOf(SheetProbe("CH1", pin("R1", "1")), SheetProbe("CH2", pin("C1", "1")), SheetProbe("D0", pin("R1", "1")), SheetProbe("D1", pin("C1", "1")), SheetProbe("D2", pin("R1", "1"))))) }
        // One serial word on D0 and an I2C message on D1 and D2.
        var t = 0.0; var bits = 0b111; fun wait(x: Double) { fun put() = l.logic.add(t, 0.0) { if (it < 3) (if (bits shr it and 1 == 1) 5f else 0f) else Float.NaN }
            put(); t += x; put() }; fun set(k: Int, b: Boolean) { bits = if (b) bits or (1 shl k) else bits and (1 shl k).inv() }
        wait(1e-4); for (c in "Hi!") { val b = 1 / 9600.0; set(0, false); wait(b); for (i in 0..7) { set(0, c.code shr i and 1 == 1); wait(b) }; set(0, true); wait(b) }; val q = 12e-6; fun bit(b: Boolean) { set(1, b); wait(q); set(2, true); wait(2 * q); set(2, false); wait(q) }
        set(1, false); wait(q); set(2, false); wait(q); for (x in listOf(0x3C shl 1, 0xA5)) { for (i in 7 downTo 0) bit(x shr i and 1 == 1); bit(false) }; set(1, false); wait(q); set(2, true); wait(q); set(1, true); wait(3e-4); l.lines = l.lines.copy(window = 5e-3)
        val mod = androidx.compose.ui.Modifier; rule.mainClock.autoAdvance = false; show { bench.app.board.Instruments(m.leads, false, {}, mod.size(900.dp, 560.dp), mod, null, false, {}, {}) }; run(500); rule.onNodeWithText("Logic").performClick(); run(500)
        rule.onNodeWithText("Serial").performScrollTo().performClick(); rule.onAllNodesWithText("D1", substring = true).onFirst().performClick(); run(200); rule.onNodeWithText("SDA").performScrollTo().performClick(); rule.onAllNodesWithText("D2", substring = true).onFirst().performClick(); run(200); rule.onNodeWithText("SCL").performScrollTo().performClick(); assertEquals(listOf(bench.board.Role.SERIAL, bench.board.Role.SDA, bench.board.Role.SCL), l.lines.roles.take(3))
        assertEquals(listOf("H", "i", "!"), l.logic.words(l.lines).filter { it.line == 0 }.map { it.text }); run(500); shot("logic"); rule.onNodeWithText("Bode").performClick(); run(600); repeat(60) { if (l.bode == null && l.bodeSays == null) { Thread.sleep(100); run(100) } }; run(300); println("BODE ${l.bodeSays} ${l.bode?.edges}"); shot("bode"); rule.mainClock.autoAdvance = true }
    @Test @Config(qualifiers = SHARP) fun differences() { val m = example("ce"); runBlocking { bench.app.board.BoardModel(m).buildAll() }; val ed = bench.board.BoardEditor(m.lib); val whole = m.project; m.edit("x") { p -> ed.unwire(p, p.breadboard.jumpers.last().id) }; rule.mainClock.autoAdvance = false
        show { EditorScreen(m) {} }; fun settle(f: () -> Boolean) { repeat(80) { run(100); if (f()) return; Thread.sleep(50) } }; settle { m.compare.list.size == 1 }; assertEquals(1, m.compare.list.size)
        rule.onNodeWithContentDescription("1 difference between the views").performClick(); run(600); rule.onNodeWithText("should be joined", substring = true).performTouchInput { click(androidx.compose.ui.geometry.Offset(30f, 30f)) }; run(400); shot("compare"); rule.onNodeWithText("Lay a wire").performClick(); settle { m.compare.list.isEmpty() }; assertEquals(whole.breadboard.jumpers.size, m.project.breadboard.jumpers.size); rule.runOnUiThread { m.undo() }; settle { m.compare.list.size == 1 }
        // The drawing is thrown away and comes back from the breadboard.
        rule.runOnUiThread { m.edit("y") { p -> p.copy(schematic = SchematicLayout()) } }; settle { m.compare.list.size > 5 }; run(300); shot("compare-many"); rule.mainClock.autoAdvance = true; rule.onNodeWithText("Change the drawing").let { rule.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasText("Change the drawing")); it.performClick() }; rule.mainClock.autoAdvance = false; settle { m.compare.list.isEmpty() }; assertEquals(0, m.compare.list.size, "${m.message}"); assertEquals(whole.circuit.parts.keys, m.project.schematic.symbols.map { it.part }.toSet()); rule.runOnUiThread { m.fitRequest++ }; run(1500); shot("compare-drawn"); rule.mainClock.autoAdvance = true }
    /** The whole chain at once: text of a program, our compiler, the simulated chip, the bus, the display and the picture of it. */
    @Test @Config(qualifiers = SHARP) fun display() { val m = example("thermometer"); show { EditorScreen(m) {} }; rule.onNodeWithContentDescription("Run the circuit").performClick();
        val end = System.nanoTime() + 90_000_000_000L; while (m.live.time < 0.6 && System.nanoTime() < end) run(200); assertTrue(m.live.running, "${m.message} at ${m.live.time}"); rule.runOnUiThread { m.fitRequest++ }; run(800); shot("display") }
    /** Turning the voltage used to push the slider away from the finger, because the live reading beside it grew and shrank. */
    @Test @Config(qualifiers = SHARP) fun supplyWhileRunning() { runBlocking { s.settings.setResultsPlace(Place()); s.settings.setRun(RunSetup(burn = false)); s.settings.setRoom(Studio()) }; val m = example("blink"); m.face = Face.BOARD; runBlocking { bench.app.board.BoardModel(m).buildAll() }; val v = m.project.circuit.parts.values.first { it.refDes == "V1" }.id; m.selection = setOf(Item.Sym(v, 0)); fun text() = m.project.circuit.parts.getValue(v).values["value"]
        show { EditorScreen(m) {} }; fun slider() = rule.onAllNodesWithContentDescription("Voltage of V1").onLast().getUnclippedBoundsInRoot()
        fun type(vararg k: String) { rule.onAllNodes(hasClickLabel("Type the voltage")).onLast().performClick(); run(400); for (x in k) rule.onNodeWithContentDescription(x).performClick(); run(200) }
        run(500); val was = slider(); rule.onNodeWithContentDescription("Run the circuit").performClick(); run(3000); for (x in listOf("12", "0.05", "-12.35", "9")) { rule.runOnUiThread { m.value(v, "value", x) }; run(900); assertEquals(was, slider(), "at $x V") }; shot("supply-running")
        type("3", ".", "3"); shot("supply-typing"); rule.onNodeWithText("Done").performClick(); run(400); assertEquals("3.3", text()); type("minus"); rule.onNodeWithText("Done").performClick(); run(200); assertEquals("3.3", text(), "half a number changes nothing"); rule.onNodeWithText("This is not a number yet").assertExists(); rule.mainClock.autoAdvance = true }
    @Test @Config(qualifiers = SHARP) fun sweeping() { var p = Project("k", "Dimmer"); val e = Editor(s.library); fun put(d: String, x: Int, y: Int, rot: Int = 0, v: String? = null) { p = e.place(p, PartDefId(d), Placement(Pt(x, y), rot), values = v?.let { mapOf("value" to it) }.orEmpty()).first }
        put("vsource", -10, 0, v = "5"); put("potentiometer", 6, 0, v = "10k"); put("ldr", 20, 0); p = e.wire(p, listOf(Pt(-10, -3), Pt(-10, -8), Pt(6, -8), Pt(6, -3))); p = e.wire(p, listOf(Pt(9, 0), Pt(14, 0), Pt(14, -6), Pt(20, -6), Pt(20, -3))); for (x in listOf(-10, 6, 20)) p = e.label(p, Pt(x, 3), GROUND, LabelKind.GROUND)
        val m = EditorModel(s, p.withNets(s.library)); val rv = m.project.circuit.parts.values.first { it.refDes == "RV1" }; val dial = dialOf(s.library.of(m.project.circuit, rv), rv)!!; show { EditorScreen(m) {} }; rule.runOnUiThread { m.live.power() }; run(1500); rule.runOnUiThread { m.selection = setOf(Item.Sym(rv.id, 0)); m.turn(rv.id, dial, 0.7) }; run(400); shot("sweep")
        val r = m.project.circuit.parts.values.first { it.definition.v == "ldr" }; rule.runOnUiThread { m.selection = setOf(Item.Sym(r.id, 0)); m.turn(r.id, dialOf(s.library.of(m.project.circuit, r), r)!!, 0.6) }; run(300); shot("sweep-light"); rule.mainClock.autoAdvance = true }
    /** The bench with its power on and the instruments open. */
    private fun powered(name: String) { runBlocking { s.settings.setResultsPlace(Place()) }; val m = example("blink"); m.edit("Build") { bench.board.Builder(s.library).all(it) }; m.face = Face.BOARD; fun pin(ref: String, pad: String) = m.project.breadboard.parts.first { it.part == m.project.circuit.parts.values.first { p -> p.refDes == ref }.id }.leads.getValue(pad)
        m.edit("Probes") { it.probes("CH1" to pin("U1", "3"), "CH2" to pin("U1", "6"), "RED" to pin("U1", "8"), "BLACK" to pin("U1", "1")) }; show { EditorScreen(m) {} }; rule.onNodeWithContentDescription(if (name == "phone") "Run the circuit" else "Show the instruments").performClick(); if (name == "phone") rule.onNodeWithText("Instruments").performClick() else rule.onNodeWithContentDescription("Run the circuit").performClick()
        run(2500); rule.onNodeWithText("Fit signal").performClick(); run(1500); shot("bench-$name"); if (name == "tablet") { rule.onNodeWithText("Multimeter").performClick(); run(1000); shot("bench-meter"); rule.runOnUiThread { m.showPart("V1"); m.face = Face.BOARD; m.showResults = false }; run(800); shot("bench-supply") }; rule.onNodeWithContentDescription("Stop and switch off").performClick(); run(300); rule.mainClock.autoAdvance = true }
    private fun Project.probes(vararg at: Pair<String, Hole>) = copy(breadboard = breadboard.copy(probes = at.map { Probe(it.first, it.second) }))
    @Test fun boardPowered() = powered("tablet")
    @Test @Config(qualifiers = UPRIGHT) fun boardPoweredUpright() = powered("upright")
    @Test @Config(qualifiers = PHONE) fun boardPoweredPhone() = powered("phone")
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
    @Test fun resultsPlaces() { runBlocking { s.settings.setResultsPlace(Place()) }; val m = example("filter"); m.go(); show { EditorScreen(m) {} }; fun to(name: String) { rule.onNodeWithContentDescription("Move this panel").performClick(); rule.onNodeWithText(name).performClick(); rule.waitForIdle() }
        to("On the right"); shot("results-right"); to("On the left"); shot("results-left"); to("In a floating window"); shot("results-float")
        val bar = rule.onNodeWithContentDescription("Move the results window"); val was = bar.getBoundsInRoot().left; bar.performTouchInput { down(center); repeat(6) { moveBy(Offset(-40f, 10f)) }; up() }; rule.waitForIdle(); assertTrue(bar.getBoundsInRoot().left < was)
        val corner = rule.onNodeWithContentDescription("Resize the results window"); val x = bar.getBoundsInRoot(); corner.performTouchInput { down(center); repeat(6) { moveBy(Offset(20f, 10f)) }; up() }; rule.waitForIdle(); val y = bar.getBoundsInRoot(); assertTrue(y.right - y.left > x.right - x.left && kotlin.math.abs((y.left - x.left).value) < 2f, "$x $y")
        rule.waitUntil(5000) { runBlocking { s.settings.resultsPlace.first().let { it.dock == Dock.FLOAT && it.w > 0.45f } } }; to("At the bottom") }
    /** Held upright, the results must still leave the circuit in view, and go to a side or into a window. */
    @Test @Config(qualifiers = UPRIGHT) fun resultsUpright() { runBlocking { s.settings.setResultsPlace(Place()) }; val m = example("filter"); m.go(); show { EditorScreen(m) {} }; fun to(name: String) { rule.onNodeWithContentDescription("Move this panel").performClick(); rule.onNodeWithText(name).performClick(); rule.waitForIdle() }
        val grip = rule.onNodeWithContentDescription("Resize results"); val was = grip.getBoundsInRoot().top; assertTrue(was.value > 400f, "the circuit is hidden"); grip.performTouchInput { down(center); repeat(6) { moveBy(Offset(0f, 40f)) }; up() }; rule.waitForIdle(); assertTrue(grip.getBoundsInRoot().top > was + 150.dp); shot("upright-bottom")
        to("On the right"); shot("upright-right"); to("In a floating window"); shot("upright-float"); to("At the bottom") }
    @Test @Config(qualifiers = PHONE) fun resultsPhone() { runBlocking { s.settings.setResultsPlace(Place()) }; val m = example("filter"); m.go(); show { EditorScreen(m) {} }; assertTrue(rule.onNodeWithContentDescription("Resize results").getBoundsInRoot().top.value > 300f); rule.onNodeWithContentDescription("Move this panel").performClick(); rule.onNodeWithText("On the right").assertDoesNotExist(); rule.onNodeWithText("In a floating window").performClick(); rule.waitForIdle(); shot("phone-float")
        rule.onNodeWithContentDescription("Close results").performClick(); rule.waitForIdle(); rule.onNodeWithText("Show results").performClick(); rule.waitForIdle(); rule.onNodeWithContentDescription("Close results").assertExists() }
    @Test fun gallery() { show { GalleryScreen {} }; shot("gallery") }
    @Test fun settings() { show(Look(ThemeChoice.DARK, haptics = false)) { SettingsScreen(s, {}) {} }; shot("settings-dark") }

    @Test fun colours() { runBlocking { s.settings.setLook(Look(ThemeChoice.LIGHT, haptics = false, colours = Colours.presets.first { it.first == "Blueprint" }.second)) }; rule.setContent { ThemeScreen(s) {} }; rule.waitUntil(10_000) { rule.onAllNodesWithText("Ready-made").fetchSemanticsNodes().isNotEmpty() }; shot("colours"); rule.onNodeWithText("Plum").performClick(); shot("colours-plum")
        rule.waitUntil(10_000) { runBlocking { s.settings.look.first().colours } == Colours.presets.first { it.first == "Plum" }.second } }
    @Test fun midnight() { show(Look(ThemeChoice.DARK, haptics = false, colours = Colours.presets.last().second)) { EditorScreen(example("bridge")) {} }; shot("editor-midnight") }

    companion object { private val engine by lazy { HostEngine() } }
}
/** The Xiaomi Pad 7: 3200 x 2136 pixels. A picture from the user's tablet shows a scale of about 2.79. */
const val TABLET = "w1147dp-h766dp-land-mdpi"; /** The same at the double sharpness, for pictures of fine things. */ const val SHARP = "w1147dp-h766dp-land-xhdpi"; const val UPRIGHT = "w766dp-h1147dp-port-mdpi"; const val HALF = "w569dp-h766dp-port-mdpi"; const val PHONE = "w393dp-h851dp-port-xhdpi"

/** The desktop build of the same engine, in this process instead of the app's ":sim" process. */
class HostEngine : DeckRunner, LiveRunner { private val e by lazy { System.loadLibrary("benchsim"); SpiceEngine(File(System.getProperty("bench.codemodels")!!).listFiles()!!.filter { it.name.endsWith(".so") && it.name.startsWith("libcm_") || it.name.endsWith(".cm") }.map { it.path }.sorted()) }
    override fun run(lines: List<String>, commands: List<String>, ltspice: Boolean) = synchronized(this) { e.run(lines, commands, ltspice) }
    override fun live(job: LiveJob): LiveLink = LiveRun(e, job, java.nio.ByteBuffer.allocateDirect(4 shl 20), this) }
