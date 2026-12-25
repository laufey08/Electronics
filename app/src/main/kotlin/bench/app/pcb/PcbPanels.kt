package bench.app.pcb

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.*
import bench.app.Export
import bench.app.design.*
import bench.app.editor.*
import bench.model.*
import bench.pcb.*
import kotlinx.coroutines.*
import kotlin.math.*

/** Paint that board makers offer. */
val PAINTS = listOf("Green" to 0x1F6B3A, "Blue" to 0x1C4E9A, "Red" to 0xA6262B, "Black" to 0x1B1C1E, "White" to 0xE9EAE6, "Yellow" to 0xD2A21E, "Purple" to 0x5A2E86)

/** A millimetre value that opens the keypad. */
@Composable private fun Length(p: PcbModel, title: String, now: Long, from: Double, to: Double, about: String? = null, set: (Long) -> Unit) = Item(title, about = about) { NumberBox(now.show(), "Change: $title") { p.m.prompt = Prompt.Number(title, "mm", now.mm().short(), from..to) { set(mm(it)) } } }
@Composable private fun Item(title: String, about: String? = null, trailing: @Composable () -> Unit) = Item(title, Modifier, about, trailing = trailing)

/** One step on the way to a board. It opens by a tap, and shows whether it is finished. */
@Composable private fun Step(n: Int, title: String, about: String, done: Boolean, open: Boolean, onOpen: () -> Unit, content: @Composable ColumnScope.() -> Unit) { val c = Bench.c
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Round.group)).background(c.group)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(onClickLabel = if (open) "Close" else "Open", onClick = onOpen).semantics(mergeDescendants = true) { heading(); stateDescription = if (done) "Finished" else "Open" }.padding(horizontal = Space.m, vertical = 8.dp), Arrangement.spacedBy(Space.m), Alignment.CenterVertically) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(if (done || open) c.accent else c.field), Alignment.Center) { if (done) GlyphIcon(Glyph.CHECK, c.onAccent, 18.dp) else Txt("$n", Bench.t.smallStrong, if (open) c.onAccent else c.ink2) }
            Column(Modifier.weight(1f)) { Txt(title, Bench.t.head); Txt(about, Bench.t.small, c.ink2) }; GlyphIcon(if (open) Glyph.CHEVRON_UP else Glyph.CHEVRON_DOWN, c.ink2, 18.dp) }
        if (open) Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) { content() } } }

