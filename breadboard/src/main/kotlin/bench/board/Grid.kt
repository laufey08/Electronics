package bench.board

import bench.model.*
import kotlin.math.*

/** The distance between two holes. */
const val PITCH = 2.54f
/** How high the top of a breadboard is above the table. */
const val TOP = 8.5f

/** A place on the bench, counted in holes: [x] to the right, [z] towards the viewer. All boards share this grid, so a part can bridge two boards. */
data class Cell(val x: Int, val z: Int) {
    operator fun plus(o: Cell) = Cell(x + o.x, z + o.z)
    operator fun minus(o: Cell) = Cell(x - o.x, z - o.z)
    /** Quarter turns clockwise, seen from above. */
    fun turned(rot: Int) = when (rot.mod(4)) { 0 -> this; 1 -> Cell(-z, x); 2 -> Cell(-x, -z); else -> Cell(z, -x) }
    fun mm(y: Float = 0f) = V3(x * PITCH, y, z * PITCH)
}

/** Row j is at 0 and row a at 11, because the groove in the middle is 0.3 inch wide: exactly one chip. */
private val rowAt = "jihgf".mapIndexed { i, c -> "$c" to i }.toMap() + "edcba".mapIndexed { i, c -> "$c" to i + 7 } + mapOf("T+" to -4, "T-" to -3, "B+" to 14, "B-" to 15)
private val rowOf = rowAt.entries.associate { it.value to it.key }

fun Board.cell(h: Hole) = Cell(x + h.col - 1, y + rowAt.getValue(h.row))
fun Board.hole(c: Cell): Hole? = rowOf[c.z - y]?.let { Hole(id, it, c.x - x + 1) }?.takeIf { strip(it) != null }
val BoardType.rows get() = if (hasRails) rowAt.keys else rowAt.keys.filter { it.length == 1 }
/** Outline in holes: left, right, back and front edge, measured from column 1 of row j. Boards of one kind join exactly edge to edge. */
val BoardType.left get() = if (this == BoardType.MINI) -1f else -1.5f
val BoardType.right get() = columns - 1 - left
val BoardType.back get() = if (hasRails) -5.5f else -1.5f
val BoardType.front get() = if (hasRails) 16.5f else 12.5f
fun Board.covers(px: Float, pz: Float, margin: Float = 0f) = px - x in type.left - margin..type.right + margin && pz - y in type.back - margin..type.front + margin
fun Board.overlaps(o: Board) = x + type.left < o.x + o.type.right && o.x + o.type.left < x + type.right && y + type.back < o.y + o.type.front && o.y + o.type.back < y + type.front

/** Snaps a board being moved to the edge of a neighbour, as the dovetails on real ones do, and otherwise to whole holes. Null when it would lie on another board. */
fun snapBoard(b: Board, others: List<Board>): Board? {
    val near = others.flatMap { o -> val r = (o.type.right - b.type.left).roundToInt(); val l = (o.type.left - b.type.right).roundToInt(); val f = (o.type.front - b.type.back).roundToInt(); val k = (o.type.back - b.type.front).roundToInt()
        listOf(b.copy(x = o.x + r, y = o.y), b.copy(x = o.x + l, y = o.y), b.copy(x = o.x, y = o.y + f), b.copy(x = o.x, y = o.y + k)) }
        .filter { abs(it.x - b.x) <= 4 && abs(it.y - b.y) <= 4 }.minByOrNull { abs(it.x - b.x) + abs(it.y - b.y) }
    return listOfNotNull(near, b).firstOrNull { n -> others.none(n::overlaps) }
}

/** Looks holes up both ways for a whole layout. */
class Bench(val layout: BreadboardLayout) {
    private val boards = layout.boards.associateBy { it.id }
    fun hole(c: Cell): Hole? = layout.boards.firstNotNullOfOrNull { it.hole(c) }
    fun cell(h: Hole): Cell? = boards[h.board]?.takeIf { it.strip(h) != null }?.cell(h)
    fun strip(h: Hole): String? = boards[h.board]?.strip(h)
    /** Which part or wire sits in each used hole. */
    val used: Map<Hole, String> = layout.parts.flatMap { p -> p.leads.values.map { it to p.part.v } }.toMap() + layout.jumpers.flatMap { listOf(it.a to it.id, it.b to it.id) }
    fun board(px: Float, pz: Float) = layout.boards.firstOrNull { it.covers(px, pz) }
}
