package bench.app.pcb

import android.graphics.Paint
import android.graphics.Path
import android.graphics.Picture
import androidx.compose.animation.core.snap
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import bench.app.Export
import bench.app.design.*
import bench.app.editor.Viewport
import bench.pcb.*
import kotlinx.coroutines.*

/** A file as it was read back. */
private class Back(val file: Made, val seen: Seen?, val bad: String?, val colour: Color, val order: Int) { val picture: Picture? = seen?.let { s -> Picture().apply { val c = beginRecording(1, 1); val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colour.toArgb() }; fun f(v: Long) = v / 1000f
    for (x in s.pieces) c.drawPath(Path().apply { fillType = Path.FillType.EVEN_ODD; x.rings.forEach { r -> r.forEachIndexed { i, n -> if (i == 0) moveTo(f(n.x), f(n.y)) else lineTo(f(n.x), f(n.y)) }; close() } }, p)
    for (h in s.holes) { val a = h.core.first(); val b = h.core.last(); p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = f(h.r * 2); if (a == b) { p.style = Paint.Style.FILL; c.drawCircle(f(a.x), f(a.y), f(h.r), p) } else c.drawLine(f(a.x), f(a.y), f(b.x), f(b.y), p) }; endRecording() } } }
private fun back(f: Made): Back { val drill = f.name.endsWith(".drl"); val colour = Layer.entries.firstOrNull { it.label == f.label }?.tint ?: when { drill -> Color(0xFFF4F6F2); f.label.endsWith("printing") -> Color(0xFFE9EDE8); f.label.endsWith("openings") -> Color(0xFF59B37C); f.label.endsWith("paste") -> Color(0xFF9FA8A5); else -> Color(0xFFE6D27A) }
    val order = when { drill -> 9; f.label == "Board edge" -> 8; f.label.endsWith("printing") -> 7; f.label.endsWith("paste") -> 6; f.label.endsWith("openings") -> 5; f.label == Layer.FRONT.label -> 4; f.label == Layer.BACK.label -> 1; else -> 2 }
    return try { Back(f, if (drill) readDrill(f.text) else readGerber(f.text), null, colour, order) } catch (e: BadGerber) { Back(f, null, e.message, colour, order) } }

