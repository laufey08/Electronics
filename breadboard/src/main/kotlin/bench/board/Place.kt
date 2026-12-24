package bench.board

import bench.model.*
import kotlin.math.*

/** A place for a part: where its leads go, and, when it cannot go there, [why]. [warn] is for places that work but are probably a mistake. */
class Spot(val part: BbPart, val why: String? = null, val warn: String? = null) { val ok get() = why == null }

/** Quarter turns of a stiff part, read back from the holes its pins are in. */
internal fun rotation(legs: Fixed, cells: List<Cell>): Int = (0..3).firstOrNull { r -> legs.pins.indices.all { (legs.pins[it] - legs.pins[0]).turned(r) == cells[it] - cells[0] } } ?: 0
private fun pads(k: PackageMap) = k.pads.keys.toList()

/** Finds the place nearest to a point on the bench where a part really fits: every pin over a free hole, nothing in the way. Points are in holes and may be fractions. */
class Placer(private val project: Project, private val lib: PartSource) {
    private val layout = project.breadboard; private val bench = Bench(layout); private val circuit = project.circuit
    fun shape(p: Part) = lib.of(circuit, p)?.let { shapeOf(it, p) }
    /** Holes under stiff bodies, which nothing else can reach. */
    private fun hidden(except: PartId?): Set<Cell> = layout.parts.filter { it.part != except }.flatMapTo(HashSet()) { b -> covered(b) }
    private fun covered(b: BbPart): List<Cell> { val s = circuit.parts[b.part]?.let(::shape) ?: return emptyList(); val l = s.legs as? Fixed ?: return emptyList(); val cells = b.leads.values.map { bench.cell(it) ?: return emptyList() }; val r = rotation(l, cells); return s.hides.map { (it - l.pins[0]).turned(r) + cells[0] } }
    internal val every by lazy { hidden(null) }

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
    private fun search(part: Part, names: List<String>, x: Float, z: Float, reach: Int, taken: Set<Hole>, hidden: Set<Cell>, at: (Cell) -> Pair<List<Cell>, List<Cell>>): Spot {
        val near = Cell(x.roundToInt(), z.roundToInt()); var best: List<Hole>? = null; var far = Float.MAX_VALUE; var why = "Every pin needs a hole of the breadboard"
        val takenCells = taken.mapNotNullTo(HashSet()) { bench.cell(it) }
        for (dx in -reach..reach) for (dz in -reach..reach) { val c = near + Cell(dx, dz); var d = hypot(c.x - x, c.z - z); if (d >= far) continue
            val (pins, body) = at(c); val holes = pins.map { bench.hole(it) }; if (holes.any { it == null }) continue
            if (holes.any { it in taken } || pins.any { it in hidden } || body.any { it in takenCells || it in hidden }) { why = "Something is already plugged in here"; continue }
            // A chip dropped a little off the groove is meant to bridge it.
            if (holes.size > 3 && shorted(part, names.zip(holes.filterNotNull()).toMap()) != null) d += 9f; if (d >= far) continue
            best = holes.filterNotNull(); far = d }
        // With no room the ghost still follows the finger, so it is clear what is being refused.
        val holes = best ?: return Spot(BbPart(part.id, emptyMap(), near.x, near.z), why)
        return Spot(BbPart(part.id, names.zip(holes).toMap()), warn = shorted(part, names.zip(holes).toMap()))
    }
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

    /** Moves one lead of a part with bendable leads, or gives the reason why not. */
    fun bend(b: BbPart, pad: String, to: Hole): Spot { val part = circuit.parts.getValue(b.part); val l = shape(part)?.legs as? Bent ?: return Spot(b, "These pins are stiff. Move the whole part instead"); val c = bench.cell(to)
        val other = b.leads.entries.firstOrNull { it.key != pad }?.value?.let { bench.cell(it) } ?: return Spot(b, "Place the part first"); val next = b.copy(leads = b.leads + (pad to to))
        val d = if (c == null) 99f else hypot((c.x - other.x).toFloat(), (c.z - other.z).toFloat())
        return Spot(next, when { c == null -> "There is no hole here"; d < 0.5f || bench.used[to].let { it != null && it != b.part.v } || c in every -> "This hole is taken"; d > l.max + 0.01f -> "The leads are not that long"; else -> null }, shorted(part, next.leads)) }

    /** The free hole or table terminal nearest to a point, for the end of a wire. */
    fun open(x: Float, z: Float, reach: Float = 0.9f, except: String? = null): Hole? {
        val near = Cell(x.roundToInt(), z.roundToInt())
        // A finger on a pin means that pin, never the strip next to it: the wire goes into the nearest free hole of the pin's own strip.
        bench.hole(near)?.takeIf { bench.used[it].let { u -> u != null && u != except } }?.let { return beside(it, except) }; val r = ceil(reach).toInt()
        val holes = (-r..r).flatMap { dx -> (-r..r).map { near + Cell(dx, it) } }.mapNotNull { c -> bench.hole(c)?.takeIf { (it !in bench.used || bench.used[it] == except) && c !in every }?.let { it to hypot(c.x - x, c.z - z) } }
        val posts = layout.parts.flatMap { b -> if (b.leads.values.firstOrNull()?.board?.startsWith(ON_TABLE) != true) emptyList() else b.leads.values.map { h -> val p = postAt(b, h)!!; h to hypot(p.x / PITCH - x, p.z / PITCH - z) * 0.6f } }
        return (holes + posts).filter { it.second <= reach }.minByOrNull { it.second }?.first
    }
    /** The free hole nearest to a taken one that is the same piece of metal. */
    fun beside(h: Hole, except: String? = null): Hole? { val b = layout.boards.firstOrNull { it.id == h.board } ?: return null; val s = b.strip(h); val c = b.cell(h)
        return b.type.rows.flatMap { r -> (1..b.type.columns).map { Hole(b.id, r, it) } }.filter { b.strip(it) == s && (it !in bench.used || bench.used[it] == except) && b.cell(it) !in every }.minByOrNull { val d = b.cell(it) - c; abs(d.x) + abs(d.z) } }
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

/** How a wire hangs: up out of the hole, over, and down again. Long wires rise higher and lean a little to one side, each its own way, so that they can be told apart. */
fun hang(a: V3, b: V3, id: String): List<V3> {
    val flat = V3(b.x - a.x, 0f, b.z - a.z); val l = flat.length; val h = id.hashCode(); val lean = ((h and 255) / 127.5f - 1f) * min(l * 0.09f, 7f); val vary = 1f + (h shr 8 and 255) / 255f * 0.35f
    val up = (2.4f + l * 0.17f).coerceAtMost(30f) * vary; val side = if (l < 0.1f) V3(1f, 0f, 0f) else V3(-flat.z / l, 0f, flat.x / l); val top = max(a.y, b.y)
    val p = V3(a.x, a.y + 2.2f, a.z); val q = V3(b.x, b.y + 2.2f, b.z); fun c(from: V3, k: Float) = V3(from.x + flat.x * k, top + up * 1.33f, from.z + flat.z * k) + side * (lean * 1.33f)
    val c1 = c(p, 0.12f); val c2 = c(q, -0.12f); val n = (8 + l / 8).toInt().coerceIn(10, 26)
    return listOf(a) + (0..n).map { i -> val t = i / n.toFloat(); val u = 1 - t; p * (u * u * u) + c1 * (3 * u * u * t) + c2 * (3 * u * t * t) + q * (t * t * t) } + b
}
