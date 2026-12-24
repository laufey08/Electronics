package bench.app

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import bench.app.board.*
import bench.app.editor.*
import bench.board.*
import bench.model.*
import bench.schematic.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowLooper
import kotlin.math.abs
import kotlin.test.*
import kotlin.test.Test

/** The circuit as it is drawn, running until somebody stops it. */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [36], application = Application::class)
class LiveSheetTest {
    private lateinit var m: EditorModel; private val lib get() = m.lib; private var job: Job? = null
    /** 5 V over 1 kΩ and 1 µF to ground, so the capacitor needs 5 ms to charge. */
    private fun open() { val s = Services(ApplicationProvider.getApplicationContext(), engine); var p = Project("t", "Test"); val e = Editor(s.library); fun put(d: String, x: Int, y: Int, v: String) { p = e.place(p, PartDefId(d), Placement(Pt(x, y)), values = mapOf("value" to v)).first }
        put("vsource", 0, 0, "5"); put("resistor", 10, -5, "1k"); put("capacitor", 10, 5, "1u"); p = e.wire(p, listOf(Pt(0, -3), Pt(0, -10), Pt(10, -10), Pt(10, -8))); val pins = pinPositions(p.circuit, p.schematic, s.library, Sheet.ROOT).map { it.second }; val low = pins.filter { it.x == 10 }.maxOf { it.y }; val mid = pins.filter { it.x == 10 && it.y > -5 }.minOf { it.y }; val cap = pins.filter { it.x == 10 && it.y > 0 }.minOf { it.y }
        if (mid != cap) p = e.wire(p, listOf(Pt(10, mid), Pt(10, cap))); p = e.label(p, Pt(0, 3), GROUND, LabelKind.GROUND); p = e.label(p, Pt(10, low), GROUND, LabelKind.GROUND); m = EditorModel(s, p.withNets(s.library)) }
    private fun start() { val main = CoroutineScope(Dispatchers.Main); if (!m.live.on) m.live.power(); job = main.launch { m.live.run { delay(8) } } }
    private fun until(why: String, seconds: Int = 20, f: () -> Boolean) { val end = System.nanoTime() + seconds * 1_000_000_000L; while (!f()) { assertTrue(System.nanoTime() < end, "$why: ${m.message}, t=${m.live.time}, on=${m.live.on}, meter=${m.live.meter}"); ShadowLooper.idleMainLooper(8, java.util.concurrent.TimeUnit.MILLISECONDS); Thread.sleep(4) } }
    private fun wait(ms: Int) { val end = System.nanoTime() + ms * 1_000_000L; until("waiting") { System.nanoTime() > end } }
    @After fun close() { job?.cancel(); ShadowLooper.idleMainLooper() }

    @Test fun `it runs on, pauses, steps and starts again`() { open(); m.live.setup = RunSetup(speed = 0.01); start(); until("time goes on") { m.live.time > 1e-3 }; m.live.pause(); wait(300); val at = m.live.time; wait(300); assertEquals(at, m.live.time); assertTrue(m.live.running)
        m.live.step(); until("a step") { m.live.paused }; wait(100); val by = m.live.time - at; assertTrue(by in 5e-4..5e-3, "$by"); m.live.pause(); val then = m.live.time; until("goes on") { m.live.time > then + 1e-3 }; m.live.restart(); until("from the start") { m.live.running && m.live.time in 1e-6..2e-3 }
        m.live.setup = m.live.setup.copy(until = 4e-3); m.live.restart(); until("pauses by itself") { m.live.paused }; assertTrue(m.live.time in 4e-3..6e-3, "${m.live.time}") }

    @Test fun `already settled means the capacitor is full`() { open(); m.live.setup = RunSetup(speed = 1e-6, settled = true); val c = m.project.circuit.parts.values.first { it.definition.v == "capacitor" }.id; start(); until("a reading") { m.live.reading(c) != null }; assertEquals(5.0, abs(m.live.reading(c)!!.volts), 0.01)
        m.live.setup = m.live.setup.copy(settled = false); m.live.restart(); wait(600); until("empty") { m.live.reading(c)?.let { abs(it.volts) < 0.1 } == true } }

    @Test fun `the multimeter reads the drawing`() { open(); val l = m.leads; l.pick("RED"); assertEquals("RED", l.placing); assertFalse(l.put("RED", 40.0, 40.0, null)); assertTrue(l.put("RED", 5.2, -9.7, null)); assertEquals("BLACK", l.placing, "the other probe follows"); assertTrue(l.put("BLACK", 0.0, 3.0, null)); assertNull(l.placing); assertTrue(l.where("RED")!!.startsWith("V(")); 
        start(); until("5 V") { m.live.meter == "5 V" }
        // Current through the wire: 5 V charging through 1 k has died out after some milliseconds; a resistor instead of the capacitor keeps it going.
        val c = m.project.circuit.parts.values.first { it.definition.v == "capacitor" }; m.edit("Swap") { it.copy(circuit = it.circuit.copy(parts = it.circuit.parts + (c.id to c.copy(definition = PartDefId("resistor"), values = mapOf("value" to "4k"))))) }; m.live.meterMode = MeterMode.AMPS; until("1 mA") { m.live.meter == "1 mA" }
        m.live.power(); job?.cancel(); wait(100); m.live.meterMode = MeterMode.OHMS; CoroutineScope(Dispatchers.Main).launch { m.live.measureOhms(m.project) }; until("5 kΩ") { m.live.meter == "5 kΩ" }
        m.undo(); m.leads.remove("RED"); assertNull(m.leads.where("RED")) }

    @Test fun `everything has the name that plots use`() { open(); val w = m.project.schematic.wires.first(); val v = branchName(m, Item.W(w.id), w.a)!!; assertTrue(Regex("V\\(\\w+\\)").matches(v), v); assertEquals("V(0)", branchName(m, Item.L(m.project.schematic.labels[0].id), Pt(0, 0))); val r = m.project.circuit.parts.values.first { it.definition.v == "resistor" }; assertEquals("I(R1)", branchName(m, Item.Sym(r.id, 0), Pt(0, 0)))
        start(); until("live values") { branchSays(m, Item.W(w.id), w.a)?.startsWith("$v = 5 V") == true } }

    @Test fun `turning says which way`() { open(); m.edit("Pot") { m.ed.place(it, PartDefId("potentiometer"), Placement(Pt(30, 0))).first }; val p = m.project.circuit.parts.values.first { it.definition.v == "potentiometer" }; val d = dialOf(lib.of(m.project.circuit, p), p)!!; m.turn(p.id, d, 0.8); assertEquals(1, m.turned!!.way); m.turn(p.id, d, 0.7); assertEquals(-1, m.turned!!.way); val (_, _, s) = explained(m)!!; assertEquals(listOf("7 kΩ", "3 kΩ"), s.map { it.say }) }
    companion object { private val engine by lazy { HostEngine() } }
}
