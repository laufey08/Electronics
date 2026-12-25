package bench.app.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.text.*
import androidx.compose.ui.unit.*
import bench.app.*
import bench.app.design.*
import bench.app.home.*
import bench.board.*
import bench.model.*
import bench.schematic.*
import bench.schematic.Box
import bench.sim.*
import kotlin.math.*

/** What a wire or part is called in plots and formulas: V(out), I(R1), I(Q1:C). */
fun branchName(m: EditorModel, item: Item?, /** Null when no pin in particular is meant. */ near: Pt?): String? = when (item) {
    is Item.W -> m.netNames[item.id]?.let { "V($it)" }
    is Item.L -> m.project.schematic.labels.firstOrNull { it.id == item.id && it.kind != LabelKind.BUS }?.let { "V(${if (it.kind == LabelKind.GROUND) GROUND else it.name})" }
    is Item.Sym -> m.project.circuit.parts[item.part]?.let { p -> val pins = m.lib.of(m.project.circuit, p)?.terminals.orEmpty(); if (pins.size == 2) "I(${p.refDes})" else near?.let { pinNear(m, item, it) }?.let { "I(${p.refDes}:${it.v})" } ?: p.refDes }
    else -> null }
private fun pinNear(m: EditorModel, s: Item.Sym, at: Pt): TerminalId? = pinPositions(m.project.circuit, m.project.schematic, m.lib, m.sheet).filter { it.first.part == s.part }.minByOrNull { (_, p) -> hypot((p.x - at.x).toDouble(), (p.y - at.y).toDouble()) }?.first?.terminal
/** The name together with what a meter would show there now. */
fun branchSays(m: EditorModel, item: Item?, near: Pt?): String? { val n = branchName(m, item, near) ?: return null; val l = m.live; if (!l.running || m.sheet != Sheet.ROOT) return if (n == "V(0)") "V(0), ground" else n
    return when (item) { is Item.W -> { val v = m.netNames[item.id]?.let { x -> if (x == GROUND) 0.0 else l.volts(m.project.circuit.nets.values.firstOrNull { it.sheet == m.sheet && it.name == x }?.pins.orEmpty()) }; "$n = ${v?.let { Units.format(it, "V") } ?: "?"}" + (l.wire(item.id)?.takeIf { abs(it) > 1e-7 }?.let { ", ${Units.format(abs(it).toDouble(), "A")}" } ?: "") }
        is Item.Sym -> l.reading(item.part)?.let { r -> "$n" + (if (r.amps.isNaN()) "" else " = ${Units.format(r.amps, "A")}") + (if (r.volts.isNaN()) "" else ", ${Units.format(r.volts, "V")}") } ?: n
        else -> n } }

