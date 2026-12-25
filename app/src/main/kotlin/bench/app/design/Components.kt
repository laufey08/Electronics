package bench.app.design

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import bench.model.Units
import kotlinx.coroutines.launch
import kotlin.math.*

@Composable fun Txt(text: String, style: TextStyle = Bench.t.body, color: Color = Bench.c.ink, modifier: Modifier = Modifier, max: Int = Int.MAX_VALUE, align: TextAlign? = null) =
    BasicText(text, modifier, style.copy(color = color, textAlign = align ?: TextAlign.Unspecified), maxLines = max, overflow = TextOverflow.Ellipsis)

private val glyphPaths = HashMap<Glyph, Path>()
private fun Glyph.shape() = glyphPaths.getOrPut(this) { PathParser().parsePathString(path).toPath() }
@Composable fun GlyphIcon(g: Glyph, tint: Color = Bench.c.ink, size: Dp = 22.dp, modifier: Modifier = Modifier, fill: Boolean = false) = Canvas(modifier.size(size)) {
    scale(this.size.width / 24f, Offset.Zero) { if (fill) drawPath(g.shape(), tint); drawPath(g.shape(), tint, style = Stroke(1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round)) } }

/** Press feedback shared by everything tappable: the surface sinks slightly and springs back. */
@Composable fun Modifier.press(source: InteractionSource, by: Float = 0.96f): Modifier { val down by source.collectIsPressedAsState(); val s by animateFloatAsState(if (down) by else 1f, Bench.motion.quick(), label = "press"); return graphicsLayer { scaleX = s; scaleY = s } }
@Composable private fun Modifier.focusRing(source: InteractionSource, shape: Shape): Modifier { val f by source.collectIsFocusedAsState(); return if (f) border(2.dp, Bench.c.accent, shape) else this }

@Composable fun IconBtn(g: Glyph, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, on: Boolean = false, tint: Color? = null, fill: Boolean = false, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }; val shape = RoundedCornerShape(Round.group); val h = Bench.haptics
    Box(modifier.size(Space.touch).press(src, 0.9f).clip(shape).background(if (on) Bench.c.accent.copy(alpha = 0.16f) else Color.Transparent).focusRing(src, shape)
        .clickable(src, null, enabled, label, Role.Button) { h.tick(); onClick() }.semantics { contentDescription = label; if (on) selected = true }, Alignment.Center) {
        GlyphIcon(g, (tint ?: if (on) Bench.c.accent else Bench.c.ink).copy(alpha = if (enabled) 1f else 0.32f), fill = fill) }
}

enum class Btn { FILLED, TINTED, PLAIN, DANGER }
@Composable fun Button(text: String, modifier: Modifier = Modifier, kind: Btn = Btn.FILLED, glyph: Glyph? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }; val shape = RoundedCornerShape(Round.group); val c = Bench.c; val h = Bench.haptics
    val (back, front) = when (kind) { Btn.FILLED -> c.accent to c.onAccent; Btn.TINTED -> c.accent.copy(alpha = 0.14f) to c.accent; Btn.PLAIN -> Color.Transparent to c.accent; Btn.DANGER -> c.danger.copy(alpha = 0.14f) to c.danger }
    Row(modifier.heightIn(min = Space.touch).press(src).clip(shape).background(back.copy(alpha = back.alpha * if (enabled) 1f else 0.4f)).focusRing(src, shape).clickable(src, null, enabled, role = Role.Button) { h.tick(); onClick() }.padding(horizontal = Space.l, vertical = Space.m),
        Arrangement.spacedBy(Space.s, Alignment.CenterHorizontally), Alignment.CenterVertically) { val f = front.copy(alpha = if (enabled) 1f else 0.5f); if (glyph != null) GlyphIcon(glyph, f, 20.dp); Txt(text, Bench.t.head, f, max = 2, align = TextAlign.Center) }
}