/** From parts to files, in the order in which a board is made. [onAct] closes the panel where it covers the board. */
@Composable fun StepPanel(p: PcbModel, modifier: Modifier = Modifier, onAct: () -> Unit = {}) { val l = p.layout; val q = p.quick; val v = p.full ?: q; val c = Bench.c; val all = q.placed.size + q.waiting.size; val scope = rememberCoroutineScope(); val context = LocalContext.current
    val off = p.leftOff; val missing = q.waiting.filter { it.id !in off }
    val now = when { missing.isNotEmpty() || all == 0 -> 1; l.outline.isEmpty() -> 2; v.guides.isNotEmpty() -> 3; p.open.isNotEmpty() -> 4; else -> 5 }
    var chosen by remember { mutableStateOf<Int?>(null) }; val open = chosen ?: now; fun toggle(n: Int) { chosen = if (open == n) 0 else n }
    val wide = Modifier.fillMaxWidth().padding(horizontal = Space.m, vertical = 4.dp)
    Column(modifier.verticalScroll(rememberScrollState()).padding(Space.m).padding(bottom = 60.dp), Arrangement.spacedBy(10.dp)) {
        if (all == 0) { Txt("There is nothing to put on a board yet. Draw a circuit in the schematic first. Its parts then wait here.", Bench.t.body, c.ink2, Modifier.padding(Space.s)); return@Column }
        if (now < 4 && p.busy == null) Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) { Button("Make the board for me", Modifier.fillMaxWidth(), glyph = Glyph.WAND_SPARKLES) { p.everything(); onAct() }; Txt("Places what is missing, draws an edge and lays the tracks. What you placed stays where it is, and one undo takes everything back.", Bench.t.small, c.ink2, Modifier.padding(horizontal = 4.dp)) }

        Step(1, "Parts", "${q.placed.size} of $all on the board" + if (off.isEmpty()) "" else ", ${off.size} left off", missing.isEmpty(), open == 1, { toggle(1) }) {
            if (missing.isNotEmpty()) Button("Place the rest", wide, Btn.TINTED, Glyph.PACKAGE) { p.arrange(false); onAct() }
            if (q.placed.isNotEmpty()) Button("Arrange them again", wide, Btn.PLAIN, Glyph.DICES) { p.arrange(true); onAct() }
            q.waiting.forEach { x -> val d = p.m.lib.of(p.project.circuit, x); Divider(); Item(x.refDes, about = listOfNotNull(d?.name, d?.let { Footprints.of(it, x) }?.id?.name()).joinToString(", "), glyph = Glyph.PLUS, onClick = { p.choose(PcbTool.Place(x.id)); p.solid = false; onAct() }) } }

        Step(2, "Edge", p.size?.let { (w, h) -> "${w.short()} by ${h.short()} mm" } ?: "Not drawn yet", l.outline.isNotEmpty(), open == 2, { toggle(2) }) { val (w, h) = p.size ?: (50.0 to 40.0)
            Length(p, "Width", mm(w), 2.0, 900.0) { p.size(it.mm(), h, p.round) }; Divider(); Length(p, "Height", mm(h), 2.0, 900.0) { p.size(w, it.mm(), p.round) }; Divider(); Length(p, "Round corners", mm(p.round), 0.0, 200.0) { p.round = it.mm(); p.size(w, h, p.round) }
            Button("Fit around the parts", wide, Btn.TINTED, Glyph.MAXIMIZE) { p.frame() }; Button("Draw another shape", wide, Btn.PLAIN, Glyph.PENCIL) { p.choose(PcbTool.Edge); p.solid = false; onAct() }
            val file = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) scope.launch { try { val d = withContext(Dispatchers.IO) { readDxf(String(Export.read(context, uri, 20_000_000).second)) }; p.drawn(d) } catch (e: Exception) { p.m.message = "The drawing could not be used: ${e.message}" } } }
            Button("From a DXF drawing", wide, Btn.PLAIN, Glyph.FILE_INPUT) { file.launch("*/*") }; Divider()
            Button("Screw holes in the corners", wide, Btn.PLAIN, Glyph.CIRCLE_DOT, enabled = l.outline.isNotEmpty()) { p.change("Screw holes") { p.edit.corners(it) } } }

        val left = v.guides.size; Step(3, "Copper", when { q.placed.isEmpty() -> "Place parts first"; left == 0 -> "Everything is connected"; else -> "$left ${if (left == 1) "connection" else "connections"} missing" }, q.placed.isNotEmpty() && left == 0, open == 3, { toggle(3) }) {
            Txt("Copper layers", Bench.t.small, c.ink2, Modifier.padding(start = Space.l, bottom = 4.dp)); Segmented(listOf(1 to "1", 2 to "2", 4 to "4"), l.copperLayers, Modifier.padding(horizontal = Space.m).fillMaxWidth()) { n -> if (n != l.copperLayers) p.change("Copper layers") { p.edit.layers(it, n) } }
            l.layers.forEach { x -> Item(x.label, about = if (p.flooded(x)) "Ground area" else null, onClick = { p.work(x) }) { Box(Modifier.size(14.dp).clip(CircleShape).background(x.tint)); IconBtn(Glyph.EYE, if (x in p.hidden) "Show ${x.label.lowercase()}" else "Hide ${x.label.lowercase()}", on = x !in p.hidden) { p.hidden = if (x in p.hidden) p.hidden - x else p.hidden + x } } }
            Divider(); Txt("A ground area fills the free room with copper that belongs to ground. It shortens the way back for every current, and makes less noise.", Bench.t.small, c.ink2, Modifier.padding(horizontal = Space.l, vertical = 8.dp))
            for (x in l.layers) Item("Ground area, ${x.label.lowercase()}") { Toggle(p.flooded(x), "Ground area on ${x.label.lowercase()}") { if (l.outline.isEmpty()) p.m.message = "Give the board an edge first" else if (p.ground == null) p.m.message = "The circuit has no ground" else p.flood(x) } }
            if (l.layers.count(p::flooded) > 1) Button("Tie the areas with vias", wide, Btn.PLAIN, Glyph.GRID_3X3, enabled = p.fresh) { p.stitch() }
            Button(if (l.tracks.isEmpty()) "Lay the tracks" else "Lay the rest", wide, Btn.FILLED, Glyph.ROUTE, enabled = left > 0) { p.route(); onAct() }; Button("Draw a track by hand", wide, Btn.PLAIN, Glyph.PENCIL) { p.choose(PcbTool.Track); p.solid = false; onAct() }
            if (l.tracks.isNotEmpty()) { Button("Lay all tracks again", wide, Btn.PLAIN, Glyph.REFRESH_CCW) { p.route(again = true); onAct() }; Button("Take up all tracks", wide, Btn.PLAIN, Glyph.TRASH) { p.change("Take up all tracks") { p.edit.unroute(it) } } } }

        val bad = p.open.size; val looks = p.faults.count { !it.kind.stops }; Step(4, "Checks", when { !p.fresh -> "Checking"; bad > 0 -> "$bad to repair"; looks > 0 -> "Nothing wrong, $looks to look at"; else -> "Nothing wrong" }, p.fresh && bad == 0, open == 4, { toggle(4) }) { FaultList(p, onAct) }

        Step(5, "Files for the maker", if (bad > 0) "After the checks" else "Gerber, drill, parts list, paper at 1:1", false, open == 5, { toggle(5) }) {
            Txt(if (bad > 0) "$bad ${if (bad == 1) "fault holds" else "faults hold"} the files back. Repair ${if (bad == 1) "it" else "them"}, or write down why ${if (bad == 1) "it" else "each"} may stay." else "BENCH writes the files, reads them back and compares them with your board.", Bench.t.small, c.ink2, Modifier.padding(horizontal = Space.l, vertical = 4.dp))
            Button("Make the files", wide, glyph = Glyph.FILE_TEXT, enabled = p.fresh && bad == 0 && p.busy == null) { p.filesOpen = true; onAct() } } } }

