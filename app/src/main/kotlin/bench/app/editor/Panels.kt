package bench.app.editor

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*
import bench.app.*
import bench.app.design.*
import bench.library.PartLibrary
import bench.model.*
import bench.schematic.*
import bench.sim.*
import kotlinx.coroutines.launch

@Composable fun SymbolPreview(u: SymbolUnit, modifier: Modifier = Modifier) {
    val s = (LocalContext.current.applicationContext as? BenchApp)?.services; val c = Bench.c; val face = Export.face(LocalContext.current); val d = remember(s) { s?.drawing ?: SchematicDrawing { null } }
    Canvas(modifier) { val b = d.bounds(u); val k = minOf(size.width / (b.w * CanvasPen.U).toFloat(), size.height / (b.h * CanvasPen.U).toFloat(), 0.7f * density / 1.6f); val n = drawContext.canvas.nativeCanvas
        n.save(); n.translate(size.width / 2 - (b.cx * CanvasPen.U * k).toFloat(), size.height / 2 - (b.cy * CanvasPen.U * k).toFloat()); n.scale(k, k); d.symbol(u, Placement(Pt(0, 0)), CanvasPen(n, c, face, 1.3f * density / k), small = true); n.restore() }
}

fun qualityText(q: ModelQuality) = when (q) { ModelQuality.MANUFACTURER -> "Manufacturer model"; ModelQuality.FITTED -> "Fitted to datasheet"; ModelQuality.GENERIC -> "Typical values"; ModelQuality.FUNCTIONAL -> "Simplified behaviour" }
fun qualityNote(q: ModelQuality) = when (q) { ModelQuality.MANUFACTURER -> "Published by the maker of the part."; ModelQuality.FITTED -> "Adjusted until it matched curves in the datasheet."; ModelQuality.GENERIC -> "Built from typical figures. Real parts vary, and extremes of temperature or current may differ."; ModelQuality.FUNCTIONAL -> "Does what the part does, but leaves out details such as exact timing, supply current or noise." }

@Composable fun LibraryPanel(m: EditorModel, modifier: Modifier = Modifier, onPick: (Tool.Place) -> Unit) {
    val lib = m.s.library; var q by remember { mutableStateOf("") }; var cat by remember { mutableStateOf<String?>(null) }; val scope = rememberCoroutineScope()
    val fav by m.s.settings.favourites.collectAsState(emptySet()); val recent by m.s.settings.recents.collectAsState(emptyList())
    val mine by m.s.myParts.collectAsState(); var drop by remember { mutableStateOf<SavedPart?>(null) }
    drop?.let { d -> Ask("Remove ${d.name}?", "It leaves your library. Projects that already use it keep it.", { drop = null }) { Button("Remove", Modifier.fillMaxWidth(), kind = Btn.DANGER) { scope.launch { m.s.forget(d) }; drop = null }; Button("Keep it", Modifier.fillMaxWidth(), kind = Btn.PLAIN) { drop = null } } }
    val sheets = m.project.circuit.sheets.values.filter { it.id != Sheet.ROOT && it.id != m.sheet }.map { it.asPart() }
    val found = remember(q, cat) { if (q.isBlank() && cat == null) emptyList() else lib.search(q, cat) }
    Column(modifier) {
        Field(q, { q = it }, "Search parts", Modifier.fillMaxWidth().padding(horizontal = Space.m, vertical = Space.s), "Search ${lib.parts.size} parts", glyph = Glyph.SEARCH, keyboard = KeyboardOptionsSearch, trailing = if (q.isEmpty()) null else ({ IconBtn(Glyph.X, "Clear search") { q = "" } }))
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 96.dp)) {
            fun rows(title: String, l: List<PartDefinition>) { if (l.isEmpty()) return; item(key = "h$title") { Txt(title, Bench.t.smallStrong, Bench.c.ink2, Modifier.padding(start = Space.l, top = Space.m, bottom = 4.dp).semantics { heading() }) }; items(l, key = { title + it.id.v }) { d -> PartRow(d, d.id.v in fav, { scope.launch { m.s.settings.toggleFavourite(d.id.v) } }) { onPick(Tool.Place(d.id)) } } }
            val own = if (cat != null) emptyList() else mine.filter { q.isBlank() || q.trim().lowercase() in it.name.lowercase() }.mapNotNull { p -> lib.find(p.definition)?.let { p to it } }
            if (own.isNotEmpty()) { item(key = "hmine") { Txt("My parts", Bench.t.smallStrong, Bench.c.ink2, Modifier.padding(start = Space.l, top = Space.m, bottom = 4.dp).semantics { heading() }) }; items(own, key = { "m" + it.first.id }) { (p, d) -> MyPartRow(p, d, { drop = p }) { onPick(Tool.Place(d.id, saved = p)) } } }
            if (q.isBlank() && cat == null) {
                rows("Sheets in this project", sheets); rows("Favourites", fav.mapNotNull { lib.find(PartDefId(it)) }.sortedBy { it.name }); rows("Recent", recent.mapNotNull { lib.find(PartDefId(it)) }.take(8))
                item { Txt("Categories", Bench.t.smallStrong, Bench.c.ink2, Modifier.padding(start = Space.l, top = Space.m, bottom = 4.dp).semantics { heading() }) }
                items(lib.categories, key = { "c$it" }) { k -> Item(k, value = lib.parts.values.count { it.category == k }.toString(), chevron = true, onClick = { cat = k }) }
            } else {
                if (cat != null) item { Item(cat!!, glyph = Glyph.CHEVRON_LEFT, about = "All categories", onClick = { cat = null }) }
                if (found.isEmpty() && own.isEmpty()) item { Txt("Nothing matches \"$q\"${cat?.let { " in $it" } ?: ""}. Try a type number such as 2N3904, or a word such as regulator.", Bench.t.body, Bench.c.ink2, Modifier.padding(Space.l)) }
                items(found, key = { "f" + it.id.v }) { d -> PartRow(d, d.id.v in fav, { scope.launch { m.s.settings.toggleFavourite(d.id.v) } }) { onPick(Tool.Place(d.id)) } } }
        }
    }
}
private val KeyboardOptionsSearch = androidx.compose.foundation.text.KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search)

