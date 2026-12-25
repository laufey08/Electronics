package bench.app.editor

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.*
import bench.app.*
import bench.app.design.*
import bench.app.board.*
import bench.app.pcb.*
import bench.pcb.layers
import bench.app.wave.Results
import bench.board.Thing
import bench.model.*
import bench.schematic.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

private enum class Panel { SETUP, CHECKS, LIBRARY, INSPECTOR, LOOK, RUN, ROOM, COMPARE, STEPS }

@Composable fun EditorScreen(m: EditorModel, onBack: () -> Unit) {
    val dens = LocalDensity.current; val v = remember(m) { Viewport(dens.density) }; val b = remember(m) { BoardModel(m) }; val board = m.face == Face.BOARD; val pcb = m.face == Face.PCB; val pv = remember(m) { Viewport(dens.density) }; val pm = remember(m) { PcbModel(m) }; val solid = remember(m) { SolidState() }; var held by remember { mutableStateOf<Triple<IntOffset, bench.pcb.Hit?, Nm>?>(null) }; var touched by remember { mutableStateOf<Pair<IntOffset, Thing?>?>(null) }; var panel by remember { mutableStateOf<Panel?>(null) }; var menu by remember { mutableStateOf<Triple<IntOffset, Item?, Pt>?>(null) }; val focus = remember { FocusRequester() }; val scope = rememberCoroutineScope()
    LaunchedEffect(m) { runCatching { focus.requestFocus() } }
    BackHandler { when { panel != null -> panel = null; pcb -> if (pm.path.isNotEmpty() || pm.tool != PcbTool.Hand) pm.choose(PcbTool.Hand) else if (pm.solid) pm.solid = false else if (m.selection.isNotEmpty() || pm.picked.isNotEmpty()) pm.clear() else onBack(); board && b.tool != BoardTool.Hand -> b.choose(BoardTool.Hand); board && (b.wire != null || b.hole != null || m.selection.isNotEmpty()) -> b.clear(); board -> onBack(); m.path.isNotEmpty() -> m.path = emptyList(); m.tool != Tool.Select -> m.choose(Tool.Select); m.selection.isNotEmpty() -> m.selection = emptySet(); m.sheet != Sheet.ROOT -> m.open(Sheet.ROOT); else -> onBack() } }
    BoxWithConstraints(Modifier.fillMaxSize().background(Bench.c.mat).focusRequester(focus).focusable().onKeyEvent { if (pcb) pcbKey(it, pm, pv) else if (board) boardKey(it, m, b) else key(it, m, v, scope, m.live) { panel = Panel.SETUP } }) {
        val wide = maxWidth >= 720.dp; /* An upright tablet. */ val slim = maxWidth < 840.dp; val roomy = maxWidth >= (if (pcb && pm.solid) 1300.dp else if (pcb) 1220.dp else 1160.dp); val height = maxHeight; /* The view switch gets a row of its own when it does not fit between the two bars, on narrow screens or with large letters. */ var beside by remember { mutableStateOf(IntSize.Zero) }; var switch by remember { mutableIntStateOf(0) }; val aside = with(dens) { val w = maxWidth.roundToPx(); val gap = 18.dp.roundToPx(); val lo = beside.width + gap; val hi = w - beside.height - gap - switch; /* Between the bars, as near to the middle as they allow. */ if (lo > hi) null else ((w - switch) / 2).coerceIn(lo, hi) - (w - switch) / 2 }; val inline = maxWidth >= 900.dp && aside != null; val bar = if (inline) 68.dp else 124.dp; val top = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
        var shelf by remember(m) { mutableStateOf(m.project.circuit.parts.isEmpty()) }; /* The steps of the board stand open from the start, the library does not. */ var steps by remember(m) { mutableStateOf(true) }; val left = if (pcb) steps else shelf; fun left(on: Boolean) { if (pcb) steps = on else shelf = on }; var right by remember { mutableStateOf(!slim) }
        val code = m.code.open && !pcb; val kept by m.s.settings.resultsPlace.collectAsState(null); val codeKept by remember(slim) { m.s.settings.codePlace(slim) }.collectAsState(null); var moved by remember(code, slim) { mutableStateOf<Place?>(null) }; val chosen = moved ?: (if (code) codeKept else kept) ?: Place(); /* Beside the circuit needs width; a phone gets the bottom instead. */ val sides = maxWidth >= 600.dp; val full = maxWidth; val place = if (!sides && (chosen.dock == Dock.LEFT || chosen.dock == Dock.RIGHT)) chosen.copy(dock = Dock.BOTTOM) else chosen; fun keep() { val p = moved ?: return; scope.launch { if (code) m.s.settings.setCodePlace(p, slim) else m.s.settings.setResultsPlace(p) } }; fun put(p: Place) { moved = p }
        val out = (m.showResults || code) && !pcb; val least = (320.dp / maxWidth).coerceIn(0.25f, 0.6f); val low = out && place.dock == Dock.BOTTOM; /* The buttons of Android lie over the lower edge. */ val nav = if (low) 0.dp else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(); val side = if (out && (place.dock == Dock.LEFT || place.dock == Dock.RIGHT)) maxWidth * place.side.coerceAtLeast(least) else 0.dp
        val tight = full - side < 500.dp; val padL = if (place.dock == Dock.LEFT) side else 0.dp; val padR = if (place.dock == Dock.RIGHT) side else 0.dp
        // Results at the side take the place of the panel that stood there, and give it back when they leave.
        LaunchedEffect(side > 0.dp, place.dock) { if (side > 0.dp) { val l = place.dock == Dock.LEFT; val was = if (l) left else right; if (was) { if (l) left(false) else right = false; try { awaitCancellation() } finally { if (l) left(true) else right = true } } } }
        // On a tablet the light stands beside the bench, so that the bench shows every change at once.
        val room = wide && board && panel == Panel.ROOM; val compare = wide && panel == Panel.COMPARE; val around = @Composable { Column(Modifier.verticalScroll(rememberScrollState())) { RoomPanel(b.room) { r, done -> b.room = r; if (done) scope.launch { m.s.settings.setRoom(r) } } } }
        val resultsH = if (low) height * place.bottom else 0.dp
        // Tell the canvas what is hidden behind panels, so "fit" uses the free space.
        val inset = with(dens) { Rect((padL + if (wide && left) 316.dp else 0.dp).toPx(), (top + bar + 60.dp).toPx(), (padR + if (wide && (right || room || compare)) 316.dp else 0.dp).toPx(), (if (roomy || (if (pcb) pm.parts.isEmpty() && pm.picked.isEmpty() && pm.tool == PcbTool.Hand else if (board) b.quiet else m.tool == Tool.Select && m.selection.isEmpty())) 84.dp else 146.dp).plus(nav).toPx()) }; SideEffect { v.inset = inset; pv.inset = inset }
        LaunchedEffect(out, wide, place.dock) { if (out) { delay(16); m.fitRequest++; /* A first result brings a hint over the drawing a moment later. */ if (!board && m.tool != Tool.Probe && withTimeoutOrNull(5000) { snapshotFlow { m.tool }.first { it == Tool.Probe } } != null) { delay(16); m.fitRequest++ } } }
        Column(Modifier.fillMaxSize().then(if (code && low) Modifier.imePadding() else Modifier)) {
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                if (pcb) { if (pm.solid) SolidView(pm, solid, b.room, inset) else { PcbCanvas(pm, pv, { o, h, n -> if (h != null && !(h is bench.pcb.Hit.OfPart && h.part in pm.ids || h.id in pm.picked)) pm.pick(h, false); held = Triple(o, h, n) }); PcbMenu(pm, held) { held = null } } }
                else if (board) { BoardView(b, inset, { o, t -> if (t != null && t !is Thing.OfBoard && !(t is Thing.OfPart && b.parts.any { it.part == t.id })) b.select(t); touched = o to t }); BoardMenu(b, touched) { touched = null }; EmptyBench(b, Modifier.align(Alignment.Center)) }
                else { SchematicCanvas(m, v, { o, i, g -> if (i != null && i !in m.selection) m.selection = m.whole(i); menu = Triple(o, i, g) }); CanvasMenu(m, menu, v) { menu = null } }
                // On an upright tablet the toolbar reaches under the panels, so they stop above it.
                val under = (if (roomy) 12.dp else if (if (pcb) pm.parts.isEmpty() && pm.picked.isEmpty() && pm.tool == PcbTool.Hand && pm.busy == null else if (board) b.quiet else m.tool == Tool.Select && m.selection.isEmpty()) 76.dp else 138.dp) + nav
                Box(Modifier.fillMaxSize().padding(start = padL, end = padR)) {
                if (wide) { SidePanel(left, true, top + bar, under) { if (pcb) StepPanel(pm, Modifier.fillMaxSize()) else Shelf(m, b) {} }; SidePanel(right || room || compare, false, top + bar, under) { if (compare) Column { Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = Space.s, top = 4.dp), verticalAlignment = Alignment.CenterVertically) { Txt("Differences", Bench.t.title, modifier = Modifier.weight(1f)); IconBtn(Glyph.X, "Close differences") { panel = null } }; ComparePanel(m) } else if (pcb) PcbInspector(pm, Modifier.fillMaxSize()) else if (!room) Inspector(m, Modifier.fillMaxSize()) else Column { Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = Space.s, top = 4.dp), verticalAlignment = Alignment.CenterVertically) { Txt("Light and table", Bench.t.title, modifier = Modifier.weight(1f)); IconBtn(Glyph.X, "Close light and table") { panel = null } }; around() } } }
                val foot = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp).then(if (low) Modifier else Modifier.navigationBarsPadding())
                if (pcb) PcbTools(pm, solid, foot, wide, { panel = Panel.STEPS }) { panel = Panel.INSPECTOR } else if (board) BoardTools(b, foot, wide, tight, { panel = Panel.LIBRARY }, { panel = if (panel == Panel.ROOM) null else Panel.ROOM }) { panel = Panel.INSPECTOR } else Tools(m, foot, wide, roomy, tight, { panel = Panel.LIBRARY }) { panel = Panel.INSPECTOR }
                }
                if (out && !low) ResultsCard(m, if (board) b else null, place, top + bar, least, sides, ::put, ::keep)
            }
            if (low) { val now by rememberUpdatedState(place); Grip(false, ::keep) { d -> put(now.copy(bottom = (now.bottom - with(dens) { d.toDp() } / height).coerceIn(0.2f, 0.85f))) }; Lower(m, if (board) b else null, Modifier.fillMaxWidth().height(resultsH).navigationBarsPadding(), Modifier, place.dock, sides) { put(place.copy(dock = it)); keep() } } }
        TopBar(m, wide, slim, left, right, { left(!left) }, { right = !right }, onBack, { panel = Panel.CHECKS }, { panel = Panel.SETUP }, { panel = Panel.COMPARE }, if (board) b else null, pcb, { beside = it }, Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)))
        Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(top = top + if (inline) 8.dp else 68.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) { FloatBar(Modifier.offset { IntOffset(if (inline) aside ?: 0 else 0, 0) }.onSizeChanged { switch = it.width }) { Row(verticalAlignment = Alignment.CenterVertically) { Segmented(Face.entries.map { it to it.label }, m.face) { m.path = emptyList(); b.choose(BoardTool.Hand); pm.choose(PcbTool.Hand); m.face = it }; m.compare.list.size.let { n -> if (n > 0 && !b.guiding) Button("$n", Modifier.semantics { contentDescription = if (n == 1) "1 difference between the views" else "$n differences between the views" }, kind = Btn.PLAIN, glyph = Glyph.SPLIT) { panel = if (panel == Panel.COMPARE) null else Panel.COMPARE } } } }; Column(Modifier.padding(start = padL, end = padR), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) { if (!pcb) Transport(if (board) b.live else m.live, { panel = Panel.RUN }, { panel = Panel.LOOK }); if (roomy && !board && !pcb) Hint(m, true) {}; if (!board && !pcb) Alarm(m, m.live)
            if (pcb) {} else if (!wide && board && !m.showResults) FloatBar { Button("Instruments", kind = Btn.PLAIN, glyph = Glyph.ACTIVITY) { m.showResults = true } } else if (!wide && m.done.isNotEmpty() && !m.showResults) FloatBar { Button("Show results", kind = Btn.PLAIN, glyph = Glyph.ACTIVITY) { m.showResults = true } } } }
        LearnSheet(m)
        Sheet(panel == Panel.SETUP, "Analysis", { panel = null }, 0.88f) { AnalysisSetup(m) { panel = null; m.run() } }
        val look by m.s.settings.motion.collectAsState(null); LaunchedEffect(look) { look?.let { m.live.look = it; b.live.look = it } }
        val how by m.s.settings.run.collectAsState(null); LaunchedEffect(how) { how?.let { m.live.setup = it; b.live.setup = it } }
        Sheet(panel == Panel.RUN, "Run settings", { panel = null }, 0.85f) { Column(Modifier.verticalScroll(rememberScrollState())) { RunPanel(if (board) b.live else m.live) { r -> m.live.setup = r; b.live.setup = r; scope.launch { m.s.settings.setRun(r) } }; Button("Current, lights and colours", Modifier.padding(16.dp).fillMaxWidth(), kind = Btn.TINTED, glyph = Glyph.EYE) { panel = Panel.LOOK } } }
        Sheet(panel == Panel.LOOK, "What the running circuit shows", { panel = null }, 0.8f) { Column(Modifier.verticalScroll(rememberScrollState())) { LookPanel(m.live.look) { l -> m.live.look = l; b.live.look = l; scope.launch { m.s.settings.setMotion(l) } } } }
        val saved by m.s.settings.room.collectAsState(null); LaunchedEffect(saved) { saved?.let { b.room = it } }
        if (!wide) Sheet(panel == Panel.ROOM, "Light and table", { panel = null }, 0.45f, dim = false) { around() }
        LaunchedEffect(m.project.circuit, m.project.breadboard, m.project.schematic) { m.compare.look(m.project) }; LaunchedEffect(panel) { if (panel != Panel.COMPARE) m.compare.shown = null }
        if (!wide) Sheet(panel == Panel.COMPARE, "Differences", { panel = null }, 0.5f, dim = false) { ComparePanel(m) }
        Sheet(panel == Panel.CHECKS, "Wiring checks", { panel = null }, 0.6f) { Checks(m) { panel = null } }
        if (!wide) { Sheet(panel == Panel.STEPS, "The board, step by step", { panel = null }, 0.8f) { StepPanel(pm, Modifier.fillMaxWidth()) { panel = null } }; Sheet(panel == Panel.LIBRARY, "Library", { panel = null }, 0.9f) { Shelf(m, b) { panel = null } }; Sheet(panel == Panel.INSPECTOR, if (pcb) "Inspector" else if (m.selection.isEmpty()) "Circuit" else "Inspector", { panel = null }, 0.8f) { if (pcb) PcbInspector(pm, Modifier.weight(1f, false)) else Inspector(m, Modifier.weight(1f, false)) } }
        if (pm.filesOpen) FilesView(pm) { pm.filesOpen = false }
        Toast(m, Modifier.align(Alignment.BottomCenter).padding(bottom = if (low) resultsH + 168.dp else 168.dp).navigationBarsPadding())
        Prompts(m)
    }
}

