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
internal fun step(all: List<Double>, now: Double, by: Int) = all[(all.indices.minBy { abs(ln(all[it] / now)) } + by).coerceIn(all.indices)]
/** Puts a probe on the circuit, or says where it is. */
@Composable internal fun ProbeButton(b: Leads, id: String, name: String) { val at = b.where(id); Button(if (b.placing == id) b.ask else if (at == null) "Place ${if (id.startsWith("CH") || id[0] == 'D') id else "the ${name.lowercase()} probe"}" else "$name at $at", kind = if (at == null) Btn.TINTED else Btn.PLAIN, glyph = Glyph.CROSSHAIR) { b.pick(if (b.placing == id) null else id) } }

@Composable private fun MeterPanel(b: Leads, modifier: Modifier) = Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp), Arrangement.spacedBy(10.dp)) { val l = b.live
    LaunchedEffect(b.project, l.meterMode, l.on) { if (l.meterMode == MeterMode.OHMS && !l.on) l.measureOhms(b.project) }
    val clamp = b.drawn && l.meterMode == MeterMode.AMPS; val ready = b.where("RED") != null && (clamp || b.where("BLACK") != null)
    Box(Modifier.fillMaxWidth().heightIn(min = 92.dp).clip(RoundedCornerShape(Round.group)).background(SCREEN).padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }, Alignment.Center) { val t = if (!ready) (if (clamp) "Place the red probe" else "Place both probes") else l.meter ?: "—"; Txt(t, Bench.t.number.copy(fontSize = if (t.length > 14) 20.sp else 40.sp, fontWeight = FontWeight.Medium), INK, align = TextAlign.Center) }
    Segmented(MeterMode.entries.map { it to it.label }, l.meterMode, Modifier.fillMaxWidth()) { l.meterMode = it }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { ProbeButton(b, "RED", "Red"); if (!clamp) ProbeButton(b, "BLACK", "Black") }
    Txt(when (l.meterMode) { MeterMode.VDC -> "The steady voltage at the red probe, measured from the black one."; MeterMode.VAC -> "The part of the voltage that changes, as an effective (RMS) value."; MeterMode.AMPS -> if (clamp) "A clamp around the wire at the red probe, so nothing has to be cut open. Positive runs to the right or down. Put it on the middle of a wire to say which branch you mean." else "The meter becomes a piece of wire between its probes, so take the wire away whose current you want to know, and put the probes at its two ends."; MeterMode.OHMS -> "Works with the power off. The meter sends a tiny current through whatever is between the probes, including everything that is connected beside it." }, Bench.t.small, Bench.c.ink2) }