/** A group of controls floating over the mat. */
@Composable fun FloatBar(modifier: Modifier = Modifier, vertical: Boolean = false, content: @Composable () -> Unit) {
    val m = modifier.shadow(10.dp, RoundedCornerShape(Round.bar), ambientColor = Color(0x33001512), spotColor = Color(0x33001512)).clip(RoundedCornerShape(Round.bar)).background(Bench.c.surface.copy(alpha = 0.96f)).border(0.5.dp, Bench.c.line, RoundedCornerShape(Round.bar))
        .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }.padding(3.dp)
    if (vertical) Column(m, horizontalAlignment = Alignment.CenterHorizontally) { content() } else Row(m, verticalAlignment = Alignment.CenterVertically) { content() }
}
@Composable fun BarGap(vertical: Boolean = false) = Box(if (vertical) Modifier.padding(vertical = 4.dp).size(26.dp, 1.dp).background(Bench.c.line) else Modifier.padding(horizontal = 4.dp).size(1.dp, 26.dp).background(Bench.c.line))

@Composable fun <T> Segmented(options: List<Pair<T, String>>, selected: T, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    val i = options.indexOfFirst { it.first == selected }.coerceAtLeast(0); val at by animateFloatAsState(i.toFloat(), Bench.motion.quick(), label = "segment"); val c = Bench.c; val h = Bench.haptics
    // With large letters the words can need more room than there is. Then the row moves sideways, and what is chosen comes into view.
    var off by remember { mutableFloatStateOf(0f) }; var over by remember { mutableIntStateOf(0) }; var place by remember { mutableStateOf(0..0) }; LaunchedEffect(place, over) { off = (place.first + (place.last - place.first - over) / 2f).coerceIn(0f, over.toFloat()) }
    Layout({
        Box(Modifier.padding(3.dp).clip(RoundedCornerShape(Round.chip)).background(if (c.dark) Color(0xFF50635F) else c.surface))
        options.forEach { (v, label) -> Box(Modifier.heightIn(min = 40.dp).selectable(v == selected, interactionSource = null, indication = null, role = Role.Tab) { if (v != selected) { h.tick(); onSelect(v) } }.padding(horizontal = Space.m), Alignment.Center) { Txt(label, Bench.t.smallStrong, if (v == selected) c.ink else c.ink2, max = 1) } }
    }, modifier.clip(RoundedCornerShape(13.dp)).background(c.field).scrollable(rememberScrollableState { d -> val was = off; off = (off - d).coerceIn(0f, over.toFloat()); was - off }, Orientation.Horizontal, over > 0)) { m, k ->
        // All alike where there is room, else each as wide as its word, so that no word is cut off before there is no other way.
        val want = m.drop(1).map { it.maxIntrinsicWidth(40) }; val n = options.size; val each = want.max(); val w = if (!k.hasBoundedWidth || each * n <= k.maxWidth) IntArray(n) { max(each, k.minWidth / n) } else { val spare = (k.maxWidth - want.sum()).toFloat() / n; IntArray(n) { if (spare >= 0) (want[it] + spare).toInt() else want[it] } }
        val left = IntArray(n + 1); for (q in 0 until n) left[q + 1] = left[q] + w[q]
        val items = m.drop(1).mapIndexed { q, x -> x.measure(Constraints(w[q], w[q], 0, k.maxHeight)) }; val hgt = items.maxOf { it.height }; val p = at.coerceIn(0f, n - 1f); val a = p.toInt(); val b = min(a + 1, n - 1); fun mix(x: Int, y: Int) = (x + (y - x) * (p - a)).roundToInt()
        val thumb = m[0].measure(Constraints.fixed(mix(w[a], w[b]), hgt))
        val shown = if (k.hasBoundedWidth) min(left[n], k.maxWidth) else left[n]; over = left[n] - shown; place = left[i]..left[i + 1]
        layout(shown, hgt) { val o = off.roundToInt(); thumb.place(mix(left[a], left[b]) - o, 0); items.forEachIndexed { q, x -> x.place(left[q] - o, (hgt - x.height) / 2) } }
    }
}