/** The library, which places on whichever view is open. */
@Composable private fun Shelf(m: EditorModel, b: BoardModel, onPicked: () -> Unit) { val board = m.face == Face.BOARD
    LibraryPanel(m, Modifier.fillMaxSize(), if (board) b.waiting else emptyList(), { b.choose(BoardTool.Place(it.definition, it.id)); onPicked() }) { t -> if (!board) m.choose(t) else if (t.def.v.startsWith(Sheet.PREFIX)) m.message = "Sheets are drawings. Place their parts one by one" else b.choose(BoardTool.Place(t.def, saved = t.saved)); onPicked() } }

@Composable private fun BoxScope.SidePanel(open: Boolean, start: Boolean, top: Dp, bottom: Dp, content: @Composable () -> Unit) {
    val x by animateFloatAsState(if (open) 0f else 1f, Bench.motion.settle(), label = "panel"); if (x > 0.99f) return
    Box(Modifier.align(if (start) Alignment.TopStart else Alignment.TopEnd).padding(start = 12.dp, end = 12.dp, top = top, bottom = bottom).width(300.dp).fillMaxHeight().graphicsLayer { translationX = (if (start) -1 else 1) * x * 330.dp.toPx() }.shadow(10.dp, RoundedCornerShape(Round.bar)).clip(RoundedCornerShape(Round.bar)).background(Bench.c.surface)) { content() } }

