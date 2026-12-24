package bench.app.home

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import bench.app.*
import bench.app.design.*
import bench.model.*
import bench.schematic.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal val rainbow = (0..12).map { Color.hsl((it * 30f).coerceAtMost(359f), 0.65f, 0.55f) }

/** Pick a ready-made set of colours or mix your own. The whole page wears the choice while you make it; it is saved when you let go. */
@Composable fun ThemeScreen(s: Services, onBack: () -> Unit) {
    var look by remember { mutableStateOf<Look?>(null) }; LaunchedEffect(Unit) { look = s.settings.look.first() }; val l = look ?: return
    fun set(c: Colours?) { look = l.copy(colours = c) }; fun save() { look?.let { x -> s.scope.launch { s.settings.setLook(x) } } }
    var part by remember { mutableIntStateOf(0) }; val c = l.colours ?: Colours()
    BenchTheme(l.copy(textScale = 1f)) { Page("Colours", onBack) {
        Preview(s)
        Group("Ready-made") { Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(Space.s), Arrangement.spacedBy(4.dp)) { Colours.presets.forEach { (n, p) -> Swatch(n, p, l.colours == p) { set(p); save() } } } }
        Group("Your own", "Text, symbols and wires are lightened or darkened as needed, so every mix stays readable in light and dark. Exported pictures and documents always use the standard colours.") { Column(Modifier.padding(Space.m), Arrangement.spacedBy(4.dp)) {
            Segmented(listOf(0 to "Buttons", 1 to "Canvas", 2 to "Wires"), part, Modifier.fillMaxWidth()) { part = it }; Spacer(Modifier.height(4.dp))
            val (hue, strength) = when (part) { 0 -> c.accent to c.accentStrength; 1 -> c.canvas to c.canvasStrength; else -> c.wire to c.wireStrength }
            fun mix(h: Int = hue, st: Int = strength) = set(when (part) { 0 -> c.copy(accent = h, accentStrength = st); 1 -> c.copy(canvas = h, canvasStrength = st); else -> c.copy(wire = h, wireStrength = st) })
            Knob("Colour", hue / 359f, rainbow, ::save) { mix(h = (it * 359).roundToInt()) }; Knob("Strength", strength / 100f, listOf(Color.hsl(0f, 0f, 0.55f), Color.hsl(hue.toFloat(), 0.85f, 0.5f)), ::save) { mix(st = (it * 100).roundToInt()) }
            if (part == 1) Knob("Brightness", c.canvasBrightness / 100f, null, ::save) { set(c.copy(canvasBrightness = (it * 100).roundToInt())) } } }
    } }
}

@Composable internal fun Knob(name: String, value: Float, track: List<Color>?, onDone: () -> Unit, onChange: (Float) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) { Txt(name, modifier = Modifier.width(104.dp)); Slide(value, onChange, name, Modifier.weight(1f), track = track, onDone = onDone) }

@Composable private fun Swatch(name: String, colours: Colours?, on: Boolean, onClick: () -> Unit) { val dark = Bench.c.dark; val p = remember(colours, dark) { colours?.palette(dark) ?: if (dark) DarkPalette else LightPalette }
    Column(Modifier.clip(RoundedCornerShape(Round.group)).selectable(on, role = androidx.compose.ui.semantics.Role.RadioButton, onClick = onClick).padding(6.dp), Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) {
        Box(Modifier.size(76.dp, 52.dp).clip(RoundedCornerShape(12.dp)).background(p.mat).border(if (on) 2.5.dp else 1.dp, if (on) Bench.c.accent else Bench.c.line, RoundedCornerShape(12.dp))) { Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Box(Modifier.size(22.dp, 3.dp).background(p.wire)); Box(Modifier.size(20.dp).clip(CircleShape).background(p.accent)) } }
        Txt(name, if (on) Bench.t.smallStrong else Bench.t.small) } }

/** A real circuit with real controls over it, so the choice is judged on what it will be used for. */
@Composable private fun Preview(s: Services) { val c = Bench.c; val face = Export.face(LocalContext.current); val p = remember { Examples.all.first { it.id == "ce" }.build(s.library) }; val chosen = remember { p.schematic.symbols.first { p.circuit.parts[it.part]?.refDes == "Q1" }.let { setOf<Item>(Item.Sym(it.part, it.unit)) } }; val dots = remember { s.drawing.junctions(p, Sheet.ROOT) }
    Box(Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(Round.bar)).background(c.mat).border(1.dp, c.line, RoundedCornerShape(Round.bar))) {
        Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Preview of a schematic in these colours, with Q1 selected" }) { val b = s.drawing.extents(p, Sheet.ROOT)!!.grow(3.0); val u = bench.app.CanvasPen.U.toFloat(); val k = minOf(size.width / (b.w.toFloat() * u), size.height / (b.h.toFloat() * u))
            drawIntoCanvas { val n = it.nativeCanvas; n.save(); n.translate(size.width / 2 - (b.cx * u * k).toFloat(), size.height / 2 - (b.cy * u * k).toFloat()); n.scale(k, k); s.drawing.draw(p, Sheet.ROOT, CanvasPen(n, c, face), selected = chosen, junctions = dots); n.restore() } }
        Row(Modifier.align(Alignment.BottomEnd).padding(10.dp).clearAndSetSemantics {}) { FloatBar { IconBtn(Glyph.MOUSE_POINTER_2, "", on = true) {}; IconBtn(Glyph.WIRE, "") {}; IconBtn(Glyph.PLAY, "", tint = c.accent, fill = true) {} } } } }
