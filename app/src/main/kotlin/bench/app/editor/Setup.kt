package bench.app.editor

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import bench.app.design.*
import bench.model.*
import bench.schematic.*
import bench.sim.*

/** Guided setup. The boxes and the SPICE line below them are the same thing seen twice: change either and the other follows. */
@Composable fun ColumnScope.AnalysisSetup(m: EditorModel, onRun: () -> Unit) {
    val cmd = m.command; val form = AnalysisForm.of(cmd); val read = form?.read(cmd)
    Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = Space.xl), Arrangement.spacedBy(Space.l)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { AnalysisForm.all.forEach { f -> Chip(f.title, form === f) { if (form !== f) m.setAnalysis(m.project.analyses.firstOrNull { AnalysisForm.of(it.command) === f }?.command ?: f.command(emptyMap())) } } }
        if (form != null) Txt(form.about, Bench.t.body, Bench.c.ink2)
        if (form != null && read != null) { if (form.fields.isNotEmpty()) Group { form.fields.forEachIndexed { i, f -> if (i > 0) Divider(); val v = read[f.key].orEmpty(); fun set(x: String) = m.setAnalysis(form.command(read + (f.key to x)))
            Column(Modifier.padding(horizontal = Space.m, vertical = 6.dp)) { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) { Column(Modifier.weight(0.45f)) { Txt(f.label, Bench.t.body); if (f.hint.isNotEmpty()) Txt(f.hint, Bench.t.small, Bench.c.ink2) }
                if (f.choices.isNotEmpty()) Segmented(f.choices.map { it to it }, v, Modifier.weight(0.55f)) { set(it) } else { var local by remember(f.key, form) { mutableStateOf(v) }; if (local.trim() != v) LaunchedEffect(v) { if (form.command(read + (f.key to local)) != cmd) local = v }
                    Field(local, { local = it; if (it.isNotBlank() || f.optional) set(it) }, f.label, Modifier.weight(0.55f), if (f.optional) "Automatic" else f.default, style = Bench.t.number, error = !f.optional && local.isBlank()) } } } } } }
        else Txt("This command has options the form does not show. Edit it below.", Bench.t.small, Bench.c.ink2)
        Group("SPICE command") { Field(cmd, { m.setAnalysis(it) }, "SPICE command", Modifier.fillMaxWidth().padding(Space.s), style = Bench.t.number, error = form == null) }
        if (form?.kind in setOf("tran", "ac", "op", "dc", "noise")) Group("Repeat with part tolerances", "Set tolerances in the inspector. Runs are overlaid so you can see the spread.") {
            val sp = m.spread; Box(Modifier.padding(Space.s)) { Segmented(listOf(0 to "Off", 1 to "Monte Carlo", 2 to "Worst case"), when (sp) { null -> 0; is Spread.MonteCarlo -> 1; else -> 2 }, Modifier.fillMaxWidth()) { m.spread = when (it) { 1 -> Spread.MonteCarlo(20, 1); 2 -> Spread.WorstCase; else -> null } } }
            if (sp is Spread.MonteCarlo) { Row(Modifier.padding(horizontal = Space.m, vertical = 4.dp), Arrangement.spacedBy(Space.s), Alignment.CenterVertically) { Txt("Runs", modifier = Modifier.weight(1f)); listOf(20, 50, 100, 200).forEach { n -> Chip("$n", sp.runs == n) { m.spread = sp.copy(runs = n) } } }
                Item("Seed", about = "The same seed gives the same random parts again", trailing = { Row(verticalAlignment = Alignment.CenterVertically) { Txt("${sp.seed}", Bench.t.number); IconBtn(Glyph.DICES, "New seed") { m.spread = sp.copy(seed = sp.seed % 9999 + 1) } } })
                Item("Spread evenly", about = "Off uses a bell curve, as in real production", trailing = { Toggle(!sp.gaussian, "Spread evenly") { m.spread = sp.copy(gaussian = !it) } }) } }
        val notes = m.project.schematic.directives
        Group("Extra SPICE lines", "For example .step param R list 1k 2k 5k, .meas tran peak MAX V(out), .ic V(cap)=0 or .options reltol=1e-4. They appear as text on the schematic.") { notes.forEachIndexed { i, d -> if (i > 0) Divider(); Item(d.text, chevron = true, onClick = { m.prompt = Prompt.Note(d.at, d) }) }; Item("Add a line", glyph = Glyph.PLUS, onClick = { val b = m.draw.extents(m.project, Sheet.ROOT); m.prompt = Prompt.Note(b?.let { Pt(it.x0.toInt(), it.y1.toInt() + 3) } ?: Pt(0, 0)) }) }
        Button("Run", Modifier.fillMaxWidth(), glyph = Glyph.PLAY, onClick = onRun)
    }
}