private fun String.name() = when { startsWith(Footprints.MADE) -> "your own footprint"; this == "BLOCK" -> "a screw terminal in its place"; else -> this }

@Composable private fun FaultList(p: PcbModel, onAct: () -> Unit) { val c = Bench.c; val open = p.open.toSet(); val list = p.faults.sortedBy { if (it in open) 0 else if (it.kind.stops) 2 else 1 }; var many by remember { mutableIntStateOf(30) }
    if (!p.fresh) { Txt("One moment", Bench.t.small, c.ink2, Modifier.padding(Space.l)); return }
    if (list.isEmpty()) Txt("Distances, holes, the edge and every connection are as they should be.", Bench.t.small, c.ink2, Modifier.padding(horizontal = Space.l, vertical = 4.dp))
    list.take(many).forEach { f -> Divider(); val why = p.layout.excused[f.key]; Item(f.kind.label, about = f.say + if (why != null) ". It stays because: $why" else "", glyph = if (f in open) Glyph.CIRCLE_X else if (f.kind.stops) Glyph.CHECK else Glyph.INFO, tint = null, onClick = { p.show(f); onAct() }) {
            if (f.kind.stops) IconBtn(if (why == null) Glyph.PENCIL else Glyph.X, if (why == null) "Leave this, with a reason" else "Take the reason back") { if (why != null) p.change("Take the reason back") { p.edit.excuse(it, f.key, "") } else p.m.prompt = Prompt.Words("Why may this stay?", f.say, "", 3) { t -> if (t.isBlank()) p.m.message = "Write a few words, so that you still know it later" else p.change("Leave a fault") { p.edit.excuse(it, f.key, t) } } } } }
    if (list.size > many) Button("Show ${min(30, list.size - many)} more", Modifier.fillMaxWidth(), Btn.PLAIN) { many += 30 } }

/** What is selected, or the rules of the board. */
@Composable fun PcbInspector(p: PcbModel, modifier: Modifier = Modifier) = Column(modifier.verticalScroll(rememberScrollState()).padding(Space.m).padding(bottom = 80.dp), Arrangement.spacedBy(Space.l)) { val l = p.layout; val ids = p.picked
    val tracks = l.tracks.filter { it.id in ids }; val vias = l.vias.filter { it.id in ids }; val holes = l.holes.filter { it.id in ids }; val texts = l.texts.filter { it.id in ids }; val areas = l.pours.filter { it.id in ids }
    if (p.parts.isEmpty() && ids.isEmpty()) { p.net?.let { NetCard(p, it) }; RulesCard(p); NetList(p); return@Column }
    if (p.parts.size == 1) PartCard(p, p.parts[0]) else if (p.parts.isNotEmpty()) Group("${p.parts.size} parts") { Turning(p) }
    if (tracks.isNotEmpty()) { val v = p.quick; val long = tracks.sumOf { t -> t.points.zipWithNext { a, b -> a.far(b) }.sum() }; val w = tracks.minOf { it.width }; val inner = tracks.any { it.layer == "1" || it.layer == "2" }
        Group(if (tracks.size == 1) "Track of ${v.name(tracks[0].net)}" else "${tracks.size} tracks", if (tracks.size == 1) "The current warms this track by about 10 degrees, with copper 35 µm thick, by the formula of IPC-2221. It is an estimate." else null) {
            Length(p, "Width", w, 0.05, 20.0) { x -> p.change("Width of a track") { p.edit.width(it, tracks.mapTo(HashSet()) { t -> t.id }, x) } }; Divider(); Item("Length", value = "${(long / 1e6).short()} mm"); if (tracks.size == 1) { Divider(); Item("Resistance", value = Units.format(trackOhms(w, long), "Ω", 3)); Divider(); Item("Carries about", value = Units.format(trackAmps(w, inner), "A", 2)); Divider(); Item("Layer", value = layer(tracks[0].layer)?.label) } }
        tracks.mapNotNull { it.net }.distinct().singleOrNull()?.let { NetCard(p, it) } }
    if (vias.isNotEmpty()) Group(if (vias.size == 1) "Via of ${p.quick.name(vias[0].net)}" else "${vias.size} vias") { val a = vias[0]; val set = vias.mapTo(HashSet()) { it.id }; Length(p, "Hole", a.drill, 0.1, 6.0) { x -> p.change("Size of a via") { p.edit.via(it, set, x, max(a.diameter, x + mm(0.1))) } }; Divider(); Length(p, "Copper across", a.diameter, a.drill.mm() + 0.05, 10.0) { x -> p.change("Size of a via") { p.edit.via(it, set, a.drill, x) } } }
    if (holes.isNotEmpty()) Group(if (holes.size == 1) "Screw hole" else "${holes.size} screw holes", "3.2 mm lets an M3 screw through.") { val set = holes.mapTo(HashSet()) { it.id }; Length(p, "Diameter", holes[0].drill, 0.3, 30.0) { x -> p.change("Size of a hole") { p.edit.hole(it, set, x) } } }
    texts.singleOrNull()?.let { t -> Group("Writing on the board") { Item(t.text, glyph = Glyph.PENCIL, onClick = { p.m.prompt = Prompt.Words("Writing on the board", "", t.text) { s -> if (s.isNotBlank()) p.change("Change the writing") { p.edit.text(it, t.id) { x -> x.copy(text = s.take(200)) } } } }); Divider(); Length(p, "Height of a capital", t.size, 0.5, 30.0) { x -> p.change("Size of the writing") { p.edit.text(it, t.id) { a -> a.copy(size = x) } } }; Divider(); Item("On the bottom") { Toggle(t.bottom, "Writing on the bottom") { on -> p.change("Other side") { p.edit.text(it, t.id) { a -> a.copy(bottom = on) } } } } } }
    areas.singleOrNull()?.let { a -> Group("Copper area", "Pads of the same net are joined by thin spokes, so that they can still be soldered.") { p.quick.nets.values.filter { it.pins.size > 1 }.sortedBy { !it.isPower() }.take(40).forEach { n -> Item(p.quick.name(n.id), onClick = { p.change("Net of an area") { p.edit.pour(it, a.id) { x -> x.copy(net = n.id) } } }) { if (a.net == n.id) GlyphIcon(Glyph.CHECK, Bench.c.accent) } } } }
}