@Composable private fun PartRow(d: PartDefinition, fav: Boolean, onFav: () -> Unit, onPick: () -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(role = Role.Button, onClick = onPick).padding(start = Space.m), Arrangement.spacedBy(Space.m), Alignment.CenterVertically) {
    SymbolPreview(d.units[0], Modifier.size(44.dp)); Column(Modifier.weight(1f)) { Txt(d.name, Bench.t.head, max = 1); Txt(d.description.ifEmpty { d.category }, Bench.t.small, Bench.c.ink2, max = 2); if (d.spice != null) Txt("Simulate", Bench.t.smallStrong, Bench.c.accent) }
    IconBtn(Glyph.STAR, if (fav) "Remove ${d.name} from favourites" else "Add ${d.name} to favourites", tint = if (fav) Bench.c.select else Bench.c.ink2.copy(alpha = 0.6f), fill = fav, onClick = onFav) }

@Composable private fun MyPartRow(p: SavedPart, d: PartDefinition, onDrop: () -> Unit, onPick: () -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(role = Role.Button, onClick = onPick).padding(start = Space.m), Arrangement.spacedBy(Space.m), Alignment.CenterVertically) {
    SymbolPreview(d.units[0], Modifier.size(44.dp)); Column(Modifier.weight(1f)) { Txt(p.name, Bench.t.head, max = 1); Txt("${d.name}${p.model?.let { ", model ${it.name}" } ?: ""}", Bench.t.small, Bench.c.ink2, max = 2) }; IconBtn(Glyph.X, "Remove ${p.name} from my parts", tint = Bench.c.ink2, onClick = onDrop) }

@Composable fun Inspector(m: EditorModel, modifier: Modifier = Modifier) {
    val one = m.selectedParts.singleOrNull()
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = Space.m).padding(top = Space.m, bottom = 96.dp), Arrangement.spacedBy(Space.l)) {
        when { one != null && m.selection.all { it is Item.Sym } -> PartInspector(m, one); m.selection.isEmpty() -> ProjectInspector(m); else -> SelectionInspector(m) } }
}

