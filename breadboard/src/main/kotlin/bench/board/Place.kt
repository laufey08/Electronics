package bench.board

import bench.model.*
import kotlin.math.*

/** A place for a part: where its leads go, and, when it cannot go there, [why]. [warn] is for places that work but are probably a mistake. */
class Spot(val part: BbPart, val why: String? = null, val warn: String? = null) { val ok get() = why == null }

/** The ground that something covers, in millimetres: its middle, half its length and depth, and the direction of its length. */
private class Print(val x: Float, val z: Float, val l: Float, val d: Float, val ux: Float, val uz: Float) {
    private fun half(ax: Float, az: Float) = l * abs(ax * ux + az * uz) + d * abs(az * ux - ax * uz)
    /** Two boxes are apart when some side of either has the other one wholly beyond it. Bodies may touch, and give a little. */
    fun hits(o: Print) = listOf(ux to uz, -uz to ux, o.ux to o.uz, -o.uz to o.ux).all { (ax, az) -> half(ax, az) + o.half(ax, az) - abs((x - o.x) * ax + (z - o.z) * az) > 0.45f } }

/** Quarter turns of a stiff part, read back from the holes its pins are in. */
internal fun rotation(legs: Fixed, cells: List<Cell>): Int = (0..3).firstOrNull { r -> legs.pins.indices.all { (legs.pins[it] - legs.pins[0]).turned(r) == cells[it] - cells[0] } } ?: 0
private fun pads(k: PackageMap) = k.pads.keys.toList()