@Composable fun Toggle(on: Boolean, label: String, onChange: (Boolean) -> Unit) {
    val p by animateFloatAsState(if (on) 1f else 0f, Bench.motion.quick(), label = "toggle"); val c = Bench.c; val h = Bench.haptics
    Box(Modifier.size(56.dp, Space.touch).toggleable(on, null, null, role = Role.Switch) { h.tick(); onChange(it) }.semantics { contentDescription = label }, Alignment.Center) {
        Canvas(Modifier.size(50.dp, 30.dp)) { drawRoundRect(lerp(if (c.dark) c.line else Color(0xFFB9C6C2), c.accent, p), cornerRadius = CornerRadius(size.height / 2)); drawCircle(if (c.dark && on) c.onAccent else Color.White, size.height / 2 - 3.dp.toPx(), Offset(size.height / 2 + p * (size.width - size.height), size.height / 2)) } }
}

/** Grouped list, as in a settings screen. */
@Composable fun Group(title: String? = null, note: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(modifier.fillMaxWidth()) {
    if (title != null) Txt(title, Bench.t.smallStrong, Bench.c.ink2, Modifier.padding(start = Space.l, bottom = 6.dp).semantics { heading() })
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Round.group)).background(Bench.c.group), content = content)
    if (note != null) Txt(note, Bench.t.small, Bench.c.ink2, Modifier.padding(start = Space.l, top = 6.dp, end = Space.l)) }
@Composable fun Divider(start: Dp = Space.l) = Box(Modifier.fillMaxWidth().padding(start = start).height(0.5.dp).background(Bench.c.line))
@Composable fun Item(title: String, modifier: Modifier = Modifier, about: String? = null, value: String? = null, glyph: Glyph? = null, tint: Color? = null, chevron: Boolean = false, onClick: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().heightIn(min = 52.dp).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).semantics(mergeDescendants = onClick != null) {}.padding(start = Space.l, end = Space.m, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(Space.m), Alignment.CenterVertically) {
        if (glyph != null) GlyphIcon(glyph, tint ?: Bench.c.accent)
        Column(Modifier.weight(1f)) { Txt(title, Bench.t.body, tint ?: Bench.c.ink); if (about != null) Txt(about, Bench.t.small, Bench.c.ink2) }
        if (value != null) Txt(value, Bench.t.number, Bench.c.ink2, Modifier.widthIn(max = 200.dp), 2, TextAlign.End)
        trailing?.invoke(); if (chevron) GlyphIcon(Glyph.CHEVRON_RIGHT, Bench.c.ink2, 18.dp) }
}

@Composable fun Field(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, hint: String = "", error: Boolean = false, glyph: Glyph? = null, keyboard: KeyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done), lines: Int = 1, style: TextStyle = Bench.t.body, onDone: () -> Unit = {}, onFocus: (Boolean) -> Unit = {}, trailing: (@Composable () -> Unit)? = null) {
    val c = Bench.c; var focus by remember { mutableStateOf(false) }; val fm = LocalFocusManager.current
    BasicTextField(value, onChange, modifier.heightIn(min = Space.touch).onFocusChanged { if (focus != it.isFocused) { focus = it.isFocused; onFocus(it.isFocused) } }.semantics { contentDescription = label }, textStyle = style.copy(color = c.ink), singleLine = lines == 1, minLines = if (lines == 1) 1 else 2, maxLines = lines,
        keyboardOptions = keyboard, keyboardActions = KeyboardActions(onAny = { fm.clearFocus(); onDone() }), cursorBrush = SolidColor(c.accent)) { inner ->
        Row(Modifier.clip(RoundedCornerShape(12.dp)).background(c.field).then(if (error) Modifier.border(1.5.dp, c.danger, RoundedCornerShape(12.dp)) else if (focus) Modifier.border(1.5.dp, c.accent, RoundedCornerShape(12.dp)) else Modifier).padding(start = Space.m, end = if (trailing == null) Space.m else 2.dp).heightIn(min = Space.touch), Arrangement.spacedBy(Space.s), Alignment.CenterVertically) {
            if (glyph != null) GlyphIcon(glyph, c.ink2, 18.dp); Box(Modifier.weight(1f).padding(vertical = 10.dp)) { if (value.isEmpty()) Txt(hint, style, c.ink2, max = lines); inner() }; trailing?.invoke() } }
}

