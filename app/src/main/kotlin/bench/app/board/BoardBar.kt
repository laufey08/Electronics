package bench.app.board

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import bench.app.design.*
import bench.app.editor.*
import bench.board.*
import bench.model.*
import bench.schematic.dialOf
import kotlinx.coroutines.launch

/** What the hand is doing, or what can be done with what is selected. */
@Composable private fun Hint(b: BoardModel, wide: Boolean, onInspector: () -> Unit) { val m = b.m; val t = b.tool; val part = b.parts.singleOrNull()?.let { b.project.circuit.parts[it.part] }; val wire = b.jumper; val hole = b.hole
    @Composable fun note(s: String) = Txt(s, Bench.t.small, Bench.c.ink2, Modifier.padding(horizontal = 12.dp).widthIn(max = 420.dp))
    @Composable fun colours() = WIRES.forEachIndexed { i, (n, c) -> val on = b.colour == i; Box(Modifier.size(40.dp, 48.dp).clickable(onClickLabel = null) { b.paint(i) }.semantics { contentDescription = "$n wire"; selected = on }, Alignment.Center) { Box(Modifier.size(26.dp).clip(CircleShape).background(if (on) Bench.c.ink else Bench.c.line).padding(if (on) 3.dp else 1.dp).clip(CircleShape).background(Color(0xFF000000.toInt() or c))) } }
    val held = b.held; if (held?.why == null && t == BoardTool.Hand && !b.guiding && part == null && b.parts.isEmpty() && wire == null && hole == null) return
    FloatBar { Row(Modifier.horizontalScroll(rememberScrollState()).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) { when {
        held?.why != null -> note(held.why)
        t is BoardTool.Place -> { note(held?.warn ?: "Tap where ${t.part?.let { b.project.circuit.parts[it]?.refDes } ?: m.lib.find(t.def)?.name ?: "it"} should go, or drag it into place"); IconBtn(Glyph.ROTATE_CW, "Rotate") { b.rotate() }; Button("Done", kind = Btn.PLAIN) { b.choose(BoardTool.Hand) } }
        t is BoardTool.Shift -> { note("Drag the board. Parts and wires come along, and boards click together edge to edge."); Button("Done", kind = Btn.PLAIN) { b.choose(BoardTool.Hand) } }
        t == BoardTool.Wire -> { note(b.from?.let { "From ${it.said()}. Tap the other end" } ?: "Drag from hole to hole, or tap both"); colours(); Button("Done", kind = Btn.PLAIN) { b.choose(BoardTool.Hand) } }
        b.guiding && held == null -> { note(b.step?.say ?: "Working out the next step"); Button("Do it for me", kind = Btn.PLAIN, enabled = b.step != null) { b.doStep() }; Button("Stop", kind = Btn.PLAIN) { b.guiding = false } }
        wire != null -> { note("${wire.a.said()} to ${wire.b.said()}"); colours(); IconBtn(Glyph.TRASH, "Remove the wire", tint = Bench.c.danger) { b.lift() } }
        part != null -> { note(part.refDes); val dial = dialOf(m.lib.of(b.project.circuit, part), part); val lever = m.lever(part.id)
            if (dial != null) { val v = part.values[dial.key] ?: m.lib.of(b.project.circuit, part)!!.fields.first { it.key == dial.key }.default; var n by remember { mutableIntStateOf(0) }; Slide((dial.turn(v) ?: 0.0).toFloat(), { m.turn(part.id, dial, it.toDouble(), "bar$n") }, "Turn ${part.refDes}", Modifier.width(170.dp), onDone = { n++ }); Txt(dial.label(v), Bench.t.numberSmall, Bench.c.ink2, Modifier.width(56.dp)) }
            if (lever != null) IconBtn(Glyph.TOGGLE_RIGHT, "Switch ${part.refDes}") { m.flip(part.id, lever) }
            IconBtn(Glyph.ROTATE_CW, "Rotate") { b.rotate() }; IconBtn(Glyph.TRASH, "Take ${part.refDes} off the breadboard", tint = Bench.c.danger) { b.lift() }; if (!wide) IconBtn(Glyph.SLIDERS_HORIZONTAL, "Inspector", onClick = onInspector) }
        b.parts.isNotEmpty() -> { note("${b.parts.size} parts"); IconBtn(Glyph.TRASH, "Take them off the breadboard", tint = Bench.c.danger) { b.lift() } }
        hole != null -> { val pins = b.joinedPins; note(hole.said() + if (pins.isEmpty()) ": nothing is connected here yet" else ": joined to ${pins.take(6).joinToString(", ")}${if (pins.size > 6) " and ${pins.size - 6} more" else ""}"); Button("Wire from here", kind = Btn.PLAIN, glyph = Glyph.WIRE) { b.choose(BoardTool.Wire); b.from = hole } } } } }
}

