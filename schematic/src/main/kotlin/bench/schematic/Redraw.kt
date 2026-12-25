package bench.schematic

import bench.model.*
import kotlin.math.*

/**
 * A drawing of another program on its way to BENCH. It has other symbols with pins at other places, so the parts are put where their pins come closest and
 * joined to the old wires. Afterwards every connection is compared with the original: where the lines would join what was apart, names take their place.
 */
class Redraw(private val lib: PartSource, /** Steps of the other program in one of BENCH's grid. */ private val step: Double) {
    class Pin(val t: String, val at: Pt)
    /** One symbol. Those with the same [ref] and [def] are units of one part. */
    class Item(val ref: String, val def: String, val pins: List<Pin>, val values: Map<String, String> = emptyMap(), val model: ModelRef? = null, val pkg: String? = null)
    /** A name on the drawing. The same [key] joins two places wherever they are; [name] is what people read. The lowest [rank] names the net. */
    class Tag(val at: Pt, val key: String, val name: String, val rank: Int, val kind: LabelKind = LabelKind.NET, val rot: Int = 0)
    val items = ArrayList<Item>(); val wires = ArrayList<Pair<Pt, Pt>>(); val tags = ArrayList<Tag>(); val texts = ArrayList<Pair<Pt, String>>(); val notes = ArrayList<String>(); /** Thick lines for the eye; they join nothing. */ val buses = ArrayList<Pair<Pt, Pt>>(); /** Null: the end of a wire joins any wire it touches. Otherwise only at these points. */ var joints: HashSet<Pt>? = null
    /** Names that mean the same net. */ val same = ArrayList<Pair<String, String>>(); /** Places joined inside a part, such as the two ground pins of a chip. */ val inside = ArrayList<Pair<Pt, Pt>>()

    private fun grid(p: Pt) = Pt((p.x / step).roundToInt(), (p.y / step).roundToInt())

    /** Which places of the original hang together. Wires that only cross do not. */
    private fun nets(): UnionFind<Any> { val uf = UnionFind<Any>(); val at = LinkedHashSet<Pt>(); val j = joints; wires.forEach { (a, b) -> uf.join(a, b); if (j == null) { at += a; at += b } }; j?.let { at += it; it.forEach(uf::add) }; items.forEach { i -> i.pins.forEach { uf.add(it.at); at += it.at } }; tags.forEach { uf.join(it.at, "key:" + it.key); at += it.at }; inside.forEach { (a, b) -> uf.join(a, b); at += b }; items.groupBy { it.ref to it.def }.values.forEach { l -> if (l.size > 1) l.flatMap { it.pins }.groupBy { it.t }.values.forEach { p -> p.drop(1).forEach { uf.join(p[0].at, it.at) } } }; same.forEach { (a, b) -> uf.join("key:$a", "key:$b") }
        val rows = wires.filter { it.first.y == it.second.y }.groupBy { it.first.y }; val cols = wires.filter { it.first.x == it.second.x }.groupBy { it.first.x }; val slant = wires.filter { it.first.x != it.second.x && it.first.y != it.second.y }
        for (p in at) for (w in rows[p.y].orEmpty() + cols[p.x].orEmpty() + slant) if (on(p, w.first, w.second)) uf.join(p, w.first)
        return uf }
    private fun on(p: Pt, a: Pt, b: Pt) = p.x in min(a.x, b.x)..max(a.x, b.x) && p.y in min(a.y, b.y)..max(a.y, b.y) && (b.x - a.x).toLong() * (p.y - a.y) == (b.y - a.y).toLong() * (p.x - a.x)

