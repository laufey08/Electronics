package bench.app.board

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import bench.app.Dock
import bench.app.design.*
import bench.app.wave.DockButton
import bench.board.*
import bench.model.Units
import bench.sim.Decimate
import kotlin.math.*

enum class Instrument(val label: String) { SCOPE("Oscilloscope"), METER("Multimeter"), LOGIC("Logic"), BODE("Bode") }
/** The screens are dark in both themes, like the real ones, so the probe colours always stand out. */
internal val SCREEN = Color(0xFF0E1D1A); internal val GRID = Color(0xFF2B4640); internal val INK = Color(0xFFCFE3DC)
internal fun colour(id: String) = Color(0xFF000000.toInt() or PROBES.getValue(id))

@Composable fun Instruments(b: Leads, wanted: Boolean, onSeen: () -> Unit, modifier: Modifier, bar: Modifier, dock: Dock?, sides: Boolean, onDock: (Dock) -> Unit, onClose: () -> Unit) { var tab by rememberSaveableTab(); val l = b.live; LaunchedEffect(wanted) { if (wanted) { tab = Instrument.METER; onSeen() } }
    Column(modifier.background(Bench.c.surface)) {
        Row(bar.fillMaxWidth().padding(horizontal = Space.s, vertical = 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Segmented(Instrument.entries.map { it to it.label }, tab, Modifier.widthIn(max = 460.dp)) { tab = it } }; if (dock != null) DockButton(dock, sides, onDock); IconBtn(Glyph.X, "Close the instruments", onClick = onClose) }
        if (!l.on && tab != Instrument.BODE && (tab != Instrument.METER || l.meterMode != MeterMode.OHMS)) Txt("Switch the power on to measure.", Bench.t.small, Bench.c.ink2, Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        when (tab) { Instrument.SCOPE -> ScopePanel(b, Modifier.weight(1f)); Instrument.METER -> MeterPanel(b, Modifier.weight(1f)); Instrument.LOGIC -> LogicPanel(b, Modifier.weight(1f)); Instrument.BODE -> BodePanel(b, Modifier.weight(1f)) } } }
@Composable private fun rememberSaveableTab() = androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(Instrument.SCOPE) }

/** A knob with clicks: a step down, the value, a step up. */
@Composable internal fun Clicks(label: String, value: String, onDown: () -> Unit, onUp: () -> Unit) = Row(Modifier.clip(RoundedCornerShape(Round.group)).background(Bench.c.group), verticalAlignment = Alignment.CenterVertically) { IconBtn(Glyph.MINUS, "$label, less", onClick = onDown); Column(Modifier.widthIn(min = 58.dp), horizontalAlignment = Alignment.CenterHorizontally) { Txt(value, Bench.t.numberSmall, max = 1); Txt(label, Bench.t.small.copy(fontSize = 10.sp), Bench.c.ink2, max = 1) }; IconBtn(Glyph.PLUS, "$label, more", onClick = onUp) }
private fun step(all: List<Double>, now: Double, by: Int) = all[(all.indices.minBy { abs(ln(all[it] / now)) } + by).coerceIn(all.indices)]
/** Puts a probe on the circuit, or says where it is. */
@Composable internal fun ProbeButton(b: Leads, id: String, name: String) { val at = b.where(id); Button(if (b.placing == id) b.ask else if (at == null) "Place ${if (id.startsWith("CH") || id[0] == 'D') id else "the ${name.lowercase()} probe"}" else "$name at $at", kind = if (at == null) Btn.TINTED else Btn.PLAIN, glyph = Glyph.CROSSHAIR) { b.pick(if (b.placing == id) null else id) } }

