package bench.app.editor

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.text.*
import androidx.compose.ui.unit.*
import bench.app.design.*
import bench.board.*
import bench.model.*
import bench.schematic.*
import kotlin.math.*

/** A knob or switch that somebody moved: which way, and when. */
class Turned(val part: PartId, /** 1 up, -1 down, 0 for a switch. */ val way: Int, val at: Long, /** Which knob or switch. */ val key: String)
private const val STAYS = 2.6f

/** Seconds since something was turned, or null when that is long enough ago. Without motion it stays put and just disappears. */
@Composable fun rememberTurning(m: EditorModel): State<Float?> { val age = remember { mutableStateOf<Float?>(null) }; val still = Bench.motion.reduced
    LaunchedEffect(m.turned) { val t = m.turned; if (t == null) { age.value = null; return@LaunchedEffect }; if (still) { age.value = 0f; kotlinx.coroutines.delay((STAYS * 1000).toLong()) } else while (true) { val s = (System.nanoTime() - t.at) / 1e9f; if (s > STAYS) break; age.value = s; withFrameNanos { } }; age.value = null; m.turned = null }
    return age }

/** The part to explain now: the one being turned, or else a single selected one. */
class Explained(val part: Part, val d: PartDefinition, val s: List<Swept>, val dial: Dial?)
fun explained(m: EditorModel): Explained? { val id = m.turned?.part ?: m.selectedParts.singleOrNull()?.id ?: return null; val part = m.project.circuit.parts[id] ?: return null; val d = m.lib.of(m.project.circuit, part) ?: return null; val dials = dialsOf(d, part); val key = m.turned?.key ?: dials.firstOrNull()?.key ?: leverOf(d, part)?.key ?: return null; return Explained(part, d, swept(d, part, key).ifEmpty { return null }, dials.firstOrNull { it.key == key }) }
/** The two sides of a slider that share their contact, or null. */
fun sides(s: List<Swept>) = if (s.size == 2 && s[0].to == s[1].from && s.all { it.unit == "Ω" && it.rises != 0 }) s else null
fun share(s: List<Swept>) = (s[0].value / (s[0].value + s[1].value)).toFloat()

/**
 * A little plate that says what turning does: the track with its contact, chevrons that run the way it moves, and what each side amounts to.
 * ▼ marks what shrinks and ▲ what grows. [flip] puts the first pin on the right, when it is on the right of the part.
 */
fun DrawScope.sweepPlate(text: TextMeasurer, style: TextStyle, c: Palette, e: Explained, way: Int, age: Float?, at: Offset, flip: Boolean) {
    val part = e.part; val d = e.d; val s = e.s; val dial = e.dial; val field = dial?.let { q -> d.fields.first { it.key == q.key } }; val set = field?.let { part.values[it.key] ?: it.default }; val two = sides(s); val fall = c.accent; val rise = c.warn; val pad = 10.dp.toPx()
    fun arrow(w: Int) = when (w * way) { 1 -> " ▲"; -1 -> " ▼"; else -> "" }
    fun tint(w: Int) = when (w * way) { 1 -> rise; -1 -> fall; else -> c.ink }
    val say = if (dial == null) s.map { Triple("${it.pins} ${it.say}", if (it.say == "closed") fall else c.ink2, 0) } else if (two != null) two.map { Triple("${it.pins}  ${it.say}${arrow(it.rises)}", tint(it.rises), 0) } else listOf(Triple("${field!!.label} ${dial.label(set!!)}${arrow(1)}", if (way == 0) c.ink else c.ink2, 0)) + s.map { Triple("${it.say}${arrow(it.rises)}", tint(it.rises), 0) }
    val l = say.map { text.measure(it.first, style.copy(color = it.second), maxLines = 1) }.let { if (flip && two != null) it.reversed() else it }; val gap = 18.dp.toPx(); val w = max(l.sumOf { it.size.width }.toFloat() + gap * (l.size - 1), if (dial == null) 0f else 150.dp.toPx()); val track = if (dial == null) 0f else 20.dp.toPx(); val h = l.maxOf { it.size.height } + track
    val x = (at.x - w / 2).coerceIn(pad + 4, max(pad + 4, size.width - w - pad - 4)); val y = (at.y - h - pad).coerceIn(pad + 4, max(pad + 4, size.height - h - pad))
    drawRoundRect(c.surface.copy(alpha = 0.95f), Offset(x - pad, y - pad * 0.7f), Size(w + 2 * pad, h + pad * 1.4f), CornerRadius(10.dp.toPx())); drawRoundRect(c.line, Offset(x - pad, y - pad * 0.7f), Size(w + 2 * pad, h + pad * 1.4f), CornerRadius(10.dp.toPx()), style = Stroke(1.dp.toPx()))
    if (dial != null) { val f = (if (two != null) share(two) else (dial.turn(set!!) ?: 0.0).toFloat()).let { if (flip) 1 - it else it }; val go = if (flip) -way else way; val ty = y + 8.dp.toPx(); val px = x + 7.dp.toPx() + (w - 14.dp.toPx()) * f; val t = 5.dp.toPx()
        val left = if (two == null) (if (flip) c.line else c.accent) else tint(if (flip) two[1].rises else two[0].rises); val right = if (two == null) (if (flip) c.accent else c.line) else tint(if (flip) two[0].rises else two[1].rises)
        drawLine(left.copy(alpha = 0.55f), Offset(x + t / 2, ty), Offset(px, ty), t, StrokeCap.Round); drawLine(right.copy(alpha = 0.55f), Offset(px, ty), Offset(x + w - t / 2, ty), t, StrokeCap.Round); if (go != 0) chevrons(Offset(px, ty), Offset(go.toFloat(), 0f), c.ink, age ?: 0f, 9.dp.toPx())
        drawCircle(c.surface, 7.dp.toPx(), Offset(px, ty)); drawCircle(c.ink, 7.dp.toPx(), Offset(px, ty), style = Stroke(2.5.dp.toPx())) }
    var lx = x + if (l.size == 1) (w - l[0].size.width) / 2 else 0f; val more = if (l.size > 1) (w - l.sumOf { it.size.width }) / (l.size - 1) else 0f; for (q in l) { drawText(q, topLeft = Offset(lx, y + track)); lx += q.size.width + more } }

