package bench.app.home

import android.os.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import bench.app.*
import bench.app.board.*
import bench.app.design.*
import bench.app.editor.*
import bench.board.Builder
import bench.model.*
import bench.schematic.*
import bench.sim.*
import kotlinx.coroutines.*
import kotlin.math.*

/** Resistors and capacitors in one long filter, two for each of [stages]: the drawing-speed test from the plan. */
fun bigCircuit(s: Services, stages: Int = 100): Project { val e = s.editor; var p = Project("big", "${2 * stages}-part test")
    p = e.place(p, PartDefId("vsource"), Placement(Pt(-6, 3)), values = mapOf("value" to "SINE(0 1 1k)")).first; p = e.wire(p, listOf(Pt(-6, 0), Pt(1, 0))); p = e.label(p, Pt(-6, 6), GROUND, LabelKind.GROUND)
    val sch = ArrayList<SchSymbol>(); val parts = LinkedHashMap(p.circuit.parts); val wires = ArrayList(p.schematic.wires); val labels = ArrayList(p.schematic.labels)
    for (i in 0 until stages) { val x = (i % 20) * 12; val y = (i / 20) * 18; val r = PartId("r$i"); val c = PartId("c$i"); parts[r] = Part(r, "R${i + 1}", PartDefId("resistor")); parts[c] = Part(c, "C${i + 1}", PartDefId("capacitor")); sch += SchSymbol(r, 0, Sheet.ROOT, Placement(Pt(x + 4, y), 3)); sch += SchSymbol(c, 0, Sheet.ROOT, Placement(Pt(x + 9, y + 5)))
        wires += Wire("wa$i", Sheet.ROOT, Pt(x + 7, y), Pt(x + if (i % 20 == 19) 11 else 13, y)); wires += Wire("wb$i", Sheet.ROOT, Pt(x + 9, y), Pt(x + 9, y + 2)); labels += Label("g$i", Sheet.ROOT, Pt(x + 9, y + 8), GROUND, LabelKind.GROUND); if (i % 20 == 19) labels += Label("n$i", Sheet.ROOT, Pt(x + 11, y), "row${i / 20}", LabelKind.NET); if (i % 20 == 0 && i > 0) labels += Label("m$i", Sheet.ROOT, Pt(x + 1, y), "row${i / 20 - 1}", LabelKind.NET) }
    return p.copy(circuit = p.circuit.copy(parts = parts), schematic = p.schematic.copy(symbols = p.schematic.symbols + sch, wires = wires, labels = labels)).withNets(s.library) }

@Composable fun DiagnosticsScreen(s: Services, onBack: () -> Unit) { val out = remember { mutableStateListOf<String>() }; var busy by remember { mutableStateOf(false) }; var sheet by remember { mutableStateOf<EditorModel?>(null) }; var board by remember { mutableStateOf<BoardModel?>(null) }; val scope = rememberCoroutineScope(); val context = LocalContext.current; val dens = androidx.compose.ui.platform.LocalDensity.current.density
    val v = remember { Viewport(dens) }
    Page("Check this device", onBack) { Txt("Runs known circuits through the simulator, ends the simulator on purpose to prove the app survives, and measures how smoothly a 200-part schematic and a 100-part breadboard move. Takes about a minute.", Bench.t.body, Bench.c.ink2)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Button(if (busy) "Checking…" else "Start", enabled = !busy) { busy = true; out.clear(); scope.launch { try { out += "BENCH ${BuildConfig.VERSION_NAME}, ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, ${Build.SUPPORTED_ABIS.joinToString()}"; simulate(s) { withContext(Dispatchers.Main) { out += it } }
                val m = EditorModel(s, withContext(Dispatchers.Default) { bigCircuit(s) }); sheet = m; delay(800); out += frames("200-part schematic", v.shake()); sheet = null
                out += "Building 100 parts on the breadboard…"; val t = SystemClock.elapsedRealtime(); val b = EditorModel(s, withContext(Dispatchers.Default) { Builder(s.library).all(bigCircuit(s, 50)) }); out[out.lastIndex] = "100 parts built on ${b.project.breadboard.boards.size} boards in ${SystemClock.elapsedRealtime() - t} ms"
                val w = BoardModel(b); board = w; delay(2500); val o = w.orbit; out += frames("100-part breadboard") { k -> w.orbit = o.copy(yaw = o.yaw + (0.9 * sin(k * 1.3)).toFloat(), pitch = (0.9 + 0.35 * sin(k * 1.9)).toFloat(), far = o.far * (0.8 + 0.3 * cos(k * 1.1)).toFloat()) }; board = null } catch (e: CancellationException) { throw e } catch (e: Exception) { out += "The check stopped: ${e.message}" } finally { busy = false; sheet = null; board = null } } }
            if (out.isNotEmpty() && !busy) Button("Share the report", kind = Btn.TINTED, glyph = Glyph.SHARE_2) { Export.share(context, "bench-report.txt", "text/plain", out.joinToString("\n").toByteArray()) } }
        sheet?.let { m -> Box(Modifier.fillMaxWidth().height(420.dp)) { SchematicCanvas(m, v, { _, _, _ -> }) } }
        board?.let { w -> Box(Modifier.fillMaxWidth().height(420.dp)) { BoardView(w, Rect.Zero, { _, _ -> }) } }
        if (out.isNotEmpty()) SelectionContainer { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { out.forEach { Txt(it, Bench.t.numberSmall, if (it.startsWith("FAIL")) Bench.c.danger else Bench.c.ink) } } } } }

