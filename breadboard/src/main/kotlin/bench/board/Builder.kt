package bench.board

import bench.model.*
import kotlin.math.*

/** One thing to do next, the way a person would: add a board, plug in a part or lay a wire. [say] is the instruction and [project] the bench afterwards. */
class Step(val say: String, val thing: Thing, val project: Project)

/** Parts of the schematic that are not on the bench yet, in the order in which their names count. Parts inside sub-sheets have no place here. */
fun Project.waiting(): List<Part> { val on = breadboard.parts.mapTo(HashSet()) { it.part }; val drawn = schematic.symbols.filter { it.sheet == Sheet.ROOT }.mapTo(HashSet()) { it.part }
    return circuit.parts.values.filter { it.id in drawn && it.id !in on && !it.definition.v.startsWith(Sheet.PREFIX) }.sortedWith(compareBy({ it.refDes.trimEnd { c -> c.isDigit() } }, { it.refDes.takeLastWhile { c -> c.isDigit() }.toIntOrNull() ?: 0 })) }

/**
 * Builds the schematic on the breadboard. It only ever looks at the bench as it is, so it can be asked for the next step at any moment, also after the person did some of it their own way.
 * Pins of one net are put into one strip where possible, never into a strip of another net, and the rest is joined by wires. Ground and the main supply get the rails.
 */
class Builder(private val lib: PartSource) {
    private val ed = BoardEditor(lib); private var last: Placer? = null

    /** The next step, or null when everything that can be built is built. */
    fun next(p: Project): Step? { val w = p.waiting()
        if (p.breadboard.boards.isEmpty()) { if (w.isEmpty()) return null; val pl = Placer(p, lib); val columns = w.sumOf { part -> when (val l = pl.shape(part)?.legs) { is Fixed -> l.pins.maxOf { it.x } + 3; is Bent -> 3; else -> 0 }.toInt() }; return board(p, if (columns <= 38) BoardType.HALF else BoardType.FULL) }
        val state = State(p); state.wire()?.takeIf { w.isEmpty() }?.let { return it }
        // Big chips first, then what stands on stiff legs, then what can bend to reach them, and last what lies on the table.
        val part = w.minWithOrNull(compareBy({ order(state.placer.shape(it)) }, { p.circuit.parts.keys.indexOf(it.id) })) ?: return null
        state.place(part)?.let { return it }; return board(p, BoardType.HALF, " There is no good place left for ${part.refDes}.") }
    /** Plugs in one part, or adds a board when there is no good place for it. */
    fun place(p: Project, id: PartId): Step? { val part = p.circuit.parts[id] ?: return null; return (if (p.breadboard.boards.isEmpty()) null else State(p).place(part)) ?: board(p, BoardType.HALF) }
    /** The next wire that one of these nets still needs. */
    fun wire(p: Project, nets: Set<String>): Step? = State(p).wire(nets)
    /** Everything at once. */
    fun all(start: Project): Project { var p = start; repeat(2000) { p = next(p)?.project ?: return p }; return p }
    private fun board(p: Project, t: BoardType, why: String = ""): Step? { if (p.breadboard.boards.size >= 8) return null; val q = ed.addBoard(p, t); return Step("Lay a ${if (t == BoardType.HALF) "half-size" else "full-size"} breadboard on the table.$why", Thing.OfBoard(q.breadboard.boards.last().id), q) }
    private fun order(s: Shape?) = when (val l = s?.legs) { is Fixed -> if (l.pins.size > 3 && l.pins.any { it.z != 0 }) -100 - l.pins.size else -l.pins.size; is Bent -> 10; else -> 20 }

