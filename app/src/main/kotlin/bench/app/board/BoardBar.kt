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
import bench.schematic.dialsOf
import kotlinx.coroutines.launch
import kotlin.math.abs

/** What the hand is doing, or what can be done with what is selected. */
@Composable private fun Hint(b: BoardModel, wide: Boolean, onInspector: () -> Unit) { val m = b.m; val t = b.tool; val part = b.parts.singleOrNull()?.let { b.project.circuit.parts[it.part] }; val wire = b.jumper; val hole = b.hole
    @Composable fun note(s: String) = Txt(s, Bench.t.small, Bench.c.ink2, Modifier.padding(horizontal = 12.dp).widthIn(max = 420.dp))
    @Composable fun colours() = WIRES.forEachIndexed { i, (n, c) -> val on = b.colour == i; Box(Modifier.size(40.dp, 48.dp).clickable(onClickLabel = null) { b.paint(i) }.semantics { contentDescription = "$n wire"; selected = on }, Alignment.Center) { Box(Modifier.size(26.dp).clip(CircleShape).background(if (on) Bench.c.ink else Bench.c.line).padding(if (on) 3.dp else 1.dp).clip(CircleShape).background(Color(0xFF000000.toInt() or c))) } }
    val held = b.held; if (held?.why == null && t == BoardTool.Hand && !b.guiding && part == null && b.parts.isEmpty() && wire == null && hole == null && b.probe == null && b.note == null) return
    // The live reading has a plate of its own above the bar. Inside it, every new digit would push the slider away from the finger.
    val live = part?.takeIf { held == null && t == BoardTool.Hand && b.probe == null && !b.guiding && wire == null && b.live.on }?.let { b.live.reading(it.id) }
    if (live != null) FloatBar { Box(Modifier.width(236.dp).height(26.dp), Alignment.Center) { Txt(listOfNotNull(live.volts.takeIf { x -> !x.isNaN() }?.let { x -> Units.format(x, "V") }, live.amps.takeIf { x -> !x.isNaN() }?.let { x -> Units.format(x, "A") }, Units.format(abs(live.watts), "W") + if (live.watts < 0) " given" else "").joinToString("   "), Bench.t.numberSmall, max = 1) } }
    FloatBar { Row(Modifier.horizontalScroll(rememberScrollState()).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) { when {
        t is BoardTool.Place -> { val l = b.legs; val name = t.part?.let { b.project.circuit.parts[it]?.refDes } ?: t.saved?.name ?: m.lib.find(t.def)?.name ?: "it"
            note(held?.why ?: held?.warn ?: if (l == null) "Drag $name where it should go, or tap a place" else if (b.from == null) "$name: tap the hole for the ${b.leg(0)}" else "Now the hole for the ${b.leg(1)}, up to ${l.max} holes away")
            if (l == null) { IconBtn(Glyph.ROTATE_CW, "Rotate") { b.rotate() }; Button("Set it in", glyph = Glyph.CHECK, enabled = held != null && held.why == null) { b.setIn() }; Button("Cancel", kind = Btn.PLAIN) { b.choose(BoardTool.Hand) } } else Button("Done", kind = Btn.PLAIN) { b.choose(BoardTool.Hand) } }
        t is BoardTool.Stamp -> { note(held?.why ?: held?.warn ?: "Drag the copy where it should go, or tap a place"); IconBtn(Glyph.ROTATE_CW, "Rotate") { b.rotate() }; Button("Set it in", glyph = Glyph.CHECK, enabled = held != null && held.why == null) { b.setIn() }; Button("Cancel", kind = Btn.PLAIN) { b.choose(BoardTool.Hand) } }
        held?.why != null -> note(held.why)
        t == BoardTool.Write -> { note("Tap where the text should stand"); Button("Done", kind = Btn.PLAIN) { b.choose(BoardTool.Hand) } }
        b.note != null -> { val n = b.project.breadboard.notes.firstOrNull { it.id == b.note }; if (n != null) { Button("Edit text", kind = Btn.PLAIN, glyph = Glyph.PENCIL) { b.rewrite(n.id) }; Swatches(n.color) { b.paintNote(n.id, it) }; IconBtn(Glyph.TRASH, "Delete the text", tint = Bench.c.danger) { b.unwrite(n.id) } } }
        t is BoardTool.Shift -> { note("Drag the board. Parts and wires come along, and boards click together edge to edge."); Button("Done", kind = Btn.PLAIN) { b.choose(BoardTool.Hand) } }
        t == BoardTool.Wire -> { note(b.from?.let { "From ${b.project.named(it, m.lib)}. Tap the other pin or hole" } ?: "Drag from pin to pin, or tap both. Holes work too"); colours(); Button("Done", kind = Btn.PLAIN) { b.choose(BoardTool.Hand) } }
        t is BoardTool.Touch -> { note("Tap the hole that the ${t.probe} probe should touch"); Button("Done", kind = Btn.PLAIN) { b.choose(BoardTool.Hand) } }
        b.probe != null -> { val id = b.probe!!; val at = b.project.probe(id)?.at; note("$id probe" + (at?.let { " at ${b.project.said(it)}" + (b.live.volts(b.project.pinsAt(it, m.lib))?.let { v -> ", ${Units.format(v, "V")}" } ?: "") } ?: "")); Button("Move", kind = Btn.PLAIN, glyph = Glyph.MOVE) { b.choose(BoardTool.Touch(id)) }; IconBtn(Glyph.TRASH, "Take the $id probe away", tint = Bench.c.danger) { b.probe(id, null); b.probe = null } }
        b.guiding && held == null -> { note(b.step?.say ?: "Working out the next step"); Button("Do it for me", kind = Btn.PLAIN, enabled = b.step != null) { b.doStep() }; Button("Stop", kind = Btn.PLAIN) { b.guiding = false } }
        wire != null -> { note("${b.project.named(wire.a, m.lib)} to ${b.project.named(wire.b, m.lib)}. Drag the wire to bend it, an end to move it"); for ((x, n) in listOf(Axis.FREE to "Free", Axis.ALONG to "Along", Axis.ACROSS to "Across", Axis.HEIGHT to "Height")) Chip(n, b.axis == x) { b.axis = x }; IconBtn(Glyph.CORNER_DOWN_RIGHT, "Square corner, then the other way") { b.corner() }
            if (wire.bends.isNotEmpty()) { IconBtn(Glyph.SPLINE, "Straighten") { b.straighten() }; var n by remember { mutableIntStateOf(0) }; Slide((wire.height - 1) / 39f, { b.raise((1 + it * 39).toInt(), "raise$n") }, "Height above the board", Modifier.width(130.dp), onDone = { n++ }); Txt("${wire.height} mm", Bench.t.numberSmall, Bench.c.ink2, Modifier.width(48.dp)) }
            colours(); IconBtn(Glyph.TRASH, "Remove the wire", tint = Bench.c.danger) { b.lift() } }
        part != null -> { val def = m.lib.of(b.project.circuit, part); val dials = dialsOf(def, part); val fixed = b.parts.single().locked; note(part.refDes + if (fixed) ", locked in place" else "")
            for (dial in dials) key(dial.key) { val f = def!!.fields.first { it.key == dial.key }; val v = part.values[dial.key] ?: f.default; var n by remember { mutableIntStateOf(0) }; Column(Modifier.width(if (dials.size > 1) 140.dp else 170.dp)) { if (dials.size > 1) Txt(f.label, Bench.t.small, Bench.c.ink2, Modifier.padding(start = 6.dp), 1); Slide((dial.turn(v) ?: 0.0).toFloat(), { m.turn(part.id, dial, it.toDouble(), "bar$n") }, "${if (dials.size > 1) f.label + " of" else "Turn"} ${part.refDes}", onDone = { n++ }) }; DialNumber(m, part, f.label, dial, v) }
            signalOf(part)?.let { SignalPanel(m, part, it, true) }
            for (l in m.levers(part.id)) if (l.key == "state") IconBtn(Glyph.TOGGLE_RIGHT, "Switch ${part.refDes}") { m.flip(part.id, l) } else if (l.choices.size == 2) Chip(l.label, l.at(part) == 1) { m.flip(part.id, l) } else for (k in 1 until l.choices.size) Chip(l.choices[k], l.at(part) == k) { m.flip(part.id, l, k) }
            if (part.id in b.live.broken) Button("Replace", kind = Btn.PLAIN, glyph = Glyph.REFRESH_CCW) { b.live.replace(part.id) } else if (b.parts.single().leads.size > 1) Button("Measure", kind = Btn.PLAIN, glyph = Glyph.GAUGE) { b.across(part.id) }
            Together(m); IconBtn(Glyph.TYPE, "Add text to ${part.refDes}") { b.write() }; IconBtn(Glyph.COPY, "Duplicate ${part.refDes}") { b.duplicate() }; Lock(fixed, part.refDes) { b.lock(setOf(Thing.OfPart(part.id)), !fixed) }; if (!fixed) { IconBtn(Glyph.ROTATE_CW, "Rotate") { b.rotate() }; IconBtn(Glyph.TRASH, "Take ${part.refDes} off the breadboard", tint = Bench.c.danger) { b.lift() } }; if (!wide) IconBtn(Glyph.SLIDERS_HORIZONTAL, "Inspector", onClick = onInspector) }
        b.parts.isNotEmpty() -> { val fixed = b.parts.all { it.locked }; note(m.group?.name ?: "${b.parts.size} parts"); Together(m); IconBtn(Glyph.TYPE, "Add text to them") { b.write() }; IconBtn(Glyph.COPY, "Duplicate them") { b.duplicate() }; if (b.parts.none { it.locked }) IconBtn(Glyph.ROTATE_CW, "Rotate them together") { b.rotate() }; Lock(fixed, "them") { b.lock(b.parts.mapTo(HashSet()) { Thing.OfPart(it.part) }, !fixed) }; if (b.parts.none { it.locked }) IconBtn(Glyph.TRASH, "Take them off the breadboard", tint = Bench.c.danger) { b.lift() } }
        hole != null -> { val pins = b.joinedPins; note(b.project.named(hole, m.lib) + (b.live.volts(b.joinedRefs)?.let { ", ${Units.format(it, "V")}" } ?: "") + if (pins.isEmpty()) ": nothing is connected here yet" else ": joined to ${pins.take(6).joinToString(", ")}${if (pins.size > 6) " and ${pins.size - 6} more" else ""}"); Button("Wire from here", kind = Btn.PLAIN, glyph = Glyph.WIRE) { b.choose(BoardTool.Wire); b.from = hole }; PROBES.keys.take(4).firstOrNull { b.project.probe(it) == null }?.let { id -> Button("$id here", kind = Btn.PLAIN, glyph = Glyph.ACTIVITY) { b.probe(id, hole); m.showResults = true } }
            for ((id, n) in listOf("RED" to "Red", "BLACK" to "Black")) if (b.project.probe(id)?.at != hole) Button("$n here", kind = Btn.PLAIN) { b.probe(id, hole); b.meterWanted = true; m.showResults = true }
            b.project.breadboard.boards.firstOrNull { it.id == hole.board }?.let { x -> Lock(x.locked, "this board") { b.lock(setOf(Thing.OfBoard(x.id)), !x.locked) }; if (!x.locked) IconBtn(Glyph.MOVE, "Move this board") { b.choose(BoardTool.Shift(x.id)) } } } } } }
}

