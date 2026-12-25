package bench.app.editor

import android.graphics.Picture
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.repeatOnLifecycle
import bench.app.*
import bench.app.design.*
import bench.model.*
import bench.schematic.*
import bench.schematic.Box
import bench.sim.*
import kotlinx.coroutines.*
import kotlin.math.*

/** Where the sheet sits on the screen. [scale] is pixels per grid step. */
@Stable class Viewport(private val density: Float) {
    var scale by mutableFloatStateOf(9f * density); var ox by mutableFloatStateOf(0f); var oy by mutableFloatStateOf(0f); var size by mutableStateOf(IntSize.Zero)
    val min get() = 1.2f * density; val max get() = 60f * density
    fun x(px: Float) = ((px - ox) / scale).toDouble()
        fun y(py: Float) = ((py - oy) / scale).toDouble()
    fun px(x: Double) = (x * scale + ox).toFloat()
        fun py(y: Double) = (y * scale + oy).toFloat()
    fun zoom(by: Float, at: Offset) { val s = (scale * by).coerceIn(min, max); ox = at.x - (at.x - ox) * s / scale; oy = at.y - (at.y - oy) * s / scale; scale = s }
    /** What is visible, in grid steps. */
    val box get() = Box(x(0f), y(0f), x(size.width.toFloat()), y(size.height.toFloat()))
    /** The part of the screen not covered by panels. */
    var inset by mutableStateOf(Rect.Zero)
    suspend fun show(b: Box, spec: AnimationSpec<Float>, largest: Float = 14f * density) {
        val w = (size.width - inset.left - inset.right).coerceAtLeast(50f); val h = (size.height - inset.top - inset.bottom).coerceAtLeast(50f)
        val s = minOf(w / b.w.toFloat(), h / b.h.toFloat()).coerceIn(min, largest); val tx = inset.left + w / 2 - (b.cx * s).toFloat(); val ty = inset.top + h / 2 - (b.cy * s).toFloat()
        val s0 = scale; val x0 = ox; val y0 = oy; animate(0f, 1f, animationSpec = spec) { t, _ -> scale = s0 + (s - s0) * t; ox = x0 + (tx - x0) * t; oy = y0 + (ty - y0) * t } }
}

private enum class Mode { WAIT, PAN, MOVE, BOX, WIRE, PLACE, DONE, TURN, PROBE }

