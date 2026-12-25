package bench.schematic

import bench.model.*
import java.util.PriorityQueue
import kotlin.math.*

/**
 * Draws by itself, on the main sheet: a wire that finds its way between two points, and whole circuits from a list of what is joined to what.
 * Nothing here decides what belongs together; that is told to it as sets of pins.
 */
class Sketch(private val lib: PartSource) {
    private val drawing = SchematicDrawing(lib); private val ed = Editor(lib); private val root = Sheet.ROOT
    private fun Project.sch(f: SchematicLayout.() -> SchematicLayout) = copy(schematic = schematic.f())
    private fun Project.fresh(prefix: String): String { val used = schematic.wires.mapTo(HashSet()) { it.id } + schematic.labels.map { it.id }; return generateSequence(used.size + 1) { it + 1 }.map { "$prefix$it" }.first { it !in used } }

    /** Notes where words are drawn, so that wires can keep away from them. */
    private class Words : Pen { val at = ArrayList<Box>()
        override fun line(p: DoubleArray, ink: Ink, width: Double, fill: Boolean) {}
        override fun circle(x: Double, y: Double, r: Double, ink: Ink, width: Double, fill: Boolean) {}
        override fun arc(x: Double, y: Double, r: Double, start: Double, sweep: Double, ink: Ink, width: Double) {}
        override fun text(x: Double, y: Double, s: String, ink: Ink, size: Double, align: Int, bar: Boolean) { if (s.isBlank() || ink == Ink.PIN) return; val w = s.length * 0.62 * size; val x0 = if (align < 0) x else if (align > 0) x - w else x - w / 2; at += Box(x0, y - size * 0.6, x0 + w, y + size * 0.6) } }

