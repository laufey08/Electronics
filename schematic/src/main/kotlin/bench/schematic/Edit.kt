package bench.schematic

import bench.model.*
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** Anything on the sheet that can be selected. */
sealed interface Item {
    data class Sym(val part: PartId, val unit: Int) : Item
    data class W(val id: String) : Item
    data class L(val id: String) : Item
    data class D(val id: String) : Item
    data class B(val id: String) : Item
}

private fun crosses(w: Wire, b: Box) = maxOf(w.a.x, w.b.x) > b.x0 && minOf(w.a.x, w.b.x) < b.x1 && maxOf(w.a.y, w.b.y) > b.y0 && minOf(w.a.y, w.b.y) < b.y1

/** Every edit is a plain function from one project to the next, so undo, tests and the screen all share it. */
class Editor(private val lib: PartSource) {
    private fun Project.sch(f: SchematicLayout.() -> SchematicLayout) = copy(schematic = schematic.f())
    fun nets(p: Project) = p.withNets(lib)

    private fun freeId(p: Project, prefix: String): String {
        val used = with(p.schematic) { wires.map { it.id } + labels.map { it.id } + directives.map { it.id } + buses.map { it.id } }.toHashSet()
        return generateSequence(used.size + 1) { it + 1 }.map { "$prefix$it" }.first { it !in used }
    }
    private fun freePart(p: Project): PartId = generateSequence(p.circuit.parts.size + 1) { it + 1 }.map { PartId("p$it") }.first { it !in p.circuit.parts }
    fun freeRef(p: Project, prefix: String): String {
        val used = p.circuit.parts.values.mapTo(HashSet()) { it.refDes.lowercase() }
        return generateSequence(1) { it + 1 }.map { "$prefix$it" }.first { it.lowercase() !in used }
    }

    /** Adds a part. All its units are drawn: extra ones (the second half of a dual op-amp, the power pins) go in a row to the right. */
    fun place(p: Project, def: PartDefId, at: Placement, sheet: SheetId = Sheet.ROOT, values: Map<String, String> = emptyMap(), ref: String? = null): Pair<Project, PartId> {
        val id = freePart(p)
        val part0 = Part(id, "", def, sheet, values)
        val d = lib.of(p.circuit, part0) ?: error("Unknown part ${def.v}")
        val part = part0.copy(refDes = ref ?: freeRef(p, d.prefix))
        var x = 0
        val syms = d.units.mapIndexed { i, u ->
            val w = extent(u); if (i > 0) x += w / 2 + 2
            SchSymbol(id, i, sheet, at.copy(at = at.at + Pt(x, 0))).also { x += w / 2 + 2 }
        }
        return over(cut(p.copy(circuit = p.circuit.copy(parts = p.circuit.parts + (id to part))).sch { copy(symbols = symbols + syms) }, sheet), sheet, syms) to id
    }
    private fun extent(u: SymbolUnit) = (u.pins.maxOfOrNull { abs(it.x) } ?: 2) * 2

    fun setPart(p: Project, id: PartId, f: (Part) -> Part) = p.circuit.parts[id]?.let { p.copy(circuit = p.circuit.copy(parts = p.circuit.parts + (id to f(it)))) } ?: p
    fun setValue(p: Project, id: PartId, key: String, value: String) = setPart(p, id) { it.copy(values = it.values + (key to value)) }

    /** Right-angle path. The first leg goes sideways when [sideways], else up or down. */
    fun route(a: Pt, b: Pt, sideways: Boolean): List<Pt> = if (a.x == b.x || a.y == b.y) listOf(a, b) else listOf(a, if (sideways) Pt(b.x, a.y) else Pt(a.x, b.y), b)

    /** A wire that meets a part joins its pins and never lies over it. */
    fun wire(p: Project, drawn: List<Pt>, sheet: SheetId = Sheet.ROOT): Project { val old = p.schematic.wires.toSet()
        val q = cut(around(p, drawn, sheet).zipWithNext().filter { it.first != it.second }.fold(p) { q, (a, b) -> q.sch { copy(wires = wires + Wire(freeId(q, "w"), sheet, a, b)) } }, sheet)
        return tidy(over(q, sheet, q.schematic.symbols.filter { it.sheet == sheet }, q.schematic.wires.filter { it !in old }.mapTo(HashSet()) { it.id }), sheet) }
    fun bus(p: Project, path: List<Pt>, sheet: SheetId = Sheet.ROOT): Project = path.zipWithNext().filter { it.first != it.second }.fold(p) { q, (a, b) -> q.sch { copy(buses = buses + BusLine(freeId(q, "b"), sheet, a, b)) } }
    fun label(p: Project, at: Pt, name: String, kind: LabelKind, sheet: SheetId = Sheet.ROOT, rot: Int = 0): Project {
        val q = p.sch { copy(labels = labels + Label(freeId(p, "l"), sheet, at, name, kind, rot)) }
        return if (kind == LabelKind.PORT) syncPorts(q, sheet) else q
    }
    fun renameLabel(p: Project, id: String, name: String): Project {
        val l = p.schematic.labels.firstOrNull { it.id == id } ?: return p
        val q = p.sch { copy(labels = labels.map { if (it.id == id) it.copy(name = name) else it }) }; if (l.kind != LabelKind.PORT) return q
        // Rename in place, so that the pin stays where its wire is.
        val others = q.schematic.labels.any { it.sheet == l.sheet && it.kind == LabelKind.PORT && it.name == l.name }; val s = q.circuit.sheets.getValue(l.sheet)
        return syncPorts(if (others || name in s.ports) q else q.copy(circuit = q.circuit.copy(sheets = q.circuit.sheets + (l.sheet to s.copy(ports = s.ports.map { if (it == l.name) name else it })))), l.sheet)
    }
    fun directive(p: Project, at: Pt, text: String, sheet: SheetId = Sheet.ROOT) = p.sch { copy(directives = directives + Directive(freeId(p, "d"), sheet, at, text)) }
    fun setDirective(p: Project, id: String, text: String) = p.sch { copy(directives = if (text.isBlank()) directives.filter { it.id != id } else directives.map { if (it.id == id) it.copy(text = text) else it }) }

