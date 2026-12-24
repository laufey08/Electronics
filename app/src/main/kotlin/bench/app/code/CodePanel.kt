package bench.app.code

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.*
import bench.app.*
import bench.app.board.LiveBench
import bench.app.design.*
import bench.app.editor.*
import bench.app.wave.DockButton
import bench.firmware.*
import bench.firmware.Target
import bench.firmware.Ink
import bench.model.*
import kotlinx.coroutines.launch

/** Letters of equal width, so that columns line up. */
val MONO = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, lineHeight = 21.sp, platformStyle = PlatformTextStyle(includeFontPadding = false), lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None))

/** The program of a microcontroller: writing it, talking with it, looking inside. Stands where the results would. */
@Composable fun CodePanel(m: EditorModel, live: LiveBench, modifier: Modifier, bar: Modifier, dock: Dock, sides: Boolean, onDock: (Dock) -> Unit, onClose: () -> Unit) {
    val k = m.code; val part = k.part; LaunchedEffect(m.project.firmware, part?.id) { k.refresh() }; LaunchedEffect(part?.id) { part?.let { k.learn(it.id) } }; DisposableEffect(k) { onDispose { k.keep() } }
    // Letters typed here are never meant for the drawing behind.
    Column(modifier.background(Bench.c.surface).onKeyEvent { it.key != Key.Escape && it.key != Key.Back }) {
        Row(bar.fillMaxWidth().padding(horizontal = Space.s, vertical = 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Segmented(CodeTab.entries.map { it to it.label }, k.tab, Modifier.widthIn(max = 330.dp)) { k.tab = it } }; DockButton(dock, sides, onDock); IconBtn(Glyph.X, "Close the program", onClick = onClose) }
        if (part == null) { Txt("There is no microcontroller in this circuit. Add an Arduino or a bare chip from the library, under Microcontrollers.", Bench.t.body, Bench.c.ink2, Modifier.padding(Space.l)); return@Column }
        val at = k.standing(part, live)
        when (k.tab) { CodeTab.CODE -> Writing(m, k, part, live, at); CodeTab.SERIAL -> SerialView(live, part, Modifier.weight(1f)); CodeTab.CHIP -> Inside(k, live, part, Modifier.weight(1f)) }
    }
}

@Composable private fun ColumnScope.Writing(m: EditorModel, k: CodeModel, part: Part, live: LiveBench, at: Pair<String, Int>?) {
    val files = k.files(part.id); val f = k.firmware(part.id); val field = remember { FocusRequester() }
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.s), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Who(m, k, part, Modifier.weight(1f)); IconBtn(Glyph.CHECK, "Check for mistakes", enabled = !k.busy && files.isNotEmpty()) { k.check() }
        Button(if (k.busy) "Working…" else "Upload", glyph = Glyph.UPLOAD, enabled = !k.busy && files.isNotEmpty()) { k.upload(live) }; More(m, k, part) }
    if (files.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Space.m), Arrangement.spacedBy(6.dp)) { files.forEach { x -> Chip(x.name, x.name == k.file) { k.open(x.name) } } }
    if (at != null) { LaunchedEffect(at) { k.go(at.first, at.second) }
        Row(Modifier.fillMaxWidth().background(Bench.c.select.copy(alpha = 0.14f)).padding(start = Space.l, end = Space.s), verticalAlignment = Alignment.CenterVertically) { Txt("Stands still before line ${at.second}", Bench.t.smallStrong, modifier = Modifier.weight(1f)); IconBtn(Glyph.STEP_FORWARD, "Run to the next line") { k.step(part, live) }; IconBtn(Glyph.PLAY, "Go on", tint = Bench.c.accent, fill = true) { k.goOn(part, live) } } }
    k.find?.let { Finder(k, it) }
    if (files.isEmpty()) Column(Modifier.weight(1f).padding(Space.l), Arrangement.spacedBy(Space.m)) { Txt("${f?.name} runs on this chip. A HEX file holds only the finished program, not the text it was made from.", Bench.t.body, Bench.c.ink2); Button("Write a new program", kind = Btn.TINTED, glyph = Glyph.PENCIL) { k.start("sketch", Sample.EMPTY) } }
    else Editor(k, part, at, field, Modifier.weight(1f))
    if (files.isNotEmpty() && WindowInsets.isImeVisible) Keys(k)
    Said(k, f)
}

