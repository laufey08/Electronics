package bench.app.board

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import bench.app.editor.*
import bench.board.*
import bench.model.*
import bench.schematic.Item
import bench.schematic.SavedPart
import kotlinx.coroutines.*
import kotlin.math.*

sealed interface BoardTool { data object Hand : BoardTool; data object Wire : BoardTool; data class Place(val def: PartDefId, val part: PartId? = null, val saved: SavedPart? = null, val rot: Int = 0) : BoardTool; data class Shift(val board: String) : BoardTool; data class Touch(val probe: String) : BoardTool
    /** A copy in the hand. */ data class Stamp(val clip: Project, val rot: Int = 0) : BoardTool
    /** The next tap says where a note goes. */ data object Write : BoardTool }

/** Something in the hand: it replaces what is on the bench until it is let go. [why] says what stops it from going there. */
class Held(val hide: Set<Thing>, val ghosts: List<Drawn>, val at: V3, val why: String? = null, val warn: String? = null, val label: String, /** Shown beside it, such as the pin a wire is about to reach. */ val tag: String? = null, val then: (Project) -> Project)

/** What the breadboard view knows beyond the project. The project, the selected parts and undo belong to [m]. */
@Stable class BoardModel(val m: EditorModel) : Leads {
    val ed = BoardEditor(m.lib)
    var orbit by mutableStateOf(Orbit()); var tool by mutableStateOf<BoardTool>(BoardTool.Hand); private set
    var colour by mutableIntStateOf(3)
    /** The selected wire. */ var wire by mutableStateOf<String?>(null)
    /** The hole last tapped, to show what it is joined to. */ /** The probe that was tapped. */ var probe by mutableStateOf<String?>(null); var hole by mutableStateOf<Hole?>(null)
    /** The selected note. */ var note by mutableStateOf<String?>(null)
    /** The frame that is being drawn around parts, on the screen. */ var frame by mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
    /** Where a wire being laid tap by tap starts. */ var from by mutableStateOf<Hole?>(null)
    var held by mutableStateOf<Held?>(null)
    /** The next step of a guided build, shown as a ghost until it is done, by the button or by hand. */
    var guiding by mutableStateOf(false); var step by mutableStateOf<Step?>(null); var building by mutableStateOf(false); private set
    private val builder = Builder(m.lib)
    var fitRequest by mutableIntStateOf(0); var view by mutableStateOf<Triple<String, Float, Float>?>(null)
    override val project get() = m.project
    val placer by derivedStateOf { Placer(project, m.lib) }; val picker by derivedStateOf { Picker(project, m.lib) }
    private val scene by derivedStateOf { Scene(project, m.lib) }; private val still by derivedStateOf { scene.all() }
    /** The corners of everything on the bench. */ val extent get() = scene.extent()
    /** The simulation of what is plugged in. */ override val live = LiveBench(m)
    /** Pins on the same metal as the tapped hole or wire. */ val joinedRefs by derivedStateOf { (hole ?: jumper?.a)?.let { project.pinsAt(it, m.lib) }.orEmpty() }
    fun path(j: Jumper) = scene.path(j)
    var room by mutableStateOf(bench.app.Studio())
    /** The knobs of a part, where they are on the bench. */
    fun handles(p: BbPart): List<Handle> { val part = project.circuit.parts[p.part]?.takeIf { it.model == null } ?: return emptyList(); val at = placer.pose(p); return m.lib.of(project.circuit, part)?.let { handlesOf(it, part) }.orEmpty().map { it.moved(at) } }
    /** Presses what is under the finger: one key or switch of several, or else the switch that the part is. False when there is nothing to press. */
    fun press(id: PartId, o: Offset): Boolean { val part = project.circuit.parts[id] ?: return false; val on = project.breadboard.parts.firstOrNull { it.part == id } ?: return false; val at = placer.pose(on); val def = m.lib.of(project.circuit, part) ?: return false
        val (key, k) = tapsOf(def, part).minByOrNull { t -> orbit.screen(at.point(t.at))?.let { hypot(it.x - o.x, it.y - o.y) } ?: 1e9f }?.let { it.key to it.choice } ?: ("state" to -1)
        m.flip(id, m.levers(id).firstOrNull { it.key == key } ?: return false, k); return true }
    val jumper get() = project.breadboard.jumpers.firstOrNull { it.id == wire }
    /** Selected parts that are on the bench. */
    val parts by derivedStateOf { val s = m.selectedParts.mapTo(HashSet()) { it.id }; project.breadboard.parts.filter { it.part in s } }
    /** Nothing is selected or in use, so the bar above the tools is empty. */
    val quiet get() = probe == null && note == null && !guiding && tool == BoardTool.Hand && parts.isEmpty() && wire == null && hole == null
    /** Parts of the schematic that still have to be placed. */
    val waiting by derivedStateOf { project.waiting() }
    /** Every hole that is one piece of metal with the selected hole or wire. */
    val joined by derivedStateOf { val h = hole ?: jumper?.a; if (h == null) emptySet() else project.touching(h, m.lib) }
    /** The pins on that metal, as people say them. */
    val joinedPins by derivedStateOf { joinedRefs.map { "${project.circuit.parts.getValue(it.part).refDes} ${it.terminal.v}" }.sorted() }