@Composable private fun ProjectInspector(m: EditorModel) {
    val p = m.project; val sheetParts = p.circuit.parts.values.sortedWith(compareBy({ it.refDes.trimEnd { c -> c.isDigit() } }, { it.refDes.takeLastWhile { c -> c.isDigit() }.toIntOrNull() ?: 0 }))
    if (sheetParts.isEmpty()) Txt("Pick a part from the library, then tap the sheet to place it.", Bench.t.body, Bench.c.ink2, Modifier.padding(Space.s))
    Group("Values you can reuse", "Use a name in braces anywhere a value goes, for example {R*2}.") {
        p.circuit.params.forEachIndexed { i, q -> Row(Modifier.padding(start = Space.s, top = 4.dp, bottom = 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            fun set(n: Param?) = m.edit("Change parameter", "param$i") { it.copy(circuit = it.circuit.copy(params = it.circuit.params.toMutableList().apply { if (n == null) removeAt(i) else set(i, n) })) }
            Field(q.name, { set(q.copy(name = it.filter { c -> c.isLetterOrDigit() || c == '_' })) }, "Parameter name", Modifier.weight(1f)); Field(q.value, { set(q.copy(value = it)) }, "Value of ${q.name}", Modifier.weight(1f), style = Bench.t.number, error = Units.parse(q.value) == null && '{' !in q.value); IconBtn(Glyph.X, "Remove ${q.name}") { set(null) } } }
        Item("Add a named value", glyph = Glyph.PLUS, onClick = { m.edit("Add parameter") { it.copy(circuit = it.circuit.copy(params = it.circuit.params + Param(generateSequence(1) { n -> n + 1 }.map { n -> "X$n" }.first { n -> it.circuit.params.none { q -> q.name.equals(n, true) } }, "1k"))) } }) }
    if (sheetParts.isNotEmpty()) Group("Parts in this circuit") { sheetParts.forEachIndexed { i, q -> if (i > 0) Divider(); Item(q.refDes, value = m.draw.valueText(p, q), about = m.lib.of(p.circuit, q)?.name, onClick = { m.showPart(q.refDes) }) } }
}

@Composable private fun SelectionInspector(m: EditorModel) {
    val n = m.selection.size; val labels = m.selection.filterIsInstance<Item.L>(); val l = m.project.schematic.labels.firstOrNull { it.id == labels.singleOrNull()?.id }; val d = m.project.schematic.directives.firstOrNull { it.id == (m.selection.singleOrNull() as? Item.D)?.id }; val w = m.selection.singleOrNull() as? Item.W
    when {
        l != null && n == 1 -> { Txt(when (l.kind) { LabelKind.GROUND -> "Ground"; LabelKind.POWER -> "Supply ${l.name}"; LabelKind.PORT -> "Port ${l.name}"; else -> "Net ${l.name}" }, Bench.t.title); if (l.kind != LabelKind.GROUND) { Button("Rename", glyph = Glyph.PENCIL, kind = Btn.TINTED) { m.prompt = Prompt.Name(l.kind, l.at, l) }; Txt("Labels with the same name are connected, even without a wire.", Bench.t.small, Bench.c.ink2) } }
        d != null -> { Txt("SPICE text", Bench.t.title); Button("Edit", glyph = Glyph.PENCIL, kind = Btn.TINTED) { m.prompt = Prompt.Note(d.at, d) } }
        w != null -> { val net = m.project.schematic.wires.firstOrNull { it.id == w.id }?.let { m.draw.netAt(m.project, m.sheet, it.a) }; Txt("Net ${net?.name ?: "?"}", Bench.t.title)
            if (net != null) Group("Connected pins") { net.pins.sortedBy { m.project.circuit.parts[it.part]?.refDes }.forEachIndexed { i, r -> if (i > 0) Divider(); val ref = m.project.circuit.parts[r.part]?.refDes ?: "?"; Item(ref, value = "pin ${r.terminal.v}", onClick = { m.showPart(ref) }) } } }
        else -> { Txt("$n items", Bench.t.title); if (m.selectedParts.size > 1) Group("Line up") { listOf(Triple("Left edges", Glyph.ALIGN_START_VERTICAL, Editor.Align.LEFT), Triple("Centres, side to side", Glyph.ALIGN_CENTER_VERTICAL, Editor.Align.CENTRE_X), Triple("Right edges", Glyph.ALIGN_END_VERTICAL, Editor.Align.RIGHT), Triple("Top edges", Glyph.ALIGN_START_HORIZONTAL, Editor.Align.TOP), Triple("Centres, up and down", Glyph.ALIGN_CENTER_HORIZONTAL, Editor.Align.CENTRE_Y), Triple("Bottom edges", Glyph.ALIGN_END_HORIZONTAL, Editor.Align.BOTTOM), Triple("Space out sideways", Glyph.ALIGN_HORIZONTAL_DISTRIBUTE_CENTER, Editor.Align.SPREAD_X), Triple("Space out vertically", Glyph.ALIGN_VERTICAL_DISTRIBUTE_CENTER, Editor.Align.SPREAD_Y)).forEachIndexed { i, (t, g, a) -> if (i > 0) Divider(); Item(t, glyph = g, onClick = { m.align(a) }) } } } }
    EditRow(m)
}

@Composable private fun EditRow(m: EditorModel) = Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(Round.group)).background(Bench.c.group), Arrangement.SpaceEvenly) { IconBtn(Glyph.ROTATE_CW, "Rotate") { m.rotate() }; IconBtn(Glyph.FLIP, "Mirror") { m.mirror() }; IconBtn(Glyph.COPY, "Duplicate") { m.duplicate() }; IconBtn(Glyph.SCISSORS, "Cut") { m.cut() }; IconBtn(Glyph.TRASH, "Delete", tint = Bench.c.danger) { m.delete() } }