/** The panel that can be moved: results of the schematic, instruments of the bench. */
@Composable private fun Lower(m: EditorModel, b: BoardModel?, modifier: Modifier, bar: Modifier, dock: Dock, sides: Boolean, onDock: (Dock) -> Unit) = if (m.code.open) bench.app.code.CodePanel(m, b?.live ?: m.live, modifier.imePadding(), bar, dock, sides, onDock) { m.code.open = false } else if (b != null) Instruments(b, b.meterWanted, { b.meterWanted = false }, modifier, bar, dock, sides, onDock) { m.showResults = false } else if (m.instruments) Instruments(m.leads, m.meterWanted, { m.meterWanted = false }, modifier, bar, dock, sides, onDock) { m.showResults = false; m.instruments = false } else Results(m, modifier, bar, dock, sides, onDock) { m.showResults = false }

@Composable private fun Grip(upright: Boolean, onDone: () -> Unit, onDrag: (Float) -> Unit) { val move by rememberUpdatedState(onDrag); val done by rememberUpdatedState(onDone); val o = if (upright) Orientation.Horizontal else Orientation.Vertical
    Box((if (upright) Modifier.fillMaxHeight().width(22.dp) else Modifier.fillMaxWidth().height(22.dp)).background(Bench.c.surface).draggable(rememberDraggableState { move(it) }, o, onDragStopped = { done() }).semantics { contentDescription = "Resize results"; customActions = listOf(CustomAccessibilityAction("Move the edge up or left") { move(-120f); done(); true }, CustomAccessibilityAction("Move the edge down or right") { move(120f); done(); true }) }, Alignment.Center) {
        Box((if (upright) Modifier.size(5.dp, 38.dp) else Modifier.size(38.dp, 5.dp)).clip(CircleShape).background(Bench.c.line)) } }

