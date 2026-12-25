package bench.app.pcb

import android.graphics.Paint
import android.graphics.Path
import android.graphics.Picture
import android.graphics.Typeface
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.*
import bench.app.*
import bench.app.design.*
import bench.app.editor.*
import bench.model.*
import bench.pcb.*
import bench.pcb.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.*

/** Colours of the copper layers, far enough apart for colour-blind eyes as well. */
val Layer.tint get() = when (this) { Layer.FRONT -> Color(0xFFE2603F); Layer.IN1 -> Color(0xFFD9B23C); Layer.IN2 -> Color(0xFF9A7BE0); Layer.BACK -> Color(0xFF3F8FE0) }
/** The board is dark in both themes, because copper colours must look the same in both. */
private val GROUNDWORK = Color(0xFF14231F); private val RIM = Color(0xFFE6D27A); private val PLATED = Color(0xFFD5B87C); private val INKED = Color(0xFFE9EDE8)

/** One unit of the pictures is a micrometre. */
private fun f(v: Long) = v / 1000f
private fun Path.ring(p: List<Nm>) { if (p.isEmpty()) return; moveTo(f(p[0].x), f(p[0].y)); for (i in 1 until p.size) lineTo(f(p[i].x), f(p[i].y)); close() }
private fun paint(c: Color) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c.toArgb(); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
private fun android.graphics.Canvas.blob(b: Blob, p: Paint) { val c = b.core; when (c.size) { 1 -> { p.style = Paint.Style.FILL; drawCircle(f(c[0].x), f(c[0].y), f(b.r), p) }; 2 -> { p.style = Paint.Style.STROKE; p.strokeWidth = f(b.r * 2); drawLine(f(c[0].x), f(c[0].y), f(c[1].x), f(c[1].y), p) }
    else -> { p.style = if (b.r > 0) Paint.Style.FILL_AND_STROKE else Paint.Style.FILL; p.strokeWidth = f(b.r * 2); drawPath(Path().apply { ring(c) }, p) } } }
private fun record(f: (android.graphics.Canvas) -> Unit) = Picture().apply { f(beginRecording(1, 1)); endRecording() }
private fun android.graphics.Canvas.areas(a: List<Piece2>, p: Paint) { p.style = Paint.Style.FILL; for (x in a) drawPath(Path().apply { fillType = Path.FillType.EVEN_ODD; x.rings.forEach { ring(it) } }, p) }

/** Draws the board from above. [skip] leaves out parts that are in the hand. [detail] adds the numbers and nets of pads. */
private fun board(v: BoardView, fills: List<Fill>, top: Layer, hidden: Set<Layer>, names: Boolean, detail: Boolean, skip: Set<PartId>, face: Typeface?) = record { c ->
    // Until the edge is drawn, a plain ground under the parts keeps the white printing readable.
    if (v.outline == null) v.placed.filter { it.part.id !in skip }.map { it.yard.box }.reduceOrNull(bench.pcb.Box::plus)?.grow(mm(3.0))?.let { b -> c.drawRoundRect(f(b.l), f(b.t), f(b.r), f(b.b), 2000f, 2000f, paint(GROUNDWORK)) }
    v.outline?.let { o -> val p = Path().apply { ring(o) }; c.drawPath(p, paint(GROUNDWORK)); c.drawPath(p, paint(RIM).apply { style = Paint.Style.STROKE; strokeWidth = 150f }) }
    for (l in v.layers.sortedByDescending { (it == top).compareTo(false) * -100 + it.ordinal }) { if (l in hidden) continue; val mine = l == top; val solid = paint(l.tint.copy(alpha = if (mine) 1f else 0.55f)); val area = paint(l.tint.copy(alpha = if (mine) 0.42f else 0.2f))
        for (x in fills) if (x.layer == l) c.areas(x.pieces, area)
        for (k in v.copper) if (k.layers and l.bit != 0 && k.plated && (k.kind == Copper.Kind.TRACK || k.kind == Copper.Kind.PAD && !k.pad!!.through && k.placed!!.part.id !in skip)) c.blob(k.blob, solid) }
    val ring = paint(PLATED); val hole = paint(Color(0xFF070C0A)); for (k in v.copper) k.hole?.takeIf { k.placed?.part?.id !in skip }?.let { h -> if (k.plated) c.blob(k.blob, ring); c.blob(h, hole); if (!k.plated) c.drawCircle(f(h.middle().x), f(h.middle().y), f(h.r), paint(RIM).apply { style = Paint.Style.STROKE; strokeWidth = 120f }) }
    if (names) for (low in listOf(true, false)) { val p = paint(INKED.copy(alpha = if (low == (top == Layer.BACK)) 0.85f else 0.3f)).apply { style = Paint.Style.STROKE }
        if (skip.isEmpty()) for (s in v.silk(low)) { p.strokeWidth = f(s.width); c.drawLine(f(s.a.x), f(s.a.y), f(s.b.x), f(s.b.y), p) } else for (q in v.placed) if (q.at.bottom == low && q.part.id !in skip) { p.strokeWidth = 150f; c.drawPath(Path().apply { ring(q.on(q.fp.body)) }, p) } }
    if (detail) { val p = paint(Color.Black).apply { typeface = face; textAlign = Paint.Align.CENTER; isSubpixelText = true; isLinearText = true }
        for (k in v.pads) if (k.plated && k.placed!!.part.id !in skip) { val m = k.blob.middle(); val w = f(min(k.blob.box.w, k.blob.box.h)); p.color = (if (k.pad!!.through) Color.White else Color.Black).toArgb(); p.textSize = w * if (k.pad!!.through) 0.42f else 0.62f; c.drawText(k.pad!!.number, f(m.x), f(m.y) + p.textSize * 0.36f, p) } } }

