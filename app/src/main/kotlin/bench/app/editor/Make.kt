package bench.app.editor

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import bench.app.*
import bench.app.design.*
import bench.app.wave.*
import bench.model.*
import bench.schematic.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import kotlin.math.*

/** A part from the figures in its datasheet: what is typed on top, what the finished model does with it below. */
@Composable internal fun ColumnScope.MakePart(m: EditorModel) { var at by rememberSaveable { mutableStateOf("npn") }; val k = PartMaker.KINDS.first { it.id == at }; val scope = rememberCoroutineScope(); val mine by m.s.myParts.collectAsState()
    var name by rememberSaveable { mutableStateOf("") }; var typed by rememberSaveable(at) { mutableStateOf(emptyMap<String, String>()) }; val bodies = remember(at) { m.s.maker.bodies(k) }; var body by rememberSaveable(at) { mutableIntStateOf(0) }
    var test by remember(at) { mutableStateOf<Result<Tested>?>(null) }; LaunchedEffect(at, typed) { delay(if (test == null) 0 else 500); test = withContext(Dispatchers.IO) { m.s.queue.withLock { runCatching { m.s.maker.test(k, typed) } } }.also { r -> r.exceptionOrNull()?.let { if (it is CancellationException) throw it } } }
    Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()).padding(horizontal = Space.l, vertical = Space.s), Arrangement.spacedBy(Space.m)) {
        Txt("Type the figures from the datasheet. BENCH builds a model from them, measures it in its simulator, and shows both side by side.", Bench.t.body, Bench.c.ink2)
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { PartMaker.KINDS.forEach { x -> Chip(x.title.substringBefore(','), x.id == at) { at = x.id } } }
        if ("without signs" in k.title) Txt("Write all figures without their minus signs.", Bench.t.small, Bench.c.ink2)
        Txt("Name", Bench.t.small, Bench.c.ink2); Field(name, { name = it.take(60) }, "Name", Modifier.fillMaxWidth(), "BC550")
        if (bodies.size > 1) { Txt("Body and order of its pins", Bench.t.small, Bench.c.ink2); Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { bodies.forEachIndexed { i, b -> Chip("${b.pkg}  ${if (b.order.count { it == ' ' } > 3) "" else b.order}".trim(), body == i) { body = i } } } }
        k.figures.forEach { f -> val v = typed[f.key] ?: f.start; val x = Units.parse(v); Txt(f.label + if (f.need) "" else ", may stay empty", Bench.t.small, Bench.c.ink2)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m)) { Field(v, { typed = typed + (f.key to it) }, f.label, Modifier.weight(1f), if (f.need) "" else "not given", error = x == null && (f.need || v.isNotBlank())); Txt(if (v.isBlank()) "" else x?.let { Units.format(it.value, f.unit) } ?: "not a number", Bench.t.numberSmall, if (x == null) Bench.c.danger else Bench.c.ink2, Modifier.width(92.dp), 1) } }
        val r = test; r?.exceptionOrNull()?.let { Txt(it.message ?: "The simulator could not work with these figures", Bench.t.body, Bench.c.danger) }
        r?.getOrNull()?.let { t -> t.family?.let { f -> Txt(f.title, Bench.t.head, modifier = Modifier.semantics { heading() }); FamilyPlot(f, Modifier.fillMaxWidth().height(230.dp)); Txt("Lay it beside the same picture in the datasheet." + if (f.points.isNotEmpty()) " The dots are the figures you typed." else "", Bench.t.small, Bench.c.ink2) }
            Group("Measured in the simulator", "Figures that are missing here are used as they are, without a measurement.", Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { t.proofs.forEachIndexed { i, p -> if (i > 0) Divider(); val e = p.error; Item(p.label, about = "Datasheet ${Units.format(p.wanted, p.unit)}" + if (e == null) "" else if (abs(e) < 0.5) ", the same" else ", %.1f %% %s".format(abs(e), if (e > 0) "more" else "less"), value = p.got?.let { Units.format(it, p.unit) } ?: "not reached") } } }
        val taken = mine.any { it.name.equals(name.trim(), true) }; if (taken) Txt("You already have a part with this name", Bench.t.small, Bench.c.danger)
        Button("Save to my parts", Modifier.fillMaxWidth(), glyph = Glyph.STAR, enabled = name.isNotBlank() && !taken && r?.isSuccess == true) { scope.launch { try { val p = m.s.maker.build(k, bodies[body.coerceIn(bodies.indices)], name, typed, m.s.newId()); m.s.keep(p); m.learn = null; m.message = "Saved ${p.name} to My parts" } catch (e: Exception) { if (e is CancellationException) throw e; m.message = "The part could not be saved: ${e.message}" } } }
        Txt("A model like this is as good as its figures. It knows typical behaviour, not the spread between two parts of one type.", Bench.t.small, Bench.c.ink2) } }