@Composable fun ColumnScope.Checks(m: EditorModel, onClose: () -> Unit) = Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = Space.xl), Arrangement.spacedBy(Space.m)) {
    val f = m.findings; if (f.isEmpty()) { Txt(if (m.project.circuit.parts.isEmpty()) "There is nothing to check yet." else "No wiring mistakes found.", Bench.t.body, Bench.c.ink2) }
    else Group { f.forEachIndexed { i, x -> if (i > 0) Divider(); Item(x.what, about = x.fix, glyph = if (x.error) Glyph.CIRCLE_X else Glyph.TRIANGLE_EXCLAMATION_POINT, tint = null, chevron = x.items.isNotEmpty(), onClick = if (x.items.isEmpty()) null else ({ onClose(); m.show(x) })) } } }

@Composable fun Prompts(m: EditorModel) {
    fun close() { m.prompt = null }
    when (val q = m.prompt) {
        null -> {}
        is Prompt.Name -> { val (title, hint) = when (q.kind) { LabelKind.POWER -> "Supply name" to "Supplies with this name are connected on every sheet, for example 5V."; LabelKind.PORT -> "Port name" to "A port becomes a pin when this sheet is placed as a part."; else -> "Net name" to "Labels with the same name are connected on this sheet." }
            NameAsk(title, hint, q.old?.name ?: if (q.kind == LabelKind.POWER) "5V" else "", ::close) { n -> val ok = n.isNotBlank() && n.length <= 40 && n.none { it.isWhitespace() || it in "(){}=,;*\"'" }; if (!ok) "Use one word without brackets or commas" else { if (q.old != null) m.edit("Rename net") { m.ed.renameLabel(it, q.old.id, n) } else m.edit("Place label") { m.ed.label(it, q.at, n, q.kind, m.sheet) }; close(); null } } }
        is Prompt.Keep -> { val part = m.project.circuit.parts[q.part]; if (part == null) close() else { val mine by m.s.myParts.collectAsState(); NameAsk("Save as my part", "Keeps this part with its values and model in your library, for every project.", "", ::close) { n -> val t = n.trim(); when { t.isEmpty() || t.length > 60 -> "Give it a short name"; mine.any { it.name.equals(t, true) } -> "You already have a part with this name"
            else -> { m.s.scope.launch { try { m.s.keep(SavedPart.of(m.project, part, m.s.newId(), t)); m.message = "Saved $t to My parts" } catch (e: Exception) { m.message = "The part could not be saved: ${e.message}" } }; close(); null } } } } }
        is Prompt.Note -> { var t by remember(q) { mutableStateOf(q.old?.text ?: "") }; Ask("SPICE text", "Lines starting with a dot are instructions. Anything else is a note.", ::close) { Field(t, { t = it }, "SPICE text", Modifier.fillMaxWidth(), ".meas tran peak MAX V(out)", lines = 8, keyboard = androidx.compose.foundation.text.KeyboardOptions(autoCorrectEnabled = false))
            Button("Save", Modifier.fillMaxWidth()) { if (q.old != null) m.edit("Edit text") { m.ed.setDirective(it, q.old.id, t) } else if (t.isNotBlank()) m.edit("Place text") { m.ed.directive(it, q.at, t, m.sheet) }; close() } } }
        is Prompt.Words -> { var t by remember(q) { mutableStateOf(q.now) }; val focus = remember { androidx.compose.ui.focus.FocusRequester() }; LaunchedEffect(q) { runCatching { focus.requestFocus() } }; Ask(q.title, q.about, ::close) { Field(t, { t = it.take(1000) }, q.title, Modifier.fillMaxWidth().focusRequester(focus), lines = q.lines, onDone = { if (q.lines == 1) { q.set(t); close() } }); Button("Save", Modifier.fillMaxWidth()) { q.set(t); close() } } }
        Prompt.Highlight -> Ask("Highlight", if (m.group != null) "The whole group, in both views." else "In both views.", ::close) { Swatches(m.group?.color ?: m.selectedParts.mapNotNull { m.project.circuit.marks[it.id] }.distinct().singleOrNull() ?: 0, Modifier.horizontalScroll(rememberScrollState())) { m.highlight(it); close() } }
        is Prompt.Rename -> NameAsk("Project name", "", q.old, ::close) { n -> if (n.isBlank()) "Give it a name" else { m.edit("Rename project") { it.copy(name = n.trim().take(80)) }; close(); null } }
        Prompt.Sheet -> NameAsk("New sheet", "A sheet is a circuit you can place many times as one part. Add ports inside it for its pins.", "", ::close) { n -> if (n.isBlank()) "Give it a name" else { var id: SheetId? = null; m.edit("Add sheet") { p -> m.ed.addSheet(p, n.trim().take(40)).also { id = it.second }.first }; close(); id?.let(m::open); null } }
        is Prompt.Number -> { var t by remember(q) { mutableStateOf("") }; val x = Units.parse(t)?.value; fun say(v: Double) = if (q.unit in PLAIN) "${v.toBigDecimal().stripTrailingZeros().toPlainString()} ${q.unit}" else "${Units.format(v)} ${q.unit}"
            val bad = if (t.isEmpty()) null else if (x == null) "This is not a number yet" else if (x !in q.range) "It can be from ${say(q.range.start)} to ${say(q.range.endInclusive)}" else null
            // The first key replaces the old number, which stays in view until then.
            Ask(q.title, "", ::close) { Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Round.group)).background(Bench.c.group).padding(Space.m)) { Txt(t.ifEmpty { q.now }, Bench.t.display, if (t.isEmpty()) Bench.c.ink2 else Bench.c.ink, Modifier.weight(1f), 1); if (t.isNotEmpty()) Txt(q.unit, Bench.t.number, Bench.c.ink2) }
                if (bad != null) Txt(bad, Bench.t.small, Bench.c.danger); Keypad(t, { t = it }, q.unit, { if (bad == null) { if (x != null) q.set(x); close() } }, series = false) } }
        is Prompt.Edit -> { val part = m.project.circuit.parts[q.part]; val f = part?.let { m.lib.of(m.project.circuit, it) }?.fields?.firstOrNull { it.key == q.key }; if (part == null || f == null) return; val v = part.values[f.key] ?: f.default; val (x, note) = evaluate(m.project, v)
            Ask("${part.refDes}, ${f.label.lowercase()}", "", ::close) { Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Round.group)).background(Bench.c.group).padding(Space.m)) { Txt(v.ifEmpty { "0" }, Bench.t.display, modifier = Modifier.weight(1f), max = 1); Txt(x?.let { Units.format(it, f.unit) } ?: "", Bench.t.number, Bench.c.ink2) }
                if (note != null) Txt(note, Bench.t.small, if (x == null) Bench.c.danger else Bench.c.warn); Keypad(v, { m.value(part.id, f.key, it) }, f.unit, ::close) } }
    }
}
/** [onSave] returns what is wrong, or null when done. */
@Composable private fun NameAsk(title: String, about: String, start: String, onClose: () -> Unit, onSave: (String) -> String?) { var t by remember { mutableStateOf(start) }; var bad by remember { mutableStateOf<String?>(null) }; val focus = remember { androidx.compose.ui.focus.FocusRequester() }; LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Ask(title, about, onClose) { Field(t, { t = it; bad = null }, title, Modifier.fillMaxWidth().focusRequester(focus), error = bad != null, onDone = { bad = onSave(t) }); bad?.let { Txt(it, Bench.t.small, Bench.c.danger) }; Button("Save", Modifier.fillMaxWidth()) { bad = onSave(t) } } }

/** Units that nobody writes with a prefix. */ private val PLAIN = setOf("mm", "°")
