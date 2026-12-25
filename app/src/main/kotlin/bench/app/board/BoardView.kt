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
import androidx.compose.ui.text.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.*
import bench.app.*
import bench.app.design.*
import bench.app.editor.*
import bench.board.*
import bench.model.*
import bench.schematic.*
import kotlin.math.*

private val LOUPE = 168.dp

/** The 3D bench. [inset] is what panels cover, in pixels. */
@Composable fun BoardView(b: BoardModel, inset: Rect, onMenu: (IntOffset, Thing?) -> Unit, modifier: Modifier = Modifier, onStage: (Stage?) -> Unit = {}) {
    val text = rememberTextMeasurer(); val type = Bench.t.smallStrong; val c = Bench.c; val haptics = Bench.haptics; val spec = Bench.motion.settle<Float>(); var stage by remember { mutableStateOf<Stage?>(null) }; var broken by remember { mutableStateOf(false) }; var size by remember { mutableStateOf(IntSize.Zero) }; var tip by remember { mutableStateOf<Offset?>(null) }; var finger by remember { mutableStateOf<Offset?>(null) }; val menu by rememberUpdatedState(onMenu)
    val shown = remember(b.project, b.held, b.step, b.m.selection, b.wire, b.tool, b.live.looks, b.live.screens, b.room, c) { b.shown(b.room.table.toArgb() and 0xFFFFFF, c.select.toArgb() and 0xFFFFFF, c.danger.toArgb() and 0xFFFFFF) }
    LaunchedEffect(stage, shown) { stage?.show(shown) }; LaunchedEffect(stage, b.room) { stage?.place = b.room }; LaunchedEffect(stage) { val s = stage ?: return@LaunchedEffect; snapshotFlow { b.orbit }.collect { s.orbit = it } }
    // The current inside the wires, faster for more of it, and fainter where the metal is hidden in the board or a part. A picture to help understanding, not a measurement.
    LaunchedEffect(stage) { val s = stage ?: return@LaunchedEffect; val open = Beads(); val hidden = Beads(); snapshotFlow { Triple(b.live.beat, b.live.march.takeIf { b.live.running && b.live.look.flow }, b.live.look) }.collect { (_, w, look) -> if (w == null) s.flow(null, null) else { beads(w, look, open, hidden); s.flow(open, hidden) } } }
    LaunchedEffect(b.guiding, b.project) { b.guide() }
    // The simulator rests while the app is in the background, and goes on from the same voltages afterwards.
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle; LaunchedEffect(b.live.on) { if (b.live.on) life.repeatOnLifecycle(Lifecycle.State.STARTED) { b.live.run(calmly()) } }
    val turning by rememberTurning(b.m)
    val moving = !Bench.motion.reduced && b.live.broken.isNotEmpty(); val clock = remember { mutableFloatStateOf(0f) }; LaunchedEffect(moving) { if (moving) { val t0 = withFrameNanos { it }; while (true) withFrameNanos { clock.floatValue = (it - t0) / 1e9f } } }
    /* The last view that shows the whole bench. As long as nobody turned it, it follows the room that panels leave. */ var fitted by remember { mutableStateOf<Orbit?>(null) }
    suspend fun go(to: Orbit) { val from = b.orbit; if (fitted == null) b.orbit = to else { animate(0f, 1f, animationSpec = spec) { t, _ -> b.orbit = from.toward(to, t).copy(w = b.orbit.w, h = b.orbit.h) }; b.orbit = to.copy(w = b.orbit.w, h = b.orbit.h) }; fitted = b.orbit }
    fun whole(o: Orbit): Orbit { val (lo, hi) = b.extent; return o.fit(lo, hi, inset.left / o.w, inset.top / o.h, inset.right / o.w, inset.bottom / o.h) }
    LaunchedEffect(size, inset.left, inset.right) { if (size != IntSize.Zero) { val still = fitted?.copy(w = b.orbit.w, h = b.orbit.h) == b.orbit; val o = b.orbit.copy(w = size.width.toFloat(), h = size.height.toFloat()); b.orbit = if (still) whole(o) else o; if (still) fitted = b.orbit } }
    LaunchedEffect(b.fitRequest, size != IntSize.Zero) { if (size != IntSize.Zero) go(whole(b.orbit.copy(w = size.width.toFloat(), h = size.height.toFloat()))) }
    LaunchedEffect(b.view) { b.view?.let { (_, yaw, pitch) -> if (size != IntSize.Zero) go(whole(b.orbit.copy(yaw = yaw, pitch = pitch))); b.view = null } }

    Box(modifier.fillMaxSize().onSizeChanged { size = it }) {
        if (!broken) AndroidView({ context -> SurfaceView(context).also { v -> try { stage = Stage(v); onStage(stage) } catch (e: LinkageError) { broken = true } catch (e: RuntimeException) { broken = true } } }, Modifier.fillMaxSize(), onRelease = { stage?.close(); stage = null; onStage(null) })
        else Txt("The 3D view needs OpenGL ES 3, which could not be started here. The schematic and its simulation work without it.", Bench.t.body, c.ink2, Modifier.align(Alignment.Center).widthIn(max = 380.dp).padding(24.dp))
        val label = b.project.breadboard.let { "Breadboard, ${it.parts.size} parts and ${it.jumpers.size} wires" }
        Canvas(Modifier.fillMaxSize().semantics { contentDescription = label }.pointerInput(b) { val slop = viewConfiguration.touchSlop; var lastPen = -10_000L
            awaitPointerEventScope { while (true) { val e = awaitPointerEvent(); val first = e.changes.first()
                if (e.type == PointerEventType.Scroll) { b.orbit = b.orbit.zoomed(1.12f.pow(-first.scrollDelta.y), first.position.x, first.position.y); first.consume(); continue }
                if (!first.pressed && first.type != PointerType.Touch) { tip = if (e.type == PointerEventType.Exit) null else first.position; if (first.type == PointerType.Stylus) lastPen = first.uptimeMillis; val a = b.from; if (b.legs != null && a != null) b.held = tip?.let { t -> b.orbit.ray(t.x, t.y).plane(TOP)?.let { p -> b.stretch(a, hole(b, t), p) } }; continue }
                if (!first.changedToDown()) continue
                // A palm lands while the pen is near or just after.
                val pen = first.type == PointerType.Stylus || first.type == PointerType.Eraser; if (!pen && first.type == PointerType.Touch && first.uptimeMillis - lastPen < 400) { while (currentEvent.changes.any { it.pressed }) awaitPointerEvent(); continue }
                touch(b, first, slop, haptics, { finger = if (first.type == PointerType.Touch) it else null }, { o, t -> menu(o, t) }); finger = null; if (pen) lastPen = currentEvent.changes.firstOrNull()?.uptimeMillis ?: lastPen; if (first.type == PointerType.Touch) tip = null } } }) {
            val o = stage?.seen ?: b.orbit
            /** A small label above a point. */
            fun tag(p: V3, s: String, strong: Boolean) { val at = o.screen(p) ?: return; val l = text.measure(s, type.copy(color = if (strong) c.surface else c.ink), maxLines = 1); val x = (at.x - l.size.width / 2f).coerceIn(4f, max(4f, this.size.width - l.size.width - 12f)); val y = at.y - (if (strong) 40.dp else 15.dp).toPx() - l.size.height / 2f
                drawRoundRect(if (strong) c.select else c.surface.copy(alpha = 0.88f), Offset(x - 5.dp.toPx(), y - 2.dp.toPx()), Size(l.size.width + 10.dp.toPx(), l.size.height + 4.dp.toPx()), CornerRadius(6.dp.toPx())); drawText(l, topLeft = Offset(x, y)) }
            fun dot(p: V3, r: Float, col: Color, ring: Boolean = false) { val s = o.screen(p) ?: return; val k = (o.scale(s.z) * r).coerceAtLeast(2.dp.toPx()); if (ring) drawCircle(col, k + 5.dp.toPx(), Offset(s.x, s.y), style = Stroke(2.dp.toPx())) else drawCircle(col, k, Offset(s.x, s.y)) }
            // What is selected: a glowing frame around a part, a glowing line along a wire, and a ring with its name on every pin.
            if (b.held == null) { for (p in b.parts.take(40)) hull(b.picker.box(p.part).mapNotNull { v -> o.screen(v)?.let { Offset(it.x, it.y) } }).takeIf { it.size > 2 }?.let { h -> val path = Path().apply { moveTo(h[0].x, h[0].y); h.drop(1).forEach { lineTo(it.x, it.y) }; close() }; drawPath(path, c.select.copy(alpha = 0.10f)); drawPath(path, c.select.copy(alpha = 0.30f), style = Stroke(9.dp.toPx(), join = StrokeJoin.Round)); drawPath(path, c.select, style = Stroke(2.5.dp.toPx(), join = StrokeJoin.Round)) }
                b.jumper?.let { j -> b.path(j)?.mapNotNull { v -> o.screen(v)?.let { Offset(it.x, it.y) } }?.let { l -> val path = Path().apply { l.forEachIndexed { i, q -> if (i == 0) moveTo(q.x, q.y) else lineTo(q.x, q.y) } }; drawPath(path, c.select.copy(alpha = 0.35f), style = Stroke(16.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)) }; val top = b.path(j)?.maxOf { it.y } ?: TOP; val bends = j.bends.map { q -> V3(q.x * PITCH, top, q.y * PITCH) }; for (q in bends) dot(q, 0.8f, c.select, true)
                    // The line along which it may move, with an arrow at each end.
                    b.axis.way?.let { u -> for (q in bends.ifEmpty { listOfNotNull(b.path(j)?.let { it[it.size / 2] }) }) for (k in listOf(-1f, 1f)) { val s0 = o.screen(q + u * (k * 2.5f)) ?: continue; val s1 = o.screen(q + u * (k * 11f)) ?: continue; val x = Offset(s1.x, s1.y); val d = x - Offset(s0.x, s0.y); val l = d.getDistance(); if (l < 6.dp.toPx()) continue; val e = d / l * 8.dp.toPx(); val f = Offset(-e.y, e.x) * 0.55f
                        drawLine(c.accent, Offset(s0.x, s0.y), x, 3.dp.toPx(), StrokeCap.Round); drawPath(Path().apply { (x + e).let { moveTo(it.x, it.y) }; (x + f).let { lineTo(it.x, it.y) }; (x - f).let { lineTo(it.x, it.y) }; close() }, c.accent) } } }
                // The knob wears a ring of its own, because it can be turned right there.
                if (b.tool == BoardTool.Hand) b.parts.singleOrNull()?.let(b::handles)?.forEach { h -> o.screen(h.at)?.let { s -> val r = max(o.scale(s.z) * h.r, 14.dp.toPx()) + 3.dp.toPx(); val at = Offset(s.x, s.y); val w = Stroke(3.dp.toPx(), cap = StrokeCap.Round); if (h.rail != null) drawCircle(c.accent, r, at, style = w) else for (k in 0..1) { val a = -150f + 180f * k; drawArc(c.accent, a, 120f, false, at - Offset(r, r), Size(r * 2, r * 2), style = w)
                    val e = (a + 120f) * PI.toFloat() / 180; val tip = at + Offset(cos(e), sin(e)) * r; val f = Offset(-sin(e), cos(e)); val n = Offset(cos(e), sin(e)); val l = 6.dp.toPx(); drawPath(Path().apply { (tip + f * l).let { moveTo(it.x, it.y) }; (tip + n * l * 0.8f).let { lineTo(it.x, it.y) }; (tip - n * l * 0.8f).let { lineTo(it.x, it.y) }; close() }, c.accent) } } }
                b.parts.singleOrNull()?.let { p -> val roomy = o.scale(o.far) * PITCH > 15.dp.toPx() || p.leads.size <= 4; val names = b.project.circuit.parts[p.part]?.let { b.m.lib.of(b.project.circuit, it)?.physical(it)?.pads }; for ((pad, h) in p.leads) b.placer.end(h)?.let { dot(it, 0.6f, c.select, true); if (roomy) names?.get(pad)?.let { n -> tag(it, n.v, false) } } } }
            // Everything on the same metal as the tapped hole.
            if (b.held == null) b.joined.forEach { h -> b.placer.end(h)?.let { dot(it, 0.55f, c.accent) } }
            // The haze around a light, which the eye sees and a plain picture leaves out.
            if (b.live.look.parts) for ((id, l) in b.live.looks) { val p = b.project.breadboard.parts.firstOrNull { it.part == id } ?: continue; val part = b.project.circuit.parts[id] ?: continue; val (rgb, k) = light(b.m.lib.of(b.project.circuit, part) ?: continue, l) ?: continue; val at = b.placer.where(p); val s = o.screen(V3(at.x * PITCH, TOP + 5f, at.z * PITCH)) ?: continue; val r = o.scale(s.z) * (7f + 9f * k); val col = Color(0xFF000000.toInt() or rgb)
                drawCircle(Brush.radialGradient(listOf(col.copy(alpha = 0.75f * k), col.copy(alpha = 0.28f * k), Color.Transparent), Offset(s.x, s.y), r), r, Offset(s.x, s.y)) }
            // Rings around whatever makes a sound, wider for a louder one.
            if (b.live.look.parts) for ((id, l) in b.live.looks) { val k = l["sound"] ?: continue; if (k <= 0) continue; val p = b.project.breadboard.parts.firstOrNull { it.part == id } ?: continue; val at = b.placer.where(p); val s = o.screen(V3(at.x * PITCH, TOP + 9f, at.z * PITCH)) ?: continue
                for (j in 1..3) drawCircle(c.accent.copy(alpha = k * (1f - j * 0.25f)), o.scale(s.z) * (5f + j * 4f * (0.6f + 0.4f * k)), Offset(s.x, s.y), style = Stroke(1.5.dp.toPx())) }
            // What turning a knob does, above the part.
            if (b.held == null) explained(b.m)?.let { e -> val part = e.part; val d = e.d; val s = e.s; val p = b.project.breadboard.parts.firstOrNull { it.part == part.id } ?: return@let; val pads = d.physical(part).pads; fun x(n: String) = p.leads.entries.firstOrNull { pads[it.key]?.v == n }?.let { b.placer.end(it.value) }?.let(o::screen)?.x
                val flip = sides(s)?.let { t -> (x(t[0].from) ?: 0f) > (x(t[1].to) ?: 0f) } ?: false
                val box = b.picker.box(part.id).mapNotNull(o::screen); if (box.isNotEmpty()) sweepPlate(text, type, c, e, if (turning != null) b.m.turned?.way ?: 0 else 0, turning, Offset((box.minOf { it.x } + box.maxOf { it.x }) / 2, box.minOf { it.y } - 14.dp.toPx()), flip) }
            // Smoke over what burned out.
            for (id in b.live.broken.keys) { val p = b.project.breadboard.parts.firstOrNull { it.part == id } ?: continue; val at = b.placer.where(p); val now = clock.floatValue; for (k in 0..6) { val u = ((now * 0.28f + k / 7f) % 1f); val s = o.screen(V3(at.x * PITCH + sin(u * 5 + k) * 2.5f, TOP + 5f + u * 32f, at.z * PITCH + cos(u * 4 + k * 2) * 1.5f)) ?: continue; drawCircle(Color(0xFF77797C).copy(alpha = 0.42f * (1 - u) * min(1f, u * 6 + 0.25f)), o.scale(s.z) * (2.2f + u * 6f), Offset(s.x, s.y)) } }
            (b.from ?: b.hole)?.let { h -> b.placer.end(h)?.let { dot(it, 0.7f, c.select); dot(it, 0.7f, c.select, true); if (b.held == null) tag(it, b.project.named(h, b.m.lib), true) } }
            b.held?.takeIf { it.tag != null && it.why == null }?.let { dot(it.at, 0.7f, c.select, true); tag(it.at, it.tag!!, true) }
            if (b.tool == BoardTool.Wire || b.legs != null) tip?.let { t -> hole(b, t)?.let { h -> b.placer.end(h)?.let { dot(it, 0.7f, c.select, true) } } }
            // Notes on their stems, and the names of groups.
            for (n in b.project.breadboard.notes) { val top = b.where(n); val at = o.screen(top) ?: continue; val foot = o.screen(foot(n, b.placer, b.project.breadboard)); val on = b.note == n.id; val back = if (n.color == 0) c.surface else Color(0xFF000000.toInt() or n.color); val ink = if (n.color == 0) c.ink else if (back.luminance() > 0.4f) Color.Black else Color.White; if (foot != null) { drawLine(if (n.color == 0) c.ink2 else back, Offset(foot.x, foot.y), Offset(at.x, at.y), 2.dp.toPx()); drawCircle(if (n.color == 0) c.ink2 else back, 3.dp.toPx(), Offset(foot.x, foot.y)) }
                val l = text.measure(n.text, type.copy(color = ink), maxLines = 6, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, constraints = Constraints(maxWidth = 240.dp.roundToPx())); val p = Offset(at.x - l.size.width / 2f, at.y - l.size.height - 6.dp.toPx()); val s = Size(l.size.width + 16.dp.toPx(), l.size.height + 8.dp.toPx()); val q = p - Offset(8.dp.toPx(), 4.dp.toPx()); drawRoundRect(back, q, s, CornerRadius(8.dp.toPx())); if (on) drawRoundRect(c.select, q, s, CornerRadius(8.dp.toPx()), Stroke(2.5.dp.toPx())); drawText(l, topLeft = p) }
            if (b.held == null) for (g in b.project.circuit.groups) { if (!g.named && b.m.group != g) continue; val s = g.parts.flatMap(b.picker::box).mapNotNull(o::screen); if (s.isEmpty()) continue; val back = if (g.color == 0) c.ink2 else Color(0xFF000000.toInt() or g.color); plate(text, type, g.name, Offset((s.minOf { it.x } + s.maxOf { it.x }) / 2, s.minOf { it.y }), back, if (g.color != 0 && back.luminance() > 0.4f) Color.Black else Color.White, 12.dp) }
            b.frame?.let { r -> drawRect(c.select.copy(alpha = 0.12f), r.topLeft, r.size); drawRect(c.select, r.topLeft, r.size, style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))) }
            // Names beside the probes, because colours alone do not tell everybody which is which.
            for ((id, a) in b.picker.tips) dot(a, 0.5f, Color(0xFF000000.toInt() or (PROBES[id] ?: 0)))
            b.m.compare.marks?.let { (odd, rest) -> for (q in b.project.breadboard.parts) { val part = b.project.circuit.parts[q.part] ?: continue; val pads = b.m.lib.of(b.project.circuit, part)?.physical(part)?.pads ?: continue; for ((pad, h) in q.leads) { val pin = PinRef(q.part, pads[pad] ?: continue); val ink = if (pin in odd) c.danger else if (pin in rest) c.select else continue; b.placer.end(h)?.let { dot(it, 1f, ink); dot(it, 1.3f, ink, true) } } } }
            b.jumper?.takeIf { b.held == null }?.let { j -> for (h in listOf(j.a, j.b)) b.placer.end(h)?.let { dot(it, 0.7f, c.select, true) } }
 }
        // The finger hides exactly what matters, so the spot under it is shown enlarged in the corner it is not in.
        val f = finger; val h = b.held; val dens = androidx.compose.ui.platform.LocalDensity.current; val px = with(dens) { LOUPE.roundToPx() }; val gap = with(dens) { 12.dp.roundToPx() }; val on = f != null && h != null && b.tool !is BoardTool.Shift
        val left = f != null && f.x > size.width / 2f; val at = IntOffset(if (left) inset.left.toInt() + gap else size.width - inset.right.toInt() - gap - px, inset.top.toInt() + gap)
        SideEffect { stage?.let { it.loupeSize = px; it.loupeAt = at.x to at.y; it.zoomOn = if (on) h!!.at else null } }
        if (on && stage != null) Box(Modifier.offset { at }.size(LOUPE).border(2.dp, if (h!!.why == null) c.surface else c.danger)) { Canvas(Modifier.fillMaxSize()) { drawCircle(if (h.why == null) c.select else c.danger, 7.dp.toPx(), style = Stroke(1.5.dp.toPx())) } }
    }
}