@Composable private fun Lock(on: Boolean, what: String, act: () -> Unit) = IconBtn(if (on) Glyph.LOCK else Glyph.LOCK_OPEN, if (on) "Unlock $what" else "Lock $what in place", on = on, onClick = act)

/** What is too much for a part right now, and what burned out because of it. */
@Composable fun Alarm(m: EditorModel, l: LiveBench) { val dead = l.broken.values.filter { it.part in m.project.circuit.parts }; val hot = l.troubles.filter { it.part !in l.broken }; if (dead.isEmpty() && (hot.isEmpty() || !l.on)) return
    FloatBar { Column(Modifier.widthIn(max = 460.dp)) {
        for (t in dead.take(2)) Row(Modifier.heightIn(min = 48.dp).padding(start = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { GlyphIcon(Glyph.CIRCLE_X, Bench.c.danger, 20.dp); Txt("${t.ref} burned out. ${t.what.replaceFirstChar { it.uppercase() }} ${Units.format(t.measured, t.unit)}, the limit is ${Units.format(t.limit, t.unit)}" + if (t.typical) " (typical for this kind)" else "", Bench.t.small, Bench.c.ink, Modifier.weight(1f, false)); Button("Replace", kind = Btn.PLAIN) { l.replace(t.part) } }
        for (t in hot.take(3 - dead.size.coerceAtMost(2))) Row(Modifier.heightIn(min = 40.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { GlyphIcon(Glyph.TRIANGLE_EXCLAMATION_POINT, Bench.c.warn, 20.dp); Txt(t.say, Bench.t.small, Bench.c.ink) } } } }

/** The power switch and how fast time passes. */
/** Starts and stops a circuit. What can be done while it runs is in [Transport]. */
@Composable fun PowerButton(l: LiveBench) = if (l.on) IconBtn(Glyph.SQUARE, "Stop and switch off", tint = Bench.c.danger, fill = true) { l.power() } else IconBtn(Glyph.PLAY, "Run the circuit", tint = Bench.c.accent, fill = true) { l.power() }
/** While a circuit runs: how fast, how long, pause, one step, from the start, and what is shown. */
@Composable fun Transport(l: LiveBench, onRun: () -> Unit, onLook: () -> Unit) { if (!l.on) return; val behind = l.running && !l.paused && l.measured < l.setup.speed * 0.9
    FloatBar { if (l.paused) IconBtn(Glyph.PLAY, "Go on", tint = Bench.c.accent, fill = true) { l.pause() } else IconBtn(Glyph.PAUSE, "Pause", tint = Bench.c.accent) { l.pause() }
        IconBtn(Glyph.STEP_FORWARD, "One step", enabled = l.paused) { l.step() }; IconBtn(Glyph.REFRESH_CCW, "Start again") { l.restart() }
        Row(Modifier.heightIn(min = 48.dp).widthIn(min = 116.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(Round.group)).clickable(onClickLabel = "Speed and run settings", onClick = onRun).padding(horizontal = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { GlyphIcon(Glyph.GAUGE, Bench.c.ink2, 18.dp)
            Column { Txt(if (!l.running) "Starting" else if (l.paused) "Paused" else if (l.stopped.isNotEmpty()) "At a stop" else pace(l.measured), Bench.t.numberSmall, if (behind) Bench.c.warn else Bench.c.ink, max = 1); if (l.running) Txt(clock(l.time, l.setup.speed), Bench.t.numberSmall.copy(fontSize = 11.sp), Bench.c.ink2, max = 1) } }
        IconBtn(Glyph.EYE, "Current, lights and colours", onClick = onLook) } }
/** Time with as many digits as can still be read at this speed. */
private fun clock(t: Double, speed: Double): String { val unit = speed * 0.1; val (f, u) = when { t >= 1 || unit >= 0.01 -> 1.0 to "s"; t >= 1e-3 || unit >= 1e-5 -> 1e3 to "ms"; else -> 1e6 to "µs" }; return "%.${kotlin.math.ceil(-kotlin.math.log10(unit * f)).toInt().coerceIn(0, 6)}f %s".format(t * f, u) }
/** 1 is real time. */
fun pace(x: Double) = if (x > 1.03) "${Units.format(x, "", 2)}× faster" else if (x > 0.97) "Real time" else if (x >= 0.095) "${"%.0f".format(x * 100)}% speed" else if (x > 0) "${"%,.0f".format(1 / x)}× slower" else "Waiting"

/** Everything that decides how a circuit runs. */
@Composable fun RunPanel(l: LiveBench, set: (bench.app.RunSetup) -> Unit) { val s = l.setup; val low = kotlin.math.log10(bench.app.RunSetup.SLOWEST).toFloat(); val high = kotlin.math.log10(bench.app.RunSetup.FASTEST).toFloat()
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp)) {
        Group("Speed of time", "Slow a fast circuit down until you can follow it, or hurry a slow one along. If the circuit is too much work for this device, it runs as fast as it can and shows the speed it really reaches.") { Column(Modifier.padding(Space.m), Arrangement.spacedBy(10.dp)) {
            Row { Txt(pace(s.speed), Bench.t.head, modifier = Modifier.weight(1f)); Txt("${Units.format(s.speed, "s", 3)} pass in 1 s", Bench.t.numberSmall, Bench.c.ink2) }
            // Snaps to round numbers, and to real time in particular.
            Slide((kotlin.math.log10(s.speed).toFloat() - low) / (high - low), { x -> val e = low + x * (high - low); val d = Math.pow(10.0, kotlin.math.floor(e.toDouble() + 1e-6)); val r = listOf(1, 2, 5, 10).minBy { kotlin.math.abs(kotlin.math.log10(it * d) - e) } * d; set(s.copy(speed = r.coerceIn(bench.app.RunSetup.SLOWEST, bench.app.RunSetup.FASTEST))) }, "Speed of time")
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { listOf(1.0, 0.1, 0.01, 1e-3, 1e-4, 1e-5, 10.0).forEach { v -> Chip(pace(v), kotlin.math.abs(s.speed / v - 1) < 0.01) { set(s.copy(speed = v)) } } } } }
        Group("Start", if (s.settled) "Begins where the circuit would be after a long time, so nothing has to charge up first. A circuit that swings may stand still this way until something disturbs it." else "Capacitors begin empty, as when you connect the power. You see everything charge up.") { Column(Modifier.padding(Space.m)) { Segmented(listOf(false to "Power just connected", true to "Already settled"), s.settled, Modifier.fillMaxWidth()) { set(s.copy(settled = it)); if (l.on) l.restart() } } }
        Group("Pause by itself after") { Row(Modifier.horizontalScroll(rememberScrollState()).padding(Space.m), Arrangement.spacedBy(6.dp)) { listOf(0.0, 1e-4, 1e-3, 1e-2, 0.1, 1.0, 10.0).forEach { v -> Chip(if (v == 0.0) "Never" else Units.format(v, "s"), s.until == v) { set(s.copy(until = v)) } } } }
        Group("Detail", "Finer steps show sharp edges and fast swings better, but take more work.") { Column(Modifier.padding(Space.m)) { Segmented(listOf(4.0 to "Quick", 1.0 to "Normal", 0.2 to "Fine"), s.steps, Modifier.fillMaxWidth()) { set(s.copy(steps = it)) } } }
        if (!l.drawn) Group("Damage") { Item("Parts can burn out", about = "Off, you only get a warning", trailing = { Toggle(s.burn, "Parts can burn out") { set(s.copy(burn = it)) } }) }
        if (l.notes.isNotEmpty()) Group("Simplified models in use") { Column(Modifier.padding(Space.m), Arrangement.spacedBy(6.dp)) { l.notes.forEach { Txt(it, Bench.t.small, Bench.c.ink2) } } } } }

@Composable fun BoardTools(b: BoardModel, modifier: Modifier, wide: Boolean, tight: Boolean, onLibrary: () -> Unit, onRoom: () -> Unit, onInspector: () -> Unit) = Column(modifier.padding(horizontal = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
    val m = b.m; var menu by remember { mutableStateOf<String?>(null) }; val scope = rememberCoroutineScope(); Alarm(m, b.live); Hint(b, wide && !tight, onInspector)
    /* Its question stands where the tools were: a second bar would lie over the holes to tap. */ if (b.tool !is BoardTool.Touch)
    FloatBar { Row(Modifier.horizontalScroll(rememberScrollState())) {
        if (!wide) { IconBtn(Glyph.PLUS, "Add a part", tint = Bench.c.accent, onClick = onLibrary); IconBtn(Glyph.UNDO_2, "Undo", enabled = m.undoLabel != null) { m.undo() }; IconBtn(Glyph.REDO_2, "Redo", enabled = m.redoLabel != null) { m.redo() } }
        IconBtn(Glyph.HAND, "Move and turn", on = b.tool == BoardTool.Hand) { b.choose(BoardTool.Hand) }; IconBtn(Glyph.SQUARE_DASHED_MOUSE_POINTER, if (m.adding) "Select one at a time" else "Select several", on = m.adding) { m.several(); if (b.tool != BoardTool.Hand) b.choose(BoardTool.Hand) }; IconBtn(Glyph.WIRE, "Jumper wire", on = b.tool == BoardTool.Wire) { b.choose(if (b.tool == BoardTool.Wire) BoardTool.Hand else BoardTool.Wire) }
        IconBtn(Glyph.TYPE, "Text", on = b.tool == BoardTool.Write) { if (b.tool == BoardTool.Write) b.choose(BoardTool.Hand) else b.write() }
        Box { IconBtn(Glyph.GRID_3X3, "Add a breadboard") { menu = "board" }; if (menu == "board") ContextMenu(IntOffset(0, -400), boards.map { (t, n) -> MenuItem(n, Glyph.PLUS) { b.board(t) } }, "Add a breadboard") { menu = null } }
        Box { IconBtn(Glyph.EYE, "Look from another side") { menu = "view" }; if (menu == "view") ContextMenu(IntOffset(0, -600), Orbit.VIEWS.map { v -> MenuItem(v.first) { b.view = v } }, "Look at the bench") { menu = null } }
        IconBtn(Glyph.SUN, "Light and table", onClick = onRoom)
        Box { IconBtn(Glyph.BLOCKS, "Build from the schematic", on = b.guiding, enabled = !b.building) { menu = "build" }; if (menu == "build") ContextMenu(IntOffset(0, -300), listOf(MenuItem("Show me step by step", Glyph.LIST) { b.choose(BoardTool.Hand); b.clear(); b.guiding = true }, MenuItem("Build the rest at once", Glyph.ZAP) { scope.launch { b.buildAll() } }, MenuItem("Draw what is here in the schematic", Glyph.PENCIL, enabled = m.compare.list.any { it is bench.board.Difference.NotDrawn }) { scope.launch { m.compare.draw() } }), "Build from the schematic") { menu = null } }
        IconBtn(Glyph.ZOOM_IN, "Closer") { b.orbit = b.orbit.zoomed(1.3f, b.orbit.w / 2, b.orbit.h / 2) }; IconBtn(Glyph.ZOOM_OUT, "Further away") { b.orbit = b.orbit.zoomed(1 / 1.3f, b.orbit.w / 2, b.orbit.h / 2) }; IconBtn(Glyph.MAXIMIZE, "Fit the bench to the screen") { b.fitRequest++ } } }
}
private val boards = listOf(BoardType.HALF to "Half size, 400 holes", BoardType.FULL to "Full size, 830 holes", BoardType.MINI to "Mini, 170 holes", BoardType.SOLDER to "Solder board, 400 holes")

/** An empty bench asks for a board first. */
@Composable fun EmptyBench(b: BoardModel, modifier: Modifier) { if (b.guiding || b.project.breadboard.boards.isNotEmpty() || b.project.breadboard.parts.isNotEmpty()) return
    Column(modifier.padding(24.dp).widthIn(max = 380.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(Round.bar)).background(Bench.c.surface).padding(20.dp), Arrangement.spacedBy(10.dp)) { Txt("Start with a breadboard", Bench.t.title); Txt("Parts plug into its holes, and the metal strips under them do the connecting.", Bench.t.body, Bench.c.ink2); val scope = rememberCoroutineScope()
        if (b.waiting.isNotEmpty()) { Button("Build my schematic step by step", Modifier.fillMaxWidth(), glyph = Glyph.LIST) { b.guiding = true }; Button(if (b.building) "Building…" else "Build it all at once", Modifier.fillMaxWidth(), kind = Btn.TINTED, glyph = Glyph.ZAP, enabled = !b.building) { scope.launch { b.buildAll() } }; Txt("Or start with an empty board", Bench.t.small, Bench.c.ink2) }
        boards.forEach { (t, n) -> Button(n, Modifier.fillMaxWidth(), kind = if (t == BoardType.HALF && b.waiting.isEmpty()) Btn.FILLED else Btn.TINTED) { b.board(t) } } } }

private fun locking(b: BoardModel, t: Thing, on: Boolean) = MenuItem(if (on) "Unlock" else "Lock in place", if (on) Glyph.LOCK_OPEN else Glyph.LOCK) { b.lock(setOf(t), !on) }
@Composable fun BoardMenu(b: BoardModel, at: Pair<IntOffset, Thing?>?, onClose: () -> Unit) { if (at == null) return; val (o, thing) = at; val m = b.m; val p = b.project
    val part = (thing as? Thing.OfPart)?.let { p.circuit.parts[it.id] }; val drawn = part != null && p.schematic.symbols.any { it.part == part.id }; val fixed = part != null && p.breadboard.parts.any { it.part == part.id && it.locked }; val board = (thing as? Thing.OfBoard)?.let { t -> p.breadboard.boards.firstOrNull { it.id == t.id } }
    ContextMenu(o, buildList { when (thing) {
        is Thing.OfPart -> { if (m.code.parts.any { it.id == thing.id }) add(MenuItem("Write its program", Glyph.CODE_XML) { m.code.show(thing.id) }); m.lever(thing.id)?.let { l -> add(MenuItem("Switch", Glyph.TOGGLE_RIGHT) { m.flip(thing.id, l) }) }; add(locking(b, thing, fixed)); add(MenuItem("Rotate", Glyph.ROTATE_CW, enabled = !fixed) { b.rotate() }); if (drawn) add(MenuItem("Show in the schematic", Glyph.LOCATE_FIXED) { m.face = Face.SCHEMATIC; m.showPart(part!!.refDes) }); addAll(together(m)); add(MenuItem("Add text", Glyph.TYPE) { b.write() }); add(MenuItem("Copy", Glyph.COPY) { m.copy() }); add(MenuItem("Cut", Glyph.SCISSORS, enabled = !fixed) { b.cut() }); add(MenuItem("Duplicate", Glyph.COPY) { b.duplicate() }); add(MenuItem("Take off the breadboard", Glyph.TRASH, danger = true, enabled = !fixed) { b.lift() }) }
        is Thing.OfWire -> { add(MenuItem("Change colour", Glyph.PALETTE) { b.select(thing) }); add(MenuItem("Remove", Glyph.TRASH, danger = true) { b.select(thing); b.lift() }) }
        is Thing.OfNote -> { add(MenuItem("Edit text", Glyph.PENCIL) { b.rewrite(thing.id) }); add(MenuItem("Delete", Glyph.TRASH, danger = true) { b.unwrite(thing.id) }) }
        is Thing.OfBoard -> { if (m.canPaste) add(MenuItem("Paste", Glyph.CLIPBOARD_PASTE) { b.paste() }); if (board != null) add(MenuItem("Add another like this", Glyph.COPY) { b.board(board.type) }); add(locking(b, thing, board?.locked == true)); add(MenuItem("Move this board", Glyph.MOVE, enabled = board?.locked != true) { b.choose(BoardTool.Shift(thing.id)) }); if (board?.type == BoardType.FULL) add(MenuItem(if (board.splitRails) "Join the rails in the middle" else "Split the rails in the middle", Glyph.SPLIT) { m.edit("Split rails") { b.ed.split(it, thing.id) } }); add(MenuItem("Remove this board", Glyph.TRASH, danger = true, enabled = board?.locked != true) { m.edit("Remove a breadboard") { b.ed.removeBoard(it, thing.id) } }) }
        is Thing.OfProbe -> { add(MenuItem("Move", Glyph.MOVE) { b.choose(BoardTool.Touch(thing.id)) }); add(MenuItem("Take away", Glyph.TRASH, danger = true) { b.probe(thing.id, null) }) }
        null -> { if (m.canPaste) add(MenuItem("Paste", Glyph.CLIPBOARD_PASTE) { b.paste() }); add(MenuItem("Select everything", Glyph.SQUARE_DASHED_MOUSE_POINTER) { b.selectAll() }); if (!b.allLocked) add(MenuItem("Lock everything in place", Glyph.LOCK) { b.lock(b.things, true) }); if (b.anyLocked) add(MenuItem("Unlock everything", Glyph.LOCK_OPEN) { b.lock(b.things, false) }); boards.forEach { (t, n) -> add(MenuItem("Add: $n", Glyph.PLUS) { b.board(t) }) } } } }, part?.refDes ?: board?.let { "Breadboard " + (p.breadboard.boards.indexOf(it) + 1) }, onClose) }