    suspend fun guide() { if (!guiding) { step = null; return }; val p = project; val n = withContext(Dispatchers.Default) { builder.next(p) }; if (p !== project) return; step = n; if (n == null) { m.message = done(p); guiding = false } }
    fun doStep() { val s = step ?: return; step = null; m.edit("Build a step") { s.project }; if (s.thing is Thing.OfBoard) fitRequest++ }
    suspend fun buildAll() { val p = project; building = true; try { val q = withContext(Dispatchers.Default) { builder.all(p) }; if (p === project) { if (q === p) m.message = done(p) else { m.edit("Build the circuit") { q }; fitRequest++ } } } finally { building = false; guiding = false } }
    private fun done(p: Project): String { if (p.schematic.symbols.isEmpty()) return "Draw a circuit in the schematic first, then it can be built here"; if (p.waiting().isNotEmpty()) return "The rest does not fit. Add a breadboard, or make room"
        val wrong = compareNetlists(p.circuit.intent(), p.breadboard.physicalNets(p.circuit, m.lib), p.breadboard.parts.mapTo(HashSet()) { it.part }).mapNotNull { p.circuit.parts[it.pin.part]?.refDes }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        return if (wrong == null) "Everything is built" else "Every part is in, but the wiring around $wrong differs from the schematic" }

    override val placing get() = (tool as? BoardTool.Touch)?.probe; override val ask get() = "Tap a hole"
    override fun where(id: String) = project.probe(id)?.let { project.said(it.at) }
    override fun pick(id: String?) = choose(if (id == null) BoardTool.Hand else BoardTool.Touch(id))
        override fun remove(id: String) = probe(id, null)
    /** Puts a probe into a hole, or takes it away. */
    fun probe(id: String, at: Hole?) = m.edit(if (at == null) "Take a probe away" else "Place a probe") { it.probe(id, at) }

    fun choose(t: BoardTool) { if (t is BoardTool.Place) try { made(t) } catch (e: IllegalArgumentException) { m.message = e.message; return }; tool = t; from = null; held = null; spot = null; if (t != BoardTool.Hand) clear(); if (t is BoardTool.Place && legs == null || t is BoardTool.Stamp) begin() }
    fun clear() { wire = null; hole = null; probe = null; note = null; m.selection = emptySet() }
    fun select(t: Thing?) { clear(); when (t) { is Thing.OfPart -> m.selection = mates(t.id); is Thing.OfNote -> note = t.id; is Thing.OfWire -> wire = t.id; is Thing.OfProbe -> probe = t.id; else -> {} } }
    /** A part with its group. Something that is already picked stays as it is. */
    private fun mates(id: PartId): Set<Item> = project.circuit.withMates(setOf(id)).flatMapTo(LinkedHashSet(), ::items)
    /** A tap: the whole group first, then just the one part, or one more of several. */
    fun tap(id: PartId, add: Boolean) { val one = items(id); val all = mates(id); val was = m.selection; if (add) { wire = null; hole = null; probe = null; note = null; m.selection = if (was.containsAll(one)) was - all else was + all } else { val same = was == all; clear(); m.selection = if (same) one else all } }
    /** Everything inside a frame on the screen. */
    fun gather(r: androidx.compose.ui.geometry.Rect): Int { val l = project.breadboard.parts.filter { p -> val c = picker.box(p.part); orbit.screen(c.fold(V3(0f, 0f, 0f)) { a, v -> a + v } * (1f / c.size.coerceAtLeast(1)))?.let { r.contains(androidx.compose.ui.geometry.Offset(it.x, it.y)) } == true }; m.selection = m.selection + l.flatMap { mates(it.part) }; return l.size }
    fun selectAll() { clear(); m.selection = project.breadboard.parts.flatMapTo(LinkedHashSet()) { items(it.part) } }
    private fun items(id: PartId): Set<Item> = project.schematic.symbols.filter { it.part == id }.mapTo(LinkedHashSet<Item>()) { Item.Sym(it.part, it.unit) }.ifEmpty { setOf(Item.Sym(id, 0)) }