/** The value of an expression such as {R*2} right now, or a plain-words error. */
fun evaluate(p: Project, text: String): Pair<Double?, String?> = try { val v = Units.parse(text); if (v != null) v.value to v.warning else if ('{' in text) ParamScope(p.circuit.params + DirectiveParser.parse(p.schematic.directives.map { it.text }).params).value(text).let { it to "= ${Units.format(it)}" } else null to "This is not a number. Write it like 4k7, 100n or 2.2u." } catch (e: ExprException) { null to e.message }

@Composable private fun PartInspector(m: EditorModel, part: Part) {
    val d = m.lib.of(m.project.circuit, part); var ref by remember(part.id, part.refDes) { mutableStateOf(part.refDes) }; var bad by remember(part.id) { mutableStateOf<String?>(null) }; val context = LocalContext.current; val scope = rememberCoroutineScope(); var importing by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m)) { if (d != null) SymbolPreview(d.units[0], Modifier.size(56.dp)); Column(Modifier.weight(1f)) { Txt(d?.name ?: "Unknown part", Bench.t.title, max = 2); if (d != null) Txt(d.description, Bench.t.small, Bench.c.ink2) } }
    Field(ref, { ref = it; bad = if (it == part.refDes) null else m.rename(part.id, it) }, "Name", Modifier.fillMaxWidth(), error = bad != null, onFocus = { if (!it) { ref = part.refDes; bad = null } }); bad?.let { Txt(it, Bench.t.small, Bench.c.danger) }
    if (d != null && part.model == null && d.fields.isNotEmpty()) Group("Values") { d.fields.forEachIndexed { i, f -> if (i > 0) Divider(); ValueRow(m, part, f) } }
    if (part.definition.v == "vpwl") { val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri -> if (uri != null) scope.launch { try { val a = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Wav.read(Export.read(context, uri).second) }; m.value(part.id, d!!.fields.first().key, Wav.toPwl(a)) ; m.message = "Loaded ${a.samples.size} samples" } catch (e: Exception) { m.message = e.message ?: "That is not a WAV file BENCH can read" } } }; Button("Load a WAV file", kind = Btn.TINTED, glyph = Glyph.AUDIO_WAVEFORM) { pick.launch("audio/*") } }
    if (d != null && d.fields.any { it.key == "value" } && d.units[0].pins.size == 2 && d.prefix in setOf("R", "C", "L")) Group("Tolerance", "Used by Monte Carlo and worst case.") { Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Space.s), Arrangement.spacedBy(6.dp)) { listOf(null to "Exact", 0.01 to "1%", 0.02 to "2%", 0.05 to "5%", 0.1 to "10%", 0.2 to "20%").forEach { (t, n) -> Chip(n, part.tolerance == t) { m.part(part.id, "Change tolerance") { it.copy(tolerance = t) } } } } }
    if (d?.spice != null || part.model != null) { val q = d?.spice?.quality; Group("Simulation model", if (part.model != null) "From a file you imported." else q?.let(::qualityNote)) { if (part.model != null) { Item(part.model!!.name, about = part.model!!.nodes.joinToString("  ") { it.v }, glyph = Glyph.CPU); Divider(); Item("Go back to the built-in model", onClick = { m.part(part.id, "Change model") { it.copy(model = null) } }) } else if (q != null) Item(qualityText(q), glyph = Glyph.CPU); if (d != null && part.definition.v.startsWith(Sheet.PREFIX).not()) { Divider(); Item("Use a model from a file", glyph = Glyph.FILE_INPUT, onClick = { importing = true }) } } }
    if (d != null && part.definition.v.startsWith(Sheet.PREFIX)) Button("Open this sheet", kind = Btn.TINTED, glyph = Glyph.LAYERS) { m.open(SheetId(part.definition.v.removePrefix(Sheet.PREFIX))) }
    if (d != null && d.ratings.isNotEmpty()) Group("Limits", "Absolute maximum ratings. BENCH's figures are typical; check the datasheet before you build.") { d.ratings.entries.forEachIndexed { i, (k, v) -> if (i > 0) Divider(); Item(k, value = Units.format(v)) } }
    if (d != null && d.packages.isNotEmpty()) Group("Package", if (d.pinoutSource == null) "The pin numbers of this part have not been checked against a datasheet yet." else "Pinout from ${d.pinoutSource!!.document}.") { Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Space.s), Arrangement.spacedBy(6.dp)) { d.packages.forEach { k -> Chip(k.id, (part.pkg ?: d.packages[0].id) == k.id) { m.part(part.id, "Change package") { it.copy(pkg = k.id) } } } }
        val pads = (d.packages.firstOrNull { it.id == part.pkg } ?: d.packages[0]).pads; Txt(pads.entries.joinToString("   ") { "${it.key} ${it.value?.v ?: "–"}" }, Bench.t.numberSmall, Bench.c.ink2, Modifier.padding(start = Space.l, end = Space.l, bottom = Space.m)) }
    if (d != null && !part.definition.v.startsWith(Sheet.PREFIX)) Button("Save as my part", kind = Btn.TINTED, glyph = Glyph.STAR) { m.prompt = Prompt.Keep(part.id) }
    EditRow(m)
    if (importing && d != null) ModelImport(m, part, d) { importing = false }
}

