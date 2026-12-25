package bench.app.home

import android.graphics.BitmapFactory
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import bench.app.*
import bench.app.design.*
import bench.app.editor.CalculatorList
import bench.model.*
import bench.schematic.*
import bench.sim.ModelIndex
import kotlinx.coroutines.*

@Composable fun HomeScreen(s: Services, onOpen: (String) -> Unit, onSettings: () -> Unit) {
    val rows by s.index.all().collectAsState(null); val folders by s.settings.folderNames.collectAsState(emptySet()); val scope = rememberCoroutineScope(); val context = LocalContext.current
    var q by remember { mutableStateOf("") }; var folder by remember { mutableStateOf<String?>(null) }; var group by rememberSaveable { mutableStateOf<String?>(null) }; var ask by remember { mutableStateOf<ProjectRow?>(null) }; var naming by remember { mutableStateOf<Pair<String, ProjectRow?>?>(null) }; var error by remember { mutableStateOf<Pair<String, String>?>(null) }; var moving by remember { mutableStateOf<ProjectRow?>(null) }
    var sums by remember { mutableStateOf(false) }
    fun saving(f: suspend () -> Unit) = scope.launch { try { f() } catch (e: java.io.IOException) { error = "That could not be saved" to (e.message ?: "The storage is full") } catch (e: android.database.SQLException) { error = "That could not be saved" to "The storage is full" } }
    fun open(p: Project) = saving { s.save(p, folder); onOpen(p.id) }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) saving { when (val r = importFile(s, context, uri)) { is Import.Ok -> { s.save(r.project, folder); if (r.note != null) error = "Opened with some lines left out" to r.note; if (r.note == null) onOpen(r.project.id) }; is Import.Bad -> error = "This file cannot be opened" to r.why } } }
    androidx.activity.compose.BackHandler(folder != null || q.isNotEmpty()) { if (q.isNotEmpty()) q = "" else folder = null }
    BoxWithConstraints(Modifier.fillMaxSize().background(Bench.c.mat)) { val wide = maxWidth > 700.dp; val pad = if (wide) 32.dp else 16.dp
        val list = rows.orEmpty().filter { (q.isNotBlank() || folder == null || it.folder == folder) && q.trim().lowercase() in it.name.lowercase() }
        LazyVerticalGrid(GridCells.Adaptive(if (wide) 232.dp else 156.dp), Modifier.fillMaxSize(), contentPadding = WindowInsets.safeDrawing.asPaddingValues().let { PaddingValues(pad, it.calculateTopPadding() + 20.dp, pad, it.calculateBottomPadding() + 40.dp) }, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) { Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { if (folder != null) IconBtn(Glyph.CHEVRON_LEFT, "All projects") { folder = null }; Txt(folder ?: "Projects", Bench.t.large, modifier = Modifier.weight(1f).semantics { heading() }, max = 1); IconBtn(Glyph.CALCULATOR, "Calculators") { sums = true }; IconBtn(Glyph.FOLDER_PLUS, "New folder") { naming = "" to null }; IconBtn(Glyph.FILE_INPUT, "Import a project or netlist") { pick.launch(arrayOf("*/*")) }; IconBtn(Glyph.SETTINGS, "Settings", onClick = onSettings) }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { Field(q, { q = it }, "Search projects", Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(Bench.c.surface), "Search", glyph = Glyph.SEARCH, trailing = if (q.isEmpty()) null else ({ IconBtn(Glyph.X, "Clear search") { q = "" } })); Button(if (wide) "New project" else "New", glyph = Glyph.PLUS) { open(Project(s.newId(), "Untitled ${(rows?.count { it.name.startsWith("Untitled") } ?: 0) + 1}")) } }
                if (folder == null && q.isBlank() && folders.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { folders.sorted().forEach { f -> Chip("$f  ${rows.orEmpty().count { it.folder == f }}", glyph = Glyph.FOLDER) { folder = f } } }
                if (folder != null && rows.orEmpty().none { it.folder == folder }) Row(verticalAlignment = Alignment.CenterVertically) { Txt("This folder is empty. Hold a project and choose Move to put it here.", Bench.t.body, Bench.c.ink2, Modifier.weight(1f)); Button("Remove folder", kind = Btn.PLAIN) { val f = folder!!; folder = null; scope.launch { s.settings.folder(f, false) } } }
                if (rows?.isEmpty() == true) Txt("Start with a new project, or open one of the examples below to see how a working circuit looks.", Bench.t.body, Bench.c.ink2, Modifier.widthIn(max = 560.dp)); if (q.isNotBlank() && list.isEmpty()) Txt("No project of yours is called \"$q\".", Bench.t.body, Bench.c.ink2) } }
            items(list, key = { it.id }) { r -> Card(r.name, "${r.parts} ${if (r.parts == 1) "part" else "parts"}, ${ago(r.changed)}", { rememberThumb(s, r) }, listOf(MenuItem("Rename", Glyph.PENCIL) { naming = r.name to r }, MenuItem("Duplicate", Glyph.COPY) { saving { load(s, r.id)?.let { s.save(it.copy(id = s.newId(), name = it.name + " copy"), r.folder) } } }, MenuItem("Move to folder", Glyph.FOLDER) { moving = r },
                MenuItem("Share", Glyph.SHARE_2) { scope.launch { load(s, r.id)?.let { p -> Export.share(context, "${p.name}.bench", "application/octet-stream", java.io.ByteArrayOutputStream().also { ProjectFile.write(p, it) }.toByteArray()) } } }, MenuItem("Delete", Glyph.TRASH, danger = true) { ask = r })) { onOpen(r.id) } }
            val k = q.trim().lowercase(); val found = Examples.groups.mapValues { (g, l) -> l.filter { if (k.isEmpty()) group == null || g == group else k in it.title.lowercase() || k in it.about.lowercase() || k in g.lowercase() } }.filterValues { it.isNotEmpty() }
            if (folder == null && found.isNotEmpty()) { item(span = { GridItemSpan(maxLineSpan) }) { Column(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp)) { Txt("Examples", Bench.t.title, modifier = Modifier.semantics { heading() }); if (q.isBlank()) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { Chip("All ${Examples.all.size}", group == null) { group = null }; Examples.groups.forEach { (g, l) -> Chip("$g ${l.size}", group == g) { group = g } } } } }
                found.forEach { (g, l) -> item(key = "group-$g", span = { GridItemSpan(maxLineSpan) }) { Txt(g, Bench.t.head, Bench.c.ink2, Modifier.padding(top = 6.dp).semantics { heading() }) }
                    items(l, key = { "ex-" + it.id }) { e -> Card(e.title, e.about, { val b by produceState<ImageBitmap?>(null, e) { value = withContext(Dispatchers.Default) { val p = e.build(s.library); Export.png(s.drawing, p, 480, 320).let { BitmapFactory.decodeByteArray(it, 0, it.size) }.asImageBitmap() } }; b }, emptyList()) { open(e.build(s.library).copy(id = s.newId())) } } } } } }
    Sheet(sums, "Calculators", { sums = false }, 0.9f) { CalculatorList() }
    ask?.let { r -> Ask("Delete ${r.name}?", "The project and its saved versions are removed from this device. This cannot be undone.", { ask = null }) { Button("Delete", Modifier.fillMaxWidth(), Btn.DANGER) { ask = null; saving { s.delete(r.id) } }; Button("Keep it", Modifier.fillMaxWidth(), Btn.PLAIN) { ask = null } } }
    error?.let { (a, b) -> Ask(a, b, { error = null }) { Button("OK", Modifier.fillMaxWidth()) { error = null } } }
    naming?.let { (start, r) -> var t by remember(start, r) { mutableStateOf(start) }; Ask(if (r == null) "New folder" else "Rename project", "", { naming = null }) { Field(t, { t = it }, "Name", Modifier.fillMaxWidth(), if (r == null) "Semester 1" else ""); Button("Save", Modifier.fillMaxWidth(), enabled = t.isNotBlank()) { naming = null; saving { if (r == null) s.settings.folder(t.trim(), true) else load(s, r.id)?.let { s.save(it.copy(name = t.trim().take(80)), r.folder) } } } } }
    moving?.let { r -> Ask("Move ${r.name}", if (folders.isEmpty()) "Make a folder first, with the folder button at the top." else "", { moving = null }) { Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) { Group { Item("No folder", glyph = Glyph.LIST, onClick = { moving = null; saving { s.index.put(r.copy(folder = null)) } }); folders.sorted().forEach { f -> Divider(); Item(f, glyph = Glyph.FOLDER, onClick = { moving = null; saving { s.index.put(r.copy(folder = f)) } }) } } } } }
}

