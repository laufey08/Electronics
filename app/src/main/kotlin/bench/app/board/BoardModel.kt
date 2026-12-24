package bench.app.board

import androidx.compose.runtime.*
import bench.app.editor.*
import bench.board.*
import bench.model.*
import bench.schematic.Item
import bench.schematic.SavedPart
import kotlinx.coroutines.*
import kotlin.math.*

sealed interface BoardTool { data object Hand : BoardTool; data object Wire : BoardTool; data class Place(val def: PartDefId, val part: PartId? = null, val saved: SavedPart? = null, val rot: Int = 0) : BoardTool; data class Shift(val board: String) : BoardTool }

/** Something in the hand: it replaces what is on the bench until it is let go. [why] says what stops it from going there. */
class Held(val hide: Set<Thing>, val ghosts: List<Drawn>, val at: V3, val why: String? = null, val warn: String? = null, val label: String, val then: (Project) -> Project)

/** What the breadboard view knows beyond the project. The project, the selected parts and undo belong to [m]. */
@Stable class BoardModel(val m: EditorModel) {
    val ed = BoardEditor(m.lib)
    var orbit by mutableStateOf(Orbit()); var tool by mutableStateOf<BoardTool>(BoardTool.Hand); private set
    var colour by mutableIntStateOf(3)
    /** The selected wire. */ var wire by mutableStateOf<String?>(null)
    /** The hole last tapped, to show what it is joined to. */ var hole by mutableStateOf<Hole?>(null)
    /** Where a wire being laid tap by tap starts. */ var from by mutableStateOf<Hole?>(null)
    var held by mutableStateOf<Held?>(null)
    /** The next step of a guided build, shown as a ghost until it is done, by the button or by hand. */
    var guiding by mutableStateOf(false); var step by mutableStateOf<Step?>(null); var building by mutableStateOf(false); private set
    private val builder = Builder(m.lib)
    var fitRequest by mutableIntStateOf(0); var view by mutableStateOf<Triple<String, Float, Float>?>(null)
    val project get() = m.project
    val placer by derivedStateOf { Placer(project, m.lib) }; val picker by derivedStateOf { Picker(project, m.lib) }
    private val scene by derivedStateOf { Scene(project, m.lib) }; private val still by derivedStateOf { scene.all() }
    /** The corners of everything on the bench. */ val extent get() = scene.extent()
    /** The simulation of what is plugged in. */ val live = LiveBench(m)
    /** Pins on the same metal as the tapped hole or wire. */ val joinedRefs by derivedStateOf { val on = joined; project.breadboard.parts.flatMap { b -> val p = project.circuit.parts[b.part] ?: return@flatMap emptyList(); val map = m.lib.of(project.circuit, p)?.physical(p)?.pads ?: return@flatMap emptyList(); b.leads.filter { it.value in on }.mapNotNull { map[it.key] }.distinct().map { PinRef(p.id, it) } } }
    fun path(j: Jumper) = scene.path(j)
    val jumper get() = project.breadboard.jumpers.firstOrNull { it.id == wire }
    /** Selected parts that are on the bench. */
    val parts by derivedStateOf { val s = m.selectedParts.mapTo(HashSet()) { it.id }; project.breadboard.parts.filter { it.part in s } }
    /** Nothing is selected or in use, so the bar above the tools is empty. */
    val quiet get() = !guiding && tool == BoardTool.Hand && parts.isEmpty() && wire == null && hole == null
    /** Parts of the schematic that still have to be placed. */
    val waiting by derivedStateOf { project.waiting() }
    /** Every hole that is one piece of metal with the selected hole or wire. */
    val joined by derivedStateOf { val h = hole ?: jumper?.a; if (h == null) emptySet() else project.touching(h, m.lib) }
    /** The pins on that metal, as people say them. */
    val joinedPins by derivedStateOf { joinedRefs.map { "${project.circuit.parts.getValue(it.part).refDes} ${it.terminal.v}" }.sorted() }