/** Parts that follow the finger. */
private fun held(v: BoardView, ids: Set<PartId>, top: Layer, face: Typeface?) = record { c -> for (q in v.placed) if (q.part.id in ids) { val m = q.yard.middle(); c.drawPath(Path().apply { ring(q.yard.core) }, paint(GROUNDWORK.copy(alpha = 0.86f)))
    for (k in v.pads) if (k.placed === q) { if (k.plated) c.blob(k.blob, paint(if (k.pad!!.through) PLATED else k.placed!!.side(k.pad!!).tint)); k.hole?.let { c.blob(it, paint(Color(0xFF070C0A))) } }
    c.drawPath(Path().apply { ring(q.on(q.fp.body)) }, paint(INKED).apply { style = Paint.Style.STROKE; strokeWidth = 150f }); c.drawText(q.part.refDes, f(m.x), f(m.y) + 500f, paint(INKED).apply { typeface = face; textAlign = Paint.Align.CENTER; textSize = 1400f }) } }

/** The circuit board, drawn flat. One unit of [v] is a millimetre. */
@Composable fun PcbCanvas(p: PcbModel, v: Viewport, onMenu: (IntOffset, Hit?, Nm) -> Unit, modifier: Modifier = Modifier) {
    val c = Bench.c; val context = LocalContext.current; val face = remember { Export.face(context) }; val density = LocalDensity.current.density; val haptics = Bench.haptics; val spec = Bench.motion.settle<Float>(); val words = rememberTextMeasurer(); val type = Bench.t.smallStrong; val menu by rememberUpdatedState(onMenu)
    var tip by remember { mutableStateOf<Offset?>(null) }; var frame by remember { mutableStateOf<Rect?>(null) }; var bend by remember { mutableStateOf<Pair<Nm, Nm>?>(null) }; var fitted by remember { mutableStateOf(false) }
    fun nm(o: Offset) = Nm(mm(v.x(o.x)), mm(v.y(o.y)))
        fun px(n: Nm) = Offset(v.px(n.x.mm()), v.py(n.y.mm()))
        fun reach(dp: Float = 14f) = mm((dp * density / v.scale).toDouble().coerceIn(0.1, 4.0))
    LaunchedEffect(p.layout, p.project.circuit) { p.look() }
    LaunchedEffect(p.fitRequest, p.m.fitRequest, v.size != IntSize.Zero) { if (v.size != IntSize.Zero) { val q = p.quick; val b = (q.outline?.let { o -> bench.pcb.Box(o.minOf { it.x }, o.minOf { it.y }, o.maxOf { it.x }, o.maxOf { it.y }) }.let { o -> (q.placed.map { it.yard.box } + listOfNotNull(o)).reduceOrNull(bench.pcb.Box::plus) }) ?: bench.pcb.Box(mm(-30.0), mm(-20.0), mm(30.0), mm(20.0))
        v.show(bench.schematic.Box(b.l.mm() - 2, b.t.mm() - 2, b.r.mm() + 2, b.b.mm() + 2), if (fitted) spec else snap(), 22f * density); fitted = true } }
    LaunchedEffect(p.lookAt) { p.lookAt?.let { n -> v.show(bench.schematic.Box(n.x.mm() - 9, n.y.mm() - 7, n.x.mm() + 9, n.y.mm() + 7), spec, 22f * density); p.lookAt = null } }

    val q = p.quick; val full = p.full; val fills = full?.fills?.takeIf { f -> f.all { x -> p.layout.pours.any { it.id == x.id } } }.orEmpty(); val moving = p.lift != null; val go = if (moving) p.parts.filter { !it.locked }.mapTo(HashSet()) { it.part } else emptySet<PartId>(); val detail = v.scale > 11f * density
    val drawn = remember(q, fills, p.layer, p.hidden, p.names, detail, go) { board(q, fills, p.layer, p.hidden, p.names, detail, go, face) }
    val lifted = remember(q, go) { if (go.isEmpty()) null else held(q, go, p.layer, face) }
    val placing = (p.tool as? PcbTool.Place)?.let { t -> remember(t, p.turned, q) { val part = p.project.circuit.parts[t.part]; val d = part?.let { p.m.lib.of(p.project.circuit, it) }; val fp = d?.let { Footprints.of(it, part) }; if (fp == null) null else { val one = p.project.copy(pcb = PcbLayout(copperLayers = p.layout.copperLayers, parts = listOf(PcbPart(t.part, Nm(0, 0), p.turned * 1000)))); BoardView(one, p.m.lib) } } }
    val ghost = remember(placing) { placing?.let { held(it, setOf(it.placed[0].part.id), p.layer, face) } }
    val glow = remember(q, p.ids, p.picked, p.net, fills) { record { n -> val a = paint(c.select.copy(alpha = 0.5f)); val b = paint(c.select)
        p.net?.let { id -> fills.filter { it.net == id }.forEach { n.areas(it.pieces, paint(c.select.copy(alpha = 0.18f))) }; for (k in q.copper) if (k.net == id && k.kind != Copper.Kind.HOLE) { n.blob(k.blob, a); k.hole?.let { n.blob(it, paint(Color(0xFF070C0A))) } } }
        for (k in q.copper) if (k.id in p.picked) n.blob(k.blob, b); val line = paint(c.select).apply { style = Paint.Style.STROKE; strokeWidth = 220f }
        for (s in q.placed) if (s.part.id in p.ids) { n.drawPath(Path().apply { ring(s.yard.core) }, paint(c.select.copy(alpha = 0.16f))); n.drawPath(Path().apply { ring(s.yard.core) }, line) }
        for (t in q.layout.pours) if (t.id in p.picked) n.drawPath(Path().apply { ring(t.outline) }, line); for (t in q.layout.texts) if (t.id in p.picked) for (s in write(t.text, t.at, t.size, t.rotMilliDeg, t.bottom)) { line.strokeWidth = f(s.width) * 1.4f; n.drawLine(f(s.a.x), f(s.a.y), f(s.b.x), f(s.b.y), line) } } }

    val say = "Circuit board, ${q.placed.size} parts, ${p.layout.tracks.size} tracks, ${(full ?: q).guides.size} connections missing"
    Canvas(modifier.fillMaxSize().onSizeChanged { v.size = it }.semantics { contentDescription = say }.pointerInput(p, v) { val slop = viewConfiguration.touchSlop; var lastPen = -10_000L
        awaitPointerEventScope { while (true) { val e = awaitPointerEvent(); val first = e.changes.first()
            if (e.type == PointerEventType.Scroll) { v.zoom(1.12f.pow(-first.scrollDelta.y), first.position); first.consume(); continue }
            if (!first.pressed && first.type != PointerType.Touch) { tip = if (e.type == PointerEventType.Exit) null else first.position; if (first.type == PointerType.Stylus) lastPen = first.uptimeMillis; continue }
            if (!first.changedToDown()) continue; val pen = first.type == PointerType.Stylus || first.type == PointerType.Eraser
            if (!pen && first.type == PointerType.Touch && first.uptimeMillis - lastPen < 400) { while (currentEvent.changes.any { it.pressed }) awaitPointerEvent(); continue }
            gesture(p, v, first, pen, slop, haptics, ::nm, { reach(if (pen) 7f else 14f) }, { tip = it }, { frame = it }, { bend = it }) { o, h, n -> menu(o, h, n) }
            if (pen) lastPen = currentEvent.changes.firstOrNull()?.uptimeMillis ?: lastPen; if (first.type == PointerType.Touch && p.path.isEmpty() && p.tool !is PcbTool.Place) tip = null } } }) {
        drawRect(c.mat); dots(v, c); val u = v.scale / 1000f
        drawIntoCanvas { cv -> val n = cv.nativeCanvas; fun play(pic: Picture?, at: Nm = Nm(0, 0)) { if (pic == null) return; n.save(); n.translate(v.ox + (at.x.mm() * v.scale).toFloat(), v.oy + (at.y.mm() * v.scale).toFloat()); n.scale(u, u); pic.draw(n); n.restore() }
            play(drawn); if (!moving) play(glow); p.lift?.let { play(lifted, it) }; val at = tip ?: if (ghost != null) Offset(size.width / 2, size.height / 2) else null; if (ghost != null && at != null) play(ghost, nm(at).onGrid()) }
        // What is still missing, as thin straight lines.
        val thin = 1.2.dp.toPx(); fun guide(a: Nm, b: Nm, on: Boolean) = drawLine(if (on) c.select else Color(0xFF8FA79C), px(a), px(b), if (on) thin * 2 else thin)
        if (!moving) for (g in (full ?: q).guides) guide(g.a, g.b, g.net == p.net)
        // Things without a part move as plain shapes. Lines show where the pads in the hand belong.
        p.lift?.let { d -> for (k in q.pads) if (k.placed!!.part.id in go && k.net != null) { val m = k.blob.middle() + d; q.pads.filter { it.net == k.net && it.placed!!.part.id !in go }.minByOrNull { it.blob.middle().far(m) }?.let { guide(m, it.blob.middle(), false) } }
            for (k in q.copper) if (k.id in p.picked && k.kind != Copper.Kind.TRACK) drawCircle(c.select, (k.blob.r.mm() * v.scale).toFloat(), px(k.blob.middle() + d)); for (t in q.layout.texts) if (t.id in p.picked) { val w = (wide(t.text, t.size).mm() * v.scale).toFloat(); drawRect(c.select, px(t.at + d) - Offset(w / 2, 6.dp.toPx()), Size(w, 12.dp.toPx()), style = Stroke(thin)) } }
        placing?.let { w -> tip?.let { t -> val d = nm(t).onGrid(); for (k in w.pads) if (k.net != null) { val m = k.blob.middle() + d; q.pads.filter { it.net == k.net }.minByOrNull { it.blob.middle().far(m) }?.let { guide(m, it.blob.middle(), false) } } } }
        // The track in the hand, with the room it must keep to other copper.
        if (p.tool == PcbTool.Track && p.path.isNotEmpty()) { val a = tip?.let { p.aim(nm(it), reach()) }; val w = (p.width.mm() * v.scale).toFloat().coerceAtLeast(2f); val g = (p.layout.rule.gap.mm() * v.scale).toFloat(); fun line(l: List<Nm>, col: Color, width: Float) { for (i in 1 until l.size) drawLine(col, px(l[i - 1]), px(l[i]), width, StrokeCap.Round) }
            val two = a?.twin; if (two == null) p.laid().forEach { line(it, p.layer.tint, w) }; a?.let { it.moved.forEach { t -> val tw = (t.width.mm() * v.scale).toFloat(); line(t.points, c.surface, tw + 4.dp.toPx()); line(t.points, c.select, tw) }; for (l in two?.let { t -> listOf(t.a, t.b) } ?: listOf(it.points)) { line(l, (if (it.why == null) p.layer.tint else c.danger).copy(alpha = 0.18f), w + 2 * g); line(l, if (it.why == null) p.layer.tint else c.danger, w) }; if (it.copper != null) drawCircle(c.select, 10.dp.toPx(), px(it.points.last()), style = Stroke(2.dp.toPx())); it.why?.let { s -> plate(words, type, s, px(a.points.last()), c.danger, c.surface, 34.dp) } }; drawCircle(c.select, 4.dp.toPx(), px(p.path.last())) }
        else if (p.tool == PcbTool.Track) tip?.let { t -> val g = q.grip(nm(t), reach(), p.layer); if (g.copper != null) drawCircle(c.select, 10.dp.toPx(), px(g.at), style = Stroke(2.dp.toPx())) }
        if (p.tool == PcbTool.Edge) { val l = p.path + (tip?.let { t -> p.path.lastOrNull()?.let { BoardEdit.bend(it, nm(t).onGrid(), p.slant).drop(1) } } ?: emptyList()); for (i in 1 until l.size) drawLine(RIM, px(l[i - 1]), px(l[i]), 2.dp.toPx(), StrokeCap.Round); p.path.firstOrNull()?.let { drawCircle(c.select, 9.dp.toPx(), px(it), style = Stroke(2.dp.toPx())) } }
        bend?.let { (a, b) -> p.layout.tracks.firstOrNull { it.id == p.picked.singleOrNull() }?.let { t -> val r = p.edit.bend(p.project, t.id, a, b).pcb.tracks.first { it.id == t.id }.points; for (i in 1 until r.size) drawLine(c.select, px(r[i - 1]), px(r[i]), (t.width.mm() * v.scale).toFloat().coerceAtLeast(2f), StrokeCap.Round) } }
        // Faults that hold back the files.
        if (p.fresh && !moving) for (x in p.open) x.at?.takeIf { x.kind != Fault.Kind.OPEN }?.let { drawCircle(c.danger, 11.dp.toPx(), px(it), style = Stroke(2.5.dp.toPx())) }
        frame?.let { r -> drawRect(c.select.copy(alpha = 0.12f), r.topLeft, r.size); drawRect(c.select, r.topLeft, r.size, style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))) }
        if (tip != null && p.tool == PcbTool.Hand && !moving) { val n = nm(tip!!); q.grid.at(bench.pcb.Box(n.x, n.y, n.x, n.y).grow(reach(4f))).filter { it.net != null && it.blob.gap(n) <= reach(4f) }.minByOrNull { it.blob.gap(n) }?.let { k -> plate(words, type, q.name(k.net) + if (k.kind == Copper.Kind.PAD) ", ${k.name}" else "", tip!!, c.select, c.surface, 24.dp) } } }
}

