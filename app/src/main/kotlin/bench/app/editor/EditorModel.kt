package bench.app.editor

import androidx.compose.runtime.*
import bench.app.*
import bench.app.wave.WaveState
import bench.model.*
import bench.schematic.*
import bench.sim.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock

sealed interface Tool {
    data object Select : Tool; data object Wire : Tool; data object Bus : Tool; data object Probe : Tool; data object Ground : Tool; data object Net : Tool; data object Power : Tool; data object Text : Tool; data object Port : Tool
    /** Puts a probe of the instruments on a wire or pin. */ data class Touch(val probe: String) : Tool
    data class Place(val def: PartDefId, val rot: Int = 0, val mirror: Boolean = false, val saved: SavedPart? = null) : Tool
}

/** A finished simulation with the circuit it belongs to, since the drawing may change afterwards. */
class Done(val id: Int, val command: String, val project: Project, val result: SimResult, val seconds: Double) {
    /** Whether anything that the result depends on has been edited since. */
    fun stale(now: Project) = now.circuit.bare != project.circuit.bare || now.schematic.directives != project.schematic.directives || now.models != project.models
}

/** What a dialog is asking for. */
sealed interface Prompt { data class Name(val kind: LabelKind, val at: Pt, val old: Label? = null) : Prompt; data class Note(val at: Pt, val old: Directive? = null) : Prompt; data class Rename(val old: String) : Prompt; data object Sheet : Prompt; data class Keep(val part: PartId) : Prompt; data class Edit(val part: PartId, val key: String) : Prompt
    /** A few words, such as a name or a note. */ class Words(val title: String, val about: String, val now: String, val lines: Int = 1, val set: (String) -> Unit) : Prompt
    /** The colour that the selected parts are highlighted with. */ data object Highlight : Prompt
    /** A number in [unit], from the keypad. */ class Number(val title: String, val unit: String, val now: String, val range: ClosedFloatingPointRange<Double>, val set: (Double) -> Unit) : Prompt }

/** The views of the one shared circuit. */
enum class Face(val label: String) { SCHEMATIC("Schematic"), BOARD("Breadboard"), PCB("PCB") }