/** The running circuit on top of the drawing: voltages as colours, light and turning parts, and the current as marks that move. */
fun DrawScope.liveSheet(m: EditorModel, v: Viewport, c: Palette, face: android.graphics.Typeface?) { val l = m.live; if (!l.running || m.sheet != Sheet.ROOT) return; val look = l.look; val p = m.project; val s = v.scale; fun at(x: Double, y: Double) = Offset(v.px(x), v.py(y))
    val volts = if (!look.volts) null else { val seen = m.netNames.values.distinct().associateWith { l.glance(Names.node(it)) ?: 0.0 }; val top = max(1.0, seen.values.maxOfOrNull { abs(it) } ?: 1.0); { id: String -> voltage(seen[m.netNames[id]] ?: 0.0, top, c) } }
    val march = l.march.takeIf { look.flow }
    if (volts != null && march == null) for (w in p.schematic.wires) if (w.sheet == m.sheet) drawLine(volts(w.id), at(w.a.x.toDouble(), w.a.y.toDouble()), at(w.b.x.toDouble(), w.b.y.toDouble()), max(s * 0.34f, 3f), StrokeCap.Round)
    if (march != null) { l.beat; val box = v.box.grow(2.0); val wide = (s * 0.46f).coerceIn(4.dp.toPx(), 13.dp.toPx()); val f = march.flow
        fun vein(k: Int, shell: Color) = f.paths[k].takeIf { q -> box.meets(Box(q.minOf { it.x }.toDouble(), q.minOf { it.y }.toDouble(), q.maxOf { it.x }.toDouble(), q.maxOf { it.y }.toDouble())) }?.let { Vein(wide * 0.62f, 1f, shell, wide) }
        // Inside a symbol light would cover its signs, so it goes in at one end and comes out at the other.
        val bodies = Path(); val twoPins = f.tracks.through.mapTo(HashSet()) { it.first.part }; for (y in p.schematic.symbols) if (y.part in twoPins && y.sheet == m.sheet) { val b = m.draw.body(p, y); bodies.addRect(Rect(at(b.x0, b.y0), at(b.x1, b.y1))) }
        clipPath(bodies, ClipOp.Difference) { current(march, look, { at(it.x.toDouble(), it.y.toDouble()) }) { k -> f.tracks.lanes.getOrNull(k).let { lane -> vein(k, if (lane == null) c.symbol else lane.wires.firstOrNull()?.let { volts?.invoke(it.first) } ?: c.wire) } } } }
    if (look.parts) for (y in p.schematic.symbols) if (y.sheet == m.sheet) l.screens[y.part]?.let { s -> m.draw.unit(p, y)?.let(m.draw::screen)?.let { picture(s, m.draw.place(it, y.place), y.place.rot.mod(2) == 1, v) } }
    if (look.parts) for (y in p.schematic.symbols) { if (y.sheet != m.sheet) continue; val live = l.looks[y.part] ?: continue; val part = p.circuit.parts[y.part] ?: continue; val def = m.lib.of(p.circuit, part) ?: continue; val b = m.draw.body(p, y); val mid = at(b.cx, b.cy); val r = (max(b.w, b.h) * s / 2).toFloat()
        val lamp = light(def, live); if (lamp != null) { val (rgb, k) = lamp; val col = Color(0xFF000000.toInt() or rgb); drawCircle(Brush.radialGradient(listOf(col.copy(alpha = 0.85f * k), col.copy(alpha = 0.35f * k), Color.Transparent), mid, r * (1.5f + k)), r * (1.5f + k), mid)
            m.draw.unit(p, y)?.let { u -> drawIntoCanvas { cv -> val n = cv.nativeCanvas; n.save(); n.translate(v.ox, v.oy); n.scale(s / CanvasPen.U.toFloat(), s / CanvasPen.U.toFloat()); m.draw.symbol(u, y.place, CanvasPen(n, c, face, tint = lerp(c.symbol, col, 0.35f + 0.65f * k)), Ink.SELECTED, true); n.restore() } } }
        else if (live.keys.any { it != "heat" && it != "light" && it != "state" }) m.draw.unit(p, y)?.let { u -> val glow = Color(0xFF000000.toInt() or ledColour(def)); val turn = (live["turn"] ?: live["angle"])?.toDouble() ?: 0.0; val pens = HashMap<Color, CanvasPen>()
            drawIntoCanvas { cv -> val n = cv.nativeCanvas; n.save(); n.translate(v.ox, v.oy); n.scale(s / CanvasPen.U.toFloat(), s / CanvasPen.U.toFloat())
                m.draw.alive(u, y.place, turn) { name -> val k = live[name] ?: 0f; val col = when { name == "turn" || name == "angle" -> c.symbol; k <= 0f -> null; name == "sound" -> c.accent.copy(alpha = 0.3f + 0.7f * k); else -> glow.copy(alpha = 0.25f + 0.75f * k) }; col?.let { pens.getOrPut(it) { CanvasPen(n, c, face, tint = it) } } }; n.restore() } }
        live["heat"]?.let { h -> drawCircle(Brush.radialGradient(listOf(Color(0xFFE8501E).copy(alpha = 0.7f * h), Color.Transparent), mid, r * 1.7f), r * 1.7f, mid) } } }