    suspend fun guide() { if (!guiding) { step = null; return }; val p = project; val n = withContext(Dispatchers.Default) { builder.next(p) }; if (p !== project) return; step = n; if (n == null) { guiding = false; m.message = done(p) } }
    fun doStep() { val s = step ?: return; step = null; m.edit("Build a step") { s.project }; if (s.thing is Thing.OfBoard) fitRequest++ }
    suspend fun buildAll() { val p = project; building = true; try { val q = withContext(Dispatchers.Default) { builder.all(p) }; if (p === project) { if (q === p) m.message = done(p) else { m.edit("Build the circuit") { q }; fitRequest++ } } } finally { building = false; guiding = false } }
    private fun done(p: Project): String { if (p.schematic.symbols.isEmpty()) return "Draw a circuit in the schematic first, then it can be built here"; if (p.waiting().isNotEmpty()) return "The rest does not fit. Add a breadboard, or make room"
        val wrong = compareNetlists(p.circuit.intent(), p.breadboard.physicalNets(p.circuit, m.lib), p.breadboard.parts.mapTo(HashSet()) { it.part }).mapNotNull { p.circuit.parts[it.pin.part]?.refDes }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        return if (wrong == null) "Everything is built" else "Every part is in, but the wiring around $wrong differs from the schematic" }

    fun choose(t: BoardTool) { tool = t; from = null; held = null; if (t != BoardTool.Hand) clear() }
    fun clear() { wire = null; hole = null; m.selection = emptySet() }
    fun select(t: Thing?) { clear(); when (t) { is Thing.OfPart -> m.selection = items(t.id); is Thing.OfWire -> wire = t.id; else -> {} } }
    private fun items(id: PartId): Set<Item> = project.schematic.symbols.filter { it.part == id }.mapTo(LinkedHashSet<Item>()) { Item.Sym(it.part, it.unit) }.ifEmpty { setOf(Item.Sym(id, 0)) }

    /** Everything on the bench right now. [accent] and [danger] are colours without strength. */
    fun shown(table: Int, accent: Int, danger: Int): List<Shown> { val h = held; val sel = parts.mapTo(HashSet<Thing>()) { Thing.OfPart(it.part) }; wire?.let { sel += Thing.OfWire(it) }; (tool as? BoardTool.Shift)?.let { sel += Thing.OfBoard(it.board) }
        return listOf(Shown("table", bench.board.table(table))) + still.filter { h == null || it.thing !in h.hide }.flatMap { s -> val d = (s.thing as? Thing.OfPart)?.id?.let { id -> live.looks[id]?.let { l -> project.breadboard.parts.firstOrNull { it.part == id }?.let { scene.part(it, l) } } } ?: s; val t = if (d.thing !in sel) 0 else if (d.thing is Thing.OfBoard) SOFT or accent else STRONG or accent; d.pieces.mapIndexed { i, p -> Shown(d.thing to i, p, t) } } +
            step?.takeIf { h == null }?.let { s -> Scene(s.project, m.lib).all().filter { it.thing == s.thing }.flatMap { d -> d.pieces.mapIndexed { i, p -> Shown("step$i", p, STRONG or accent) } } }.orEmpty() +
            h?.ghosts.orEmpty().flatMap { d -> d.pieces.mapIndexed { i, p -> Shown(Triple("held", d.thing, i), p, if (h!!.why != null) STRONG or danger else SOFT or accent) } } }

    // ---- What a hand can carry. Places are in holes. ----