    fun project(name: String, models: List<ImportedModel> = emptyList(), analyses: List<Analysis> = emptyList()): Project {
        val uf = nets(); val parts = LinkedHashMap<Pair<String, String>, Part>(); val used = HashSet<String>(); val whose = ArrayList<PartId>()
        for (i in items) { val p = parts.getOrPut(i.ref to i.def) { var r = i.ref; var n = 2; while (!used.add(r.lowercase())) r = "${i.ref}_${n++}"; if (r != i.ref) notes += "Two parts were called ${i.ref}. One is now $r"; Part(PartId("p${parts.size + 1}"), r, PartDefId(i.def), Sheet.ROOT, i.values, model = i.model, pkg = i.pkg) }; whose += p.id }
        // One name for every net, and never the same for two.
        val taken = hashSetOf(GROUND, "gnd"); val called = HashMap<Any, String>(); val byNet = tags.groupBy { uf.find(it.at) }
        for ((net, l) in byNet.entries.sortedBy { e -> e.value.minOf { it.rank } }) called[net] = if (l.any { it.key == GROUND }) GROUND else l.minWith(compareBy({ it.rank }, { it.name })).name.let { w -> generateSequence(1) { it + 1 }.map { if (it == 1) w else "${w}_$it" }.first { taken.add(it.lowercase()) } }
        var free = 1; fun named(net: Any) = called.getOrPut(net) { generateSequence { "N${free++}" }.first { taken.add(it.lowercase()) } }
        val base = Project("import", name, Circuit(parts.values.associateBy { it.id }), models = models, analyses = analyses)
        val flat = HashSet<Any>(); var out = base
        repeat(6) { round -> if (round == 4) flat.addAll(items.flatMap { i -> i.pins.map { uf.find(it.at) } }); out = draw(base, whose, uf, flat, round == 5, ::named); val wrong = compare(out, whose, uf); if (wrong.isEmpty()) return out; flat.addAll(wrong) }
        val wrong = compare(out, whose, uf); throw IllegalArgumentException("The connections of ${wrong.size} nets of this drawing could not be kept, near " + items.filter { i -> i.pins.any { uf.find(it.at) in wrong } }.take(6).joinToString { it.ref }) }

    /** The nets that came out differently. */
    private fun compare(p: Project, whose: List<PartId>, uf: UnionFind<Any>): Set<Any> { val now = p.circuit.nets.values.flatMap { n -> n.pins.map { it to n.id } }.toMap(); val old = HashMap<PinRef, Any>(); items.forEachIndexed { i, x -> x.pins.forEach { old[PinRef(whose[i], TerminalId(it.t))] = uf.find(it.at) } }
        val there = HashMap<Any, MutableSet<NetId?>>(); val back = HashMap<NetId, MutableSet<Any>>(); for ((pin, net) in old) { there.getOrPut(net) { HashSet() } += now[pin]; now[pin]?.let { back.getOrPut(it) { HashSet() } += net } }
        return there.filterValues { it.size > 1 || null in it }.keys + back.values.filter { it.size > 1 }.flatten() }