@Composable fun SchematicCanvas(m: EditorModel, v: Viewport, onMenu: (IntOffset, Item?, Pt) -> Unit, modifier: Modifier = Modifier) {
    val c = Bench.c; val context = LocalContext.current; val face = remember { Export.face(context) }; val density = LocalDensity.current; val haptics = Bench.haptics; val spec = Bench.motion.settle<Float>()
    // Live state of the gesture under way. It is not part of the project until the finger lifts.
    var drag by remember { mutableStateOf<Pt?>(null) }; var marquee by remember { mutableStateOf<Rect?>(null) }; var tip by remember { mutableStateOf<Offset?>(null) }; var pen by remember { mutableStateOf(false) }
    val menu by rememberUpdatedState(onMenu)

    var fitted by remember { mutableStateOf(false) }
    LaunchedEffect(m.fitRequest, v.size != IntSize.Zero) { if (v.size != IntSize.Zero) { val b = m.draw.extents(m.project, m.sheet)?.grow(4.0) ?: Box(-20.0, -14.0, 20.0, 14.0); v.show(b, if (fitted) spec else snap()); fitted = true } }
    LaunchedEffect(m.lookAt) { m.lookAt?.let { v.show(it, spec); m.lookAt = null } }

    // The simulator rests while the app is in the background, and goes on from the same voltages afterwards.
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle; LaunchedEffect(m.live.on) { if (m.live.on) life.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { m.live.run(bench.app.board.calmly()) } }
    val words = rememberTextMeasurer(); val type = Bench.t.smallStrong
    val turning by rememberTurning(m)
    val dragging = drag != null; val sel = m.selection; val going = m.loose; val p = m.project; val detail = if (v.scale < 3.2f * density.density) 0 else if (v.scale < 5f * density.density) 1 else 2
    val lit = remember(p, sel, m.sheet) { litWires(m, sel) }
    // Where the simulation has put switches, and what turns by itself. This changes rarely, unlike the angles.
    val states by remember(p, m.sheet) { derivedStateOf { val l = m.live; if (!l.running || !l.look.parts || m.sheet != Sheet.ROOT) emptyMap() else buildMap { for (y in p.schematic.symbols) { val live = l.looks[y.part] ?: continue; live["state"]?.let { put(y.part, if (it > 0.5f) 1 else 0) }; if (("turn" in live || "angle" in live) && m.draw.unit(p, y)?.let(m.draw::moves) == true) put(y.part, SchematicDrawing.MOVING) } } } }
    // The sheet is recorded once and replayed while panning and zooming, so only edits cost drawing time.
    val sheetPicture = remember(p, sel, lit, m.sheet, dragging, detail, c, states) { record { m.draw.draw(p, m.sheet, CanvasPen(it, c, face), selected = sel, lit = lit, detail = detail, junctions = if (dragging) emptyList() else m.junctions, skip = if (dragging) going else emptySet(), controls = true, states = states) } }
    val moving = remember(p, sel, dragging, c, detail) { if (!dragging) null else record { m.draw.draw(p, m.sheet, CanvasPen(it, c, face), selected = sel, detail = detail, junctions = emptyList(), skip = m.draw.inside(p, m.sheet, Box(-1e7, -1e7, 1e7, 1e7)) - going, controls = true) } }
    val readings = remember(p, m.readings, m.sheet, c, m.following) { m.readings?.let { d -> record { drawReadings(m, d, CanvasPen(it, c, face)) } } }
    val ghost = (m.tool as? Tool.Place)?.let { t -> remember(t, c) { val d = m.s.library.of(p.circuit, Part(PartId("?"), "", t.def)); if (d == null) null else record { cv -> m.draw.symbol(d.units[0], Placement(Pt(0, 0), t.rot, t.mirror), CanvasPen(cv, c, face), Ink.SELECTED) } } }

    Canvas(modifier.fillMaxSize().onSizeChanged { v.size = it }.semantics { contentDescription = "Schematic, ${p.circuit.parts.size} parts. The inspector lists every part." }.pointerInput(m, v) {
        val slop = viewConfiguration.touchSlop; var lastPen = -10_000L
        awaitPointerEventScope {
            fun reach() = (22.dp.toPx() / v.scale).toDouble().coerceIn(0.6, 3.0)
            fun grid(o: Offset) = m.snap(v.x(o.x), v.y(o.y), if (m.tool is Tool.Place) 0.0 else reach().coerceAtMost(1.6))
            fun hit(o: Offset) = m.draw.hit(m.project, m.sheet, v.x(o.x), v.y(o.y), reach())
            while (true) {
                val e = awaitPointerEvent(); val first = e.changes.first()
                if (e.type == PointerEventType.Scroll) { val d = first.scrollDelta; if (e.keyboardModifiers.isShiftPressed) { v.ox -= d.y * 60 } else v.zoom(1.12f.pow(-d.y), first.position); first.consume(); continue }
                // A mouse or pen held above the glass shows where it would act.
                if (!first.pressed && first.type != PointerType.Touch) { tip = if (e.type == PointerEventType.Exit) null else first.position; pen = first.type == PointerType.Stylus; if (pen) lastPen = first.uptimeMillis; continue }
                if (!first.changedToDown()) continue
                val isPen = first.type == PointerType.Stylus || first.type == PointerType.Eraser
                // A palm lands while the pen is near or just after; it must not draw, tap or pan.
                if (!isPen && first.type == PointerType.Touch && first.uptimeMillis - lastPen < 400) { while (currentEvent.changes.any { it.pressed }) { val q = awaitPointerEvent(); if (q.changes.any { it.type == PointerType.Stylus && it.pressed }) break }; if (currentEvent.changes.none { it.type == PointerType.Stylus && it.pressed }) continue }
                val down = currentEvent.changes.firstOrNull { it.pressed && (it.type == PointerType.Stylus) } ?: first
                gesture(m, v, down, isPen || down.type == PointerType.Stylus, slop, lastPen > 0, ::grid, ::hit, { o -> if (m.tool == Tool.Select || m.tool == Tool.Probe) m.draw.knobAt(m.project, m.sheet, v.x(o.x), v.y(o.y), (24.dp.toPx() / v.scale).toDouble().coerceAtMost(3.0)) else null }, haptics, { drag = it }, { marquee = it }, { tip = it }, { o, i, g -> menu(o, i, g) })
                if (isPen || down.type == PointerType.Stylus) lastPen = currentEvent.changes.firstOrNull()?.uptimeMillis ?: lastPen
                if (down.type == PointerType.Touch) tip = null
            }
        }
    }) {
        drawRect(c.mat); dots(v, c)
        sheetGroups(m, v, c, words, type, drag)
        val u = v.scale / CanvasPen.U.toFloat()
        drawIntoCanvas { cv -> val n = cv.nativeCanvas
            fun play(pic: Picture?, dx: Float = 0f, dy: Float = 0f) { if (pic == null) return; n.save(); n.translate(v.ox + dx, v.oy + dy); n.scale(u, u); pic.draw(n); n.restore() }
            play(sheetPicture); drag?.let { play(moving, it.x * v.scale, it.y * v.scale) }; if (!dragging && !m.live.running) play(readings)
            val at = tip ?: if (m.tool is Tool.Place) Offset(size.width / 2, size.height / 2) else null
            if (ghost != null && at != null) { val t = m.tool as Tool.Place; val g = Pt(v.x(at.x).roundToInt(), v.y(at.y).roundToInt()); val to = m.landing(t.def, g, t.rot, t.mirror)
                // The part is seen turning and snapping into a wire before it is let go.
                n.save(); n.rotate(90f * (to.rot - t.rot), v.px(to.at.x.toDouble()), v.py(to.at.y.toDouble())); play(ghost, to.at.x * v.scale, to.at.y * v.scale); n.restore() } }
        if (!dragging) liveSheet(m, v, c, face)
        if (m.live.look.names && !dragging && detail > 0) netPlates(m, v, c, words, type)
        // The name of what the pen or mouse is over, or of what was tapped.
        if (m.path.isEmpty() && !dragging && (m.tool == Tool.Select || m.tool == Tool.Probe)) { val o = tip; val over = o?.let { m.draw.hit(p, m.sheet, v.x(it.x), v.y(it.y), 0.8) }; val one = sel.singleOrNull(); val item = over ?: one
            val where = if (over != null) o else (one as? Item.W)?.let { w -> p.schematic.wires.firstOrNull { it.id == w.id } }?.let { Offset(v.px((it.a.x + it.b.x) / 2.0), v.py((it.a.y + it.b.y) / 2.0)) } ?: (one as? Item.Sym)?.takeIf { m.live.running }?.let { y -> p.schematic.symbols.firstOrNull { it.part == y.part && it.unit == y.unit } }?.let { m.draw.box(p, it) }?.let { Offset(v.px(it.cx), v.py(it.y1) + 38.dp.toPx()) }
            if (where != null) branchSays(m, item, if (over == null) null else Pt(v.x(where.x).roundToInt(), v.y(where.y).roundToInt()))?.takeIf { over != null || one !is Item.Sym || " " in it }?.let { plate(words, type, it, where, c.select, c.surface, 24.dp) } }
        if (!dragging && m.path.isEmpty()) sheetSweep(m, v, c, words, type, turning)
        m.compare.marks?.let { (odd, rest) -> if (m.sheet == Sheet.ROOT) for ((pin, at) in pinPositions(p.circuit, p.schematic, m.lib, m.sheet)) { val ink = if (pin in odd) c.danger else if (pin in rest) c.select else continue; val o = Offset(v.px(at.x.toDouble()), v.py(at.y.toDouble())); drawCircle(ink, 5.dp.toPx(), o); drawCircle(ink, 9.dp.toPx(), o, style = Stroke(2.dp.toPx())) } }
        val carried = (m.tool as? Tool.Touch)?.probe; if (!dragging) sheetProbes(m, v, c, words, type, tip?.let { t -> carried?.let { it to t } })
        if (carried != null) tip?.let { t -> val g = m.snap(v.x(t.x), v.y(t.y), 1.6); if (m.connects(g)) drawCircle(c.select, 9.dp.toPx(), Offset(v.px(g.x.toDouble()), v.py(g.y.toDouble())), style = Stroke(2.dp.toPx())) }
        val pts = m.path
        val snapped = tip?.takeIf { m.tool == Tool.Wire || m.tool == Tool.Bus || pts.isNotEmpty() || pen }?.let { m.snap(v.x(it.x), v.y(it.y), (22.dp.toPx() / v.scale).toDouble().coerceIn(0.6, 1.6)) }
        val live = if (pts.isNotEmpty() && snapped != null) m.preview(pts, snapped) else pts
        for (i in 1 until live.size) drawLine(c.select, Offset(v.px(live[i - 1].x.toDouble()), v.py(live[i - 1].y.toDouble())), Offset(v.px(live[i].x.toDouble()), v.py(live[i].y.toDouble())), max(2.dp.toPx(), v.scale * 0.2f), StrokeCap.Round)
        if (pts.size == 1) drawCircle(c.select, 5.dp.toPx(), Offset(v.px(pts[0].x.toDouble()), v.py(pts[0].y.toDouble())))
        // A ring marks a real connection point, so it is clear before touching down whether the wire will join.
        if (snapped != null) { val o = Offset(v.px(snapped.x.toDouble()), v.py(snapped.y.toDouble())); if (m.connects(snapped)) drawCircle(c.select, 9.dp.toPx(), o, style = Stroke(2.dp.toPx())) else drawCircle(c.select, 3.dp.toPx(), o) }
        marquee?.let { r -> drawRect(c.select.copy(alpha = 0.12f), r.topLeft, r.size); drawRect(c.select, r.topLeft, r.size, style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))) }
    }
}

