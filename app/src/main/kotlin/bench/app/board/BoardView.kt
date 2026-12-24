package bench.app.board

import android.view.SurfaceView
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.*
import bench.app.design.*
import bench.app.editor.*
import bench.board.*
import bench.model.*
import bench.schematic.*
import kotlin.math.*

private val LOUPE = 168.dp

/** The 3D bench. [inset] is what panels cover, in pixels. */
@Composable fun BoardView(b: BoardModel, inset: Rect, onMenu: (IntOffset, Thing?) -> Unit, modifier: Modifier = Modifier, onStage: (Stage?) -> Unit = {}) {
    val c = Bench.c; val haptics = Bench.haptics; val spec = Bench.motion.settle<Float>(); var stage by remember { mutableStateOf<Stage?>(null) }; var broken by remember { mutableStateOf(false) }; var size by remember { mutableStateOf(IntSize.Zero) }; var tip by remember { mutableStateOf<Offset?>(null) }; var finger by remember { mutableStateOf<Offset?>(null) }; val menu by rememberUpdatedState(onMenu)
    val shown = remember(b.project, b.held, b.step, b.m.selection, b.wire, b.tool, b.live.looks, c) { b.shown(c.mat.toArgb() and 0xFFFFFF, c.select.toArgb() and 0xFFFFFF, c.danger.toArgb() and 0xFFFFFF) }
    LaunchedEffect(stage, shown) { stage?.show(shown) }; LaunchedEffect(stage, c.dark) { stage?.dark = c.dark }; LaunchedEffect(stage) { val s = stage ?: return@LaunchedEffect; snapshotFlow { b.orbit }.collect { s.orbit = it } }
    LaunchedEffect(b.guiding, b.project) { b.guide() }
    // The simulator rests while the app is in the background, and goes on from the same voltages afterwards.
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle; LaunchedEffect(b.live.on) { if (b.live.on) life.repeatOnLifecycle(Lifecycle.State.STARTED) { b.live.run { withFrameNanos { } } } }
    val moving = !Bench.motion.reduced && (b.live.broken.isNotEmpty() || b.live.running && b.live.showFlow); val clock = remember { mutableFloatStateOf(0f) }; LaunchedEffect(moving) { if (moving) { val t0 = withFrameNanos { it }; while (true) withFrameNanos { clock.floatValue = (it - t0) / 1e9f } } }
    var fitted by remember { mutableStateOf(false) }
    suspend fun go(to: Orbit) { val from = b.orbit; if (!fitted) { b.orbit = to; fitted = true } else animate(0f, 1f, animationSpec = spec) { t, _ -> b.orbit = from.toward(to, t).copy(w = b.orbit.w, h = b.orbit.h) } }
    fun whole(o: Orbit): Orbit { val (lo, hi) = b.extent; return o.fit(lo, hi, inset.left / o.w, inset.top / o.h, inset.right / o.w, inset.bottom / o.h) }
    LaunchedEffect(size) { if (size != IntSize.Zero) b.orbit = b.orbit.copy(w = size.width.toFloat(), h = size.height.toFloat()) }
    LaunchedEffect(b.fitRequest, size != IntSize.Zero) { if (size != IntSize.Zero) go(whole(b.orbit.copy(w = size.width.toFloat(), h = size.height.toFloat()))) }
    LaunchedEffect(b.view) { b.view?.let { (_, yaw, pitch) -> if (size != IntSize.Zero) go(whole(b.orbit.copy(yaw = yaw, pitch = pitch))); b.view = null } }

    Box(modifier.fillMaxSize().onSizeChanged { size = it }) {
        if (!broken) AndroidView({ context -> SurfaceView(context).also { v -> try { stage = Stage(v); onStage(stage) } catch (e: LinkageError) { broken = true } catch (e: RuntimeException) { broken = true } } }, Modifier.fillMaxSize(), onRelease = { stage?.close(); stage = null; onStage(null) })
        else Txt("The 3D view needs OpenGL ES 3, which could not be started here. The schematic and its simulation work without it.", Bench.t.body, c.ink2, Modifier.align(Alignment.Center).widthIn(max = 380.dp).padding(24.dp))
        val label = b.project.breadboard.let { "Breadboard, ${it.parts.size} parts and ${it.jumpers.size} wires" }
        Canvas(Modifier.fillMaxSize().semantics { contentDescription = label }.pointerInput(b) { val slop = viewConfiguration.touchSlop; var lastPen = -10_000L
            awaitPointerEventScope { while (true) { val e = awaitPointerEvent(); val first = e.changes.first()
                if (e.type == PointerEventType.Scroll) { b.orbit = b.orbit.zoomed(1.12f.pow(-first.scrollDelta.y), first.position.x, first.position.y); first.consume(); continue }
                if (!first.pressed && first.type != PointerType.Touch) { tip = if (e.type == PointerEventType.Exit) null else first.position; if (first.type == PointerType.Stylus) lastPen = first.uptimeMillis; if (b.tool is BoardTool.Place) tip?.let { b.held = ghost(b, it) }; continue }
                if (!first.changedToDown()) continue
                // A palm lands while the pen is near or just after.
                val pen = first.type == PointerType.Stylus || first.type == PointerType.Eraser; if (!pen && first.type == PointerType.Touch && first.uptimeMillis - lastPen < 400) { while (currentEvent.changes.any { it.pressed }) awaitPointerEvent(); continue }
                touch(b, first, slop, haptics, { finger = if (first.type == PointerType.Touch) it else null }, { o, t -> menu(o, t) }); finger = null; if (pen) lastPen = currentEvent.changes.firstOrNull()?.uptimeMillis ?: lastPen; if (first.type == PointerType.Touch) tip = null } } }) {
            val o = b.orbit; fun dot(p: V3, r: Float, col: Color, ring: Boolean = false) { val s = o.screen(p) ?: return; val k = (o.scale(s.z) * r).coerceAtLeast(2.dp.toPx()); if (ring) drawCircle(col, k + 5.dp.toPx(), Offset(s.x, s.y), style = Stroke(2.dp.toPx())) else drawCircle(col, k, Offset(s.x, s.y)) }
            // Everything on the same metal as the tapped hole.
            if (b.held == null) b.joined.forEach { h -> b.placer.end(h)?.let { dot(it, 0.55f, c.accent) } }
            // Dots on the wires in the direction of the current, faster for more of it. A picture to help understanding, not a measurement.
            if (b.live.running && b.live.showFlow) { val now = clock.floatValue; val on = b.live.flow; b.project.breadboard.jumpers.forEachIndexed { k, j -> val i = on.getOrNull(k) ?: return@forEachIndexed; if (abs(i) < 1e-7f) return@forEachIndexed; val path = b.path(j) ?: return@forEachIndexed
                val v = sign(i) * (3f + 9f * ((log10(abs(i)) + 7) / 7).coerceIn(0f, 1f)); val long = path.zipWithNext { p, q -> (q - p).length }; val l = long.sum(); val gap = 9f; var d = ((now * v) % gap + gap) % gap
                while (d < l) { var rest = d; var s = 0; while (s < long.size - 1 && rest > long[s]) rest -= long[s++]; dot(path[s] + (path[s + 1] - path[s]) * (rest / long[s].coerceAtLeast(1e-3f)).coerceIn(0f, 1f), 0.8f, c.warn); d += gap } } }
            // Smoke over what burned out.
            for (id in b.live.broken.keys) { val p = b.project.breadboard.parts.firstOrNull { it.part == id } ?: continue; val at = b.placer.where(p); val now = clock.floatValue; for (k in 0..6) { val u = ((now * 0.28f + k / 7f) % 1f); val s = o.screen(V3(at.x * PITCH + sin(u * 5 + k) * 2.5f, TOP + 5f + u * 32f, at.z * PITCH + cos(u * 4 + k * 2) * 1.5f)) ?: continue; drawCircle(Color(0xFF77797C).copy(alpha = 0.42f * (1 - u) * min(1f, u * 6 + 0.25f)), o.scale(s.z) * (2.2f + u * 6f), Offset(s.x, s.y)) } }
            (b.from ?: b.hole)?.let { h -> b.placer.end(h)?.let { dot(it, 0.7f, c.select, true) } }
            if (b.tool == BoardTool.Wire) tip?.let { t -> hole(b, t)?.let { h -> b.placer.end(h)?.let { dot(it, 0.7f, c.select, true) } } }
            b.jumper?.takeIf { b.held == null }?.let { j -> for (h in listOf(j.a, j.b)) b.placer.end(h)?.let { dot(it, 0.7f, c.select, true) } }
            b.parts.singleOrNull()?.takeIf { b.held == null }?.let { p -> if (b.project.circuit.parts[p.part]?.let(b.placer::shape)?.legs is Bent) for (h in p.leads.values) b.placer.end(h)?.let { dot(it, 0.7f, c.select, true) } } }
        // The finger hides exactly what matters, so the spot under it is shown enlarged in the corner it is not in.
        val f = finger; val h = b.held; val dens = androidx.compose.ui.platform.LocalDensity.current; val px = with(dens) { LOUPE.roundToPx() }; val gap = with(dens) { 12.dp.roundToPx() }; val on = f != null && h != null && b.tool !is BoardTool.Shift
        val left = f != null && f.x > size.width / 2f; val at = IntOffset(if (left) inset.left.toInt() + gap else size.width - inset.right.toInt() - gap - px, inset.top.toInt() + gap)
        SideEffect { stage?.let { it.loupeSize = px; it.loupeAt = at.x to at.y; it.zoomOn = if (on) h!!.at else null } }
        if (on && stage != null) Box(Modifier.offset { at }.size(LOUPE).border(2.dp, if (h!!.why == null) c.surface else c.danger)) { Canvas(Modifier.fillMaxSize()) { drawCircle(if (h.why == null) c.select else c.danger, 7.dp.toPx(), style = Stroke(1.5.dp.toPx())) } }
    }
}

