package bench.app.wave

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import bench.app.*
import bench.app.design.*
import bench.app.editor.*
import bench.model.*
import bench.sim.*
import kotlinx.coroutines.*
import kotlin.math.*

private val docks = mapOf(Dock.BOTTOM to ("At the bottom" to Glyph.PANEL_BOTTOM), Dock.LEFT to ("On the left" to Glyph.PANEL_LEFT), Dock.RIGHT to ("On the right" to Glyph.PANEL_RIGHT), Dock.FLOAT to ("In a floating window" to Glyph.PICTURE_IN_PICTURE_2))

/** Everything a run produced: plots, tables, problems and the engine's own log. */
/** Where a panel of results or instruments stands. */
@Composable fun DockButton(dock: Dock, sides: Boolean, onDock: (Dock) -> Unit) = Box { var at by remember { mutableStateOf<IntOffset?>(null) }; IconBtn(docks.getValue(dock).second, "Move this panel") { at = IntOffset(0, 40) }
    ContextMenu(at, Dock.entries.filter { sides || it == Dock.BOTTOM || it == Dock.FLOAT }.map { k -> val (n, g) = docks.getValue(k); MenuItem(if (k == dock) "$n, now" else n, g, enabled = k != dock) { onDock(k) } }, "Show this panel") { at = null } }

