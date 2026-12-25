package bench.app.editor

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import bench.app.design.*
import bench.board.*
import bench.model.*
import bench.schematic.Item
import kotlinx.coroutines.*

/** Where the breadboard and the drawing are not the same. Nothing is changed until somebody says which of the two is right. */
@Stable class Compare(private val m: EditorModel) { private val tool by lazy { Differences(m.lib) }
    var list by mutableStateOf<List<Difference>>(emptyList()); private set
    /** The one whose pins are marked in both views. */ var shown by mutableStateOf<Difference?>(null); var busy by mutableStateOf(false); private set
    suspend fun look(p: Project) { if (p.breadboard.parts.isEmpty()) { list = emptyList(); shown = null; return }; delay(300); val l = withContext(Dispatchers.Default) { tool.list(p) }; list = l; if (shown !in l) shown = null }
    fun say(d: Difference) = tool.say(m.project, d)
    fun show(d: Difference) { shown = if (shown == d) null else d; m.selection = if (shown == null) emptySet() else when (d) { is Difference.NotBuilt -> setOf(d.part); is Difference.NotDrawn -> setOf(d.part); else -> emptySet() }.mapTo(LinkedHashSet<Item>()) { Item.Sym(it, 0) } }
    /** The marked pins, the odd ones out first. */ val marks: Pair<Set<PinRef>, Set<PinRef>>? get() = when (val d = shown) { is Difference.Apart -> d.pieces; is Difference.Joined -> d.pieces; else -> null }?.let { it.last() to it.dropLast(1).flatten().toSet() }
    private suspend fun change(what: String, sorry: String, f: (Project) -> Project?) { val p = m.project; busy = true; try { val q = withContext(Dispatchers.Default) { f(p) }; if (q == null || q == p) m.message = sorry else if (p === m.project) m.edit(what) { q } } finally { busy = false } }
    suspend fun fix(d: Difference, board: Boolean) = change(if (board) "Change the breadboard" else "Change the schematic", if (board) "There is no room on the breadboard to do this by itself. Move or unlock something, or change it by hand" else "This cannot be redrawn by itself. Change it by hand") { /* The circuit may have changed while the list was still being made. */ if (d !in tool.list(it)) null else if (board) tool.board(it, d) else tool.sheet(it, d) }
    /** A schematic for what so far is only on the breadboard. */ suspend fun draw() = change("Draw what is plugged in", "Everything on the breadboard is drawn already") { tool.drawAll(it) }
    suspend fun match(board: Boolean) = change(if (board) "Match the schematic" else "Match the breadboard", "Nothing can be changed by itself here") { tool.match(it, board) } }

/** The list, with a button for each side. */
@Composable fun ComparePanel(m: EditorModel, modifier: Modifier = Modifier) { val k = m.compare; val scope = rememberCoroutineScope(); val c = Bench.c
    if (k.list.isEmpty()) { Txt(if (m.project.breadboard.parts.isEmpty()) "Nothing is plugged in yet, so there is nothing to compare." else "The breadboard and the schematic are the same.", Bench.t.body, c.ink2, modifier.padding(20.dp)); return }
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Txt("Tap one to see its pins. Then say which side to change; undo takes it back.", Bench.t.small, c.ink2) }
        // A long list is mostly dealt with at once, so that comes first.
        if (k.list.size > 3) item { All(k) }
        items(k.list) { d -> val on = k.shown == d; Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Round.group)).background(if (on) c.accent.copy(alpha = 0.14f) else c.group).clickable(onClickLabel = "Show the pins") { k.show(d) }.semantics { selected = on }.padding(12.dp), Arrangement.spacedBy(8.dp)) { Txt(k.say(d), Bench.t.body)
            val (b, s) = when (d) { is Difference.NotBuilt -> "Plug it in" to "Delete from the drawing"; is Difference.NotDrawn -> "Take it off" to "Draw it"; is Difference.Apart -> "Lay a wire" to "Separate in the drawing"; is Difference.Joined -> "Separate on the board" to "Join in the drawing" }
            for ((t, board) in listOf(b to true, s to false)) Button(t, Modifier.fillMaxWidth(), kind = Btn.TINTED, glyph = if (board) Glyph.GRID_3X3 else Glyph.PENCIL, enabled = !k.busy) { scope.launch { k.fix(d, board) } } } }
        if (k.list.size in 2..3) item { All(k) } } }
@Composable private fun All(k: Compare) { val scope = rememberCoroutineScope(); val c = Bench.c
    Column(Modifier.padding(top = 6.dp), Arrangement.spacedBy(8.dp)) { Txt("All at once. This adds and rewires, and takes no part away.", Bench.t.small, c.ink2)
            Button("Change the breadboard", Modifier.fillMaxWidth(), glyph = Glyph.GRID_3X3, enabled = !k.busy) { scope.launch { k.match(true) } }; Button("Change the drawing", Modifier.fillMaxWidth(), glyph = Glyph.PENCIL, enabled = !k.busy) { scope.launch { k.match(false) } } } }