@Composable private fun ScopePanel(b: Leads, modifier: Modifier) = Column(modifier) { val l = b.live; val s = l.set; var ch by remember { mutableIntStateOf(0) }; val names = PROBES.keys.take(4); val c = l.capture
    fun change(x: ScopeSet) { l.set = x; l.arm() }; fun channel(f: (Channel) -> Channel) { l.tune(s.copy(channels = s.channels.mapIndexed { i, q -> if (i == ch) f(q) else q })) }; val now by rememberUpdatedState(s); val pick by rememberUpdatedState(ch)
    // Numbers change too fast to read at sixty pictures a second.
    var seen by remember { mutableStateOf(List<Measured?>(4) { null }) }; LaunchedEffect(Unit) { while (true) { seen = l.capture?.let { q -> List(4) { Scope.measure(q, it) } } ?: List(4) { null }; kotlinx.coroutines.delay(300) } }
    val say = names.mapIndexedNotNull { i, n -> seen[i]?.let { "$n: ${Units.format(it.swing, "V", 3)} peak to peak" + if (it.hertz.isNaN()) "" else ", ${Units.format(it.hertz, "Hz")}" } }.joinToString(". ")
    Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp).clip(RoundedCornerShape(Round.group)).background(SCREEN)) {
        Canvas(Modifier.fillMaxSize().padding(6.dp).semantics { contentDescription = "Oscilloscope screen. " + say.ifEmpty { "No signal" } }.pointerInput(Unit) { var zoom = 1f
            detectTransformGestures { _, pan, z, _ -> zoom *= z; if (zoom > 1.6f) { zoom = 1f; l.set = now.copy(time = step(ScopeSet.TIMES, now.time, -1)); l.arm() } else if (zoom < 0.62f) { zoom = 1f; l.set = now.copy(time = step(ScopeSet.TIMES, now.time, 1)); l.arm() }
                // The hand carries the picture: up and down for the chosen channel, sideways for all of them. It never leaves the screen.
                val at = if (l.capture?.v?.get(pick) != null) pick else l.capture?.v?.indexOfFirst { it != null }?.takeIf { it >= 0 } ?: pick; val room = l.scope.reach(l.set)
                l.tune(l.set.copy(delay = (l.set.delay - pan.x / size.width * l.set.window).coerceIn(room), channels = l.set.channels.mapIndexed { i, q -> if (i == at) q.copy(shift = Scope.shift(q, seen[i], q.shift - pan.y / (size.height / ScopeSet.ROWS))) else q })) } }) {
            val w = size.width; val h = size.height; for (i in 0..ScopeSet.DIVS) { val x = w * i / ScopeSet.DIVS; drawLine(GRID, Offset(x, 0f), Offset(x, h), if (i == ScopeSet.DIVS / 2) 2f else 1f) }; for (i in 0..ScopeSet.ROWS) { val y = h * i / ScopeSet.ROWS; drawLine(GRID, Offset(0f, y), Offset(w, y), if (i == ScopeSet.ROWS / 2) 2f else 1f) }
            fun y(k: Channel, v: Double) = (h / 2 - (v / k.volts + k.shift) * h / ScopeSet.ROWS).toFloat()
            if (c == null) return@Canvas; val x0 = c.delay - s.window / 2; val zero = (-x0 / s.window * w).toFloat()
            for (i in listOf(0, 1, 2, 3).sortedBy { it == ch }) { val raw = c.v[i] ?: continue; val k = s.channels[i]; if (!k.on) continue; val mean = if (k.ac) seen[i]?.mean ?: 0.0 else 0.0; val d = Decimate.columns(c.t, DoubleArray(raw.size) { raw[it].toDouble() - mean }, x0, x0 + s.window, w.toInt().coerceAtLeast(1)); val path = Path(); var pen = false
                for (j in d.indices step 2) { if (!d[j + 1].isFinite()) { pen = false; continue }; val px = ((d[j] - x0) / s.window * w).toFloat(); val py = y(k, d[j + 1]).coerceIn(-h, 2 * h); if (pen) path.lineTo(px, py) else path.moveTo(px, py); pen = true }
                clipRect { drawPath(path, colour(names[i]), style = Stroke(2.dp.toPx(), join = StrokeJoin.Round)) }; val z = y(k, 0.0).coerceIn(6f, h - 6f); drawPath(Path().apply { moveTo(0f, z - 5.dp.toPx()); lineTo(8.dp.toPx(), z); lineTo(0f, z + 5.dp.toPx()); close() }, colour(names[i])) }
            if (c.triggered) { val z = zero.coerceIn(0f, w); drawPath(Path().apply { moveTo(z - 6.dp.toPx(), 0f); lineTo(z, 9.dp.toPx()); lineTo(z + 6.dp.toPx(), 0f); close() }, INK) }
            val k = s.channels[s.source]; val mean = if (k.ac) seen[s.source]?.mean ?: 0.0 else 0.0; val t = y(k, s.level - mean).coerceIn(6f, h - 6f); drawPath(Path().apply { moveTo(w, t - 6.dp.toPx()); lineTo(w - 10.dp.toPx(), t); lineTo(w, t + 6.dp.toPx()); close() }, INK); drawLine(INK.copy(alpha = 0.35f), Offset(0f, t), Offset(w, t), 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 8f))) }
        Txt(if (c == null) (if (l.running) "Waiting for the trigger" else "") else if (l.scope.held) "Stopped" else if (c.triggered) "Triggered" else "Not triggered", Bench.t.small, INK, Modifier.align(Alignment.TopEnd).padding(10.dp))
        val out = names.indices.mapNotNull { i -> seen[i]?.takeIf { s.channels[i].on }?.let { i to Scope.out(s.channels[i], it) } }; val lost = out.firstOrNull { it.second != 0 }?.takeIf { out.all { o -> o.second != 0 } }
        if (lost != null) Txt("${names[lost.first]} is ${if (lost.second > 0) "above" else "below"} the screen. Tap Fit signal", Bench.t.body, INK, Modifier.align(Alignment.Center))
        if (l.running && c != null && c.v.all { it == null }) Txt(if (s.clip && b.where("GND") == null && names.any { b.where(it) != null }) "Place the ground probe" else "Place a probe to see a signal", Bench.t.body, INK, Modifier.align(Alignment.Center)) }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 4.dp), Arrangement.spacedBy(6.dp)) { names.forEachIndexed { i, n -> val k = s.channels[i]; val q = seen[i]; val shape = RoundedCornerShape(Round.group)
        Row(Modifier.heightIn(min = 48.dp).clip(shape).background(if (ch == i) Bench.c.accent.copy(alpha = 0.16f) else Bench.c.group).selectable(ch == i) { ch = i }.padding(horizontal = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Box(Modifier.size(12.dp).clip(CircleShape).background(SCREEN).padding(1.5.dp).clip(CircleShape).background(colour(n)))
            Column { Txt("$n  ${Units.format(k.volts, "V")}/div", Bench.t.smallStrong, max = 1); Txt(if (b.where(n) == null) "no probe" else if (!k.on) "hidden" else if (q == null) "no signal" else if (q.hertz.isNaN()) Units.format(q.mean, "V") else "${Units.format(q.swing, "V", 3)}pp  ${Units.format(q.hertz, "Hz", 4)}", Bench.t.numberSmall, Bench.c.ink2, max = 1) } } } }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 10.dp, end = 10.dp, bottom = 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { val k = s.channels[ch]; val n = names[ch]
        ProbeButton(b, n, n); if (b.where(n) != null) IconBtn(Glyph.TRASH, "Take $n away", tint = Bench.c.danger) { b.remove(n) }
        Clicks("Volts per square", Units.format(k.volts, "V"), { channel { it.copy(volts = step(ScopeSet.VOLTS, it.volts, -1)) } }, { channel { it.copy(volts = step(ScopeSet.VOLTS, it.volts, 1)) } }); Clicks("Up and down", "%.1f".format(k.shift), { channel { it.copy(shift = Scope.shift(it, seen[ch], it.shift - 0.5)) } }, { channel { it.copy(shift = Scope.shift(it, seen[ch], it.shift + 0.5)) } })
        Chip(if (k.ac) "AC" else "DC", k.ac) { channel { it.copy(ac = !it.ac) } }; Chip(if (k.on) "Shown" else "Hidden", k.on) { channel { it.copy(on = !it.on) } }; seen[ch]?.let { Txt("mean ${Units.format(it.mean, "V", 3)}   RMS ${Units.format(it.rms, "V", 3)}   low ${Units.format(it.low, "V", 3)}   high ${Units.format(it.high, "V", 3)}", Bench.t.numberSmall, Bench.c.ink2) } }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 10.dp, end = 10.dp, bottom = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Button("Fit signal", kind = Btn.TINTED, enabled = c != null) { l.auto() }; Clicks("Time per square", Units.format(s.time, "s"), { change(s.copy(time = step(ScopeSet.TIMES, s.time, -1))) }, { change(s.copy(time = step(ScopeSet.TIMES, s.time, 1))) })
        fun side(by: Double) { l.tune(s.copy(delay = (s.delay + by * s.time).coerceIn(l.scope.reach(s)))) }
        Clicks("Sideways", Units.format(s.delay, "s", 3), { side(-1.0) }, { side(1.0) })
        Chip("Ground: 0 V", !s.clip) { change(s.copy(clip = false)) }; Chip("Ground: probe", s.clip) { change(s.copy(clip = true)); if (b.where("GND") == null) b.pick("GND") }; if (s.clip) ProbeButton(b, "GND", "Ground")
        Txt("Trigger", Bench.t.small, Bench.c.ink2); names.forEachIndexed { i, n -> if (b.where(n) != null) Chip(n, s.source == i) { change(s.copy(source = i)) } }; Chip(if (s.edge == Edge.RISING) "Rising" else "Falling") { change(s.copy(edge = if (s.edge == Edge.RISING) Edge.FALLING else Edge.RISING)) }
        val v = s.channels[s.source].volts; Clicks("Level", Units.format(s.level, "V", 3), { l.tune(s.copy(level = round((s.level / v - 0.1) * 10) / 10 * v)) }, { l.tune(s.copy(level = round((s.level / v + 0.1) * 10) / 10 * v)) }); Repeat.entries.forEach { w -> Chip(w.label, s.sweep == w) { change(s.copy(sweep = w)) } }; if (l.scope.held) Button("Again", kind = Btn.TINTED) { l.arm() } } }