    /** The sheet as a wire sees it. */
    private inner class Field(val p: Project) { val map = netMap(p.circuit, p.schematic, lib); val nets = map.first; val at = map.second[root].orEmpty(); val pins = pinPositions(p.circuit, p.schematic, lib, root); val where = pins.groupBy({ it.first }, { it.second }); val taken = pins.mapTo(HashSet()) { it.second }
        val wires = p.schematic.wires.filter { it.sheet == root }; val labels = p.schematic.labels.filter { it.sheet == root }
        /** Which net lies on a point, going sideways and going up. */ val flat = HashMap<Pt, NetId>(); val tall = HashMap<Pt, NetId>()
        init { for (w in wires) { val n = at.getValue(w.a); val m = if (w.a.y == w.b.y) flat else tall; for (x in min(w.a.x, w.b.x)..max(w.a.x, w.b.x)) for (y in min(w.a.y, w.b.y)..max(w.a.y, w.b.y)) m[Pt(x, y)] = n } }
        val bodies = p.schematic.symbols.filter { it.sheet == root }.map { drawing.box(p, it) }; val words = Words().also { drawing.draw(p.copy(schematic = p.schematic.copy(labels = emptyList())), root, it, controls = true) }.at + labels.map { drawing.labelBox(it) }
        private val dear = HashMap<Pt, Int>().also { m -> fun put(b: Box, c: Int) { for (x in ceil(b.x0).toInt()..floor(b.x1).toInt()) for (y in ceil(b.y0).toInt()..floor(b.y1).toInt()) m.merge(Pt(x, y), c, ::max) }
            bodies.forEach { put(it.grow(1.0), 1); put(it, 3); put(it.grow(-0.5), 40) }; words.forEach { put(it, 6) } }
        private val all = (bodies + wires.map { Box(min(it.a.x, it.b.x).toDouble(), min(it.a.y, it.b.y).toDouble(), max(it.a.x, it.b.x).toDouble(), max(it.a.y, it.b.y).toDouble()) } + labels.map { Box(it.at.x.toDouble(), it.at.y.toDouble(), it.at.x.toDouble(), it.at.y.toDouble()) }).reduceOrNull(Box::plus) ?: Box(0.0, 0.0, 0.0, 0.0)
        private val x0 = floor(all.x0).toInt() - 12; private val y0 = floor(all.y0).toInt() - 12; private val w = ceil(all.x1).toInt() + 12 - x0; private val h = ceil(all.y1).toInt() + 12 - y0
        /** Every point of a net. */ fun points(n: Set<NetId>): Set<Pt> = HashSet<Pt>().also { s -> at.forEach { (q, k) -> if (k in n) s += q }; flat.forEach { (q, k) -> if (k in n) s += q }; tall.forEach { (q, k) -> if (k in n) s += q } }
        fun net(pin: PinRef) = where[pin]?.firstOrNull()?.let(at::getValue)

        /** The cheapest way from any of [from] to a point that [goal] gives a price. It crosses wires of other nets only straight, and touches nothing of them. */
        fun way(from: Set<Pt>, own: Set<NetId>, limit: Int, goal: (Pt, Int) -> Int?): List<Pt>? { val cost = IntArray(w * h * 4) { Int.MAX_VALUE }; val back = IntArray(w * h * 4) { -1 }; val todo = PriorityQueue<Long>(); fun id(q: Pt, d: Int) = ((q.y - y0) * w + q.x - x0) * 4 + d
            fun pt(i: Int) = Pt(i / 4 % w + x0, i / 4 / w + y0)
            fun other(m: Map<Pt, NetId>, q: Pt) = m[q]?.let { it !in own } == true
                var best = limit; var end = -1; fun look(q: Pt, i: Int, c: Int) { if (c < best && !(other(flat, q) || other(tall, q))) goal(q, if (back[i] < 0) -1 else i % 4)?.let { if (c + it < best) { best = c + it; end = i } } }
            for (q in from) { for (d in 0..3) { cost[id(q, d)] = 0; todo += id(q, d).toLong() }; look(q, id(q, 0), 0) }
            while (todo.isNotEmpty()) { val e = todo.poll(); val c = (e ushr 32).toInt(); val i = e.toInt(); if (c > cost[i]) continue; if (c >= best) break; val q = pt(i); val dir = i % 4; val crossing = other(flat, q) || other(tall, q); val start = back[i] < 0
                for (d in 0..3) { if ((d + 2) % 4 == dir && !start || crossing && d != dir) continue; val n = q + STEPS[d]; if (n.x < x0 || n.y < y0 || n.x >= x0 + w || n.y >= y0 + h || at[n]?.let { it !in own } == true) continue; val a = other(flat, n); val b = other(tall, n); if (if (d % 2 == 0) a else b) continue
                    val k = c + 1 + (if (d != dir && !start) 3 else 0) + (if (a || b) 4 else 0) + (dear[n] ?: 0); val j = id(n, d); if (k >= cost[j] || k >= best) continue; cost[j] = k; back[j] = i; todo += (k.toLong() shl 32) or j.toLong(); look(n, j, k) } }
            if (end < 0) return null; val path = generateSequence(end) { back[it].takeIf { b -> b >= 0 } }.map(::pt).toList().asReversed(); return path.filterIndexed { i, q -> i == 0 || i == path.lastIndex || (q - path[i - 1]) != (path[i + 1] - q) } }
        /** Is there room for a sign at [q]? */
        fun room(b: Box, own: Set<NetId>) = bodies.none(b::meets) && words.none(b::meets) && b.grow(0.9).let { g -> pins.none { (_, q) -> at[q] !in own && (q.x.toDouble() to q.y.toDouble()) in g } } && (flat.keys + tall.keys).none { (it.x.toDouble() to it.y.toDouble()) in b }
        fun named(n: Set<NetId>) = labels.filter { at[it.at] in n }
    }
    private fun lay(p: Project, path: List<Pt>) = path.zipWithNext().filter { it.first != it.second }.fold(p) { q, (a, b) -> q.sch { copy(wires = wires + Wire(q.fresh("w"), root, a, b)) } }