/** Finds the place nearest to a point on the bench where a part really fits: every pin over a free hole, nothing in the way. Points are in holes and may be fractions. */
class Placer(private val project: Project, private val lib: PartSource, /** Another bench with maybe the same parts in the same places. */ before: Placer? = null) {
    private val layout = project.breadboard; private val bench = Bench(layout); private val circuit = project.circuit
    fun shape(p: Part) = lib.of(circuit, p)?.let { shapeOf(it, p) }
    /** Holes under stiff bodies, which nothing else can reach. */
    private fun hidden(except: PartId?): Set<Cell> = layout.parts.filter { it.part != except }.flatMapTo(HashSet()) { b -> covered(b) }
    /** Holes around a part. */
    private fun around(b: BbPart, part: Part?, more: Int = 0): List<Cell> { val s = part?.let(::shape) ?: return emptyList(); val c = b.leads.values.map { bench.cell(it) ?: return emptyList() }; if (c.isEmpty()) return emptyList(); val r = ceil(hypot(s.size.x, s.size.z) / 2 / PITCH + 1).toInt() + more; val m = where(b)
        return (-r..r).flatMap { x -> (-r..r).map { Cell(m.x.roundToInt() + x, m.z.roundToInt() + it) } }.filter { bench.hole(it) != null && (more > 0 || it !in c) } }
    /** Holes that bodies sit on so closely that no wire gets out: under one part, or between it and the others. */
    internal fun shaded(b: BbPart, part: Part): List<Cell> = (covered(b, part) + Obstacles(b, part, project, lib, this).shades(around(b, part))).distinct()
    private fun covered(b: BbPart, part: Part? = circuit.parts[b.part]): List<Cell> { val s = part?.let(::shape) ?: return emptyList(); val l = s.legs as? Fixed ?: return emptyList(); val cells = b.leads.values.map { bench.cell(it) ?: return emptyList() }; val r = rotation(l, cells); return s.hides.map { (it - l.pins[0]).turned(r) + cells[0] } }
    internal val every: Set<Cell> by lazy { found.first }
    /** Holes that no wire can reach, and all that were looked at. A part that is added can only close holes near itself, so the rest is taken from the bench as it was. */
    private val found: Pair<Set<Cell>, Set<Cell>> by lazy { val was = old; old = null; val same = was?.takeIf { it.layout.boards == layout.boards && layout.parts.containsAll(it.layout.parts) && it.layout.parts.all { b -> it.circuit.parts[b.part] == circuit.parts[b.part] } }
        val more = if (same == null) layout.parts else layout.parts - same.layout.parts.toSet(); val shut = same?.found?.first.orEmpty(); val rim = same?.found?.second.orEmpty() + more.flatMap { around(it, circuit.parts[it.part]) }
        val look = if (same == null) rim else more.flatMapTo(HashSet()) { around(it, circuit.parts[it.part], 2) }.filter { it in rim && it !in shut }
        (if (more.isEmpty()) shut else shut + more.flatMap { covered(it) } + Obstacles(project, lib, this).shades(look)) to rim }
    private var old = before
    /** What a part covers when its pins are in these cells: its body, and for bent leads the lead as well. */
    private fun prints(s: Shape, c: List<Cell>): List<Print> = when (val l = s.legs) { is Free -> emptyList()
        is Fixed -> { val m = M4.move(c[0].mm()) * M4.turnY(rotation(l, c) * PI_F / 2) * M4.move(l.pins[0].mm() * -1f); val at = m.point(V3(s.centre.x, 0f, s.centre.z)); val u = m.direction(V3(1f, 0f, 0f)); listOf(Print(at.x, at.z, s.size.x / 2, s.size.z / 2, u.x, u.z)) }
        is Bent -> { val a = c[0].mm(); val e = c[1].mm(); val v = e - a; val n = max(v.length, 0.01f); val u = v * (1 / n); val mid = lerp(a, e, 0.5f); val up = s.size.x > s.size.z * 1.6f && n < s.size.x + 1.6f && s.size.x < 21f && s.size.y < s.size.x * 0.7f
            // A long body between close holes stands on its first lead.
            listOf(if (up) Print(a.x, a.z, s.size.z / 2, s.size.z / 2, u.x, u.z) else Print(mid.x, mid.z, s.size.x / 2, s.size.z / 2, u.x, u.z), Print(mid.x, mid.z, n / 2, 0.3f, u.x, u.z)) } }
    private val ground by lazy { layout.parts.mapNotNull { b -> val c = b.leads.values.map { bench.cell(it) ?: return@mapNotNull null }; circuit.parts[b.part]?.takeIf { c.isNotEmpty() }?.let(::shape)?.let { b.part to prints(it, c) } } }
    /** The part whose body is where this one would go. */
    private fun blocking(part: Part, c: List<Cell>): String? { val me = prints(shape(part) ?: return null, c); return ground.firstOrNull { (id, o) -> id != part.id && o.any { x -> me.any(x::hits) } }?.let { circuit.parts[it.first]?.refDes } }