suspend fun simulate(s: Services, say: suspend (String) -> Unit) = withContext(Dispatchers.IO) { s.queue.lock(); try {
    fun run(id: String, k: Int = 0): Pair<Project, SimResult> { val p = Examples.all.first { it.id == id }.build(s.library).withNets(s.library); return p to s.simulator.simulate(p, p.analyses[k].command) }
    fun sig(p: Project, r: SimResult) = Signals(p, s.library, r.runs[0].plots.first { it.sweep != null })
    suspend fun check(name: String, want: Double, within: Double, unit: String, f: () -> Double) { val t = SystemClock.elapsedRealtime(); try { val x = f(); val ms = SystemClock.elapsedRealtime() - t; say((if (abs(x - want) <= within * want) "OK    " else "FAIL  ") + "$name: ${Units.format(x, unit)}, expected ${Units.format(want, unit)} ($ms ms)") } catch (e: Exception) { say("FAIL  $name: ${e.message}") } }
    fun cross(x: DoubleArray, y: DoubleArray, level: Double) = Span.crossings(x, DoubleArray(y.size) { y[it] - level })
    check("RC filter after 1 ms", 0.63212, 0.01, "V") { val (p, r) = run("rc"); if (!r.ok) error(r.problems.toString()); val g = sig(p, r); Span.at(g.x, g.voltage("out")!!.re, 1.0005e-3) }
    check("RC cut-off", 159.15, 0.01, "Hz") { val (p, r) = run("rc", 1); if (!r.ok) error(r.problems.toString()); val g = sig(p, r); cross(g.x, Trace.eval("dB(V(out))", g).re, -3.0103).first() }
    check("RLC resonance", 5032.9, 0.005, "Hz") { val (p, r) = run("rlc", 1); if (!r.ok) error(r.problems.toString()); val g = sig(p, r); /* the capacitor lags by exactly 90° at resonance; its voltage peaks a little lower because of the damping */ cross(g.x, Trace.eval("ph(V(out))", g).re, -90.0).first() }
    check("555 frequency", 6.86, 0.05, "Hz") { val (p, r) = run("blink"); if (!r.ok) error(r.problems.toString()); val g = sig(p, r); val c = Span.crossings(g.x, DoubleArray(g.x.size) { g.voltage("out")!!.re[it] - 2 }, 1).drop(1); (c.size - 1) / (c.last() - c.first()) }
    check("Bridge rectifier peak", 15.55, 0.03, "V") { val (p, r) = run("bridge"); if (!r.ok) error(r.problems.toString()); val g = sig(p, r); g.voltage("out")!!.re.max() }
    if (s.client != null) { val t = SystemClock.elapsedRealtime(); s.client.crash(); delay(700); check("Simulator crashed on purpose, app alive, next run", 159.15, 0.01, "Hz") { val (p, r) = run("rc", 1); if (!r.ok) error(r.problems.toString()); val g = sig(p, r); cross(g.x, Trace.eval("dB(V(out))", g).re, -3.0103).first() } }
} finally { s.queue.unlock() } }

private fun Viewport.shake(): (Double) -> Unit { val s0 = scale; val x0 = ox; val y0 = oy; return { k -> scale = s0 * (1.6 + 0.6 * sin(k * 1.7)).toFloat(); ox = x0 + (300 * sin(k * 2.3)).toFloat(); oy = y0 + (120 * cos(k * 1.9)).toFloat() } }
/** Moves the picture for five seconds and reports how long each frame took. */
private suspend fun frames(what: String, move: (Double) -> Unit): String { val t = ArrayList<Float>(); var last = 0L; val start = withFrameNanos { it }
    while (true) { val now = withFrameNanos { it }; if (last != 0L) t += (now - last) / 1e6f; last = now; val k = (now - start) / 1e9; if (k > 5) break; move(k) }
    t.sort(); fun p(q: Double) = t[(q * (t.size - 1)).toInt()]
    return "$what moving: ${t.size} frames, typical ${"%.1f".format(p(0.5))} ms, 90% under ${"%.1f".format(p(0.9))} ms, 99% under ${"%.1f".format(p(0.99))} ms, worst ${"%.1f".format(t.last())} ms" }