/** Where a wire from this hole can start: here, or beside it when a pin is in it. */
private fun free(b: BoardModel, h: Hole): Hole? = if (h.board.startsWith(ON_TABLE) || bench.board.Bench(b.project.breadboard).used[h] == null) h else b.placer.beside(h)

/** The free hole or terminal a finger means. Terminals of parts on the table stand at their own heights, so they are looked for on the screen. */
private fun Density.hole(b: BoardModel, o: Offset, except: String? = null): Hole? { val near = b.placer.posts().mapNotNull { (h, p) -> b.orbit.screen(p)?.let { h to hypot(it.x - o.x, it.y - o.y) } }.minByOrNull { it.second }; if (near != null && near.second < 24.dp.toPx()) return near.first
    val p = b.orbit.ray(o.x, o.y).plane(TOP) ?: return null; return b.placer.open(p.x / PITCH, p.z / PITCH, 1.1f, except) }

/** The outline around points, by Andrew's method: sorted from left to right, keeping only turns to one side. */
internal fun hull(p: List<Offset>): List<Offset> { val s = p.distinct().sortedWith(compareBy({ it.x }, { it.y })); if (s.size < 3) return s; fun half(q: List<Offset>) = ArrayList<Offset>().also { h -> for (x in q) { while (h.size > 1 && (h[h.size - 1] - h[h.size - 2]).let { a -> val d = x - h[h.size - 2]; a.x * d.y - a.y * d.x } <= 0) h.removeAt(h.size - 1); h += x }; h.removeAt(h.size - 1) }
    return half(s) + half(s.reversed()) }

