package bench.app

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import bench.app.design.*
import bench.app.editor.*
import bench.app.home.*
import bench.model.*
import bench.schematic.*
import bench.sim.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.io.File
import kotlin.math.abs
import kotlin.test.*
import kotlin.test.Test

/** Uses the app the way a person does: with fingers on the canvas, not by calling the model. */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [36], application = Application::class, qualifiers = TABLET)
class UseTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var s: Services; private lateinit var m: EditorModel; private lateinit var v: Viewport; private var menus = 0
    @Before fun start() { s = Services(ApplicationProvider.getApplicationContext(), engine) }
    private fun open(p: Project = Project("t", "Test")) { m = EditorModel(s, p); v = Viewport(1f); rule.setContent { BenchTheme(Look(haptics = false)) { SchematicCanvas(m, v, { _, _, _ -> menus++ }) } }; rule.waitForIdle() }
    private val canvas get() = rule.onNodeWithContentDescription("Schematic", substring = true)
    private fun at(x: Int, y: Int) = Offset(v.px(x.toDouble()), v.py(y.toDouble()))
    private fun tap(x: Int, y: Int) { canvas.performTouchInput { click(at(x, y)) }; rule.waitForIdle() }
    private fun drag(a: Pt, b: Pt) { canvas.performTouchInput { down(at(a.x, a.y)); for (i in 1..8) { moveTo(at(a.x, a.y) + (at(b.x, b.y) - at(a.x, a.y)) * (i / 8f)) }; up() }; rule.waitForIdle() }
    private fun fingers(n: Int) { canvas.performTouchInput { repeat(n) { down(it, Offset(400f + it * 80, 400f)) }; advanceEventTime(60); repeat(n) { up(it) } }; rule.waitForIdle() }
    private fun run() { m.run(); rule.waitUntil(60_000) { org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle(); m.running == null }; assertEquals(emptyList(), m.problems.filter { it.fatal }.map { it.what }) }

    @Test fun `draw an RC filter by hand, simulate it and measure it`() { open()
        fun place(def: String, x: Int, y: Int, rot: Int = 0): PartId { val had = m.project.circuit.parts.keys; m.choose(Tool.Place(PartDefId(def), rot)); tap(x, y); return (m.project.circuit.parts.keys - had).single() }
        val src = place("vsource", -10, 0); val r = place("resistor", -4, -3, 1); val c = place("capacitor", 4, 0)
        m.value(src, "value", "PULSE(0 1 0 1n 1n 1 2)"); m.value(r, "value", "1k"); m.value(c, "value", "1u")
        m.choose(Tool.Wire); drag(Pt(-10, -3), Pt(-7, -3)); drag(Pt(-1, -3), Pt(4, -3)); m.choose(Tool.Ground); tap(-10, 3); tap(4, 3); m.choose(Tool.Select)
        assertEquals(emptyList(), m.findings.filter { it.error }.map { it.what }); assertEquals(3, m.project.circuit.nets.values.count { it.pins.isNotEmpty() })
        m.setAnalysis(".tran 0 5m 0 5u"); run(); assertEquals(Tool.Probe, m.tool); tap(1, -3)
        val t = m.wave.all.single().text; val d = m.latest!!; val g = Signals(d.project, s.library, d.result.runs[0].plots.first { it.sweep != null })
        assertEquals(0.632, Span.at(g.x, Trace.eval(t, g).re, 1e-3), 0.003)
        tap(-4, -3); assertTrue(m.wave.all.any { it.text == "I(R1)" }, m.wave.all.joinToString { it.text }); tap(1, -3); assertEquals(1, m.wave.all.size) }

    @Test fun `a locked symbol stays put and a drag on it moves the view`() { open(Examples.all.first().build(s.library)); m.showPart("R1"); rule.waitForIdle(); fun place() = m.project.schematic.symbols.first { it.part == m.selectedParts.single().id }
        val was = place(); val q = was.place.at; m.lock(true); val o = v.ox
        drag(q, Pt(q.x + 5, q.y)); assertEquals(was.copy(locked = true), place()); assertTrue(v.ox > o); m.rotate(); assertTrue("locked" in m.message!!); m.delete(); m.nudge(Pt(1, 0)); assertEquals(was.copy(locked = true), place())
        m.selectAll(); val all = m.project.schematic.symbols.associate { it.part to it.place }; m.nudge(Pt(0, 1)); assertEquals(1, m.project.schematic.symbols.count { it.place == all[it.part] }, "only the locked one stays"); m.showPart("R1"); m.lock(false); val r = place().place.at; drag(r, Pt(r.x, r.y - 4)); assertNotEquals(r, place().place.at) }

    @Test fun `a group is picked, moved, copied and highlighted as one`() { open(Examples.all.first { it.id == "ce" }.build(s.library)); fun id(r: String) = m.project.circuit.parts.values.first { it.refDes == r }.id
        fun sym(r: String) = m.project.schematic.symbols.first { it.part == id(r) }.place.at
        val refs = m.project.circuit.parts.values.map { it.refDes }.filter { it.startsWith("R") }.take(2); val (a, c) = refs
        m.adding = true; m.selection = emptySet(); tap(sym(a).x, sym(a).y); tap(sym(c).x, sym(c).y); assertEquals(2, m.selectedParts.size); m.join(); m.adding = false; assertNotNull(m.group); m.selection = emptySet(); tap(sym(a).x, sym(a).y); assertEquals(setOf(id(a), id(c)), m.selectedParts.map { it.id }.toSet()); tap(sym(a).x, sym(a).y); assertEquals(listOf(id(a)), m.selectedParts.map { it.id })
        m.selection = emptySet(); val was = m.project; val p = sym(a); val q = sym(c); drag(p, Pt(p.x - 3, p.y)); assertEquals(sym(a) - p, sym(c) - q); assertNotEquals(p, sym(a)); m.undo(); assertEquals(was.schematic, m.project.schematic); m.selection = emptySet(); tap(p.x, p.y); m.highlight(HIGHLIGHTS[0].second); assertEquals(HIGHLIGHTS[0].second, m.group!!.color); m.duplicate(); assertEquals(2, m.project.circuit.groups.size); assertEquals(2, m.selectedParts.size); assertNotNull(m.group); m.delete(); assertEquals(1, m.project.circuit.groups.size); m.selection = emptySet(); tap(p.x, p.y); m.part(); assertEquals(0, m.project.circuit.groups.size) }

    @Test fun `fingers undo, redo, zoom, pan and open the menu`() { open(Examples.all.first().build(s.library)); val before = m.project; m.showPart("R1"); rule.waitForIdle(); val sym = m.project.schematic.symbols.first { m.project.circuit.parts[it.part]!!.refDes == "R1" }.place.at
        m.selection = emptySet(); drag(sym, Pt(sym.x, sym.y - 4)); assertNotEquals(before.schematic, m.project.schematic); assertEquals(before.circuit.nets.values.map { it.pins }.toSet(), m.project.circuit.nets.values.map { it.pins }.toSet())
        fingers(2); assertEquals(before.schematic, m.project.schematic); fingers(3); assertNotEquals(before.schematic, m.project.schematic)
        val z = v.scale; canvas.performTouchInput { pinch(Offset(500f, 400f), Offset(300f, 400f), Offset(700f, 400f), Offset(900f, 400f)) }; assertTrue(v.scale > z * 1.5, "${v.scale} from $z"); val edits = m.project
        val x = v.ox; canvas.performTouchInput { down(0, Offset(400f, 400f)); down(1, Offset(500f, 400f)); repeat(5) { moveBy(0, Offset(20f, 0f)); moveBy(1, Offset(20f, 0f)) }; up(0); up(1) }; assertEquals(100f, v.ox - x, 25f); assertSame(edits, m.project)
        canvas.performTouchInput { longClick(Offset(600f, 300f), 700) }; assertEquals(1, menus)
        canvas.performTouchInput { down(Offset(5f, 5f)); moveTo(Offset(600f, 400f)); moveTo(Offset(1270f, 810f)); up() }; v.scale = 6f; m.selectAll(); assertTrue(m.selection.size > 6) }

    @Test fun `a selected resistor can be turned and deleted with its wires intact elsewhere`() { open(Examples.all.first { it.id == "ce" }.build(s.library)); m.showPart("R5"); m.rotate(); m.mirror(); m.delete(); assertTrue(m.project.circuit.parts.values.none { it.refDes == "R5" }); repeat(3) { m.undo() }; assertEquals(Examples.all.first { it.id == "ce" }.build(s.library).withNets(s.library).circuit.nets, m.project.circuit.nets) }

    private fun import(name: String, b: ByteArray): Import { val f = File(s.context.cacheDir, name); f.writeBytes(b); return runBlocking { importFile(s, s.context, Uri.fromFile(f)) } }
    @Test fun `broken and strange files are refused with a reason`() {
        val good = java.io.ByteArrayOutputStream().also { ProjectFile.write(Examples.all.first().build(s.library), it) }.toByteArray()
        assertIs<Import.Ok>(import("a.bench", good)); val r = java.util.Random(4)
        for (i in 0 until 60) { val b = good.copyOf(if (i % 2 == 0) good.size else r.nextInt(good.size)); repeat(6) { if (b.isNotEmpty()) b[r.nextInt(b.size)] = r.nextInt(256).toByte() }; import("b.bench", b) } // any answer, but never an exception
        assertIs<Import.Bad>(import("c.bin", ByteArray(5000) { r.nextInt(256).toByte() })); assertIs<Import.Bad>(import("d.txt", ByteArray(0))); assertTrue((import("e.asc", "Version 4\nSHEET 1 880 680".toByteArray()) as Import.Bad).why.isNotBlank())
        assertEquals(1, (import("g.asc", "Version 4\nSHEET 1 880 680\nWIRE 96 96 0 96\nFLAG 0 96 in\nFLAG 96 176 0\nSYMBOL res 80 80 R0\nSYMATTR InstName R1\nSYMATTR Value 1k\n".toByteArray()) as Import.Ok).project.circuit.parts.size)
        assertTrue("KiCad 6" in (import("h.sch", "EESchema Schematic File Version 4\n".toByteArray()) as Import.Bad).why)
        val n = import("f.cir", "* divider\nV1 in 0 10\nR1 in out 1k\nR2 out 0 1k\nX9 a b nothere\n.op\n.end\n".toByteArray()) as Import.Ok; assertEquals(3, n.project.circuit.parts.values.count { it.refDes in setOf("V1", "R1", "R2") }); assertNotNull(n.note) }

    @Test fun `pictures are made`() { val p = Examples.all.first { it.id == "psu" }.build(s.library)
        assertTrue(Export.pngFull(s.drawing, p, Sheet.ROOT).size > 5000); assertTrue("<svg" in Export.svg(s.drawing, p, Sheet.ROOT).take(200)) } // PDF needs a real Android; the test environment has no PDF writer

    @Test fun `the device check passes and the big test circuit is valid`() { val out = ArrayList<String>(); runBlocking { simulate(s) { out += it } }; println(out.joinToString("\n")); assertEquals(5, out.size); assertTrue(out.all { it.startsWith("OK") }, out.joinToString("\n"))
        val b = bench.board.Builder(s.library).all(bigCircuit(s, 50)); assertEquals(101, b.breadboard.parts.size); assertEquals(0, bench.board.Differences(s.library).list(b).size)
        val p = bigCircuit(s); assertEquals(201, p.circuit.parts.size); assertEquals(emptyList(), Erc(s.library).check(p).filter { it.error }.map { it.what }); val r = s.simulator.simulate(p, ".tran 1m"); assertTrue(r.ok, r.problems.toString()) }

    @Test fun `my own part is saved, placed with its values and removed`() { open(Examples.all.first().build(s.library)); m.showPart("R1"); val r = m.selectedParts.single(); m.value(r.id, "value", "3.3k")
        runBlocking { s.keep(SavedPart.of(m.project, m.selectedParts.single(), "t1", "My pull-up")) }; val own = s.myParts.value.single(); m.place(own.definition, Pt(40, 0), saved = own); assertEquals("3.3k", m.selectedParts.single().values["value"]); assertNotEquals(r.id, m.selectedParts.single().id)
        runBlocking { s.forget(own) }; assertEquals(emptyList(), s.myParts.value) }

    @Test fun `full storage is reported and nothing crashes`() { open(Examples.all.first().build(s.library).copy(id = "full")); val dir = s.dir; dir.deleteRecursively(); dir.writeText("in the way"); var seen: Throwable? = null; val old = Thread.getDefaultUncaughtExceptionHandler(); Thread.setDefaultUncaughtExceptionHandler { _, e -> seen = e }
        try { m.showPart("R1"); m.value(m.selectedParts.single().id, "value", "7k"); m.saveNow(); rule.waitUntil(10_000) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); m.message?.startsWith("Saving failed") == true }; assertNull(seen); assertFalse(m.saved) } finally { Thread.setDefaultUncaughtExceptionHandler(old); dir.delete() } }
    @Test fun `old readings disappear when a value changes`() { open(Examples.all.first().build(s.library)); m.command = ".op"; m.run(); rule.waitUntil(60_000) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); m.running == null }; val d = assertNotNull(m.readings); assertFalse(d.stale(m.project)); m.showPart("R1"); m.value(m.selectedParts.single().id, "value", "99k"); assertTrue(d.stale(m.project)) }

    @Test fun `someone who never pauses is saved too`() { open(Examples.all.first().build(s.library).copy(id = "busy")); m.showPart("R1"); val id = m.selectedParts.single().id; val end = System.nanoTime() + 4_000_000_000; var k = 0
        while (System.nanoTime() < end && !s.store.file("busy").exists()) { m.value(id, "value", "${++k}k"); Thread.sleep(200); org.robolectric.shadows.ShadowLooper.idleMainLooper(200, java.util.concurrent.TimeUnit.MILLISECONDS) }; assertTrue(s.store.file("busy").exists()); assertTrue(k < 15, "$k")
        val last = "${++k}k"; m.value(id, "value", last); rule.waitUntil(10_000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS); m.saved }; assertEquals(last, s.store.load("busy").project.circuit.parts.getValue(id).values["value"]) }

    @Test fun `saved projects come back after the app is closed`() = runBlocking { open(Examples.all.first().build(s.library).copy(id = "keep")); m.showPart("R1"); m.value(m.selectedParts.single().id, "value", "2.2k"); m.saveNow(); rule.waitUntil(10_000) { s.store.file("keep").exists() && runCatching { s.store.load("keep").project.circuit.parts.values.first { it.refDes == "R1" }.values["value"] }.getOrNull() == "2.2k" }
        val again = Services(s.context, engine); again.index.ids(); again.reindex(); assertTrue("keep" in again.index.ids()) }

    companion object { private val engine by lazy { HostEngine() } }

    /** The LED is dropped on a wire that is already there, and the wiper stays open: that must simply work. */
    private fun dimmer() { open(); fun place(def: String, x: Int, y: Int, rot: Int = 0): PartId { val had = m.project.circuit.parts.keys; m.choose(Tool.Place(PartDefId(def), rot)); tap(x, y); return (m.project.circuit.parts.keys - had).single() }
        val src = place("vsource", -10, 0); val pot = place("potentiometer", 6, 0); m.value(src, "value", "5"); m.value(pot, "value", "10k"); val pin = pinPositions(m.project.circuit, m.project.schematic, s.library, Sheet.ROOT).toMap(); val top = pin.getValue(PinRef(pot, TerminalId("1"))); val low = pin.getValue(PinRef(pot, TerminalId("2")))
        m.choose(Tool.Wire); drag(Pt(-10, -3), Pt(-10, -8)); drag(Pt(-10, -8), Pt(top.x, -8)); drag(Pt(top.x, -8), top); m.choose(Tool.Ground); tap(-10, 3); tap(low.x, low.y); place("led_blue", -2, -8, 3); m.choose(Tool.Select); assertEquals(emptyList(), m.findings.map { it.what }) }
    private fun amps(): Double { val d = m.latest!!; return abs(Signals(d.project, s.library, d.result.runs[0].plots[0]).current("V1")!!.re[0]) }

    @Test fun `an LED dropped on a wire is in the circuit, and an open wiper does no harm`() { dimmer(); m.setAnalysis(".op"); run(); assertEquals(0.24e-3, amps(), 0.01e-3) }
    @Test fun `a potentiometer is turned with a finger and the result follows`() { dimmer(); val pot = m.project.circuit.parts.values.first { it.definition.v == "potentiometer" }
        val pin = pinPositions(m.project.circuit, m.project.schematic, s.library, Sheet.ROOT).toMap(); val w = pin.getValue(PinRef(pot.id, TerminalId("W"))); val low = pin.getValue(PinRef(pot.id, TerminalId("2"))); m.edit("Wire") { m.ed.wire(it, m.ed.route(w, low, true)) }
        m.setAnalysis(".op"); run(); val was = amps(); val before = m.project; m.choose(Tool.Select); val k = m.draw.knobs(m.project, m.sheet).single(); val from = Offset(v.px(k.x), v.py(k.y))
        canvas.performTouchInput { down(from); repeat(10) { moveBy(Offset(0f, if (it == 9) -1f else -8f)) }; up() }; val pos = m.project.circuit.parts.getValue(pot.id).values["wiper"]; assertNotNull(pos); assertNotEquals("0.5", pos)
        rule.waitUntil(60_000) { org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle(); m.running == null && m.latest!!.project.circuit.parts.getValue(pot.id).values["wiper"] == pos }; assertTrue(abs(amps() - was) > 0.02e-3, "${amps()} was $was"); m.undo(); assertEquals(before.circuit.parts, m.project.circuit.parts) }
    @Test fun `parts and wires laid over each other by hand join up`() { open(); fun id(def: String) = m.project.circuit.parts.values.first { it.definition.v == def }.id
        fun net(def: String, t: String) = m.project.circuit.nets.values.firstOrNull { PinRef(id(def), TerminalId(t)) in it.pins }?.id
        // An upright resistor put across a wire turns into it.
        m.choose(Tool.Wire); drag(Pt(-20, 0), Pt(20, 0)); m.choose(Tool.Place(PartDefId("resistor"))); tap(0, 1); assertEquals(2, m.project.schematic.wires.size); assertNotNull(net("resistor", "1")); assertNotNull(net("resistor", "2")); assertNotEquals(net("resistor", "1"), net("resistor", "2"))
        // A wire drawn right through a capacitor becomes two.
        m.choose(Tool.Place(PartDefId("capacitor"), 3)); tap(0, 12); m.choose(Tool.Wire); drag(Pt(-20, 12), Pt(20, 12)); assertEquals(4, m.project.schematic.wires.size); assertNotEquals(net("capacitor", "1"), net("capacitor", "2"))
        // A loose LED dragged onto a wire goes into it.
        m.choose(Tool.Place(PartDefId("led_blue"))); tap(12, -9); m.choose(Tool.Select); m.selection = emptySet(); drag(Pt(12, -9), Pt(12, 0)); assertNotNull(net("led_blue", "A")); assertNotNull(net("led_blue", "K")); assertNotEquals(net("led_blue", "A"), net("led_blue", "K"))
        // A wire let go on the body of a part joins its nearest pin.
        m.choose(Tool.Place(PartDefId("inductor"), 3)); tap(0, -10); m.choose(Tool.Wire); drag(Pt(-20, -10), Pt(-1, -10)); val left = pinPositions(m.project.circuit, m.project.schematic, s.library, Sheet.ROOT).filter { it.first.part == id("inductor") }.minBy { it.second.x }.first; assertTrue(m.project.circuit.nets.values.any { left in it.pins })
        // Only from pin to pin behind a part: nothing is drawn, and the reason is given.
        val was = m.project; val ends = pinPositions(was.circuit, was.schematic, s.library, Sheet.ROOT).filter { it.first.part == id("inductor") }.map { it.second }.sortedBy { it.x }; m.message = null; drag(ends[0], ends[1]); assertSame(was, m.project); assertTrue(m.message!!.contains("around")) }
    @Test fun `a switch flips when touched`() { open(); m.choose(Tool.Place(PartDefId("switch"))); tap(0, 0); m.choose(Tool.Select); m.selection = emptySet(); val id = m.project.circuit.parts.keys.single(); fun state() = m.project.circuit.parts.getValue(id).values["state"]
        val was = state(); tap(0, 0); val now = state(); assertNotEquals(was, now); tap(0, 0); assertNotEquals(now, state()) }
}
