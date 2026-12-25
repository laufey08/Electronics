package bench.app.pcb

import androidx.compose.runtime.*
import bench.app.editor.*
import bench.model.*
import bench.pcb.*
import bench.schematic.Item
import kotlinx.coroutines.*
import kotlin.math.*

sealed interface PcbTool { data object Hand : PcbTool; data object Track : PcbTool; /** A copper area, drawn as a frame. */ data object Fill : PcbTool; /** The edge of the board, corner by corner. */ data object Edge : PcbTool; data object Hole : PcbTool; data class Text(val text: String) : PcbTool; data class Place(val part: PartId) : PcbTool }

/** Where the end of a track would go, and what is in its way. */
class Aim(val points: List<Nm>, val why: String?, val copper: Copper?, /** Tracks that make room. */ val moved: List<Track> = emptyList(), /** Both tracks when a pair is drawn. */ val twin: Pair2? = null, val tail: PairEnd? = null)
/** Work in the background. */ class Busy(val what: String) { var part by mutableFloatStateOf(0f); var say by mutableStateOf(""); @Volatile var stop = false }

/** The circuit board of an open project. The parts that are selected are those of the other views. */
@Stable class PcbModel(val m: EditorModel) { val edit = BoardEdit(m.lib)
    val project get() = m.project; val layout get() = project.pcb
    var tool by mutableStateOf<PcbTool>(PcbTool.Hand); private set
    private var chosen by mutableStateOf(Layer.FRONT); /** The layer that is worked on. */ val layer get() = chosen.takeIf { it in layout.layers } ?: layout.layers.first()
    var hidden by mutableStateOf(emptySet<Layer>()); var names by mutableStateOf(true)
    /** The finished board in 3D instead of the drawing. */ var solid by mutableStateOf(false)
    /** Tracks, vias, copper areas, screw holes and texts that are selected. */ var picked by mutableStateOf(emptySet<String>()); private set
    /** The net that is lit up. */ var net by mutableStateOf<NetId?>(null)
    /** How far the selection is being dragged. */ var lift by mutableStateOf<Nm?>(null)
    var fitRequest by mutableIntStateOf(0); var lookAt by mutableStateOf<Nm?>(null); var filesOpen by mutableStateOf(false)

    /** The board without its copper areas, right after every change. */ val quick by derivedStateOf { BoardView(project, m.lib) }
    /** The same with areas and checks, a moment later. */ var full by mutableStateOf<BoardView?>(null); private set
    var faults by mutableStateOf<List<Fault>>(emptyList()); private set
    /** True when [full] and [faults] speak of the board as it is now. */ val fresh get() = full?.let { it.project.pcb === layout && it.project.circuit === project.circuit } == true
    suspend fun look() { val p = project; val (v, f) = withContext(Dispatchers.Default) { val v = BoardView(p, m.lib).filled(); v to v.faults() }; full = v; faults = f; net = net?.takeIf { it in v.nets }
        val l = p.pcb; val there = l.tracks.map { it.id } + l.vias.map { it.id } + l.pours.map { it.id } + l.holes.map { it.id } + l.texts.map { it.id }; val keep = picked.intersect(there.toSet()); if (keep != picked) picked = keep }
    val open by derivedStateOf { faults.open(layout) }

    fun change(label: String, group: Any? = null, f: (Project) -> Project) { if (busy != null) { m.message = "Wait until this is finished, or stop it"; return }; m.edit(label, group, f) }
    fun choose(t: PcbTool) { path = emptyList(); tool = t; if (t != PcbTool.Hand) clear() }
    fun work(l: Layer) { hidden = hidden - l; if (l == layer) return; if (path.isNotEmpty()) through(l) else chosen = l }

    // ---- Selecting ----

