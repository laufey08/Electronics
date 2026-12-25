package bench.app.pcb

import android.view.SurfaceView
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import bench.app.Studio
import bench.app.board.*
import bench.app.design.*
import bench.board.*
import bench.model.*
import bench.pcb.*
import kotlinx.coroutines.*
import kotlin.math.*

/** What the 3D picture of the finished board needs to remember. */
@Stable class SolidState { var under by mutableStateOf(false); var orbit by mutableStateOf(Orbit(at = V3(0f, TOP, 0f), yaw = 0.35f, pitch = 0.95f)); var fits by mutableIntStateOf(0) }

/** The finished board, to look at from every side. One finger turns it, two move and zoom. */
@Composable fun SolidView(p: PcbModel, s: SolidState, room: Studio, inset: Rect, modifier: Modifier = Modifier) { val c = Bench.c; val spec = Bench.motion.settle<Float>(); var stage by remember { mutableStateOf<Stage?>(null) }; var broken by remember { mutableStateOf(false) }; var size by remember { mutableStateOf(IntSize.Zero) }; var fitted by remember { mutableStateOf(false) }
    LaunchedEffect(p.layout, p.project.circuit) { p.look() }; val v = p.full; val paint = p.layout.paint
    val scene by produceState<List<Pair<Any, Piece>>>(emptyList(), v, paint) { if (v != null) value = withContext(Dispatchers.Default) { v.scene(paint) } }
    val middle = remember(v) { val o = v?.outline ?: v?.placed?.map { it.at.at }.orEmpty(); if (o.isEmpty()) V3(0f, 0f, 0f) to V3(20f, 0f, 20f) else { val l = o.minOf { it.x }.mm().toFloat(); val r = o.maxOf { it.x }.mm().toFloat(); val t = o.minOf { it.y }.mm().toFloat(); val b = o.maxOf { it.y }.mm().toFloat(); V3((l + r) / 2, 0f, (t + b) / 2) to V3((r - l) / 2, 0f, (b - t) / 2) } }
    LaunchedEffect(stage, scene, s.under, room) { val g = stage ?: return@LaunchedEffect; g.place = room; val (m, half) = middle
        // Turned over, the board lies on its parts, so it is lifted by the tallest of them.
        val tall = if (s.under) (v?.placed?.maxOfOrNull { it.fp.tall }?.toFloat() ?: 5f).coerceAtMost(40f) + 2 else 6f; val put = (if (s.under) M4.move(0f, tall, 0f) * M4.turnZ(PI.toFloat()) else M4.move(0f, tall, 0f)) * M4.move(-m.x, 0f, -m.z); val table = room.table.toArgb() and 0xFFFFFF; val wide = max(half.x, half.z) * 2 + 260f
        g.show(listOf(Shown("table", Piece("table-pcb-$table-$wide") { paint(table, 0.9f); box(wide, -4f, 0f, wide) })) + scene.map { (k, x) -> Shown(k, x.moved(put)) }) }
    LaunchedEffect(stage) { val g = stage ?: return@LaunchedEffect; snapshotFlow { s.orbit }.collect { g.orbit = it } }
    LaunchedEffect(size, s.fits, middle) { if (size == IntSize.Zero) return@LaunchedEffect; val o = s.orbit.copy(w = size.width.toFloat(), h = size.height.toFloat()); val h = middle.second; val to = o.fit(V3(-h.x, 6f, -h.z), V3(h.x, 14f, h.z), inset.left / o.w, inset.top / o.h, inset.right / o.w, inset.bottom / o.h); if (!fitted) { s.orbit = to; fitted = true } else { val from = o; animate(0f, 1f, animationSpec = spec) { t, _ -> s.orbit = from.toward(to, t).copy(w = o.w, h = o.h) } } }
    Box(modifier.fillMaxSize().onSizeChanged { size = it }) {
        if (!broken) AndroidView({ x -> SurfaceView(x).also { w -> try { stage = Stage(w) } catch (e: LinkageError) { broken = true } catch (e: RuntimeException) { broken = true } } }, Modifier.fillMaxSize(), onRelease = { stage?.close(); stage = null })
        else Txt("The 3D view needs OpenGL ES 3, which could not be started here. The flat drawing works without it.", Bench.t.body, c.ink2, Modifier.align(Alignment.Center).widthIn(max = 380.dp).padding(24.dp))
        Box(Modifier.fillMaxSize().semantics { contentDescription = "The finished board in 3D, seen from ${if (s.under) "below" else "above"}" }.pointerInput(s) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(); if (e.type == PointerEventType.Scroll) { val f = e.changes.first(); s.orbit = s.orbit.zoomed(1.12f.pow(-f.scrollDelta.y), f.position.x, f.position.y); f.consume(); continue }
            val on = e.changes.filter { it.pressed && it.previousPressed }; if (on.isEmpty()) continue; val d = e.calculatePan(); if (on.size == 1 && !e.buttons.isTertiaryPressed && !e.buttons.isSecondaryPressed) s.orbit = s.orbit.turned(d.x / size.width * 5f, d.y / size.height * 3f) else { val a = e.calculateCentroid(); if (a != Offset.Unspecified) { s.orbit = s.orbit.dragged(a.x - d.x, a.y - d.y, a.x, a.y); s.orbit = s.orbit.zoomed(e.calculateZoom(), a.x, a.y) } }; e.changes.forEach { it.consume() } } } }) } }
