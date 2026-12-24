package bench.model

/** Joins items into groups; used wherever "touching" must become "connected". */
class UnionFind<T> {
    private val parent = HashMap<T, T>()
    fun find(a: T): T {
        var r = a
        while (true) { val p = parent[r] ?: break; if (p == r) break; r = p }
        var c = a
        while (c != r) { val n = parent[c]!!; parent[c] = r; c = n }
        return r
    }
    fun add(a: T) { parent.putIfAbsent(a, a) }
    fun join(a: T, b: T) { add(a); add(b); val x = find(a); val y = find(b); if (x != y) parent[x] = y }
    fun groups(): Collection<List<T>> = parent.keys.groupBy { find(it) }.values
}

const val GROUND = "0"

private fun isGround(name: String) = name == GROUND || name.equals("gnd", true)

fun Wire.contains(p: Pt): Boolean {
    val d = b - a; val e = p - a
    return d.x.toLong() * e.y == d.y.toLong() * e.x && p.x in minOf(a.x, b.x)..maxOf(a.x, b.x) && p.y in minOf(a.y, b.y)..maxOf(a.y, b.y)
}

/**
 * Works out the nets of every sheet from the drawing. Wires join where an *end* touches another wire;
 * two wires that merely cross do not connect. Same-named labels join within a sheet; power and ground join everywhere.
 */
fun deriveNets(circuit: Circuit, sch: SchematicLayout, lib: PartSource): Map<NetId, Net> = netMap(circuit, sch, lib).first

private val autoName = Regex("n\\d{3,}")

/** The nets, and which net each drawn point (pin, wire end or label) of each sheet is on. */
fun netMap(circuit: Circuit, sch: SchematicLayout, lib: PartSource): Pair<Map<NetId, Net>, Map<SheetId, Map<Pt, NetId>>> {
    val nets = LinkedHashMap<NetId, Net>(); val where = HashMap<SheetId, Map<Pt, NetId>>()
    for (sheet in circuit.sheets.keys) {
        val uf = UnionFind<Any>()
        val wires = sch.wires.filter { it.sheet == sheet }
        val labels = sch.labels.filter { it.sheet == sheet && it.kind != LabelKind.BUS }
        val pins = pinPositions(circuit, sch, lib, sheet)
        val points = LinkedHashSet<Pt>()
        pins.forEach { (_, p) -> uf.add(p); points += p }
        wires.forEach { uf.join(it.a, it.b); points += it.a; points += it.b }
        labels.forEach { uf.join(it.at, "label:" + if (isGround(it.name) || it.kind == LabelKind.GROUND) GROUND else it.name.lowercase()); points += it.at }
        // shortcut: O(points × wires); fine to a few thousand wires, index by row and column beyond that.
        for (p in points) for (w in wires) if (p != w.a && p != w.b && w.contains(p)) uf.join(p, w.a)

        val pinsAt = pins.groupBy({ uf.find(it.second) }, { it.first })
        val labelAt = labels.groupBy { uf.find(it.at) }
        var auto = 1
        val used = labels.mapTo(HashSet()) { it.name.lowercase() }
        val ofRoot = HashMap<Any, NetId>()
        val roots = points.mapTo(LinkedHashSet()) { uf.find(it) }
        // An unnamed net keeps its number while it keeps its pins, because plots and PCB tracks refer to it.
        val before = circuit.nets.values.filter { it.sheet == sheet && autoName.matches(it.name) && it.name !in used }.flatMap { n -> n.pins.map { it to n.name } }.toMap()
        val kept = HashMap<Any, String>()
        roots.filter { it !in labelAt }.flatMap { r -> pinsAt[r].orEmpty().mapNotNull(before::get).groupingBy { it }.eachCount().map { (n, k) -> Triple(r, n, k) } }
            .sortedByDescending { it.third }.forEach { (r, n, _) -> if (r !in kept && used.add(n)) kept[r] = n }
        for (root in roots) {
            val here = labelAt[root].orEmpty()
            val name = when {
                here.any { it.kind == LabelKind.GROUND || isGround(it.name) } -> GROUND
                here.isNotEmpty() -> here.minWith(compareBy({ it.kind != LabelKind.POWER }, { it.kind != LabelKind.PORT }, { it.name })).name
                else -> kept[root] ?: generateSequence { "n%03d".format(auto++) }.first { it !in used }
            }
            val id = NetId("${sheet.v}/$name"); ofRoot[root] = id
            val old = nets[id]?.pins.orEmpty()
            nets[id] = Net(id, name, sheet, old + pinsAt[root].orEmpty(), circuit.nets[id]?.netClass ?: "default")
        }
        where[sheet] = points.associateWith { ofRoot.getValue(uf.find(it)) }
    }
    return nets to where
}