    val parts by derivedStateOf { m.selectedParts.mapNotNull { p -> layout.parts.firstOrNull { it.part == p.id } } }
    val ids get() = parts.mapTo(HashSet()) { it.part }
    fun clear() { m.selection = emptySet(); picked = emptySet(); net = null }
    fun pick(h: Hit?, add: Boolean) { val more = add || m.adding; when (h) {
        null -> if (!more) clear()
        is Hit.OfPart -> { if (!more) picked = emptySet(); m.pick(Item.Sym(h.part, 0), more); net = null }
        else -> { if (!more) m.selection = emptySet(); picked = if (more) (if (h.id in picked) picked - h.id else picked + h.id) else setOf(h.id); net = (h as? Hit.OfCopper)?.net } } }
    fun pickAll(parts: Set<PartId>, things: Set<String>, add: Boolean) { val s = parts.mapTo(LinkedHashSet<Item>()) { Item.Sym(it, 0) }; m.selection = if (add) m.selection + s else s; picked = if (add) picked + things else things; net = null }
    fun selectAll() = pickAll(layout.parts.mapTo(HashSet()) { it.part }, (layout.tracks.map { it.id } + layout.vias.map { it.id } + layout.holes.map { it.id } + layout.texts.map { it.id }).toSet(), false)
    /** Goes to a fault and selects what it is about. */
    fun show(f: Fault) { solid = false; pickAll(f.parts, emptySet(), false); lookAt = f.at ?: f.parts.firstNotNullOfOrNull { quick.byPart[it] }?.at?.at }

    // ---- Changing what is selected ----

    private fun free(): Set<PartId> { val l = parts.filter { it.locked }; if (l.isNotEmpty()) m.message = if (l.size == 1) "${project.circuit.parts[l[0].part]?.refDes} is locked in place. Unlock it first" else "${l.size} parts are locked in place. Unlock them first"; return parts.filter { !it.locked }.mapTo(HashSet()) { it.part } }
    fun move(d: Nm, group: Any? = null) { if (d == Nm(0, 0)) return; val go = free(); val things = picked; change("Move", group) { p -> edit.shift(edit.move(p, go, d), things, d) } }
    fun turn() { val t = tool as? PcbTool.Place; if (t != null) { turned = (turned + 90) % 360; return }; val go = free(); val x = picked; change("Rotate") { p -> x.fold(edit.turn(p, go)) { q, id -> edit.text(q, id) { it.copy(rotMilliDeg = (it.rotMilliDeg + 90_000).mod(360_000)) } } } }
    fun flip() { val go = free(); val x = picked; change("Other side") { p -> x.fold(edit.flip(p, go)) { q, id -> edit.text(q, id) { it.copy(bottom = !it.bottom) } } } }
    fun lock(on: Boolean) = change(if (on) "Lock in place" else "Unlock") { edit.lock(it, ids, on) }
    fun delete() { val go = if (parts.isEmpty()) emptySet() else free(); val x = picked; if (go.isEmpty() && x.isEmpty()) return; change(if (go.isEmpty()) "Delete" else "Take off the board") { edit.drop(edit.lift(it, go), x) }; if (go.isNotEmpty()) m.message = "Taken off the board. ${if (go.size == 1) "It stays" else "They stay"} in the schematic."; clear() }
    fun nudge(x: Int, y: Int) = move(Nm(x * STEP, y * STEP), "nudge")

    // ---- Putting parts down ----

    /** Parts that someone left off the board and gave a reason for. */ val leftOff get() = quick.waiting.filter { !layout.excused["MISSING:" + it.id.v].isNullOrBlank() }.mapTo(HashSet()) { it.id }

    /** How a part in the hand is turned. */ var turned by mutableIntStateOf(0); private set
    fun put(at: Nm) { val t = tool as? PcbTool.Place ?: return; val deg = turned; change("Place on the board") { edit.put(it, PcbPart(t.part, at.onGrid(), deg * 1000, layout.copperLayers == 1 && quick.waiting.firstOrNull { p -> p.id == t.part }?.let { p -> m.lib.of(project.circuit, p)?.let { d -> Footprints.of(d, p) } }?.smd == true)) }
        val next = BoardView(project, m.lib).waiting.firstOrNull { it.id !in leftOff }; if (next != null) tool = PcbTool.Place(next.id) else { choose(PcbTool.Hand); m.message = "Every part is on the board" } }

    // ---- Drawing tracks ----