@Composable private fun Turning(p: PcbModel) { val free = p.parts.none { it.locked }; Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), Arrangement.SpaceBetween) { IconBtn(Glyph.ROTATE_CW, "Rotate", enabled = free) { p.turn() }; IconBtn(Glyph.FLIP, "Put on the other side", enabled = free) { p.flip() }; IconBtn(if (free) Glyph.LOCK_OPEN else Glyph.LOCK, if (free) "Lock in place" else "Unlock", on = !free) { p.lock(free) }; IconBtn(Glyph.TRASH, "Take off the board", enabled = free, tint = Bench.c.danger) { p.delete() } } }

@Composable private fun PartCard(p: PcbModel, x: PcbPart) { val part = p.project.circuit.parts[x.part] ?: return; val q = p.quick.byPart[x.part] ?: return; val def = q.def; var pick by remember(x.part) { mutableStateOf(false) }; var own by remember(x.part) { mutableStateOf(false) }
    Group("${part.refDes}, ${def.name}") { fun at(n: Nm) = p.change("Move") { p.edit.move(it, setOf(x.part), n - x.at) }
        Turning(p)
        if (!x.locked) { Divider(); val o = p.layout.outline; val x0 = o.minOfOrNull { it.x } ?: 0; val y0 = o.minOfOrNull { it.y } ?: 0; Length(p, "From the left edge", x.at.x - x0, -900.0, 900.0) { at(Nm(it + x0, x.at.y)) }; Divider(); Length(p, "From the top edge", x.at.y - y0, -900.0, 900.0) { at(Nm(x.at.x, it + y0)) }; Divider()
            Item("Turned") { NumberBox("${(x.rotMilliDeg / 1000.0).short()}°", "Change the angle") { p.m.prompt = Prompt.Number("Angle of ${part.refDes}", "°", (x.rotMilliDeg / 1000.0).short(), -360.0..360.0) { d -> p.change("Rotate") { p.edit.put(it, x.copy(rotMilliDeg = (d * 1000).roundToInt().mod(360_000))) } } } } }
        Divider(); Item("Side", value = if (x.bottom) "Bottom" else "Top") }
    val pads = def.physical(part).pads; fun use(id: String?) { p.change("Footprint") { q2 -> q2.copy(circuit = q2.circuit.copy(parts = q2.circuit.parts + (part.id to part.copy(values = if (id == null) part.values - Footprints.OWN else part.values + (Footprints.OWN to id))))) }; pick = false; own = false }
    Group("Footprint", "${q.fp.trust.say}.${if (q.fp.trust == Trust.STANDARD) "" else " Measure your part before you order the board."}") { Print(q.fp, Modifier.fillMaxWidth().height(150.dp)); Divider(); Item(q.fp.id.name().replaceFirstChar { it.uppercase() }, about = "${q.fp.pads.size} pads, ${q.fp.body.w.mm().short()} by ${q.fp.body.h.mm().short()} mm"); Divider()
        Item("Choose another", chevron = !pick, glyph = Glyph.PACKAGE, onClick = { pick = !pick; own = false }); if (pick) { if (Footprints.OWN in part.values) { Divider(); Item("The one of its package", glyph = Glyph.REFRESH_CCW, onClick = { use(null) }) }
            (def.packages.map { it.id } + Footprints.more).distinct().mapNotNull { id -> Footprints.named(id, pads.size)?.takeIf { f -> f.id != q.fp.id && f.pads.size <= pads.size + 2 && pads.keys.all { k -> f.pads.any { it.number == k } } } }.forEach { f -> Divider(); Item(f.id, about = "${f.pads.size} pads, ${f.body.w.mm().short()} by ${f.body.h.mm().short()} mm", onClick = { use(f.id) }) } }
        Divider(); val c = LocalContext.current; val scope = rememberCoroutineScope()
        val file = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) scope.launch { try { val (id, notes) = withContext(Dispatchers.IO) { KiCadBoard(p.m.lib).footprint(bench.sim.ModelIndex.decode(bench.app.Export.read(c, uri, 10_000_000).second)) }; val have = Footprints.named(id)!!.pads.mapTo(HashSet()) { it.number }; val gone = pads.filterValues { it != null }.keys - have; if (gone.isNotEmpty()) p.m.message = "This footprint has no pad ${gone.take(5).joinToString()}, which ${part.refDes} needs" else { use(id); notes.firstOrNull()?.let { p.m.message = it } } } catch (e: Exception) { if (e is CancellationException) throw e; p.m.message = e.message ?: "The file could not be read" } } }
        Item("Open a KiCad footprint", about = "A .kicad_mod file, such as makers offer for their parts", glyph = Glyph.FILE_INPUT, onClick = { file.launch(arrayOf("*/*")) }); Divider(); Item("Make your own", chevron = !own, glyph = Glyph.RULER, onClick = { own = !own; pick = false }); if (own) OwnForm(p, pads.size, Footprints.own(q.fp.id), ::use) } }