@Composable fun Results(m: EditorModel, modifier: Modifier = Modifier, bar: Modifier = Modifier, dock: Dock? = null, sides: Boolean = true, onDock: (Dock) -> Unit = {}, onClose: (() -> Unit)?) {
    val w = m.wave; val d = m.latest; val plot = d?.result?.runs?.firstOrNull()?.plots?.firstOrNull { it.sweep != null }; val time = plot?.sweepName == "time"
    var adding by remember { mutableStateOf(false) }; var more by remember { mutableStateOf<IntOffset?>(null) }; val context = LocalContext.current; val dens = LocalDensity.current.density
    val shown = w.all.toList(); val compare = m.done.filter { it.id in w.compare && it !== d }
    val curves by produceState(emptyList<Curve>(), shown, compare, d) { value = if (d == null || plot == null) emptyList() else withContext(Dispatchers.Default) { Curves.make(shown, compare + d, d, m.s.library) } }
    BoxWithConstraints(modifier.background(Bench.c.surface)) { val narrow = maxWidth < 560.dp; Column(Modifier.fillMaxSize()) {
        val views = View.entries.filter { it !in listOf(View.SPECTRUM, View.XY, View.MEASURE, View.EYE) || time }.filter { plot != null || it == View.TABLE || it == View.LOG }
        if (narrow && d != null) Segmented(views.map { it to it.label }, if (w.view in views) w.view else views.first(), Modifier.fillMaxWidth().padding(horizontal = Space.s, vertical = 4.dp)) { w.view = it }
        Row(bar.fillMaxWidth().padding(horizontal = Space.s, vertical = if (narrow) 0.dp else 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            if (d != null && !narrow) Box(Modifier.weight(1f, false)) { Segmented(views.map { it to it.label }, if (w.view in views) w.view else views.first(), Modifier.widthIn(max = 460.dp)) { w.view = it } } else Txt(if (d == null) "Results" else "Run ${d.id}", Bench.t.head, modifier = Modifier.weight(1f).padding(start = Space.m), max = 1)
            Spacer(Modifier.weight(0.01f)); if (plot != null) { IconBtn(Glyph.PLUS, "Add a trace") { adding = true }; if (w.x0 != null || w.panes.any { it.lo != null }) IconBtn(Glyph.MAXIMIZE, "Show everything") { w.reset() } }
            Box { var at by remember { mutableStateOf<IntOffset?>(null) }; if (d != null) IconBtn(Glyph.ELLIPSIS, "More") { at = IntOffset(0, 40) }
                fun img(p: Palette) = android.graphics.Bitmap.createBitmap(1600, 1000, android.graphics.Bitmap.Config.ARGB_8888).let { b -> val c = android.graphics.Canvas(b); c.drawColor(0xFFFFFFFF.toInt()); drawAll(CanvasInk(c, Export.face(context)), 1600f, 1000f, 1.5f, w, curves, p, plot?.sweepName ?: ""); java.io.ByteArrayOutputStream().also { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray() }
                val name = m.project.name
                ContextMenu(at, buildList { if (plot != null) { add(MenuItem("Export values (CSV)", Glyph.TABLE_2) { Export.share(context, "$name.csv", "text/csv", Curves.csv(curves, plot.sweepName!!).toByteArray()) }); add(MenuItem("Export picture (PNG)", Glyph.IMAGE) { Export.share(context, "$name.png", "image/png", img(LightPalette)) }); add(MenuItem("Export drawing (SVG)", Glyph.IMAGE) { val s = SvgInk(1600, 1000, androidx.compose.ui.graphics.Color.White); drawAll(s, 1600f, 1000f, 1.5f, w, curves, LightPalette, plot.sweepName!!); Export.share(context, "$name.svg", "image/svg+xml", s.document().toByteArray()) })
                    if (w.panes.size > 1) add(MenuItem("Put all traces in one pane", Glyph.LAYERS) { w.merge() }); add(MenuItem(if (w.logX) "Linear horizontal axis" else "Logarithmic horizontal axis", Glyph.RULER) { w.logX = !w.logX; w.reset() })
                    for (o in m.done.filter { it !== d }.takeLast(5)) { val on = o.id in w.compare; val same = o.result.runs[0].plots.firstOrNull { it.sweep != null }?.sweepName == plot.sweepName; if (same) add(MenuItem((if (on) "Hide run " else "Compare with run ") + o.id, Glyph.REPEAT) { if (on) w.compare.remove(o.id) else w.compare.add(o.id) }) } } }) { at = null } }
            if (dock != null) DockButton(dock, sides, onDock)
            if (onClose != null) IconBtn(Glyph.X, "Close results", onClick = onClose)
        }
        Notices(m)
        if (d == null) { if (m.problems.isEmpty() && m.running == null) Txt("Press Run to simulate the circuit. The results appear here.", Bench.t.body, Bench.c.ink2, Modifier.padding(20.dp)); else if (m.running != null) Txt("${m.running}…", Bench.t.body, Bench.c.ink2, Modifier.padding(20.dp)); return@Column }
        when (if (plot == null && w.view != View.LOG) View.TABLE else w.view) {
            View.PLOT -> { Legend(m, curves); Panes(w, curves, plot!!, Modifier.weight(1f)); Readout(w, curves, plot.sweepName!!) }
            View.MEASURE -> Numbers(w, curves, Modifier.weight(1f))
            View.SPECTRUM -> SpectrumView(w, curves, Modifier.weight(1f))
            View.XY -> XyView(w, curves, Modifier.weight(1f)); View.EYE -> EyeView(m, curves, Modifier.weight(1f))
            View.TABLE -> Tables(m, d, Modifier.weight(1f)); View.LOG -> SelectionContainer(Modifier.weight(1f)) { Txt(d.result.log.ifBlank { "The engine reported nothing." } + "\n\nNetlist\n" + d.result.deck.joinToString("\n"), Bench.t.numberSmall, Bench.c.ink2, Modifier.verticalScroll(rememberScrollState()).fillMaxWidth().padding(20.dp)) } }
    }
    }
    if (adding) AddTrace(m) { adding = false }
}

@Composable private fun Notices(m: EditorModel) { val d = m.latest; var open by remember(d) { mutableStateOf(false) }
    if (m.problems.isNotEmpty()) Column(Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState()).padding(horizontal = Space.m, vertical = 4.dp)) { m.problems.forEach { p -> Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(Round.group)).background((if (p.fatal) Bench.c.danger else Bench.c.warn).copy(alpha = 0.12f)).then(if (p.blame != null) Modifier.clickable { m.showPart(p.blame!!) } else Modifier).padding(Space.m), Arrangement.spacedBy(Space.m)) {
        GlyphIcon(if (p.fatal) Glyph.CIRCLE_X else Glyph.TRIANGLE_EXCLAMATION_POINT, if (p.fatal) Bench.c.danger else Bench.c.warn); Column(Modifier.weight(1f)) { Txt(p.what + (p.blame?.let { " ($it)" } ?: ""), Bench.t.head); Txt(p.fix, Bench.t.body, Bench.c.ink2) } }; Spacer(Modifier.height(6.dp)) } }
    if (d != null && m.problems.none { it.fatal }) Row(Modifier.fillMaxWidth().then(if (d.result.notes.isNotEmpty()) Modifier.clickable { open = !open } else Modifier).padding(horizontal = 20.dp, vertical = 2.dp), Arrangement.spacedBy(Space.s), Alignment.CenterVertically) {
        val stale = d.stale(m.project) && !m.following
        Txt(listOfNotNull(if (stale) "The circuit changed after this run" else null, "Run ${d.id}, ${d.command}, took ${Units.format(d.seconds, "s", 3)}", if (d.result.runs.size > 1) "${d.result.runs.size} variations" else null).joinToString(". "), Bench.t.small, if (stale) Bench.c.warn else Bench.c.ink2, Modifier.weight(1f), 1)
        if (d.result.notes.isNotEmpty()) { GlyphIcon(Glyph.INFO, Bench.c.warn, 16.dp); Txt(if (open) "Hide notes" else if (d.result.notes.size == 1) "1 note about accuracy" else "${d.result.notes.size} notes about accuracy", Bench.t.small, Bench.c.warn) } }
    if (open && d != null) Column(Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp), Arrangement.spacedBy(4.dp)) { d.result.notes.forEach { Txt(it, Bench.t.small, Bench.c.ink2) } } }