    /** [keep] is how far apart the bent leads already are, so that moving a part does not straighten them. */
    fun find(part: Part, x: Float, z: Float, rot: Int, reach: Int = 2, keep: Cell? = null): Spot? {
        val def = lib.of(circuit, part) ?: return null; val s = shapeOf(def, part); val names = pads(def.physical(part)); val taken = bench.used.filterValues { it != part.id.v }.keys; val hidden = hidden(part.id)
        fun offset(c: V3): Pair<Float, Float> { val q = M4.turnY(rot * PI_F / 2).point(c); return q.x / PITCH to q.z / PITCH }
        when (val l = s.legs) {
            is Free -> { val cx = x.roundToInt(); val cz = z.roundToInt(); val (w, d) = if (rot % 2 == 0) s.size.x to s.size.z else s.size.z to s.size.x; val b = BbPart(part.id, names.associateWith { part.id.post(it) }, cx, cz, rot.mod(4))
                fun hits(ox: Float, oz: Float, hw: Float, hd: Float) = abs(cx - ox) < hw + w / 2 / PITCH && abs(cz - oz) < hd + d / 2 / PITCH
                val on = layout.boards.any { hits(it.x + (it.type.left + it.type.right) / 2, it.y + (it.type.back + it.type.front) / 2, it.type.right / 2 - it.type.left / 2, it.type.front / 2 - it.type.back / 2) }
                val other = layout.parts.firstOrNull { o -> o.part != part.id && o.leads.values.firstOrNull()?.board?.startsWith(ON_TABLE) == true && circuit.parts[o.part]?.let(::shape)?.size?.let { q -> val (ow, od) = if (o.rot % 2 == 0) q.x to q.z else q.z to q.x; hits(o.x.toFloat(), o.y.toFloat(), ow / 2 / PITCH, od / 2 / PITCH) } == true }
                return Spot(b, if (on) "This part is too big for the breadboard. Put it beside the board and run wires to it" else other?.let { "${circuit.parts[it.part]?.refDes} is in the way" }) }
            is Fixed -> { val (ox, oz) = offset(s.centre); return search(part, names, x - ox, z - oz, reach, taken, hidden) { c -> l.pins.map { (it - l.pins[0]).turned(rot) + c } to s.hides.map { (it - l.pins[0]).turned(rot) + c } } }
            is Bent -> { val e = keep ?: Cell(l.span, 0).turned(rot); return search(part, names, x - e.x / 2f, z - e.z / 2f, reach, taken, hidden) { c -> listOf(c, c + e) to emptyList() } }
        }
    }
    /** Room on the table beside or behind the boards for something too big to plug in. */
    fun table(part: Part): Spot? { val boards = layout.boards; val s = shape(part) ?: return null; val right = boards.maxOfOrNull { it.x + it.type.right } ?: 30f; val mid = ((boards.minOfOrNull { it.x + it.type.left } ?: -30f) + right) / 2; val back = boards.minOfOrNull { it.y + it.type.back } ?: 0f; val far = (right - mid + s.size.x / PITCH).toInt()
        // A display with its terminals on the left goes to the right of the boards, or its own wires would hang over the picture.
        val posts = (s.legs as? Free)?.posts.orEmpty(); if (s.pane != null && boards.isNotEmpty() && posts.isNotEmpty() && posts.all { it.x < -s.size.x * 0.35f }) { val front = boards.maxOf { it.y + it.type.front }
            for (k in 0..12) find(part, right + 5 + s.size.x / 2 / PITCH, (back + front) / 2 + (k + 1) / 2 * (if (k % 2 == 0) 6f else -6f), 0)?.takeIf { it.ok }?.let { return it } }
        for (row in 0..12) for (k in 0..2 * far) find(part, mid + (k + 1) / 2 * if (k % 2 == 0) 1 else -1, back - 3 - s.size.z / 2 / PITCH - row * 6, 0)?.takeIf { it.ok }?.let { return it }; return null }
    /** Whether the pins of a part are where its body has them. */
    fun fits(b: BbPart): Boolean { val s = circuit.parts[b.part]?.let(::shape) ?: return true; val on = b.leads.values.all { it.board.startsWith(ON_TABLE) }; return when (val l = s.legs) { is Free -> on; is Bent -> !on; is Fixed -> { val c = b.leads.values.map { bench.cell(it) ?: return false }; c.size == l.pins.size && (0..3).any { r -> l.pins.indices.all { (l.pins[it] - l.pins[0]).turned(r) == c[it] - c[0] } } } } }