/** A footprint from the measurements in a datasheet, with a picture that changes along. */
@Composable private fun OwnForm(p: PcbModel, pins: Int, now: Footprints.Own?, onUse: (String) -> Unit) { val start = when { pins == 2 -> Footprints.Kind.TWO; pins % 2 == 0 -> Footprints.Kind.DUAL; else -> Footprints.Kind.ROW }; var o by remember { mutableStateOf(now ?: Footprints.Own(start, pins, if (pins == 2) 5.08 else 2.54, if (start == Footprints.Kind.DUAL) 7.62 else 0.0, 1.6, 1.6, 0.8, 10.0, 8.0)) }
    fun with(kind: Footprints.Kind = o.kind, pitch: Double = o.pitch, across: Double = o.across, padW: Double = o.padW, padH: Double = o.padH, hole: Double = o.hole, w: Double = o.w, h: Double = o.h) { o = Footprints.Own(kind, o.pins, pitch, across, padW, padH, hole, w, h) }
    Column { Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Space.m), Arrangement.spacedBy(6.dp)) { Footprints.Kind.entries.filter { it == Footprints.Kind.ROW || it == Footprints.Kind.TWO && pins == 2 || it == Footprints.Kind.DUAL && pins % 2 == 0 || it == Footprints.Kind.QUAD && pins % 4 == 0 || it == Footprints.Kind.GRID && pins >= 4 }.forEach { k -> Chip(k.label, o.kind == k) { with(kind = k) } } }
        val f = if (o.fault == null) Footprints.named(o.id) else null; if (f != null) Print(f, Modifier.fillMaxWidth().height(150.dp)); Length(p, "Middle to middle of two pads", mm(o.pitch), 0.2, 100.0) { with(pitch = it.mm()) }; if (o.kind == Footprints.Kind.DUAL || o.kind == Footprints.Kind.QUAD) { Divider(); Length(p, "Between the rows", mm(o.across), 0.5, 200.0, "Middle to middle") { with(across = it.mm()) } }
        Divider(); Length(p, "Pad width", mm(o.padW), 0.1, 50.0) { with(padW = it.mm()) }; Divider(); Length(p, "Pad height", mm(o.padH), 0.1, 50.0) { with(padH = it.mm()) }; Divider(); Length(p, "Hole", mm(o.hole), 0.0, 10.0, "0 for a pad on the surface") { with(hole = it.mm()) }; Divider(); Length(p, "Body width", mm(o.w), 0.1, 200.0) { with(w = it.mm()) }; Divider(); Length(p, "Body height", mm(o.h), 0.1, 200.0) { with(h = it.mm()) }
        o.fault?.let { Txt(it, Bench.t.small, Bench.c.danger, Modifier.padding(Space.m)) }; Button("Use this footprint", Modifier.fillMaxWidth().padding(Space.m), enabled = f != null) { onUse(o.id) } } }