@Composable private fun Legend(m: EditorModel, curves: List<Curve>) { val w = m.wave; var edit by remember { mutableStateOf<Shown?>(null) }
    if (w.all.isEmpty()) Txt("Tap a wire on the schematic for its voltage, or a part for its current. You can also add an expression with +.", Bench.t.body, Bench.c.ink2, Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
    LazyRow(contentPadding = PaddingValues(horizontal = Space.m), horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(w.all) { t -> var at by remember { mutableStateOf<IntOffset?>(null) }; val err = curves.firstOrNull { it.text == t.text && it.error != null && !it.old }?.error
        Box { Row(Modifier.heightIn(min = Space.touch).clip(RoundedCornerShape(12.dp)).combinedClickable(onClickLabel = if (t.visible) "Hide" else "Show", onLongClickLabel = "Options", onLongClick = { at = IntOffset(10, 90) }) { t.visible = !t.visible }.padding(horizontal = Space.s), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { val c = Bench.c.traces[t.color % Bench.c.traces.size]; Box(Modifier.size(18.dp, 4.dp).clip(CircleShape).background(if (t.visible) c else Bench.c.line)); Txt(t.text, Bench.t.numberSmall, if (err != null) Bench.c.danger else if (t.visible) Bench.c.ink else Bench.c.ink2, max = 1); if (err != null) GlyphIcon(Glyph.TRIANGLE_EXCLAMATION_POINT, Bench.c.danger, 15.dp) }
            ContextMenu(at, buildList { add(MenuItem("Edit expression", Glyph.PENCIL) { edit = t }); if (w.all.size > 1) add(MenuItem("Move to its own pane", Glyph.LAYERS) { w.toNewPane(t) }); val pane = w.panes.firstOrNull { t in it.traces }; if (pane != null) add(MenuItem(if (pane.logY) "Linear vertical axis" else "Logarithmic vertical axis", Glyph.RULER) { pane.logY = !pane.logY; pane.lo = null; pane.hi = null })
                val k = curves.firstOrNull { it.text == t.text && !it.old && it.y.isNotEmpty() }; val context = LocalContext.current; if (k != null && m.latest?.command?.startsWith(".tran") == true) add(MenuItem("Export as sound (WAV)", Glyph.AUDIO_WAVEFORM) { Export.share(context, "${m.project.name}.wav", "audio/wav", Wav.write(k.x, k.y, fullScale = k.y.maxOf { abs(it) }.coerceAtLeast(1e-12))) }); add(MenuItem("Remove", Glyph.TRASH, danger = true) { w.remove(t) }) }, err ?: t.text) { at = null } } } }
    edit?.let { t -> Expression(m, t.text, { edit = null }) { w.replace(t, it); edit = null } } }

@Composable private fun Expression(m: EditorModel, start: String, onClose: () -> Unit, onSave: (String) -> Unit) { var t by remember { mutableStateOf(start) }; val d = m.latest ?: return; val sig = remember(d) { Signals(d.project, m.s.library, d.result.runs[0].plots.first { it.sweep != null }) }; val bad = try { if (t.isBlank()) "Type an expression" else { Trace.eval(t, sig); null } } catch (e: ExprException) { e.message }
    Ask("Trace expression", "Choose two waves and what to do with them, or type any formula. Signals: V(net), V(a,b), I(R1), I(Q1:C), P(R1). Functions: d, integ, lp, hp, abs, sqrt, db, ph, gd, min, max.", onClose) { bench.app.board.Combine(waves(d)) { t = it }; Field(t, { t = it }, "Expression", Modifier.fillMaxWidth(), "V(out)*I(R1)", error = bad != null && t.isNotBlank(), style = Bench.t.number, lines = 3); if (bad != null && t.isNotBlank()) Txt(bad, Bench.t.small, Bench.c.danger); Button("Show", Modifier.fillMaxWidth(), enabled = bad == null) { onSave(t.trim()) } } }

/** Every voltage and current that was calculated, named nets first. */
private fun waves(d: Done) = d.project.circuit.nets.values.filter { it.sheet == Sheet.ROOT && it.name != GROUND && it.pins.isNotEmpty() }.map { it.name }.sortedWith(compareBy({ Regex("n\\d+").matches(it) }, { it })).map { "V($it)" } + d.project.circuit.parts.values.filter { it.sheet == Sheet.ROOT }.map { "I(${it.refDes})" }.sorted()
@Composable private fun AddTrace(m: EditorModel, onClose: () -> Unit) { val d = m.latest ?: return; var own by remember { mutableStateOf(false) }; if (own) { Expression(m, "", onClose) { m.wave.toggle(it, d); onClose() }; return }
    androidx.compose.ui.window.Dialog(onClose) { Column(Modifier.widthIn(max = 420.dp).heightIn(max = 560.dp).clip(RoundedCornerShape(Round.sheet)).background(Bench.c.surface).padding(top = Space.l)) { Txt("Add a trace", Bench.t.title, modifier = Modifier.padding(horizontal = 20.dp)); Item("Two waves together, or a formula", glyph = Glyph.SIGMA, onClick = { own = true })
        LazyColumn { items(waves(d) + d.project.circuit.parts.values.filter { it.sheet == Sheet.ROOT }.map { "P(${it.refDes})" }.sorted()) { t -> val on = m.wave.all.any { it.text.equals(t, true) || it.text.equals("dB($t)", true) }; Item(t, trailing = { if (on) GlyphIcon(Glyph.CHECK, Bench.c.accent) }, onClick = { m.addTrace(t) }) } } } } }

private fun fullX(c: List<Curve>, log: Boolean, span: Pair<Double, Double>?): Pair<Double, Double> { var lo = Double.MAX_VALUE; var hi = -Double.MAX_VALUE; for (k in c) if (k.x.isNotEmpty()) { lo = min(lo, if (log) k.x.firstOrNull { it > 0 } ?: 1.0 else k.x.min()); hi = max(hi, k.x.max()) }; return if (lo < hi) lo to hi else span?.takeIf { it.first < it.second && (!log || it.first > 0) } ?: if (log) 1.0 to 10.0 else 0.0 to 1.0 }
private fun unitX(n: String) = when (n) { "time" -> "s"; "frequency" -> "Hz"; "v-sweep" -> "V"; "i-sweep" -> "A"; "temp-sweep" -> "°C"; "res-sweep" -> "Ω"; else -> "" }

/** Lays the panes under each other with one shared horizontal axis. */
private fun frames(width: Float, height: Float, d: Float, w: WaveState, curves: List<Curve>): List<Pair<Pane, PaneFrame>> {
    val (f0, f1) = fullX(curves, w.logX, w.span); val x0 = w.x0 ?: f0; val x1 = w.x1 ?: f1; val foot = 24 * d; val gap = 10 * d; val h = (height - foot - 8 * d - gap * (w.panes.size - 1)) / w.panes.size
    return w.panes.mapIndexed { i, p -> val mine = curves.filter { c -> p.traces.any { it.text == c.text && it.visible } }; val (a, b) = PlotDraw.range(mine, x0, x1, p.logY); val top = 8 * d + i * (h + gap); p to PaneFrame(64 * d, top, width - 14 * d, top + h.coerceAtLeast(8f), x0, x1, p.lo ?: a, p.hi ?: b, w.logX, p.logY) } }
private fun drawAll(ink: Ink2, width: Float, height: Float, d: Float, w: WaveState, curves: List<Curve>, p: Palette, xName: String) { val f = frames(width, height, d, w, curves); f.forEachIndexed { i, (pane, fr) -> PlotDraw.pane(ink, fr, curves.filter { c -> pane.traces.any { it.text == c.text && it.visible } }, p, d, unitX(xName), pane.traces.firstOrNull()?.let { WaveState.unitOf(it.text) } ?: "", i == f.lastIndex, w.a, w.b) } }

@Composable private fun Panes(w: WaveState, curves: List<Curve>, plot: Plot, modifier: Modifier) {
    val c = Bench.c; val face = Export.face(LocalContext.current); var size by remember { mutableStateOf(IntSize.Zero) }; val d = LocalDensity.current.density; val live by rememberUpdatedState(curves); val haptics = Bench.haptics
    Canvas(modifier.fillMaxWidth().onSizeChanged { size = it }.semantics { contentDescription = "Plot of ${w.all.joinToString { it.text }}. Cursor values are listed below it." }.pointerInput(w, plot) { awaitPointerEventScope { while (true) {
        val e = awaitPointerEvent(); val first = e.changes.first(); fun fr() = frames(size.width.toFloat(), size.height.toFloat(), d, w, live)
        fun zoom(z: Float, at: Offset, pan: Offset, vertical: Boolean) { val f = fr(); if (f.isEmpty()) return; val (p, k) = f.minBy { abs((it.second.top + it.second.bottom) / 2 - at.y) }
            val wide = k.right - k.left; val a0 = k.ax(k.x0); val a1 = k.ax(k.x1); val span = (a1 - a0) / z; val mid = a0 + (at.x - k.left) / wide * (a1 - a0); var n0 = mid - (mid - a0) / z - pan.x / wide * span; val (x0, x1) = fullX(live, w.logX, w.span); val lo = k.ax(x0); val hi = k.ax(x1)
            if (span >= hi - lo) { w.x0 = null; w.x1 = null } else if (span > (hi - lo) * 1e-7) { n0 = n0.coerceIn(lo, hi - span); fun out(v: Double) = if (w.logX) 10.0.pow(v) else v
                w.x0 = out(n0); w.x1 = out(n0 + span) }
            if (vertical) { val tall = k.bottom - k.top; val b0 = k.ay(k.y0); val b1 = k.ay(k.y1); val s = b1 - b0; val m = b0 + (k.bottom - at.y) / tall * s; val y0 = m - (m - b0) / z + pan.y / tall * s / z; fun out(v: Double) = if (p.logY) 10.0.pow(v) else v
                p.lo = out(y0); p.hi = out(y0 + s / z) } }
        if (e.type == PointerEventType.Scroll) { zoom(1.15f.pow(-first.scrollDelta.y), first.position, Offset.Zero, false); first.consume(); continue }
        if (!first.changedToDown()) continue
        // One finger moves a cursor: the nearer one, or places A, then B. Two fingers zoom and pan; mostly-vertical pinches also stretch the voltage axis.
        val start = first.position; var fingers = 1; var moved = false; val k0 = fr().firstOrNull()?.second ?: continue; val x = k0.xAt(start.x.coerceIn(k0.left, k0.right)); val grab = 28 * d; val nearA = w.a?.let { abs(k0.px(it) - start.x) } ?: Float.MAX_VALUE; val nearB = w.b?.let { abs(k0.px(it) - start.x) } ?: Float.MAX_VALUE
        val useA = if (min(nearA, nearB) < grab) nearA <= nearB else w.a == null || w.b != null && nearA <= nearB; val oldA = w.a; val oldB = w.b
        while (true) { val q = awaitPointerEvent(); val on = q.changes.filter { it.pressed }; q.changes.forEach { it.consume() }; if (on.isEmpty()) break
            if (on.size >= 2) { if (fingers == 1) { w.a = oldA; w.b = oldB }; fingers = on.size; val spread = on[0].position - on[1].position; zoom(q.calculateZoom(), q.calculateCentroid(), q.calculatePan(), abs(spread.y) > abs(spread.x) * 0.7f) }
            else if (fingers == 1) { if (!moved && (on[0].position - start).getDistance() > viewConfiguration.touchSlop) moved = true; if (moved) { val v = fr().first().second.let { it.xAt(on[0].position.x.coerceIn(it.left, it.right)) }; if (useA) w.a = v else w.b = v } } }
        if (fingers == 1 && !moved) { haptics.tick(); if (useA) w.a = x else w.b = x }
    } } }) { drawAll(CanvasInk(drawContext.canvas.nativeCanvas, face), size.width.toFloat(), size.height.toFloat(), density, w, curves, c, plot.sweepName!!) }
}

/** Values under the cursors, and what lies between them. */
@Composable private fun Readout(w: WaveState, curves: List<Curve>, xName: String) { val a = w.a; val b = w.b; val u = unitX(xName); if (a == null) return
    val rows = curves.filter { c -> !c.old && c.y.isNotEmpty() && w.all.any { it.text == c.text && it.visible } }.let { l -> if (l.map { it.run }.distinct().size > 6) l.filter { it.run == 0 } else l }
    Column(Modifier.fillMaxWidth().heightIn(max = 170.dp).background(Bench.c.group).verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(horizontal = Space.m, vertical = 6.dp)) {
        @Composable fun cells(l: List<String>, style: androidx.compose.ui.text.TextStyle = Bench.t.numberSmall, col: androidx.compose.ui.graphics.Color = Bench.c.ink) = Row { l.forEachIndexed { i, s -> Txt(s, style, col, Modifier.width(if (i == 0) 190.dp else 104.dp).padding(end = 8.dp), 1) } }
        Row(verticalAlignment = Alignment.CenterVertically) { Txt("A ${Units.format(a, u, 5)}", Bench.t.number); if (b != null) { Txt("    B ${Units.format(b, u, 5)}    difference ${Units.format(b - a, u, 5)}" + if (u == "s" && b != a) "    ${Units.format(1 / abs(b - a), "Hz", 5)}" else "", Bench.t.number) }; IconBtn(Glyph.X, "Remove cursors") { w.a = null; w.b = null } }
        cells(listOf("") + if (b == null) listOf("at A") else listOf("at A", "at B", "B − A", "slope", "lowest", "highest", "average", "RMS"), Bench.t.small, Bench.c.ink2)
        rows.forEach { c -> val yu = WaveState.unitOf(c.text); fun f(v: Double) = if (yu == "°" || yu == "dB") Units.format(v, "", 4) + if (yu == "°") "°" else " dB" else Units.format(v, yu, 4)
            val va = Span.at(c.x, c.y, a); cells(listOf(c.text + if (c.label.isEmpty()) "" else "  ${c.label}") + if (b == null) listOf(f(va)) else { val vb = Span.at(c.x, c.y, b); val s = Span(c.x, c.y, min(a, b), max(a, b)); listOf(f(va), f(vb), f(vb - va), if (a == b) "–" else Units.format((vb - va) / (b - a), if (yu.isEmpty()) "" else "$yu/$u", 4), f(s.min), f(s.max), f(s.avg), f(s.rms)) }) } } }

/** Everything that can be read from each curve: between the two cursors, or over what the plot shows. */
@Composable private fun Numbers(w: WaveState, curves: List<Curve>, modifier: Modifier) { val shown = curves.filter { k -> !k.old && k.y.size > 2 && w.all.any { it.text == k.text && it.visible } }.take(8); var against by remember { mutableStateOf(0) }; val ends = (w.a to w.b).takeIf { it.first != null && it.second != null && it.first != it.second } ?: (w.x0 to w.x1); val x0 = ends.first?.let { min(it, ends.second!!) }; val x1 = ends.second?.let { max(it, ends.first!!) }
    val seen by produceState(emptyList<bench.board.Measured?>(), shown, x0, x1) { value = withContext(Dispatchers.Default) { shown.map { k -> val from = if (x0 == null) 0 else k.x.indexOfFirst { it >= x0 }.coerceAtLeast(0); val to = if (x1 == null) k.x.size else k.x.indexOfLast { it <= x1 } + 1; if (to - from < 3) null else bench.board.Scope.measure(k.x.copyOfRange(from, to), k.y.copyOfRange(from, to)) } } }
    if (shown.isEmpty()) { Txt("Add a trace to measure it.", Bench.t.body, Bench.c.ink2, modifier.padding(20.dp)); return }
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Space.l, vertical = Space.s), Arrangement.spacedBy(8.dp)) {
        Txt(if (w.a != null && w.b != null) "Between the two cursors." else if (x0 != null) "Over the part that the plot shows." else "Over the whole run. Set two cursors on the plot, or zoom in, to measure a part of it.", Bench.t.small, Bench.c.ink2)
        if (shown.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Txt("Phase and delay against", Bench.t.small, Bench.c.ink2); shown.forEachIndexed { i, k -> Chip(k.text, i == against.coerceAtMost(shown.lastIndex)) { against = i } } }
        if (seen.size == shown.size) Box(Modifier.horizontalScroll(rememberScrollState())) { bench.app.board.GaugeTable(shown.map { Triple(it.text + if (it.label.isEmpty()) "" else "  ${it.label}", Bench.c.traces[it.color % Bench.c.traces.size], WaveState.unitOf(it.text)) }, seen, bench.board.Gauge.entries.filter { shown.size > 1 || it != bench.board.Gauge.PHASE && it != bench.board.Gauge.DELAY }, against.coerceAtMost(shown.lastIndex), false, Bench.t.numberSmall, Bench.c.ink2, about = true) } } }