/** The results beside the circuit, or in a window that is moved by its top bar and resized by its corner. */
@Composable private fun BoxScope.ResultsCard(m: EditorModel, b: BoardModel?, place: Place, top: Dp, least: Float, sides: Boolean, put: (Place) -> Unit, keep: () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, top = top, bottom = 12.dp).navigationBarsPadding()) {
    val now by rememberUpdatedState(place); val room = constraints; val float = place.dock == Dock.FLOAT; val shape = RoundedCornerShape(Round.bar); val w0 = maxWidth; val h0 = maxHeight
    val small = 320.dp / w0; val low = 240.dp / h0; val w = w0 * place.w.coerceIn(small.coerceAtMost(1f), 1f); val h = h0 * place.h.coerceIn(low.coerceAtMost(1f), 1f)
    // Swallows touches, so that a tap beside a button does not reach the circuit behind.
    val card = Modifier.shadow(10.dp, shape).clip(shape).background(Bench.c.surface).pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
    fun dock(d: Dock) { put(now.copy(dock = d)); keep() }
    if (!float) Row(Modifier.align(if (place.dock == Dock.LEFT) Alignment.CenterStart else Alignment.CenterEnd).width(w0 * place.side.coerceAtLeast(least)).fillMaxHeight().then(card)) {
        val edge = @Composable { Grip(true, keep) { d -> put(now.copy(side = (now.side.coerceAtLeast(least) + (if (now.dock == Dock.LEFT) d else -d) / room.maxWidth).coerceIn(least, 0.75f))) } }
        if (place.dock == Dock.RIGHT) edge(); Lower(m, b, Modifier.weight(1f).fillMaxHeight(), Modifier, place.dock, true, ::dock); if (place.dock == Dock.LEFT) edge() }
    else { val dens = LocalDensity.current; val freeX = with(dens) { (w0 - w).toPx() }.coerceAtLeast(1f); val freeY = with(dens) { (h0 - h).toPx() }.coerceAtLeast(1f); val fx by rememberUpdatedState(freeX); val fy by rememberUpdatedState(freeY)
        Box(Modifier.offset { IntOffset((now.x * fx).toInt(), (now.y * fy).toInt()) }.size(w, h).then(card)) {
            val bar = Modifier.pointerInput(Unit) { detectDragGestures(onDragEnd = { keep() }) { c, d -> c.consume(); put(now.copy(x = (now.x + d.x / fx).coerceIn(0f, 1f), y = (now.y + d.y / fy).coerceIn(0f, 1f))) } }
            Column { Box(bar.fillMaxWidth().height(18.dp).semantics { contentDescription = "Move the results window" }, Alignment.Center) { Box(Modifier.size(38.dp, 5.dp).clip(CircleShape).background(Bench.c.line)) }
                Lower(m, b, Modifier.weight(1f).fillMaxWidth().padding(bottom = 16.dp), bar, place.dock, sides, ::dock) }
            val line = Bench.c.ink2
            // The opposite corner stays where it is while this one follows the finger.
            Canvas(Modifier.align(Alignment.BottomEnd).size(44.dp).semantics { contentDescription = "Resize the results window" }.pointerInput(Unit) { detectDragGestures(onDragEnd = { keep() }) { c, d -> c.consume(); val p = now
                val x = p.x * fx; val y = p.y * fy; val W = room.maxWidth.toFloat(); val H = room.maxHeight.toFloat(); val nw = (W - fx + d.x).coerceIn(small.coerceAtMost(1f) * W, W - x); val nh = (H - fy + d.y).coerceIn(low.coerceAtMost(1f) * H, H - y)
                put(p.copy(w = nw / W, h = nh / H, x = if (W - nw < 1f) 0f else (x / (W - nw)).coerceIn(0f, 1f), y = if (H - nh < 1f) 0f else (y / (H - nh)).coerceIn(0f, 1f))) } }) {
                for (k in 1..3) { val q = k * 5.dp.toPx(); val e = 9.dp.toPx(); drawLine(line, androidx.compose.ui.geometry.Offset(size.width - e - q, size.height - e), androidx.compose.ui.geometry.Offset(size.width - e, size.height - e - q), 1.5.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round) } } } } }