@Composable fun BoardTools(b: BoardModel, modifier: Modifier, wide: Boolean, tight: Boolean, onLibrary: () -> Unit, onInspector: () -> Unit) = Column(modifier.padding(horizontal = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
    val m = b.m; var menu by remember { mutableStateOf<String?>(null) }; val scope = rememberCoroutineScope(); Hint(b, wide && !tight, onInspector)
    FloatBar { Row(Modifier.horizontalScroll(rememberScrollState())) {
        if (!wide) { IconBtn(Glyph.PLUS, "Add a part", tint = Bench.c.accent, onClick = onLibrary); IconBtn(Glyph.UNDO_2, "Undo", enabled = m.undoLabel != null) { m.undo() }; IconBtn(Glyph.REDO_2, "Redo", enabled = m.redoLabel != null) { m.redo() } }
        IconBtn(Glyph.HAND, "Move and turn", on = b.tool == BoardTool.Hand) { b.choose(BoardTool.Hand) }; IconBtn(Glyph.WIRE, "Jumper wire", on = b.tool == BoardTool.Wire) { b.choose(if (b.tool == BoardTool.Wire) BoardTool.Hand else BoardTool.Wire) }
        Box { IconBtn(Glyph.GRID_3X3, "Add a breadboard") { menu = "board" }; if (menu == "board") ContextMenu(IntOffset(0, -400), boards.map { (t, n) -> MenuItem(n, Glyph.PLUS) { b.board(t) } }, "Add a breadboard") { menu = null } }
        Box { IconBtn(Glyph.EYE, "Look from another side") { menu = "view" }; if (menu == "view") ContextMenu(IntOffset(0, -600), Orbit.VIEWS.map { v -> MenuItem(v.first) { b.view = v } }, "Look at the bench") { menu = null } }
        Box { IconBtn(Glyph.BLOCKS, "Build from the schematic", on = b.guiding, enabled = !b.building) { menu = "build" }; if (menu == "build") ContextMenu(IntOffset(0, -300), listOf(MenuItem("Show me step by step", Glyph.LIST) { b.choose(BoardTool.Hand); b.clear(); b.guiding = true }, MenuItem("Build the rest at once", Glyph.ZAP) { scope.launch { b.buildAll() } }), "Build from the schematic") { menu = null } }
        IconBtn(Glyph.ZOOM_IN, "Closer") { b.orbit = b.orbit.zoomed(1.3f, b.orbit.w / 2, b.orbit.h / 2) }; IconBtn(Glyph.ZOOM_OUT, "Further away") { b.orbit = b.orbit.zoomed(1 / 1.3f, b.orbit.w / 2, b.orbit.h / 2) }; IconBtn(Glyph.MAXIMIZE, "Fit the bench to the screen") { b.fitRequest++ } } }
}
private val boards = listOf(BoardType.HALF to "Half size, 400 holes", BoardType.FULL to "Full size, 830 holes", BoardType.MINI to "Mini, 170 holes")

/** An empty bench asks for a board first. */
@Composable fun EmptyBench(b: BoardModel, modifier: Modifier) { if (b.guiding || b.project.breadboard.boards.isNotEmpty() || b.project.breadboard.parts.isNotEmpty()) return
    Column(modifier.padding(24.dp).widthIn(max = 380.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(Round.bar)).background(Bench.c.surface).padding(20.dp), Arrangement.spacedBy(10.dp)) { Txt("Start with a breadboard", Bench.t.title); Txt("Parts plug into its holes, and the metal strips under them do the connecting.", Bench.t.body, Bench.c.ink2); val scope = rememberCoroutineScope()
        if (b.waiting.isNotEmpty()) { Button("Build my schematic step by step", Modifier.fillMaxWidth(), glyph = Glyph.LIST) { b.guiding = true }; Button(if (b.building) "Building…" else "Build it all at once", Modifier.fillMaxWidth(), kind = Btn.TINTED, glyph = Glyph.ZAP, enabled = !b.building) { scope.launch { b.buildAll() } }; Txt("Or start with an empty board", Bench.t.small, Bench.c.ink2) }
        boards.forEach { (t, n) -> Button(n, Modifier.fillMaxWidth(), kind = if (t == BoardType.HALF && b.waiting.isEmpty()) Btn.FILLED else Btn.TINTED) { b.board(t) } } } }

@Composable fun BoardMenu(b: BoardModel, at: Pair<IntOffset, Thing?>?, onClose: () -> Unit) { if (at == null) return; val (o, thing) = at; val m = b.m; val p = b.project
    val part = (thing as? Thing.OfPart)?.let { p.circuit.parts[it.id] }; val drawn = part != null && p.schematic.symbols.any { it.part == part.id }; val board = (thing as? Thing.OfBoard)?.let { t -> p.breadboard.boards.firstOrNull { it.id == t.id } }
    ContextMenu(o, buildList { when (thing) {
        is Thing.OfPart -> { m.lever(thing.id)?.let { l -> add(MenuItem("Switch", Glyph.TOGGLE_RIGHT) { m.flip(thing.id, l) }) }; add(MenuItem("Rotate", Glyph.ROTATE_CW) { b.select(thing); b.rotate() }); if (drawn) add(MenuItem("Show in the schematic", Glyph.LOCATE_FIXED) { m.face = Face.SCHEMATIC; m.showPart(part!!.refDes) }); add(MenuItem("Take off the breadboard", Glyph.TRASH, danger = true) { b.select(thing); b.lift() }) }
        is Thing.OfWire -> { add(MenuItem("Change colour", Glyph.PALETTE) { b.select(thing) }); add(MenuItem("Remove", Glyph.TRASH, danger = true) { b.select(thing); b.lift() }) }
        is Thing.OfBoard -> { add(MenuItem("Move this board", Glyph.MOVE) { b.choose(BoardTool.Shift(thing.id)) }); if (board?.type == BoardType.FULL) add(MenuItem(if (board.splitRails) "Join the rails in the middle" else "Split the rails in the middle", Glyph.SPLIT) { m.edit("Split rails") { b.ed.split(it, thing.id) } }); add(MenuItem("Remove this board", Glyph.TRASH, danger = true) { m.edit("Remove a breadboard") { b.ed.removeBoard(it, thing.id) } }) }
        null -> { boards.forEach { (t, n) -> add(MenuItem("Add: $n", Glyph.PLUS) { b.board(t) }) } } } }, part?.refDes, onClose) }