@Composable private fun SpectrumView(w: WaveState, curves: List<Curve>, modifier: Modifier) { val c = Bench.c; val face = Export.face(LocalContext.current); val vis = curves.filter { k -> !k.old && k.y.isNotEmpty() && k.run == 0 && w.all.any { it.text == k.text && it.visible } }; val x0 = w.x0; val x1 = w.x1
    val sp by produceState(emptyList<Curve>(), vis, w.window, x0, x1) { value = withContext(Dispatchers.Default) { vis.map { k -> val s = Fourier.spectrum(k.x, k.y, w.window, 65536, x0 ?: k.x.first(), x1 ?: k.x.last()); Curve(k.text, k.color, 0, "", false, s.freq, DoubleArray(s.amp.size) { 20 * log10(max(s.amp[it], 1e-15)) }) } } }
    Column(modifier) { Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Space.m), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Txt("Window", Bench.t.small, c.ink2); Fourier.Window.entries.forEach { k -> Chip(k.label, w.window == k) { w.window = k } } }
        if (vis.isEmpty()) Txt("Add a trace on the Plot page first.", Bench.t.body, c.ink2, Modifier.padding(20.dp))
        Canvas(Modifier.weight(1f).fillMaxWidth()) { if (sp.isEmpty()) return@Canvas; val d = density; val f0 = sp.minOf { it.x[1] }; val f1 = sp.maxOf { it.x.last() }; val top = sp.maxOf { it.y.max() }; val hi = ceil(top / 20) * 20 + 5; val lo = hi - 125
            PlotDraw.pane(CanvasInk(drawContext.canvas.nativeCanvas, face), PaneFrame(64 * d, 8 * d, size.width - 14 * d, size.height - 24 * d, f0, f1, lo, hi, true, false), sp, c, d, "Hz", "dB", true, null, null) }
        val h = remember(vis) { vis.mapNotNull { k -> period(k)?.let { f -> Fourier.harmonics(k.x, k.y, f)?.let { k.text to it } } } }
        Column(Modifier.fillMaxWidth().background(c.group).padding(horizontal = Space.m, vertical = 6.dp)) { if (h.isEmpty()) Txt("No steady repetition was found, so distortion is not shown.", Bench.t.small, c.ink2); h.forEach { (n, x) -> Txt("$n: fundamental ${Units.format(x.fundamental, "Hz")}, total harmonic distortion ${if (x.thd < 1e-5) "below 0.001" else "%.3g".format(x.thd * 100)}%  (harmonics 2–5: ${x.amps.drop(1).take(4).joinToString { Units.format(it, "", 3) }})", Bench.t.numberSmall) }; Txt("Level is in dB relative to 1 (volt or ampere), peak. Zoom the plot first to analyse only part of the run.", Bench.t.small, c.ink2) } } }