/** The free hole or terminal a finger means. Terminals of parts on the table stand at their own heights, so they are looked for on the screen. */
private fun Density.hole(b: BoardModel, o: Offset, except: String? = null): Hole? { val near = b.placer.posts().mapNotNull { (h, p) -> b.orbit.screen(p)?.let { h to hypot(it.x - o.x, it.y - o.y) } }.minByOrNull { it.second }; if (near != null && near.second < 24.dp.toPx()) return near.first
    val p = b.orbit.ray(o.x, o.y).plane(TOP) ?: return null; return b.placer.open(p.x / PITCH, p.z / PITCH, 1.1f, except) }
private fun ghost(b: BoardModel, o: Offset): Held? { val t = b.tool as? BoardTool.Place ?: return null; val p = b.orbit.ray(o.x, o.y).plane(TOP) ?: return null; return b.fresh(t, p.x / PITCH, p.z / PITCH) }

private enum class Grab { WAIT, TURN, PAN, CARRY, WIRE, DONE }

private suspend fun AwaitPointerEventScope.touch(b: BoardModel, down: PointerInputChange, slop: Float, haptics: Haptics, finger: (Offset?) -> Unit, menu: (IntOffset, Thing?) -> Unit) {
    val m = b.m; val start = down.position; val t0 = down.uptimeMillis; var mode = Grab.WAIT; var fingers = 1; var last = start; var moved = 0f; var seen: Any? = null; val secondary = currentEvent.buttons.isSecondaryPressed
    fun ray(o: Offset) = b.orbit.ray(o.x, o.y)
    fun mm(px: Float) = px / b.orbit.scale(b.orbit.far)
    val thing = b.picker.thing(ray(start), mm(12.dp.toPx()))
    fun near(h: Hole, r: Dp = 26.dp) = b.placer.end(h)?.let(b.orbit::screen)?.let { hypot(it.x - start.x, it.y - start.y) < r.toPx() } == true
    // Ends of what is selected can be pulled to another hole.
    val end: Pair<Boolean, Jumper>? = b.jumper?.takeIf { b.tool == BoardTool.Hand }?.let { j -> if (near(j.a)) true to j else if (near(j.b)) false to j else null }
    val lead: Pair<PartId, String>? = b.parts.singleOrNull()?.takeIf { b.tool == BoardTool.Hand && b.project.circuit.parts[it.part]?.let(b.placer::shape)?.legs is Bent }?.let { p -> p.leads.entries.firstOrNull { near(it.value, 18.dp) }?.let { p.part to it.key } }
    val part = (thing as? Thing.OfPart)?.id?.let { id -> b.project.breadboard.parts.firstOrNull { it.part == id } }; val level = if (part?.leads?.values?.firstOrNull()?.board?.startsWith(ON_TABLE) == true) 0f else TOP; val centre = part?.let(b.placer::where); val touched = ray(start).plane(level); val origin = if (b.tool == BoardTool.Wire) b.from ?: hole(b, start) else null
    /** What is in the hand when the finger is at [o]. */
    fun hold(o: Offset): Held? { val p = ray(o).plane(level) ?: return b.held; val t = b.tool
        val h = when { t is BoardTool.Place -> ghost(b, o); t is BoardTool.Shift -> { val d = p - (touched ?: return null); b.shift(t.board, (d.x / PITCH).roundToInt(), (d.z / PITCH).roundToInt()) }
            origin != null -> b.lay(origin, hole(b, o), p); end != null -> { val (first, j) = end; b.lay(if (first) j.b else j.a, hole(b, o, j.id), p, j, first) }
            lead != null -> b.bend(lead.first, lead.second, hole(b, o, lead.first.v), p) ?: b.held
            centre != null && touched != null -> { val x = centre.x + (p.x - touched.x) / PITCH; val z = centre.z + (p.z - touched.z) / PITCH; b.carry(part.part, x, z) }; else -> null }
        // One tick for every hole passed, as if it clicked in.
        val now = h?.ghosts?.firstOrNull()?.pieces?.firstOrNull()?.let { it.at to it.key }; if (now != null && now != seen && h.why == null) haptics.tick(); seen = now; return h }
    if (b.tool is BoardTool.Place) { b.held = hold(start); finger(start) }
    while (true) {
        val left = 420 - (currentEvent.changes.firstOrNull()?.uptimeMillis?.minus(t0) ?: 0)
        val e = if (mode == Grab.WAIT && fingers == 1 && !secondary && b.tool !is BoardTool.Place) withTimeoutOrNull(left.coerceAtLeast(1)) { awaitPointerEvent() } else awaitPointerEvent()
        if (e == null) { haptics.hold(); mode = Grab.DONE; menu(IntOffset(start.x.roundToInt(), start.y.roundToInt()), thing); continue }
        val on = e.changes.filter { it.pressed && !(down.type == PointerType.Stylus && it.type == PointerType.Touch) }; e.changes.forEach { it.consume() }
        if (on.size > fingers) { fingers = on.size; if (mode != Grab.DONE) { b.held = null; finger(null); mode = Grab.PAN }; last = Offset.Unspecified }
        if (on.isEmpty()) break
        if (on.size >= 2) { if (mode == Grab.PAN) { val at = e.calculateCentroid(); val d = e.calculatePan(); val z = e.calculateZoom(); val r = e.calculateRotation(); moved += d.getDistance() + abs(z - 1) * 200 + abs(r); if (at != Offset.Unspecified) { var q = b.orbit.dragged(at.x - d.x, at.y - d.y, at.x, at.y).zoomed(z, at.x, at.y); if (abs(r) > 0.05f) { val c = q.ray(at.x, at.y).plane(q.at.y); q = q.copy(yaw = q.yaw + r * PI.toFloat() / 180); if (c != null) q.screen(c)?.let { s -> q = q.dragged(s.x, s.y, at.x, at.y) } }; b.orbit = q } }; last = Offset.Unspecified; continue }
        val o = on[0].position
        if (mode == Grab.WAIT && (o - start).getDistance() > slop) { mode = when { secondary -> Grab.PAN; b.tool == BoardTool.Wire -> if (origin != null) Grab.WIRE else Grab.TURN; b.tool != BoardTool.Hand || end != null || lead != null || part != null -> Grab.CARRY; else -> Grab.TURN }
            if (mode == Grab.CARRY && part != null && lead == null && end == null && b.tool == BoardTool.Hand && b.parts.none { it.part == part.part }) b.select(thing) }
        when (mode) { Grab.CARRY, Grab.WIRE -> { b.held = hold(o); finger(o) }
            Grab.TURN -> if (last != Offset.Unspecified) b.orbit = b.orbit.turned((o.x - last.x) / 260.dp.toPx(), (o.y - last.y) / 260.dp.toPx())
            Grab.PAN -> if (last != Offset.Unspecified) b.orbit = b.orbit.dragged(last.x, last.y, o.x, o.y); else -> {} }
        if (b.tool is BoardTool.Place) { b.held = hold(o); finger(o) }
        last = o
    }
    finger(null); val quick = currentEvent.changes.first().uptimeMillis - t0 < 300
    if (mode == Grab.PAN) { if (fingers >= 2 && quick && moved < slop * 1.5f) { haptics.done(); if (fingers == 2) m.undo() else m.redo() }; return }
    if (mode == Grab.DONE || mode == Grab.TURN) return
    if (b.tool is BoardTool.Place) { val t = b.tool as BoardTool.Place; val id = t.part; if (b.drop()) { haptics.done(); if (id != null) { b.choose(BoardTool.Hand); b.select(Thing.OfPart(id)) } } else haptics.no(); return }
    if (mode == Grab.CARRY || mode == Grab.WIRE) { b.from = null; if (b.drop()) { haptics.done(); if (b.tool is BoardTool.Shift) b.choose(BoardTool.Hand) } else haptics.no(); return }
    // A tap.
    if (secondary) { menu(IntOffset(start.x.roundToInt(), start.y.roundToInt()), thing); return }
    when (b.tool) {
        BoardTool.Wire -> { val h = hole(b, start); val a = b.from; when { h == null -> { m.message = "Tap a free hole, or the terminal of a part on the table"; haptics.no() }; a == null -> { b.from = h; haptics.tick() }; else -> { b.held = b.lay(a, h, V3(0f, TOP, 0f)); b.from = null; if (b.drop()) haptics.done() else haptics.no() } } }
        BoardTool.Hand -> { val id = (thing as? Thing.OfPart)?.id; val lever = id?.let(m::lever); if (lever != null) { m.flip(id, lever); haptics.done() } else haptics.tick()
            b.select(thing); if (thing is Thing.OfBoard) b.hole = ray(start).plane(TOP)?.let { p -> val q = bench.board.Bench(b.project.breadboard); val c = Cell((p.x / PITCH).roundToInt(), (p.z / PITCH).roundToInt()); q.hole(c) } }
        else -> b.choose(BoardTool.Hand) }
}