@Composable private fun MeterPanel(b: Leads, modifier: Modifier) = Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp), Arrangement.spacedBy(10.dp)) { val l = b.live
    LaunchedEffect(b.project, l.meterMode, l.on) { if (l.meterMode == MeterMode.OHMS && !l.on) l.measureOhms(b.project) }
    val clamp = b.drawn && l.meterMode == MeterMode.AMPS; val ready = b.where("RED") != null && (clamp || b.where("BLACK") != null)
    Box(Modifier.fillMaxWidth().heightIn(min = 92.dp).clip(RoundedCornerShape(Round.group)).background(SCREEN).padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }, Alignment.Center) { val t = if (!ready) (if (clamp) "Place the red probe" else "Place both probes") else l.meter ?: "—"; Txt(t, Bench.t.number.copy(fontSize = if (t.length > 14) 20.sp else 40.sp, fontWeight = FontWeight.Medium), INK, align = TextAlign.Center) }
    Segmented(MeterMode.entries.map { it to it.label }, l.meterMode, Modifier.fillMaxWidth()) { l.meterMode = it }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { ProbeButton(b, "RED", "Red"); if (!clamp) ProbeButton(b, "BLACK", "Black") }
    Txt(when (l.meterMode) { MeterMode.VDC -> "The steady voltage at the red probe, measured from the black one."; MeterMode.VAC -> "The part of the voltage that changes, as an effective (RMS) value."; MeterMode.AMPS -> if (clamp) "A clamp around the wire at the red probe, so nothing has to be cut open. Positive runs to the right or down. Put it on the middle of a wire to say which branch you mean." else "The meter becomes a piece of wire between its probes, so take the wire away whose current you want to know, and put the probes at its two ends."; MeterMode.OHMS -> "Works with the power off. The meter sends a tiny current through whatever is between the probes, including everything that is connected beside it." }, Bench.t.small, Bench.c.ink2) }