/** The repetition rate from the last few upward crossings of the average, or null when they are uneven. */
private fun period(k: Curve): Double? { val s = Span(k.x, k.y, k.x.first() + (k.x.last() - k.x.first()) * 0.3, k.x.last()); val m = s.avg; if (s.pp < 1e-9) return null; val c = Span.crossings(k.x, DoubleArray(k.y.size) { k.y[it] - m }, 1).filter { it > k.x.first() + (k.x.last() - k.x.first()) * 0.3 }; if (c.size < 3) return null; val g = c.zipWithNext { a, b -> b - a }; val avg = g.average(); return if (g.all { abs(it - avg) < avg * 0.02 }) 1 / avg else null }

@Composable private fun XyView(w: WaveState, curves: List<Curve>, modifier: Modifier) { val c = Bench.c; val face = Export.face(LocalContext.current); val names = w.all.map { it.text }; val xn = w.xy?.takeIf { it in names } ?: names.firstOrNull()
    Column(modifier) { if (names.size < 2) Txt("Add at least two traces. One becomes the horizontal axis.", Bench.t.body, c.ink2, Modifier.padding(20.dp)) else Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Space.m), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Txt("Horizontal axis", Bench.t.small, c.ink2); names.forEach { n -> Chip(n, n == xn) { w.xy = n } } }
        Canvas(Modifier.weight(1f).fillMaxWidth()) { val xs = curves.filter { !it.old && it.text == xn && it.y.isNotEmpty() }; val ys = curves.filter { !it.old && it.text != xn && it.y.isNotEmpty() && w.all.any { t -> t.text == it.text && t.visible } }; if (xs.isEmpty() || ys.isEmpty()) return@Canvas
            val d = density; val (a, b) = PlotDraw.range(xs.map { Curve("", 0, 0, "", false, it.x, it.y) }, -Double.MAX_VALUE, Double.MAX_VALUE, false); val (lo, hi) = PlotDraw.range(ys, -Double.MAX_VALUE, Double.MAX_VALUE, false); val f = PaneFrame(64 * d, 8 * d, size.width - 14 * d, size.height - 24 * d, a, b, lo, hi, false, false); val ink = CanvasInk(drawContext.canvas.nativeCanvas, face)
            PlotDraw.pane(ink, f, emptyList(), c, d, WaveState.unitOf(xn!!), WaveState.unitOf(ys[0].text), true, null, null)
            // shortcut: skips points when a run has more than 50,000, fine for loops and characteristic curves; use min/max reduction along the path if glitches matter here.
            for (y in ys) { val x = xs.firstOrNull { it.run == y.run } ?: continue; val step = (y.y.size / 50_000).coerceAtLeast(1); val p = FloatArray((y.y.size / step + 1) * 2); var n = 0; for (i in y.y.indices step step) { p[n++] = f.px(x.y[i]); p[n++] = f.py(y.y[i]) }; ink.poly(p, n, c.traces[y.color % c.traces.size], 2 * d, null) } } } }