    /** Corners so far. */ var path by mutableStateOf<List<Nm>>(emptyList()); private set
    var pathNet by mutableStateOf<NetId?>(null); private set; private var from: Copper? = null; private var strokes = 0
    /** Whether other tracks make room for the one that is drawn. */ var push by mutableStateOf(true)
    /** Whether two tracks are drawn side by side, such as D+ and D-. */ var pairing by mutableStateOf(false)
    private var head: PairEnd? = null; private var tail: PairEnd? = null
    /** Whether the slanting piece comes first. */ var slant by mutableStateOf(false)
    /** A width chosen by hand, or null for that of the rules. */ var wide by mutableStateOf<Long?>(null)
    val width get() = wide ?: layout.rule.width(pathNet?.let { quick.nets[it] })
    fun start(at: Nm, reach: Long): Boolean { val g = quick.grip(at, reach, layer); val c = g.copper; if (c == null) { m.message = "Start on a pad, a via or a track"; return false }; head = null; tail = null; if (pairing) { head = quick.pairAt(c); if (head == null) { m.message = "Start a pair on a pad that has its partner beside it, such as D+ and D-"; return false } }; path = listOf(head?.at ?: g.at); pathNet = c.net; from = c; net = c.net; strokes++; return true }
    fun aim(at: Nm, reach: Long): Aim? { val a = path.lastOrNull() ?: return null; head?.let { return aim(it, at, reach) }; val g = quick.grip(at, reach, layer, pathNet, true); val c = g.copper?.takeIf { g.at != path[0] }; val pts = BoardEdit.bend(a, g.at, slant); val why = if (g.at == a) null else quick.clash(pts, width, layer, pathNet); val s = if (push && g.at != a) room(path + pts.drop(1)) else null; return Aim(pts, if (s != null) null else why, c, s?.moved ?: emptyList()) }
    /** The board with room for a track along [line], when others have to move for it and can. */
    private fun room(line: List<Nm>) = if (line.size < 2 || quick.clash(line, width, layer, pathNet) == null) null else quick.shove(line, width, listOf(layer), pathNet)
    private fun aim(h: PairEnd, at: Nm, reach: Long): Aim { val nets = listOf(h.a.net, h.b.net); val c = nets.map { quick.grip(at, reach, layer, it, true) }.firstOrNull { it.copper?.kind == Copper.Kind.PAD && it.copper?.placed !== h.a.placed }?.copper; val end = c?.let { quick.pairAt(it, nets.first { n -> n != it.net }) }
        val last = path.last(); val to = end?.at ?: (last + (at - last).onGrid())
        // At pads the bend that fits is taken, whichever comes first otherwise.
        fun by(slant: Boolean): Aim { val pts = BoardEdit.bend(last, to, slant); val t = quick.pair(path + pts.drop(1), h, end, width, layout.rule.gap, layer); return Aim(pts, t?.why, end?.a, twin = t, tail = end) }
        val first = by(slant); return if (first.why == null || end == null) first else by(!slant).takeIf { it.why == null } ?: first }
    /** What is drawn so far, as lines. */ fun laid() = head?.let { h -> quick.pair(path, h, tail, width, layout.rule.gap, layer)?.let { listOf(it.a, it.b) } ?: emptyList() } ?: listOf(path)
    /** One more corner. The track is finished when it reaches copper of its net. True when something was laid. */
    fun step(at: Nm, reach: Long): Boolean { val a = aim(at, reach) ?: return false; if (a.points.last() == path.last()) { finish(); return true }; if (a.why != null) { m.message = "That is ${a.why}"; return false }; path = path + a.points.drop(1); tail = a.tail; if (a.copper != null && a.copper !== from) finish(); return true }
    fun back() { path = path.dropLast(1); tail = null }
    fun finish() { val pts = path; val n = pathNet; val w = width; val h = head; val two = h?.let { quick.pair(pts, it, tail, w, layout.rule.gap, layer) }; val s = if (h == null && push) room(pts) else null; path = emptyList(); head = null
        if (h != null) { if (two == null) return; change("Draw a pair", "track$strokes") { edit.track(edit.track(it, h.a.net, layer, w, two.a), h.b.net, layer, w, two.b) }; val d = abs(two.more) / MM; m.message = if (d < 0.05) "Both tracks of the pair are equally long" else "${quick.name(if (two.more > 0) h.a.net else h.b.net)} is ${d.short()} mm longer than ${quick.name(if (two.more > 0) h.b.net else h.a.net)}"; return }
        if (pts.size > 1) change("Draw a track", "track$strokes") { p -> edit.track(if (s == null) p else p.copy(pcb = s.project.pcb), n, layer, w, pts) } }
    /** Goes on through a via on another layer. */
    fun through(to: Layer) { val at = path.lastOrNull() ?: return; if (head != null) { m.message = "A pair stays on one layer, because every via disturbs it"; return }; val here = quick.grid.at(Box(at.x, at.y, at.x, at.y)).any { it.plated && it.net == pathNet && it.layers and to.bit != 0 && it.layers and layer.bit != 0 && it.blob.gap(at) <= 0 }; val n = pathNet
        val pts = path; val w = width; val l = layer; var base = if (push) room(pts)?.project else null
        if (!here) { val v = base?.let { BoardView(it, m.lib) } ?: quick; v.clash(at, n)?.let { why -> base = (if (push) v.shove(listOf(at), layout.rule.via, layout.layers, n)?.project else null)?.takeIf { BoardView(it, m.lib).let { z -> z.clash(at, n) == null && (pts.size < 2 || z.clash(pts, w, l, n) == null) } } ?: run { m.message = "A via does not fit here. It would be $why"; return } } }
        change("Draw a track", "track$strokes") { p -> val q = edit.track(base?.let { p.copy(pcb = it.pcb) } ?: p, n, l, w, pts); if (here) q else edit.via(q, n, at) }; chosen = to; path = listOf(at); from = quick.grip(at, 1, to, n, true).copper }