    /** Everything on the bench right now. [accent] and [danger] are colours without strength. */
    fun shown(table: Int, accent: Int, danger: Int): List<Shown> { val h = held; val sel = parts.mapTo(HashSet<Thing>()) { Thing.OfPart(it.part) }; wire?.let { sel += Thing.OfWire(it) }; probe?.let { sel += Thing.OfProbe(it) }; (tool as? BoardTool.Shift)?.let { sel += Thing.OfBoard(it.board) }
        return listOf(Shown("table", bench.board.table(table))) + (if (h == null) plates(project, picker).mapIndexed { i, p -> Shown("mark$i", p, 0) } else emptyList()) + still.filter { h == null || it.thing !in h.hide }.flatMap { s -> val d = (s.thing as? Thing.OfPart)?.id?.let { id -> if (id !in live.looks && id !in live.screens) null else project.breadboard.parts.firstOrNull { it.part == id }?.let { scene.part(it, live.looks[id].orEmpty(), screen = live.screens[id]) } } ?: s; val t = if (d.thing !in sel) 0 else if (d.thing is Thing.OfBoard) SOFT or accent else STRONG or accent; d.pieces.mapIndexed { i, p -> Shown(d.thing to i, p, t) } } +
            step?.takeIf { h == null }?.let { s -> Scene(s.project, m.lib).all().filter { it.thing == s.thing }.flatMap { d -> d.pieces.mapIndexed { i, p -> Shown("step$i", p, STRONG or accent) } } }.orEmpty() +
            h?.ghosts.orEmpty().flatMap { d -> d.pieces.mapIndexed { i, p -> Shown(Triple("held", d.thing, i), p, if (h!!.why != null) STRONG or danger else SOFT or accent) } } }

    // ---- What a hand can carry. Places are in holes. ----