    private fun search(part: Part, names: List<String>, x: Float, z: Float, reach: Int, taken: Set<Hole>, hidden: Set<Cell>, at: (Cell) -> Pair<List<Cell>, List<Cell>>): Spot {
        val near = Cell(x.roundToInt(), z.roundToInt()); var best: List<Hole>? = null; var far = Float.MAX_VALUE; var why = "Every pin needs a hole of the breadboard"
        val takenCells = taken.mapNotNullTo(HashSet()) { bench.cell(it) }
        for (dx in -reach..reach) for (dz in -reach..reach) { val c = near + Cell(dx, dz); var d = hypot(c.x - x, c.z - z); if (d >= far) continue
            val (pins, body) = at(c); val holes = pins.map { bench.hole(it) }; if (holes.any { it == null }) continue
            if (holes.any { it in taken } || pins.any { it in hidden } || body.any { it in takenCells || it in hidden }) { why = "Something is already plugged in here"; continue }
            val other = blocking(part, pins); if (other != null) { why = "$other is in the way"; continue }
            // A chip dropped a little off the groove is meant to bridge it.
            if (holes.size > 3 && shorted(part, names.zip(holes.filterNotNull()).toMap()) != null) d += 9f; if (d >= far) continue
            best = holes.filterNotNull(); far = d }
        // With no room the ghost still follows the finger, so it is clear what is being refused.
        val holes = best ?: return Spot(BbPart(part.id, emptyMap(), near.x, near.z), why)
        val b = BbPart(part.id, names.zip(holes).toMap()); return Spot(b, over(b, part), shorted(part, b.leads))
    }
    /** A body cannot be pushed down onto the end of a wire. */
    private fun over(b: BbPart, part: Part): String? { val ends = layout.jumpers.flatMap { listOf(it.a, it.b) }.filter { it !in b.leads.values }.mapNotNull { bench.cell(it) }; return if (ends.isNotEmpty() && shaded(b, part).any { it in ends }) "A wire is plugged in under this place" else null }
    /** A part with every pin over a given cell. */
    fun onto(part: Part, pads: List<String>, cells: List<Cell>): Spot { val holes = cells.map { bench.hole(it) ?: return Spot(BbPart(part.id, emptyMap(), cells[0].x, cells[0].z), "Every pin needs a hole of the breadboard") }; val b = BbPart(part.id, pads.zip(holes).toMap()); val taken = bench.used
        val why = if (holes.any { it in taken } || cells.any { it in every } || covered(b, part).any { c -> bench.hole(c) in taken || c in every }) "Something is already plugged in here" else blocking(part, cells)?.let { "$it is in the way" } ?: over(b, part); return Spot(b, why, shorted(part, b.leads)) }
    /** Holes that cannot be reached any more once these parts are there as well. */
    fun with(parts: List<BbPart>): Set<Cell> = every + parts.flatMap { b -> circuit.parts.getValue(b.part).let { covered(b, it) + shaded(b, it) } }

    /** Two different pins in one strip are joined by the board's metal. That is hardly ever wanted. */
    fun shorted(part: Part, leads: Map<String, Hole>): String? { val map = lib.of(circuit, part)?.physical(part)?.pads ?: return null
        val same = leads.entries.filter { map[it.key] != null }.groupBy { bench.strip(it.value) }.filter { (k, v) -> k != null && v.map { map[it.key] }.distinct().size > 1 }.values.firstOrNull() ?: return null
        val t = same.map { map[it.key]!!.v }.distinct(); return "The breadboard joins ${part.refDes}'s pins ${t.take(3).joinToString(" and ")} here, because they are in the same strip" }

    /** Where a placed part is: its middle in holes, its quarter turns, and how far apart its bent leads are. */
    fun where(b: BbPart): At { val s = circuit.parts[b.part]?.let(::shape); val m = pose(b).point(if (s?.legs is Fixed) V3(s.centre.x, 0f, s.centre.z) else V3(0f, 0f, 0f)); val c = b.leads.values.mapNotNull { bench.cell(it) }
        val l = s?.legs; val e = if (l is Bent && c.size == 2) c[1] - c[0] else null; val rot = when { l is Fixed && c.size == b.leads.size -> rotation(l, c); e != null -> (atan2(e.z.toFloat(), e.x.toFloat()) / (PI_F / 2)).roundToInt().mod(4); else -> b.rot }; return At(m.x / PITCH, m.z / PITCH, rot, e) }
    class At(val x: Float, val z: Float, val rot: Int, val leads: Cell?)
    /** The terminals of everything that lies on the table. */
    fun posts(): List<Pair<Hole, V3>> = layout.parts.flatMap { b -> if (b.leads.values.firstOrNull()?.board?.startsWith(ON_TABLE) != true) emptyList() else b.leads.values.mapNotNull { h -> postAt(b, h)?.let { h to it } } }