private enum class Grab { WAIT, NOTE, BOX, KNOB, TURN, PAN, CARRY, WIRE, DONE }

private suspend fun AwaitPointerEventScope.touch(b: BoardModel, down: PointerInputChange, slop: Float, haptics: Haptics, finger: (Offset?) -> Unit, menu: (IntOffset, Thing?) -> Unit) {
    val m = b.m; val start = down.position; val t0 = down.uptimeMillis; var mode = Grab.WAIT; var fingers = 1; var last = start; var moved = 0f; var seen: Any? = null; val secondary = currentEvent.buttons.isSecondaryPressed
    fun ray(o: Offset) = b.orbit.ray(o.x, o.y)
    // A part with two legs is placed like a wire, from hole to hole. A stiff one stands there as a ghost that is moved until it is set in.
    val two = b.legs != null; val ghost = b.spot.takeIf { b.tool is BoardTool.Place && !two || b.tool is BoardTool.Stamp }; val stiff = ghost != null
    val grabbed = ghost != null && b.orbit.screen(V3(ghost.first * PITCH, TOP + (b.shape?.size?.y ?: 0f) / 2, ghost.second * PITCH))?.let { hypot(it.x - start.x, it.y - start.y) < max(b.orbit.scale(it.z) * b.reach, 36.dp.toPx()) } == true; val under = ray(start).plane(TOP)
    fun mm(px: Float) = px / b.orbit.scale(b.orbit.far)
    fun near(h: Hole, r: Dp = 26.dp) = b.placer.end(h)?.let(b.orbit::screen)?.let { hypot(it.x - start.x, it.y - start.y) < r.toPx() } == true
    // A finger right on the hole of a wire means the wire, even where a part leans over it.
    val note = noted(b, start).takeIf { b.tool == BoardTool.Hand }; val add = m.adding || currentEvent.keyboardModifiers.isShiftPressed; val gather = b.tool == BoardTool.Hand && add && !secondary
    val thing = note?.let { Thing.OfNote(it.id) } ?: b.project.breadboard.jumpers.firstOrNull { b.tool == BoardTool.Hand && (near(it.a, 9.dp) || near(it.b, 9.dp)) }?.let { Thing.OfWire(it.id) } ?: b.picker.thing(ray(start), mm(12.dp.toPx()))
    // Ends of what is selected can be pulled to another hole.
    val hand = b.tool == BoardTool.Hand; val strand = if (!hand) null else (thing as? Thing.OfWire)?.let { t -> b.project.breadboard.jumpers.firstOrNull { it.id == t.id } } ?: b.jumper
    val end: Pair<Boolean, Jumper>? = strand?.let { j -> val p = b.placer.end(j.a)?.let(b.orbit::screen); val q = b.placer.end(j.b)?.let(b.orbit::screen); if (p == null || q == null) return@let null
        // On a short wire the middle must stay free to be bent.
        val r = if (thing == Thing.OfWire(j.id)) min(26f, hypot(p.x - q.x, p.y - q.y).toDp().value / 3).dp else 26.dp; val first = hypot(p.x - start.x, p.y - start.y) < hypot(q.x - start.x, q.y - start.y); if (near(if (first) j.a else j.b, r)) first to j else null }
    // The very point of the wire under the finger. A bent wire is level, so it is taken at the height of its bends.
    val hung = strand?.takeIf { end == null && thing == Thing.OfWire(it.id) }?.let { j -> b.path(j)?.under(ray(start))?.let { p -> if (j.bends.isEmpty()) p else p.copy(y = TOP + j.height) } }; val grip = hung?.let { b.grip(strand, it) }
    val pen = (thing as? Thing.OfProbe)?.takeIf { hand }
    val lead: Pair<PartId, String>? = b.parts.singleOrNull()?.takeIf { b.tool == BoardTool.Hand && b.project.circuit.parts[it.part]?.let(b.placer::shape)?.legs is Bent && !it.locked }?.let { p -> p.leads.entries.firstOrNull { near(it.value, 18.dp) }?.let { p.part to it.key } }
    val part = (thing as? Thing.OfPart)?.id?.let { id -> b.project.breadboard.parts.firstOrNull { it.part == id } }; val level = if (part?.leads?.values?.firstOrNull()?.board?.startsWith(ON_TABLE) == true) 0f else TOP; val centre = part?.let(b.placer::where); val touched = ray(start).plane(level); val picked = b.hole?.takeIf { hand && near(it, 20.dp) }; val origin = if (b.tool == BoardTool.Wire || two) b.from ?: hole(b, start) else picked?.let { free(b, it) }
    // A finger on the knob turns it. The body and the pins beside it still move the part.
    val dial = part?.takeIf { hand && lead == null && end == null }?.let { p -> val q = b.project.circuit.parts[p.part]; dialOf(q?.let { m.lib.of(b.project.circuit, it) }, q ?: return@let null)?.takeIf { it.key == "wiper" }?.let { it to q } }
    val front = part?.takeIf { hand && end == null }?.let { b.project.circuit.parts[it.part] }?.let(::panelOf)
    fun far(h: Handle) = b.orbit.screen(h.at)?.let { hypot(it.x - start.x, it.y - start.y) } ?: 1e9f
    val knob = if (dial == null && front == null || part!!.leads.values.any { near(it, 9.dp) }) null else b.handles(part).minByOrNull(::far)?.takeIf { h -> far(h) < max(b.orbit.scale(b.orbit.screen(h.at)!!.z) * h.r, 18.dp.toPx()) }; val from = dial?.let { (d, q) -> d.turn(q.values[d.key] ?: m.lib.of(b.project.circuit, q)!!.fields.first { it.key == d.key }.default) } ?: 0.0
    /** The way a slider runs on the screen. */
    val rail = knob?.rail?.let { r -> val x = b.orbit.screen(knob.at - r * from.toFloat()); val y = b.orbit.screen(knob.at + r * (1 - from.toFloat())); if (x == null || y == null) null else Offset(y.x - x.x, y.y - x.y).takeIf { it.getDistance() > 24.dp.toPx() } }
    /** What is in the hand when the finger is at [o]. */
    fun hold(o: Offset): Held? { val p = ray(o).plane(level) ?: return b.held; val t = b.tool
        val h = when { two -> b.stretch(origin ?: return null, hole(b, o), p); t is BoardTool.Shift -> { val d = p - (touched ?: return null); b.shift(t.board, (d.x / PITCH).roundToInt(), (d.z / PITCH).roundToInt()) }
            origin != null -> b.lay(origin, hole(b, o), p); end != null -> { val (first, j) = end; b.lay(if (first) j.b else j.a, hole(b, o, j.id), p, j, first) }
            grip != null && strand != null -> { val at = if (grip.fresh) hung else strand.bends[grip.at].let { q -> V3(q.x * PITCH, hung.y, q.y * PITCH) }; b.bend(strand, grip, pulled(at, ray(start), ray(o), b.axis)) }; pen != null -> b.carry(pen.id, any(b, o), p)
            lead != null -> b.bend(lead.first, lead.second, hole(b, o, lead.first.v), p) ?: b.held
            centre != null && touched != null && b.parts.size > 1 && b.parts.any { it.part == part.part } -> b.carryAll((p.x - touched.x) / PITCH, (p.z - touched.z) / PITCH) ?: b.held
            centre != null && touched != null -> { val x = centre.x + (p.x - touched.x) / PITCH; val z = centre.z + (p.z - touched.z) / PITCH; b.carry(part.part, x, z) }; else -> null }
        // One tick for every hole passed, as if it clicked in.
        val now = h?.ghosts?.firstOrNull()?.pieces?.firstOrNull()?.let { it.at to it.key }; if (now != null && now != seen && h.why == null) haptics.tick(); seen = now; return h }
    while (true) {
        val left = 420 - (currentEvent.changes.firstOrNull()?.uptimeMillis?.minus(t0) ?: 0)
        val e = if (mode == Grab.WAIT && fingers == 1 && !secondary && b.tool !is BoardTool.Place && b.tool !is BoardTool.Stamp) withTimeoutOrNull(left.coerceAtLeast(1)) { awaitPointerEvent() } else awaitPointerEvent()
        if (e == null) { haptics.hold(); mode = Grab.DONE; menu(IntOffset(start.x.roundToInt(), start.y.roundToInt()), thing); continue }
        val on = e.changes.filter { it.pressed && !(down.type == PointerType.Stylus && it.type == PointerType.Touch) }; e.changes.forEach { it.consume() }
        if (on.size > fingers) { fingers = on.size; if (mode != Grab.DONE) { if (!stiff) b.held = null; b.frame = null; finger(null); mode = Grab.PAN }; last = Offset.Unspecified }
        if (on.isEmpty()) break
        if (on.size >= 2) { if (mode == Grab.PAN) { val at = e.calculateCentroid(); val d = e.calculatePan(); val z = e.calculateZoom(); val r = e.calculateRotation(); moved += d.getDistance() + abs(z - 1) * 200 + abs(r); if (at != Offset.Unspecified) { var q = b.orbit.dragged(at.x - d.x, at.y - d.y, at.x, at.y).zoomed(z, at.x, at.y); if (abs(r) > 0.05f) { val c = q.ray(at.x, at.y).plane(q.at.y); q = q.copy(yaw = q.yaw + r * PI.toFloat() / 180); if (c != null) q.screen(c)?.let { s -> q = q.dragged(s.x, s.y, at.x, at.y) } }; b.orbit = q } }; last = Offset.Unspecified; continue }
        val o = on[0].position
        if (mode == Grab.WAIT && (o - start).getDistance() > slop) { mode = when { secondary -> Grab.PAN; note != null -> Grab.NOTE; gather && (part == null || b.parts.none { it.part == part.part }) -> Grab.BOX; knob != null -> Grab.KNOB; stiff -> if (grabbed) Grab.CARRY else Grab.TURN; b.tool == BoardTool.Wire || two -> if (origin != null) Grab.WIRE else Grab.TURN; b.tool is BoardTool.Touch || b.tool == BoardTool.Write -> Grab.TURN; picked != null && origin != null && end == null -> Grab.WIRE; b.tool != BoardTool.Hand || end != null || grip != null || pen != null || lead != null || part != null && !part.locked -> Grab.CARRY; else -> Grab.TURN }
            if (mode == Grab.CARRY && (end != null || grip != null || pen != null) && !(strand != null && b.wire == strand.id)) b.select(thing)
            if (mode == Grab.KNOB) { b.select(thing); haptics.tick() }
            if (mode == Grab.CARRY && part != null && lead == null && end == null && b.tool == BoardTool.Hand && b.parts.none { it.part == part.part }) b.select(thing) }
        when (mode) { Grab.KNOB -> { val d = o - start; val by = (if (rail != null) (d.x * rail.x + d.y * rail.y) / rail.getDistanceSquared() else (d.x - d.y) / 200.dp.toPx()).toDouble()
                if (if (front != null) m.signal(part!!.part, front.twist(knob!!.big, by), t0) else m.turn(part!!.part, dial!!.first, from + by, t0)) haptics.tick() }; Grab.CARRY, Grab.WIRE -> { if (ghost != null) { val p = ray(o).plane(TOP); if (p != null && under != null) { val was = b.held?.ghosts?.firstOrNull()?.pieces?.firstOrNull()?.at; b.put(ghost.first + (p.x - under.x) / PITCH, ghost.second + (p.z - under.z) / PITCH); if (b.held?.ghosts?.firstOrNull()?.pieces?.firstOrNull()?.at?.m?.contentEquals(was?.m) == false) haptics.tick() } } else b.held = hold(o); finger(o) }
            Grab.BOX -> b.frame = Rect(min(start.x, o.x), min(start.y, o.y), max(start.x, o.x), max(start.y, o.y))
            // The words follow the finger over the bench, in whole holes.
            Grab.NOTE -> { val n = note!!; val w = b.where(n); val p = ray(o).plane(w.y); val q = ray(start).plane(w.y); if (p != null && q != null) { val now = b.project.breadboard.notes.firstOrNull { it.id == n.id }; val x = n.x + ((p.x - q.x) / PITCH).roundToInt(); val z = n.y + ((p.z - q.z) / PITCH).roundToInt(); if (now != null && (now.x != x || now.y != z)) { haptics.tick(); b.shiftNote(n.id, x.coerceIn(-9000, 9000), z.coerceIn(-9000, 9000), t0) } } }
            Grab.TURN -> if (last != Offset.Unspecified) b.orbit = b.orbit.turned((o.x - last.x) / 260.dp.toPx(), (o.y - last.y) / 260.dp.toPx())
            Grab.PAN -> if (last != Offset.Unspecified) b.orbit = b.orbit.dragged(last.x, last.y, o.x, o.y); else -> {} }
        last = o
    }
    finger(null); val quick = currentEvent.changes.first().uptimeMillis - t0 < 300
    if (mode == Grab.PAN) { if (fingers >= 2 && quick && moved < slop * 1.5f) { haptics.done(); if (fingers == 2) m.undo() else m.redo() }; return }
    b.frame?.let { b.frame = null; if (mode == Grab.BOX) { if (b.gather(it) > 0) haptics.done(); return } }
    if (mode == Grab.NOTE) { b.select(thing); return }
    if (mode == Grab.DONE || mode == Grab.BOX || mode == Grab.TURN || mode == Grab.KNOB) return
    if (stiff) { if (mode == Grab.WAIT && under != null) { b.put(under.x / PITCH, under.z / PITCH); haptics.tick() }; return }
    if (two && mode == Grab.WIRE) { if (b.plugIn()) haptics.done() else haptics.no(); return }
    if (mode == Grab.CARRY || mode == Grab.WIRE) { b.from = null; if (b.drop()) { haptics.done(); if (b.tool is BoardTool.Shift) b.choose(BoardTool.Hand) } else haptics.no(); return }
    // A tap.
    if (secondary) { menu(IntOffset(start.x.roundToInt(), start.y.roundToInt()), thing); return }
    when (b.tool) {
        BoardTool.Wire -> { val h = hole(b, start); val a = b.from; when { h == null -> { m.message = "Tap a free hole, or the terminal of a part on the table"; haptics.no() }; a == null -> { b.from = h; haptics.tick() }; else -> { b.held = b.lay(a, h, V3(0f, TOP, 0f)); b.from = null; if (b.drop()) haptics.done() else haptics.no() } } }
        is BoardTool.Place -> { val h = hole(b, start); val a = b.from; when { h == null || h.board.startsWith(ON_TABLE) -> { m.message = "Tap a free hole of the breadboard"; haptics.no() }; a == null -> { b.clear(); b.from = h; haptics.tick() }; a == h -> { b.from = null; haptics.tick() }; else -> { b.held = b.stretch(a, h, V3(0f, TOP, 0f)); if (b.plugIn()) haptics.done() else haptics.no() } } }
        BoardTool.Hand -> { val id = (thing as? Thing.OfPart)?.id
            if (add && id != null) { b.tap(id, true); haptics.tick(); return }; if (add && thing !is Thing.OfNote) return
            // The second tap on a part goes to the pin under the finger. In a group it first picks the part.
            val pin = b.project.breadboard.parts.firstOrNull { it.part == id && b.parts.singleOrNull()?.part == id }?.leads?.values?.filter { near(it, if (m.lever(id!!) == null) 20.dp else 10.dp) }?.minByOrNull { h -> b.placer.end(h)?.let(b.orbit::screen)?.let { hypot(it.x - start.x, it.y - start.y) } ?: 1e9f }
            if (pin != null) { b.clear(); b.hole = pin; haptics.tick(); return }
            if (id != null && b.press(id, start)) haptics.done() else haptics.tick()
            if (id != null) b.tap(id, false) else b.select(thing); if (thing is Thing.OfBoard) b.hole = ray(start).plane(TOP)?.let { p -> val q = bench.board.Bench(b.project.breadboard); val c = Cell((p.x / PITCH).roundToInt(), (p.z / PITCH).roundToInt()); q.hole(c) } }
        BoardTool.Write -> ray(start).plane(TOP)?.let { p -> b.words((p.x / PITCH).roundToInt(), (p.z / PITCH).roundToInt()); haptics.done() }
        is BoardTool.Touch -> { val h = any(b, start); if (h == null) { m.message = "Tap a hole, or the terminal of a part on the table"; haptics.no() } else { b.probe((b.tool as BoardTool.Touch).probe, h); haptics.done(); b.choose(BoardTool.Hand) } }
        else -> b.choose(BoardTool.Hand) }
}
/** The note under a finger. */
private fun Density.noted(b: BoardModel, o: Offset): BenchNote? = b.project.breadboard.notes.lastOrNull { n -> val s = b.orbit.screen(b.where(n)) ?: return@lastOrNull false; val l = n.text.lines(); abs(o.x - s.x) < max(24f, l.maxOf { it.length } * 3.9f + 8f).coerceAtMost(130f).dp.toPx() && o.y - s.y in (-(l.size * 17f + 14f).coerceAtMost(110f)).dp.toPx()..8.dp.toPx() }
/** A probe may also touch a hole that is in use. */
private fun Density.any(b: BoardModel, o: Offset): Hole? = b.placer.posts().mapNotNull { (h, p) -> b.orbit.screen(p)?.let { h to hypot(it.x - o.x, it.y - o.y) } }.minByOrNull { it.second }?.takeIf { it.second < 24.dp.toPx() }?.first
    ?: b.orbit.ray(o.x, o.y).plane(TOP)?.let { p -> val q = bench.board.Bench(b.project.breadboard); val x = p.x / PITCH; val z = p.z / PITCH; (-1..1).flatMap { i -> (-1..1).map { Cell(x.roundToInt() + i, z.roundToInt() + it) } }.filter { q.hole(it) != null }.minByOrNull { hypot(it.x - x, it.z - z) }?.let(q::hole) }