    // ---- Areas, edge, holes, text ----

    val ground get() = quick.nets.values.firstOrNull { it.name == GROUND }?.id
    fun fill(a: Nm, b: Nm) { if (abs(a.x - b.x) < MM || abs(a.y - b.y) < MM) return; val n = net ?: ground; change("Copper area") { edit.pour(it, n, layer, BoardEdit.rounded(Box(min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y)), 0)) } }
    /** A ground area over the whole of a layer, or none. */
    fun flood(l: Layer) { val o = layout.outline; val had = layout.pours.filter { it.layer == l.id && it.outline == o }; if (had.isNotEmpty()) change("Remove the ground area") { p -> edit.drop(p, had.mapTo(HashSet()) { it.id }) } else change("Ground area") { edit.pour(it, ground, l, o) } }
    fun flooded(l: Layer) = layout.outline.isNotEmpty() && layout.pours.any { it.layer == l.id && it.outline == layout.outline }
    /** Changes the edge. Areas that covered the whole board still do. */
    fun outline(label: String, o: List<Nm>, more: (Project) -> Project = { it }) { val was = layout.outline; change(label) { p -> more(edit.outline(p, o).let { q -> q.copy(pcb = q.pcb.copy(pours = q.pcb.pours.map { if (it.outline == was) it.copy(outline = o) else it })) }) } }
    fun frame() { val o = edit.frame(project).pcb.outline; if (o.isEmpty()) m.message = "Put parts on the board first" else outline("Fit the edge", o); fitRequest++ }
    /** Radius of the corners, in millimetres. */ var round by mutableDoubleStateOf(2.0)
    val size: Pair<Double, Double>? get() = layout.outline.takeIf { it.size > 2 }?.let { o -> (o.maxOf { it.x } - o.minOf { it.x }).mm() to (o.maxOf { it.y } - o.minOf { it.y }).mm() }
    /** A plain rectangle of this size around the same middle. */
    fun size(w: Double, h: Double, round: Double) { val o = layout.outline; val c = if (o.isEmpty()) Nm(0, 0) else Nm((o.minOf { it.x } + o.maxOf { it.x }) / 2, (o.minOf { it.y } + o.maxOf { it.y }) / 2); outline("Size of the board", BoardEdit.rounded(Box(c.x - mm(w / 2), c.y - mm(h / 2), c.x + mm(w / 2), c.y + mm(h / 2)), mm(round))); fitRequest++ }
    fun drawn(d: Drawn) { val b = layout.outline.ifEmpty { d.outline }; fun mid(l: List<Nm>) = Nm((l.minOf { it.x } + l.maxOf { it.x }) / 2, (l.minOf { it.y } + l.maxOf { it.y }) / 2)
        val by = mid(b) - mid(d.outline); outline("Edge from a drawing", d.outline.map { it + by }) { p -> d.holes.fold(p) { q, (at, w) -> edit.hole(q, at + by, w) } }; fitRequest++; d.note?.let { m.message = "Left out of the drawing: $it" } }
    fun corner(at: Nm, reach: Long) { val g = at.onGrid(); val p = path; if (p.size > 2 && g.far(p[0]) <= max(reach, STEP)) { path = emptyList(); outline("Draw the edge", BoardEdit.tidy(p + BoardEdit.bend(p.last(), p[0], slant).drop(1)).dropLast(1)); choose(PcbTool.Hand) } else path = if (p.isEmpty()) listOf(g) else p + BoardEdit.bend(p.last(), g, slant).drop(1) }
    fun hole(at: Nm) = change("Screw hole") { edit.hole(it, at.onGrid(), mm(3.2)) }
    fun text(at: Nm) { val t = tool as? PcbTool.Text ?: return; change("Write on the board") { edit.text(it, t.text, at.onGrid(), bottom = layer == Layer.BACK) }; choose(PcbTool.Hand) }
    fun stitch() { val v = full ?: return; val n = ground ?: return; val q = v.stitched(n); val k = q.pcb.vias.size - v.layout.vias.size; if (k == 0) m.message = "There is no free room for vias in both areas" else { change("Tie the areas together") { it.copy(pcb = q.pcb) }; m.message = "$k vias join the ground areas" } }

    // ---- Work that takes a while ----

    var busy by mutableStateOf<Busy?>(null); private set
    /** Works on the board as it is now. What comes out is one step to undo. */
    fun work(what: String, label: String, f: (Project, Busy) -> Pair<Project, String?>) { if (busy != null) return; val b = Busy(what); val p = project; choose(PcbTool.Hand); clear(); busy = b
        m.s.scope.launch { val r = runCatching { f(p, b) }; withContext(Dispatchers.Main) { busy = null; val (q, say) = r.getOrElse { m.message = "This did not work: ${it.message ?: it}"; return@withContext }
            if (project.circuit !== p.circuit || layout !== p.pcb) m.message = "The circuit changed meanwhile, so this was left out" else { m.edit(label) { it.copy(pcb = q.pcb) }; say?.let { m.message = it }; fitRequest++ } } } }
    private fun place(p: Project, again: Boolean, b: Busy): Pair<Project, List<PartId>> { b.say = "Finding places"; val a = Arrange(p, m.lib, if (again) p.pcb.parts.filter { !it.locked }.mapTo(HashSet()) { it.part } else emptySet()); val off = leftOff; val q = edit.lift(a.place { b.stop }, off); return (if (q.pcb.outline.isEmpty()) edit.frame(q) else q) to a.left().filter { it !in off } }
    private fun lost(l: List<PartId>) = if (l.isEmpty()) null else "${l.take(4).joinToString { project.circuit.parts[it]?.refDes ?: "?" }}${if (l.size > 4) " and ${l.size - 4} more" else ""} found no room. Make the board larger"
    fun arrange(again: Boolean) = work("Placing the parts", "Place the parts") { p, b -> place(if (again) edit.unroute(p) else p, again, b).let { (q, l) -> q to lost(l) } }
    private fun lay(p: Project, nets: Set<NetId>?, b: Busy): Pair<Project, String?> { val (q, r) = autoroute(p, m.lib, nets, stop = { b.stop }) { x, s -> b.part = x; b.say = s }; val n = r.left.size
        return q to when { n > 0 -> "$n ${if (n == 1) "connection is" else "connections are"} still missing, shown as thin lines. Move parts apart, make the board larger or add layers"; r.tracks.isEmpty() -> "Everything is connected already"; else -> "Everything is connected" + if (r.narrow > 0) ". ${r.narrow} tracks are thinner than you asked for" else "" } }
    /** Lays what is missing, for all nets or some. [again] takes the old tracks up first. */
    fun route(nets: Set<NetId>? = null, again: Boolean = false) = work("Laying tracks", if (nets == null) "Lay all tracks" else "Lay tracks") { p, b -> lay(if (again) edit.unroute(p, nets) else p, nets, b) }
    fun everything() = work("Making the board", "Make the board") { p, b -> val (q, l) = place(p, false, b); val (z, say) = lay(q, null, b); z to (lost(l) ?: say) }
}
