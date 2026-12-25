package bench.app

import android.app.Application
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import bench.app.design.*
import bench.app.editor.*
import bench.app.pcb.*
import bench.model.*
import bench.pcb.*
import bench.schematic.*
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The board view as a person uses it: with fingers and buttons, from the first part to the files. */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [36], application = Application::class, qualifiers = TABLET)
class PcbTest {
    @get:Rule val rule = createComposeRule(); private lateinit var s: Services
    companion object { private val engine by lazy { HostEngine() } }
    @Before fun start() { s = Services(ApplicationProvider.getApplicationContext(), engine) }
    private fun shot(name: String) { rule.waitForIdle(); rule.onAllNodes(isRoot()).onLast().captureRoboImage("build/screens/$name.png") }
    private fun idle() = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    private fun example(id: String) = EditorModel(s, Examples.all.first { it.id == id }.build(s.library).copy(id = "t$id")).also { it.face = Face.PCB }
    private fun open(m: EditorModel, look: Look = Look(ThemeChoice.LIGHT, haptics = false)) = rule.setContent { BenchTheme(look) { EditorScreen(m) {} } }
    private fun until(what: () -> Boolean) = rule.waitUntil(60_000) { idle(); what() }
    private fun press(t: String) = rule.onAllNodesWithText(t).onFirst().performScrollTo().performClick()
    private val EditorModel.faults get() = BoardView(project, lib).filled().faults().open(project.pcb)

    /** One press makes a whole board without faults, and its files come back the same. */
    @Test fun wholeBoard() { val m = example("blink"); open(m); shot("pcb-empty"); press("Make the board for me"); until { m.project.pcb.tracks.isNotEmpty() }; assertEquals(emptyList(), m.faults.map { it.say }); until { rule.onAllNodesWithText("Nothing wrong", true).fetchSemanticsNodes().isNotEmpty() }; shot("pcb-made")
        press("Make the files"); until { rule.onAllNodesWithText("The files match your board").fetchSemanticsNodes().isNotEmpty() }; shot("pcb-files"); rule.onNodeWithContentDescription("Back to the board").performClick(); rule.runOnIdle { m.undo() }; assertEquals(PcbLayout(), m.project.pcb) }

    /** Only fingers on the drawing: tap to place, drag from pad to pad, go through a via, drag a part with its track, take it all back. */
    @Test fun byHand() { val m = example("rc"); val p = PcbModel(m); lateinit var v: Viewport; var menu = 0; rule.setContent { BenchTheme(Look(ThemeChoice.LIGHT, haptics = false)) { val d = androidx.compose.ui.platform.LocalDensity.current.density; v = androidx.compose.runtime.remember { Viewport(d) }; PcbCanvas(p, v, { _, _, _ -> menu++ }) } }
        val canvas = rule.onNodeWithContentDescription("Circuit board,", true); fun at(n: Nm) = Offset(v.px(n.x.mm()), v.py(n.y.mm()))
            fun drag(a: Nm, b: Nm) { canvas.performTouchInput { down(at(a)); for (k in 1..8) { moveTo(at(a) + (at(b) - at(a)) * (k / 8f)); advanceEventTime(16) }; up() }; rule.waitForIdle() }; fun view() = BoardView(m.project, m.lib)
        rule.waitForIdle(); rule.runOnIdle { p.choose(PcbTool.Place(p.quick.waiting[0].id)); p.turn() }; val spots = listOf(Nm(mm(-15.24), 0), Nm(0, 0), Nm(mm(15.24), 0)); spots.forEach { n -> canvas.performTouchInput { click(at(n)) }; rule.waitForIdle() }; assertEquals(spots, m.project.pcb.parts.map { it.at }); assertEquals(PcbTool.Hand, p.tool)
        val n = view().guides.size; val (g, slant) = view().let { q -> q.guides.flatMap { listOf(it to false, it to true) }.first { (g, s) -> q.clash(BoardEdit.bend(g.a, g.b, s), q.rules.width(q.nets[g.net]), Layer.FRONT, g.net) == null } }; rule.runOnIdle { p.choose(PcbTool.Track); p.slant = slant }; drag(g.a, g.b); assertEquals(n - 1, view().guides.size, p.m.message ?: "no track"); assertEquals(emptyList(), p.path); assertEquals(Layer.FRONT.id, m.project.pcb.tracks.single().layer); shot("pcb-hand")
        rule.runOnIdle { p.choose(PcbTool.Hand) }; val moved = g.from.placed!!.part.id; val was = m.project.pcb.parts.first { it.part == moved }.at; drag(was, was + Nm(0, mm(6.35))); assertEquals(was + Nm(0, mm(6.35)), m.project.pcb.parts.first { it.part == moved }.at); assertEquals(n - 1, view().guides.size); assertTrue(p.ids == setOf(moved))
        val h = view().guides.first(); val (spot, lean) = view().let { q -> val w = q.rules.width(q.nets[h.net]); (-8..8).flatMap { x -> (-8..8).flatMap { y -> listOf(Nm(STEP * x, STEP * y) to true, Nm(STEP * x, STEP * y) to false) } }.map { (d, s) -> h.a + d to s }.first { (a, s) -> a.far(h.a) > mm(2.0) && q.clash(a, h.net) == null && q.clash(BoardEdit.bend(h.a, a, s), w, Layer.FRONT, h.net) == null && q.clash(BoardEdit.bend(a, h.b, s), w, Layer.BACK, h.net) == null } }
        rule.runOnIdle { p.choose(PcbTool.Track); p.slant = lean; p.start(h.a, mm(1.0)); p.step(spot, mm(0.1)); p.through(Layer.BACK) }; assertEquals(Layer.BACK, p.layer, m.message ?: ""); assertEquals(1, m.project.pcb.vias.size); canvas.performTouchInput { click(at(h.b)) }; rule.waitForIdle(); assertEquals(n - 2, view().guides.size, m.message ?: "not joined"); assertEquals(setOf("F", "B"), m.project.pcb.tracks.map { it.layer }.toSet())
        // One undo takes back the whole drawn track with its via, and a long press opens the menu.
        rule.runOnIdle { m.undo() }; assertEquals(0, m.project.pcb.vias.size); rule.runOnIdle { p.choose(PcbTool.Hand) }; canvas.performTouchInput { down(at(m.project.pcb.parts[0].at)); advanceEventTime(700) }; rule.mainClock.advanceTimeBy(700); canvas.performTouchInput { up() }; assertEquals(1, menu)
        rule.runOnIdle { repeat(5) { m.undo() } }; assertEquals(PcbLayout(), m.project.pcb) }