    private fun draw(base: Project, whose: List<PartId>, uf: UnionFind<Any>, flat: Set<Any>, apart: Boolean, named: (Any) -> String): Project {
        // Every line that is drawn, in BENCH's grid, with its net.
        val lines = ArrayList<Triple<Pt, Pt, Any>>(); for ((a, b) in wires) { val n = uf.find(a); val u = grid(a); val v = grid(b); if (n !in flat && u != v) lines += Triple(u, v, n) }
        val spots = HashMap<Pt, Any>(); tags.forEach { val n = uf.find(it.at); if (n !in flat) spots[grid(it.at)] = n }; val near = Cells(); lines.forEach(near::add)
        val symbols = ArrayList<SchSymbol>(); val pins = ArrayList<Triple<Pt, Pt, Any>>(); val done = HashMap<PartId, MutableSet<Int>>(); val seat = HashMap<Pt, Any>()
        // The other program may cut a chip into other pieces than BENCH does, so each piece here looks for its pins in all pieces there.
        items.indices.groupBy { whose[it] }.entries.forEachIndexed { i, (id, mine) -> val part = base.circuit.parts.getValue(id); val d = lib.of(base.circuit, part) ?: return@forEachIndexed
            for (unit in d.units.indices) { val own = d.units[unit].pins.mapTo(HashSet()) { it.t.v }; val order = mine.sortedByDescending { k -> items[k].pins.count { it.t in own } }
                val pairs = d.units[unit].pins.mapNotNull { q -> order.firstNotNullOfOrNull { k -> items[k].pins.firstOrNull { it.t == q.t.v } }?.let { Triple(Pt(q.x, q.y), grid(it.at), uf.find(it.at)) } }; if (pairs.isEmpty()) continue; done.getOrPut(id) { HashSet() } += unit
                val first = items[order[0]].pins.filter { it.t in own }.mapTo(HashSet()) { grid(it.at) }; val place = if (apart) Placement(Pt((i % 6) * 24 + unit * 3, -400 - (i / 6) * 60 - unit * 14)) else seat(pairs.filter { it.second in first }, near, spots, seat); symbols += SchSymbol(id, unit, Sheet.ROOT, place)
                pairs.forEach { (o, s, n) -> val at = place.apply(o); seat[at] = n; pins += Triple(at, s, n) } } }
        // Units that the other drawing did not show, such as the supply pins of an amplifier.
        for (part in base.circuit.parts.values) { val d = lib.of(base.circuit, part) ?: continue; val mine = symbols.filter { it.part == part.id }; if (mine.isEmpty()) continue; var x = mine.maxOf { it.place.at.x } + 8
            for (u in d.units.indices) if (u !in done[part.id].orEmpty()) { while (d.units[u].pins.any { q -> val at = Pt(x, mine[0].place.at.y) + Pt(q.x, q.y); at in seat || near.hit(at) != null }) x += 4; symbols += SchSymbol(part.id, u, Sheet.ROOT, Placement(Pt(x, mine[0].place.at.y))); d.units[u].pins.forEach { q -> seat[Pt(x, mine[0].place.at.y) + Pt(q.x, q.y)] = Any() }; x += 8 } }
        val labels = ArrayList<Label>(); fun label(at: Pt, n: Any, kind: LabelKind = LabelKind.NET, rot: Int = 0) { val w = named(n); if (labels.none { it.at == at && it.name == w }) labels += Label("l${labels.size + 1}", Sheet.ROOT, at, w, if (w == GROUND) LabelKind.GROUND else kind, rot) }
        tags.forEach { val n = uf.find(it.at); if (n !in flat) label(grid(it.at), n, it.kind, it.rot) }
        val alive = lines.mapTo(HashSet()) { it.third } + tags.map { uf.find(it.at) }; val firsts = HashMap<Any, Pt>()
        for ((at, s, n) in pins) {
            if (n !in flat) { // A net of pins that lay on each other has no wire to go to; the first pin is its meeting place.
                val to = if (n in alive) s else firsts.getOrPut(n) { at }; if (at == to) { if (n in alive && near.hit(to) == null && spots[to] == null && firsts.putIfAbsent(n, to) != null) {} else continue }
                val ways = if (at.x == to.x || at.y == to.y) listOf(listOf(at, to)) else listOf(listOf(at, Pt(to.x, at.y), to), listOf(at, Pt(at.x, to.y), to))
                val way = ways.firstOrNull { w -> w.zipWithNext().all { (a, b) -> clear(a, b, n, near, spots, seat) } }
                if (way != null && way.size + abs(at.x - to.x) + abs(at.y - to.y) < 40) { way.zipWithNext().filter { it.first != it.second }.forEach { (a, b) -> Triple(a, b, n).let { lines += it; near.add(it) } }; continue }
                if (near.hit(to) != null || spots[to] != null) label(to, n) }
            label(at, n) }
        val low = (symbols.maxOfOrNull { it.place.at.y } ?: 0); val notes = texts.mapIndexed { i, (at, t) -> Directive("d${i + 1}", Sheet.ROOT, if (apart) Pt(0, low + 12 + 2 * i) else grid(at), t) }
        val sch = SchematicLayout(symbols, lines.distinctBy { setOf(it.first, it.second) }.mapIndexed { i, (a, b, _) -> Wire("w${i + 1}", Sheet.ROOT, a, b) }, labels, directives = notes, buses = if (apart) emptyList() else buses.mapIndexed { i, (a, b) -> BusLine("b${i + 1}", Sheet.ROOT, grid(a), grid(b)) }.filter { it.a != it.b })
        return Editor(lib).tidy(base.copy(schematic = sch), Sheet.ROOT).withNets(lib) }