/** A picture of a footprint. */
@Composable private fun Print(f: Footprint, modifier: Modifier) { val c = Bench.c; val words = androidx.compose.ui.text.rememberTextMeasurer(); val type = Bench.t.small; Canvas(modifier.padding(14.dp).semantics { contentDescription = "Picture of the footprint" }) { val b = f.copper + f.body; val s = min((size.width - 28.dp.toPx()) / b.w, size.height / b.h); val ox = size.width / 2 - (b.l + b.r) / 2f * s; val oy = size.height / 2 - (b.t + b.b) / 2f * s
        drawRect(c.ink2, Offset(ox + f.body.l * s, oy + f.body.t * s), Size(f.body.w * s, f.body.h * s), style = Stroke(1.dp.toPx()))
        for (d in f.pads) { val r = if (d.form == Form.ROUND) min(d.w, d.h) / 2f * s else if (d.form == Form.SOFT) min(d.w, d.h) / 5f * s else 0f; drawRoundRect(if (!d.plated) c.line else if (d.through) Color(0xFFD0AE6C) else Layer.FRONT.tint, Offset(ox + (d.x - d.w / 2) * s, oy + (d.y - d.h / 2) * s), Size(d.w * s, d.h * s), CornerRadius(r, r)); if (d.through) drawRoundRect(c.group, Offset(ox + (d.x - d.hw / 2) * s, oy + (d.y - d.hh / 2) * s), Size(d.hw * s, d.hh * s), CornerRadius(min(d.hw, d.hh) / 2f * s)) }
        f.pads.firstOrNull { it.number == "1" }?.let { d -> val t = words.measure("1", type.copy(color = c.ink)); val x = ox + (d.x - d.w / 2) * s - t.size.width - 3.dp.toPx(); drawText(t, topLeft = Offset(max(0f, x), oy + d.y * s - t.size.height / 2)) } } }

@Composable private fun NetCard(p: PcbModel, id: NetId) { val v = p.full ?: p.quick; val n = v.nets[id] ?: return; val r = p.layout.rule; val left = v.guides.count { it.net == id }; val key = "w:" + id.v
    Group("Connection: ${v.name(id)}", "Its width counts for the tracks that are laid from now on.") { Item("Pins", value = "${n.pins.size}"); Divider(); Item("Track so far", value = "${(v.long(id) / 1e6).short()} mm"); Divider(); Item("Still missing", value = "$left"); Divider(); Length(p, "Width of new tracks", r.width(n), 0.1, 20.0) { x -> p.change("Width of a connection") { p.edit.rules(it, mapOf(key to x)) } }
        Divider(); if (left > 0) Item("Lay its tracks", glyph = Glyph.ROUTE, onClick = { p.route(setOf(id)) }); if (p.layout.tracks.any { it.net == id }) { Item("Lay them again", glyph = Glyph.REFRESH_CCW, onClick = { p.route(setOf(id), true) }); Divider(); Item("Take its tracks up", glyph = Glyph.TRASH, tint = Bench.c.danger, onClick = { p.change("Take tracks up") { p.edit.unroute(it, setOf(id)) } }) } } }

@Composable private fun RulesCard(p: PcbModel) { val r = p.layout.rule; var more by remember { mutableStateOf(false) }; val name = r.name
    Group("What the maker can do", name?.let { Rules.PRESETS.getValue(it).note } ?: "Your own measurements.") { Rules.PRESETS.forEach { (n, s) -> Item(n, onClick = { p.change("Rules: $n") { p.edit.rules(it, s.rules) } }) { if (n == name) GlyphIcon(Glyph.CHECK, Bench.c.accent) }; Divider() }
        Item(if (more) "Fewer measurements" else "All measurements", glyph = if (more) Glyph.CHEVRON_UP else Glyph.CHEVRON_DOWN, onClick = { more = !more }); if (more) Rules.LABELS.forEach { (k, t) -> Divider(); Length(p, t, r[k], 0.0, 10.0) { x -> p.change("Rules") { p.edit.rules(it, mapOf(k to x)) } } } } }

@Composable private fun NetList(p: PcbModel) { val v = p.full ?: p.quick; val l = v.nets.values.filter { n -> n.pins.size > 1 && v.pads.any { it.net == n.id } }.sortedWith(compareBy({ n -> v.guides.none { it.net == n.id } }, { v.name(it.id) })); if (l.isEmpty()) return
    Group("Connections") { l.take(80).forEachIndexed { i, n -> if (i > 0) Divider(); val k = v.guides.count { it.net == n.id }; Item(v.name(n.id).replaceFirstChar { it.uppercase() }, value = if (k == 0) "Done" else "$k missing", onClick = { p.net = if (p.net == n.id) null else n.id }) } } }

