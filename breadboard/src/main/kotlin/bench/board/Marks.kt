package bench.board

import bench.model.*

/** Marker ink on the bench: a see-through plate under each highlighted part, and one under a whole group. */
fun plates(p: Project, picker: Picker): List<Piece> { val placed = p.breadboard.parts.associateBy { it.part }
    fun plate(ids: Collection<PartId>, rgb: Int, grow: Float) = ids.filter { it in placed }.groupBy { placed.getValue(it).leads.values.firstOrNull()?.board?.startsWith(ON_TABLE) == true }.map { (table, l) -> val c = l.flatMap(picker::box); val x0 = c.minOf { it.x } - grow; val x1 = c.maxOf { it.x } + grow; val z0 = c.minOf { it.z } - grow; val z1 = c.maxOf { it.z } + grow; val w = x1 - x0; val d = z1 - z0
        Piece("mark-$rgb-${"%.1f-%.1f".format(w, d)}", M4.move((x0 + x1) / 2, if (table) 0.12f else TOP + 0.06f, (z0 + z1) / 2), clear = true) { paint(rgb, 0.7f, 0f, 105); rounded(w, 0f, 0.05f, d, 1.6f); paint(rgb, 0.6f, 0f, 235); val e = 0.55f; for (s in listOf(-1, 1)) { box(w - 3.2f, 0.05f, 0.4f, e, z = s * (d - e) / 2); box(e, 0.05f, 0.4f, d - 3.2f, x = s * (w - e) / 2) } } }
    return p.circuit.groups.filter { it.color != 0 }.flatMap { plate(it.parts, it.color, 2.4f) } + p.circuit.marks.flatMap { (id, c) -> plate(listOf(id), c, 1.1f) } }

/** Where a note stands: the foot on the bench, and the point where the words are. */
fun foot(n: BenchNote, placer: Placer, layout: BreadboardLayout): V3 { val b = n.part?.let { id -> layout.parts.firstOrNull { it.part == id } }; val at = b?.let(placer::where); val x = n.x + (at?.x ?: 0f); val z = n.y + (at?.z ?: 0f); return V3(x * PITCH, if (layout.boards.any { it.covers(x, z) }) TOP else 0f, z * PITCH) }
const val NOTE_HIGH = 22f