/** Which chip the panel is about. */
@Composable private fun Who(m: EditorModel, k: CodeModel, part: Part, modifier: Modifier) { var menu by remember { mutableStateOf<IntOffset?>(null) }; val c = k.target(part)?.chip; val many = k.parts.size > 1; val name = m.lib.of(m.project.circuit, part)?.name ?: ""
    Box(modifier) { Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(Round.group)).then(if (many) Modifier.clickable(onClickLabel = "Choose another chip") { menu = IntOffset(0, 48) } else Modifier).padding(horizontal = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Column(Modifier.weight(1f, false)) { Txt(part.refDes, Bench.t.head, max = 1); Txt(if (name.startsWith("AT")) name else "$name, ${c?.title}", Bench.t.small, Bench.c.ink2, max = 1) }; if (many) GlyphIcon(Glyph.CHEVRON_DOWN, Bench.c.ink2, 16.dp) }
        ContextMenu(menu, k.parts.map { p -> MenuItem("${p.refDes}  ${m.lib.of(m.project.circuit, p)?.name}", if (p.id == part.id) Glyph.CHECK else null) { k.show(p.id) } }, "Program for") { menu = null } } }

private enum class Ask2 { EXAMPLES, NEW, RENAME, DELETE }
@OptIn(ExperimentalLayoutApi::class) @Composable private fun More(m: EditorModel, k: CodeModel, part: Part) { var menu by remember { mutableStateOf<IntOffset?>(null) }; var ask by remember { mutableStateOf<Ask2?>(null) }; val c = LocalContext.current; val scope = rememberCoroutineScope(); val f = k.firmware(part.id)
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) scope.launch { try { val (n, b) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Export.read(c, uri, 3_000_000) }; k.import(n, b) } catch (e: Exception) { m.message = e.message ?: "The file could not be read" } } }
    Box { IconBtn(Glyph.ELLIPSIS, "More for this program") { menu = IntOffset(0, 48) }
        ContextMenu(menu, buildList { add(MenuItem("Examples", Glyph.BOOK_OPEN) { ask = Ask2.EXAMPLES }); add(MenuItem("Open a file (.ino, .h, .cpp, .hex)", Glyph.FILE_INPUT) { pick.launch("*/*") }); if (k.file.isNotEmpty()) { add(MenuItem("Find", Glyph.SEARCH) { k.find = k.find ?: "" }); add(MenuItem("Lines as comment, on or off", Glyph.HASH) { k.comment() })
            add(MenuItem("Stop at this line, on or off", Glyph.CIRCLE_DOT) { k.mark(Typing.line(k.value.text, k.value.selection.start)) }); add(MenuItem("New file", Glyph.FILE_PLUS) { ask = Ask2.NEW }); if (!k.main) { add(MenuItem("Rename ${k.file}", Glyph.PENCIL) { ask = Ask2.RENAME }); add(MenuItem("Delete ${k.file}", Glyph.TRASH, danger = true) { k.remove() }) }
            add(MenuItem("Share ${k.file}", Glyph.SHARE_2) { k.keep(); Export.share(c, k.file, "text/plain", k.value.text.toByteArray()) }) }; if (f != null && f.hex.isNotBlank()) add(MenuItem("Share the finished program (.hex)", Glyph.SHARE_2) { Export.share(c, f.name.substringBeforeLast('.') + ".hex", "application/octet-stream", f.hex.toByteArray()) }) }) { menu = null } }
    when (ask) { null, Ask2.DELETE -> {}
        Ask2.EXAMPLES -> Ask("Examples", "They take the place of the program that is here now. Undo brings it back.", { ask = null }) { LazyColumn(Modifier.heightIn(max = 420.dp).clip(RoundedCornerShape(Round.group)).background(Bench.c.group)) { items(Sample.forChip(k.target(part)!!.chip.id)) { s -> Item(s.title, about = s.about, onClick = { ask = null; k.start(s.id, s.text) }); Divider() } } }
        Ask2.NEW, Ask2.RENAME -> { val old = if (ask == Ask2.NEW) "" else k.file; var t by remember(ask) { mutableStateOf(old.ifEmpty { "part.h" }) }; var bad by remember(ask) { mutableStateOf<String?>(null) }; val done = { val e = if (t == old) null else k.wrong(t, part.id); if (e == null) { if (old.isEmpty()) k.add(t) else if (t != old) k.rename(t); ask = null } else bad = e }
            Ask(if (old.isEmpty()) "New file" else "Rename the file", "Use a .h file with #include \"name.h\". Every .cpp file is a part of the program by itself.", { ask = null }) { Field(t, { t = it; bad = null }, "Name of the file", Modifier.fillMaxWidth(), error = bad != null, onDone = done); bad?.let { Txt(it, Bench.t.small, Bench.c.danger) }; Button("Save", Modifier.fillMaxWidth(), onClick = done) } } } }