@Composable private fun TopBar(m: EditorModel, wide: Boolean, slim: Boolean, left: Boolean, right: Boolean, onLeft: () -> Unit, onRight: () -> Unit, onBack: () -> Unit, onChecks: () -> Unit, onSetup: () -> Unit, onCompare: () -> Unit, bench: BoardModel?, /** The circuit board has nothing that runs. */ pcb: Boolean, /** How much the left and the right bar take. */ onWide: (IntSize) -> Unit, modifier: Modifier) {
    var one by remember { mutableIntStateOf(0) }; var two by remember { mutableIntStateOf(0) }; LaunchedEffect(one, two) { onWide(IntSize(one, two)) }
    val context = LocalContext.current; var menu by remember { mutableStateOf<IntOffset?>(null) }; val f = m.findings; val errors = f.count { it.error }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) { Row(Modifier.fillMaxWidth().padding(horizontal = if (wide) 12.dp else 6.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        FloatBar(Modifier.onSizeChanged { one = it.width }) { IconBtn(Glyph.CHEVRON_LEFT, "Back to projects", onClick = onBack); if (wide) IconBtn(if (pcb) Glyph.CIRCUIT_BOARD else Glyph.LIBRARY, (if (left) "Hide " else "Show ") + if (pcb) "the steps" else "library", on = left, onClick = onLeft)
            Box { Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(Round.group)).clickable(onClickLabel = "Project menu") { menu = IntOffset(0, (52 * context.resources.displayMetrics.density).toInt()) }.padding(horizontal = 10.dp).widthIn(max = if (slim) 130.dp else if (LocalDensity.current.fontScale > 1.15f) 200.dp else 260.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { Column(Modifier.weight(1f, false)) { Txt(m.project.name, Bench.t.head, max = 1); if (m.sheet != Sheet.ROOT) Txt(m.project.circuit.sheets[m.sheet]?.name ?: "", Bench.t.small, Bench.c.ink2, max = 1) }; GlyphIcon(Glyph.CHEVRON_DOWN, Bench.c.ink2, 16.dp) }; ProjectMenu(m, menu, onSetup.takeIf { !wide && bench == null && !pcb && m.code.parts.isNotEmpty() }, onCompare) { menu = null } } }
        Spacer(Modifier.weight(1f))
        if (wide || !pcb || f.isNotEmpty()) FloatBar(Modifier.onSizeChanged { two = it.width }) { if (wide) { IconBtn(Glyph.UNDO_2, m.undoLabel?.let { "Undo $it" } ?: "Undo", enabled = m.undoLabel != null) { m.undo() }; IconBtn(Glyph.REDO_2, m.redoLabel?.let { "Redo $it" } ?: "Redo", enabled = m.redoLabel != null) { m.redo() }; BarGap() }
            if (f.isNotEmpty()) Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(Round.group)).clickable(onClickLabel = "Show wiring checks", onClick = onChecks).padding(horizontal = 10.dp).semantics { contentDescription = "${f.size} wiring notes, $errors serious" }, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) { GlyphIcon(if (errors > 0) Glyph.CIRCLE_X else Glyph.TRIANGLE_EXCLAMATION_POINT, if (errors > 0) Bench.c.danger else Bench.c.warn, 20.dp); Txt("${f.size}", Bench.t.smallStrong) }
            val live = bench?.live ?: m.live
            // Analyses happen once and give plots. They keep a button of their own beside the circuit that simply runs.
            if (pcb) {} else if (m.running != null) { if (!slim) Txt(m.running!! + (m.progress?.let { " ${(it * 100).toInt()}%" } ?: ""), Bench.t.numberSmall, Bench.c.ink2, Modifier.padding(horizontal = 6.dp)); IconBtn(Glyph.SQUARE, "Stop the analysis", tint = Bench.c.danger, fill = true) { m.stop() } }
            else { if (bench == null && !live.on && (wide || m.code.parts.isEmpty())) { IconBtn(Glyph.SLIDERS_HORIZONTAL, "Analysis setup", onClick = onSetup); IconBtn(Glyph.CHART_LINE, "Analyse once: ${m.command}") { m.run() } }; PowerButton(live) }
            if (m.code.parts.isNotEmpty() && !pcb) { val o = m.code.open; IconBtn(Glyph.CODE_XML, if (o) "Hide the program" else "Program of the microcontroller", on = o) { if (o) m.code.open = false else m.code.show() } }
            if (wide) { if (!pcb) BarGap(); val r = m.showResults && !m.code.open; if (!pcb) IconBtn(Glyph.ACTIVITY, (if (r) "Hide " else "Show ") + if (bench != null) "the instruments" else "results", on = r) { m.showResults = !r }; IconBtn(Glyph.PANEL_RIGHT, if (right) "Hide inspector" else "Show inspector", on = right, onClick = onRight) } } }
        }
}

@Composable private fun ProjectMenu(m: EditorModel, at: IntOffset?, /** On a phone the button of the program takes the place of the analyses. */ onSetup: (() -> Unit)?, onCompare: () -> Unit, onClose: () -> Unit) { val c = LocalContext.current; val scope = rememberCoroutineScope(); val p = m.project; val n = p.name; val empty = m.draw.extents(p, m.sheet) == null
    fun export(what: String, mime: String, ext: String, f: () -> ByteArray) = scope.launch { try { val b = withContext(Dispatchers.Default) { f() }; Export.share(c, "$n.$ext", mime, b) } catch (e: Exception) { m.message = "$what could not be made: ${e.message}" } }
    var sub by remember { mutableStateOf<String?>(null) }
    ContextMenu(at.takeIf { sub == null }, listOf(MenuItem("Rename", Glyph.PENCIL) { m.prompt = Prompt.Rename(n) }, MenuItem("Sheets", Glyph.LAYERS) { sub = "sheets" }, MenuItem("Share or export", Glyph.SHARE_2) { sub = "export" }, MenuItem("Explain this circuit", Glyph.LIGHTBULB, enabled = p.circuit.parts.isNotEmpty()) { m.learn = Learn.About(emptySet()) }, MenuItem("Calculators", Glyph.CALCULATOR) { m.learn = Learn.Calculate }) + listOfNotNull(if (p.breadboard.parts.isEmpty()) null else MenuItem("Compare the two views", Glyph.SPLIT, act = onCompare), onSetup?.let { MenuItem("Analyse", Glyph.CHART_LINE, act = it) }), if (m.saved) "Saved" else "Saving…") { onClose() }
    when (sub) { "sheets" -> ContextMenu(IntOffset(0, 130), p.circuit.sheets.values.map { s -> MenuItem(s.name, if (s.id == m.sheet) Glyph.CHECK else null) { m.open(s.id) } } + MenuItem("New sheet", Glyph.PLUS) { m.prompt = Prompt.Sheet }, "Sheets") { sub = null }
        "export" -> ContextMenu(IntOffset(0, 130), listOf(MenuItem("Project file", Glyph.SHARE_2) { export("The file", "application/octet-stream", "bench") { java.io.ByteArrayOutputStream().also { ProjectFile.write(p, it) }.toByteArray() } }, MenuItem("SPICE netlist", Glyph.FILE_TEXT) { export("The netlist", "text/plain", "cir") { Netlists(m.s.library).export(p.drawn(), p.analyses.map { it.command }).toByteArray() } },
            MenuItem("KiCad project (ZIP)", Glyph.CIRCUIT_BOARD, enabled = !empty) { export("The KiCad project", "application/zip", "kicad.zip") { bench.pcb.KiCadProject(p, m.s.library).zip() } },
            MenuItem("Picture (PNG)", Glyph.IMAGE, enabled = !empty) { export("The picture", "image/png", "png") { Export.pngFull(m.draw, p, m.sheet) } }, MenuItem("Drawing (SVG)", Glyph.IMAGE, enabled = !empty) { export("The drawing", "image/svg+xml", "svg") { Export.svg(m.draw, p, m.sheet).toByteArray() } }, MenuItem("Document (PDF)", Glyph.FILE_TEXT, enabled = !empty) { export("The document", "application/pdf", "pdf") { Export.pdf(m.draw, p) } }), "Share or export") { sub = null } } }