    fun carry(id: PartId, x: Float, z: Float, turn: Int = 0): Held? { val b = project.breadboard.parts.firstOrNull { it.part == id } ?: return null; if (b.locked) { refuse(b); return null }; val part = project.circuit.parts[id] ?: return null; val at = placer.where(b)
        val s = placer.find(part, x, z, at.rot + turn, keep = at.leads?.turned(turn)) ?: return null; return hold(project, s, "Move ${part.refDes}", x, z) }
    private val mover by derivedStateOf { Mover.move(project, m.lib, parts.mapTo(LinkedHashSet()) { it.part }) }
    /** Several parts, moved by so many holes and turned together, with their wires. */
    fun carryAll(dx: Float, dz: Float, turn: Int = 0): Held? { parts.firstOrNull { it.locked }?.let { refuse(it); return null }; val v = mover ?: return null; val x = v.middle.x + dx; val z = v.middle.z + dz; val b = v.at(x, z, turn, if (dx == 0f && dz == 0f && turn != 0) 6 else 3); return hold(v.with(b), b, "Move ${m.group?.name ?: "${parts.size} parts"}", x, z) { p -> ed.moveAll(p, b) } }
    private fun hold(q: Project, b: Batch, label: String, x: Float, z: Float, then: (Project) -> Project): Held { val sc = Scene(q, m.lib); val hide = b.parts.mapTo(HashSet<Thing>()) { Thing.OfPart(it.part) } + b.jumpers.map { Thing.OfWire(it.id) }; val pl = Placer(q, m.lib)
        return Held(hide, b.parts.mapNotNull { sc.part(it, at = pl) } + b.jumpers.mapNotNull { j -> sc.path(j)?.let { Drawn(Thing.OfWire(j.id), listOf(wire(it, j.color))) } }, V3(x * PITCH, TOP, z * PITCH), b.why, b.warn, label, then = then) }
    /** The copies in the hand, with their new names. */
    private val stamp by derivedStateOf { (tool as? BoardTool.Stamp)?.clip?.let { c -> val (q, names) = m.ed.adopt(project, c, c.breadboard.parts.mapTo(HashSet()) { it.part }, Sheet.ROOT); Mover.copy(q, c, m.lib, names)?.let { Triple(it, names, c) } } }
    private fun stamped(t: BoardTool.Stamp, x: Float, z: Float, search: Int = 3): Held? { val (v, names, c) = stamp ?: return null; val b = v.at(x, z, t.rot, search); val q = v.with(b); return hold(q, b, "Paste", x, z) { m.ed.regroup(q, c, names) } }
    /** How far the thing in the hand reaches, in millimetres. */
    val reach get() = shape?.size?.let { max(it.x, max(it.y, it.z)) * 0.6f } ?: ((stamp?.first?.reach ?: 1f) + 1.5f) * PITCH
    fun paste(c: Project? = m.clipboard) { if (c == null) return; if (c.breadboard.parts.isEmpty()) { m.message = "These parts are not on the breadboard, so there is nothing to paste here"; return }; choose(BoardTool.Stamp(c)) }
    fun duplicate() { if (parts.isNotEmpty()) paste(m.ed.copy(project, m.taken())) }
    fun cut() { if (parts.isEmpty()) return; m.copy(); lift() }

    // ---- Notes ----

    fun where(n: BenchNote): V3 = foot(n, placer, project.breadboard).let { it + V3(0f, NOTE_HIGH, 0f) }
    /** Asks for the words of a note: for the selected part, or for the place that is tapped next. */
    fun write() { val p = parts.singleOrNull()?.part ?: m.group?.parts?.firstOrNull { id -> parts.any { it.part == id } }; if (p == null) choose(BoardTool.Write) else words(0, 0, p) }
    fun words(x: Int, z: Int, part: PartId? = null) { m.prompt = Prompt.Words("Text", if (part == null) "Stands on the bench where you tapped. Drag it to move it." else "Stays with ${project.circuit.parts[part]?.refDes}.", "", 4) { t -> if (t.isNotBlank()) { var id: String? = null; m.edit("Place text") { p -> ed.note(p, t.trim(), x, z, part).also { id = it.second }.first }; choose(BoardTool.Hand); clear(); note = id } } }
    fun rewrite(id: String) { val n = project.breadboard.notes.firstOrNull { it.id == id } ?: return; m.prompt = Prompt.Words("Text", "", n.text, 4) { t -> m.edit("Edit text") { p -> ed.note(p, id) { if (t.isBlank()) null else it.copy(text = t.trim()) } } } }
    fun shiftNote(id: String, x: Int, z: Int, gesture: Any) = m.edit("Move text", "note$gesture") { p -> ed.note(p, id) { it.copy(x = x, y = z) } }
    fun paintNote(id: String, c: Int) = m.edit("Text colour") { p -> ed.note(p, id) { it.copy(color = c) } }
    fun unwrite(id: String) { m.edit("Delete text") { p -> ed.note(p, id) { null } }; note = null }