/** Three arrowheads that run ahead of a contact, fading as they go. */
fun DrawScope.chevrons(at: Offset, way: Offset, ink: Color, age: Float, gap: Float) { val side = Offset(-way.y, way.x); for (k in 0..2) { val u = (k + (age * 2.2f) % 1f); val p = at + way * (gap * (1.3f + u)); val a = (1 - u / 3f) * min(1f, u + 0.35f); val r = gap * 0.42f
    drawPath(Path().apply { val i = p - way * r + side * r; val j = p - way * r - side * r; moveTo(i.x, i.y); lineTo(p.x, p.y); lineTo(j.x, j.y) }, ink.copy(alpha = a), style = Stroke(gap * 0.24f, cap = StrokeCap.Round, join = StrokeJoin.Round)) } }

/** On the symbol of a potentiometer: where its contact stands, which side shrinks and which way it goes. Then the plate. */
fun DrawScope.sheetSweep(m: EditorModel, v: Viewport, c: Palette, text: TextMeasurer, style: TextStyle, age: Float?) { val e = explained(m) ?: return; val part = e.part; val d = e.d; val s = e.s; val y = m.project.schematic.symbols.firstOrNull { it.part == part.id && it.sheet == m.sheet && it.unit == 0 } ?: return; val way = if (age != null) m.turned?.way ?: 0 else 0; fun at(p: Pair<Double, Double>) = Offset(v.px(p.first), v.py(p.second))
    val b = m.draw.box(m.project, y); val pins = d.units[0].pins
    var flip = false
    sides(s)?.let { two -> fun pin(n: String) = pins.first { it.t.v == n }
        val p = pin(two[0].from); val q = pin(two[1].to); val a = at(m.draw.spot(y.place, p.x * 2 / 3.0, p.y * 2 / 3.0)); val z = at(m.draw.spot(y.place, q.x * 2 / 3.0, q.y * 2 / 3.0)); flip = a.x > z.x + 1; val f = share(two); val on = a + (z - a) * f; val k = v.scale
        fun ink(w: Int) = if (w * way < 0) c.accent else c.warn
        if (way != 0) { drawLine(ink(two[0].rises).copy(alpha = 0.35f), a, on, k * 1.7f); drawLine(ink(two[1].rises).copy(alpha = 0.35f), on, z, k * 1.7f) }
        val dir = (z - a).let { it / max(it.getDistance(), 1f) }; if (way != 0) chevrons(on, dir * way.toFloat(), c.ink, age ?: 0f, k * 0.8f); drawCircle(c.surface, k * 0.42f, on); drawCircle(c.accent, k * 0.42f, on, style = Stroke(max(k * 0.16f, 2f))) }
    sweepPlate(text, style, c, e, way, age, Offset(v.px(b.cx), v.py(b.y0) - 10.dp.toPx()), flip) }