    /** A sheet's connections to the outside are its port labels. Each keeps its place: a removed port leaves a gap (""), which the next new one fills, so no other pin moves away from its wire. */
    private fun syncPorts(p: Project, sheet: SheetId): Project {
        val s = p.circuit.sheets[sheet] ?: return p
        val now = p.schematic.labels.filter { it.sheet == sheet && it.kind == LabelKind.PORT }.map { it.name }.distinct()
        val ports = s.ports.map { if (it in now) it else "" }.toMutableList()
        for (n in now) if (n !in ports) { val gap = ports.indexOf(""); if (gap >= 0) ports[gap] = n else ports += n }
        while (ports.lastOrNull() == "") ports.removeAt(ports.lastIndex)
        return p.copy(circuit = p.circuit.copy(sheets = p.circuit.sheets + (sheet to s.copy(ports = ports))))
    }
    fun addSheet(p: Project, name: String): Pair<Project, SheetId> {
        val id = generateSequence(1) { it + 1 }.map { SheetId("s$it") }.first { it !in p.circuit.sheets }
        return p.copy(circuit = p.circuit.copy(sheets = p.circuit.sheets + (id to Sheet(id, name)))) to id
    }

    private fun pins(p: Project, syms: Collection<SchSymbol>) = syms.flatMapTo(LinkedHashSet()) { s ->
        val d = p.circuit.parts[s.part]?.let { lib.of(p.circuit, it) }; d?.units?.getOrNull(s.unit)?.pins.orEmpty().map { s.place.apply(Pt(it.x, it.y)) } }

    /** Moves the selection. Wires that end on a moved pin or label stretch along, staying square. */
    fun move(p: Project, sel: Set<Item>, by: Pt, sheet: SheetId): Project = if (by == Pt(0, 0)) p else transform(p, sel, sheet) { it.copy(at = it.at + by) }
    /** True when an edit brought together what was separate before. */
    fun joined(before: Project, after: Project): Boolean { val was = HashMap<PinRef, NetId>(); nets(before).circuit.nets.values.filter { it.pins.size > 1 }.forEach { n -> n.pins.forEach { was[it] = n.id } }
        return nets(after).circuit.nets.values.any { n -> n.pins.mapNotNull(was::get).toSet().size > 1 } }
    fun rotate(p: Project, sel: Set<Item>, sheet: SheetId): Project { val c = centre(p, sel) ?: return p
        return transform(p, sel, sheet) { Placement(c + turn(it.at - c), it.rot + 1, it.mirror) } }
    fun mirror(p: Project, sel: Set<Item>, sheet: SheetId): Project { val c = centre(p, sel) ?: return p
        return transform(p, sel, sheet) { Placement(Pt(2 * c.x - it.at.x, it.at.y), -it.rot, !it.mirror) } }
    private fun turn(d: Pt) = Pt(-d.y, d.x)

    fun centre(p: Project, sel: Set<Item>): Pt? {
        val pts = with(p.schematic) { symbols.filter { Item.Sym(it.part, it.unit) in sel }.map { it.place.at } + wires.filter { Item.W(it.id) in sel }.flatMap { listOf(it.a, it.b) } + labels.filter { Item.L(it.id) in sel }.map { it.at } + directives.filter { Item.D(it.id) in sel }.map { it.at } + buses.filter { Item.B(it.id) in sel }.flatMap { listOf(it.a, it.b) } }
        // A single symbol turns about its own origin, so four turns bring it back exactly.
        return if (pts.isEmpty()) null else if (pts.size == 1) pts[0] else Pt((pts.minOf { it.x } + pts.maxOf { it.x }).floorDiv(2), (pts.minOf { it.y } + pts.maxOf { it.y }).floorDiv(2))
    }