private suspend fun AwaitPointerEventScope.gesture(m: EditorModel, v: Viewport, down: PointerInputChange, isPen: Boolean, slop: Float, penUsed: Boolean, grid: (Offset) -> Pt, hit: (Offset) -> Item?, knob: (Offset) -> Knob?, haptics: Haptics, drag: (Pt?) -> Unit, box: (Rect?) -> Unit, tip: (Offset?) -> Unit, menu: (IntOffset, Item?, Pt) -> Unit) {
    var mode = Mode.WAIT; val start = down.position; val t0 = down.uptimeMillis; var fingers = 1; var moved = 0f; var last = start; val g0 = grid(start); val turning = if (down.type == PointerType.Eraser) null else knob(start); val item = turning?.let { Item.Sym(it.part.id, 0) } ?: hit(start); val mods = currentEvent.keyboardModifiers
    val held = if (m.tool == Tool.Select || m.tool == Tool.Probe || m.tool is Tool.Touch) m.leads.held(start, v, 20.dp.toPx(), PEN.toPx()) else null; val was = m.tool
    val erase = down.type == PointerType.Eraser; val secondary = currentEvent.buttons.isSecondaryPressed; val middle = currentEvent.buttons.isTertiaryPressed; var by = Pt(0, 0)
    fun cancelOne() { drag(null); box(null); if (mode == Mode.WIRE) m.path = emptyList(); if (mode == Mode.PROBE) { m.choose(if (was is Tool.Touch) was else Tool.Select); tip(null) } }
    if (m.tool is Tool.Place) tip(start)
    while (true) {
        val left = 420 - (currentEvent.changes.firstOrNull()?.uptimeMillis?.minus(t0) ?: 0)
        val e = if (mode == Mode.WAIT && fingers == 1 && !secondary) withTimeoutOrNull(left.coerceAtLeast(1)) { awaitPointerEvent() } else awaitPointerEvent()
        if (e == null) { haptics.hold(); mode = Mode.DONE; if (m.tool !is Tool.Place) menu(IntOffset(start.x.roundToInt(), start.y.roundToInt()), item, g0); continue }
        val on = e.changes.filter { it.pressed && !(isPen && it.type == PointerType.Touch) }; e.changes.forEach { it.consume() }
        if (on.size > fingers) { fingers = on.size; if (mode != Mode.PAN && mode != Mode.DONE) { cancelOne(); mode = Mode.PAN; last = Offset.Unspecified } }
        if (on.isEmpty()) break
        when {
            on.size >= 2 && mode == Mode.PAN -> { moved += e.calculatePan().getDistance() + abs(e.calculateZoom() - 1) * 200; v.zoom(e.calculateZoom(), e.calculateCentroid()); val d = e.calculatePan(); v.ox += d.x; v.oy += d.y; last = Offset.Unspecified }
            else -> { val o = on[0].position
                if (mode == Mode.WAIT && (o - start).getDistance() > slop * if (isPen) 0.6f else 1f) mode = when { held != null && !middle && !secondary -> Mode.PROBE.also { m.choose(Tool.Touch(held)) }; m.tool is Tool.Touch -> Mode.PROBE; turning != null && !middle && !secondary -> Mode.TURN; middle || secondary || (!isPen && penUsed && down.type == PointerType.Touch) -> Mode.PAN; m.tool is Tool.Place -> Mode.PLACE
                    m.tool == Tool.Wire || m.tool == Tool.Bus -> Mode.WIRE.also { if (m.path.isEmpty()) m.path = listOf(g0) }
                    // The pen draws a wire when it starts on something a wire can join, whatever tool is active.
                    isPen && !erase && (m.tool == Tool.Select || m.tool == Tool.Probe) && m.connects(g0) && item !in m.selection -> Mode.WIRE.also { m.path = listOf(g0) }
                    // A locked part is like the paper: a drag that starts on it moves the view.
                    m.tool == Tool.Select && item != null && m.ed.locked(m.project, setOf(item)).isNotEmpty() -> Mode.PAN
                    m.tool == Tool.Select && item != null -> Mode.MOVE.also { if (item !in m.selection) m.selection = if (m.adding || mods.isShiftPressed) m.selection + m.whole(item) else m.whole(item); haptics.tick() }
                    m.tool == Tool.Select -> Mode.BOX; else -> Mode.PAN }
                when (mode) {
                    Mode.PAN -> { if (last != Offset.Unspecified) { v.ox += o.x - last.x; v.oy += o.y - last.y; moved += (o - last).getDistance() } }
                    Mode.MOVE -> { val n = Pt(((o.x - start.x) / v.scale).roundToInt(), ((o.y - start.y) / v.scale).roundToInt()); if (n != by) haptics.tick(); by = n; drag(n) }
                    Mode.BOX -> box(Rect(min(start.x, o.x), min(start.y, o.y), max(start.x, o.x), max(start.y, o.y)))
                    // Up or right turns it up. 200 dp is the whole range, so a small knob can still be set to one percent.
                    Mode.TURN -> { val t = turning!!.turn + ((o.x - start.x) - (o.y - start.y)) / 200.dp.toPx(); if (m.turn(turning.part.id, turning.dial, t, t0)) haptics.tick() }
                    Mode.WIRE, Mode.PLACE, Mode.PROBE -> tip(o); else -> {} }
                last = o } }
    }
    val end = if (last == Offset.Unspecified) start else last; val quick = currentEvent.changes.first().uptimeMillis - t0 < 300
    when (mode) {
        Mode.PAN -> if (fingers >= 2 && quick && moved < slop * 1.5f) { haptics.done(); if (fingers == 2) m.undo() else m.redo() }
        Mode.MOVE -> if (by != Pt(0, 0)) m.drop(by)
        Mode.BOX -> { val f = m.draw.inside(m.project, m.sheet, Box(v.x(min(start.x, end.x)), v.y(min(start.y, end.y)), v.x(max(start.x, end.x)), v.y(max(start.y, end.y)))).let { l -> l + l.flatMap(m::whole) }; m.selection = if (m.adding || mods.isShiftPressed) m.selection + f else f; if (f.isNotEmpty()) haptics.done() }
        Mode.WIRE -> { val g = grid(end); val pts = m.path + m.route(m.path.last(), g).drop(1); m.finishWire(pts); if (m.connects(g)) haptics.done() }
        Mode.PLACE -> { val t = m.tool as Tool.Place; m.place(t.def, Pt(v.x(end.x).roundToInt(), v.y(end.y).roundToInt()), t.rot, t.mirror, t.saved); haptics.done() }
        Mode.PROBE -> if (m.leads.put((m.tool as Tool.Touch).probe, v.x(end.x), v.y(end.y), hit(end))) { if (held != null) m.choose(was.takeIf { it !is Tool.Touch } ?: Tool.Select); haptics.done() }
        Mode.WAIT -> if (held != null && !secondary) { m.leads.pick(held); haptics.tick() } else if (secondary) menu(IntOffset(start.x.roundToInt(), start.y.roundToInt()), item, g0) else tap(m, start, g0, item, mods.isShiftPressed || mods.isCtrlPressed, v, haptics)
        Mode.DONE, Mode.TURN -> {} }
    drag(null); box(null); if (m.path.isEmpty() && m.tool !is Tool.Place) tip(null)
}