    /** The project with the part that is about to be placed. */
    private fun made(t: BoardTool.Place): Pair<Project, Part>? { val (q, id) = if (t.part != null) project to t.part else ed.newPart(project, t.def).let { (q, id) -> (t.saved?.fill(q, id) ?: q) to id }; return q.circuit.parts[id]?.let { q to it } }
    /** The body of the part that is being placed, and its two legs when they bend: such a part is placed by its two holes. */
    val shape by derivedStateOf { (tool as? BoardTool.Place)?.let(::made)?.let { (q, part) -> Placer(q, m.lib).shape(part) } }
    val legs get() = shape?.legs as? Bent
    /** What people call the first and the second leg. */
    fun leg(i: Int): String { val part = (tool as? BoardTool.Place)?.let(::made)?.second ?: return "leg"; val n = m.lib.of(project.circuit, part)?.physical(part)?.pads?.values?.toList()?.getOrNull(i)?.v; return when (n) { null, "1", "2" -> if (i == 0) "first leg" else "other leg"; "A" -> "anode (A)"; "K" -> "cathode (K)"; "+" -> "plus leg"; "-" -> "minus leg"; else -> "leg $n" } }
    /** Where the part in the hand is, in holes, until it is set in. */
    var spot by mutableStateOf<Pair<Float, Float>?>(null); private set
    fun put(x: Float, z: Float) { val t = tool; val h = when (t) { is BoardTool.Place -> fresh(t, x, z); is BoardTool.Stamp -> stamped(t, x, z); else -> return }; spot = x to z; held = h }
    /** The nearest free place to the middle of the view, so that the part is there to be moved. */
    private fun begin() { val t = tool; val fits: (Float, Float) -> Boolean = if (t is BoardTool.Stamp) { u, v -> stamped(t, u, v, 1)?.why == null } else { val (q, part) = made(t as BoardTool.Place) ?: return; val pl = Placer(q, m.lib); { u, v -> pl.find(part, u, v, t.rot)?.ok == true } }
        val x = orbit.at.x / PITCH; val z = orbit.at.z / PITCH
        for (r in 0..60 step 2) for (k in 0 until if (r == 0) 1 else 12) { val a = k * PI.toFloat() / 6; val u = x + r * sin(a); val v = z - r * cos(a); if (fits(u, v)) return put(u, v) }; put(x, z) }
    /** Plugs in what is in the hand, for good. */
    fun setIn(): Boolean { if (tool !is BoardTool.Place && tool !is BoardTool.Stamp) return false; val (x, z) = spot ?: return false
        // Worked out anew, because something may have been undone meanwhile.
        put(x, z); val h = held ?: return false; if (h.why != null) { m.message = h.why; return false }; if (!drop()) return false; choose(BoardTool.Hand); clear(); m.selection = h.hide.filterIsInstance<Thing.OfPart>().flatMapTo(LinkedHashSet()) { items(it.id) }; return true }
    /** A two-legged part between two holes. */
    fun stretch(a: Hole, to: Hole?, p: V3): Held? { val (q, part) = made(tool as? BoardTool.Place ?: return null) ?: return null; if (to == null) return held; val h = hold(q, Placer(q, m.lib).legs(part, a, to), "Place ${part.refDes}", p.x / PITCH, p.z / PITCH); return Held(h.hide, h.ghosts, placer.end(to) ?: p, h.why, h.warn, h.label, project.named(to, m.lib), h.then) }
    /** Plugs in the two legs. The next one like it can follow at once, unless it came from the schematic. */
    fun plugIn(): Boolean { val t = tool as? BoardTool.Place ?: return false; val h = held ?: return false; if (!drop()) return false; from = null; if (t.part != null) { choose(BoardTool.Hand); select(h.hide.first()) } else m.selection = items((h.hide.first() as Thing.OfPart).id); return true }
    fun fresh(t: BoardTool.Place, x: Float, z: Float): Held? { val (q, part) = made(t) ?: return null
        return hold(q, Placer(q, m.lib).find(part, x, z, t.rot) ?: return null, "Place ${part.refDes}", x, z) }
    private fun hold(q: Project, s: Spot, label: String, x: Float, z: Float): Held { val pl = Placer(q, m.lib); val g = listOfNotNull(Scene(q, m.lib).part(s.part, at = pl)); val y = if (pl.shape(q.circuit.parts.getValue(s.part.part))?.legs is Free) 0f else TOP
        return Held(setOf(Thing.OfPart(s.part.part)), g, V3(x * PITCH, y, z * PITCH), s.why, s.warn, label) { p -> ed.place(p.copy(circuit = q.circuit, models = q.models), s) } }
    fun bend(id: PartId, pad: String, to: Hole?, p: V3): Held? { val b = project.breadboard.parts.firstOrNull { it.part == id }?.takeIf { !it.locked } ?: return null; if (to == null) return null; val s = placer.bend(b, pad, to); return hold(project, s, "Bend a lead", p.x / PITCH, p.z / PITCH).let { Held(it.hide, it.ghosts, p, it.why, it.warn, it.label, project.named(to, m.lib), it.then) } }
    /** A wire between a hole and a finger. */
    fun lay(a: Hole, to: Hole?, finger: V3, moving: Jumper? = null, first: Boolean = false): Held { val p = placer.end(a) ?: finger; val q = to?.let(placer::end) ?: finger; val c = moving?.color ?: colour; val id = moving?.id ?: "new"
        val why = if (to == null) "There is no free hole here" else if (to == a) "Both ends are in the same hole" else null; val ghost = Drawn(Thing.OfWire(id), listOf(moving.let { m0 -> val j = m0 ?: Jumper(id, a, a, c); wire(if (first) scene.run(q, p, j) else scene.run(p, q, j), c) }))
        return Held(setOf(Thing.OfWire(id)), listOf(ghost), q, why, null, if (moving == null) "Lay a wire" else "Move a wire", to?.let { project.named(it, m.lib) }) { pr -> if (moving == null) ed.wire(pr, a, to!!, c) ?: pr else ed.moveEnd(pr, id, first, to!!) } }
    /** Which way a wire gives when it is pulled. */ var axis by mutableStateOf(Axis.FREE)
    /** Bends a wire where it was taken: to a hole's place seen from above, and to a height over the board. */
    fun bend(j: Jumper, h: Hold, p: V3): Held { val q = Bench(project.breadboard); val to = Pt((p.x / PITCH).roundToInt(), (p.z / PITCH).roundToInt()); val up = (p.y - TOP).roundToInt().coerceIn(1, 40)
        // Raising a wire leaves its course alone.
        val n = j.copy(bends = if (axis == Axis.HEIGHT) j.bends.ifEmpty { listOf(to) } else if (axis != Axis.FREE && !h.fresh) j.bends.toMutableList().also { it[h.at] = to } else pull(q.cell(j.a), q.cell(j.b), j.bends, h, to), height = up); val path = scene.path(n).orEmpty()
        return Held(setOf(Thing.OfWire(j.id)), if (path.isEmpty()) emptyList() else listOf(Drawn(Thing.OfWire(j.id), listOf(wire(path, j.color)))), p, null, null, "Bend a wire", if (axis == Axis.HEIGHT) "$up mm above the board" else null) { x -> ed.raise(ed.bend(x, j.id, n.bends), j.id, n.height) } }
    fun grip(j: Jumper, p: V3): Hold? = bench.board.grip(placer.end(j.a) ?: return null, placer.end(j.b) ?: return null, j.bends, p)
    /** Square corners, on one side and then on the other. */
    fun corner() { val j = jumper ?: return; val q = Bench(project.breadboard); val a = (q.cell(j.a) ?: placer.end(j.a)?.let { Cell((it.x / PITCH).roundToInt(), (it.z / PITCH).roundToInt()) }) ?: return; val b = (q.cell(j.b) ?: placer.end(j.b)?.let { Cell((it.x / PITCH).roundToInt(), (it.z / PITCH).roundToInt()) }) ?: return
        val flat = a.z == b.z; fun around(k: Int) = if (flat) listOf(Pt(a.x, a.z + k), Pt(b.x, b.z + k)) else listOf(Pt(a.x + k, a.z), Pt(b.x + k, b.z))
        // Ends in one row or column have no corner between them, so the wire goes around, on either side.
        val (one, two) = if (flat || a.x == b.x) around(3) to around(-3) else listOf(Pt(a.x, b.z)) to listOf(Pt(b.x, a.z)); m.edit("Bend a wire") { ed.bend(it, j.id, if (j.bends == one) two else one) } }
    fun straighten() { val j = jumper ?: return; m.edit("Straighten a wire") { ed.bend(it, j.id, emptyList()) } }
    fun raise(mm: Int, group: String) { val j = jumper ?: return; m.edit("Wire height", group) { ed.raise(it, j.id, mm) } }
    /** A probe in the hand. */
    fun carry(id: String, to: Hole?, p: V3): Held { val q = to?.let { project.probe(id, it) }; return Held(setOf(Thing.OfProbe(id)), q?.let { x -> Scene(x, m.lib).probes().filter { it.thing == Thing.OfProbe(id) } }.orEmpty(), to?.let(placer::end) ?: p, if (to == null) "Put the probe on a hole or a pin" else null, null, "Move a probe", to?.let { project.named(it, m.lib) }) { x -> x.probe(id, to) } }
    /** Puts the multimeter across a part: red on its first pin, black on its last. */
    fun across(id: PartId) { val l = project.breadboard.parts.firstOrNull { it.part == id }?.leads?.values?.toList() ?: return; if (l.size < 2) return; m.edit("Measure a part") { it.probe("RED", l.first()).probe("BLACK", l.last()) }; meterWanted = true; m.showResults = true }
    /** The next look at the instruments opens the multimeter. */ var meterWanted by mutableStateOf(false)