@Composable private fun Finder(k: CodeModel, what: String) { val hits = remember(k.value.text, what) { Typing.find(k.value.text, what) }; var n by remember(what) { mutableIntStateOf(-1) }; val fr = remember { FocusRequester() }; LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
    fun to(i: Int) { if (hits.isEmpty()) return; n = (i + hits.size) % hits.size; k.look = Typing.line(k.value.text, hits[n]) to (k.look?.second ?: 0) + 1; k.type(k.value.copy(selection = TextRange(hits[n], hits[n] + what.length))) }
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.s, vertical = 4.dp), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) { Field(what, { k.find = it }, "Find in the program", Modifier.weight(1f).focusRequester(fr), "Find", glyph = Glyph.SEARCH, onDone = { to(n + 1) }); Txt(if (what.isEmpty()) "" else if (hits.isEmpty()) "None" else if (n < 0) "${hits.size}" else "${n + 1} of ${hits.size}", Bench.t.numberSmall, Bench.c.ink2, Modifier.padding(horizontal = 6.dp))
        IconBtn(Glyph.CHEVRON_UP, "The one before", enabled = hits.isNotEmpty()) { to(if (n < 0) hits.size - 1 else n - 1) }; IconBtn(Glyph.CHEVRON_DOWN, "The next one", enabled = hits.isNotEmpty()) { to(n + 1) }; IconBtn(Glyph.X, "Close the search") { k.find = null } } }

@Composable private fun colours(): Map<Ink, Color> { val c = Bench.c; return remember(c) { mapOf(Ink.WORD to c.accent, Ink.TYPE to c.net, Ink.CALL to c.pin, Ink.NUMBER to c.traces[1], Ink.TEXT to c.traces[3], Ink.COMMENT to c.ink2, Ink.HASH to c.warn) } }

/** The text itself, with line numbers that take breakpoints. */
@Composable private fun Editor(k: CodeModel, part: Part, at: Pair<String, Int>?, field: FocusRequester, modifier: Modifier) {
    val c = Bench.c; val d = LocalDensity.current; val up = rememberScrollState(); val side = rememberScrollState(); var laid by remember { mutableStateOf<TextLayoutResult?>(null) }; val ink = colours(); val text = k.value.text
    val paint = remember(ink) { VisualTransformation { t -> TransformedText(AnnotatedString(t.text, Typing.spans(t.text).map { AnnotatedString.Range(SpanStyle(ink[it.ink]!!), it.from, it.to) }), OffsetMapping.Identity) } }
    val wrong = k.problems.filter { it.file == k.file }; val marks = k.marks(part.id, k.file); val hits = remember(text, k.find) { k.find?.let { w -> Typing.find(text, w).map { it to it + w.length } }.orEmpty() }; val here = at?.takeIf { it.first == k.file }?.second
    LaunchedEffect(k.look) { val l = k.look ?: return@LaunchedEffect; val r = laid?.takeIf { l.first - 1 < it.lineCount } ?: return@LaunchedEffect; val y = r.getLineTop(l.first - 1); if (y < up.value || y > up.value + up.viewportSize * 0.8f) up.animateScrollTo((y - up.viewportSize / 3f).toInt().coerceAtLeast(0)) }
    val number = rememberTextMeasurer(); val lines = remember(text) { text.count { it == '\n' } + 1 }; val wide = with(d) { MONO.fontSize.toDp() } * 0.62f * maxOf(2, lines.toString().length) + 30.dp
    fun DrawScope.row(n: Int, col: Color) { val r = laid ?: return; if (n < 1 || n > r.lineCount) return; drawRect(col, Offset(0f, r.getLineTop(n - 1)), Size(size.width, r.getLineBottom(n - 1) - r.getLineTop(n - 1))) }
    BoxWithConstraints(modifier.fillMaxWidth().background(c.group)) { val tall = maxHeight; val broad = maxWidth
        Row(Modifier.fillMaxSize().verticalScroll(up).padding(vertical = 8.dp)) {
            val numbers = c.ink2; val red = c.danger; val amber = c.warn; val stand = c.select; val paper = c.surface
            Canvas(Modifier.width(wide).height(with(d) { (laid?.size?.height ?: 0).toDp() }).semantics { contentDescription = "Line numbers. Tap one to stop the program there" }.pointerInput(Unit) { detectTapGestures { o -> laid?.let { k.mark(it.getLineForVerticalPosition(o.y) + 1) } } }) { val r = laid ?: return@Canvas
                val first = r.getLineForVerticalPosition(up.value.toFloat()); val last = r.getLineForVerticalPosition(up.value + up.viewportSize.toFloat())
                for (i in first..minOf(last, r.lineCount - 1)) { val y = (r.getLineTop(i) + r.getLineBottom(i)) / 2; val p = wrong.firstOrNull { it.line == i + 1 }; if (i + 1 in marks) drawCircle(red, 5.dp.toPx(), Offset(11.dp.toPx(), y)); if (i + 1 == here) drawPath(Path().apply { val x = (if (i + 1 in marks) 8.5.dp else 5.dp).toPx(); val s = (if (i + 1 in marks) 3.dp else 5.dp).toPx(); moveTo(x, y - s); lineTo(x + 2.2f * s, y); lineTo(x, y + s); close() }, if (i + 1 in marks) paper else stand)
                    val t = number.measure("${i + 1}", MONO.copy(fontSize = 12.sp, color = if (p == null) numbers else if (p.warning) amber else red)); drawText(t, topLeft = Offset(size.width - 10.dp.toPx() - t.size.width, y - t.size.height / 2)) } }
            BasicTextField(k.value, k::type, Modifier.weight(1f).horizontalScroll(side).widthIn(min = broad - wide).heightIn(min = tall - 16.dp).focusRequester(field).padding(end = 24.dp).semantics { contentDescription = "Program" }.onPreviewKeyEvent { e -> if (e.type != KeyEventType.KeyDown) false else when { e.key == Key.Tab && !e.isShiftPressed -> { k.insert("  "); true }; e.isCtrlPressed && e.key == Key.Slash -> { k.comment(); true }; e.isCtrlPressed && e.key == Key.F -> { k.find = k.find ?: ""; true }; e.isCtrlPressed && e.key == Key.S -> { k.check(); true }; else -> false } }
                .drawBehind { row(Typing.line(text, k.value.selection.start), c.line.copy(alpha = 0.35f)); for (p in wrong) row(p.line, (if (p.warning) amber else red).copy(alpha = 0.13f)); if (here != null) row(here, stand.copy(alpha = 0.2f)); laid?.let { r -> if (r.layoutInput.text.length == text.length) for ((a, b) in hits) drawPath(r.getPathForRange(a, b), stand.copy(alpha = 0.3f)) } },
                textStyle = MONO.copy(color = c.ink), keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Ascii, ImeAction.None), cursorBrush = SolidColor(c.accent), visualTransformation = paint, onTextLayout = { laid = it }) } } }