private enum class Mode { WAIT, PAN, MOVE, FRAME, TRACK, BEND, PLACE, FILL, DONE }

private suspend fun AwaitPointerEventScope.gesture(p: PcbModel, v: Viewport, down: PointerInputChange, pen: Boolean, slop: Float, h: Haptics, nm: (Offset) -> Nm, reach: () -> Long, tip: (Offset?) -> Unit, frame: (Rect?) -> Unit, bend: (Pair<Nm, Nm>?) -> Unit, menu: (IntOffset, Hit?, Nm) -> Unit) {
    var mode = Mode.WAIT; val start = down.position; val t0 = down.uptimeMillis; var fingers = 1; var moved = 0f; var last = start; val n0 = nm(start); val hit = p.quick.hit(n0, reach(), p.layer); val add = currentEvent.keyboardModifiers.let { it.isShiftPressed || it.isCtrlPressed }; val erase = down.type == PointerType.Eraser; val second = currentEvent.buttons.isSecondaryPressed; val middle = currentEvent.buttons.isTertiaryPressed
    val mine = hit != null && (hit is Hit.OfPart && hit.part in p.ids || hit.id in p.picked); val fixed = hit is Hit.OfPart && p.layout.parts.firstOrNull { it.part == hit.part }?.locked == true; var drew = false; fun away() { p.lift = null; frame(null); bend(null); if (drew) while (p.path.isNotEmpty()) p.back() }
    if (p.tool is PcbTool.Place || p.path.isNotEmpty()) tip(start)
    while (true) { val left = 420 - (currentEvent.changes.firstOrNull()?.uptimeMillis?.minus(t0) ?: 0); val e = if (mode == Mode.WAIT && fingers == 1 && !second && p.tool == PcbTool.Hand) withTimeoutOrNull(left.coerceAtLeast(1)) { awaitPointerEvent() } else awaitPointerEvent()
        if (e == null) { h.hold(); mode = Mode.DONE; menu(IntOffset(start.x.roundToInt(), start.y.roundToInt()), hit, n0); continue }
        val on = e.changes.filter { it.pressed && !(pen && it.type == PointerType.Touch) }; e.changes.forEach { it.consume() }; if (on.size > fingers) { fingers = on.size; if (mode != Mode.PAN && mode != Mode.DONE) { away(); mode = Mode.PAN; last = Offset.Unspecified } }; if (on.isEmpty()) break
        if (on.size >= 2 && mode == Mode.PAN) { moved += e.calculatePan().getDistance() + abs(e.calculateZoom() - 1) * 200; v.zoom(e.calculateZoom(), e.calculateCentroid()); val d = e.calculatePan(); v.ox += d.x; v.oy += d.y; last = Offset.Unspecified; continue }
        val o = on[0].position; if (mode == Mode.WAIT && (o - start).getDistance() > slop * if (pen) 0.6f else 1f) { val track = p.layout.tracks.firstOrNull { it.id == hit?.id }
            mode = when { middle || second || p.busy != null -> Mode.PAN; p.tool is PcbTool.Place -> Mode.PLACE; p.tool == PcbTool.Fill -> Mode.FILL; p.tool == PcbTool.Track -> if (p.path.isNotEmpty() || p.start(n0, reach()).also { drew = it }) Mode.TRACK else { p.m.message = null; Mode.PAN }; p.tool != PcbTool.Hand -> Mode.PAN
                hit == null || fixed && !mine -> if (p.m.adding || add || !fixed && down.type != PointerType.Touch && !pen) Mode.FRAME else Mode.PAN
                track != null -> Mode.BEND.also { if (!mine) p.pick(hit, false) }; else -> Mode.MOVE.also { if (!mine) p.pick(hit, add); h.tick() } } }
        when (mode) { Mode.PAN -> if (last != Offset.Unspecified) { v.ox += o.x - last.x; v.oy += o.y - last.y; moved += (o - last).getDistance() }
            Mode.MOVE -> { val d = (nm(o) - n0).onGrid(); if (d != p.lift) h.tick(); p.lift = d }
            Mode.FRAME, Mode.FILL -> frame(Rect(min(start.x, o.x), min(start.y, o.y), max(start.x, o.x), max(start.y, o.y)))
            Mode.BEND -> bend(n0 to nm(o).onGrid()); Mode.TRACK, Mode.PLACE -> tip(o); else -> {} }
        last = o }
    val end = if (last == Offset.Unspecified) start else last; val quick = currentEvent.changes.first().uptimeMillis - t0 < 300; val z = nm(end)
    when (mode) { Mode.PAN -> if (fingers >= 2 && quick && moved < slop * 1.5f) { h.done(); if (fingers == 2) p.m.undo() else p.m.redo() }
        Mode.MOVE -> p.lift?.let { d -> p.lift = null; p.move(d) }
        Mode.FRAME -> { val b = bench.pcb.Box(min(n0.x, z.x), min(n0.y, z.y), max(n0.x, z.x), max(n0.y, z.y)); val q = p.quick; p.pickAll(q.placed.filter { it.at.at in b }.mapTo(HashSet()) { it.part.id }, (q.copper.filter { it.kind == Copper.Kind.TRACK && it.blob.core.all { n -> n in b } || it.kind == Copper.Kind.VIA && it.blob.middle() in b }.map { it.id } + q.layout.holes.filter { it.at in b }.map { it.id } + q.layout.texts.filter { it.at in b }.map { it.id }).toSet(), p.m.adding || add); h.done() }
        Mode.FILL -> { p.fill(n0.onGrid(), z.onGrid()); p.choose(PcbTool.Hand); h.done() }
        Mode.BEND -> { val id = p.picked.singleOrNull(); if (id != null) p.change("Bend a track") { p.edit.bend(it, id, n0, z.onGrid()) }; h.done() }
        Mode.TRACK -> if (p.step(z, reach())) h.done() else h.no()
        Mode.PLACE -> { p.put(z); h.done() }
        Mode.WAIT -> if (p.busy != null) {} else if (second) menu(IntOffset(start.x.roundToInt(), start.y.roundToInt()), hit, n0) else if (erase && hit != null) { p.pick(hit, false); p.delete() } else when (p.tool) { PcbTool.Hand -> { p.pick(hit, add); if (hit != null) h.tick() }; PcbTool.Track -> if (if (p.path.isEmpty()) p.start(n0, reach()) else p.step(n0, reach())) h.tick() else h.no()
            PcbTool.Fill -> p.m.message = "Drag a frame for the copper area"; PcbTool.Edge -> { p.corner(n0, reach()); h.tick() }; PcbTool.Hole -> { p.hole(n0); h.done() }; is PcbTool.Text -> { p.text(n0); h.done() }; is PcbTool.Place -> { p.put(n0); h.done() } }
        Mode.DONE -> {} }
    p.lift = null; frame(null); bend(null); if (p.tool is PcbTool.Place && down.type == PointerType.Touch) tip(null)
}