    fun shift(id: String, dx: Int, dz: Int): Held? { val b = project.breadboard.boards.firstOrNull { it.id == id } ?: return null; val q = ed.moveBoard(project, id, b.x + dx, b.y + dz); val n = q?.breadboard?.boards?.first { it.id == id } ?: b.copy(x = b.x + dx, y = b.y + dz)
        return Held(setOf(Thing.OfBoard(id)), listOf(Drawn(Thing.OfBoard(id), listOf(boardPiece(n)))), V3(n.x * PITCH, TOP, n.y * PITCH), if (q == null) "Something is in the way" else null, null, "Move the board") { pr -> ed.moveBoard(pr, id, b.x + dx, b.y + dz) ?: pr } }

    /** Lets go. True when it stayed where it was put. */
    fun drop(): Boolean { val h = held ?: return false; held = null; if (h.why != null) { m.message = h.why; return false }; m.edit(h.label, f = h.then); m.message = h.warn ?: m.message; return true }

    // ---- Buttons ----

    private fun refuse(b: BbPart) { m.message = "${project.circuit.parts[b.part]?.refDes} is locked in place. Unlock it first" }
    /** Holds things where they are, or lets them go. */
    fun lock(things: Set<Thing>, on: Boolean) { m.edit(if (on) "Lock in place" else "Unlock") { ed.lock(it, things, on) } }
    /** Everything that has a place of its own on the bench. */
    val things get() = project.breadboard.let { l -> l.parts.map { Thing.OfPart(it.part) } + l.boards.map { Thing.OfBoard(it.id) } }.toSet<Thing>()
    val anyLocked get() = project.breadboard.let { l -> l.parts.any { it.locked } || l.boards.any { it.locked } }
    val allLocked get() = project.breadboard.let { l -> l.parts.all { it.locked } && l.boards.all { it.locked } }