/** A drawing on a piece of the mat: the circuit is the picture. */
@Composable private fun Card(title: String, about: String, picture: @Composable () -> ImageBitmap?, menu: List<MenuItem>, onOpen: () -> Unit) { var at by remember { mutableStateOf<IntOffset?>(null) }; val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }; val c = Bench.c; val h = Bench.haptics
    Column(Modifier.press(src, 0.97f).combinedClickable(src, null, role = Role.Button, onLongClickLabel = if (menu.isEmpty()) null else "Options", onLongClick = if (menu.isEmpty()) null else ({ h.hold(); at = IntOffset(40, 120) }), onClick = onOpen).semantics(mergeDescendants = true) {}) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.5f).clip(RoundedCornerShape(Round.bar)).background(c.surface).border(0.5.dp, c.line, RoundedCornerShape(Round.bar))) { picture()?.let { Image(it, null, Modifier.fillMaxSize().padding(6.dp), contentScale = ContentScale.Fit, colorFilter = ColorFilter.tint(c.wire)) }; if (menu.isNotEmpty()) Box(Modifier.align(Alignment.TopEnd)) { IconBtn(Glyph.ELLIPSIS, "Options for $title", tint = c.ink2) { at = IntOffset(0, 90) }; ContextMenu(at, menu, title) { at = null } } }
        Txt(title, Bench.t.head, modifier = Modifier.padding(start = 4.dp, top = 8.dp, end = 4.dp), max = 1); Txt(about, Bench.t.small, c.ink2, Modifier.padding(horizontal = 4.dp), 3) } }