/** The files for the maker. The picture is drawn only from what was read back, never from the board. */
@Composable fun FilesView(p: PcbModel, onClose: () -> Unit) { val c = Bench.c; val context = LocalContext.current; val scope = rememberCoroutineScope(); var files by remember { mutableStateOf<List<Made>?>(null) }; var back by remember { mutableStateOf<List<Back>>(emptyList()) }; var off by remember { mutableStateOf<List<String>?>(null) }
    var shown by remember { mutableStateOf(emptySet<String>()) }; var ask by remember { mutableStateOf<(() -> Unit)?>(null) }; val mains = p.faults.firstOrNull { it.key == "LOOK:mains" }; val dens = LocalDensity.current.density; val v = remember { Viewport(dens) }
    LaunchedEffect(Unit) { val b = p.full?.takeIf { p.fresh } ?: return@LaunchedEffect onClose(); try { val f = withContext(Dispatchers.Default) { b.files() }; val r = withContext(Dispatchers.Default) { f.filter { !it.name.endsWith(".csv") }.map(::back).sortedBy { it.order } }; val d = withContext(Dispatchers.Default) { b.compare(f) }; files = f; back = r; off = d
            shown = r.filter { it.order in listOf(1, 2, 4, 8, 9) }.mapTo(HashSet()) { it.file.name } } catch (e: CancellationException) { throw e } catch (e: Exception) { p.m.message = "The files could not be made: ${e.message}"; onClose() } }
    val ready = off?.isEmpty() == true; val name = p.project.name
    fun send(ext: String, mime: String, f: () -> ByteArray) { val go: () -> Unit = { scope.launch { try { val b = withContext(Dispatchers.Default) { f() }; Export.share(context, "$name$ext", mime, b) } catch (e: Exception) { p.m.message = "This could not be made: ${e.message}" } } }; if (mains != null) ask = go else go() }
    androidx.activity.compose.BackHandler(onBack = onClose)
    val list = @Composable { Column(Modifier.verticalScroll(rememberScrollState()).padding(Space.m).padding(bottom = 24.dp), Arrangement.spacedBy(Space.l)) { val d = off
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(Round.group)).background((if (d == null) c.ink2 else if (d.isEmpty()) c.accent else c.danger).copy(alpha = 0.13f)).padding(Space.m).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(Space.m)) { GlyphIcon(if (d == null) Glyph.TIMER else if (d.isEmpty()) Glyph.CHECK else Glyph.CIRCLE_X, if (d?.isEmpty() == false) c.danger else c.accent)
            Column { Txt(if (d == null) "Writing and reading back" else if (d.isEmpty()) "The files match your board" else "The files differ from your board", Bench.t.head); Txt(if (d == null) "One moment." else if (d.isEmpty()) "Read back, every layer of copper has the shape it has here, and every pad is joined to the same pads as in your circuit." else d.take(8).joinToString("\n"), Bench.t.small, c.ink2) } }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Button("Files for the maker (ZIP)", Modifier.fillMaxWidth(), glyph = Glyph.SHARE_2, enabled = ready) { send("-board.zip", "application/zip") { files!!.zip() } }
            Button("Paper at 1:1 (PDF)", Modifier.fillMaxWidth(), Btn.TINTED, Glyph.PRINTER, enabled = ready) { val b = p.full; if (b != null) send("-board.pdf", "application/pdf") { b.pages().pdf() } }
            Button("Solid shape for CAD (STEP)", Modifier.fillMaxWidth(), Btn.TINTED, Glyph.BOX, enabled = ready) { val b = p.full; if (b != null) send(".step", "model/step") { b.step().toByteArray() } }
            Button("Drawings (SVG)", Modifier.fillMaxWidth(), Btn.TINTED, Glyph.IMAGE, enabled = ready) { val b = p.full; if (b != null) send("-drawings.zip", "application/zip") { b.pages().map { g -> Made(g.title.replace(Regex("[^A-Za-z0-9]+"), "_").trim('_') + ".svg", g.title, g.svg()) }.zip() } } }
        if (back.isNotEmpty()) Group("What the files say", "Drawn from the files alone. Turn layers on and off to compare them.") { back.reversed().forEachIndexed { i, b -> if (i > 0) Divider(); val on = b.file.name in shown; Item(b.file.label, about = b.bad ?: b.file.name, trailing = { Box(Modifier.size(14.dp).clip(CircleShape).background(b.colour).border(1.dp, c.line, CircleShape)); if (b.picture != null) IconBtn(Glyph.EYE, (if (on) "Hide " else "Show ") + b.file.label.lowercase(), on = on) { shown = if (on) shown - b.file.name else shown + b.file.name } }) } }
        files?.filter { it.name.endsWith(".csv") }?.let { l -> Group("Lists in the ZIP") { l.forEachIndexed { i, f -> if (i > 0) Divider(); Item(f.label, about = f.name, trailing = { IconBtn(Glyph.SHARE_2, "Share ${f.label.lowercase()}") { Export.share(context, f.name, "text/csv", f.bytes) } }) } } } } }
    val view = @Composable { m: Modifier -> val picture = remember(back, shown) { back.filter { it.file.name in shown }.mapNotNull { it.picture } }
        LaunchedEffect(back, v.size) { val o = p.layout.outline; if (back.isNotEmpty() && v.size != IntSize.Zero && o.isNotEmpty()) { v.inset = Rect(24f, 24f, 24f, 24f); v.show(bench.schematic.Box(o.minOf { it.x }.mm(), o.minOf { it.y }.mm(), o.maxOf { it.x }.mm(), o.maxOf { it.y }.mm()), snap(), 22f * dens) } }
        Canvas(m.clip(RoundedCornerShape(Round.bar)).background(Color(0xFF14231F)).onSizeChanged { v.size = it }.pointerInput(Unit) { detectTransformGestures { at, pan, zoom, _ -> v.zoom(zoom, at); v.ox += pan.x; v.oy += pan.y } }.semantics { contentDescription = "Picture of ${shown.size} files" }) { val u = v.scale / 1000f; drawIntoCanvas { k -> val n = k.nativeCanvas; n.save(); n.translate(v.ox, v.oy); n.scale(u, u); picture.forEach { it.draw(n) }; n.restore() } } }
    BoxWithConstraints(Modifier.fillMaxSize().background(c.mat).pointerInput(Unit) { detectTapGestures {} }.safeDrawingPadding()) { Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { FloatBar { IconBtn(Glyph.CHEVRON_LEFT, "Back to the board", onClick = onClose) }; Txt("Files for the maker", Bench.t.title, modifier = Modifier.semantics { heading() }) }
        if (this@BoxWithConstraints.maxWidth >= 720.dp) Row(Modifier.fillMaxSize().padding(12.dp), Arrangement.spacedBy(12.dp)) { Box(Modifier.width(330.dp).fillMaxHeight().clip(RoundedCornerShape(Round.bar)).background(c.surface)) { list() }; view(Modifier.weight(1f).fillMaxHeight()) }
        else Column(Modifier.fillMaxSize().padding(12.dp), Arrangement.spacedBy(12.dp)) { view(Modifier.fillMaxWidth().weight(0.8f)); Box(Modifier.fillMaxWidth().weight(1.2f).clip(RoundedCornerShape(Round.bar)).background(c.surface)) { list() } } } }
    ask?.let { go -> Ask("This circuit can kill", (mains?.say ?: "") + ". The files are for study, or for someone who is trained for such work.", { ask = null }) { Button("Share them anyway", Modifier.fillMaxWidth(), Btn.DANGER) { ask = null; go() }; Button("Cancel", Modifier.fillMaxWidth(), Btn.PLAIN) { ask = null } } } }
