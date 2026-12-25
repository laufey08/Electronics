package bench.model

import kotlinx.serialization.Serializable

@Serializable @JvmInline value class PartId(val v: String)
@Serializable @JvmInline value class NetId(val v: String)
@Serializable @JvmInline value class SheetId(val v: String)
@Serializable @JvmInline value class PartDefId(val v: String)
@Serializable @JvmInline value class TerminalId(val v: String)

@Serializable data class Param(val name: String, val value: String)

/** One named pin of one part. The only way any view may refer to a pin. */
@Serializable data class PinRef(val part: PartId, val terminal: TerminalId)

/** An imported model. [nodes] lists which terminal of the part feeds each node of the model, in the model's order. */
@Serializable data class ModelRef(val name: String, val nodes: List<TerminalId>)

@Serializable data class Part(
    val id: PartId,
    val refDes: String,
    val definition: PartDefId,
    val sheet: SheetId = Sheet.ROOT,
    val values: Map<String, String> = emptyMap(),
    val tolerance: Double? = null,
    val model: ModelRef? = null,
    val pkg: String? = null,
)

@Serializable data class Net(
    val id: NetId, val name: String, val sheet: SheetId, val pins: Set<PinRef>, val netClass: String = "default",
)

/** A sheet other than ROOT is a reusable sub-circuit. Parts whose definition is "sheet:<id>" are instances of it. */
@Serializable data class Sheet(val id: SheetId, val name: String, val ports: List<String> = emptyList()) {
    companion object {
        val ROOT = SheetId("root")
        const val PREFIX = "sheet:"
    }
}

@Serializable data class Circuit(
    val parts: Map<PartId, Part> = emptyMap(),
    val nets: Map<NetId, Net> = emptyMap(),
    val sheets: Map<SheetId, Sheet> = mapOf(Sheet.ROOT to Sheet(Sheet.ROOT, "Main")),
    val params: List<Param> = emptyList(),
    val groups: List<PartGroup> = emptyList(),
    /** Parts that are highlighted, each with its colour. */ val marks: Map<PartId, Int> = emptyMap(),
)
/** Parts that belong together in every view, with the [labels] and notes of the drawing that go along. A [color] of 0 is none. */
@Serializable data class PartGroup(val id: String, val name: String, val parts: Set<PartId>, val labels: Set<String> = emptySet(), val color: Int = 0)

// ---- Schematic: positions are whole grid units, y grows downwards ----

@Serializable data class Pt(val x: Int, val y: Int) {
    operator fun plus(o: Pt) = Pt(x + o.x, y + o.y)
    operator fun minus(o: Pt) = Pt(x - o.x, y - o.y)
}

/** Mirror (left-right) is applied first, then [rot] quarter turns clockwise. */
@Serializable data class Placement(val at: Pt, val rot: Int = 0, val mirror: Boolean = false) {
    fun apply(p: Pt): Pt {
        val x = if (mirror) -p.x else p.x
        return at + when (rot.mod(4)) { 0 -> Pt(x, p.y); 1 -> Pt(-p.y, x); 2 -> Pt(-x, -p.y); else -> Pt(p.y, -x) }
    }
}

/** The drawing of one unit of a part (a dual op-amp has two amplifier units and one power unit). */
@Serializable data class SchSymbol(val part: PartId, val unit: Int, val sheet: SheetId, val place: Placement, val locked: Boolean = false)

@Serializable data class Wire(val id: String, val sheet: SheetId, val a: Pt, val b: Pt)

@Serializable enum class LabelKind { NET, POWER, GROUND, PORT, BUS }
@Serializable data class Label(val id: String, val sheet: SheetId, val at: Pt, val name: String, val kind: LabelKind, val rot: Int = 0)
@Serializable data class Directive(val id: String, val sheet: SheetId, val at: Pt, val text: String)

/** Drawn thick. Members connect by name (D0..D7), so a bus itself carries no connection. */
@Serializable data class BusLine(val id: String, val sheet: SheetId, val a: Pt, val b: Pt)

@Serializable data class SchematicLayout(
    val symbols: List<SchSymbol> = emptyList(),
    val wires: List<Wire> = emptyList(),
    val labels: List<Label> = emptyList(),
    val directives: List<Directive> = emptyList(),
    val buses: List<BusLine> = emptyList(),
    /** Where the instruments touch the main sheet. */ val probes: List<SheetProbe> = emptyList(),
)
@Serializable data class SheetProbe(val id: String, val at: Pt)

// ---- Breadboard: positions are hole addresses ----

@Serializable enum class BoardType(val columns: Int, val hasRails: Boolean) { MINI(17, false), HALF(30, true), FULL(63, true), /** A circuit board for soldering, joined like the half-size breadboard. */ SOLDER(30, true) }
/** [x], [y]: where column 1 of row j is, in steps of one hole. */
@Serializable data class Board(val id: String, val type: BoardType, val x: Int, val y: Int, val splitRails: Boolean = false, val locked: Boolean = false)