@Composable private fun rememberThumb(s: Services, r: ProjectRow): ImageBitmap? { val b by produceState<ImageBitmap?>(null, r.id, r.changed) { value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(s.thumb(r.id).path)?.asImageBitmap() } }; return b }
private suspend fun load(s: Services, id: String) = withContext(Dispatchers.IO) { runCatching { s.store.load(id).project }.getOrNull() }
private fun ago(t: Long): String { val m = (System.currentTimeMillis() - t) / 60_000; return when { m < 1 -> "just now"; m < 60 -> "$m min ago"; m < 1440 -> "${m / 60} h ago"; m < 2880 -> "yesterday"; else -> java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(t) } }

sealed interface Import { class Ok(val project: Project, val note: String?) : Import; class Bad(val why: String) : Import }
/** Opens a BENCH project or a SPICE netlist. The file may be broken or hostile, so every failure ends in a sentence, never a crash. */
suspend fun importFile(s: Services, c: android.content.Context, uri: android.net.Uri): Import = withContext(Dispatchers.IO) { try { val (name, b) = Export.read(c, uri)
    if (b.size > 3 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte()) Import.Ok(ProjectFile.read(b.inputStream()).copy(id = s.newId()), null)
    else { val t = ModelIndex.decode(b); if (t.trimStart().startsWith("Version 4", true)) return@withContext Import.Bad("This is an LTspice drawing (.asc). In LTspice, choose View, SPICE Netlist, save that text and import it here.")
        if (t.any { it == '\u0000' }) return@withContext Import.Bad("$name is not a BENCH project or a SPICE netlist.")
        val i = Netlists(s.library).import(t, name.substringBeforeLast('.').take(60)); if (i.project.circuit.parts.isEmpty()) Import.Bad("No parts were found in $name. A SPICE netlist has lines such as R1 in out 1k.")
        else Import.Ok(i.project.copy(id = s.newId()), i.notConverted.takeIf { it.isNotEmpty() }?.let { l -> l.take(12).joinToString("\n") + if (l.size > 12) "\nand ${l.size - 12} more" else "" }) }
} catch (e: BadProjectException) { Import.Bad(e.message ?: "It is damaged.") } catch (e: OutOfMemoryError) { Import.Bad("The file is too large for this device.") } catch (e: Exception) { Import.Bad(e.message ?: "It could not be read.") } }
