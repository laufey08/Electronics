package bench.app

import android.app.Application
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
import kotlinx.coroutines.launch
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
    private fun open(p: Project = Project("t", "Test"), tall: () -> Float = { 1f }, inset: () -> Rect = { Rect.Zero }) { m = EditorModel(Services(ApplicationProvider.getApplicationContext(), engine), p); m.face = Face.BOARD; b = BoardModel(m); rule.setContent { BenchTheme(Look(haptics = false)) { BoardView(b, inset(), { _, _ -> menus++ }, Modifier.fillMaxHeight(tall())) } }; rule.waitForIdle() }
    private val glass get() = rule.onNodeWithContentDescription("Breadboard,", substring = true)
    private fun at(p: V3) = b.orbit.screen(p)!!.let { Offset(it.x, it.y) }
    private fun hole(row: String, col: Int, board: Int = 0) = Hole(b.project.breadboard.boards[board].id, row, col)
    private fun at(h: Hole) = at(b.placer.end(h)!!)
    private fun tap(o: Offset) { glass.performTouchInput { click(o) }; rule.waitForIdle() }
    private fun drag(from: Offset, to: Offset) { glass.performTouchInput { down(from); for (i in 1..10) moveTo(from + (to - from) * (i / 10f)); up() }; rule.waitForIdle() }
    private fun put(def: String, x: Float, z: Float): PartId { val had = m.project.circuit.parts.keys; val t = BoardTool.Place(PartDefId(def)); b.choose(t); if (b.legs != null) b.fresh(t, x, z)!!.let { h -> h.then(b.project).breadboard.parts.last().leads.values.forEach { tap(at(it)) } } else { tap(at(V3(x * PITCH, TOP, z * PITCH))); assertTrue(b.setIn(), "$def ${m.message}") }; assertNull(m.message); b.choose(BoardTool.Hand); return (m.project.circuit.parts.keys - had).single() }

    @Test fun `fit uses the room that panels leave`() { var inset by mutableStateOf(Rect(0f, 200f, 800f, 200f)); open { inset }; b.board(BoardType.HALF); rule.waitForIdle(); fun edges(): Rect { val (lo, hi) = b.extent; val c = listOf(lo.x, hi.x).flatMap { x -> listOf(lo.y, hi.y).flatMap { y -> listOf(lo.z, hi.z).map { at(V3(x, y, it)) } } }; return Rect(c.minOf { it.x }, c.minOf { it.y }, c.maxOf { it.x }, c.maxOf { it.y }) }
        val was = edges(); assertTrue(was.right < b.orbit.w - 800, "$was"); inset = Rect(0f, 400f, 0f, 200f); rule.waitForIdle(); b.fitRequest++; rule.waitForIdle(); val now = edges(); assertTrue(now.top >= 399, "$now"); assertEquals(b.orbit.w / 2, now.center.x, 30f) }

    @Test fun `the bench fits itself again when a panel takes room, unless the view was chosen by hand`() { var tall by mutableStateOf(1f); open(tall = { tall }) { Rect(0f, 100f, 0f, 100f) }; b.board(BoardType.HALF); rule.waitForIdle()
        fun inside(): Boolean { val (lo, hi) = b.extent; return listOf(lo.x, hi.x).all { x -> listOf(lo.y, hi.y).all { y -> listOf(lo.z, hi.z).all { at(V3(x, y, it)).y in 99f..b.orbit.h - 99 } } } }
        val far = b.orbit.far; tall = 0.5f; rule.waitForIdle(); assertTrue(inside(), "${b.orbit}"); assertTrue(b.orbit.far > far); tall = 1f; rule.waitForIdle(); assertEquals(far, b.orbit.far, far * 0.01f)
        b.orbit = b.orbit.zoomed(1.5f, b.orbit.w / 2, b.orbit.h / 2); val mine = b.orbit.far; tall = 0.5f; rule.waitForIdle(); assertEquals(mine, b.orbit.far) }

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

    @Test fun `a wire goes from pin to pin, bends where it is pulled and its ends move`() { open(); b.board(BoardType.HALF); rule.waitForIdle(); val chip = put("NE555", 8f, 5.5f); val r = put("resistor", 18f, 9f); fun leads(id: PartId) = b.project.breadboard.parts.first { it.part == id }.leads
        val pin = leads(chip).getValue("3"); val end = leads(r).values.last(); b.choose(BoardTool.Wire); drag(at(pin), at(end)); assertNull(m.message); val w = b.project.breadboard.jumpers.single(); fun wire() = b.project.breadboard.jumpers.single()
        val at = bench.board.Bench(b.project.breadboard); assertEquals(at.strip(pin), at.strip(w.a)); assertEquals(at.strip(end), at.strip(w.b)); assertTrue(b.project.breadboard.physicalNets(b.project.circuit, m.lib).nets.values.any { n -> n.map { it.part }.toSet() == setOf(chip, r) })
        // The other way: tap both pins.
        m.undo(); rule.waitForIdle(); tap(at(pin)); val from = b.from; tap(at(end)); assertEquals(1, b.project.breadboard.jumpers.size, "from $from says ${m.message}"); b.choose(BoardTool.Hand); rule.waitForIdle()
        fun middle() = b.path(wire())!!.let { at(it[it.size / 2]) }
        val was = b.orbit; drag(middle(), middle() + Offset(0f, 90f)); assertEquals(was, b.orbit, "the camera stays"); assertEquals(1, wire().bends.size, "${m.message}"); assertEquals(wire().id, b.wire); val bend = wire().bends[0]; assertEquals(w.a, wire().a)
        // The same bend again moves it, it does not make another one.
        val p = at(V3(bend.x * PITCH, TOP + wire().height, bend.y * PITCH)); drag(p, p + Offset(60f, 0f)); assertEquals(1, wire().bends.size); assertTrue(wire().bends[0].x > bend.x); b.corner(); val c = wire().bends; assertTrue(c.isNotEmpty()); b.corner(); assertNotEquals(c, wire().bends); b.straighten(); assertEquals(emptyList(), wire().bends)
        // Along one line only: up, then along the numbers.
        b.axis = Axis.HEIGHT; drag(middle(), middle() + Offset(0f, -80f)); val up = wire(); assertTrue(up.height > w.height, "raised to ${up.height}, ${m.message}"); assertEquals(1, up.bends.size); drag(middle(), middle() + Offset(0f, -40f)); assertEquals(up.bends, wire().bends); assertTrue(wire().height > up.height)
        b.axis = Axis.ALONG; val q = wire(); val g = b.path(q)!!.let { l -> at(V3(q.bends[0].x * PITCH, l.maxOf { it.y }, q.bends[0].y * PITCH)) }; drag(g, g + Offset(70f, 60f)); assertEquals(q.height, wire().height); assertEquals(q.bends[0].y, wire().bends[0].y); assertNotEquals(q.bends[0].x, wire().bends[0].x); b.axis = Axis.FREE; b.straighten()
        // Its end, without selecting the wire first.
        b.clear(); rule.waitForIdle(); val e = wire().b; drag(at(e), at(e.copy(col = e.col + 2))); assertEquals(e.col + 2, wire().b.col) }

    @Test fun `a second tap picks the pin, a wire starts there, and probes move by hand`() { open(); b.board(BoardType.HALF); rule.waitForIdle(); val chip = put("NE555", 8f, 5.5f); val pin = b.project.breadboard.parts.single().leads.getValue("3"); val z = b.placer.where(b.project.breadboard.parts.single())
        b.clear(); rule.waitForIdle(); tap(at(V3(z.x * PITCH, TOP + 3f, z.z * PITCH))); assertEquals(chip, b.parts.single().part); tap(at(pin)); assertEquals(pin, b.hole); assertEquals(listOf("U1 OUT"), b.joinedPins); assertTrue("U1 pin 3 (OUT)" in b.project.named(pin, m.lib))
        val far = hole("b", 25); drag(at(pin), at(far)); assertEquals(far, b.project.breadboard.jumpers.single().b, m.message); assertEquals("U1 pin 3 (OUT)", b.project.beside(b.project.breadboard.jumpers.single().a, m.lib).single().let { b.project.said(it, m.lib) })
        b.across(chip); assertNotNull(b.project.probe("RED")); assertTrue(m.showResults); b.clear(); rule.waitForIdle(); val red = b.placer.end(b.project.probe("RED")!!.at)!!; val top = Scene(b.project, m.lib).probes().first { it.thing == Thing.OfProbe("RED") }.pieces[0].at.point(V3(0f, 18f, 0f)); val o = at(top); assertEquals(Thing.OfProbe("RED"), b.picker.thing(b.orbit.ray(o.x, o.y), 1f)); drag(o, at(pin)); assertEquals(pin, b.project.probe("RED")!!.at, "from $red") }

    @Test fun `a knob on the board turns under the finger, and its pins move the part`() { open(); b.board(BoardType.HALF); rule.waitForIdle()
        for ((def, x) in listOf("potentiometer" to 5f, "trimmer" to 14f, "trimmer_multiturn" to 22f)) { val id = put(def, x, 9f); b.clear(); rule.waitForIdle(); fun wiper() = m.project.circuit.parts.getValue(id).values["wiper"]?.toDouble() ?: 0.5
            fun bb() = b.project.breadboard.parts.first { it.part == id }
            val k = b.handles(bb()).single(); val was = bb(); val o = b.orbit; drag(at(k.at), at(k.at) + Offset(120f, 0f)); assertTrue(wiper() > 0.6, "$def ${wiper()}"); assertEquals(was, bb()); assertEquals(o, b.orbit); assertEquals(id, b.parts.single().part)
            val up = wiper(); drag(at(k.at), at(k.at) + Offset(-200f, 0f)); assertTrue(wiper() < up - 0.2); val now = wiper(); m.undo(); assertEquals(up, wiper(), 1e-9, "one drag is one step back"); assertTrue(now < up)
            b.clear(); rule.waitForIdle(); val pin = at(bb().leads.getValue("1")); drag(pin, pin + (at(hole("c", 9)) - at(hole("c", 8)))); assertEquals(was.leads.getValue("1").col + 1, bb().leads.getValue("1").col, "$def ${m.message}"); m.message = null }
        b.orbit = b.orbit.copy(far = b.orbit.far * 1.5f); val s = put("slide_pot", 15f, -10f); val p = b.project.breadboard.parts.first { it.part == s }; val a = b.handles(p).single(); drag(at(a.at), at(a.at + a.rail!! * 0.25f)); assertEquals(0.75, m.project.circuit.parts.getValue(s).values["wiper"]!!.toDouble(), 0.03, "the cap stays under the finger") }

    @Test fun `the knobs of the supply itself set the voltage, and the frequency of a wave`() { open(); b.board(BoardType.HALF); rule.waitForIdle(); b.orbit = b.orbit.copy(far = b.orbit.far * 2f); val v = put("vsource", 12f, -19f); fun sig() = panelOf(m.project.circuit.parts.getValue(v))!!
        b.fitRequest++; rule.waitForIdle(); fun box() = b.project.breadboard.parts.single()
        fun knob(i: Int) = at(b.handles(box())[i].at)
        val was = box(); assertEquals(5.0, sig().level); drag(knob(0), knob(0) + Offset(140f, 0f)); val up = sig().level; assertTrue(up > 7, "$up"); drag(knob(1), knob(1) - Offset(60f, 0f)); assertTrue(sig().level in up - 1..up - 0.05, "from $up to ${sig().level}"); assertEquals(was, box()); m.undo(); assertEquals(up, sig().level)
        m.signal(v, Signal(Waveform.SINE, 0.0, 2.0, 1000.0), "t"); rule.waitForIdle(); drag(knob(1), knob(1) + Offset(120f, 0f)); assertTrue(sig().hertz > 2000, "${sig()}"); assertEquals(2.0, sig().swing); drag(knob(0), knob(0) + Offset(100f, 0f)); assertTrue(sig().swing > 3) }

    @Test fun `a part with two legs asks for its two holes`() { open(); b.board(BoardType.HALF); rule.waitForIdle(); b.choose(BoardTool.Place(PartDefId("led_red"))); assertEquals("anode (A)", b.leg(0)); val x = hole("c", 4)
        tap(at(x)); assertEquals(x, b.from); assertEquals(0, b.project.breadboard.parts.size); tap(at(hole("c", 28))); assertTrue("jumper wire" in m.message!!, m.message); assertEquals(x, b.from, "the first hole is kept"); assertEquals(0, b.project.breadboard.parts.size); m.message = null
        val y = hole("d", 6); tap(at(y)); assertNull(m.message); assertEquals(listOf(x, y), b.project.breadboard.parts.single().leads.values.toList()); assertEquals(b.project.breadboard.parts.single().part, b.parts.single().part, "it is highlighted with its two holes"); assertNull(b.from)
        // Pressing on one hole and letting go on the other does the same, and the next one can follow at once.
        drag(at(hole("b", 12)), at(hole("b", 15))); assertEquals(listOf(hole("b", 12), hole("b", 15)), b.project.breadboard.parts.last().leads.values.toList()); assertEquals(2, b.project.breadboard.parts.size) }

    @Test fun `a chip can be moved and turned freely until it is set in`() { open(); b.board(BoardType.HALF); rule.waitForIdle(); b.choose(BoardTool.Place(PartDefId("NE555"))); assertNotNull(b.held); assertNull(b.held!!.why, "it waits at a free place"); fun leads() = b.held!!.then(b.project).breadboard.parts.last().leads.getValue("1")
        fun ghost() = b.spot!!.let { at(V3(it.first * PITCH, TOP + 2f, it.second * PITCH)) }
        val was = leads(); val step = at(hole("c", 9)) - at(hole("c", 4)); val o = b.orbit; drag(ghost(), ghost() + step); assertEquals(was.col + 5, leads().col); assertEquals(o, b.orbit); assertEquals(0, b.project.breadboard.parts.size); b.rotate(); b.rotate(); assertNotEquals(was.row, leads().row)
        // Beside it, a finger turns the view and the chip stays; two fingers zoom without losing it.
        val now = leads(); val away = Offset(b.orbit.w / 2, b.orbit.h * 0.96f); drag(away, away + Offset(-120f, 0f)); assertTrue(b.orbit.yaw != o.yaw); glass.performTouchInput { pinch(Offset(500f, 400f), Offset(400f, 400f), Offset(700f, 400f), Offset(800f, 400f)) }; assertEquals(now, leads())
        assertTrue(b.setIn()); assertEquals(now, b.project.breadboard.parts.single().leads.getValue("1")); assertEquals(BoardTool.Hand, b.tool); assertEquals(1, b.parts.size); m.undo(); assertEquals(0, b.project.breadboard.parts.size) }

    private fun top(id: PartId) = b.picker.box(id).let { c -> at(V3((c.minOf { it.x } + c.maxOf { it.x }) / 2, c.maxOf { it.y }, (c.minOf { it.z } + c.maxOf { it.z }) / 2)) }

    @Test fun `several parts are picked, grouped, moved, turned and copied as one`() { open(); b.board(BoardType.FULL); rule.waitForIdle(); val x = put("pushbutton", 8f, 4.5f); val y = put("pushbutton", 14f, 4.5f); val z = put("pushbutton", 40f, 4.5f); b.clear(); rule.waitForIdle(); fun bb(id: PartId) = b.project.breadboard.parts.first { it.part == id }
        fun where(id: PartId) = b.placer.where(bb(id)).x
        fun ids() = b.parts.map { it.part }.toSet()
        m.adding = true; rule.waitForIdle(); tap(top(x)); tap(top(y)); assertEquals(setOf(x, y), ids()); tap(top(y)); assertEquals(setOf(x), ids()); tap(top(y))
        // A frame around the third one adds it, and the view stays where it is.
        val o = b.orbit; val t = top(z); drag(t + Offset(-90f, -90f), t + Offset(90f, 90f)); assertEquals(o, b.orbit); assertEquals(setOf(x, y, z), ids()); assertNull(b.frame); tap(top(z)); m.join(); m.adding = false; rule.waitForIdle(); assertEquals(setOf(x, y), m.group!!.parts)
        b.clear(); tap(top(x)); assertEquals(setOf(x, y), ids(), "a tap picks the group"); tap(top(x)); assertEquals(setOf(x), ids(), "a second tap picks the one"); b.clear(); tap(top(y))
        val was = m.project; val from = where(x) to where(y); val step = at(hole("c", 14)) - at(hole("c", 8)); drag(top(x), top(x) + step); assertEquals(from.first + 6, where(x), 1.1f, m.message); assertEquals(from.second - from.first, where(y) - where(x), 0.01f); assertEquals(setOf(x, y), ids()); m.undo(); assertEquals(was, m.project)
        b.rotate(); val turned = m.project; assertNotEquals(was.breadboard, turned.breadboard); m.undo()
        b.clear(); tap(top(x)); b.duplicate(); assertTrue(b.tool is BoardTool.Stamp); assertNull(b.held!!.why); assertEquals(was.breadboard, m.project.breadboard, "nothing changes until it is set in"); assertTrue(b.setIn(), m.message); assertEquals(5, b.project.breadboard.parts.size); assertEquals(2, m.project.circuit.groups.size); assertEquals(2, b.parts.size); assertTrue(ids().none { it == x || it == y }); assertEquals(5, m.project.circuit.parts.values.map { it.refDes }.toSet().size)
        b.lift(); assertEquals(3, m.project.circuit.parts.size); assertEquals(1, m.project.circuit.groups.size); b.lock(setOf(Thing.OfPart(x)), true); b.clear(); tap(top(y)); val now = m.project; drag(top(y), top(y) + step); assertEquals(now.breadboard, m.project.breadboard, "a locked one holds the others") }

    @Test fun `a highlight and a note lie on the bench, and neither disturbs the circuit`() { open(); b.board(BoardType.HALF); rule.waitForIdle(); val x = put("NE555", 12f, 5.5f); b.clear(); rule.waitForIdle(); tap(top(x)); fun plates() = b.shown(0, 0, 0).count { "${it.id}".startsWith("mark") }
        assertEquals(0, plates()); val bare = m.project.circuit.bare; m.highlight(HIGHLIGHTS[1].second); assertEquals(1, plates()); assertEquals(bare, m.project.circuit.bare); m.highlight(0); assertEquals(0, plates())
        b.clear(); b.write(); assertEquals(BoardTool.Write, b.tool); rule.waitForIdle(); tap(at(hole("b", 25))); (m.prompt as Prompt.Words).set("timer\nabout 7 Hz"); m.prompt = null; rule.waitForIdle(); fun note() = b.project.breadboard.notes.single()
            assertEquals(note().id, b.note); assertEquals(BoardTool.Hand, b.tool)
        val was = note(); val w = at(b.where(was)) - Offset(0f, 14f); b.clear(); drag(w, w + (at(hole("b", 20)) - at(hole("b", 25)))); assertTrue(note().x in was.x - 7..was.x - 4, "from ${was.x} to ${note().x}"); assertEquals(was.id, b.note); m.undo(); assertEquals(was, note(), "one drag is one step back"); b.paintNote(was.id, 5); assertEquals(5, note().color); b.select(Thing.OfNote(was.id)); b.lift(); assertEquals(0, b.project.breadboard.notes.size)
        tap(top(x)); b.write(); (m.prompt as Prompt.Words).set("U1"); assertEquals(x, note().part); val foot = b.where(note()); b.select(Thing.OfPart(x)); b.held = b.carryAll(4f, 0f); b.drop(); assertEquals(foot.x + 4 * PITCH, b.where(note()).x, 0.1f) }

    @Test fun `what is locked stays put, and its knob still turns`() { open(); b.board(BoardType.HALF); rule.waitForIdle(); val r = put("resistor", 20f, 4f); val id = put("potentiometer", 8f, 9f); fun bb() = b.project.breadboard.parts.first { it.part == id }
        val was = bb(); val body = at(b.placer.where(was).let { V3(it.x * PITCH, TOP + 1f, it.z * PITCH) } + V3(5f, 0f, 3f)); b.lock(setOf(Thing.OfPart(id)), true); rule.waitForIdle(); assertEquals(was.copy(locked = true), bb())
        val o = b.orbit; drag(body, body + Offset(90f, 0f)); assertEquals(was.copy(locked = true), bb()); assertTrue(b.orbit.yaw != o.yaw, "the view turns instead"); b.orbit = o; rule.waitForIdle()
        b.select(Thing.OfPart(id)); b.rotate(); assertTrue("locked" in m.message!!); b.lift(); assertEquals(was.copy(locked = true), bb())
        val k = b.handles(bb()).single(); drag(at(k.at), at(k.at) + Offset(120f, 0f)); assertTrue(m.project.circuit.parts.getValue(id).values.getValue("wiper").toDouble() > 0.6)
        // A board that moves takes it along; a locked board does not move.
        val board = b.project.breadboard.boards.single().id; assertNull(b.shift(board, 3, 0)!!.why); b.lock(b.things, true); assertTrue(b.allLocked); assertNotNull(b.shift(board, 3, 0)!!.why); assertTrue(b.project.breadboard.parts.first { it.part == r }.locked)
        b.lock(b.things, false); assertFalse(b.anyLocked); b.select(Thing.OfPart(id)); b.lift(); assertEquals(1, b.project.breadboard.parts.size) }

    @Test fun `bodies do not go through each other`() { open(); b.board(BoardType.HALF); rule.waitForIdle(); val a = put("potentiometer", 8f, 9f); val z = b.placer.where(b.project.breadboard.parts.single()); b.choose(BoardTool.Place(PartDefId("potentiometer"))); b.put(z.x, z.z); val h = b.held!!; if (h.why == null) { b.setIn(); val p = b.project.breadboard.parts.map(b.placer::where); assertTrue(kotlin.math.abs(p[0].x - p[1].x) >= 3.7f || kotlin.math.abs(p[0].z - p[1].z) >= 4.1f, "${p.map { it.x to it.z }}") } else assertTrue("in the way" in h.why!! || "plugged in" in h.why!!, "$a ${h.why}") }

    @Test fun `what does not fit is refused and stays where it was`() { open(); b.board(BoardType.HALF); rule.waitForIdle(); val chip = put("NE555", 8f, 5.5f); val before = m.project; assertEquals(8, before.breadboard.parts.single().leads.size)
        val c = b.placer.where(before.breadboard.parts.single()); val o = at(V3(c.x * PITCH, TOP + 3f, c.z * PITCH)); drag(o, o + (at(hole("c", 9)) - at(hole("c", 1))) * 6f); assertSame(before, m.project); assertNotNull(m.message); m.message = null
        b.choose(BoardTool.Place(PartDefId("transformer"))); tap(at(V3(20 * PITCH, TOP, 6 * PITCH))); assertFalse(b.setIn()); assertTrue("beside the board" in m.message!!, m.message); assertEquals(setOf(chip), m.project.circuit.parts.keys) }

    @Test fun `parts of the schematic wait to be placed and stay selected in both views`() { open(Examples.all.first { it.id == "blink" }.build(engineLibrary())); b.board(BoardType.FULL); rule.waitForIdle(); val n = b.waiting.size; val u = b.waiting.first { it.definition.v.contains("555") }
        b.choose(BoardTool.Place(u.definition, u.id)); tap(at(V3(20 * PITCH, TOP, 5.5f * PITCH))); assertEquals(n, b.waiting.size, "not before it is set in"); b.setIn(); assertEquals(n - 1, b.waiting.size); assertEquals(BoardTool.Hand, b.tool); assertEquals(listOf(u.id), m.selectedParts.map { it.id }); assertTrue(m.selection.all { (it as Item.Sym).part == u.id }); val parts = m.project.circuit.parts
        b.lift(); assertEquals(n, b.waiting.size); assertEquals(parts, m.project.circuit.parts, "taking it off the board leaves the schematic alone") }

    @Test fun `fingers turn, pan, zoom, undo and open the menu`() { open(); b.board(BoardType.HALF); rule.waitForIdle(); val o = b.orbit; val away = Offset(b.orbit.w / 2, b.orbit.h * 0.96f)
        drag(away, away + Offset(-150f, 0f)); assertTrue(b.orbit.yaw != o.yaw); assertEquals(o.at, b.orbit.at)
        val f = b.orbit.far; glass.performTouchInput { pinch(Offset(500f, 400f), Offset(300f, 400f), Offset(700f, 400f), Offset(900f, 400f)) }; assertTrue(b.orbit.far < f / 1.4f)
        val x = b.orbit.at; glass.performTouchInput { down(0, Offset(400f, 400f)); down(1, Offset(500f, 400f)); repeat(5) { moveBy(0, Offset(20f, 0f)); moveBy(1, Offset(20f, 0f)) }; up(0); up(1) }; assertTrue((b.orbit.at - x).length > 2, "from $x to ${b.orbit}"); assertEquals(1, m.project.breadboard.boards.size)
        glass.performTouchInput { longClick(Offset(600f, 300f), 700) }; assertEquals(1, menus); glass.performTouchInput { repeat(2) { down(it, Offset(400f + it * 80, 400f)) }; advanceEventTime(60); repeat(2) { up(it) } }; rule.waitForIdle(); assertEquals(0, m.project.breadboard.boards.size) }

    @Test fun `the guide shows each step, notices what is done by hand and ends`() { open(Examples.all.first { it.id == "blink" }.build(engineLibrary())); b.guiding = true; fun wait(f: () -> Boolean) = rule.waitUntil(20_000) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); f() }
        wait { b.step != null }; assertTrue(b.step!!.thing is Thing.OfBoard); b.doStep(); wait { b.step != null }; val chip = (b.step!!.thing as Thing.OfPart).id
        // The chip goes in by hand, somewhere else than proposed; the guide carries on from there.
        b.choose(BoardTool.Place(PartDefId("NE555"), chip)); b.step = null; rule.waitForIdle(); tap(at(V3(20 * PITCH, TOP, 5.5f * PITCH))); b.setIn(); assertEquals(1, b.project.breadboard.parts.size); wait { b.step != null }; assertTrue(b.step!!.thing != Thing.OfPart(chip))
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

    @Test fun `scope and multimeter read the blinker, and ohms works with the power off`() { open(Examples.all.first { it.id == "blink" }.build(engineLibrary())); kotlinx.coroutines.runBlocking { b.buildAll() }; rule.waitForIdle(); val l = b.live; val p = m.project; val u1 = p.circuit.parts.values.first { it.refDes == "U1" }; val r3 = p.circuit.parts.values.first { it.refDes == "R3" }
        fun wait(s: Int, what: String, ok: () -> Boolean) { val end = System.nanoTime() + s * 1_000_000_000L; while (!ok()) { assertTrue(System.nanoTime() < end, "$what; meter=${l.meter} ${l.set} says ${m.message}"); rule.mainClock.advanceTimeByFrame(); org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(5) } }
        val chip = p.breadboard.parts.first { it.part == u1.id }.leads; val res = p.breadboard.parts.first { it.part == r3.id }.leads
        // The probe tool, by hand.
        b.choose(BoardTool.Touch("CH1")); tap(at(chip.getValue("3"))); assertEquals(chip.getValue("3"), m.project.probe("CH1")?.at); assertEquals(BoardTool.Hand, b.tool)
        b.probe("CH2", chip.getValue("6")); b.probe("RED", chip.getValue("8")); b.probe("BLACK", chip.getValue("1"))
        rule.mainClock.autoAdvance = false; l.set = l.set.copy(time = 0.05, level = 2.0); l.power(); wait(40, "a picture") { l.capture?.triggered == true && l.capture!!.v[1] != null }; val q = Scope.measure(l.capture!!, 0)!!; assertEquals(6.9, q.hertz, 0.5); assertTrue(q.high > 3)
        wait(20, "5 V") { l.meter == "5 V" }; l.auto(); assertTrue(l.set.time in 0.02..0.1, "${l.set}")
        // The third channel becomes a clamp around the resistor's leg, the fourth around a wire: the LED's current, while the others go on.
        l.around.let { assertTrue(it.all { x -> x == null }) }; b.probe("CH3", res.getValue("1")); l.clamp(2, true); wait(30, "a current") { l.capture?.let { Scope.measure(it, 2) }?.let { it.high in 2e-3..12e-3 || it.low in -12e-3..-2e-3 } == true }; assertEquals("into R3 pin 1", l.around[2]); wait(30, "it blinks as well") { l.capture?.let { Scope.measure(it, 2) }?.let { kotlin.math.abs(it.hertz - q.hertz) < 0.5 } == true }
        val wire = p.breadboard.jumpers.first { j -> p.pinsAt(j.a, m.lib).any { it.part == u1.id && it.terminal.v == "VCC" } || p.pinsAt(j.a, m.lib).any { it.part == u1.id && it.terminal.v == "GND" } }; b.probe("CH4", wire.a); l.clamp(3, true); wait(20, "a wire") { l.around[3]?.startsWith("along the wire") == true && l.capture?.v?.get(3) != null }
        l.tune(l.set.copy(channels = l.set.channels + Channel(math = "CH1*CH3"))); l.fit(4); wait(10, "power") { (l.capture?.v?.getOrNull(4) != null) }; assertEquals("W", l.set.unit(4)); l.tune(l.set.copy(channels = l.set.channels.take(4)))
        // Current through the LED: the meter takes the place of the resistor's connection.
        l.power(); wait(5, "off") { !l.running }; l.meterMode = MeterMode.OHMS; b.probe("RED", res.getValue("1")); b.probe("BLACK", res.getValue("2")); val job = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch { l.measureOhms(m.project) }; wait(20, "ohms") { job.isCompleted }; assertEquals("330 Ω", l.meter)
        l.meterMode = MeterMode.AMPS; l.power(); wait(40, "current past the resistor") { l.meter?.contains("A") == true && l.troubles.any { it.unit == "A" } }; rule.mainClock.autoAdvance = true }

    private fun engineLibrary() = Services(ApplicationProvider.getApplicationContext(), engine).library
    companion object { private val engine by lazy { HostEngine() } }
}