/** All bits of one trace over each other, and how far they leave a gap. */
@Composable private fun EyeView(m: EditorModel, curves: List<Curve>, modifier: Modifier) { val w = m.wave; val c = Bench.c; val face = Export.face(LocalContext.current); val l = curves.filter { !it.old && it.run == 0 && it.y.isNotEmpty() }; val k = l.firstOrNull { it.text == w.eye } ?: l.lastOrNull(); val unit = WaveState.unitOf(k?.text ?: "")
    val eye by produceState<Pair<Boolean, Eye?>>(false to null, k, w.bit) { value = false to null; value = true to k?.let { withContext(Dispatchers.Default) { Eye.of(it.x, it.y, w.bit) } } }; val (done, e) = eye
    Column(modifier) { Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Space.m), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { if (l.size > 1) l.forEach { x -> Chip(x.text, x === k) { w.eye = x.text } }; if (e != null || w.bit != null) { Txt("Bits per second", Bench.t.small, c.ink2); val r = 1 / (w.bit ?: e!!.period); NumberBox(Units.format(r, "", 4), "Type the bits per second") { m.prompt = Prompt.Number("Bits per second", "bit/s", Units.format(r, "", 6), 1e-3..1e12) { w.bit = 1 / it } }; if (w.bit != null) Button("Measure it", kind = Btn.PLAIN) { w.bit = null } } }
        if (e == null) { if (done) Txt("An eye diagram needs a signal that carries bits. Set a generator to Random bits, run long enough for a hundred of them, and add the trace on the Plot page.", Bench.t.body, c.ink2, Modifier.padding(20.dp)); return@Column }
        Canvas(Modifier.weight(1f).fillMaxWidth().semantics { contentDescription = "Eye diagram of ${k!!.text}" }) { val d = density; val lo = e.pieces.minOf { p -> (1 until p.size step 2).minOf { p[it] } }; val hi = e.pieces.maxOf { p -> (1 until p.size step 2).maxOf { p[it] } }; val room = (hi - lo) * 0.08; val f = PaneFrame(64 * d, 8 * d, size.width - 14 * d, size.height - 24 * d, 0.0, 2 * e.period, lo - room, hi + room, false, false); val ink = CanvasInk(drawContext.canvas.nativeCanvas, face); PlotDraw.pane(ink, f, emptyList(), c, d, "s", unit, true, null, null)
            // Where many bits run over the same place, the thin lines add up and the picture gets denser.
            val col = c.traces[k!!.color % c.traces.size].copy(alpha = (24f / e.pieces.size).coerceIn(0.12f, 0.8f)); ink.clip(f.left, f.top, f.right, f.bottom) { for (p in e.pieces) { val q = FloatArray(p.size); for (i in p.indices step 2) { q[i] = f.px(p[i]); q[i + 1] = f.py(p[i + 1]) }; ink.poly(q, q.size, col, 1.6f * d, null) }
                if (e.height > 0) { val x = f.px(e.period * (0.5 + e.best)); ink.line(x, f.py(e.low), x, f.py(e.high), c.ink, 2 * d); val y = f.py(e.middle); ink.line(f.px(e.period / 2 + e.jitter / 2), y, f.px(e.period * 1.5 - e.jitter / 2), y, c.ink, 2 * d) } } }
        Column(Modifier.fillMaxWidth().background(c.group).padding(horizontal = Space.m, vertical = 6.dp)) { Txt(if (e.height > 0) "Open by ${Units.format(e.height, unit, 3)} at ${(e.best * 100).roundToInt()} % of the bit, and for ${Units.format(e.width, "s", 3)} of ${Units.format(e.period, "s", 3)} at the middle" else "The eye is closed. A receiver would mistake some of the bits", Bench.t.numberSmall, if (e.height > 0) c.ink else c.danger)
            Txt("The edges wander by ${Units.format(e.jitter, "s", 3)} (rms ${Units.format(e.jitterRms, "s", 3)}). ${e.bits} bits lie over each other.", Bench.t.small, c.ink2) } } }