    private fun transform(drawn: Project, sel: Set<Item>, sheet: SheetId, f: (Placement) -> Placement): Project {
        val p = cut(drawn, sheet)
        fun g(a: Pt) = f(Placement(a)).at
        val s = p.schematic
        val moving = s.symbols.filter { it.sheet == sheet && Item.Sym(it.part, it.unit) in sel }
        val moved = HashMap<Pt, Pt>()
        for (m in moving) { val u = p.circuit.parts[m.part]?.let { lib.of(p.circuit, it) }?.units?.getOrNull(m.unit) ?: continue
            for (q in u.pins) moved[m.place.apply(Pt(q.x, q.y))] = f(m.place).apply(Pt(q.x, q.y)) }
        s.labels.filter { it.sheet == sheet && Item.L(it.id) in sel }.forEach { moved.putIfAbsent(it.at, g(it.at)) }
        val picked = s.wires.filter { it.sheet == sheet && Item.W(it.id) in sel }; val others = s.wires.filter { it.sheet == sheet && Item.W(it.id) !in sel }
        val still = pins(p, s.symbols.filter { it.sheet == sheet && it !in moving }) + s.labels.filter { it.sheet == sheet && Item.L(it.id) !in sel }.map { it.at }
        for (w in picked) { moved.putIfAbsent(w.a, g(w.a)); moved.putIfAbsent(w.b, g(w.b))
            (still + others.flatMap { listOf(it.a, it.b) }).filter { w.contains(it) }.forEach { moved.putIfAbsent(it, g(it)) } }
        val joints = still + others.flatMap { listOf(it.a, it.b) } + moved.keys
        var n = p
        val wires = ArrayList<Wire>(); val extra = ArrayList<Pair<Pt, Pt>>()
        val (nets, at0) = netMap(p.circuit, s, lib); val net = at0[sheet].orEmpty(); val after = p.sch { copy(symbols = symbols.map { if (it in moving) it.copy(place = f(it.place)) else it }) }; val way = Way(boxes(after, sheet), gaps(after, sheet))
        for (m in s.symbols) if (m.sheet == sheet) for (q in drawing.unit(p, m)?.pins.orEmpty()) { val at = m.place.apply(Pt(q.x, q.y)); way.points += (if (m in moving) moved.getValue(at) else at) to net[at] }
        for (l in s.labels) if (l.sheet == sheet) way.points += (if (Item.L(l.id) in sel) g(l.at) else l.at) to net[l.at]
        val left = moved.filter { (from, to) -> from != to && (from in still || others.any { from != it.a && from != it.b && it.contains(from) }) }; left.keys.forEach { way.points += it to net[it] }
        for (w in s.wires) if (w.sheet == sheet) { if (Item.W(w.id) in sel) way.lines += w.copy(a = g(w.a), b = g(w.b)) to net[w.a] else if ((w.a !in moved || w.a in still) && (w.b !in moved || w.b in still)) way.lines += w to net[w.a] else for (e in listOf(w.a, w.b)) if (e !in moved || e in still) way.points += e to net[e] }
        for (w in s.wires) {
            if (w.sheet != sheet) { wires += w; continue }
            if (Item.W(w.id) in sel) { wires += w.copy(a = g(w.a), b = g(w.b)); continue }
            // An end that also touches a part that stays put must stay with it.
            val a = moved[w.a]?.takeIf { w.a !in still } ?: w.a; val b = moved[w.b]?.takeIf { w.b !in still } ?: w.b
            // Whatever joined the middle of this wire must still reach it, even if the wire has shrunk past the joint.
            fun keepJoints(vararg now: Wire) { if (a == w.a && b == w.b) return
                for (q in joints) if (q != w.a && q != w.b && w.contains(q) && now.none { it.contains(q) }) way.lay(route(q, if (b == w.b) b else a, true), net[w.a]).zipWithNext().forEach { extra += it } }
            if (a == w.a && b == w.b) { wires += w; continue }
            // The half at the moving end takes the bend, so the rest of the drawing stays put.
            val flat = w.a.y == w.b.y; val aMoved = a != w.a
            val corner = if (flat == aMoved) Pt(a.x, b.y) else Pt(b.x, a.y)
            val path = way.lay(if (a.x == b.x || a.y == b.y) listOf(a, b) else listOf(a, corner, b), net[w.a]).zipWithNext()
            path.firstOrNull()?.let { (x, y) -> wires += w.copy(a = x, b = y) }; extra += path.drop(1)
            keepJoints(*path.map { (x, y) -> w.copy(a = x, b = y) }.toTypedArray())
        }
        // Things that touched directly (two pins, a pin on a ground symbol, a pin on the middle of a wire) get a wire when one moves away.
        for ((from, to) in left) way.lay(route(from, to, from.y == to.y), net[from]).zipWithNext().forEach { extra += it }
        n = n.sch { copy(
            symbols = symbols.map { if (it.sheet == sheet && Item.Sym(it.part, it.unit) in sel) it.copy(place = f(it.place)) else it }, wires = wires,
            labels = labels.map { if (it.sheet == sheet && Item.L(it.id) in sel) f(Placement(it.at, it.rot)).let { q -> it.copy(at = q.at, rot = q.rot.mod(4)) } else it },
            directives = directives.map { if (it.sheet == sheet && Item.D(it.id) in sel) it.copy(at = g(it.at)) else it },
            buses = buses.map { if (it.sheet == sheet && Item.B(it.id) in sel) it.copy(a = g(it.a), b = g(it.b)) else it }) }
        extra.filter { it.first != it.second }.forEach { (a, b) -> n = n.sch { copy(wires = this.wires + Wire(freeId(n, "w"), sheet, a, b)) } }
        // No room for a wire: join the ends by name instead of letting it touch something.
        for ((q, id) in way.apart.distinct()) { val name = nets.getValue(id).name; if (n.schematic.labels.none { it.sheet == sheet && it.at == q }) n = label(n, q, name, if (name == GROUND) LabelKind.GROUND else LabelKind.NET, sheet) }
        val now = tidy(cut(n, sheet), sheet)
        return over(now, sheet, now.schematic.symbols.filter { it.sheet == sheet && Item.Sym(it.part, it.unit) in sel })
    }

    private val drawing = SchematicDrawing(lib)
    private fun boxes(p: Project, sheet: SheetId) = p.schematic.symbols.filter { it.sheet == sheet }.map { drawing.box(p, it) }