private fun tap(m: EditorModel, o: Offset, g: Pt, item: Item?, add: Boolean, v: Viewport, h: Haptics) {
    val lever = (item as? Item.Sym)?.takeIf { !add && !m.adding && (m.tool == Tool.Select || m.tool == Tool.Probe) }?.let { s -> m.levers(s.part).firstOrNull { it.key != "state" }?.let { _ -> m.project.schematic.symbols.firstOrNull { it.part == s.part && it.unit == s.unit }?.let { m.draw.tapped(m.project, it, v.x(o.x), v.y(o.y)) }?.let { (key, k) -> m.levers(s.part).firstOrNull { it.key == key }?.to(k) } } ?: m.lever(s.part)?.to(-1) }
    if (lever != null) { m.flip((item as Item.Sym).part, lever.first, lever.second); if (m.tool == Tool.Select) m.pick(item); h.done(); return }
    when (val t = m.tool) {
        Tool.Select -> { if (item == null) m.selection = emptySet() else m.pick(item, add || m.adding); if (item != null) h.tick() }
        Tool.Probe -> { m.probe(item, g); h.tick() }
        is Tool.Touch -> if (m.leads.put(t.probe, v.x(o.x).toDouble(), v.y(o.y).toDouble(), item)) h.done()
        Tool.Wire, Tool.Bus -> if (m.path.isEmpty()) m.path = listOf(g) else { val pts = m.path + m.route(m.path.last(), g).drop(1); if (g == m.path.last() || m.connects(g)) { m.finishWire(pts); h.done() } else m.path = pts }
        Tool.Ground -> { m.edit("Place ground") { m.ed.label(it, g, GROUND, LabelKind.GROUND, m.sheet) }; h.done() }
        Tool.Net -> m.prompt = Prompt.Name(LabelKind.NET, g); Tool.Power -> m.prompt = Prompt.Name(LabelKind.POWER, g); Tool.Port -> m.prompt = Prompt.Name(LabelKind.PORT, g); Tool.Text -> m.prompt = Prompt.Note(g)
        is Tool.Place -> { m.place(t.def, Pt(v.x(o.x).roundToInt(), v.y(o.y).roundToInt()), t.rot, t.mirror, t.saved); h.done() } }
}