    fun rotate() { (tool as? BoardTool.Place)?.let { tool = it.copy(rot = (it.rot + 1) % 4); spot?.let { (x, z) -> put(x, z) }; return }; (tool as? BoardTool.Stamp)?.let { tool = it.copy(rot = (it.rot + 1) % 4); spot?.let { (x, z) -> put(x, z) }; return }; if (parts.size > 1) { held = carryAll(0f, 0f, 1); drop(); return }; val b = parts.singleOrNull() ?: return; val at = placer.where(b); held = carry(b.part, at.x, at.z, 1); drop() }
    fun lift() { note?.let { unwrite(it); return }; val w = wire; if (w != null) { m.edit("Remove a wire") { ed.unwire(it, w) }; wire = null; return }; parts.firstOrNull { it.locked }?.let { refuse(it); return }; val p = parts.map { it.part }; if (p.isEmpty()) return; m.edit(if (p.size == 1) "Take ${project.circuit.parts[p[0]]?.refDes} off" else "Take ${p.size} parts off") { q -> if (p.size == 1) ed.lift(q, p[0]) else ed.liftAll(q, p.toSet()) } }
    fun paint(c: Int) { colour = c; val w = wire ?: return; m.edit("Wire colour", "paint$w") { ed.paint(it, w, c) } }
    fun board(t: BoardType) { m.edit("Add a breadboard") { ed.addBoard(it, t) }; fitRequest++ }
    private companion object { const val SOFT = 0x38 shl 24; const val STRONG = 0x80 shl 24 }
}
