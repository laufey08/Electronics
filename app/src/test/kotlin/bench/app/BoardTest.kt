package bench.app

import android.app.Application
import androidx.compose.ui.geometry.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.*
import androidx.test.core.app.ApplicationProvider
import bench.app.board.*
import bench.app.design.*
import bench.app.editor.*
import bench.board.*
import bench.app.design.Look
import bench.sim.*
import bench.model.*
import bench.schematic.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import kotlin.test.*
import kotlin.test.Test

/** Fingers on the 3D bench. The picture itself needs a graphics chip, but every touch goes through the same code as on the tablet. */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [36], application = Application::class, qualifiers = TABLET)
class BoardTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var m: EditorModel; private lateinit var b: BoardModel; private var menus = 0
    private fun open(p: Project = Project("t", "Test")) { m = EditorModel(Services(ApplicationProvider.getApplicationContext(), engine), p); m.face = Face.BOARD; b = BoardModel(m); rule.setContent { BenchTheme(Look(haptics = false)) { BoardView(b, Rect.Zero, { _, _ -> menus++ }) } }; rule.waitForIdle() }
    private val glass get() = rule.onNodeWithContentDescription("Breadboard,", substring = true)
    private fun at(p: V3) = b.orbit.screen(p)!!.let { Offset(it.x, it.y) }
    private fun hole(row: String, col: Int, board: Int = 0) = Hole(b.project.breadboard.boards[board].id, row, col)
    private fun at(h: Hole) = at(b.placer.end(h)!!)
    private fun tap(o: Offset) { glass.performTouchInput { click(o) }; rule.waitForIdle() }
    private fun drag(from: Offset, to: Offset) { glass.performTouchInput { down(from); for (i in 1..10) moveTo(from + (to - from) * (i / 10f)); up() }; rule.waitForIdle() }
    private fun put(def: String, x: Float, z: Float): PartId { val had = m.project.circuit.parts.keys; b.choose(BoardTool.Place(PartDefId(def))); tap(at(V3(x * PITCH, TOP, z * PITCH))); assertNull(m.message); b.choose(BoardTool.Hand); return (m.project.circuit.parts.keys - had).single() }

    @Test fun `build a divider by hand and see what is joined`() { open(); b.board(BoardType.HALF); rule.waitForIdle()
        val r1 = put("resistor", 6f, 9f); val r2 = put("resistor", 14f, 9f); val e1 = b.project.breadboard.parts[0].leads.values.toList(); val e2 = b.project.breadboard.parts[1].leads.values.toList(); assertEquals("c", e1[0].row)
        b.choose(BoardTool.Wire); drag(at(e1[1].copy(row = "a")), at(e2[0].copy(row = "a"))); assertEquals(1, b.project.breadboard.jumpers.size); b.choose(BoardTool.Hand)
        assertEquals(1, b.project.breadboard.physicalNets(b.project.circuit, m.lib).nets.values.count { n -> n.map { it.part }.toSet() == setOf(r1, r2) })
        tap(at(e1[1].copy(row = "e"))); assertEquals(2, b.joinedPins.size, b.joinedPins.toString()); assertEquals(10, b.joined.size)
        // Drag the second resistor three holes to the right.
        val body = at(V3((e2[0].col + e2[1].col - 2) / 2f * PITCH, TOP + 3f, 9 * PITCH)); val step = at(hole("c", 9)) - at(hole("c", 6)); drag(body, body + step); assertEquals(e2.map { it.copy(col = it.col + 3) }, b.project.breadboard.parts.first { it.part == r2 }.leads.values.toList())
        m.undo(); assertEquals(e2, b.project.breadboard.parts.first { it.part == r2 }.leads.values.toList())
        // Pull the far end of the wire to the next strip.
        tap(at(b.placer.end(b.project.breadboard.jumpers[0].a)!!.let { p -> b.placer.end(b.project.breadboard.jumpers[0].b)!!.let { q -> hang(p, q, b.project.breadboard.jumpers[0].id).let { it[it.size / 2] } } })); assertEquals(b.project.breadboard.jumpers[0].id, b.wire)
        val end = b.project.breadboard.jumpers[0].b; drag(at(end), at(end.copy(col = end.col + 1))); assertEquals(end.col + 1, b.project.breadboard.jumpers[0].b.col); b.lift(); assertEquals(0, b.project.breadboard.jumpers.size) }

    @Test fun `what does not fit is refused and stays where it was`() { open(); b.board(BoardType.HALF); rule.waitForIdle(); val chip = put("NE555", 8f, 5.5f); val before = m.project; assertEquals(8, before.breadboard.parts.single().leads.size)
        val c = b.placer.where(before.breadboard.parts.single()); val o = at(V3(c.x * PITCH, TOP + 3f, c.z * PITCH)); drag(o, o + (at(hole("c", 9)) - at(hole("c", 1))) * 6f); assertSame(before, m.project); assertNotNull(m.message); m.message = null
        b.choose(BoardTool.Place(PartDefId("transformer"))); tap(at(V3(20 * PITCH, TOP, 6 * PITCH))); assertTrue("beside the board" in m.message!!, m.message); assertEquals(setOf(chip), m.project.circuit.parts.keys) }

    @Test fun `parts of the schematic wait to be placed and stay selected in both views`() { open(Examples.all.first { it.id == "blink" }.build(engineLibrary())); b.board(BoardType.FULL); rule.waitForIdle(); val n = b.waiting.size; val u = b.waiting.first { it.definition.v.contains("555") }
        b.choose(BoardTool.Place(u.definition, u.id)); tap(at(V3(20 * PITCH, TOP, 5.5f * PITCH))); assertEquals(n - 1, b.waiting.size); assertEquals(BoardTool.Hand, b.tool); assertEquals(listOf(u.id), m.selectedParts.map { it.id }); assertTrue(m.selection.all { (it as Item.Sym).part == u.id }); val parts = m.project.circuit.parts
        b.lift(); assertEquals(n, b.waiting.size); assertEquals(parts, m.project.circuit.parts, "taking it off the board leaves the schematic alone") }

    @Test fun `fingers turn, pan, zoom, undo and open the menu`() { open(); b.board(BoardType.HALF); rule.waitForIdle(); val o = b.orbit; val away = Offset(b.orbit.w / 2, b.orbit.h * 0.96f)
        drag(away, away + Offset(-150f, 0f)); assertTrue(b.orbit.yaw != o.yaw); assertEquals(o.at, b.orbit.at)
        val f = b.orbit.far; glass.performTouchInput { pinch(Offset(500f, 400f), Offset(300f, 400f), Offset(700f, 400f), Offset(900f, 400f)) }; assertTrue(b.orbit.far < f / 1.4f)
        val x = b.orbit.at; glass.performTouchInput { down(0, Offset(400f, 400f)); down(1, Offset(500f, 400f)); repeat(5) { moveBy(0, Offset(20f, 0f)); moveBy(1, Offset(20f, 0f)) }; up(0); up(1) }; assertTrue((b.orbit.at - x).length > 2, "from $x to ${b.orbit}"); assertEquals(1, m.project.breadboard.boards.size)
        glass.performTouchInput { longClick(Offset(600f, 300f), 700) }; assertEquals(1, menus); glass.performTouchInput { repeat(2) { down(it, Offset(400f + it * 80, 400f)) }; advanceEventTime(60); repeat(2) { up(it) } }; rule.waitForIdle(); assertEquals(0, m.project.breadboard.boards.size) }

    @Test fun `the guide shows each step, notices what is done by hand and ends`() { open(Examples.all.first { it.id == "blink" }.build(engineLibrary())); b.guiding = true; fun wait(f: () -> Boolean) = rule.waitUntil(20_000) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); f() }
        wait { b.step != null }; assertTrue(b.step!!.thing is Thing.OfBoard); b.doStep(); wait { b.step != null }; val chip = (b.step!!.thing as Thing.OfPart).id
        // The chip goes in by hand, somewhere else than proposed; the guide carries on from there.
        b.choose(BoardTool.Place(PartDefId("NE555"), chip)); b.step = null; rule.waitForIdle(); tap(at(V3(20 * PITCH, TOP, 5.5f * PITCH))); assertEquals(1, b.project.breadboard.parts.size); wait { b.step != null }; assertTrue(b.step!!.thing != Thing.OfPart(chip))
        var n = 0; while (b.guiding && n++ < 60) { b.doStep(); wait { b.step != null || !b.guiding } }; assertEquals("Everything is built", m.message); assertEquals(emptyList(), compareNetlists(b.project.circuit.intent(), b.project.breadboard.physicalNets(b.project.circuit, m.lib), b.project.circuit.parts.keys)) }

    @Test fun `power makes the LED blink, a value changes while it runs, and too much current burns it`() { open(Examples.all.first { it.id == "blink" }.build(engineLibrary())); kotlinx.coroutines.runBlocking { b.buildAll() }; rule.waitForIdle(); assertEquals(0, b.waiting.size)
        val led = m.project.circuit.parts.values.first { it.definition.v == "led_red" }.id; val r3 = m.project.circuit.parts.values.first { it.refDes == "R3" }.id; val l = b.live; val seen = HashSet<Float>()
        fun wait(s: Int, what: String, ok: () -> Boolean) { val end = System.nanoTime() + s * 1_000_000_000L; while (!ok()) { assertTrue(System.nanoTime() < end, "$what; on=${l.on} running=${l.running} speed=${l.measured} says ${m.message}"); rule.mainClock.advanceTimeByFrame(); org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(5) } }
        rule.mainClock.autoAdvance = false; l.power(); wait(40, "the LED blinks") { l.looks[led]?.get("light")?.let { seen += it }; seen.any { it > 0.4f } && 0f in seen.map { if (it < 0.12f) 0f else it } }
        wait(20, "readings") { l.reading(led)?.amps?.let { it in 1e-3..0.01 } == true }; wait(20, "speed") { l.measured in 0.8..1.2 }; assertNull(m.message)
        // A smaller resistor, put in while it runs.
        m.value(r3, "value", "4.7"); wait(20, "a warning") { l.troubles.any { it.part == led } }; wait(60, "it burns out") { led in l.broken }; assertTrue("30 mA" in m.message!!, m.message); wait(20, "no current") { l.running && (l.looks[led]?.get("light") ?: 0f) == 0f }
        m.value(r3, "value", "330"); l.replace(led); seen.clear(); wait(30, "it lights again") { (l.looks[led]?.get("light") ?: 0f) > 0.4f }
        l.power(); wait(10, "it is dark") { l.looks.isEmpty() && !l.running }; rule.mainClock.autoAdvance = true }

    private fun engineLibrary() = Services(ApplicationProvider.getApplicationContext(), engine).library
    companion object { private val engine by lazy { HostEngine() } }
}