/** The bar under the board. */
@Composable fun PcbTools(p: PcbModel, s: SolidState, modifier: Modifier, wide: Boolean, onSteps: () -> Unit, onInspector: () -> Unit) = Column(modifier.padding(horizontal = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) { val m = p.m; val c = Bench.c; val t = p.tool
    @Composable fun note(x: String) = Txt(x, Bench.t.small, c.ink2, Modifier.padding(horizontal = 12.dp).widthIn(max = 380.dp))
        @Composable fun done() = Button("Done", kind = Btn.PLAIN) { p.choose(PcbTool.Hand) }
    val b = p.busy; if (b != null) { FloatBar { Row(Modifier.padding(start = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Column(Modifier.width(230.dp)) { Txt(b.what, Bench.t.smallStrong); Txt(if (b.stop) "Stopping" else b.say, Bench.t.small, c.ink2, max = 1); Spacer(Modifier.height(5.dp)); Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(c.line)) { Box(Modifier.fillMaxWidth(b.part.coerceIn(0.02f, 1f)).fillMaxHeight().background(c.accent)) } }; Button("Stop", kind = Btn.PLAIN, glyph = Glyph.SQUARE, enabled = !b.stop) { b.stop = true } } }; return@Column }
    val hint: (@Composable () -> Unit)? = when { p.solid -> null
        t is PcbTool.Place -> {{ note("Tap where ${p.project.circuit.parts[t.part]?.refDes} should go, or drag it there"); IconBtn(Glyph.ROTATE_CW, "Rotate") { p.turn() }; done() }}
        t == PcbTool.Track -> {{ note(if (p.path.isEmpty()) (if (p.pairing) "Start on a pad of the pair, such as D+" else "Drag or tap from a pad, a via or a track") else "Tap each corner. It ends at a pad of ${p.quick.name(p.pathNet)}"); NumberBox(p.width.show(), "Width of the track") { m.prompt = Prompt.Number("Width of the track", "mm", p.width.mm().short(), 0.05..20.0) { p.wide = bench.pcb.mm(it) } }
            if (p.path.isEmpty()) IconBtn(Glyph.PAIR, "Draw two tracks side by side", on = p.pairing) { p.pairing = !p.pairing }; if (!p.pairing) IconBtn(Glyph.PUSH, "Push other tracks aside", on = p.push) { p.push = !p.push }
            IconBtn(Glyph.CORNER_DOWN_RIGHT, "Slanting piece first", on = p.slant) { p.slant = !p.slant }; if (p.path.isNotEmpty()) { if (p.layout.layers.size > 1) IconBtn(Glyph.CIRCLE_DOT, "Go on through a via") { val l = p.layout.layers; p.through(l[(l.indexOf(p.layer) + 1) % l.size]) }; IconBtn(Glyph.UNDO_2, "One corner back") { p.back() }; Button("End here", kind = Btn.PLAIN) { p.finish() } } else done() }}
        t == PcbTool.Fill -> {{ note("Drag a frame. The copper area becomes ${p.quick.name(p.net ?: p.ground)}"); done() }}; t == PcbTool.Hole -> {{ note("Tap where a screw goes"); done() }}; t is PcbTool.Text -> {{ note("Tap where the writing goes"); done() }}
        t == PcbTool.Edge -> {{ note(if (p.path.isEmpty()) "Tap the first corner of the board" else "Tap each corner, and the first one again to close it"); IconBtn(Glyph.CORNER_DOWN_RIGHT, "Slanting piece first", on = p.slant) { p.slant = !p.slant }; if (p.path.isNotEmpty()) IconBtn(Glyph.UNDO_2, "One corner back") { p.back() }; done() }}
        p.parts.isNotEmpty() || p.picked.isNotEmpty() -> {{ val one = p.parts.singleOrNull()?.takeIf { p.picked.isEmpty() }; note(one?.let { p.project.circuit.parts[it.part]?.refDes } ?: p.layout.tracks.firstOrNull { it.id == p.picked.singleOrNull() }?.takeIf { p.parts.isEmpty() }?.let { "Track of ${p.quick.name(it.net)}, ${it.width.show()}" } ?: "${p.parts.size + p.picked.size} selected")
            val fixed = p.parts.isNotEmpty() && p.parts.all { it.locked }; if ((p.parts.isNotEmpty() || p.layout.texts.any { it.id in p.picked }) && !fixed) { IconBtn(Glyph.ROTATE_CW, "Rotate") { p.turn() }; IconBtn(Glyph.FLIP, "Put on the other side") { p.flip() } }; if (p.parts.isNotEmpty()) IconBtn(if (fixed) Glyph.LOCK else Glyph.LOCK_OPEN, if (fixed) "Unlock" else "Lock in place", on = fixed) { p.lock(!fixed) }
            if (!fixed) IconBtn(Glyph.TRASH, if (p.parts.isEmpty()) "Delete" else "Take off the board", tint = c.danger) { p.delete() }; if (!wide) IconBtn(Glyph.SLIDERS_HORIZONTAL, "Inspector", onClick = onInspector) }}
        else -> null }
    if (hint != null) FloatBar { Row(Modifier.horizontalScroll(rememberScrollState()).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) { hint() } }
    if (p.solid) FloatBar { Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) { Button("Drawing", kind = Btn.PLAIN, glyph = Glyph.PENCIL) { p.solid = false }; BarGap(); Button("Turn over", kind = Btn.PLAIN, glyph = Glyph.FLIP) { s.under = !s.under }; IconBtn(Glyph.MAXIMIZE, "Fit the board to the screen") { s.fits++ }; BarGap()
            PAINTS.forEach { (n, rgb) -> val on = p.layout.paint == rgb; Box(Modifier.size(44.dp, 48.dp).clickable { p.change("Colour of the paint", "paint") { it.copy(pcb = it.pcb.copy(paint = rgb)) } }.semantics { contentDescription = "$n paint"; selected = on }, Alignment.Center) { Box(Modifier.size(28.dp).clip(CircleShape).background(if (on) c.ink else c.line).padding(if (on) 3.dp else 1.dp).clip(CircleShape).background(Color(0xFF000000.toInt() or rgb))) } } } }
    else FloatBar { Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) { if (!wide) { IconBtn(Glyph.CIRCUIT_BOARD, "Steps of the board", tint = c.accent, onClick = onSteps); IconBtn(Glyph.UNDO_2, "Undo", enabled = m.undoLabel != null) { m.undo() }; IconBtn(Glyph.REDO_2, "Redo", enabled = m.redoLabel != null) { m.redo() } }
            fun tool(x: PcbTool) = p.choose(if (t == x) PcbTool.Hand else x)
                IconBtn(Glyph.MOUSE_POINTER_2, "Select and move", on = t == PcbTool.Hand) { p.choose(PcbTool.Hand) }; IconBtn(Glyph.SQUARE_DASHED_MOUSE_POINTER, if (m.adding) "Select one at a time" else "Select several", on = m.adding) { m.several(); if (t != PcbTool.Hand) p.choose(PcbTool.Hand) }
            IconBtn(Glyph.ROUTE, "Draw a track", on = t == PcbTool.Track) { tool(PcbTool.Track) }; IconBtn(Glyph.LAYERS, "Copper area", on = t == PcbTool.Fill) { tool(PcbTool.Fill) }; IconBtn(Glyph.CIRCLE_DOT, "Screw hole", on = t == PcbTool.Hole) { tool(PcbTool.Hole) }
            IconBtn(Glyph.TYPE, "Write on the board", on = t is PcbTool.Text) { if (t is PcbTool.Text) p.choose(PcbTool.Hand) else m.prompt = Prompt.Words("Writing on the board", "A name, a date or what a plug is for.", "") { x -> if (x.isNotBlank()) p.choose(PcbTool.Text(x.trim().take(200))) } }; BarGap()
            p.layout.layers.forEach { l -> val on = l == p.layer; Box(Modifier.size(44.dp, 48.dp).clickable { p.work(l) }.semantics { contentDescription = "Work on ${l.label.lowercase()}"; selected = on }, Alignment.Center) { Box(Modifier.size(30.dp).clip(RoundedCornerShape(9.dp)).background(if (on) l.tint else l.tint.copy(alpha = 0.22f)), Alignment.Center) { Txt(when (l) { Layer.FRONT -> "T"; Layer.BACK -> "B"; else -> l.id }, Bench.t.smallStrong, if (on) Color(0xFF10110F) else c.ink) } } }
            BarGap(); IconBtn(Glyph.EYE, if (p.names) "Hide the printing" else "Show the printing", on = p.names) { p.names = !p.names }; IconBtn(Glyph.BOX, "The finished board in 3D") { p.choose(PcbTool.Hand); p.solid = true }; IconBtn(Glyph.MAXIMIZE, "Fit the board to the screen") { p.fitRequest++ } } } }