@Composable fun Chip(text: String, on: Boolean = false, glyph: Glyph? = null, onClick: (() -> Unit)? = null) {
    val c = Bench.c; val src = remember { MutableInteractionSource() }
    Box(Modifier.heightIn(min = if (onClick == null) 24.dp else Space.touch).then(if (onClick != null) Modifier.press(src).selectable(on, src, null, role = Role.Button, onClick = onClick) else Modifier), Alignment.Center) {
        Row(Modifier.clip(CircleShape).background(if (on) c.accent else c.field).padding(horizontal = if (onClick == null) 9.dp else 14.dp, vertical = if (onClick == null) 3.dp else 8.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) { if (glyph != null) GlyphIcon(glyph, if (on) c.onAccent else c.ink2, 14.dp); Txt(text, Bench.t.smallStrong, if (on) c.onAccent else c.ink2, max = 1) } }
}

/** A number that opens the keypad. Always equally wide, so that nothing beside it moves while the number changes. */
@Composable fun NumberBox(text: String, label: String, onClick: () -> Unit) { val src = remember { MutableInteractionSource() }
    Box(Modifier.size(88.dp, Space.touch).press(src).clickable(src, null, onClickLabel = label, role = Role.Button, onClick = onClick), Alignment.Center) { Box(Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(10.dp)).background(Bench.c.field).border(1.dp, Bench.c.line, RoundedCornerShape(10.dp)).padding(horizontal = 6.dp), Alignment.Center) { Txt(text, Bench.t.numberSmall, Bench.c.ink, max = 1) } } }

@Composable fun Slide(value: Float, onChange: (Float) -> Unit, label: String, modifier: Modifier = Modifier, steps: Int = 0, track: List<Color>? = null, onDone: () -> Unit = {}) {
    val c = Bench.c; var w by remember { mutableIntStateOf(1) }; val change by rememberUpdatedState(onChange); val done by rememberUpdatedState(onDone)
    fun at(x: Float, pad: Float): Float { val f = ((x - pad) / (w - 2 * pad)).coerceIn(0f, 1f); return if (steps > 0) (f * steps).roundToInt() / steps.toFloat() else f }
    Canvas(modifier.fillMaxWidth().height(Space.touch).onSizeChanged { w = it.width }.pointerInput(steps) { val pad = 14.dp.toPx(); detectTapGestures { change(at(it.x, pad)); done() } }.pointerInput(steps) { val pad = 14.dp.toPx(); detectHorizontalDragGestures(onDragEnd = { done() }) { p, _ -> p.consume(); change(at(p.position.x, pad)) } }
        .semantics { contentDescription = label; progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f, steps); setProgress { change(it.coerceIn(0f, 1f)); done(); true } }) {
        val pad = 14.dp.toPx(); val x = pad + value.coerceIn(0f, 1f) * (size.width - 2 * pad); val y = size.height / 2; val t = 4.dp.toPx()
        if (track != null) drawLine(Brush.horizontalGradient(track, pad, size.width - pad), Offset(pad, y), Offset(size.width - pad, y), 10.dp.toPx(), StrokeCap.Round)
        else { drawLine(c.line, Offset(pad, y), Offset(size.width - pad, y), t, StrokeCap.Round); drawLine(c.accent, Offset(pad, y), Offset(x, y), t, StrokeCap.Round) }
        drawCircle(c.accent, 12.dp.toPx(), Offset(x, y)); drawCircle(if (c.dark) c.onAccent else Color.White, 9.dp.toPx(), Offset(x, y)) }
}