    /** A finger pushes tracks aside, and draws two tracks as a pair. The preview is what gets laid. */
    @Test fun pushAndPair() { val m = example("mic"); m.edit("t") { p -> autoroute(BoardEdit(m.lib).frame(Arrange(p, m.lib, emptySet()).place()), m.lib).first }; var p = PcbModel(m); lateinit var v: Viewport; val shown = androidx.compose.runtime.mutableStateOf(p); rule.setContent { BenchTheme(Look(ThemeChoice.LIGHT, haptics = false)) { val d = androidx.compose.ui.platform.LocalDensity.current.density; androidx.compose.runtime.key(shown.value) { v = androidx.compose.runtime.remember { Viewport(d) }; PcbCanvas(shown.value, v, { _, _, _ -> }) } } }; rule.waitForIdle()
        val canvas = rule.onNodeWithContentDescription("Circuit board,", true); fun at(n: Nm) = Offset(v.px(n.x.mm()), v.py(n.y.mm()))
            val q = p.quick; val o = m.project.pcb.outline; val had = q.guides.size
        val (from, to, l) = q.pads.asSequence().filter { it.net != null }.flatMap { a -> (-24..24).asSequence().flatMap { x -> (-24..24).flatMap { y -> q.layers.map { l -> Triple(a, (a.blob.middle() + Nm(x * mm(1.27), y * mm(1.27))).onGrid(), l) } } } }.first { (a, t, l) -> t.x in o.minOf { it.x }..o.maxOf { it.x } && a.layers and l.bit != 0 && BoardEdit.bend(a.blob.middle(), t, false).let { b -> b.size > 2 && q.clash(b, q.rules.width(q.nets[a.net]), l, a.net) != null && (q.shove(b, q.rules.width(q.nets[a.net]), listOf(l), a.net)?.moved?.size ?: 0) > 0 } }
        rule.runOnIdle { p.choose(PcbTool.Track); p.work(l); p.push = false; p.start(from.blob.middle(), mm(0.5)); assertTrue(p.aim(to, 10)!!.why != null); p.push = true; assertEquals(null, p.aim(to, 10)!!.why); p.back() }; canvas.performTouchInput { down(at(from.blob.middle())); for (k in 1..8) { moveTo(at(from.blob.middle()) + (at(to) - at(from.blob.middle())) * (k / 8f)); advanceEventTime(16) } }; shot("pcb-push"); canvas.performTouchInput { up() }; rule.runOnIdle { p.finish() }; val z = BoardView(m.project, m.lib); assertTrue(z.guides.size <= had); assertEquals(emptyList(), z.filled().faults().filter { it.kind.stops }.map { it.say }); rule.runOnIdle { m.undo() }; assertEquals(q.layout, m.project.pcb)
        val parts = listOf("J1", "J2").map { Part(PartId(it), it, PartDefId("header_4")) }; val bare = Project("pair", "pair", circuit = Circuit(parts = parts.associateBy { it.id }), schematic = SchematicLayout(symbols = parts.mapIndexed { i, x -> SchSymbol(x.id, 0, Sheet.ROOT, Placement(Pt(i * 20, 0))) })); val names = listOf("0", "USB_D+", "USB_D-", "VBUS")
        val drawn = bare.copy(schematic = bare.schematic.copy(labels = pinPositions(bare.circuit, bare.schematic, s.library, Sheet.ROOT).mapIndexed { i, (pin, at) -> Label("l$i", Sheet.ROOT, at, names[pin.terminal.v.toInt() - 1], LabelKind.NET) }))
        val m2 = EditorModel(s, drawn.copy(pcb = PcbLayout(outline = BoardEdit.rounded(bench.pcb.Box(0, 0, mm(60.0), mm(40.0)), 0), parts = listOf(PcbPart(parts[0].id, Nm(mm(8.0), mm(15.0)), 90_000), PcbPart(parts[1].id, Nm(mm(50.0), mm(25.0)), 90_000))))); m2.face = Face.PCB; p = PcbModel(m2); rule.runOnIdle { shown.value = p }; rule.waitForIdle()
        fun pad(j: String, n: String) = p.quick.pads.first { it.placed!!.part.refDes == j && p.quick.name(it.net) == n }.blob.middle()
            val a = pad("J1", "USB_D+"); val b = pad("J2", "USB_D+"); rule.runOnIdle { p.choose(PcbTool.Track); p.pairing = true; p.start(a, mm(0.5)); assertEquals(1, p.path.size, m2.message ?: ""); assertTrue(p.step(Nm(mm(25.0), p.path[0].y), 10), m2.message ?: "") }; canvas.performTouchInput { down(at(Nm(mm(25.0), a.y))); for (k in 1..8) { moveTo(at(b) + Offset(-80f + 10 * k, 0f)); advanceEventTime(16) } }; shot("pcb-pair"); canvas.performTouchInput { up() }; rule.waitForIdle()
        assertEquals(2, m2.project.pcb.tracks.size, m2.message ?: "nothing laid"); assertEquals(2, BoardView(m2.project, m2.lib).guides.size); assertTrue("long" in (m2.message ?: ""), m2.message ?: "") }