    /** A part with two bendable legs, put into two holes. */
    fun legs(part: Part, a: Hole, to: Hole): Spot { val n = pads(lib.of(circuit, part)!!.physical(part)); return bend(BbPart(part.id, linkedMapOf(n[0] to a, n[1] to a)), n[1], to) }

    /** Moves one lead of a part with bendable leads, or gives the reason why not. */
    fun bend(b: BbPart, pad: String, to: Hole): Spot { val part = circuit.parts.getValue(b.part); val l = shape(part)?.legs as? Bent ?: return Spot(b, "These pins are stiff. Move the whole part instead"); val c = bench.cell(to)
        val other = b.leads.entries.firstOrNull { it.key != pad }?.value?.let { bench.cell(it) } ?: return Spot(b, "A leg goes into a hole of the breadboard"); val next = b.copy(leads = b.leads + (pad to to))
        val d = if (c == null) 99f else hypot((c.x - other.x).toFloat(), (c.z - other.z).toFloat())
        return Spot(next, when { c == null -> "There is no hole here"; d < 0.5f || bench.used[to].let { it != null && it != b.part.v } || c in every -> "This hole is taken"; d > l.max + 0.01f -> "These holes are ${d.roundToInt()} apart, and the legs of ${part.refDes} reach over ${l.max} at most. Pick a closer hole, or use a jumper wire"; else -> blocking(part, next.leads.values.mapNotNull { bench.cell(it) })?.let { "$it is in the way" } }, shorted(part, next.leads)) }

    /** The free hole or table terminal nearest to a point, for the end of a wire. */
    fun open(x: Float, z: Float, reach: Float = 0.9f, except: String? = null): Hole? {
        val near = Cell(x.roundToInt(), z.roundToInt())
        // A finger on a pin means that pin, never the strip next to it: the wire goes into the nearest free hole of the pin's own strip.
        bench.hole(near)?.takeIf { bench.used[it].let { u -> u != null && u != except } }?.let { return beside(it, except) }; val r = ceil(reach).toInt()
        val holes = (-r..r).flatMap { dx -> (-r..r).map { near + Cell(dx, it) } }.mapNotNull { c -> bench.hole(c)?.takeIf { (it !in bench.used || bench.used[it] == except) && c !in every }?.let { it to hypot(c.x - x, c.z - z) } }
        val posts = layout.parts.flatMap { b -> if (b.leads.values.firstOrNull()?.board?.startsWith(ON_TABLE) != true) emptyList() else b.leads.values.map { h -> val p = postAt(b, h)!!; h to hypot(p.x / PITCH - x, p.z / PITCH - z) * 0.6f } }
        return (holes + posts).filter { it.second <= reach }.minByOrNull { it.second }?.first
    }
    fun taken(h: Hole) = h in bench.used || bench.cell(h) in every
    /** The free hole nearest to a taken one that is the same piece of metal. */
    fun beside(h: Hole, except: String? = null): Hole? = siblings(h, except).firstOrNull()
    /** Every free hole of the same metal, the nearest first. */
    fun siblings(h: Hole, except: String? = null): List<Hole> { val b = layout.boards.firstOrNull { it.id == h.board } ?: return emptyList(); val s = b.strip(h); val c = b.cell(h)
        return b.type.rows.flatMap { r -> (1..b.type.columns).map { Hole(b.id, r, it) } }.filter { b.strip(it) == s && (it !in bench.used || bench.used[it] == except) && b.cell(it) !in every }.sortedBy { val d = b.cell(it) - c; abs(d.x) + abs(d.z) } }
    private fun postAt(b: BbPart, h: Hole): V3? { val part = circuit.parts[b.part] ?: return null; val s = shape(part) ?: return null; val i = pads(lib.of(circuit, part)!!.physical(part)).indexOf(h.row); return (s.legs as? Free)?.posts?.getOrNull(i)?.let { pose(b).point(it) } }
    fun pose(b: BbPart) = pose(b, null)
    /** Where the shape's own middle or first pin goes. [holes] overrides the leads while a part is being dragged. */
    private fun pose(b: BbPart, holes: List<Cell>?): M4 { val s = circuit.parts[b.part]?.let(::shape) ?: return M4.ONE; val cells = holes ?: b.leads.values.map { bench.cell(it) ?: Cell(b.x, b.y) }
        return when (val l = s.legs) { is Free -> M4.move(b.x * PITCH, 0f, b.y * PITCH) * M4.turnY(b.rot * PI_F / 2)
            is Fixed -> if (cells.isEmpty()) M4.move(Cell(b.x, b.y).mm(TOP + 4)) * M4.turnY(b.rot * PI_F / 2) else { val r = rotation(l, cells); M4.move(cells[0].mm(TOP)) * M4.turnY(r * PI_F / 2) * M4.move(l.pins[0].mm() * -1f) }
            is Bent -> if (cells.size < 2) M4.move(Cell(b.x, b.y).mm(TOP + 4)) * M4.turnY(b.rot * PI_F / 2) else { val a = cells[0].mm(TOP); val e = cells[1].mm(TOP); M4.move(lerp(a, e, 0.5f)) * M4.turnY(atan2(e.z - a.z, e.x - a.x)) } } }
    fun span(b: BbPart): Float { val c = b.leads.values.mapNotNull { bench.cell(it) }; return if (c.size == 2) (c[1].mm() - c[0].mm()).length else ((circuit.parts[b.part]?.let(::shape)?.legs as? Bent)?.span ?: 0) * PITCH }
    /** Where a wire's end is, and whether it goes into the board there. */
    fun end(h: Hole): V3? = bench.cell(h)?.mm(TOP) ?: layout.parts.firstOrNull { it.part.v == h.board.removePrefix(ON_TABLE) }?.let { postAt(it, h) }
}

