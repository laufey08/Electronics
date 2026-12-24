package bench.app

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.test.core.app.ApplicationProvider
import bench.app.code.*
import bench.app.design.*
import bench.app.editor.*
import bench.firmware.Sample
import bench.model.*
import bench.schematic.*
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.*
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowLooper
import kotlin.test.*

/** Writing a program, checking it, putting it on a chip that runs in the circuit, and looking at what it does. */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [36], application = Application::class, qualifiers = TABLET)
class CodeTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var m: EditorModel; private val k get() = m.code; private var job: Job? = null
    @AfterTest fun stop() { job?.cancel(); if (m.live.on) m.live.power() }
    /** An Uno with a LED at pin 9 and a potentiometer at A0. */
    private fun open() { val s = Services(ApplicationProvider.getApplicationContext(), engine); val e = Editor(s.library); var p = Project("t", "Fading light"); val (q, uno) = e.place(p, PartDefId("arduino_uno"), Placement(Pt(0, 0))); p = q
        fun at(t: String) = pinPositions(p.circuit, p.schematic, s.library, Sheet.ROOT).first { it.first == PinRef(uno, TerminalId(t)) }.second
            fun net(n: String, a: Pt) { p = e.label(p, a, n, if (n == GROUND) LabelKind.GROUND else LabelKind.NET) }
        fun two(d: String, y: Int, a: String, b: String, v: Map<String, String> = emptyMap()) { val (r, id) = e.place(p, PartDefId(d), Placement(Pt(24, y)), values = v); p = r; val pins = pinPositions(p.circuit, p.schematic, s.library, Sheet.ROOT).filter { it.first.part == id }; net(a, pins[0].second); net(b, pins[1].second) }
        two("resistor", 0, "led", "mid", mapOf("value" to "330")); two("led_red", 12, "mid", GROUND); net("led", at("D9")); net(GROUND, at("GND")); m = EditorModel(s, p); m.fitRequest++ }
    private fun start() { job = CoroutineScope(Dispatchers.Main).launch { while (true) { if (m.live.on) m.live.run { delay(8) }; delay(8) } } }
    private fun until(why: String, seconds: Int = 30, f: () -> Boolean) { val end = System.nanoTime() + seconds * 1_000_000_000L; while (!f()) { assertTrue(System.nanoTime() < end, "$why: ${m.message}, t=${m.live.time}, on=${m.live.on}, ${k.problems}, ${k.says}"); ShadowLooper.idleMainLooper(8, java.util.concurrent.TimeUnit.MILLISECONDS); Thread.sleep(4) } }
    private fun write(t: String) = k.type(TextFieldValue(t, TextRange(t.length)))
    private val part get() = k.part!!; private val log get() = m.live.log(part.refDes)

    @Test fun `mistakes are shown at their line and nothing is uploaded`() { open(); k.show(); assertEquals(Sample.EMPTY, k.value.text); write("void setup() {\n  int a = 1\n}\nvoid loop() { }\n"); k.upload(m.live); until("an answer") { k.problems.isNotEmpty() }
        assertEquals(2, k.problems[0].line); assertFalse(m.live.on); assertEquals("", k.firmware(part.id)!!.hex); assertEquals(k.value.text, k.firmware(part.id)!!.source); m.undo(); k.refresh(); assertEquals(Sample.EMPTY, k.value.text); m.redo(); k.refresh(); assertTrue("int a" in k.value.text) }

    @Test fun `upload, talk, stop at a line, step, go on, and a new program`() { open(); start(); k.show()
        write("int n = 0;\nvoid setup() {\n  Serial.begin(9600);\n  Serial.println(\"start\");\n}\nvoid loop() {\n  if (Serial.available()) {\n    int c = Serial.read();\n    n += c;\n    Serial.print(\"n:\");\n    Serial.println(n);\n  }\n}\n")
        k.upload(m.live); until("start") { log.lines.any { it.text == "start" } }; assertTrue("Uploaded" in k.says!!); assertFalse(k.firmware(part.id)!!.stale)
        val c = m.live.chip(part.refDes)!!; k.mark(9); assertEquals(setOf(9), k.marks(part.id, k.file)); until("breakpoint sent") { true.also { ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS) } }; m.live.tell(bench.sim.Chips.type(part.refDes, byteArrayOf(5)))
        until("it stops") { k.standing(part, m.live) != null }; assertEquals(k.file to 9, k.standing(part, m.live)); val x = k.image(part.id)!!.globals.first { it.name == "n" }.address; assertEquals(0, c.data(x)); repeat(10) { ShadowLooper.idleMainLooper(8, java.util.concurrent.TimeUnit.MILLISECONDS); Thread.sleep(8) }; val t = m.live.time
        k.step(part, m.live); until("the next line") { k.standing(part, m.live)?.second == 10 }; assertEquals(5, m.live.chip(part.refDes)!!.data(x)); assertTrue(m.live.time - t < 1e-3, "${m.live.time - t}")
        k.goOn(part, m.live); until("it goes on") { log.lines.any { it.text == "n:5" } }; assertEquals(listOf("n"), log.names)
        // A line above moves the breakpoint along; the old program stays on the chip until the next upload.
        write("// new\n" + k.value.text.replace("start", "again")); assertEquals(setOf(10), k.marks(part.id, k.file)); k.keep(); assertTrue(k.firmware(part.id)!!.stale); k.upload(m.live); until("again") { log.lines.any { it.text == "again" } }
        k.mark(10); assertEquals(emptySet(), k.marks(part.id, k.file)); m.undo(); until("the old program is back") { log.lines.last().text == "start" }; assertEquals(emptyMap(), m.live.stopped) }

    @Test fun `a new program frees a chip that stands at a breakpoint`() { open(); start(); k.show(); write("void setup() {\n  Serial.begin(9600);\n  Serial.println(1);\n}\nvoid loop() { }\n"); k.mark(3); k.upload(m.live); until("it stops before the first line it prints") { k.standing(part, m.live)?.second == 3 }; assertTrue(log.lines.isEmpty()); k.mark(3); k.upload(m.live); until("it runs") { log.lines.any { it.text == "1" } } }

    @Test fun `files come in and are named`() { open(); k.show(); k.add("led.h", "const int led = 9;\n"); assertEquals("led.h", k.file); assertFalse(k.main); k.open("sketch.ino"); write("#include \"led.h\"\nvoid setup() { analogWrite(led, 9); }\nvoid loop() { }\n"); k.check(); until("fits") { k.says != null }; assertEquals(emptyList(), k.problems)
        assertNotNull(k.wrong("led.h", part.id)); assertNotNull(k.wrong("a b.h", part.id)); assertNull(k.wrong("b.cpp", part.id)); k.open("led.h"); k.rename("pin.h"); k.check(); until("missing file") { k.problems.isNotEmpty() }; assertEquals("sketch.ino", k.file); m.undo(); k.refresh()
        k.import("Blink one.ino", "\uFEFFvoid setup() { }\r\nvoid loop() { }\r\n".toByteArray()); assertEquals("Blinkone.ino", k.file); assertEquals("void setup() { }\nvoid loop() { }\n", k.value.text); assertEquals(1, k.files(part.id).size)
        k.import("x.hex", ":020000000C94".toByteArray()); assertNotNull(m.message); assertEquals("Blinkone.ino", k.file); k.import("x.hex", ":0400000012345678E8\n:00000001FF\n".toByteArray()); assertTrue(k.files(part.id).isEmpty()); assertEquals("x.hex", k.firmware(part.id)!!.name); m.undo(); k.refresh(); assertEquals("Blinkone.ino", k.file) }

    /** The circuit runs with the pictures, so the clock of the screen is moved by hand. */
    private fun wait(ms: Int = 0, f: () -> Boolean = { true }) { val end = System.nanoTime() + 60_000_000_000L; var past = 0; while (past < ms || !f()) { assertTrue(System.nanoTime() < end, "${m.message} ${k.problems} ${m.live.time}"); rule.mainClock.advanceTimeBy(16); ShadowLooper.idleMainLooper(16, java.util.concurrent.TimeUnit.MILLISECONDS); Thread.sleep(8); past += 16 }; if (ms == 0) wait(300) }
    private fun shot(name: String) { rule.onAllNodes(isRoot()).onLast().captureRoboImage("build/screens/$name.png") }
    private fun screens(name: String, look: Look) { open(); k.show(); k.start("fade", Sample.forChip("atmega328p").first { it.id == "fade" }.text); rule.setContent { BenchTheme(look) { EditorScreen(m) {} } }; rule.mainClock.autoAdvance = false; wait(700); shot("$name-write")
        rule.runOnUiThread { k.mark(24); write(k.value.text.replace("level += change;", "level += chnge;").replace("delay(20);", "delay(20)")); k.check() }; wait { k.problems.isNotEmpty() }; shot("$name-mistakes")
        rule.runOnUiThread { k.start("knob", "int turn = 0;\nfloat volts;\nchar greet[8] = \"hello\";\nvoid setup() {\n  Serial.begin(115200);\n  analogWrite(9, 90);\n}\nvoid loop() {\n  turn = (turn + 7) % 1024;\n  volts = turn * 5.0 / 1024;\n  Serial.print(\"turn:\");\n  Serial.print(turn);\n  Serial.print(\" half:\");\n  Serial.println(abs(turn - 512));\n  delay(2);\n}\n"); k.upload(m.live); k.tab = CodeTab.SERIAL }
        wait { log.rows.size > 300 }; shot("$name-serial"); rule.onNodeWithText("Curves").performClick(); wait(500); shot("$name-curves"); rule.runOnUiThread { k.tab = CodeTab.CHIP }; wait(500); shot("$name-inside")
        rule.runOnUiThread { k.tab = CodeTab.CODE; k.mark(11) }; wait { k.standing(part, m.live) != null }; shot("$name-stopped") }
    @Test fun tablet() = screens("code", Look(ThemeChoice.LIGHT, haptics = false))
    @Test @Config(qualifiers = PHONE) fun phone() = screens("code-phone", Look(ThemeChoice.DARK, haptics = false))
    @Test @Config(qualifiers = UPRIGHT) fun upright() = screens("code-upright", Look(ThemeChoice.DARK, haptics = false))

    companion object { private val engine by lazy { HostEngine() } }
}