    /** Joins pins that are drawn but apart: with a wire, or with a sign where the way is too long or the net has one already. */
    fun connect(p: Project, pins: Set<PinRef>): Project { var q = p; repeat(pins.size + 1) { val f = Field(q); val groups = pins.mapNotNull(f::net).distinct(); if (groups.size < 2) return q; val sign = f.named(groups.toSet()).minByOrNull { it.kind != LabelKind.GROUND && it.kind != LabelKind.POWER }
            if (sign != null && (sign.kind == LabelKind.GROUND || sign.kind == LabelKind.POWER)) return signs(q, pins, sign.name, sign.kind)
            val from = groups.minBy { n -> f.nets.getValue(n).pins.size }; val rest = groups.toSet() - from; val goals = f.points(rest); /* Where two wires only cross they are not joined, so that is no place to start. */ val path = f.way(f.points(setOf(from)) - goals, groups.toSet(), FAR) { a, _ -> if (a in goals) 0 else null }
            q = if (path != null) lay(q, path) else return signs(q, pins, sign?.name ?: free(q, "N"), sign?.kind?.takeIf { it != LabelKind.PORT } ?: LabelKind.NET) }; return q }
    /** Joins pins and calls the net by a name. */
    fun tie(p: Project, name: String, pins: Set<PinRef>): Project { val q = connect(p, pins); val f = Field(q); val nets = pins.mapNotNull(f::net).toSet(); return if (nets.size == 1 && f.named(nets).isEmpty()) signs(q, setOf(pins.first()), name, LabelKind.NET) else connect(signs(p, setOf(pins.first()), name, LabelKind.NET), pins) }
    private fun free(p: Project, stem: String): String { val used = p.schematic.labels.mapTo(HashSet()) { it.name.lowercase() } + p.circuit.nets.values.map { it.name.lowercase() }; return generateSequence(1) { it + 1 }.map { "$stem$it" }.first { it.lowercase() !in used } }
    /** Gives every separate piece of a net a sign with the same name, or a short wire to one nearby. */
    fun signs(p: Project, pins: Set<PinRef>, name: String, kind: LabelKind): Project { var q = p
        for (pin in pins) { val f = Field(q); val n = f.net(pin) ?: continue; val net = NetId("${root.v}/$name"); if (n == net) continue; val own = setOf(n, net); val there = f.points(setOf(net)); val rots = if (kind == LabelKind.NET) listOf(0, 2) else listOf(0)
            fun box(at: Pt, rot: Int) = drawing.labelBox(Label("", root, at, name, kind, rot)).let { b -> when (kind) { LabelKind.GROUND -> Box(b.x0, at.y + 0.2, b.x1, b.y1); LabelKind.POWER -> Box(b.x0, b.y0, b.x1, at.y - 0.2); else -> Box(b.x0, b.y0, b.x1, at.y - 0.1) } }
            fun turn(at: Pt) = rots.firstOrNull { f.room(box(at, it), own) }
            val path = f.way(f.points(setOf(n)) - there, own, 60) { a, d -> /* Not back over the wire that leads to it. */ if (a in there) 0 else if (!(kind == LabelKind.GROUND && d == 3 || kind == LabelKind.POWER && d == 1) && turn(a) != null) 6 else null }; val end = path?.lastOrNull() ?: f.where.getValue(pin).first(); if (path != null) q = lay(q, path)
            if (end !in there) q = q.sch { copy(labels = labels + Label(q.fresh("l"), root, end, name, kind, turn(end) ?: 0)) } }
        return q }

    /** Frees a pin from everything it is joined to, back to the nearest branch. Null when another pin sits right on it. */
    fun detach(p: Project, pin: PinRef): Project? { val f = Field(p); val at = f.where[pin]?.firstOrNull() ?: return null; if (f.pins.count { it.second == at } > 1) return null; val net = f.at.getValue(at); val here = f.wires.filter { f.at[it.a] == net }; val nodes = f.at.filterValues { it == net }.keys; val kept = f.labels.filter { it.at != at }.mapTo(HashSet()) { it.at }
        val legs = here.flatMap { w -> nodes.filter(w::contains).sortedBy { abs(it.x - w.a.x) + abs(it.y - w.a.y) }.zipWithNext() }.mapTo(LinkedHashSet()) { (a, b) -> setOf(a, b) }; val gone = HashSet<Set<Pt>>()
        for (leg in legs.filter { at in it }) { gone += leg; var end = (leg - at).single(); while (end !in f.taken && end !in kept) { val on = legs.filter { end in it && it !in gone }; if (on.size != 1) break; gone += on[0]; end = (on[0] - end).single() } }
        var q = p.sch { copy(wires = wires - here.toSet(), labels = labels.filter { it.sheet != root || it.at != at }) }; for (l in legs - gone) { val (a, b) = l.toList(); q = lay(q, listOf(a, b)) }; return ed.tidy(q, root) }
    /** Draws each of [pieces] apart from the others. They are parts of one net now; whatever else is on it stays with the largest. */
    fun separate(p: Project, pieces: List<Set<PinRef>>): Project? { val f = Field(p); val main = pieces.maxBy { it.size }; val others = pieces.filter { it !== main }; val nets = pieces.flatten().mapNotNull(f::net).toSet(); val rest = nets.flatMap { f.nets.getValue(it).pins }.toSet() - others.flatten().toSet()
        val q = others.flatten().fold(p) { q, pin -> detach(q, pin) ?: return null }; return ed.tidy((others + listOf(rest)).fold(q, ::connect), root) }