    /** Finds a way for a wire that touches nothing of another net, because a pin or wire end that lies on a wire is connected to it. [points] and [lines] are what is already there, with their nets. */
    private class Way(private val boxes: List<Box>, private val gaps: List<Pair<Pt, Pt>>, private val solid: List<Box> = emptyList()) {
        val points = ArrayList<Pair<Pt, NetId?>>(); val lines = ArrayList<Pair<Wire, NetId?>>()
        private fun legs(path: List<Pt>) = path.zipWithNext().map { (a, b) -> Wire("", Sheet.ROOT, a, b) }
        private fun clear(path: List<Pt>, own: Set<NetId?>): Boolean { val legs = legs(path); val inner = path.subList(1, path.size - 1); fun hit(q: Pt) = q != path.first() && q != path.last() && legs.any { it.contains(q) }
            return legs.none { l -> solid.any { crosses(l, it) } } && legs.none { l -> gaps.any { (u, v) -> l.contains(u) && l.contains(v) } } && points.none { (q, n) -> n !in own && hit(q) } && lines.none { (l, n) -> n !in own && (hit(l.a) || hit(l.b) || inner.any(l::contains)) } }
        private fun open(path: List<Pt>) = legs(path).none { l -> boxes.any { crosses(l, it) } }
        fun choose(path: List<Pt>, own: Set<NetId?>): List<Pt>? { val a = path.first(); val b = path.last(); if (a == b || clear(path, own)) return path
            val area = Box(minOf(a.x, b.x) - 4.0, minOf(a.y, b.y) - 4.0, maxOf(a.x, b.x) + 4.0, maxOf(a.y, b.y) + 4.0); val here = boxes.filter(area::meets)
            fun near(from: Int, to: Int, edges: List<Double>) = ((-4..4).flatMap { listOf(from + it, to + it) } + edges.map { it.toInt() }).distinct()
            val xs = near(a.x, b.x, here.flatMap { listOf(it.x0 - 2, it.x1 + 2) }); val ys = near(a.y, b.y, here.flatMap { listOf(it.y0 - 2, it.y1 + 2) })
            fun best(all: List<List<Pt>>) = all.map { l -> l.filterIndexed { i, q -> i == 0 || q != l[i - 1] } }.sortedBy { l -> l.zipWithNext().sumOf { (u, v) -> abs(u.x - v.x) + abs(u.y - v.y) } + 2 * l.size }.filter { clear(it, own) }
            // Around one side first; only if that fails, right around a part.
            val ok = best(xs.map { listOf(a, Pt(it, a.y), Pt(it, b.y), b) } + ys.map { listOf(a, Pt(a.x, it), Pt(b.x, it), b) }).ifEmpty { best((-4..4).flatMap { u -> (-4..4).flatMap { v ->
                ys.map { listOf(a, Pt(a.x + u, a.y), Pt(a.x + u, it), Pt(b.x + v, it), Pt(b.x + v, b.y), b) } + xs.map { listOf(a, Pt(a.x, a.y + u), Pt(it, a.y + u), Pt(it, b.y + v), Pt(b.x, b.y + v), b) } } }) }
            return ok.firstOrNull(::open) ?: ok.firstOrNull() }
        /** Points that belong together although there was no room for a wire between them. */
        val apart = ArrayList<Pair<Pt, NetId>>()
        fun lay(path: List<Pt>, net: NetId?): List<Pt> { val c = choose(path, setOf(net)); if (c == null && net != null) { apart += path.first() to net; apart += path.last() to net; return emptyList() }
            return (c ?: path).also { l -> legs(l).forEach { lines += it to net } } }
    }
    /** A path with a corner that would run behind the very part it starts or ends on is led around it, so that it keeps the pin it was aimed at. */
    fun around(p: Project, path: List<Pt>, sheet: SheetId): List<Pt> { if (path.all { it.x == path[0].x } || path.all { it.y == path[0].y }) return path; val ends = listOfNotNull(path.firstOrNull(), path.lastOrNull())
        if (gaps(p, sheet).none { (a, b) -> (a in ends || b in ends) && path.zipWithNext().any { (x, y) -> Wire("", sheet, x, y).let { it.contains(a) && it.contains(b) } } }) return path
        val net = netMap(p.circuit, p.schematic, lib).second[sheet].orEmpty(); val way = Way(boxes(p, sheet), gaps(p, sheet)); pinPositions(p.circuit, p.schematic, lib, sheet).forEach { (_, q) -> way.points += q to net[q] }
        p.schematic.labels.filter { it.sheet == sheet }.forEach { way.points += it.at to net[it.at] }; p.schematic.wires.filter { it.sheet == sheet }.forEach { way.lines += it to net[it.a] }
        return way.choose(path, ends.map { net[it] ?: NetId("new") }.toSet()) ?: path }

    /** Neighbouring pins of one part with its body between them. */
    private fun gaps(p: Project, sheet: SheetId) = p.schematic.symbols.filter { it.sheet == sheet }.flatMap { s -> drawing.unit(p, s)?.let { gaps(it, s.place) }.orEmpty() }
    private fun gaps(u: SymbolUnit, at: Placement): List<Pair<Pt, Pt>> { val b = drawing.place(drawing.bounds(u), at); val pins = u.pins.map { at.apply(Pt(it.x, it.y)) }
        return (pins.groupBy { it.x }.filterKeys { it > b.x0 && it < b.x1 }.values.flatMap { l -> l.sortedBy { it.y }.zipWithNext() } + pins.groupBy { it.y }.filterKeys { it > b.y0 && it < b.y1 }.values.flatMap { l -> l.sortedBy { it.x }.zipWithNext() }).filter { it.first != it.second } }

    /**
     * Takes out the stretch of a wire that runs through the body of a part from one of its pins to another. Nobody can see that wire, and it would short the part.
     * This is also what makes a part dropped on a wire go *into* the wire. Wires along the outside, which tie neighbouring pins of a chip together, stay.
     */
    fun cut(p: Project, sheet: SheetId): Project {
        val gaps = gaps(p, sheet)
        if (gaps.isEmpty()) return p
        var n = p
        for (w in p.schematic.wires) { if (w.sheet != sheet) continue
            // From [w.a] to [w.b], so that the pieces keep the wire's direction.
            val here = gaps.filter { (a, b) -> w.contains(a) && w.contains(b) }.map { (a, b) -> if ((b.x - a.x).toLong() * (w.b.x - w.a.x) + (b.y - a.y).toLong() * (w.b.y - w.a.y) < 0) b to a else a to b }.sortedBy { (a, _) -> abs(a.x - w.a.x) + abs(a.y - w.a.y) }
            if (here.isEmpty()) continue
            val left = (listOf(w.a) + here.map { it.second }).zip(here.map { it.first } + w.b).filter { it.first != it.second }
            n = n.sch { copy(wires = wires.filter { it.id != w.id }) }; left.forEachIndexed { i, (a, b) -> n = n.sch { copy(wires = wires + Wire(if (i == 0) w.id else freeId(n, "w"), sheet, a, b)) } } }
        return n
    }