    fun carry(id: PartId, x: Float, z: Float, turn: Int = 0): Held? { val b = project.breadboard.parts.firstOrNull { it.part == id } ?: return null; val part = project.circuit.parts[id] ?: return null; val at = placer.where(b)
        val s = placer.find(part, x, z, at.rot + turn, keep = at.leads?.turned(turn)) ?: return null; return hold(project, s, "Move ${part.refDes}", x, z) }
    fun fresh(t: BoardTool.Place, x: Float, z: Float): Held? { val (q, id) = if (t.part != null) project to t.part else ed.newPart(project, t.def).let { (q, id) -> (t.saved?.fill(q, id) ?: q) to id }; val part = q.circuit.parts[id] ?: return null
        return hold(q, Placer(q, m.lib).find(part, x, z, t.rot) ?: return null, "Place ${part.refDes}", x, z) }
    private fun hold(q: Project, s: Spot, label: String, x: Float, z: Float): Held { val pl = Placer(q, m.lib); val g = listOfNotNull(Scene(q, m.lib).part(s.part, at = pl)); val y = if (pl.shape(q.circuit.parts.getValue(s.part.part))?.legs is Free) 0f else TOP
        return Held(setOf(Thing.OfPart(s.part.part)), g, V3(x * PITCH, y, z * PITCH), s.why, s.warn, label) { p -> ed.place(p.copy(circuit = q.circuit, models = q.models), s) } }
    fun bend(id: PartId, pad: String, to: Hole?, p: V3): Held? { val b = project.breadboard.parts.firstOrNull { it.part == id } ?: return null; if (to == null) return null; val s = placer.bend(b, pad, to); return hold(project, s, "Bend a lead", p.x / PITCH, p.z / PITCH).let { Held(it.hide, it.ghosts, p, it.why, it.warn, it.label, it.then) } }
    /** A wire between a hole and a finger. */
    fun lay(a: Hole, to: Hole?, finger: V3, moving: Jumper? = null, first: Boolean = false): Held { val p = placer.end(a) ?: finger; val q = to?.let(placer::end) ?: finger; val c = moving?.color ?: colour; val id = moving?.id ?: "new"
        val why = if (to == null) "A wire needs a free hole at both ends" else if (to == a) "Both ends are in the same hole" else null; val ghost = Drawn(Thing.OfWire(id), listOf(wire(if (first) hang(q, p, id) else hang(p, q, id), c)))
        return Held(setOf(Thing.OfWire(id)), listOf(ghost), q, why, null, if (moving == null) "Lay a wire" else "Move a wire") { pr -> if (moving == null) ed.wire(pr, a, to!!, c) ?: pr else ed.moveEnd(pr, id, first, to!!) } }
    fun shift(id: String, dx: Int, dz: Int): Held? { val b = project.breadboard.boards.firstOrNull { it.id == id } ?: return null; val q = ed.moveBoard(project, id, b.x + dx, b.y + dz); val n = q?.breadboard?.boards?.first { it.id == id } ?: b.copy(x = b.x + dx, y = b.y + dz)
        return Held(setOf(Thing.OfBoard(id)), listOf(Drawn(Thing.OfBoard(id), listOf(boardPiece(n)))), V3(n.x * PITCH, TOP, n.y * PITCH), if (q == null) "Something is in the way" else null, null, "Move the board") { pr -> ed.moveBoard(pr, id, b.x + dx, b.y + dz) ?: pr } }

    /** Lets go. True when it stayed where it was put. */
    fun drop(): Boolean { val h = held ?: return false; held = null; if (h.why != null) { m.message = h.why; return false }; m.edit(h.label, f = h.then); m.message = h.warn ?: m.message; return true }

    // ---- Buttons ----

    fun rotate() { (tool as? BoardTool.Place)?.let { tool = it.copy(rot = (it.rot + 1) % 4); return }; val b = parts.singleOrNull() ?: return; val at = placer.where(b); held = carry(b.part, at.x, at.z, 1); drop() }
    fun lift() { val w = wire; if (w != null) { m.edit("Remove a wire") { ed.unwire(it, w) }; wire = null; return }; val p = parts.map { it.part }; if (p.isEmpty()) return; m.edit(if (p.size == 1) "Take ${project.circuit.parts[p[0]]?.refDes} off" else "Take ${p.size} parts off") { q -> p.fold(q, ed::lift) } }
    fun paint(c: Int) { colour = c; val w = wire ?: return; m.edit("Wire colour", "paint$w") { ed.paint(it, w, c) } }
    fun board(t: BoardType) { m.edit("Add a breadboard") { ed.addBoard(it, t) }; fitRequest++ }
    private companion object { const val SOFT = 0x38 shl 24; const val STRONG = 0x80 shl 24 }
}