private fun record(f: (android.graphics.Canvas) -> Unit) = Picture().apply { f(beginRecording(1, 1)); endRecording() }

/** All wires of the net that is selected, so a net lights up as a whole. */
private fun litWires(m: EditorModel, sel: Set<Item>): Set<String> {
    val w = sel.singleOrNull() as? Item.W ?: return emptySet(); val n = m.draw.wireNets(m.project, m.sheet); val mine = n[w.id] ?: return emptySet(); return n.filterValues { it == mine }.keys }

private fun drawReadings(m: EditorModel, d: Done, pen: CanvasPen) {
    if (m.sheet != Sheet.ROOT || d.stale(m.project) && !m.following) return // old numbers beside new values would mislead
    val plot = d.result.runs[0].plots.first { it.kind == "op" }; val sig = Signals(d.project, m.s.library, plot); val p = m.project; val seen = HashSet<NetId>()
    val nets = m.draw.wireNets(p, m.sheet)
    // One voltage per net, on its longest wire.
    for (w in p.schematic.wires.filter { it.sheet == m.sheet }.sortedByDescending { abs(it.a.x - it.b.x) * 2 + abs(it.a.y - it.b.y) }) { val net = p.circuit.nets[nets[w.id]] ?: continue
        if (net.name == GROUND || !seen.add(net.id)) continue; val x = sig.voltage(net.name)?.re?.get(0) ?: continue; pen.text((w.a.x + w.b.x) / 2.0 + if (w.a.x == w.b.x) 0.4 else 0.0, (w.a.y + w.b.y) / 2.0 - if (w.a.x == w.b.x) 0.0 else 0.8, Units.format(x, "V"), Ink.READING, 1.0, if (w.a.x == w.b.x) -1 else 0) }
    for (y in p.schematic.symbols.filter { it.sheet == m.sheet && it.unit == 0 }) { val part = p.circuit.parts[y.part] ?: continue; val u = m.draw.unit(p, y) ?: continue; val i = sig.current(part.refDes)?.re?.get(0) ?: continue; val b = m.draw.box(p, y)
        if (u.pins.size == 2) if (b.h > b.w) pen.text(b.x0 - 0.4 - if (dialOf(m.lib.of(p.circuit, part), part) != null) SchematicDrawing.KNOB * 2 + 1 else 0.0, b.cy, Units.format(i, "A", 3), Ink.CURRENT, 0.95, 1) else pen.text(b.cx, b.y1 + 0.9, Units.format(i, "A", 3), Ink.CURRENT, 0.95) }
}

internal fun DrawScope.dots(v: Viewport, c: Palette) {
    val step = listOf(1, 2, 5, 10, 20, 50).firstOrNull { it * v.scale >= 13.dp.toPx() } ?: return
    val b = v.box; val x0 = floor(b.x0 / step).toInt(); val x1 = ceil(b.x1 / step).toInt(); val y0 = floor(b.y0 / step).toInt(); val y1 = ceil(b.y1 / step).toInt(); if ((x1 - x0).toLong() * (y1 - y0) > 20_000) return
    val a = ArrayList<Offset>((x1 - x0 + 1) * (y1 - y0 + 1)); for (x in x0..x1) for (y in y0..y1) a += Offset(v.px(x * step.toDouble()), v.py(y * step.toDouble()))
    drawPoints(a, PointMode.Points, c.grid, 2.dp.toPx(), StrokeCap.Round)
}