    /**
     * Where a part held at [at] should go: a small part held over a wire, or one step beside it, snaps so that it goes into the wire. One with two pins also turns along the wire.
     */
    fun onto(p: Project, def: PartDefId, at: Placement, sheet: SheetId): Placement {
        val u = lib.of(p.circuit, Part(PartId("?"), "", def))?.units?.singleOrNull() ?: return at; val here = gaps(u, at).singleOrNull()?.takeIf { u.pins.size <= 3 } ?: return at
        val wires = p.schematic.wires.filter { it.sheet == sheet }; val b = drawing.place(drawing.body(u), at); val upright = here.first.x == here.second.x; val side = maxOf(1, ((if (upright) b.w else b.h) / 2).toInt())
        fun along(q: Pt) = if (upright) q.y else q.x
        fun off(q: Pt) = if (upright) q.x else q.y
        val lo = along(here.first); val hi = along(here.second); val found = ArrayList<Pair<Int, Placement>>()
        for (w in wires) { val same = (w.a.x == w.b.x) == upright; val turned = if (same) at else at.copy(rot = (at.rot + 3) % 4)
            if (same) { if (abs(off(w.a) - off(here.first)) > side || maxOf(along(w.a), along(w.b)) <= lo || minOf(along(w.a), along(w.b)) >= hi) continue }
            else if (u.pins.size > 2 || along(w.a) !in lo + 1 until hi || off(here.first) !in minOf(off(w.a), off(w.b))..maxOf(off(w.a), off(w.b))) continue
            val g = gaps(u, turned).single(); val flat = w.a.y == w.b.y; val d = if (flat) w.a.y - g.first.y else w.a.x - g.first.x
            for (k in -3..3) { val by = if (flat) Pt(k, d) else Pt(d, k); val x = g.first + by; val y = g.second + by; val span = Wire("", sheet, x, y)
                // Not where another wire would be touched, or where a branch would be covered.
                if (w.contains(x) && w.contains(y) && wires.none { o -> o != w && ((o.contains(x) && x != o.a && x != o.b) || (o.contains(y) && y != o.a && y != o.b) || listOf(o.a, o.b).any { it != x && it != y && span.contains(it) }) })
                    found += abs(k) + abs(d) + (if (same) 0 else 10) to turned.copy(at = turned.at + by) } }
        return found.minByOrNull { it.first }?.second ?: at
    }
    /** Lets go of the selection after dragging it by [by]. A single part that nothing is connected to snaps into a wire under it, as when it is new. */
    fun drop(p: Project, sel: Set<Item>, by: Pt, sheet: SheetId): Project {
        val s = (sel.singleOrNull() as? Item.Sym)?.let { i -> p.schematic.symbols.firstOrNull { it.part == i.part && it.unit == i.unit } }?.takeIf { by != Pt(0, 0) && loose(p, it) } ?: return move(p, sel, by, sheet)
        val to = onto(p, p.circuit.parts.getValue(s.part).definition, s.place.copy(at = s.place.at + by), sheet); return transform(p, sel, sheet) { if (it == s.place) to else it.copy(at = it.at + by) }
    }
    private fun loose(p: Project, s: SchSymbol): Boolean { val mine = pins(p, listOf(s)); return p.schematic.wires.none { w -> w.sheet == s.sheet && mine.any(w::contains) } && p.schematic.labels.none { it.sheet == s.sheet && it.at in mine } && pins(p, p.schematic.symbols.filter { it.sheet == s.sheet && it != s }).none { it in mine } }