/** The marks of the schematic, as ribbons in the scene. The wire is dark inside, so that they stand out in any colour. */
internal fun beads(w: March, look: LiveLook, open: Beads, hidden: Beads) { open.clear(); hidden.clear(); val f = w.flow; val fade = (1000 / f.paths.size.coerceAtLeast(1)).coerceIn(6, 12); val tint = Color.hsl(look.hue.toFloat(), look.strength / 100f, 0.65f); val hot = lerp(tint, Color.White, 0.85f)
    for (seen in listOf(false, true)) { val out = if (seen) open else hidden; val a = if (seen) 1f else 0.6f; val mine = f.paths.indices.filter { f.paths[it].size > 1 && seen == (f.tracks.lanes.getOrNull(it)?.wires?.isNotEmpty() == true) }; fun ink(c: Color, k: Float) = c.copy(alpha = (k * a).coerceIn(0f, 1f)).toArgb()
        if (seen) for (k in mine) out.line(f.paths[k], 1f, ink(Color.Black, 0.45f), true)
        // First every tail, then every head, so that no tail covers one.
        val parts = if (look.marks == Marks.DASHES) 1 else fade; if (look.marks != Marks.BALLS) for (glow in listOf(true, false)) for (k in mine) w.trails(k, if (parts == 1) 0.4f else 0.66f, parts) { j, l -> val t = if (parts == 1) 1f else (j + 0.5f) / parts; if (glow) out.line(l, 1f, ink(tint, 0.45f * t)) else out.line(l, 0.72f, ink(lerp(tint, hot, t * t * 0.8f), t.pow(1.5f)), parts == 1) }
        if (look.marks != Marks.DASHES) for (k in mine) w.marks(k) { p, _ -> out.disc(p, if (look.marks == Marks.BALLS) 1f else 0.72f, ink(if (look.marks == Marks.BALLS) tint else hot, 1f)) } } }