    private class Node(val part: PartId, val unit: Int, val u: SymbolUnit, val nets: Map<TerminalId, Int>) { var depth = -1; lateinit var at: Placement }
    /** Draws [parts], which have no symbol yet, and joins them as in [want]; pins that are drawn already may be in there too. Signals run from left to right, starting at a source. */
    fun draw(start: Project, parts: List<PartId>, want: List<Set<PinRef>>): Project { val of = HashMap<PinRef, Int>(); want.forEachIndexed { i, s -> if (s.size > 1) s.forEach { of[it] = i } }; val empty = start.schematic.symbols.none { it.sheet == root }
        val nodes = parts.flatMap { id -> val part = start.circuit.parts.getValue(id); lib.of(start.circuit, part)?.units.orEmpty().mapIndexed { i, u -> Node(id, i, u, u.pins.mapNotNull { q -> of[PinRef(id, q.t)]?.let { q.t to it } }.toMap()) } }; if (nodes.isEmpty()) return want.fold(start, ::connect)
        fun source(n: Node) = start.circuit.parts.getValue(n.part).definition.v in SOURCES
            val drawn = Field(start); val old = want.map { s -> s.mapNotNull(drawn::net).toSet() }
        // Where 0 V is: where it is drawn already, else at the minus of the first source, else at the pins that are called so.
        val ground = old.indexOfFirst { NetId("${root.v}/$GROUND") in it }.takeIf { it >= 0 } ?: if (!empty) -1 else nodes.filter(::source).sortedBy { start.circuit.parts.getValue(it.part).refDes }.firstNotNullOfOrNull { it.nets[TerminalId("-")] }
            ?: want.indices.maxByOrNull { i -> want[i].count { it.terminal.v.uppercase() in GROUNDS } }?.takeIf { i -> want[i].size > 1 && want[i].any { it.terminal.v.uppercase() in GROUNDS } } ?: -1
        val power = if (empty) nodes.filter { source(it) && it.nets[TerminalId("-")] == ground }.mapNotNull { it.nets[TerminalId("+")] }.distinct().filter { want[it].size > 3 && it != ground } else want.indices.filter { i -> i != ground && drawn.named(old[i]).any { it.kind == LabelKind.POWER } }
        fun hub(i: Int) = i == ground || i in power
            val on = HashMap<Int, ArrayList<Node>>(); nodes.forEach { n -> n.nets.values.toSet().forEach { on.getOrPut(it) { ArrayList() } += n } }
        // How many steps a part is away from the source.
        val level = HashMap<Int, Int>(); var next = 0; for (first in nodes.sortedWith(compareBy({ !source(it) }, { -it.nets.size }))) { if (first.depth >= 0) continue; first.depth = next; val todo = ArrayDeque(listOf(first)); while (todo.isNotEmpty()) { val n = todo.removeFirst(); next = max(next, n.depth); for (i in n.nets.values) if (!hub(i) && i !in level) { level[i] = n.depth; for (o in on.getValue(i)) if (o.depth < 0) { o.depth = n.depth + 1; todo += o } } }
            // What hangs only on ground and supply stands side by side; every other island starts a column of its own.
            next += if (first.nets.values.all(::hub)) 0 else 1 }
        val box = drawing.extents(start, root); var left = if (empty || box == null) 0 else ceil(box.x1).toInt() + 9; val top = if (empty || box == null) 0 else floor(box.y0).toInt() + 4; val height = HashMap<Int, Int>(); var p = start
        for (d in 0..nodes.maxOf { it.depth }) { val here = nodes.filter { it.depth == d }; if (here.isEmpty()) continue; val full = ArrayList<Box>(); var right = left
            for (n in here) n.at = turned(n, ::source) { i, _ -> if (i == ground) DOWN else if (i in power) UP else if ((level[i] ?: 0) < d) LEFT else RIGHT }
            fun wish(n: Node) = n.u.pins.mapNotNull { q -> n.nets[q.t]?.let(height::get)?.let { it - n.at.apply(Pt(q.x, q.y)).y } }.let { if (it.isEmpty()) null else it.sorted()[it.size / 2] }
            for (n in here.sortedBy { wish(it) ?: Int.MAX_VALUE }) { val s = SchSymbol(n.part, n.unit, root, n.at); val alone = p.copy(schematic = SchematicLayout(symbols = listOf(s))); val b = Words().also { drawing.draw(alone, root, it, controls = true) }.at.fold(drawing.box(alone, s), Box::plus).let { Box(it.x0 - 1, it.y0 - 3, it.x1 + 1, it.y1 + 3) }
                val x = left - floor(b.x0).toInt(); val y0 = wish(n) ?: top; fun shifted(y: Int) = Box(b.x0 + x, b.y0 + y, b.x1 + x, b.y1 + y)
                    val y = generateSequence(0) { if (it > 0) -it else -it + 1 }.map { y0 + it }.first { k -> val m = shifted(k); full.none(m::meets) }
                full += shifted(y); right = max(right, ceil(b.x1 + x).toInt()); n.at = n.at.copy(at = Pt(x, y)); p = p.sch { copy(symbols = symbols + s.copy(place = n.at)) }; n.u.pins.forEach { q -> n.nets[q.t]?.let { i -> height.putIfAbsent(i, n.at.apply(Pt(q.x, q.y)).y) } } }
            left = right + 5 + here.flatMap { it.nets.values }.toSet().count { !hub(it) } }
        if (ground >= 0) p = signs(p, want[ground], GROUND, LabelKind.GROUND); for ((k, i) in power.withIndex()) p = drawn.named(old[i]).firstOrNull { it.kind == LabelKind.POWER }.let { signs(p, want[i], it?.name ?: if (k == 0) "VCC" else "VCC${k + 1}", LabelKind.POWER) }
        val f = Field(p); fun span(s: Set<PinRef>): Int { val a = s.mapNotNull { f.where[it]?.first() }; return if (a.isEmpty()) 0 else a.maxOf { it.x } - a.minOf { it.x } + a.maxOf { it.y } - a.minOf { it.y } }
        return ed.tidy(want.indices.filter { !hub(it) && want[it].size > 1 }.sortedBy { span(want[it]) }.fold(p) { q, i -> connect(q, want[i]) }, root) }
    /** The way round in which most pins point where they are wanted. Only parts with two pins turn; amplifiers and transistors are read best as they are. */
    private fun turned(n: Node, source: (Node) -> Boolean, want: (Int, TerminalId) -> Pt): Placement { val c = drawing.bounds(n.u); if (n.u.pins.any { it.name.isNotEmpty() } || n.u.pins.size != 2 || source(n)) return Placement(Pt(0, 0))
        return (0..3).map { Placement(Pt(0, 0), it) }.minBy { w -> n.u.pins.sumOf { q -> val i = n.nets[q.t] ?: return@sumOf 0.0; val a = w.apply(Pt(q.x, q.y)); val m = drawing.place(c, w); val out = if (abs(a.x - m.cx) * m.h > abs(a.y - m.cy) * m.w) (if (a.x > m.cx) RIGHT else LEFT) else if (a.y > m.cy) DOWN else UP; val t = want(i, q.t); (if (t == UP || t == DOWN) 3.0 else 1.0) * (1 - out.x * t.x - out.y * t.y) } + 0.1 * w.rot } }

    private companion object { val STEPS = listOf(Pt(1, 0), Pt(0, 1), Pt(-1, 0), Pt(0, -1)); val RIGHT = STEPS[0]; val DOWN = STEPS[1]; val LEFT = STEPS[2]; val UP = STEPS[3]
        /** Beyond this a sign is easier to read than a wire. */ const val FAR = 220
        val GROUNDS = setOf("GND", "VSS", "0", "V-", "VEE", "GND1", "AGND", "DGND") }
}
