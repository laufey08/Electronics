package bench.board

import bench.model.*
import kotlin.math.*

/** What can be touched on the bench. */
sealed interface Thing { data class OfProbe(val id: String) : Thing; data class OfPart(val id: PartId) : Thing; data class OfWire(val id: String) : Thing; data class OfBoard(val id: String) : Thing; data class OfNote(val id: String) : Thing }

/** Everything to be drawn for one thing. */
class Drawn(val thing: Thing, val pieces: List<Piece>)

fun boardPiece(b: Board) = Piece("board-${b.type}-${b.splitRails && b.type == BoardType.FULL}", M4.move(b.x * PITCH, 0f, b.y * PITCH)) { board(b.copy(x = 0, y = 0)) }

/** The table top. Far wider than the camera can see. */
fun table(rgb: Int) = Piece("table-$rgb") { paint(rgb, 0.85f); val r = 9000f; face(V3(-r, 0f, r), V3(r, 0f, r), V3(r, 0f, -r), V3(-r, 0f, -r)) }

/** Turns the project into meshes and places. Nothing here knows about the graphics library. */
class Scene(private val project: Project, private val lib: PartSource) {
    private val placer = Placer(project, lib); private val layout = project.breadboard
    fun boards() = layout.boards.map { Drawn(Thing.OfBoard(it.id), listOf(boardPiece(it))) }
    fun part(b: BbPart, live: Map<String, Float> = emptyMap(), at: Placer = placer): Drawn? { val part = project.circuit.parts[b.part] ?: return null; val def = lib.of(project.circuit, part) ?: return null; val pose = at.pose(b); return Drawn(Thing.OfPart(b.part), shapeOf(def, part).draw(Look(part, def, at.span(b), live)).map { it.moved(pose) }) }
    fun parts(live: (PartId) -> Map<String, Float> = { emptyMap() }) = layout.parts.mapNotNull { part(it, live(it.part)) }
    private val solid by lazy { Obstacles(project, lib, placer) }
    /** The course of a wire between two points: along its bends if it has any, otherwise in an arc, and never through a part. */
    fun run(a: V3, b: V3, j: Jumper, others: List<List<V3>> = emptyList()): List<V3> = if (j.bends.isEmpty()) solid.arc(a, b, j.id, others) else solid.route(a, b, j)
    /** Each wire makes way for the ones before it. */
    private val paths: Map<String, List<V3>> by lazy { val l = LinkedHashMap<String, List<V3>>(); for (j in layout.jumpers) l[j.id] = run(placer.end(j.a) ?: continue, placer.end(j.b) ?: continue, j, l.values.toList()); l }
    /** A wire as it is, or, when it is not the one in the project, as it would be. */
    fun path(j: Jumper): List<V3>? = if (layout.jumpers.any { it == j }) paths[j.id] else run(placer.end(j.a) ?: return null, placer.end(j.b) ?: return null, j)
    fun wires() = layout.jumpers.mapNotNull { j -> path(j)?.let { Drawn(Thing.OfWire(j.id), listOf(wire(it, j.color))) } }
    /** The corners of everything, for a camera that shows it all. */
    fun extent(): Pair<V3, V3> { if (layout.boards.isEmpty() && layout.parts.isEmpty()) return V3(0f, 0f, 0f) to V3(160f, 10f, 55f); var y = 14f; val x = ArrayList<Float>(); val z = ArrayList<Float>()
        for (d in layout.boards) { x += (d.x + d.type.left) * PITCH; x += (d.x + d.type.right) * PITCH; z += (d.y + d.type.back) * PITCH; z += (d.y + d.type.front) * PITCH }
        for (p in layout.parts) { val s = project.circuit.parts[p.part]?.let(placer::shape)?.takeIf { it.legs is Free } ?: continue; val (w, d) = if (p.rot % 2 == 0) s.size.x to s.size.z else s.size.z to s.size.x; y = max(y, s.size.y); x += p.x * PITCH - w / 2; x += p.x * PITCH + w / 2; z += p.y * PITCH - d / 2; z += p.y * PITCH + d / 2 }
        return V3(x.min(), 0f, z.min()) to V3(x.max(), y, z.max()) }
    /** A pen that stands in its hole and leans away from the person, so that it hides little. */
    fun probes() = layout.probes.mapNotNull { p -> placer.end(p.at)?.let { at -> Drawn(Thing.OfProbe(p.id), listOf(Piece("probe-${p.id}", M4.move(at) * M4.turnY(-0.5f - 0.35f * PROBES.keys.indexOf(p.id)) * M4.turnZ(-0.5f)) { val c = PROBES[p.id] ?: 0x888888
        tin(); lathe(0f to -2f, 0.35f to 0f, 0.5f to 4f, 0f to 4f, steps = 10); plastic(c, 0.4f); lathe(0.9f to 3.6f, 1.9f to 5.5f, 1.9f to 8f, 1.5f to 9f, 1.5f to 24f, 0.9f to 26f, 0f to 26f, steps = 20); plastic(0x1B1C1F); lathe(2.4f to 7.6f, 2.4f to 8.6f, 0f to 8.6f, steps = 20) })) } }
    fun all() = boards() + parts() + wires() + probes()
}
fun wire(path: List<V3>, colour: Int): Piece = Piece("wire-$colour-" + path.first().let { "${it.x},${it.y},${it.z}" } + path.last().let { "-${it.x},${it.y},${it.z}" } + "-${path.hashCode()}") {
    val n = path.size; tin(); tube(listOf(path[0] - V3(0f, 3f, 0f), path[1] + V3(0f, 0.2f, 0f)), 0.32f); tube(listOf(path[n - 1] - V3(0f, 3f, 0f), path[n - 2] + V3(0f, 0.2f, 0f)), 0.32f); plastic(WIRES[colour.mod(WIRES.size)].second, 0.38f); tube(path.subList(1, n - 1).let { listOf(it.first() - V3(0f, 1f, 0f)) + it + (it.last() - V3(0f, 1f, 0f)) }, 0.62f, 10) }