    /**
     * Clears wires from the bodies of [parts]; [only] limits this to some wires. What ran along a small part joins its pins. Anything else is led around the outside, so it conducts as before.
     * If there is no room to do that, the wire stays where it is.
     */
    private fun over(p: Project, sheet: SheetId, parts: List<SchSymbol>, only: Set<String>? = null): Project {
        var n = p
        for (s in parts) { val body = drawing.body(p, s); val outer = drawing.box(p, s); val u = drawing.unit(p, s) ?: continue; val mine = u.pins.map { s.place.apply(Pt(it.x, it.y)) }; val small = mine.size <= 3 && (only != null || loose(n, s))
            fun Project.lines() = schematic.wires.filter { it.sheet == sheet }
            fun picked(w: Wire) = only == null || w.id in only || w !in p.schematic.wires
            if (small) for (q in mine) { val dx = if (q.x < body.x0) 1 else if (q.x > body.x1) -1 else 0; val dy = if (dx != 0) 0 else if (q.y < body.y0) 1 else if (q.y > body.y1) -1 else 0; if (dx == 0 && dy == 0) continue
                val leg = generateSequence(Pt(q.x + dx, q.y + dy)) { Pt(it.x + dx, it.y + dy) }.takeWhile { if (dx > 0) it.x <= body.x0 else if (dx < 0) it.x >= body.x1 else if (dy > 0) it.y <= body.y0 else it.y >= body.y1 }.take(20)
                leg.firstOrNull { c -> n.lines().any { w -> picked(w) && w.contains(c) && !w.contains(q) } }?.let { c -> n = n.sch { copy(wires = wires + Wire(freeId(n, "w"), sheet, c, q)) } } }
            if (n.lines().none { picked(it) && crosses(it, body) }) continue
            fun covered(q: Pt) = q.x > body.x0 && q.x < body.x1 && q.y > body.y0 && q.y < body.y1
            val marks = pinPositions(n.circuit, n.schematic, lib, sheet).map { it.second } + n.schematic.labels.filter { it.sheet == sheet }.map { it.at }; if (marks.any(::covered)) continue
            val net = netMap(n.circuit, n.schematic, lib).second[sheet].orEmpty().toMutableMap(); val hit = n.lines().filter { picked(it) && crosses(it, body) }.map { net[it.a] }.toSet()
            for (id in hit) { val group = n.lines().filter { net[it.a] == id && crosses(it, body) }; val rest = n.lines() - group.toSet(); val kept = ArrayList<Wire>(); val ends = LinkedHashSet<Pt>()
                for (w in group) { val flat = w.a.y == w.b.y; fun at(k: Int) = if (flat) Pt(k, w.a.y) else Pt(w.a.x, k)
                    fun pos(q: Pt) = if (flat) q.x else q.y
                    val lo = minOf(pos(w.a), pos(w.b)); val hi = maxOf(pos(w.a), pos(w.b)); val b0 = if (flat) body.x0 else body.y0; val b1 = if (flat) body.x1 else body.y1
                    // A corner must not lie on a wire of another net, because that would join the two.
                    fun strange(k: Int) = rest.any { net[it.a] != id && it.contains(at(k)) }
                    val from = if (lo <= b0) (maxOf(lo, floor(if (flat) outer.x0 else outer.y0).toInt() - 1) downTo lo).firstOrNull { !strange(it) } ?: lo else null; val to = if (hi >= b1) (minOf(hi, ceil(if (flat) outer.x1 else outer.y1).toInt() + 1)..hi).firstOrNull { !strange(it) } ?: hi else null
                    if (from != null) { ends += at(from); if (from > lo) kept += w.copy(a = at(lo), b = at(from)) }
                    (marks + n.lines().filter { it != w }.flatMap { listOf(it.a, it.b) }).filter { w.contains(it) && !covered(it) && pos(it) >= (from ?: lo) && pos(it) <= (to ?: hi) }.sortedBy(::pos).forEach { ends += it }
                    if (to != null) { ends += at(to); if (to < hi) kept += w.copy(id = if (from != null && from > lo) "" else w.id, a = at(to), b = at(hi)) } }
                val gap = gaps(u, s.place).singleOrNull(); val upright = gap != null && gap.first.x == gap.second.x
                val pairs = if (small && gap != null && ends.isNotEmpty() && group.all { (it.a.x == it.b.x) == upright }) ends.map { e -> e to (if (if (upright) e.y < body.cy else e.x < body.cx) gap.first else gap.second) }
                    else if (small && ends.size == 1) ends.map { e -> e to mine.minBy { abs(it.x - e.x) + abs(it.y - e.y) } } else ends.toList().zipWithNext()
                val new = ArrayList<Wire>()
                // One step clear of every part if there is room, else along its edge.
                val done = listOf(0.9, 0.0).any { room -> new.clear()
                  val way = Way(boxes(n, sheet), gaps(n, sheet), n.schematic.symbols.filter { it.sheet == sheet }.map { drawing.body(n, it).grow(room) }); marks.forEach { way.points += it to net[it] }; (rest + kept).forEach { way.lines += it to net[it.a] }
                  pairs.filter { it.first != it.second }.all { (a, b) -> way.choose(route(a, b, a.y == b.y || abs(a.x - b.x) >= abs(a.y - b.y)), setOfNotNull(id, net[b]))?.zipWithNext()?.filter { it.first != it.second }?.forEach { (x, y) -> new += Wire("", sheet, x, y); way.lines += new.last() to id } != null } }
                if (!done) continue
                if (id != null) (kept + new).forEach { net[it.a] = id; net[it.b] = id }
                n = n.sch { copy(wires = wires.filter { it !in group } + kept.filter { it.id != "" }) }; for (w in kept.filter { it.id == "" } + new) n = n.sch { copy(wires = wires + w.copy(id = freeId(n, "w"))) } } }
        return if (n === p) p else tidy(cut(n, sheet), sheet)
    }

    /** Removes zero-length and repeated wires, splits them where others join, and joins pieces that continue in a straight line with nothing else at the joint. */
    fun tidy(p: Project, sheet: SheetId): Project {
        var ws = p.schematic.wires.filter { it.sheet == sheet && it.a != it.b }.distinctBy { setOf(it.a, it.b) }
        val pins = pins(p, p.schematic.symbols.filter { it.sheet == sheet }); val marks = p.schematic.labels.filter { it.sheet == sheet }.mapTo(HashSet()) { it.at }
        val kept = HashSet<Pt>()
        while (true) {
            val ends = HashMap<Pt, MutableList<Wire>>(); ws.forEach { ends.getOrPut(it.a) { ArrayList() } += it; ends.getOrPut(it.b) { ArrayList() } += it }
            val joint = ends.entries.firstOrNull { (pt, l) -> l.size == 2 && l[0].id != l[1].id && pt !in pins && pt !in marks && pt !in kept && (l[0].a.x == l[0].b.x) == (l[1].a.x == l[1].b.x) && (l[0].a.y == l[0].b.y) == (l[1].a.y == l[1].b.y) &&
                (l[0].a.x == l[0].b.x || l[0].a.y == l[0].b.y) && ws.none { w -> w !in l && w.contains(pt) } } ?: break
            val (u, v) = joint.value; val far = listOf(u.a, u.b, v.a, v.b).filter { it != joint.key }
            if (far.size != 2) break
            // Pieces that double back overlap rather than continue; keep the longer one.
            val (x, y) = far; val back = (x.x - joint.key.x) * (y.x - joint.key.x) + (x.y - joint.key.y) * (y.y - joint.key.y) > 0
            // The shorter piece may end on a wire that the longer one only crosses; dropping it would lose that joint.
            if (back) { val near = if (abs(x.x - joint.key.x) + abs(x.y - joint.key.y) < abs(y.x - joint.key.x) + abs(y.y - joint.key.y)) x else y; if (ws.any { it !in joint.value && near != it.a && near != it.b && it.contains(near) }) { kept += joint.key; continue } }
            ws = ws.filter { it != u && it != v } + if (back) listOf(if (abs(x.x - joint.key.x) + abs(x.y - joint.key.y) >= abs(y.x - joint.key.x) + abs(y.y - joint.key.y)) u.copy(a = joint.key, b = x) else u.copy(a = joint.key, b = y)) else listOf(u.copy(a = x, b = y))
        }
        // Every stretch between two junctions is a wire of its own, so that deleting one leaves the rest of the circuit alone.
        val used = p.schematic.wires.mapTo(HashSet()) { it.id }; var n = 0; val ends = ws.flatMapTo(HashSet()) { listOf(it.a, it.b) } + pins
        ws = ws.flatMap { w -> val on = ends.filter { it != w.a && it != w.b && w.contains(it) }.sortedBy { abs(it.x - w.a.x) + abs(it.y - w.a.y) }
            if (on.isEmpty()) listOf(w) else (listOf(w.a) + on + w.b).zipWithNext().mapIndexed { i, (a, b) -> w.copy(id = if (i == 0) w.id else generateSequence { "w${++n}" }.first(used::add), a = a, b = b) } }.distinctBy { setOf(it.a, it.b) }
        return p.sch { copy(wires = wires.filter { it.sheet != sheet } + ws) }
    }