    private inner class State(val p: Project) { val placer = Placer(p, lib, last).also { last = it }; val bench = Bench(p.breadboard); val boards = p.breadboard.boards
        val netOf = p.circuit.nets.values.filter { it.sheet == Sheet.ROOT }.flatMap { n -> n.pins.map { it to n.name } }.toMap(); val size = netOf.values.groupingBy { it }.eachCount()
        val ground = if (GROUND in size) GROUND else p.circuit.assumedGround()?.name
        /** The net on the plus side of the first source that stands on ground. */
        val supply = p.circuit.parts.values.filter { it.definition.v in SOURCES }.sortedWith(compareBy({ s -> s.definition.v != "vsource" || Units.parse(s.values["value"] ?: "5") == null }, { it.refDes })).firstNotNullOfOrNull { s -> netOf[PinRef(s.id, TerminalId("+"))]?.takeIf { n -> n != ground && netOf[PinRef(s.id, TerminalId("-"))] == ground } }
            // Without a source of its own the circuit lives from what a board gives it over USB.
            ?: listOf("5V", "3V3").firstNotNullOfOrNull { t -> netOf.entries.firstOrNull { it.key.terminal.v == t && it.value != ground && size[it.value]!! > 2 }?.value }
        /** Which net a rail is kept for. Only nets that go to several places deserve one. */
        fun rail(row: String) = (if (row.endsWith("-")) ground else supply)?.takeIf { (size[it] ?: 0) > 2 }
        val railStrips = boards.filter { it.type.hasRails }.flatMap { b -> listOf("T-", "T+", "B+", "B-").flatMap { r -> (1..b.type.columns).map { Hole(b.id, r, it) }.filter { b.strip(it) != null } } }.groupBy { bench.strip(it)!! }
        // Metal that is joined, seen as groups of strips, posts and pins.
        val uf = UnionFind<Any>().also { u -> p.breadboard.jumpers.forEach { u.join(strip(it.a), strip(it.b)) }; p.breadboard.parts.forEach { b -> pins(b).forEach { (pin, h) -> u.join(pin, strip(h)) } } }
        fun strip(h: Hole): Any = bench.strip(h) ?: h
        fun pads(part: Part) = lib.of(p.circuit, part)?.physical(part)?.pads.orEmpty()
        /** Pins with their holes. A pin without a function still occupies its strip, under a name of its own. */
        fun pins(b: BbPart): List<Pair<PinRef, Hole>> { val part = p.circuit.parts[b.part] ?: return emptyList(); val map = pads(part); return b.leads.map { (pad, h) -> PinRef(b.part, map[pad] ?: TerminalId("nc$pad")) to h } }
        fun net(pin: PinRef) = netOf[pin]?.takeIf { size[it]!! > 1 } ?: "${pin.part.v}.${pin.terminal.v}"
        val allPins = p.breadboard.parts.flatMap(::pins)
        private val there by lazy { allPins.groupingBy { (pin, h) -> net(pin) to strip(h) }.eachCount() }
        /** Nets on each joined piece of metal. More than one means that something is wired differently from the schematic. */
        val nets = HashMap<Any, HashSet<String>>().also { m -> allPins.forEach { (pin, _) -> m.getOrPut(uf.find(pin)) { HashSet() } += net(pin) } }
        /** The nets on a piece of metal. Pads that lead nowhere inside the part do no harm there. */
        fun real(root: Any) = nets[root].orEmpty().filterTo(HashSet()) { !it.substringAfterLast('.').startsWith("nc") }
        val room = HashMap<Any, Int>().also { m -> boards.forEach { b -> b.type.rows.forEach { r -> for (c in 1..b.type.columns) { val h = Hole(b.id, r, c); val s = b.strip(h) ?: continue; if (free(h)) m.merge(s, 1, Int::plus) } } } }
        fun free(h: Hole) = h !in bench.used && bench.cell(h) !in placer.every
        fun allowed(h: Hole, net: String): Boolean { val on = nets[uf.find(strip(h))]; if (on != null) return on.size == 1 && net in on; val r = if (h.row.length == 2) rail(h.row) else return true; return r == net }

        private inner class Print(val x: Float, val z: Float, val w: Float, val d: Float) { fun hits(o: Print) = abs(x - o.x) < (w + o.w) / 2 - 0.05f && abs(z - o.z) < (d + o.d) / 2 - 0.05f
            /** Room for fingers, and for reading what is printed. */ fun crowds(o: Print) = abs(x - o.x) < (w + o.w) / 2 + 1f && abs(z - o.z) < (d + o.d) / 2 + 0.6f }
        /** The ground a body covers, in holes. Resistors may lie side by side in neighbouring rows, as people do. */
        private fun print(s: Shape, x: Float, z: Float, rot: Int, span: Float): Print { val w = max(s.size.x / PITCH, span) + 0.1f; val d = max(s.size.z / PITCH, 0.8f); return if (rot % 2 == 0) Print(x, z, w, d) else Print(x, z, d, w) }
        private val prints = p.breadboard.parts.mapNotNull { b -> val s = p.circuit.parts[b.part]?.let(placer::shape)?.takeIf { it.legs !is Free } ?: return@mapNotNull null; val at = placer.where(b); print(s, at.x, at.z, at.rot, at.leads?.let { hypot(it.x.toFloat(), it.z.toFloat()) } ?: 0f) }

        fun place(part: Part): Step? { val s = placer.shape(part) ?: return null; val map = pads(part); val names = map.keys.toList(); val wants = names.map { net(PinRef(part.id, map[it] ?: TerminalId("nc$it"))) }; val l = s.legs
            if (l is Free) return table(part)
            var best: Spot? = null; var cost = Float.MAX_VALUE; val start = boards[0].let { it.x + it.type.columns / 3f }; val mid = prints.map { it.x }.average().toFloat().takeIf { !it.isNaN() }
            fun look(cells: List<Cell>, rot: Int, extra: Float, span: Float, keep: Cell?) { val holes = cells.map { bench.hole(it) ?: return }; if (holes.any { !free(it) }) return
                val taken = HashMap<Any, Int>(); val owner = HashMap<Any, String>(); var c = extra
                for ((i, h) in holes.withIndex()) { val st = strip(h); val n = wants[i]; if (!allowed(h, n)) return; val before = owner.put(st, n); if (before != null && before != n) return; taken.merge(st, 1, Int::plus)
                    if (nets[uf.find(st)] != null || h.row.length == 2) c -= 10f else if ((size[n] ?: 0) > 1) c += 1f
                    // Stay in rows that leave the holes nearest to the chip for wires.
                    if (h.row.length == 1 && holes.size == 2) c += 0.02f * abs(bench.cell(h)!!.z - boards.first { it.id == h.board }.y - 5.5f) }
                for ((st, n) in owner) { val left = room.getValue(st) - taken.getValue(st); val more = (size[n] ?: 0) - (there[n to st] ?: 0) - wants.count { it == n }; if (more > 0 && left < 2) return }
                val x: Float; val z: Float; if (l is Fixed) { val o = M4.turnY(rot * PI_F / 2).point(s.centre); x = cells[0].x + o.x / PITCH; z = cells[0].z + o.z / PITCH } else { x = (cells[0].x + cells[1].x) / 2f; z = (cells[0].z + cells[1].z) / 2f }
                c += if (mid == null) 0.1f * abs(x - start) else 0.1f * abs(x - mid); if (c >= cost) return; val me = print(s, x, z, rot, span); if (prints.any(me::hits)) return; c += 1.6f * prints.count(me::crowds); if (c >= cost) return
                val spot = placer.find(part, x, z, rot, 0, keep) ?: return; if (!spot.ok) return
                // The body must leave holes for the wires that are still to come, in its own rows and in those beside it.
                val lost = placer.shaded(spot.part, part).mapNotNull(bench::hole).filter { it !in holes && free(it) }.groupingBy { strip(it) }.eachCount(); if (lost.any { (st, k) -> val on = nets[uf.find(st)]?.singleOrNull() ?: owner[st]; on != null && (size[on] ?: 0) > 1 && (room[st] ?: 0) - (taken[st] ?: 0) - k < 2 }) return
                best = spot; cost = c }
            for (b in boards) { val x0 = floor(b.x + b.type.left).toInt(); val x1 = ceil(b.x + b.type.right).toInt(); val z0 = floor(b.y + b.type.back).toInt(); val z1 = ceil(b.y + b.type.front).toInt()
                for (rot in 0..3) for (x in x0..x1) for (z in z0..z1) { val o = Cell(x, z); if (bench.hole(o) == null) continue
                    when (l) { is Fixed -> { val turned = l.pins.map { (it - l.pins[0]).turned(rot) + o }; look(turned, rot, if (rot == 0) 0f else 0.6f + rot * 0.1f, 0f, null) }
                        is Bent -> for (n in l.span..l.max) { val e = Cell(n, 0).turned(rot); look(listOf(o, o + e), rot, (n - l.span) * 0.25f + if (rot > 1) 0.05f else 0f, n.toFloat(), e) }; else -> {} } } }
            val spot = best ?: return null; val q = ed.place(p, spot); val where = spot.part.leads.entries.take(3).joinToString(", ") { (pad, h) -> if (names.size == 2 && map[pad] != null && map.values.toSet() != setOf(TerminalId("1"), TerminalId("2"))) "${map[pad]!!.v} in ${p.said(h)}" else p.said(h).let { if (names.size > 2) "pin $pad in $it" else it } }
            return Step("Plug in ${name(part)}: $where.", Thing.OfPart(part.id), q) }
        private fun name(part: Part): String { val d = lib.of(p.circuit, part); val v = d?.fields?.firstOrNull { it.key == "value" }?.let { f -> (part.values[f.key] ?: f.default).let { t -> Units.parse(t)?.value?.let { Units.format(it, f.unit) } } }; return part.refDes + ", " + if (v != null && d.packages.isNotEmpty()) "$v ${d.name.lowercase()}" else d?.name ?: "" }
        /** Behind the boards, from the middle outwards, so that nothing hides the breadboard. */
        private fun table(part: Part): Step? = placer.table(part)?.let { Step("Put ${name(part)} on the table beside the board.", Thing.OfPart(part.id), ed.place(p, it)) }

        /** The shortest wire that joins two pieces of metal that belong together. */
        fun wire(only: Set<String>? = null): Step? { val holes = HashMap<Any, MutableList<Hole>>(); boards.forEach { b -> b.type.rows.forEach { r -> for (c in 1..b.type.columns) { val h = Hole(b.id, r, c); if (b.strip(h) != null && free(h)) holes.getOrPut(uf.find(strip(h))) { ArrayList() } += h } } }
            val wired = p.breadboard.jumpers.flatMapTo(HashSet()) { listOf(it.a, it.b) }
            p.breadboard.parts.forEach { b -> pins(b).forEach { (pin, h) -> if (h.board.startsWith(ON_TABLE) && h !in wired) holes.getOrPut(uf.find(pin)) { ArrayList() } += h } }
            val solid = Obstacles(p, lib, placer); val roofs = HashMap<Hole, Float>(); fun under(h: Hole, at: V3) = roofs.getOrPut(h) { if (solid.roofed(at)) 25f else 0f }
            val names = p.circuit.nets.values.filter { it.sheet == Sheet.ROOT }.map { it.name }
            for (n in names.filter { only == null || it in only }.sortedBy { if (it == ground) 0 else if (it == supply) 1 else 2 }) { val groups = allPins.filter { net(it.first) == n }.map { uf.find(it.first) }.distinct().filter { real(it) == setOf(n) }; if (groups.size < 2) continue
                val rails = railStrips.filterValues { h -> rail(h[0].row) == n }.keys.map { uf.find(it) }.distinct().filter { real(it).let { r -> r.isEmpty() || r == setOf(n) } }; val off = groups.filter { it !in rails }
                // With a rail everything goes there; without one the nearest two are joined.
                val pairs = if (rails.isNotEmpty() && off.isNotEmpty()) off.flatMap { a -> rails.map { a to it } } else groups.flatMapIndexed { i, a -> groups.drop(i + 1).map { a to it } }
                var best: Pair<Hole, Hole>? = null; var far = Float.MAX_VALUE
                fun near(a: Any, b: Any) { for (x in holes[a].orEmpty()) { val u = placer.end(x) ?: continue; val odd = under(x, u); for (y in holes[b].orEmpty()) { val v = placer.end(y) ?: continue; val d = odd + under(y, v) + hypot(u.x - v.x, u.z - v.z) + if (abs(u.x - v.x) > 0.1f && abs(u.z - v.z) > 0.1f) 0.4f else 0f; if (d < far) { far = d; best = x to y } } } }
                // A terminal on the table takes one wire. If two are joined directly, nothing is left for a third, so those meet in an empty strip.
                fun left(a: Any) = holes[a]?.size ?: 0
                for ((a, b) in pairs) if (groups.size == 2 || left(a) + left(b) > 2) near(a, b)
                if (best == null) if (groups.all { left(it) == 1 }) for (a in groups) for ((s, h) in holes) if (nets[s] == null && h.size > 2 && h.all { it.row.length == 1 }) near(a, s)
                if (best == null) for ((a, b) in pairs) near(a, b)
                val (x, y) = best ?: continue; val c = if (n == ground) 0 else if (n == supply) 1 else 2 + (names.filter { it != ground && it != supply }.indexOf(n)).mod(WIRES.size - 2); val q = ed.wire(p, x, y, c) ?: continue
                return Step("Run a ${WIRES[c].first.lowercase()} wire from ${place(x)} to ${place(y)}.", Thing.OfWire(q.breadboard.jumpers.last().id), q) }
            return null }
        private fun place(h: Hole) = if (h.board.startsWith(ON_TABLE)) { val part = p.circuit.parts[PartId(h.board.removePrefix(ON_TABLE))]; "${part?.refDes}'s ${part?.let(::pads)?.get(h.row)?.v ?: h.row} terminal" } else p.said(h) }
}
/** A hole the way people call it. With several boards on the table it says which one, counted in the order they were added. */
fun Project.said(h: Hole): String { val n = breadboard.boards.indexOfFirst { it.id == h.board }; val at = when (h.row) { "T+" -> "the back + rail"; "B+" -> "the front + rail"; "T-" -> "the back − rail"; "B-" -> "the front − rail"; else -> "${h.row}${h.col}" }
    return if (h.board.startsWith(ON_TABLE)) "terminal ${h.row}" else if (breadboard.boards.size > 1) "$at of board ${n + 1}" else at }