/** The state of one open project. Every change goes through [edit], so undo, autosave and net names can never be forgotten. */
@Stable class EditorModel(val s: Services, start: Project, val recovered: Boolean = false) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val ed get() = s.editor; val lib get() = s.library; val draw get() = s.drawing
    // Drawings from before 0.2.1 have wires that run on past a junction; tidying splits them there.
    private val history = History(start.circuit.sheets.keys.fold(start, s.editor::tidy).withNets(s.library).let(bench.board.BoardEditor(s.library)::refit))
    var project by mutableStateOf(history.now); private set
    var undoLabel by mutableStateOf<String?>(null); private set
    var redoLabel by mutableStateOf<String?>(null); private set
    var selection by mutableStateOf<Set<Item>>(emptySet())
    var sheet by mutableStateOf(Sheet.ROOT); private set
    var tool by mutableStateOf<Tool>(Tool.Select); private set
    var face by mutableStateOf(Face.SCHEMATIC)
    /** The sheet with calculators or explanations. */ var learn by mutableStateOf<Learn?>(null)
    var prompt by mutableStateOf<Prompt?>(null)
    var adding by mutableStateOf(false) // tapping adds to the selection
    /** Corners of the wire being drawn. */
    var path by mutableStateOf<List<Pt>>(emptyList())
    /** A sentence shown briefly at the bottom. */
    var message by mutableStateOf<String?>(null)
    /** Asks the canvas to bring something into view. */
    var lookAt by mutableStateOf<Box?>(null); var fitRequest by mutableIntStateOf(0)
    val findings by derivedStateOf { Erc(s.library).check(project.drawn()) }
    /** The name of the net every wire of this sheet belongs to. */
    val netNames: Map<String, String> by derivedStateOf { val n = project.circuit.nets; draw.wireNets(project, sheet).mapNotNull { (w, id) -> n[id]?.let { w to it.name } }.toMap() }
    /** The schematic with its power on. */ val live by lazy { bench.app.board.LiveBench(this, drawn = true) }
    /** The instruments stand where the results would. */ var instruments by mutableStateOf(false); /** They open on the multimeter. */ var meterWanted by mutableStateOf(false)
    val leads by lazy { SheetLeads(this) }
    /** The programs of the microcontrollers. */ val code by lazy { bench.app.code.CodeModel(this) }
    val junctions by derivedStateOf { draw.junctions(project, sheet) }

    // ---- Editing ----

    val compare = Compare(this)
    fun edit(label: String, group: Any? = null, f: (Project) -> Project) { val next = f(project); if (next == project) return; history.apply(label, next.withNets(s.library).pruned(), group); sync(); autosave() }
    private fun sync() { project = history.now; undoLabel = history.undoLabel; redoLabel = history.redoLabel
        val parts = project.circuit.parts; if (sheet !in project.circuit.sheets) sheet = Sheet.ROOT
        val sch = project.schematic; val w = sch.wires.mapTo(HashSet()) { it.id }; val l = sch.labels.mapTo(HashSet()) { it.id }; val d = sch.directives.mapTo(HashSet()) { it.id }; val b = sch.buses.mapTo(HashSet()) { it.id }
        val keep = selection.filterTo(LinkedHashSet()) { when (it) { is Item.Sym -> it.part in parts; is Item.W -> it.id in w; is Item.L -> it.id in l; is Item.D -> it.id in d; is Item.B -> it.id in b } }; if (keep != selection) selection = keep }
    fun undo() { code.keep(); val l = undoLabel; if (history.undo()) { path = emptyList(); sync(); autosave(); message = "Undid: $l" } }
    fun redo() { code.keep(); val l = redoLabel; if (history.redo()) { sync(); autosave(); message = "Redid: $l" } }

    fun choose(t: Tool) { path = emptyList(); tool = t; if (t != Tool.Select && t != Tool.Probe) selection = emptySet() }
    fun open(id: SheetId) { path = emptyList(); selection = emptySet(); sheet = id; fitRequest++ }

    /** All units of a selected part, so moving half a chip does not surprise and deleting it is honest. */
    val selectedParts by derivedStateOf { selection.filterIsInstance<Item.Sym>().map { it.part }.distinct().mapNotNull { project.circuit.parts[it] } }

    /** Where a part held at [at] will land: it snaps into a wire under it. */
    fun landing(def: PartDefId, at: Pt, rot: Int, mirror: Boolean) = ed.onto(project, def, Placement(at, rot, mirror), sheet)
    fun place(def: PartDefId, at: Pt, rot: Int = 0, mirror: Boolean = false, saved: SavedPart? = null) {
        if (def.v == Sheet.PREFIX + sheet.v || inside(def.v.removePrefix(Sheet.PREFIX), sheet.v)) { message = "A sheet cannot contain itself"; return }
        var id: PartId? = null; try { edit("Place part") { p -> val (q, n) = ed.place(p, def, landing(def, at, rot, mirror), sheet); id = n; saved?.fill(q, n) ?: q } } catch (e: IllegalArgumentException) { message = e.message; return }; selection = project.schematic.symbols.filter { it.part == id }.map { Item.Sym(it.part, it.unit) }.toSet(); s.scope.launch { s.settings.used(def.v) } }
    /** Whether sheet [outer] contains, at any depth, an instance of sheet [inner]. */
    private fun inside(outer: String, inner: String, depth: Int = 0): Boolean = depth < 50 && project.circuit.parts.values.filter { it.sheet.v == outer && it.definition.v.startsWith(Sheet.PREFIX) }.any { val d = it.definition.v.removePrefix(Sheet.PREFIX); d == inner || inside(d, inner, depth + 1) }

    // ---- Several parts together ----

    /** The group that is selected as a whole. */
    val group by derivedStateOf { val ids = selectedParts.mapTo(HashSet()) { it.id }; project.circuit.groups.firstOrNull { it.parts == ids } }
    val grouped by derivedStateOf { selectedParts.any { project.circuit.groupOf(it.id) != null } }
    /** What belongs to an item: itself, or its whole group with the wires in between. */
    fun whole(i: Item): Set<Item> { val g = when (i) { is Item.Sym -> project.circuit.groupOf(i.part); is Item.L -> project.circuit.groups.firstOrNull { i.id in it.labels }; is Item.D -> project.circuit.groups.firstOrNull { i.id in it.labels }; else -> null } ?: return setOf(i); return ed.whole(project, g.parts) }
    /** A tap picks the whole group, and a second tap just the one thing in it. */
    fun pick(i: Item, add: Boolean = false) { val w = whole(i); selection = if (add) (if (i in selection) selection - w else selection + w) else if (w.size > 1 && selection == w) setOf(i) else w }
    fun several() { adding = !adding; if (adding) message = "Tap the parts you want, or draw a frame around them" }
    fun join() { val sel = selection; if (selectedParts.size + sel.count { it is Item.L || it is Item.D } < 2 || selectedParts.isEmpty()) { message = "Select two or more parts first"; return }; edit("Group") { ed.group(it, sel) }; message = "Grouped. A tap on one picks them all, another tap just that one." }
    fun part() { val ids = selectedParts.mapTo(HashSet()) { it.id }; edit("Ungroup") { it.ungroup(ids) } }
    fun nameGroup() { val g = group ?: return; prompt = Prompt.Words("Name of the group", "It is shown beside the group in both views.", if (g.named) g.name else "") { n -> if (n.isNotBlank()) edit("Name a group") { p -> p.regroup(g.id) { it.copy(name = n.trim().take(60)) } } } }
    fun highlight(color: Int) { val ids = selectedParts.mapTo(HashSet()) { it.id }; edit(if (color == 0) "Remove highlight" else "Highlight") { it.mark(ids, color) } }
    /** What is copied in one view can be pasted in the other, if the parts have a place there. */
    val clipboard get() = clip

    /** What is selected and locked in place, and the rest, which may move. */
    val locked by derivedStateOf { ed.locked(project, selection) }
    val loose get() = selection - locked
    /** What an edit of places may touch. Says so when a locked part is left out. */
    private fun free(): Set<Item> { val l = locked; if (l.isNotEmpty()) { val names = l.mapNotNull { project.circuit.parts[(it as Item.Sym).part]?.refDes }.distinct(); message = if (names.size == 1) "${names[0]} is locked in place. Unlock it first" else "${names.size} parts are locked in place. Unlock them first" }; return selection - l }
    fun lock(on: Boolean, all: Boolean = false) { val sel = if (all) project.schematic.symbols.filter { it.sheet == sheet }.mapTo(HashSet<Item>()) { Item.Sym(it.part, it.unit) } else selection; edit(if (on) "Lock in place" else "Unlock") { ed.lock(it, sel, on) } }
    fun delete() { if (selection.isEmpty()) return; val sel = free(); edit("Delete") { ed.delete(it, sel) }; selection = selection - sel }
    fun rotate() { (tool as? Tool.Place)?.let { tool = it.copy(rot = (it.rot + 1) % 4); return }; val sel = free(); val was = project; edit("Rotate") { ed.rotate(it, sel, sheet) }; touched(was) }
    private fun touched(was: Project) { if (ed.joined(was, project)) message = "It now touches a wire it was not connected to. Undo, or move it to a free place." }
    fun mirror() { (tool as? Tool.Place)?.let { tool = it.copy(mirror = !it.mirror); return }; val sel = free(); val was = project; edit("Mirror") { ed.mirror(it, sel, sheet) }; touched(was) }
    fun nudge(d: Pt) { val sel = free(); if (sel.isNotEmpty()) edit("Move", "nudge") { ed.move(it, sel, d, sheet) } }
    fun align(a: Editor.Align) { val sel = free(); edit("Align") { ed.align(it, sel, a, sheet) } }
    fun selectAll() { selection = draw.inside(project, sheet, Box(-1e6, -1e6, 1e6, 1e6)) }
    fun copy() { if (selection.isNotEmpty()) { clip = ed.copy(project, taken()); message = "Copied" } }
    /** On the bench only parts are picked, so the wires of the drawing are added here. */
    fun taken() = if (face == Face.BOARD) ed.whole(project, selectedParts.mapTo(HashSet()) { it.id }, mates = false) else selection
    fun cut() { copy(); delete() }
    val canPaste get() = clip != null
    fun paste(at: Pt?) { val c = clip ?: return; if (c.schematic == SchematicLayout()) { message = "These parts are only on the breadboard, so there is nothing to paste here"; return }; val b = draw.extents(c, c.schematic.symbols.firstOrNull()?.sheet ?: c.schematic.wires.firstOrNull()?.sheet ?: c.schematic.labels.firstOrNull()?.sheet ?: Sheet.ROOT)
        val by = if (at != null && b != null) Pt(at.x - b.cx.toInt(), at.y - b.cy.toInt()) else Pt(4, 4); var sel: Set<Item> = emptySet(); edit("Paste") { p -> ed.paste(p, c, by, sheet).also { sel = it.second }.first }; selection = sel; tool = Tool.Select }
    fun duplicate() { if (selection.isEmpty()) return; val c = ed.copy(project, selection); var sel: Set<Item> = emptySet(); edit("Duplicate") { p -> ed.paste(p, c, Pt(4, 4), sheet).also { sel = it.second }.first }; selection = sel }

    fun value(id: PartId, key: String, v: String) = edit("Change value", "v:${id.v}:$key") { ed.setValue(it, id, key, v) }
    /** Turns a knob. True when that changed the value. One drag is one undo step. */
    fun turn(id: PartId, dial: Dial, to: Double, gesture: Any = "slide"): Boolean { val v = dial.text(to); if (project.circuit.parts[id]?.values?.get(dial.key) == v) return false
        // Which way it goes, for the picture. Small steps back, as a finger makes them, count as well.
        fun now(p: Project) = p.circuit.parts[id]?.let { q -> dial.turn(q.values[dial.key] ?: lib.of(p.circuit, q)?.fields?.firstOrNull { it.key == dial.key }?.default ?: "") } ?: 0.0
        val way = (dial.turn(v) ?: 0.0).compareTo(now(project)); if (way != 0) turned = Turned(id, way, System.nanoTime() - (turned?.takeIf { it.part == id && it.way == way }?.let { (System.nanoTime() - it.at) % 1_363_636_363L } ?: 0L), dial.key)
        edit("Turn", "turn:${id.v}:$gesture") { ed.setValue(it, id, dial.key, v) }; follow(); return true }
    /** Sets the front panel of a supply. True when that changed it. */
    fun signal(id: PartId, s: Signal, gesture: Any): Boolean { val p = project.circuit.parts[id] ?: return false; if (s.text() == (p.values["value"] ?: "5")) return false; edit("Set ${p.refDes}", "signal:${id.v}:$gesture") { ed.setValue(it, id, "value", s.text()) }; return true }
    /** What was turned or flipped last. */ var turned by mutableStateOf<Turned?>(null)
    fun lever(id: PartId) = project.circuit.parts[id]?.let { leverOf(lib.of(project.circuit, it), it) }
    fun levers(id: PartId) = project.circuit.parts[id]?.let { leversOf(lib.of(project.circuit, it), it) }.orEmpty()
    fun flip(id: PartId, l: Lever, /** Which key was tapped. */ k: Int = -1) { turned = Turned(id, 0, System.nanoTime(), l.key); edit("Switch") { val q = it.circuit.parts.getValue(id); ed.setValue(it, id, l.key, if (k < 0) l.next(q) else l.tap(q, k)) }; follow() }

    fun part(id: PartId, label: String, group: Any? = null, f: (Part) -> Part) = edit(label, group) { ed.setPart(it, id, f) }
    /** Screws a heatsink on a part or takes it off. On the breadboard the part moves to where the bigger body has room. */
    fun heatsink(id: PartId, x: bench.board.Sink?) { val was = project.breadboard.parts.any { it.part == id }; edit(if (x == null) "Take the heatsink off" else "Put a heatsink on") { p -> val part = p.circuit.parts.getValue(id); val q = p.copy(circuit = p.circuit.copy(parts = p.circuit.parts + (id to part.copy(values = if (x == null) part.values - bench.board.Sink.KEY else part.values + (bench.board.Sink.KEY to x.name))))); if (was) bench.board.BoardEditor(lib).repack(q, id, lib.of(q.circuit, part)!!.physical(part).id) else q }
        if (was && project.breadboard.parts.none { it.part == id }) message = "There is no room for the heatsink here on the breadboard, so put ${project.circuit.parts[id]?.refDes} back in" }
    /** Puts another part with the same pins in the place of one, in all views. */
    fun replace(id: PartId, to: PartDefinition) { val was = project.breadboard.parts.any { it.part == id }; edit("Use ${to.name}") { p -> val q = Similar(s.library).swap(p, id, to); if (was && to.packages.isNotEmpty()) bench.board.BoardEditor(lib).repack(q, id, q.circuit.parts.getValue(id).let { x -> x.pkg ?: to.packages[0].id }) else q }; learn = null
        message = "${project.circuit.parts[id]?.refDes} is now ${to.name}" + if (was && project.breadboard.parts.none { it.part == id }) ". It does not fit in its old place on the breadboard, so put it back in" else "" }
    fun rename(id: PartId, ref: String): String? { val r = ref.trim(); if (!Regex("[A-Za-z][A-Za-z0-9_]*").matches(r)) return "Use a letter followed by letters or digits"
        if (project.circuit.parts.values.any { it.id != id && it.refDes.equals(r, true) }) return "$r is already used"; part(id, "Rename") { it.copy(refDes = r) }; return null }

    /** The nearest pin, wire end or grid point, so a wire lands exactly where it was aimed. */
    fun snap(x: Double, y: Double, reach: Double): Pt { fun far(q: Pt) = Math.hypot(q.x - x, q.y - y)
        val near = (pinPositions(project.circuit, project.schematic, s.library, sheet).map { it.second } + project.schematic.wires.filter { it.sheet == sheet }.flatMap { listOf(it.a, it.b) }).minByOrNull(::far)
        // A wire that is let go on a part means its nearest pin.
        val on = if (tool == Tool.Wire || path.isNotEmpty()) project.schematic.symbols.firstOrNull { it.sheet == sheet && (x to y) in draw.body(project, it) } else null
        return near?.takeIf { far(it) <= reach } ?: on?.let { y0 -> draw.unit(project, y0)?.pins?.map { y0.place.apply(Pt(it.x, it.y)) }?.minByOrNull(::far) } ?: Pt(Math.round(x).toInt(), Math.round(y).toInt()) }
    /** True where a wire has something to connect to, which ends the wire. */
    fun connects(p: Pt) = pinPositions(project.circuit, project.schematic, s.library, sheet).any { it.second == p } || project.schematic.wires.any { it.sheet == sheet && it.contains(p) } || project.schematic.labels.any { it.sheet == sheet && it.at == p }
    /** Leaves a pin in the direction it points; otherwise goes along the longer side first. */
    fun route(a: Pt, b: Pt): List<Pt> { val pin = project.schematic.symbols.filter { it.sheet == sheet }.firstNotNullOfOrNull { y -> draw.unit(project, y)?.pins?.firstOrNull { y.place.apply(Pt(it.x, it.y)) == a }?.let { y.place.at } }
        val out = pin?.let { Math.abs(a.x - it.x) > Math.abs(a.y - it.y) } ?: (Math.abs(b.x - a.x) >= Math.abs(b.y - a.y)); return ed.route(a, b, out) }
    /** The wire as it will be drawn from [pts] to [to]. */
    fun preview(pts: List<Pt>, to: Pt): List<Pt> = (pts + route(pts.last(), to).drop(1)).let { if (tool == Tool.Bus) it else ed.around(project, it, sheet) }
    fun drop(by: Pt) { val sel = loose; edit("Move") { ed.drop(it, sel, by, sheet) } }
    fun finishWire(pts: List<Pt>) { path = emptyList(); val bus = tool == Tool.Bus; val was = project; if (pts.distinct().size > 1) edit(if (bus) "Draw bus" else "Draw wire") { if (bus) ed.bus(it, pts, sheet) else ed.wire(it, pts, sheet) }
        if (!bus && pts.distinct().size > 1 && project === was) message = "That wire would lie on top of a part or another wire, so it was left out. To join both ends of a part, draw the wire around it." }

    // ---- Saving ----

    private var pending: Job? = null; var saved by mutableStateOf(true); private set
    /** Once a second while there is something to save, also when the edits never pause. */ private fun autosave() { saved = false; if (pending?.isActive != true) pending = scope.launch { while (!saved) { delay(1000); if (!save()) break } } }
    private suspend fun save(): Boolean { val p = project; return try { s.save(p); if (p === project) saved = true; true } catch (e: java.io.IOException) { message = failed(e); false } }
    private fun failed(e: java.io.IOException) = if (e is BadProjectException) "Not saved. ${e.message}." else "Saving failed: ${e.message}. Free some storage, then make any change to try again."
    /** Called when the app leaves the screen: does not wait for the second to pass. */
    fun saveNow() { code.keep(); pending?.cancel(); if (!saved) { val p = project; s.scope.launch { val bad = try { s.save(p); null } catch (e: java.io.IOException) { e }; withContext(Dispatchers.Main) { if (bad != null) message = failed(bad) else if (p === project) saved = true } } } }
    fun close() { stop(); saveNow(); scope.cancel() }

    // ---- Simulating ----

    var running by mutableStateOf<String?>(null); private set
    var progress by mutableStateOf<Float?>(null); private set
    val done = mutableStateListOf<Done>(); val latest get() = done.lastOrNull()
    var problems by mutableStateOf<List<Problem>>(emptyList())
    /** Steady voltages and currents from the last operating point, drawn on the schematic. */
    var readings by mutableStateOf<Done?>(null)
    /** The panel of results or instruments; each view remembers whether its own is open. */
    var showResults: Boolean get() = face in open; set(v) { open = if (v) open + face else open - face; if (v) code.open = false }
    private var open by mutableStateOf(emptySet<Face>())
    val wave = WaveState()
    var command by mutableStateOf(start.analyses.firstOrNull()?.command ?: ".tran 10m")
    var spread by mutableStateOf<Spread?>(null)
    private var job: Job? = null; private var stopped = false; private var count = 0

    fun setAnalysis(c: String) { command = c; edit("Change analysis", "analysis") { p -> p.copy(analyses = (listOf(Analysis(c)) + p.analyses.filter { it.command.substringBefore(' ') != c.substringBefore(' ') })) } }

    fun run() {
        if (running != null) return
        findings.firstOrNull { it.error }?.let { f -> problems = findings.filter { it.error }.map { Problem(it.what, null, it.fix) }; showResults = true; if (f.at != null) show(f); return }
        val p = project; val c = command; val sp = spread; stopped = false; running = "Waiting"; problems = emptyList(); showResults = true
        var live = true // A quick run is over before its progress message arrives; that message must not switch "running" on again.
        job = scope.launch {
            val watch = launch { while (true) { delay(250); progress = withContext(Dispatchers.IO) { s.client?.progress() }?.let { it / 1000f } } }
            try {
                val t0 = System.nanoTime()
                val r = s.queue.withLock { withContext(Dispatchers.IO) { s.simulator.simulate(p.drawn(), c, sp) { i, n -> scope.launch { if (live) running = if (n > 1) "Run $i of $n" else "Simulating" }; !stopped } } }
                val d = Done(++count, c, p.withNets(s.library), r, (System.nanoTime() - t0) / 1e9)
                if (stopped && !r.ok) { message = "Stopped"; return@launch }
                problems = r.problems
                if (r.ok) { done += d; while (done.size > 6) done.removeAt(0); if (r.runs[0].plots.any { it.kind == "op" }) { readings = d; showResults = false; message = "Voltages and currents are shown on the schematic" } else { if (tool == Tool.Select) tool = Tool.Probe; val named = suggestions(d); wave.accept(d, named.ifEmpty { busiest(d) }, named.isEmpty()) } }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { problems = listOf(Problem("The simulation could not be started", null, e.message ?: e.toString())) }
            finally { live = false; watch.cancel(); running = null; progress = null }
        }
    }
    /** True while results are being brought up to date after a knob or switch moved. */
    var following by mutableStateOf(false); private set
    private var follower: Job? = null
    /**
     * Runs the same analysis again after a knob or switch moved and replaces the result in place, so turning a knob is seen at once.
     * Positions passed over while the engine is busy are skipped. Slow analyses wait for the Run button.
     */
    private fun follow() {
        val first = latest ?: return; if (follower?.isActive == true || running != null || first.seconds > QUICK || first.command != command || spread != null) return
        follower = scope.launch { following = true
            try { while (running == null) { val p = project; val old = latest ?: break; if (!old.stale(p) || findings.any { it.error }) break
                val t0 = System.nanoTime(); val limit = launch { delay(10_000); withContext(Dispatchers.IO) { s.client?.stop() }; message = "This position takes long to work out. Press Run to wait for it." }
                val r = try { s.queue.withLock { withContext(Dispatchers.IO) { s.simulator.simulate(p.drawn(), old.command) } } } finally { limit.cancel() }
                if (running != null) break // Run was pressed meanwhile; its result is the one to keep
                problems = r.problems; if (!r.ok) break
                val d = Done(old.id, old.command, p.withNets(s.library), r, (System.nanoTime() - t0) / 1e9); done[done.lastIndex] = d; if (readings === old) readings = d; if (d.seconds > QUICK) break
            } } finally { following = false } }
    }
    fun stop() { if (running == null) return; stopped = true; s.scope.launch(Dispatchers.IO) { s.client?.stop() } }

    /** With no name to go by, the points where most parts meet: an empty graph helps nobody. */
    private fun busiest(d: Done) = d.project.circuit.nets.values.filter { it.sheet == Sheet.ROOT && it.name != GROUND && it.pins.size > 1 }.sortedByDescending { it.pins.size }.take(3).map { "V(${it.name})" }.sorted()
    /** Traces worth showing first: what the example suggests, else the named nets. */
    private fun suggestions(d: Done): List<String> { val ex = Examples.all.firstOrNull { it.title == d.project.name }?.traces; val plot = d.result.runs[0].plots.firstOrNull { it.sweep != null } ?: return emptyList(); val sig = Signals(d.project, s.library, plot)
        val names = ex ?: d.project.schematic.labels.filter { it.sheet == Sheet.ROOT && it.kind == LabelKind.NET }.map { "V(${it.name})" }.distinct().take(4)
        return names.filter { runCatching { Trace.eval(it, sig) }.isSuccess } }

    fun probe(item: Item?, at: Pt, power: Boolean = false) {
        val d = latest ?: run { message = "Run a simulation first, then tap a wire or a part"; return }
        val text = when (item) {
            is Item.Sym -> project.circuit.parts[item.part]?.refDes?.let { if (power) "P($it)" else "I($it)" }
            is Item.W, is Item.L -> draw.netAt(project, sheet, (item as? Item.W)?.let { w -> project.schematic.wires.firstOrNull { it.id == w.id }?.a } ?: at)?.name?.let { if (it == GROUND) { message = "That is ground, 0 V by definition"; return }; "V($it)" }
            else -> null } ?: return
        if (sheet != Sheet.ROOT) { message = "Signals inside a sub-sheet cannot be probed yet. Bring the net out through a port."; return }
        addTrace(text, d) }
    fun addTrace(text: String, d: Done? = latest) { if (d == null) return; val plot = d.result.runs[0].plots.firstOrNull { it.sweep != null } ?: return
        try { Trace.eval(text, Signals(d.project, s.library, plot)); wave.toggle(text, d); showResults = true } catch (e: ExprException) { message = e.message + if (d.project.circuit != project.circuit) ". The circuit changed since the last run; run it again." else "" } }

    /** Jumps to a finding or a blamed part. */
    fun show(f: Finding) { if (f.sheet != sheet) open(f.sheet); selection = f.items; tool = Tool.Select; look(f.items, f.at) }
    fun showPart(ref: String) { val part = project.circuit.parts.values.firstOrNull { it.refDes.equals(ref, true) } ?: return; if (part.sheet != sheet) open(part.sheet); selection = project.schematic.symbols.filter { it.part == part.id }.map { Item.Sym(it.part, it.unit) }.toSet(); look(selection, null) }
    private fun look(items: Set<Item>, at: Pt?) { val b = project.schematic.symbols.filter { Item.Sym(it.part, it.unit) in items }.map { draw.box(project, it) }.reduceOrNull(Box::plus) ?: at?.let { Box(it.x - 1.0, it.y - 1.0, it.x + 1.0, it.y + 1.0) }; lookAt = b?.grow(8.0) }

    companion object { private const val QUICK = 3.0 // seconds
        /** Kept for the whole app, so parts can be copied from one project to another. */ private var clip: Project? = null }
}