/** What a display shows, on its symbol. It stays readable from the left or from below, however the symbol is turned. */
private fun DrawScope.picture(s: Screen, b: Box, upright: Boolean, v: Viewport) { val image = s.made as? android.graphics.Bitmap ?: android.graphics.Bitmap.createBitmap(s.argb, s.w, s.h, android.graphics.Bitmap.Config.ARGB_8888).also { s.made = it }; val x = v.px(b.cx); val y = v.py(b.cy); val w = (if (upright) b.h else b.w).toFloat() * v.scale / 2; val h = (if (upright) b.w else b.h).toFloat() * v.scale / 2
    val k = min(w / s.w, h / s.h * if (s.h == 1) 0.6f else 1f); val r = android.graphics.RectF(x - k * s.w, y - k * s.h, x + k * s.w, y + k * s.h)
    drawIntoCanvas { c -> val n = c.nativeCanvas; n.save(); if (upright) n.rotate(-90f, x, y); n.drawRect(x - w, y - h, x + w, y + h, android.graphics.Paint().apply { color = 0xFF101114.toInt() }); n.drawBitmap(image, null, r, android.graphics.Paint().apply { isFilterBitmap = k < 0.5f }); n.restore() } }

/** How a path is drawn: how wide its light is, how much of it can be seen, and the wire around it when that is not there already. */
class Vein(val width: Float, val alpha: Float, val shell: Color? = null, val outer: Float = 0f)
/** The current on its way inside the wires: pulses of light with a tail, balls or dashes. The wire is dark inside, so that they stand out in any colour. */
fun DrawScope.current(w: March, look: LiveLook, screen: (V3) -> Offset?, vein: (Int) -> Vein?) { val f = w.flow; /* Steps in a tail: fewer in a large circuit, to keep it smooth. */ val fade = (1000 / f.paths.size.coerceAtLeast(1)).coerceIn(6, 12); val tint = Color.hsl(look.hue.toFloat(), look.strength / 100f, 0.65f); val hot = lerp(tint, Color.White, 0.85f); val veins = f.paths.indices.map { if (f.paths[it].size < 2) null else vein(it) }
    fun Path.add(l: List<V3>) { l.mapNotNull(screen).takeIf { it.size > 1 }?.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
    fun line(p: Path, c: Color, wide: Float, cap: StrokeCap = StrokeCap.Round) = drawPath(p, c, style = Stroke(wide, cap = cap, join = StrokeJoin.Round))
    val whole = veins.mapIndexed { k, v -> v?.let { Path().apply { add(f.paths[k]) } } }
    // All shells before all insides, so that wires open into one another where they meet.
    veins.forEachIndexed { k, v -> v?.shell?.let { line(whole[k]!!, it, v.outer) } }
    veins.forEachIndexed { k, v -> if (v != null && v.alpha == 1f) line(whole[k]!!, v.shell?.let { lerp(it, Color.Black, if (it.luminance() > 0.3f) 0.62f else 0.3f) } ?: Color.Black.copy(alpha = 0.45f), v.width) }
    // Pieces that look the same are drawn together, as plain lines, which is the cheapest thing to draw: brightness, width in half pixels.
    val bits = HashMap<Triple<Int, Int, Float>, ArrayList<Offset>>(); val heads = HashMap<Float, Path>()
    veins.forEachIndexed { k, v -> if (v == null) return@forEachIndexed; val wide = (v.width * 2).roundToInt(); fun to(level: Int, l: List<V3>) { val out = bits.getOrPut(Triple(level, wide, v.alpha)) { ArrayList() }; var was: Offset? = null; for (p in l) { val o = screen(p); val b = was; if (o != null && b != null) { out += b; out += o }; was = o } }
        when (look.marks) {
            Marks.LIGHT -> { w.trails(k, 0.66f, fade) { j, l -> to(j, l) }; w.marks(k) { p, _ -> screen(p)?.let { heads.getOrPut(v.alpha) { Path() }.addOval(Rect(it, v.width * 0.36f)) } } }
            Marks.DASHES -> w.trails(k, 0.4f, 1) { _, l -> to(fade - 1, l) }
            Marks.BALLS -> w.marks(k) { p, _ -> screen(p)?.let { heads.getOrPut(v.alpha) { Path() }.addOval(Rect(it, v.width * 0.5f)) } } } }
    for ((key, p) in bits.entries.sortedBy { it.key.first }) { val (level, wide, a) = key; val t = (level + 0.5f) / fade; drawPoints(p, PointMode.Lines, tint.copy(alpha = 0.45f * t * a), wide * 0.5f, StrokeCap.Butt); drawPoints(p, PointMode.Lines, lerp(tint, hot, t * t * 0.8f).copy(alpha = t.pow(1.5f) * a), wide * 0.36f, if (look.marks == Marks.DASHES) StrokeCap.Round else StrokeCap.Butt) }
    for ((a, p) in heads) drawPath(p, (if (look.marks == Marks.BALLS) tint else hot).copy(alpha = a)) }

/** Grey at 0 V, orange above and blue below: a pair that colour-blind eyes tell apart. */
private fun voltage(x: Double, top: Double, c: Palette): Color { val k = (abs(x) / top).toFloat().coerceIn(0f, 1f).pow(0.6f); return lerp(c.pin.copy(alpha = 1f), if (x >= 0) Color(if (c.dark) 0xFFFF9A3D else 0xFFD95F02) else Color(if (c.dark) 0xFF56A8FF else 0xFF1F6FD6), k) }

/** Names for the nets that have none on the drawing, each on its longest wire, moved aside when it would cover another one. */
fun DrawScope.netPlates(m: EditorModel, v: Viewport, c: Palette, text: TextMeasurer, style: TextStyle) { val taken = ArrayList<Rect>(); val seen = m.project.schematic.labels.filter { it.sheet == m.sheet }.mapTo(HashSet()) { it.name.lowercase() }.apply { add(GROUND) }
    for (w in m.project.schematic.wires.filter { it.sheet == m.sheet }.sortedByDescending { abs(it.a.x - it.b.x) * 2 + abs(it.a.y - it.b.y) }) { val n = m.netNames[w.id] ?: continue; if (!seen.add(n.lowercase())) continue; val l = text.measure("V($n)", style.copy(color = c.net), maxLines = 1); val s = Size(l.size.width + 8.dp.toPx(), l.size.height + 2.dp.toPx()); val at = Offset(v.px((w.a.x + w.b.x) / 2.0), v.py((w.a.y + w.b.y) / 2.0)); val d = 3.dp.toPx()
        val r = listOf(Offset(-s.width / 2, -s.height - d), Offset(-s.width / 2, d), Offset(d * 2, -s.height / 2), Offset(-s.width - d * 2, -s.height / 2), Offset(-s.width / 2, -2 * s.height - 2 * d)).map { Rect(at + it, s) }.let { o -> o.firstOrNull { r -> taken.none(r::overlaps) } ?: return@let null } ?: continue
        taken += r; drawRoundRect(c.surface.copy(alpha = 0.85f), r.topLeft, r.size, CornerRadius(5.dp.toPx())); drawText(l, topLeft = r.topLeft + Offset(4.dp.toPx(), 1.dp.toPx())) } }

/** A small label on a plate above a point. */
fun DrawScope.plate(text: TextMeasurer, style: TextStyle, s: String, at: Offset, back: Color, ink: Color, lift: Dp) { val l = text.measure(s, style.copy(color = ink), maxLines = 1); val w = l.size.width; val h = l.size.height; val x = (at.x - w / 2f).coerceIn(8f, max(8f, size.width - w - 12f)); val up = at.y - lift.toPx() - h / 2f; val y = if (up < 4f) at.y + lift.toPx() - h / 2f else up
    drawRoundRect(back, Offset(x - 6.dp.toPx(), y - 3.dp.toPx()), Size(w + 12.dp.toPx(), h + 6.dp.toPx()), CornerRadius(7.dp.toPx())); drawText(l, topLeft = Offset(x, y)) }

/** How a running circuit is shown, in both views. */
@Composable fun LookPanel(look: LiveLook, set: (LiveLook) -> Unit) { val c = Bench.c
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp)) {
        Group("Current", "The marks show where current flows and which way. They move faster for more current, but on a stretched scale, so that a microampere and an ampere can be seen side by side. They are a picture, not a measurement.") {
            Item("Moving current", trailing = { Toggle(look.flow, "Moving current") { set(look.copy(flow = it)) } })
            if (look.flow) { Column(Modifier.padding(horizontal = Space.m, vertical = 8.dp), Arrangement.spacedBy(10.dp)) { Segmented(listOf(false to "From + to −", true to "Follow the electrons"), look.electrons, Modifier.fillMaxWidth()) { set(look.copy(electrons = it)) }; Segmented(listOf(Marks.LIGHT to "Light", Marks.BALLS to "Balls", Marks.DASHES to "Dashes"), look.marks, Modifier.fillMaxWidth()) { set(look.copy(marks = it)) }
                Row { Txt("Speed of the marks", Bench.t.small, c.ink2, Modifier.weight(1f)); Txt("${(look.pace * 100).roundToInt()}%", Bench.t.numberSmall) }; Slide((ln(look.pace / 0.2f) / ln(25f)), { set(look.copy(pace = 0.2f * 25f.pow(it))) }, "Speed of the marks")
                Knob("Colour", look.hue / 359f, rainbow, {}) { set(look.copy(hue = (it * 359).roundToInt())) }; Knob("Strength", look.strength / 100f, listOf(Color.White, Color.hsl(look.hue.toFloat(), 1f, 0.6f)), {}) { set(look.copy(strength = (it * 100).roundToInt())) }; Sample(look) } } }
        Group("Sound", "You hear the pitch the circuit makes, also when it runs slower than real time.") { Item("Buzzers and speakers", trailing = { Toggle(look.sound, "Sound of buzzers and speakers") { set(look.copy(sound = it)) } }) }
        Group("Parts and wires") { Item("Lights and moving parts", trailing = { Toggle(look.parts, "Lights and moving parts") { set(look.copy(parts = it)) } }); Divider(); Item("Colour the schematic's wires by voltage", about = "Orange above 0 V, blue below", trailing = { Toggle(look.volts, "Colour the wires by voltage") { set(look.copy(volts = it)) } }); Divider(); Item("Name every node in the schematic", trailing = { Toggle(look.names, "Name every node") { set(look.copy(names = it)) } }) } } }