class MenuItem(val label: String, val glyph: Glyph? = null, val danger: Boolean = false, val enabled: Boolean = true, val act: () -> Unit)
/** Context menu that grows out of the point that was pressed. */
@Composable fun ContextMenu(at: IntOffset?, items: List<MenuItem>, title: String? = null, onClose: () -> Unit) {
    if (at == null || items.isEmpty()) return
    val grow = remember(at) { Animatable(0.7f) }; val spec = Bench.motion.quick<Float>(); LaunchedEffect(at) { grow.animateTo(1f, spec) }
    var origin by remember { mutableStateOf(TransformOrigin(0f, 0f)) }
    val pos = remember(at) { object : PopupPositionProvider { override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = anchorBounds.left + at.x; val y = anchorBounds.top + at.y; val left = x + popupContentSize.width > windowSize.width - 8; val up = y + popupContentSize.height > windowSize.height - 8
        origin = TransformOrigin(if (left) 1f else 0f, if (up) 1f else 0f); return IntOffset((if (left) x - popupContentSize.width else x).coerceAtLeast(8), (if (up) y - popupContentSize.height else y).coerceAtLeast(8)) } } }
    Popup(pos, onClose, PopupProperties(focusable = true)) {
        Column(Modifier.padding(4.dp).graphicsLayer { scaleX = grow.value; scaleY = grow.value; alpha = ((grow.value - 0.7f) / 0.2f).coerceIn(0f, 1f); transformOrigin = origin }.shadow(16.dp, RoundedCornerShape(Round.bar)).clip(RoundedCornerShape(Round.bar)).background(Bench.c.surface).width(IntrinsicSize.Max).widthIn(min = 220.dp, max = 320.dp).heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
            if (title != null) Txt(title, Bench.t.smallStrong, Bench.c.ink2, Modifier.padding(start = Space.l, top = Space.m, bottom = 2.dp, end = Space.l), 1)
            items.forEachIndexed { i, it -> if (i > 0) Divider(); val col = (if (it.danger) Bench.c.danger else Bench.c.ink).copy(alpha = if (it.enabled) 1f else 0.35f)
                Row(Modifier.fillMaxWidth().heightIn(min = Space.touch).clickable(it.enabled, role = Role.Button) { onClose(); it.act() }.padding(horizontal = Space.l), Arrangement.spacedBy(Space.l), Alignment.CenterVertically) { Txt(it.label, Bench.t.body, col, Modifier.weight(1f), 1); if (it.glyph != null) GlyphIcon(it.glyph, col, 20.dp) } } } }
}

/** Bottom sheet that follows the finger, can be caught mid-flight, and closes on a downward flick. */
@Composable fun Sheet(open: Boolean, title: String, onClose: () -> Unit, tall: Float = 0.62f, /** Off when what lies behind is what is being changed. */ dim: Boolean = true, action: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val y = remember { Animatable(1f) }; val scope = rememberCoroutineScope(); val spec = Bench.motion.settle<Float>(); var alive by remember { mutableStateOf(open) }
    LaunchedEffect(open) { if (open) { alive = true; y.animateTo(0f, spec) } else { y.animateTo(1f, spec); alive = false } }
    if (!alive && !open) return
    androidx.activity.compose.BackHandler(open, onClose)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val full = with(LocalDensity.current) { maxHeight.toPx() } * tall
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1 - y.value.coerceIn(0f, 1f) }.background(if (dim) Color(0x59000F0D) else Color.Transparent).pointerInput(Unit) { detectTapGestures { onClose() } }.semantics { contentDescription = "Close"; onClick { onClose(); true } })
        Column(Modifier.align(Alignment.BottomCenter).widthIn(max = 720.dp).fillMaxWidth().heightIn(max = maxHeight * tall).graphicsLayer { translationY = y.value.coerceAtLeast(-0.03f) * full }.clip(RoundedCornerShape(Round.sheet, Round.sheet, 0.dp, 0.dp)).background(Bench.c.surface).pointerInput(Unit) { detectTapGestures { } }.imePadding().navigationBarsPadding()) {
            Column(Modifier.fillMaxWidth().draggable(rememberDraggableState { d -> scope.launch { y.snapTo((y.value + d / full).coerceAtLeast(0f)) } }, Orientation.Vertical, onDragStopped = { v -> if (y.value > 0.35f || v > 1400) onClose() else y.animateTo(0f, spec, v / full) })) {
                Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp).size(38.dp, 5.dp).clip(CircleShape).background(Bench.c.line))
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = Space.s, top = 2.dp), verticalAlignment = Alignment.CenterVertically) { Txt(title, Bench.t.title, modifier = Modifier.weight(1f).semantics { heading() }, max = 1); action?.invoke(); IconBtn(Glyph.X, "Close", onClick = onClose) } }
            content() } }
}