@Composable private fun ValueRow(m: EditorModel, part: Part, f: bench.model.Field) {
    val v = part.values[f.key] ?: f.default; val text = f.unit == NetlistWriter.TEXT || f.unit in NetlistWriter.PLAIN
    Column(Modifier.padding(horizontal = Space.m, vertical = 6.dp), Arrangement.spacedBy(4.dp)) {
        if (f.choices.isNotEmpty()) { Txt(f.label, Bench.t.small, Bench.c.ink2); Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { f.choices.forEach { o -> Chip(o, v == o) { m.value(part.id, f.key, o) } } } }
        else { val (x, note) = if (text) null to null else evaluate(m.project, v)
            // Typing into a recording of 200,000 points would freeze the screen, and nobody edits one by hand.
            if (v.length > 5000) Row(verticalAlignment = Alignment.CenterVertically) { Txt("${f.label}: a long waveform, ${v.count { it == ' ' } / 2} points", Bench.t.small, Bench.c.ink2, Modifier.weight(1f)); Button("Clear", kind = Btn.PLAIN) { m.value(part.id, f.key, f.default) } }
            else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) { Txt(f.label + if (f.unit.isEmpty() || text) "" else ", ${f.unit}", Bench.t.small, Bench.c.ink2, Modifier.weight(0.42f)); Field(v, { m.value(part.id, f.key, it) }, f.label, Modifier.weight(0.58f), error = !text && x == null, style = Bench.t.number, lines = if (text) 4 else 1, trailing = if (text) null else ({ IconBtn(Glyph.KEYBOARD, "Keypad for ${f.label}", tint = Bench.c.ink2) { m.prompt = Prompt.Edit(part.id, f.key) } })) }
            if (note != null) Txt(note, Bench.t.small, if (x == null) Bench.c.danger else if (note.startsWith("=")) Bench.c.ink2 else Bench.c.warn) } }
}