private fun Mesher.board(b: Board) {
    val t = b.type; val p = PITCH; val ivory = 0xEFEDE4; val rough = 0.55f; val x0 = t.left * p + 0.06f; val x1 = t.right * p - 0.06f; val z0 = t.back * p; val z1 = t.front * p; val e = 0.5f
    fun flat(ax: Float, az: Float, bx: Float, bz: Float, y: Float = TOP) { if (bx - ax > 1e-3f && bz - az > 1e-3f) face(V3(ax, y, bz), V3(bx, y, bz), V3(bx, y, az), V3(ax, y, az)) }
    plastic(ivory, rough)
    // The sides, with a small bevel to catch the light.
    fun ring(o: Float, y: Float) = listOf(V3(x0 + o, y, z1 - o), V3(x1 - o, y, z1 - o), V3(x1 - o, y, z0 + o), V3(x0 + o, y, z0 + o))
    val low = ring(0f, 0f); val mid = ring(0f, TOP - e); val top = ring(e, TOP)
    for (k in 0..3) { val n = (k + 1) % 4; face(low[k], low[n], mid[n], mid[k]); face(mid[k], mid[n], top[n], top[k]) }
    // Top: one ring of plastic around every hole, and plain strips between the rows.
    val rows = t.rows.map { it to Board("b", t, 0, 0).cell(Hole("b", it, 1)).z }.sortedBy { it.second }; val h = p / 2; val hole = 0.62f; val deep = 0.42f
    var z = z0 + e
    for ((row, rz) in rows) { val cz = rz * p; if (cz - h > z + 0.01f) { if (row == "e") groove(x0 + e, z, x1 - e, cz - h) else flat(x0 + e, z, x1 - e, cz - h) }
        var x = x0 + e
        for (col in 1..t.columns) { if (b.strip(Hole(b.id, row, col)) == null) continue; val cx = (col - 1) * p; flat(x, cz - h, cx - h, cz + h); x = cx + h
            fun sq(r: Float, y: Float) = listOf(V3(cx - r, y, cz + r), V3(cx + r, y, cz + r), V3(cx + r, y, cz - r), V3(cx - r, y, cz - r))
            val o = sq(h, TOP); val i = sq(hole, TOP); val d = sq(deep, TOP - 1.3f)
            plastic(ivory, rough); for (k in 0..3) { val n = (k + 1) % 4; face(o[k], o[n], i[n], i[k]) }; plastic(0x8E8B80, 0.8f); for (k in 0..3) { val n = (k + 1) % 4; face(i[k], i[n], d[n], d[k]) }; plastic(0x232323, 0.9f); face(d[0], d[1], d[2], d[3]); plastic(ivory, rough) }
        flat(x, cz - h, x1 - e, cz + h); z = cz + h }
    flat(x0 + e, z, x1 - e, z1 - e)
    val y = TOP + 0.03f
    if (t.hasRails) { val a = if (t == BoardType.FULL) 1.4f * p else -0.6f * p; val c = if (t == BoardType.FULL) 60.6f * p else 28.6f * p; val cut = b.splitRails
        for ((at, red) in listOf(-4.72f to true, -2.28f to false, 13.28f to true, 15.72f to false)) { plastic(if (red) 0xD23A32 else 0x2B5FC2, 0.5f); val m = (a + c) / 2; if (cut) { flat(a, at * p - 0.22f, m - 2.4f, at * p + 0.22f, y); flat(m + 2.4f, at * p - 0.22f, c, at * p + 0.22f, y) } else flat(a, at * p - 0.22f, c, at * p + 0.22f, y)
            val side = if (at < 5) -4f + (if (red) 0f else 1f) else 14f + if (red) 0f else 1f; for (q in listOf(a - 1.5f, c + 1.5f)) text(if (red) "+" else "-", 1.9f, q, y, side * p) } }
    plastic(0x55575B, 0.7f)
    for (col in 1..t.columns) if (col == 1 || col % 5 == 0) for (q in listOf(-0.92f, 11.92f)) text("$col", 1.25f, (col - 1) * p, y, q * p)
    for (r in "abcdefghij") { val q = Board("b", t, 0, 0).cell(Hole("b", "$r", 1)).z * p; for (at in listOf(-0.82f * p, (t.columns - 1 + 0.82f) * p)) text("$r", 1.25f, at, y, q) }
}
/** The groove that chips bridge. */
private fun Mesher.groove(ax: Float, az: Float, bx: Float, bz: Float) { val y = TOP; val d = TOP - 3f; val s = 0.7f
    face(V3(ax, y, az + s), V3(bx, y, az + s), V3(bx, y, az), V3(ax, y, az)); face(V3(ax, y, bz), V3(bx, y, bz), V3(bx, y, bz - s), V3(ax, y, bz - s)); face(V3(ax, d, az + s), V3(bx, d, az + s), V3(bx, y, az + s), V3(ax, y, az + s)); face(V3(ax, y, bz - s), V3(bx, y, bz - s), V3(bx, d, bz - s), V3(ax, d, bz - s)); face(V3(ax, d, bz - s), V3(bx, d, bz - s), V3(bx, d, az + s), V3(ax, d, az + s)) }