/** A question that needs an answer before carrying on. It scrolls when large letters or a low screen leave no room. */
@Composable fun Ask(title: String, text: String, onClose: () -> Unit, buttons: @Composable ColumnScope.() -> Unit) = Dialog(onClose) {
    Column(Modifier.widthIn(max = 400.dp).clip(RoundedCornerShape(Round.sheet)).background(Bench.c.surface).verticalScroll(rememberScrollState()).padding(Space.xl), Arrangement.spacedBy(Space.m)) { Txt(title, Bench.t.title, modifier = Modifier.semantics { heading() }); if (text.isNotEmpty()) Txt(text, Bench.t.body, Bench.c.ink2); buttons() } }

/** Engineering keypad: digits plus the size letters, with the value it will be read as shown in words. */
@Composable fun Keypad(value: String, onChange: (String) -> Unit, unit: String, onDone: () -> Unit, modifier: Modifier = Modifier, /** Buttons to the next value that is sold, for resistors and the like. */ series: Boolean = true) {
    val h = Bench.haptics; val c = Bench.c
    // Every key types text that means the same to SPICE, so "Meg" can never be confused with milli.
    val keys = listOf("7", "8", "9", "p", "n", "4", "5", "6", "µ", "m", "1", "2", "3", "k", "Meg", ".", "0", "−", "e", "⌫")
    val names = mapOf("p" to "pico", "n" to "nano", "µ" to "micro", "m" to "milli", "k" to "kilo", "Meg" to "mega", "⌫" to "Delete", "−" to "minus", "e" to "times ten to the")
    Column(modifier, Arrangement.spacedBy(6.dp)) {
        keys.chunked(5).forEach { row -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) { row.forEach { k -> val src = remember { MutableInteractionSource() }; val digit = k[0].isDigit() || k == "."
            Column(Modifier.weight(1f).height(52.dp).press(src, 0.92f).clip(RoundedCornerShape(12.dp)).background(if (digit) c.field else c.accent.copy(alpha = 0.13f)).combinedClickable(src, null, role = Role.Button, onLongClick = { if (k == "⌫") { h.hold(); onChange("") } }) { h.tick()
                onChange(when (k) { "⌫" -> if (value.endsWith("Meg")) value.dropLast(3) else value.dropLast(1); "−" -> if (value.endsWith("e")) "$value-" else if (value.startsWith("-")) value.drop(1) else "-$value"
                    in setOf("p", "n", "µ", "m", "k", "Meg") -> value.trimEnd { it.isLetter() } + k; else -> value + k }) }.semantics { contentDescription = names[k] ?: k }, Arrangement.Center, Alignment.CenterHorizontally) { Txt(k, Bench.t.title, if (digit) c.ink else c.accent) } } } }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { if (series) { Button("Lower", Modifier.weight(1f), Btn.TINTED) { onChange(Preferred.step(value, -1)) }; Button("Higher", Modifier.weight(1f), Btn.TINTED) { onChange(Preferred.step(value, 1)) } }; Button("Done", Modifier.weight(1f), onClick = onDone) }
    }
}

/** The E12 series: the values parts are actually sold in. */
object Preferred {
    private val e12 = listOf(1.0, 1.2, 1.5, 1.8, 2.2, 2.7, 3.3, 3.9, 4.7, 5.6, 6.8, 8.2)
    fun step(text: String, dir: Int): String {
        val v = Units.parse(text)?.value ?: return text; if (v <= 0) return text
        val d = floor(log10(v)).toInt(); val all = (d - 1..d + 1).flatMap { p -> e12.map { exact(it, p) } }
        return Units.format(if (dir > 0) all.first { it > v * 1.0001 } else all.last { it < v * 0.9999 })
    }
    private fun exact(m: Double, p: Int) = "${m}e$p".toDouble()
}