/** A piece of wire that wears the choice while it is being made. */
@Composable private fun Sample(look: LiveLook) { val c = Bench.c; val now by rememberUpdatedState(look); val march = remember { March(Flow(Tracks(listOf(Lane(0, 1, listOf(V3(0f, 0f, 0f), V3(48f, 0f, 0f)), 1.0)), emptyList(), emptyList())), 3f).apply { step(floatArrayOf(0.01f), 0.02f, 1f) } }; var beat by remember { mutableIntStateOf(0) }; val still = Bench.motion.reduced
    LaunchedEffect(still) { var was = withFrameNanos { it }; while (!still) withFrameNanos { march.step(floatArrayOf(0.01f), ((it - was) / 1e9f).coerceIn(0f, 0.1f), now.pace * if (now.electrons) -1 else 1); was = it; beat++ } }
    Canvas(Modifier.fillMaxWidth().height(28.dp)) { beat; val s = size.width / 50f; current(march, look, { Offset((it.x + 1) * s, size.height / 2) }) { Vein(8.dp.toPx(), 1f, c.wire, 13.dp.toPx()) } } }

/** The instruments on the drawing: their probes sit on wires and pins of the main sheet. */
@Stable class SheetLeads(private val m: EditorModel) : bench.app.board.Leads {
    override val live get() = m.live; override val project get() = m.project; override val placing get() = (m.tool as? Tool.Touch)?.probe; override val ask get() = "Tap a wire or a pin"
    /** The pin or the net under a probe. */
    override fun where(id: String): String? { val at = project.sheetProbe(id) ?: return null; pinPositions(project.circuit, project.schematic, m.lib, Sheet.ROOT).firstOrNull { it.second == at }?.let { (p, _) -> return "${project.circuit.parts[p.part]?.refDes} pin ${p.terminal.v}" }
        val w = project.schematic.wires.firstOrNull { it.sheet == Sheet.ROOT && it.contains(at) }; val l = project.schematic.labels.firstOrNull { it.sheet == Sheet.ROOT && it.at == at }; return w?.let { m.draw.wireNets(project, Sheet.ROOT)[it.id] }?.let { project.circuit.nets[it] }?.let { "V(${it.name})" } ?: l?.name ?: "nothing" }
    override fun pick(id: String?) { if (id != null && m.sheet != Sheet.ROOT) m.open(Sheet.ROOT); m.choose(if (id == null) Tool.Select else Tool.Touch(id)) }
    override fun remove(id: String) { m.edit("Take a probe away") { it.sheetProbe(id, null) }; if (placing == id) pick(null) }
    /** Puts a probe on the nearest thing it can touch. A part means its nearest pin. */
    fun put(id: String, x: Double, y: Double, item: Item?): Boolean { val g = m.snap(x, y, 1.6); fun far(p: Pt) = hypot(p.x - x, p.y - y)
        val at = if (m.connects(g)) g else when (item) { is Item.Sym -> pinPositions(project.circuit, project.schematic, m.lib, m.sheet).filter { it.first.part == item.part }.minByOrNull { far(it.second) }?.second
            is Item.W -> project.schematic.wires.firstOrNull { it.id == item.id }?.let { w -> val n = max(abs(w.b.x - w.a.x), abs(w.b.y - w.a.y)); (0..n).map { Pt(w.a.x + (w.b.x - w.a.x) * it / n, w.a.y + (w.b.y - w.a.y) * it / n) }.filter(w::contains).minByOrNull(::far) }; else -> null }
        if (at == null) { m.message = "Put the probe on a wire or a pin"; return false }; m.edit("Place a probe") { it.sheetProbe(id, at) }
        // Voltage needs both, so the second one follows at once.
        pick(if (id == "RED" && project.sheetProbe("BLACK") == null && live.meterMode != bench.app.board.MeterMode.AMPS) "BLACK" else null); return true }
    /** Red on the first pin of a part, black on its last. */
    fun across(part: PartId) { val pins = pinPositions(project.circuit, project.schematic, m.lib, Sheet.ROOT).filter { it.first.part == part }; if (pins.size < 2) return; val t = m.lib.of(project.circuit, project.circuit.parts.getValue(part))?.terminals.orEmpty(); val s = pins.sortedBy { t.indexOf(it.first.terminal) }; m.edit("Measure a part") { it.sheetProbe("RED", s.first().second).sheetProbe("BLACK", s.last().second) }; open(true) }
    fun open(meter: Boolean = false) { m.instruments = true; m.showResults = true; if (meter) m.meterWanted = true }
    /** The probe whose handle is under a finger. */
    fun held(o: Offset, v: Viewport, reach: Float, long: Float): String? = if (m.sheet != Sheet.ROOT) null else project.schematic.probes.map { it.id to (Offset(v.px(it.at.x.toDouble()), v.py(it.at.y.toDouble())) + handle(it.id) * long * 0.72f - o).getDistance() }.filter { it.second < reach }.minByOrNull { it.second }?.first
}
/** Which way a probe leans, so that two on one point stay apart. */
private fun handle(id: String): Offset { val a = (-70f + 28f * PROBES.keys.indexOf(id).let { if (id == "BLACK") -2 else if (id == "RED") 0 else it + 1 }) * PI.toFloat() / 180; return Offset(cos(a), sin(a)) }
/** The probes on the drawing: a metal tip, a coloured grip, and a name. */
fun DrawScope.sheetProbes(m: EditorModel, v: Viewport, c: Palette, text: TextMeasurer, style: TextStyle, moving: Pair<String, Offset>?) { if (m.sheet != Sheet.ROOT) return
    for (id in PROBES.keys) { val at = if (moving?.first == id) moving.second else m.project.sheetProbe(id)?.let { Offset(v.px(it.x.toDouble()), v.py(it.y.toDouble())) } ?: continue; val d = handle(id); val l = PEN.toPx(); val col = Color(0xFF000000.toInt() or PROBES.getValue(id)); val edge = if (c.dark) Color.White.copy(alpha = 0.7f) else Color.Black.copy(alpha = 0.45f)
        drawLine(edge, at, at + d * l * 0.45f, 3.dp.toPx(), StrokeCap.Round); drawLine(edge, at + d * l * 0.42f, at + d * l, 13.dp.toPx(), StrokeCap.Round); drawLine(col, at + d * l * 0.42f, at + d * l, 10.dp.toPx(), StrokeCap.Round); drawCircle(col, 3.5.dp.toPx(), at)
        if (id.startsWith("CH") || id == "GND") { val t = text.measure(if (id == "GND") "G" else id.drop(2), style.copy(color = Color.Black)); drawText(t, topLeft = at + d * l * 0.72f - Offset(t.size.width / 2f, t.size.height / 2f)) } } }
val PEN = 46.dp
