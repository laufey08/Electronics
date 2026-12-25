package bench.model

/** The colours for highlighting, and what to call them. */
val HIGHLIGHTS = listOf("Yellow" to 0xF5C518, "Green" to 0x2FB36A, "Blue" to 0x2F86EB, "Orange" to 0xF08A24, "Pink" to 0xE5589A, "Purple" to 0x8A5CD6)

/** People gave it a name, so it is shown. */
val PartGroup.named get() = !Regex("Group \\d+").matches(name)
fun Circuit.groupOf(id: PartId): PartGroup? = groups.firstOrNull { id in it.parts }
/** Everything that is picked together with these parts. */
fun Circuit.withMates(ids: Set<PartId>): Set<PartId> = ids + groups.filter { g -> g.parts.any { it in ids } }.flatMap { it.parts }
private fun Project.groups(f: (List<PartGroup>) -> List<PartGroup>) = copy(circuit = circuit.copy(groups = f(circuit.groups)))

/** Makes one group. Groups that lose parts to it stay as long as two are left. */
fun Project.group(parts: Set<PartId>, labels: Set<String> = emptySet()): Project { val names = circuit.groups.mapTo(HashSet()) { it.name }; val ids = circuit.groups.mapTo(HashSet()) { it.id }; val n = generateSequence(1) { it + 1 }
    // A new group of whole old ones takes over what they were called, when there was only one.
    val old = circuit.groups.filter { parts.containsAll(it.parts) }; val one = old.singleOrNull()
    return groups { l -> l.filter { it !in old }.map { it.copy(parts = it.parts - parts, labels = it.labels - labels) } + PartGroup(n.map { "g$it" }.first { it !in ids }, one?.name ?: n.map { "Group $it" }.first { it !in names }, parts, labels, one?.color ?: 0) }.pruned() }
fun Project.ungroup(parts: Set<PartId>): Project = groups { l -> l.filter { g -> g.parts.none { it in parts } } }
fun Project.regroup(id: String, f: (PartGroup) -> PartGroup): Project = groups { l -> l.map { if (it.id == id) f(it) else it } }
/** Highlights parts, or, with colour 0, stops doing so. A whole group is highlighted as one. */
fun Project.mark(parts: Set<PartId>, color: Int): Project { val whole = circuit.groups.filter { parts.containsAll(it.parts) }; val single = parts - whole.flatMap { it.parts }.toSet()
    return groups { l -> l.map { if (it in whole) it.copy(color = color) else it } }.let { p -> p.copy(circuit = p.circuit.copy(marks = p.circuit.marks - parts + if (color == 0) emptyMap() else single.associateWith { color })) } }
/** The circuit alone, without what is only there for the eye. */
val Circuit.bare get() = if (groups.isEmpty() && marks.isEmpty()) this else copy(groups = emptyList(), marks = emptyMap())
/** Without what belongs to parts that are gone: places on the circuit board, programs, groups and highlights. A single part is no group. */
fun Project.pruned(): Project { val c = circuit
    if (pcb.parts.any { it.part !in c.parts } || firmware.any { it.part !in c.parts }) return copy(pcb = pcb.copy(parts = pcb.parts.filter { it.part in c.parts }), firmware = firmware.filter { it.part in c.parts }).pruned()
    if (c.groups.isEmpty() && c.marks.isEmpty() && breadboard.notes.isEmpty()) return this; val words = schematic.labels.map { it.id } + schematic.directives.map { it.id }; val placed = breadboard.parts.mapTo(HashSet()) { it.part }
    val g = c.groups.map { it.copy(parts = it.parts.filterTo(LinkedHashSet()) { q -> q in c.parts }, labels = it.labels.filterTo(LinkedHashSet()) { q -> q in words }) }.filter { it.parts.isNotEmpty() && it.parts.size + it.labels.size > 1 }
    val r = copy(circuit = c.copy(groups = g, marks = c.marks.filterKeys { it in c.parts }), breadboard = breadboard.copy(notes = breadboard.notes.filter { it.part == null || it.part in placed })); return if (r == this) this else r }

/** Wires that hold these parts together: each end is in a strip with one of their pins, or in a rail while the other is. */
fun BreadboardLayout.among(ids: Set<PartId>): List<Jumper> { val by = boards.associateBy { it.id }; fun metal(h: Hole): Any = by[h.board]?.strip(h) ?: h
    val mine = parts.filter { it.part in ids }.flatMapTo(HashSet()) { b -> b.leads.values.map(::metal) }
    return jumpers.filter { j -> val a = metal(j.a) in mine; val b = metal(j.b) in mine; a && (b || j.b.onRail) || b && j.a.onRail } }
val Hole.onRail get() = !board.startsWith(ON_TABLE) && row.length > 1
/** Only these parts, with the wires between them and their notes. */
fun BreadboardLayout.only(ids: Set<PartId>) = copy(parts = parts.filter { it.part in ids }, jumpers = among(ids), probes = emptyList(), notes = notes.filter { it.part in ids })