/** Signs that are hard to reach on a tablet's keyboard. */
@Composable private fun Keys(k: CodeModel) = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 2.dp), Arrangement.spacedBy(4.dp)) { for ((s, n) in keys) Box(Modifier.size(44.dp, 48.dp).clip(RoundedCornerShape(10.dp)).focusProperties { canFocus = false }.clickable(onClickLabel = n) { k.insert(s) }.semantics { contentDescription = n }, Alignment.Center) { Box(Modifier.fillMaxWidth().height(38.dp).clip(RoundedCornerShape(10.dp)).background(Bench.c.field), Alignment.Center) { Txt(if (s == "  ") "tab" else s, if (s == "  ") Bench.t.small else MONO.copy(fontSize = 16.sp), Bench.c.ink) } } }
private val keys = listOf("  " to "Indent", "{" to "Opening brace", "}" to "Closing brace", "(" to "Opening bracket", ")" to "Closing bracket", ";" to "Semicolon", "=" to "Equals", "\"" to "Quote", "'" to "Apostrophe", "<" to "Less", ">" to "Greater", "[" to "Opening square bracket", "]" to "Closing square bracket", "#" to "Hash", "/" to "Slash", "*" to "Star", "+" to "Plus", "-" to "Minus", "!" to "Not", "&" to "And", "|" to "Or", "_" to "Underscore", "%" to "Percent")

/** What the compiler said. */
@Composable private fun Said(k: CodeModel, f: Firmware?) { val p = k.problems; val s = k.says; if (p.isEmpty() && s == null && !(f?.stale == true && f.hex.isNotBlank())) return
    Column(Modifier.fillMaxWidth().heightIn(max = 170.dp).verticalScroll(rememberScrollState()).semantics { liveRegion = LiveRegionMode.Polite }) {
        for (x in p.take(50)) Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(onClickLabel = "Show this line") { k.go(x.file, x.line) }.padding(horizontal = Space.m, vertical = 6.dp), Arrangement.spacedBy(8.dp)) { GlyphIcon(if (x.warning) Glyph.TRIANGLE_EXCLAMATION_POINT else Glyph.CIRCLE_X, if (x.warning) Bench.c.warn else Bench.c.danger, 18.dp); Txt("${if (x.file == k.file) "Line" else "${x.file}, line"} ${x.line}: ${x.text}", Bench.t.small) }
        if (s != null) Row(Modifier.padding(horizontal = Space.m, vertical = 8.dp), Arrangement.spacedBy(8.dp)) { GlyphIcon(Glyph.CHECK, Bench.c.accent, 18.dp); Txt(s, Bench.t.small) }
        else if (p.isEmpty()) Txt("Changed since the last upload. The chip still runs the old program.", Bench.t.small, Bench.c.ink2, Modifier.padding(horizontal = Space.m, vertical = 8.dp)) } }