/** [row] is a..j for the terminal strips, or T+ T- B+ B- for the rails. [col] counts from 1. */
@Serializable data class Hole(val board: String, val row: String, val col: Int)

/** [leads] maps package pad numbers to holes. A part that is too big to plug in lies on the table at [x], [y] with [rot] quarter turns, and its leads are its own [post]s. */
@Serializable data class BbPart(val part: PartId, val leads: Map<String, Hole>, val x: Int = 0, val y: Int = 0, val rot: Int = 0, val locked: Boolean = false)
/** A wire on the breadboard. With [bends] it is laid by hand: up to [height] millimetres above the board, along those points, and down again. Without, it hangs in an arc. */
@Serializable data class Jumper(val id: String, val a: Hole, val b: Hole, val color: Int, /** In holes, from the first end to the second. */ val bends: List<Pt> = emptyList(), val height: Int = 6)
/** A probe of an instrument, touching a hole. [id] is CH1 to CH4 for the oscilloscope, RED and BLACK for the multimeter, D0 to D7 for the logic analyser, IN and OUT for the Bode plotter. */
@Serializable data class Probe(val id: String, val at: Hole)
/** A note that stands on the bench, at a place in holes, or, with a [part], so far from the middle of that part. */
@Serializable data class BenchNote(val id: String, val text: String, val x: Int, val y: Int, val part: PartId? = null, val color: Int = 0)
@Serializable data class BreadboardLayout(
    val boards: List<Board> = emptyList(), val parts: List<BbPart> = emptyList(), val jumpers: List<Jumper> = emptyList(), val probes: List<Probe> = emptyList(), val notes: List<BenchNote> = emptyList(),
)

// ---- PCB: whole nanometres ----

@Serializable data class Nm(val x: Long, val y: Long)
@Serializable data class PcbPart(val part: PartId, val at: Nm, val rotMilliDeg: Int = 0, val bottom: Boolean = false, val locked: Boolean = false)
@Serializable data class Track(val id: String, val net: NetId?, val layer: String, val width: Long, val points: List<Nm>)
@Serializable data class Via(val id: String, val net: NetId?, val at: Nm, val drill: Long, val diameter: Long)
@Serializable data class Pour(val id: String, val net: NetId?, val layer: String, val outline: List<Nm>)
/** A hole for a screw, without copper. */ @Serializable data class BoardHole(val id: String, val at: Nm, val drill: Long)
/** Writing on the paint. [size] is the height of a capital letter. */ @Serializable data class BoardText(val id: String, val text: String, val at: Nm, val size: Long, val rotMilliDeg: Int = 0, val bottom: Boolean = false)
@Serializable data class PcbLayout(
    val copperLayers: Int = 2, val outline: List<Nm> = emptyList(), val parts: List<PcbPart> = emptyList(),
    val tracks: List<Track> = emptyList(), val vias: List<Via> = emptyList(), val pours: List<Pour> = emptyList(),
    val rules: Map<String, Long> = emptyMap(), val holes: List<BoardHole> = emptyList(), val texts: List<BoardText> = emptyList(),
    /** Faults that may stay, each with the reason someone wrote. */ val excused: Map<String, String> = emptyMap(),
    /** The colour of the paint, for the picture in 3D. */ val paint: Int = 0x1F6B3A,
)

// ---- Project ----

@Serializable data class ImportedModel(val file: String, val text: String)
@Serializable data class CodeFile(val name: String, val text: String)
/** The program of a microcontroller. [hex] is what it runs, empty before the first upload. [source] is the sketch, null for a program that came as a HEX file, and [more] are its other files. [made] says from which text the hex was made. */
@Serializable data class Firmware(val part: PartId, val name: String, val hex: String, val source: String? = null, val more: List<CodeFile> = emptyList(), val made: Int? = null) {
    val files get() = listOfNotNull(source?.let { CodeFile(name, it) }) + more
    /** Written, but not uploaded since. */ val stale get() = source != null && made != files.hashCode()
    companion object { const val MOST = 40; const val LONGEST = 500_000; val NAME = Regex("[A-Za-z_][A-Za-z0-9_-]{0,40}\\.(ino|h|hpp|cpp|c)") }
}

/** An analysis is stored as the SPICE text the user sees, plus whether it is switched on. */
@Serializable data class Analysis(val command: String, val enabled: Boolean = true)

@Serializable data class Project(
    val id: String,
    val name: String,
    val circuit: Circuit = Circuit(),
    val schematic: SchematicLayout = SchematicLayout(),
    val breadboard: BreadboardLayout = BreadboardLayout(),
    val pcb: PcbLayout = PcbLayout(),
    val analyses: List<Analysis> = emptyList(),
    val models: List<ImportedModel> = emptyList(),
    val firmware: List<Firmware> = emptyList(),
)