@Composable private fun Tables(m: EditorModel, d: Done, modifier: Modifier) = LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = Space.m, vertical = Space.s), verticalArrangement = Arrangement.spacedBy(Space.l)) {
    val r = d.result; val names = r.runs.flatMap { it.measured.keys }.distinct()
    if (names.isNotEmpty()) item { Group("Measurements") { r.runs.take(200).forEachIndexed { i, x -> if (i > 0) Divider(); if (x.label.isNotEmpty()) Txt(x.label, Bench.t.smallStrong, Bench.c.ink2, Modifier.padding(start = Space.l, top = 8.dp)); names.forEach { n -> Item(n, value = x.measured[n]?.let { Units.format(it, "", 6) } ?: "not reached") } } } }
    val first = r.runs[0]; first.plots.firstOrNull { it.sweepName == "frequency" && "loop" in d.command.lowercase() }?.let { p -> item { val g = LoopGain.margins(p); Group("Stability", "A phase margin above about 45° and a gain margin above about 6 dB usually mean a well-behaved loop.") { Item("Crossover frequency", value = g.crossover?.let { Units.format(it, "Hz") } ?: "never crosses 0 dB"); Divider(); Item("Phase margin", value = g.phaseMargin?.let { "%.1f°".format(it) } ?: "–"); Divider(); Item("Gain margin", value = g.gainMargin?.let { "%.1f dB".format(it) } ?: "–") } } }
    first.plots.filter { it.sweep == null }.forEach { p -> val sig = Signals(d.project, m.s.library, p); val named = p.vectors.keys.filter { '#' !in it }
        if (p.kind == "op") { item { Group("Voltages") { d.project.circuit.nets.values.filter { it.sheet == Sheet.ROOT && it.name != GROUND }.sortedBy { it.name }.mapNotNull { n -> sig.voltage(n.name)?.let { n.name to it.re[0] } }.forEachIndexed { i, (n, v) -> if (i > 0) Divider(); Item(n, value = Units.format(v, "V", 5)) } } }
            item { Group("Currents into each part", "Positive means current flows into the first pin.") { d.project.circuit.parts.values.filter { it.sheet == Sheet.ROOT }.sortedBy { it.refDes }.mapNotNull { q -> sig.current(q.refDes)?.let { Triple(q.refDes, it.re[0], sig.power(q.refDes)?.re?.get(0)) } }.forEachIndexed { i, (n, v, w) -> if (i > 0) Divider(); Item(n, value = Units.format(v, "A", 5), about = w?.let { "Power ${Units.format(it, "W", 4)}" }) } } } }
        else item { Group(AnalysisForm.of(d.command)?.title ?: p.kind) { named.sorted().forEachIndexed { i, n -> if (i > 0) Divider(); val v = p.vectors.getValue(n); Item(n.replace('_', ' '), value = (0 until minOf(v.size, 1)).joinToString { if (v.im == null || v.im!![it] == 0.0) Units.format(v.re[it], "", 5) else "${Units.format(v.re[it], "", 5)} ${if (v.im!![it] < 0) "−" else "+"} j${Units.format(abs(v.im!![it]), "", 5)}" }) } } } }
    if (names.isEmpty() && first.plots.all { it.sweep != null }) item { Txt("Nothing to list. Add a measurement such as .meas tran peak MAX V(out) under Extra SPICE lines in Analysis setup.", Bench.t.body, Bench.c.ink2, Modifier.padding(Space.s)) }
}