/** Reads a model file and matches its pins to the part's pins by eye, because files name and order pins as they please. */
@Composable private fun ModelImport(m: EditorModel, part: Part, d: PartDefinition, onClose: () -> Unit) {
    val context = LocalContext.current; val scope = rememberCoroutineScope(); var pick by remember { mutableStateOf<ModelIndex.Entry?>(null) }; val map = remember { mutableStateMapOf<Int, TerminalId>() }; var error by remember { mutableStateOf<String?>(null) }; var q by remember { mutableStateOf("") }
    val file = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) scope.launch { try { val (n, b) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Export.read(context, uri, 5_000_000) }; val t = ModelIndex.decode(b); if (ModelIndex.entries(t).isEmpty()) error = "$n holds no .model or .subckt definitions" else { error = null; m.edit("Import models") { p -> p.copy(models = p.models.filter { it.file != n } + ImportedModel(n, t)) } } } catch (e: Exception) { error = e.message ?: "The file could not be read" } } }
    androidx.compose.ui.window.Dialog(onClose, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) { Column(Modifier.padding(Space.xl).widthIn(max = 560.dp).fillMaxWidth().clip(RoundedCornerShape(Round.sheet)).background(Bench.c.surface).padding(Space.l), Arrangement.spacedBy(Space.m)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Txt(pick?.let { "Match the pins of ${it.name}" } ?: "Models in this project", Bench.t.title, modifier = Modifier.weight(1f)); IconBtn(Glyph.X, "Close", onClick = onClose) }
        val e = pick
        if (e == null) { Button("Open a file", kind = Btn.TINTED, glyph = Glyph.FILE_INPUT) { file.launch(arrayOf("*/*")) }; Txt("Works with .lib, .mod, .sub, .cir and .txt files. The model is stored inside this project.", Bench.t.small, Bench.c.ink2); error?.let { Txt(it, Bench.t.body, Bench.c.danger) }
            val unsupported = remember(m.project.models) { m.project.models.flatMap { f -> ModelIndex.unsupported(f.text).map { f.file to it } } }
            if (unsupported.isNotEmpty()) Txt("${unsupported.size} lines use features this simulator does not have, so models that contain them will fail: ${unsupported.take(3).joinToString("; ") { it.second.take(60) }}", Bench.t.small, Bench.c.warn)
            val all = remember(m.project.models, q) { m.project.models.flatMap { f -> ModelIndex.entries(f.text).map { f.file to it } }.filter { q.isBlank() || q.trim().lowercase() in it.second.name.lowercase() } }; if (m.project.models.isNotEmpty()) Field(q, { q = it }, "Search models", Modifier.fillMaxWidth(), "Search", glyph = Glyph.SEARCH)
            LazyColumn(Modifier.heightIn(max = 340.dp)) { items(all) { (f, x) -> Item(x.name, about = "$f, ${if (x.element == 'x') "${x.pins.size} pins" else x.type.uppercase()}", chevron = true, onClick = { pick = x; map.clear(); val terms = d.terminals.toList(); x.pins.forEachIndexed { i, n -> map[i] = terms.firstOrNull { it.v.equals(n, true) } ?: guess(n, terms) ?: terms.getOrElse(i) { terms.last() } } }) } }
        } else { Txt("Choose which pin of ${part.refDes} each pin of the model connects to.", Bench.t.body, Bench.c.ink2)
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { e.pins.forEachIndexed { i, n -> Txt("${i + 1}  $n", Bench.t.smallStrong); Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { d.terminals.forEach { t -> Chip(t.v, map[i] == t) { map[i] = t } } } } }
            val twice = map.values.groupBy { it }.filter { it.value.size > 1 }.keys; if (twice.isNotEmpty()) Txt("${twice.joinToString { it.v }} is used more than once. That is only right when the model has two pins on the same lead.", Bench.t.small, Bench.c.warn)
            Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) { Button("Back", kind = Btn.PLAIN) { pick = null }; Button("Use this model", Modifier.weight(1f)) { m.part(part.id, "Use imported model") { it.copy(model = ModelRef(e.name, e.pins.indices.map { i -> map.getValue(i) })) }; onClose() } } }
    } }
}
private fun guess(n: String, terms: List<TerminalId>): TerminalId? { val w = n.lowercase(); fun has(vararg t: String) = terms.firstOrNull { it.v.lowercase() in t }
    return when { w in setOf("inp", "in+", "noninv", "+in", "vin+", "in_p") -> has("in+"); w in setOf("inn", "in-", "inv", "-in", "vin-", "in_n") -> has("in-"); w in setOf("vcc", "vdd", "v+", "vp", "vpos") -> has("v+", "vcc", "vdd"); w in setOf("vee", "vss", "v-", "vn", "vneg", "gnd") -> has("v-", "gnd", "vss"); w in setOf("out", "vout", "o") -> has("out"); w == "in" || w == "vin" -> has("in"); w == "a" || w == "anode" -> has("a"); w == "k" || w == "c" || w == "cathode" -> has("k", "c"); else -> null } }