/** The colours wires come in, and what to call them. */
val WIRES = listOf("Black" to 0x1D1E21, "Red" to 0xD0231C, "Yellow" to 0xF0C21B, "Green" to 0x23934A, "Blue" to 0x2461C9, "Orange" to 0xEB7420, "White" to 0xEDEDE8, "Purple" to 0x7A45B0, "Brown" to 0x70452A, "Grey" to 0x868A90)

/** Which way, and how far, a wire leans by itself: -1 to 1. */
internal fun lean(id: String) = (id.hashCode() and 255) / 127.5f - 1f
/** How a wire hangs: up out of the hole, over, and down again. Long wires rise higher and lean a little to one side, each its own way, so that they can be told apart. To clear something, a wire can be led [side] millimetres further to one side, [rise] times higher, and leave its holes more steeply or outwards ([out]). */
fun hang(a: V3, b: V3, id: String, side: Float = 0f, rise: Float = 1f, out: Float = 0.12f, /** Where the covered part of the wire starts and ends. */ p: V3 = V3(a.x, a.y + 2.2f, a.z), q: V3 = V3(b.x, b.y + 2.2f, b.z)): List<V3> {
    val flat = V3(b.x - a.x, 0f, b.z - a.z); val l = flat.length; val lean = lean(id) * min(l * 0.09f, 7f) + side; val vary = 1f + (id.hashCode() shr 8 and 255) / 255f * 0.35f
    val up = (2.4f + l * 0.17f).coerceAtMost(30f) * vary * rise; val across = if (l < 0.1f) V3(1f, 0f, 0f) else V3(-flat.z / l, 0f, flat.x / l); val top = max(a.y, b.y)
    fun c(from: V3, k: Float) = V3(from.x + flat.x * k, top + up * 1.33f, from.z + flat.z * k) + across * (lean * 1.33f)
    val c1 = c(p, out); val c2 = c(q, -out); val n = ((8 + l / 8) * (if (side == 0f && rise == 1f) 1f else 1.5f)).toInt().coerceIn(10, 34)
    return listOf(a) + (0..n).map { i -> val t = i / n.toFloat(); val u = 1 - t; p * (u * u * u) + c1 * (3 * u * u * t) + c2 * (3 * u * t * t) + q * (t * t * t) } + b
}