/** What the current tool expects, or what can be done with the selection. */
@Composable private fun Hint(m: EditorModel, wide: Boolean, onInspector: () -> Unit) {
    val t = m.tool; val hint = when (t) { is Tool.Place -> "Tap to place ${t.saved?.name ?: m.lib.of(m.project.circuit, Part(PartId(""), "", t.def))?.name ?: "the sheet"}"; Tool.Wire -> if (m.path.isEmpty()) "Tap or drag from a pin" else "Tap each corner. The wire ends when it reaches something."; Tool.Bus -> "Draws a thick line for a group of signals. Connect members by name."; Tool.Probe -> "Tap a wire for voltage, a part for current. Hold for power."; is Tool.Touch -> "Tap the wire or pin for ${if (t.probe.startsWith("CH")) t.probe else "the ${t.probe.lowercase()} probe"}"; Tool.Ground -> "Tap where 0 V should be"; Tool.Net, Tool.Power, Tool.Port -> "Tap where the label belongs"; Tool.Text -> "Tap where the text belongs"; Tool.Select -> null }
    if (hint != null || m.selection.isNotEmpty()) FloatBar { Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        if (hint != null) { Txt(hint, Bench.t.small, Bench.c.ink2, Modifier.padding(horizontal = 12.dp).widthIn(max = if (wide) 420.dp else 250.dp)); if (t is Tool.Place) { IconBtn(Glyph.ROTATE_CW, "Rotate") { m.rotate() }; IconBtn(Glyph.FLIP, "Mirror") { m.mirror() } }; if (t is Tool.Touch && m.leads.where(t.probe) != null) IconBtn(Glyph.TRASH, "Take the probe away", tint = Bench.c.danger) { m.leads.remove(t.probe) }; Button("Done", kind = Btn.PLAIN) { m.choose(Tool.Select) } }
        else { m.group?.let { Txt(it.name, Bench.t.small, Bench.c.ink2, Modifier.padding(horizontal = 12.dp).widthIn(max = 200.dp), max = 1) }; Together(m); IconBtn(Glyph.ROTATE_CW, "Rotate") { m.rotate() }; IconBtn(Glyph.FLIP, "Mirror") { m.mirror() }; IconBtn(Glyph.COPY, "Duplicate") { m.duplicate() }; IconBtn(Glyph.TRASH, "Delete", tint = Bench.c.danger) { m.delete() }
            m.selectedParts.singleOrNull()?.let { p -> m.lib.of(m.project.circuit, p)?.fields?.firstOrNull { it.key == "value" && it.unit != "text" && it.choices.isEmpty() }?.let { f -> if (p.model == null) IconBtn(Glyph.KEYBOARD, "Change value of ${p.refDes}") { m.prompt = Prompt.Edit(p.id, f.key) } } }; if (!wide) IconBtn(Glyph.SLIDERS_HORIZONTAL, "Inspector", onClick = onInspector) } } }
}