    /** Chips with many pins stay upright, so that their lettering can be read. The place and turn that puts most pins exactly on the old ones and none on a foreign wire. [pairs] are own pin, old place and net. */
    private fun seat(pairs: List<Triple<Pt, Pt, Any>>, near: Cells, spots: Map<Pt, Any>, seat: Map<Pt, Any>): Placement { var best = Placement(pairs[0].second); var cost = Double.MAX_VALUE
        for (m in listOf(false, true)) for (r in 0..3) { val o = pairs.map { Placement(Pt(0, 0), r, m).apply(it.first) }; val n = pairs.size
            val middle = Pt((pairs.indices.sumOf { pairs[it].second.x - o[it].x } / n.toDouble()).roundToInt(), (pairs.indices.sumOf { pairs[it].second.y - o[it].y } / n.toDouble()).roundToInt())
            for (at in pairs.indices.map { pairs[it].second - o[it] }.take(12) + middle) { var c = if (n > 5 && (m || r > 0)) 60.0 else if (m) 0.02 else 0.0; c += r * 0.01
                for (i in 0 until n) { val p = at + o[i]; val s = pairs[i].second; val dx = abs(p.x - s.x); val dy = abs(p.y - s.y); if (dx + dy > 0) c += 1 + dx + dy + if (dx > 0 && dy > 0) 2 else 0; val net = pairs[i].third; if (near.hit(p, net) || spots[p].let { it != null && it != net } || seat[p].let { it != null && it != net }) c += 100 }
                if (c < cost) { cost = c; best = Placement(at, r, m) } } }
        return best }
    /** Whether a new line between two places keeps clear of every other net. */
    private fun clear(a: Pt, b: Pt, n: Any, near: Cells, spots: Map<Pt, Any>, seat: Map<Pt, Any>): Boolean { if (near.meets(a, b, n)) return false; val k = max(abs(a.x - b.x), abs(a.y - b.y)); if (k == 0) return true
        return (0..k).all { i -> val p = Pt(a.x + (b.x - a.x) * i / k, a.y + (b.y - a.y) * i / k); spots[p].let { it == null || it == n } && seat[p].let { it == null || it == n } } }

    /** Lines sorted by the squares they pass, so that large drawings stay quick. */
    private inner class Cells { private val m = HashMap<Pt, MutableList<Triple<Pt, Pt, Any>>>(); private fun cell(v: Int) = Math.floorDiv(v, 16)
        private inline fun each(a: Pt, b: Pt, f: (Pt) -> Unit) { for (x in cell(min(a.x, b.x))..cell(max(a.x, b.x))) for (y in cell(min(a.y, b.y))..cell(max(a.y, b.y))) f(Pt(x, y)) }
        fun add(l: Triple<Pt, Pt, Any>) = each(l.first, l.second) { m.getOrPut(it) { ArrayList() } += l }
        fun hit(p: Pt): Any? = m[Pt(cell(p.x), cell(p.y))]?.firstOrNull { on(p, it.first, it.second) }?.third
        fun hit(p: Pt, but: Any) = m[Pt(cell(p.x), cell(p.y))]?.any { it.third != but && on(p, it.first, it.second) } == true
        /** Whether an end of one lies on the other. Lines that only cross are no connection. */
        fun meets(a: Pt, b: Pt, but: Any): Boolean { each(a, b) { c -> m[c]?.forEach { (u, v, n) -> if (n != but && (on(u, a, b) || on(v, a, b) || on(a, u, v) || on(b, u, v))) return true } }; return false } }
}
