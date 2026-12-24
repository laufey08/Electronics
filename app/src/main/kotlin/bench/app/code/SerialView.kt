package bench.app.code

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.unit.*
import bench.app.Export
import bench.app.board.LiveBench
import bench.app.design.*
import bench.firmware.SerialLog
import bench.model.*
import bench.sim.Chips

private enum class Ending(val label: String, val s: String) { LINE("New line", "\n"), BOTH("Return and new line", "\r\n"), RETURN("Return", "\r"), NONE("Nothing", "") }

/** The serial port as text or as curves, and a line to type into. */
@Composable fun SerialView(live: LiveBench, part: Part, modifier: Modifier) = Column(modifier) {
    val heard = live.heard; val log = live.log(part.refDes); var plot by remember { mutableStateOf(false) }; var typed by remember { mutableStateOf("") }; var end by remember { mutableStateOf(Ending.LINE) }; var menu by remember { mutableStateOf<IntOffset?>(null) }; val context = LocalContext.current; val on = live.running
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.s), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { Segmented(listOf(false to "Text", true to "Curves"), plot) { plot = it }; Spacer(Modifier.weight(1f)); IconBtn(Glyph.SHARE_2, "Share what was received", enabled = log.lines.isNotEmpty()) { Export.share(context, "serial.txt", "text/plain", log.all().toByteArray()) }; IconBtn(Glyph.TRASH, "Clear") { live.clear(part.refDes) } }
    Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = Space.s).background(Bench.c.group, androidx.compose.foundation.shape.RoundedCornerShape(Round.group))) {
        if (log.lines.isEmpty() && log.open.isEmpty()) Txt(if (!live.on) "Run the circuit to hear from the chip." else "Nothing has arrived yet. The program sends with Serial.begin(9600) and Serial.println(…).", Bench.t.body, Bench.c.ink2, Modifier.padding(Space.l))
        else if (plot) Curves(log, heard, Modifier.fillMaxSize()) else Lines(log, heard) }
    Row(Modifier.fillMaxWidth().padding(Space.s), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { val send = { if (on) { live.tell(Chips.type(part.refDes, (typed + end.s).toByteArray())); typed = "" } }
        Field(typed, { typed = it.take(500) }, "Text to send", Modifier.weight(1f), if (on) "Send to ${part.refDes}" else "Run the circuit first", style = MONO, onDone = send); Box { IconBtn(Glyph.CORNER_DOWN_RIGHT, "What follows the text: ${end.label.lowercase()}") { menu = IntOffset(0, -200) }; ContextMenu(menu, Ending.entries.map { e -> MenuItem(e.label, if (e == end) Glyph.CHECK else null) { end = e } }, "After the text comes") { menu = null } }; Button("Send", enabled = on, onClick = send) } }

@Composable private fun Lines(log: SerialLog, heard: Int) { val at = rememberLazyListState(); val all = remember(heard) { log.lines.map { it.text } + listOf(log.open).filter { it.isNotEmpty() } }
    // Follows the newest line unless somebody is reading further up.
    var follow by remember { mutableStateOf(true) }; LaunchedEffect(at.isScrollInProgress) { if (!at.isScrollInProgress) follow = !at.canScrollForward }; LaunchedEffect(heard) { if (follow && all.isNotEmpty()) at.scrollToItem(all.size - 1) }
    SelectionContainer { LazyColumn(Modifier.fillMaxSize().semantics { contentDescription = "Received text" }, at, contentPadding = PaddingValues(Space.m)) { items(all.size) { i -> Txt(all[i].ifEmpty { " " }, MONO) } } } }

@Composable private fun Curves(log: SerialLog, heard: Int, modifier: Modifier) { val c = Bench.c; val text = rememberTextMeasurer(); val small = Bench.t.numberSmall
    val rows = remember(heard) { log.rows.toList() }; val names = remember(heard) { log.names.toList() }; if (rows.isEmpty()) { Txt("There are no numbers in the text yet. Print them in one line, for example temp:21.5 light:300", Bench.t.body, c.ink2, Modifier.padding(Space.l)); return }
    Column(modifier.padding(Space.m)) { @OptIn(ExperimentalLayoutApi::class) FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) { names.forEachIndexed { i, n -> val v = rows.lastOrNull { i < it.size && !it[i].isNaN() }?.get(i); Txt("$n ${v?.let { Units.format(it) } ?: ""}", Bench.t.smallStrong.copy(fontFeatureSettings = "tnum"), c.traces[i % c.traces.size]) } }
        Canvas(Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp).semantics { contentDescription = "Curves of " + names.joinToString() }) { val v = rows.flatMap { r -> r.filter { !it.isNaN() } }; var lo = v.min(); var hi = v.max(); if (hi - lo < 1e-9) { lo -= 1; hi += 1 }; val left = 48.dp.toPx(); val pad = 8.dp.toPx(); val n = maxOf(rows.size, 50); fun x(i: Int) = left + (size.width - left) * i / (n - 1)
            fun y(a: Double) = (pad + (size.height - 2 * pad) * (1 - (a - lo) / (hi - lo))).toFloat()
            for (k in 0..4) { val a = lo + (hi - lo) * k / 4; drawLine(c.line, Offset(left, y(a)), Offset(size.width, y(a)), 1f); val t = text.measure(Units.format(a, "", 3), small.copy(color = c.ink2, fontSize = 11.sp)); drawText(t, topLeft = Offset(left - t.size.width - 6.dp.toPx(), y(a) - t.size.height / 2)) }
            for (s in names.indices) { val p = Path(); var pen = false; rows.forEachIndexed { i, r -> val a = r.getOrElse(s) { Double.NaN }; if (!a.isNaN()) { if (pen) p.lineTo(x(i), y(a)) else p.moveTo(x(i), y(a)); pen = true } }; drawPath(p, c.traces[s % c.traces.size], style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)) } } } }