/** Everything that can be done with what was pressed for a while. */
@Composable fun PcbMenu(p: PcbModel, at: Triple<IntOffset, Hit?, Nm>?, onClose: () -> Unit) { if (at == null) return; val (o, h, n) = at; val m = p.m; val net = (h as? Hit.OfCopper)?.net ?: (h as? Hit.OfPart)?.let { x -> p.quick.pads.filter { it.placed?.part?.id == x.part }.minByOrNull { it.blob.gap(n) }?.takeIf { it.blob.gap(n) <= 0 }?.net }
    ContextMenu(o, buildList { if (h is Hit.OfPart) { val x = p.layout.parts.firstOrNull { it.part == h.part }; val fixed = x?.locked == true; add(MenuItem("Rotate", Glyph.ROTATE_CW, enabled = !fixed) { p.turn() }); add(MenuItem("Put on the other side", Glyph.FLIP, enabled = !fixed) { p.flip() }); add(MenuItem(if (fixed) "Unlock" else "Lock in place", if (fixed) Glyph.LOCK_OPEN else Glyph.LOCK) { p.lock(!fixed) }) }
        if (net != null) { val name = p.quick.name(net); add(MenuItem("Show all of $name", Glyph.HIGHLIGHTER) { p.clear(); p.net = net }); if ((p.full ?: p.quick).guides.any { it.net == net }) add(MenuItem("Lay the tracks of $name", Glyph.ROUTE) { p.route(setOf(net)) }); if (p.layout.tracks.any { it.net == net }) add(MenuItem("Take the tracks of $name up", Glyph.TRASH) { p.change("Take tracks up") { p.edit.unroute(it, setOf(net)) } }) }
        if (h != null) add(MenuItem(if (h is Hit.OfPart) "Take off the board" else "Delete", Glyph.TRASH, danger = true) { p.delete() }) else { add(MenuItem("Track from here", Glyph.ROUTE) { p.choose(PcbTool.Track) }); add(MenuItem("Screw hole here", Glyph.CIRCLE_DOT) { p.hole(n) }); add(MenuItem("Select everything", Glyph.SQUARE_DASHED_MOUSE_POINTER) { p.selectAll() }); add(MenuItem("Fit the edge around the parts", Glyph.MAXIMIZE) { p.frame() }) } }, (h as? Hit.OfPart)?.let { m.project.circuit.parts[it.part]?.refDes } ?: net?.let { p.quick.name(it) }, onClose) }