@Composable private fun FamilyPlot(f: Family, modifier: Modifier) { val c = Bench.c; val face = Export.face(LocalContext.current)
    Canvas(modifier.semantics { contentDescription = f.title }) { val d = density; val xs = f.curves.flatMap { listOf(it.x.min(), it.x.max()) } + f.points.map { it.first }; val ys = f.curves.flatMap { listOf(it.y.min(), it.y.max()) } + f.points.map { it.second }; val room = (ys.max() - ys.min()).coerceAtLeast(1e-15) * 0.06; val x0 = xs.min(); val x1 = xs.max().let { if (it > x0) it else x0 + 1 }
        val p = PaneFrame(64 * d, 8 * d, size.width - (if (f.curves.size > 2) 62 else 14) * d, size.height - 24 * d, x0, x1, ys.min() - room, ys.max() + room, f.logX, false)
        drawIntoCanvas { val ink = CanvasInk(it.nativeCanvas, face); PlotDraw.pane(ink, p, emptyList(), c, d, f.xUnit, f.yUnit, true, null, null)
            ink.clip(p.left, p.top, p.right, p.bottom) { f.curves.forEach { q -> val l = FloatArray(q.x.size * 2); for (i in q.x.indices) { l[2 * i] = p.px(q.x[i]); l[2 * i + 1] = p.py(q.y[i]) }; ink.poly(l, l.size, c.traces[0], 2f * d, null) } }
            if (f.curves.size > 2) f.curves.forEach { q -> ink.text(p.right + 6 * d, p.py(q.y.last()), q.label, c.ink2, 11f * d, -1) } }
        f.points.forEach { (x, y) -> val o = androidx.compose.ui.geometry.Offset(p.px(x), p.py(y)); drawCircle(c.surface, 5.5f * d, o); drawCircle(c.accent, 4 * d, o) } } }

/** What could take the place of a part, with everything that is not the same. */
@Composable internal fun ColumnScope.Alike(m: EditorModel, id: PartId) { val part = m.project.circuit.parts[id] ?: return; val d = m.s.library.find(part.definition) ?: return; val l = remember(d) { Similar(m.s.library).of(d) }
    Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()).padding(horizontal = Space.l, vertical = Space.s), Arrangement.spacedBy(Space.m)) {
        Txt(if (l.isEmpty()) "BENCH knows no other part with these pins and figures near ${d.name}." else "These have the same pins as ${d.name} (${part.refDes}), nearest first. The figures are typical ones, so compare the datasheets before you buy.", Bench.t.body, Bench.c.ink2)
        l.forEach { x -> Group(x.def.name, x.def.description) { x.unlike.forEachIndexed { i, u -> if (i > 0) Divider(); Item(u.what, about = "${d.name}: ${u.here}", value = u.there, glyph = if (u.worse) Glyph.TRIANGLE_EXCLAMATION_POINT else null, tint = if (u.worse) Bench.c.warn else null) }
            if (x.unlike.isEmpty()) Item("No difference in what BENCH knows"); Divider(); Item("Use ${x.def.name} instead", glyph = Glyph.REFRESH_CCW, onClick = { m.replace(id, x.def) }) } }
        if (l.any { x -> x.unlike.any { it.worse } }) Txt("The triangle marks what stands less, or has its pins in another order.", Bench.t.small, Bench.c.ink2) } }

/** The parts of a file, to pick from. */
@Composable internal fun ColumnScope.Found(m: EditorModel, l: List<SavedPart>) { var q by remember(l) { mutableStateOf("") }; val scope = rememberCoroutineScope(); val done = remember(l) { mutableStateListOf<SavedPart>() }; val found = l.filter { q.isBlank() || q.trim().lowercase() in it.name.lowercase() }
    Column(Modifier.padding(horizontal = Space.l), Arrangement.spacedBy(Space.s)) { Txt("${l.size} parts. Tap one to keep it in My parts.", Bench.t.body, Bench.c.ink2); if (l.size > 8) Field(q, { q = it }, "Search these parts", Modifier.fillMaxWidth(), "Search", glyph = Glyph.SEARCH); if (l.size <= 60) Button("Keep all", Modifier.fillMaxWidth(), Btn.TINTED, enabled = done.size < l.size) { val rest = l - done.toSet(); done += rest; scope.launch { m.s.adopt(rest) } } }
    androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f, false).padding(horizontal = Space.l, vertical = Space.s)) { items(found.size) { i -> val p = found[i]; val d = remember(p) { m.s.library.of(Circuit(), Part(PartId(""), "", p.definition)) }; Item(p.name, about = listOfNotNull(d?.let { "${it.terminals.size} pins" }, if (p.model != null) "with a simulation model" else if (d?.spice == null) "for the drawing and the board" else null).joinToString(", "), glyph = if (p in done) Glyph.CHECK else Glyph.PLUS, onClick = { if (p !in done) { done += p; scope.launch { m.s.adopt(listOf(p)) } } }) } } }

/** Opens a pack, a symbol library or a model file, and gives what is in it to the picker. */
@Composable internal fun partOpener(m: EditorModel): () -> Unit { val c = LocalContext.current; val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) scope.launch { try { val l = withContext(Dispatchers.IO) { val (n, b) = Export.read(c, uri, 60_000_000); PartFiles(m.s.library).open(n, b) }; if (l.size == 1) { m.s.adopt(l); m.message = "Saved ${l[0].name} to My parts" } else m.learn = Learn.Found(l) } catch (e: Exception) { if (e is CancellationException) throw e; m.message = e.message ?: "The file could not be read" } } }
    return { pick.launch(arrayOf("*/*")) } }