    /** A locked part stays where it is until it is let go. This is about its place only: its values can still change. */
    fun lock(p: Project, sel: Set<Item>, on: Boolean): Project = p.sch { copy(symbols = symbols.map { if (Item.Sym(it.part, it.unit) in sel) it.copy(locked = on) else it }) }
    fun locked(p: Project, sel: Set<Item>): Set<Item> = p.schematic.symbols.filter { it.locked }.mapTo(HashSet<Item>()) { Item.Sym(it.part, it.unit) }.apply { retainAll(sel) }

    /** Deletes the selection. A part goes completely, with all its units; its breadboard and PCB placements go with it. */
    fun delete(p: Project, sel: Set<Item>): Project {
        val gone = sel.filterIsInstance<Item.Sym>().mapTo(HashSet()) { it.part }
        val ports = p.schematic.labels.filter { Item.L(it.id) in sel && it.kind == LabelKind.PORT }.map { it.sheet }.toSet()
        val q = p.copy(circuit = p.circuit.copy(parts = p.circuit.parts - gone), breadboard = p.breadboard.without(gone), pcb = p.pcb.copy(parts = p.pcb.parts.filter { it.part !in gone }), firmware = p.firmware.filter { it.part !in gone })
            .sch { copy(symbols = symbols.filter { it.part !in gone }, wires = wires.filter { Item.W(it.id) !in sel }, labels = labels.filter { Item.L(it.id) !in sel }, directives = directives.filter { Item.D(it.id) !in sel }, buses = buses.filter { Item.B(it.id) !in sel }) }
        return ports.fold(p.circuit.sheets.keys.fold(q, ::tidy), ::syncPorts)
    }

    /** The parts of whole groups, their labels, and the wires that run only between them: what a tap on a group picks. */
    fun whole(p: Project, parts: Set<PartId>, words: Set<String> = emptySet(), mates: Boolean = true): Set<Item> { val ids = if (mates) p.circuit.withMates(parts) else parts; val sch = p.schematic; val names = words + p.circuit.groups.filter { g -> ids.containsAll(g.parts) }.flatMap { it.labels }; val out = LinkedHashSet<Item>()
        sch.symbols.filter { it.part in ids }.mapTo(out) { Item.Sym(it.part, it.unit) }; for (i in ids) if (sch.symbols.none { it.part == i }) out += Item.Sym(i, 0); sch.labels.filter { it.id in names }.mapTo(out) { Item.L(it.id) }; sch.directives.filter { it.id in names }.mapTo(out) { Item.D(it.id) }
        for (sheet in out.filterIsInstance<Item.Sym>().mapNotNull { i -> sch.symbols.firstOrNull { it.part == i.part }?.sheet }.toSet()) { val ends = pinPositions(p.circuit, sch, lib, sheet).filter { it.first.part in ids }.mapTo(HashSet()) { it.second } + sch.labels.filter { it.id in names && it.sheet == sheet }.map { it.at }
            // A wire stays while both its ends hold on to something of the group. What dangles is cut back to the last junction.
            var w = sch.wires.filter { it.sheet == sheet }; while (true) { val n = w.flatMap { listOf(it.a, it.b) }.groupingBy { it }.eachCount(); val k = w.filter { x -> listOf(x.a, x.b).all { it in ends || n.getValue(it) > 1 } }; if (k.size == w.size) break; w = k }
            val on = HashSet(ends); do { val more = w.filter { (it.a in on) != (it.b in on) }; more.forEach { on += it.a; on += it.b } } while (more.isNotEmpty()); w.filter { it.a in on }.mapTo(out) { Item.W(it.id) } }
        return out }
    /** A group of what is selected. */
    fun group(p: Project, sel: Set<Item>): Project = p.group(sel.filterIsInstance<Item.Sym>().mapTo(LinkedHashSet()) { it.part }, sel.mapNotNullTo(LinkedHashSet()) { (it as? Item.L)?.id ?: (it as? Item.D)?.id })