@Composable private fun Tools(m: EditorModel, modifier: Modifier, wide: Boolean, hintOnTop: Boolean, tight: Boolean, onLibrary: () -> Unit, onInspector: () -> Unit) = Column(modifier.padding(horizontal = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
    val t = m.tool; if (!hintOnTop) Hint(m, wide && !tight, onInspector)
    if (hintOnTop || t !is Tool.Touch)
    FloatBar { Row(Modifier.horizontalScroll(rememberScrollState())) {
        if (!wide) { IconBtn(Glyph.PLUS, "Add a part", tint = Bench.c.accent, onClick = onLibrary); IconBtn(Glyph.UNDO_2, "Undo", enabled = m.undoLabel != null) { m.undo() }; IconBtn(Glyph.REDO_2, "Redo", enabled = m.redoLabel != null) { m.redo() } }
        @Composable fun b(g: Glyph, l: String, x: Tool) = IconBtn(g, l, on = t == x) { m.choose(if (t == x && x != Tool.Select) Tool.Select else x) }
        b(Glyph.MOUSE_POINTER_2, "Select", Tool.Select); IconBtn(Glyph.SQUARE_DASHED_MOUSE_POINTER, if (m.adding) "Select one at a time" else "Select several", on = m.adding) { m.several(); if (t != Tool.Select) m.choose(Tool.Select) }; b(Glyph.WIRE, "Wire", Tool.Wire); b(Glyph.GROUND, "Ground", Tool.Ground); b(Glyph.POWER, "Supply", Tool.Power); b(Glyph.TAG, "Net name", Tool.Net); b(Glyph.TYPE, "SPICE text", Tool.Text); b(Glyph.BUS, "Bus", Tool.Bus)
        if (m.sheet != Sheet.ROOT) b(Glyph.CORNER_DOWN_RIGHT, "Port", Tool.Port); if (m.done.isNotEmpty()) b(Glyph.CROSSHAIR, "Probe", Tool.Probe); IconBtn(Glyph.GAUGE, "Multimeter and oscilloscope", on = m.instruments && m.showResults && !m.code.open) { if (m.instruments && m.showResults && !m.code.open) { m.showResults = false; m.instruments = false } else m.leads.open(true) }; IconBtn(Glyph.MAXIMIZE, "Fit the circuit to the screen") { m.fitRequest++ } } }
}

@Composable private fun CanvasMenu(m: EditorModel, at: Triple<IntOffset, Item?, Pt>?, v: Viewport, onClose: () -> Unit) { if (at == null) return; val (o, item, g) = at; val part = (item as? Item.Sym)?.let { m.project.circuit.parts[it.part] }; val terms = part?.let { m.lib.of(m.project.circuit, it) }?.terminals.orEmpty()
    ContextMenu(o, buildList { if (item != null) {
            if (m.latest?.result?.runs?.get(0)?.plots?.any { it.sweep != null } == true) { if (part != null) { add(MenuItem("Plot power", Glyph.ZAP) { m.probe(item, g, true) }); if (terms.size > 2) terms.take(6).forEach { t -> add(MenuItem("Plot current into ${t.v}", Glyph.ACTIVITY) { m.addTrace("I(${part.refDes}:${t.v})") }) } else add(MenuItem("Plot current", Glyph.ACTIVITY) { m.probe(item, g) }) } else if (item is Item.W || item is Item.L) add(MenuItem("Plot voltage", Glyph.ACTIVITY) { m.probe(item, g) }) }
            if (part != null && part.definition.v.startsWith(Sheet.PREFIX)) add(MenuItem("Open this sheet", Glyph.LAYERS) { m.open(SheetId(part.definition.v.removePrefix(Sheet.PREFIX))) })
            (item as? Item.L)?.let { l -> m.project.schematic.labels.firstOrNull { it.id == l.id } }?.takeIf { it.kind != LabelKind.GROUND }?.let { l -> add(MenuItem("Rename", Glyph.PENCIL) { m.prompt = Prompt.Name(l.kind, l.at, l) }) }; (item as? Item.D)?.let { d -> m.project.schematic.directives.firstOrNull { it.id == d.id } }?.let { d -> add(MenuItem("Edit text", Glyph.PENCIL) { m.prompt = Prompt.Note(d.at, d) }) }
            if (part != null && m.code.parts.any { it.id == part.id }) add(MenuItem("Write its program", Glyph.CODE_XML) { m.code.show(part.id) })
            if (item is Item.Sym && part != null) add(MenuItem(if (m.selectedParts.size > 1) "Explain these" else "Explain ${part.refDes}", Glyph.LIGHTBULB) { m.learn = Learn.About(m.selectedParts.map { it.id }.toSet() + part.id) })
            if (part != null && m.sheet == Sheet.ROOT) add(MenuItem("Measure across ${part.refDes}", Glyph.GAUGE) { m.leads.across(part.id) })
            val fixed = m.locked.isNotEmpty(); if (part != null) add(MenuItem(if (fixed) "Unlock" else "Lock in place", if (fixed) Glyph.LOCK_OPEN else Glyph.LOCK) { m.lock(!fixed) }); val free = m.loose.isNotEmpty()
            add(MenuItem("Rotate", Glyph.ROTATE_CW, enabled = free) { m.rotate() }); add(MenuItem("Mirror", Glyph.FLIP, enabled = free) { m.mirror() }); addAll(together(m)); add(MenuItem("Copy", Glyph.COPY) { m.copy() }); add(MenuItem("Cut", Glyph.SCISSORS, enabled = free) { m.cut() }); add(MenuItem("Delete", Glyph.TRASH, danger = true, enabled = free) { m.delete() })
        } else { add(MenuItem("Paste here", Glyph.CLIPBOARD_PASTE, enabled = m.canPaste) { m.paste(g) }); add(MenuItem("Ground here", Glyph.GROUND) { m.edit("Place ground") { m.ed.label(it, g, GROUND, LabelKind.GROUND, m.sheet) } }); add(MenuItem("Wire from here", Glyph.WIRE) { m.choose(Tool.Wire); m.path = listOf(g) }); add(MenuItem("Select everything", Glyph.SQUARE_DASHED_MOUSE_POINTER) { m.selectAll() }); val here = m.project.schematic.symbols.filter { it.sheet == m.sheet }; if (here.any { !it.locked }) add(MenuItem("Lock everything in place", Glyph.LOCK) { m.lock(true, true) }); if (here.any { it.locked }) add(MenuItem("Unlock everything", Glyph.LOCK_OPEN) { m.lock(false, true) }) } }, part?.refDes, onClose) }

@Composable private fun Toast(m: EditorModel, modifier: Modifier) { val t = m.message; var last by remember { mutableStateOf("") }; if (t != null) last = t; LaunchedEffect(t) { if (t != null) { delay(1800L + t.length * 45L); if (m.message == t) m.message = null } }; val still = Bench.motion.reduced
    AnimatedVisibility(t != null, modifier, if (still) EnterTransition.None else fadeIn() + slideInVertically { it / 2 }, if (still) ExitTransition.None else fadeOut()) { Row(Modifier.padding(horizontal = 16.dp).widthIn(max = 560.dp).clip(RoundedCornerShape(Round.group)).background(Bench.c.ink).padding(horizontal = 16.dp, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }) { Txt(last, Bench.t.body, Bench.c.surface) } } }

private fun key(e: KeyEvent, m: EditorModel, v: Viewport, scope: CoroutineScope, live: bench.app.board.LiveBench, setup: () -> Unit): Boolean {
    if (e.type != KeyEventType.KeyDown) return false; val c = e.isCtrlPressed || e.isMetaPressed; val at = androidx.compose.ui.geometry.Offset(v.size.width / 2f, v.size.height / 2f)
    when (e.key) { Key.Z -> if (c) { if (e.isShiftPressed) m.redo() else m.undo() } else return false; Key.Y -> if (c) m.redo() else return false; Key.A -> if (c) m.selectAll() else return false; Key.C -> if (c) m.copy() else return false; Key.X -> if (c) m.cut() else return false; Key.V -> if (c) m.paste(null) else m.choose(Tool.Select); Key.D -> if (c) m.duplicate() else return false
        Key.J -> if (c) { if (e.isShiftPressed) m.part() else m.join() } else return false
        Key.R -> if (c) m.run() else m.rotate(); Key.F5 -> m.run(); Key.F6 -> setup(); Key.F7 -> live.pause(); Key.M -> m.mirror(); Key.W -> m.choose(Tool.Wire); Key.G -> m.choose(Tool.Ground); Key.P -> m.choose(Tool.Power); Key.N, Key.L -> m.choose(Tool.Net); Key.T -> m.choose(Tool.Text); Key.B -> m.choose(Tool.Bus); Key.O -> m.choose(Tool.Probe); Key.F, Key.Spacebar -> m.fitRequest++
        Key.Delete, Key.Backspace -> m.delete(); Key.Escape -> if (m.path.isNotEmpty()) m.path = emptyList() else if (m.tool != Tool.Select) m.choose(Tool.Select) else m.selection = emptySet(); Key.Equals, Key.Plus, Key.NumPadAdd -> v.zoom(1.25f, at); Key.Minus, Key.NumPadSubtract -> v.zoom(0.8f, at)
        Key.DirectionLeft -> m.nudge(Pt(-1, 0)); Key.DirectionRight -> m.nudge(Pt(1, 0)); Key.DirectionUp -> m.nudge(Pt(0, -1)); Key.DirectionDown -> m.nudge(Pt(0, 1)); else -> return false }
    return true }

private fun boardKey(e: KeyEvent, m: EditorModel, b: BoardModel): Boolean { if (e.type != KeyEventType.KeyDown) return false; val c = e.isCtrlPressed || e.isMetaPressed; fun turn(x: Float, y: Float) { b.orbit = b.orbit.turned(x, y) }
    fun step(x: Int, z: Int) { b.spot?.let { b.put(it.first + x, it.second + z); return }; if (b.parts.size > 1) { b.held = b.carryAll(x.toFloat(), z.toFloat()); b.drop(); return }; val p = b.parts.singleOrNull(); if (p == null) { turn(-x * 0.12f, z * 0.12f); return }; val at = b.placer.where(p); b.held = b.carry(p.part, at.x + x, at.z + z); b.drop() }
    when (e.key) { Key.Z -> if (c) { if (e.isShiftPressed) m.redo() else m.undo() } else return false; Key.Y -> if (c) m.redo() else return false; Key.J -> if (c) { if (e.isShiftPressed) m.part() else m.join() } else return false; Key.C -> if (c) m.copy() else return false; Key.X -> if (c) b.cut() else return false; Key.D -> if (c) b.duplicate() else return false; Key.A -> if (c) b.selectAll() else return false; Key.T -> b.write(); Key.R -> if (c) b.live.power() else b.rotate(); Key.F5 -> b.live.power(); Key.W -> b.choose(BoardTool.Wire); Key.V -> if (c) b.paste() else b.choose(BoardTool.Hand); Key.F, Key.Spacebar -> b.fitRequest++; Key.Delete, Key.Backspace -> b.lift(); Key.Enter, Key.NumPadEnter -> if (b.spot != null) b.setIn() else return false; Key.F7 -> b.live.pause(); Key.Escape -> if (b.tool != BoardTool.Hand) b.choose(BoardTool.Hand) else b.clear()
        Key.Equals, Key.Plus, Key.NumPadAdd -> b.orbit = b.orbit.zoomed(1.25f, b.orbit.w / 2, b.orbit.h / 2); Key.Minus, Key.NumPadSubtract -> b.orbit = b.orbit.zoomed(0.8f, b.orbit.w / 2, b.orbit.h / 2); Key.DirectionLeft -> step(-1, 0); Key.DirectionRight -> step(1, 0); Key.DirectionUp -> step(0, -1); Key.DirectionDown -> step(0, 1); else -> return false }
    return true }

private fun pcbKey(e: KeyEvent, p: PcbModel, v: Viewport): Boolean { if (e.type != KeyEventType.KeyDown) return false; val c = e.isCtrlPressed || e.isMetaPressed; val m = p.m; val at = androidx.compose.ui.geometry.Offset(v.size.width / 2f, v.size.height / 2f)
    when (e.key) { Key.Z -> if (c) { if (e.isShiftPressed) m.redo() else m.undo() } else return false; Key.Y -> if (c) m.redo() else return false; Key.A -> if (c) p.selectAll() else return false; Key.R -> p.turn(); Key.F -> p.flip(); Key.X, Key.W -> p.choose(PcbTool.Track); Key.V -> if (p.path.isNotEmpty() && p.layout.layers.size > 1) { val l = p.layout.layers; p.through(l[(l.indexOf(p.layer) + 1) % l.size]) } else p.choose(PcbTool.Hand)
        Key.L -> p.lock(p.parts.any { !it.locked }); Key.Slash -> p.slant = !p.slant; Key.Three -> { p.choose(PcbTool.Hand); p.solid = !p.solid }; Key.Spacebar -> p.fitRequest++; Key.Enter, Key.NumPadEnter -> if (p.path.isNotEmpty() && p.tool == PcbTool.Track) p.finish() else return false
        Key.Delete, Key.Backspace -> if (p.path.isNotEmpty()) p.back() else p.delete(); Key.Escape -> if (p.path.isNotEmpty() || p.tool != PcbTool.Hand) p.choose(PcbTool.Hand) else p.clear(); Key.Equals, Key.Plus, Key.NumPadAdd -> v.zoom(1.25f, at); Key.Minus, Key.NumPadSubtract -> v.zoom(0.8f, at)
        Key.DirectionLeft -> p.nudge(-1, 0); Key.DirectionRight -> p.nudge(1, 0); Key.DirectionUp -> p.nudge(0, -1); Key.DirectionDown -> p.nudge(0, 1); else -> return false }
    return true }