/** Every drawn pin on a sheet with its grid position. */
fun pinPositions(circuit: Circuit, sch: SchematicLayout, lib: PartSource, sheet: SheetId): List<Pair<PinRef, Pt>> =
    sch.symbols.filter { it.sheet == sheet }.flatMap { s ->
        val def = circuit.parts[s.part]?.let { lib.of(circuit, it) }
        def?.units?.getOrNull(s.unit)?.pins.orEmpty().map { PinRef(s.part, it.t) to s.place.apply(Pt(it.x, it.y)) }
    }

/** Where 0 V is when nobody drew a ground: the minus side of the first voltage source, as on a real bench, or else the busiest net. Null when there is a ground. */
fun Circuit.assumedGround(): Net? {
    if (nets.values.any { it.name == GROUND }) return null
    val here = nets.values.filter { it.sheet == Sheet.ROOT && it.pins.size > 1 }
    return parts.values.filter { it.definition.v in SOURCES }.sortedBy { it.refDes }.firstNotNullOfOrNull { s -> here.firstOrNull { PinRef(s.id, TerminalId("-")) in it.pins } } ?: here.maxWithOrNull(compareBy<Net> { it.pins.size }.thenByDescending { it.name })
}
/** Ideal voltage sources: two of them across the same two points contradict each other. */
val SOURCES = setOf("vsource", "vsine", "vpulse", "vpwl", "vexp", "vsffm", "vam", "vnoise", "bv")

fun Project.withNets(lib: PartSource) = copy(circuit = circuit.copy(nets = deriveNets(circuit, schematic, lib)))

/** A set of connections with no opinion on where they came from. */
data class Netlist(val nets: Map<String, Set<PinRef>>) {
    fun netOf(pin: PinRef) = nets.entries.firstOrNull { pin in it.value }?.key
}

fun Circuit.intent(sheet: SheetId = Sheet.ROOT) =
    Netlist(nets.values.filter { it.sheet == sheet }.associate { it.name to it.pins })

data class PinMismatch(val pin: PinRef, val intentNet: String?, val actualNet: String?, val missing: Set<PinRef>, val extra: Set<PinRef>)

/**
 * Lists every pin whose neighbours differ. Net *names* do not matter, only which pins are together.
 * Pins of parts that are not placed in the physical view are ignored: not built yet is not a mistake.
 */
fun compareNetlists(intent: Netlist, actual: Netlist, placed: Set<PartId>): List<PinMismatch> {
    fun index(n: Netlist) = HashMap<PinRef, Pair<String, Set<PinRef>>>().also { m ->
        n.nets.forEach { (name, pins) -> val p = pins.filterTo(HashSet()) { it.part in placed }; p.forEach { m[it] = name to p } }
    }
    val i = index(intent); val a = index(actual)
    return (i.keys + a.keys).mapNotNull { pin ->
        val want = i[pin]?.second.orEmpty() - pin; val have = a[pin]?.second.orEmpty() - pin
        if (want == have) null else PinMismatch(pin, i[pin]?.first, a[pin]?.first, want - have, have - want)
    }.sortedWith(compareBy({ it.pin.part.v }, { it.pin.terminal.v }))
}

/** Rail holes come in fives with a gap between. The full board starts at column 3, so it has 830 holes; the half board has 400. */
private fun BoardType.railHole(col: Int) = hasRails && (col - if (this == BoardType.FULL) 3 else 1).let { it >= 0 && it % 6 < 5 && col <= columns - if (this == BoardType.FULL) 2 else 1 }