    /** A part that someone left off with a reason stays off. */
    @Test fun leftOff() { val m = example("blink"); val p = PcbModel(m); val id = p.quick.waiting.first { it.refDes == "V1" }.id; m.edit("t") { p.edit.excuse(it, "MISSING:" + id.v, "The supply has its own plug") }; p.everything(); until { p.busy == null && m.project.pcb.tracks.isNotEmpty() }; assertTrue(m.project.pcb.parts.none { it.part == id }); assertEquals(7, m.project.pcb.parts.size); assertEquals(emptyList(), m.faults.map { it.say }) }
    @Test fun pictures() { val m = example("mic"); rule.runOnIdle { }; m.edit("t") { p -> val a = Arrange(p, m.lib, emptySet()).place(); autoroute(BoardEdit(m.lib).frame(a), m.lib).first }; open(m, Look(ThemeChoice.DARK, haptics = false)); until { rule.onAllNodesWithText("Everything is connected").fetchSemanticsNodes().isNotEmpty() }; val id = m.project.pcb.parts[0].part
        rule.runOnIdle { m.selection = setOf(Item.Sym(id, 0)) }; shot("pcb-part"); rule.runOnIdle { m.selection = emptySet() }; press("Checks"); shot("pcb-checks") }
    @Test @Config(qualifiers = PHONE) fun phone() { val m = example("blink"); open(m); shot("phone-pcb"); rule.onNodeWithContentDescription("Steps of the board").performClick(); rule.mainClock.advanceTimeBy(800); shot("phone-pcb-steps"); press("Make the board for me"); until { m.project.pcb.tracks.isNotEmpty() }; rule.mainClock.advanceTimeBy(800); shot("phone-pcb-made") }
    @Test @Config(qualifiers = UPRIGHT) fun upright() { val m = example("psu"); open(m); shot("upright-pcb") }
}