    /** What was copied, with its place in every view. It is a small project of its own, so it can be pasted into another project. */
    fun copy(p: Project, sel: Set<Item>): Project {
        val ids = sel.filterIsInstance<Item.Sym>().mapTo(HashSet()) { it.part }; val words = sel.mapNotNull { (it as? Item.L)?.id ?: (it as? Item.D)?.id }.toSet()
        return Project("clip", "Clipboard", Circuit(p.circuit.parts.filterKeys { it in ids }, sheets = p.circuit.sheets, params = p.circuit.params, groups = p.circuit.groups.filter { ids.containsAll(it.parts) }.map { it.copy(labels = it.labels.intersect(words)) }, marks = p.circuit.marks.filterKeys { it in ids }), SchematicLayout(p.schematic.symbols.filter { it.part in ids }, p.schematic.wires.filter { Item.W(it.id) in sel },
            p.schematic.labels.filter { Item.L(it.id) in sel }, p.schematic.directives.filter { Item.D(it.id) in sel }, p.schematic.buses.filter { Item.B(it.id) in sel }), p.breadboard.only(ids), models = p.models, firmware = p.firmware.filter { it.part in ids })
    }
    /** Takes copies of parts into a project, with their models and highlights, but without a place in any view. Gives the new name of each. */
    fun adopt(p: Project, clip: Project, only: Set<PartId>, sheet: SheetId): Pair<Project, Map<PartId, PartId>> { var q = p; val ids = LinkedHashMap<PartId, PartId>()
        for (part in clip.circuit.parts.values) { if (part.id !in only) continue
            val own = part.definition.v.removePrefix(Sheet.PREFIX)
            if (part.definition.v.startsWith(Sheet.PREFIX) && (SheetId(own) !in p.circuit.sheets || p.id != clip.id && own == sheet.v)) continue // the sheet it uses is not in this project
            val id = freePart(q); ids[part.id] = id
            q = q.copy(circuit = q.circuit.copy(parts = q.circuit.parts + (id to part.copy(id = id, sheet = sheet, refDes = freeRef(q, part.refDes.trimEnd { it.isDigit() }.ifEmpty { "X" }))), marks = q.circuit.marks + (clip.circuit.marks[part.id]?.let { mapOf(id to it) } ?: emptyMap())), firmware = q.firmware + clip.firmware.filter { it.part == part.id }.map { it.copy(part = id) })
        }
        val have = p.models.map { it.file }.toSet(); return q.copy(models = q.models + clip.models.filter { it.file !in have && it !in p.models }) to ids }
    /** Copies of groups are groups as well. [words] are the new names of labels and notes. */
    fun regroup(p: Project, clip: Project, ids: Map<PartId, PartId>, words: Map<String, String> = emptyMap()): Project = clip.circuit.groups.fold(p) { q, g -> val parts = g.parts.mapNotNullTo(LinkedHashSet()) { ids[it] }; if (parts.isEmpty()) return@fold q
        val r = q.group(parts, g.labels.mapNotNullTo(LinkedHashSet()) { words[it] }); val n = r.circuit.groups.last(); if (n.parts != parts) q else r.regroup(n.id) { it.copy(color = g.color, name = if (Regex("Group \\d+").matches(g.name)) it.name else g.name) } }

    fun paste(p: Project, clip: Project, by: Pt, sheet: SheetId): Pair<Project, Set<Item>> {
        val sel = LinkedHashSet<Item>(); val words = HashMap<String, String>(); val (start, ids) = adopt(p, clip, clip.schematic.symbols.mapTo(HashSet()) { it.part }, sheet); var q = start
        for (s in clip.schematic.symbols) { val id = ids[s.part] ?: continue; q = q.sch { copy(symbols = symbols + SchSymbol(id, s.unit, sheet, s.place.copy(at = s.place.at + by))) }; sel += Item.Sym(id, s.unit) }
        for (w in clip.schematic.wires) { val id = freeId(q, "w"); q = q.sch { copy(wires = wires + Wire(id, sheet, w.a + by, w.b + by)) }; sel += Item.W(id) }
        for (l in clip.schematic.labels) { val id = freeId(q, "l"); q = q.sch { copy(labels = labels + l.copy(id = id, sheet = sheet, at = l.at + by)) }; sel += Item.L(id); words[l.id] = id }
        for (d in clip.schematic.directives) { val id = freeId(q, "d"); q = q.sch { copy(directives = directives + d.copy(id = id, sheet = sheet, at = d.at + by)) }; sel += Item.D(id); words[d.id] = id }
        for (b in clip.schematic.buses) { val id = freeId(q, "b"); q = q.sch { copy(buses = buses + BusLine(id, sheet, b.a + by, b.b + by)) }; sel += Item.B(id) }
        q = regroup(q, clip, ids, words)
        return over(cut(q, sheet), sheet, q.schematic.symbols.filter { Item.Sym(it.part, it.unit) in sel }) to sel
    }

    enum class Align { LEFT, CENTRE_X, RIGHT, TOP, CENTRE_Y, BOTTOM, SPREAD_X, SPREAD_Y }
    fun align(p: Project, sel: Set<Item>, how: Align, sheet: SheetId): Project {
        val syms = p.schematic.symbols.filter { Item.Sym(it.part, it.unit) in sel }; if (syms.size < 2) return p
        val x = syms.map { it.place.at.x }; val y = syms.map { it.place.at.y }
        val order = syms.sortedBy { if (how == Align.SPREAD_X) it.place.at.x else it.place.at.y }
        return syms.fold(p) { q, s -> val a = s.place.at; val i = order.indexOf(s)
            val to = when (how) { Align.LEFT -> a.copy(x = x.min()); Align.RIGHT -> a.copy(x = x.max()); Align.CENTRE_X -> a.copy(x = (x.min() + x.max()) / 2); Align.TOP -> a.copy(y = y.min()); Align.BOTTOM -> a.copy(y = y.max()); Align.CENTRE_Y -> a.copy(y = (y.min() + y.max()) / 2)
                Align.SPREAD_X -> a.copy(x = x.min() + (x.max() - x.min()) * i / (syms.size - 1)); Align.SPREAD_Y -> a.copy(y = y.min() + (y.max() - y.min()) * i / (syms.size - 1)) }
            move(q, setOf(Item.Sym(s.part, s.unit)), to - a, sheet) }
    }
}