/** The metal strip a hole belongs to, or null when the board has no such hole. Holes on the same strip are the same piece of metal. */
fun Board.strip(h: Hole): String? {
    if (h.col !in 1..type.columns) return null
    return when (h.row) {
        "a", "b", "c", "d", "e" -> "$id:${h.col}:lower"
        "f", "g", "h", "i", "j" -> "$id:${h.col}:upper"
        "T+", "T-", "B+", "B-" -> if (!type.railHole(h.col)) null else "$id:${h.row}:" + if (splitRails && type == BoardType.FULL && h.col > type.columns / 2) "right" else "left"
        else -> null
    }
}

/** Marks the terminals of a part that lies on the table: they act as holes of their own, so wires can go to them. */
const val ON_TABLE = "@"
fun PartId.post(pad: String) = Hole(ON_TABLE + v, pad, 0)
/** Without these parts, and without the wires that went to their terminals. */
fun BreadboardLayout.without(gone: Set<PartId>): BreadboardLayout { val posts = gone.mapTo(HashSet()) { ON_TABLE + it.v }; return copy(parts = parts.filter { it.part !in gone }, jumpers = jumpers.filter { it.a.board !in posts && it.b.board !in posts }, probes = probes.filter { it.at.board !in posts }, notes = notes.filter { it.part !in gone }) }

/** The package a part has on the bench. A part without one, such as an ideal source, gets its terminals in order. */
fun PartDefinition.physical(part: Part): PackageMap = packages.firstOrNull { it.id == part.pkg } ?: packages.firstOrNull() ?: PackageMap("BLOCK", terminals.mapIndexed { i, t -> "${i + 1}" to t }.toMap())

fun BreadboardLayout.physicalNets(circuit: Circuit, lib: PartSource): Netlist {
    val uf = UnionFind<Any>()
    val byId = boards.associateBy { it.id }
    fun strip(h: Hole): Any = byId[h.board]?.strip(h) ?: h
    jumpers.forEach { uf.join(strip(it.a), strip(it.b)) }
    parts.forEach { p ->
        val part = circuit.parts[p.part] ?: return@forEach
        val def = lib.of(circuit, part) ?: return@forEach
        val map = def.physical(part)
        p.leads.forEach { (pad, hole) -> map.pads[pad]?.let { uf.join(PinRef(p.part, it), strip(hole)) } }
    }
    return Netlist(uf.groups().mapNotNull { g -> g.filterIsInstance<PinRef>().toSet().ifEmpty { null } }
        .sortedBy { s -> s.minOf { it.part.v + it.terminal.v } }.mapIndexed { i, s -> "b%03d".format(i + 1) to s }.toMap())
}

/** The project as the schematic sees it: without parts that so far exist only on the breadboard. */
fun Project.drawn(): Project { val sym = schematic.symbols.mapTo(HashSet()) { it.part }; val only = breadboard.parts.mapTo(HashSet()) { it.part } - sym; return if (only.isEmpty()) this else copy(circuit = circuit.copy(parts = circuit.parts - only)) }

/**
 * The project as it is really wired on the breadboard: only what is plugged in, joined by strips and jumpers.
 * Nets are called as in the schematic when they share most pins with one there, so the same point has the same name in both views.
 */
fun Project.built(lib: PartSource): Project {
    val placed = breadboard.parts.mapTo(HashSet()) { it.part }; val real = breadboard.physicalNets(circuit, lib); val plan = circuit.nets.values.filter { it.sheet == Sheet.ROOT }
    val shared = real.nets.flatMap { (r, pins) -> plan.mapNotNull { n -> val k = n.pins.count { it in pins }; if (k == 0) null else Triple(r, n.name, k) } }.sortedWith(compareByDescending<Triple<String, String, Int>> { it.third }.thenBy { it.second }.thenBy { it.first })
    val name = HashMap<String, String>(); val used = HashSet<String>(); for ((r, n, _) in shared) if (r !in name && used.add(n.lowercase())) name[r] = n
    for (r in real.nets.keys) if (r !in name) name[r] = generateSequence(r) { it + "x" }.first { used.add(it) }
    val nets = real.nets.entries.associate { (r, pins) -> val n = name.getValue(r); val id = NetId("${Sheet.ROOT.v}/$n"); id to Net(id, n, Sheet.ROOT, pins) }
    return copy(circuit = circuit.copy(parts = circuit.parts.filterKeys { it in placed }, nets = nets))
}
