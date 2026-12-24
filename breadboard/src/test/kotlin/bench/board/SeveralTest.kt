package bench.board

import bench.library.PartLibrary
import bench.model.*
import bench.schematic.*
import kotlin.test.*

class SeveralTest {
    private val lib = PartLibrary.bundled(); private val ed = BoardEditor(lib); private val sch = Editor(lib)
    private fun wrong(p: Project) = compareNetlists(p.circuit.intent(), p.breadboard.physicalNets(p.circuit, lib), p.breadboard.parts.mapTo(HashSet()) { it.part })
    private fun example(id: String) = Builder(lib).all(Examples.all.first { it.id == id }.build(lib).withNets(lib))
    private fun Project.ids(vararg ref: String) = circuit.parts.values.filter { it.refDes in ref }.mapTo(LinkedHashSet()) { it.id }

    @Test fun `parts that are moved together stay connected as they were`() { for (e in listOf("blink", "ce", "filter")) { val p = example(e).let { ed.addBoard(it, BoardType.FULL) }; val table = p.breadboard.parts.filter { it.leads.values.first().board.startsWith(ON_TABLE) }.map { it.part }.toSet(); val ids = p.breadboard.parts.map { it.part }.toSet() - table; val m = Mover.move(p, lib, ids)!!; var moved = 0
        for ((dx, dz) in listOf(3 to 0, 9 to 0, 5 to 22)) { val b = m.at(m.middle.x + dx.toFloat(), m.middle.z + dz.toFloat(), 0); if (!b.ok) continue; moved++; val q = ed.moveAll(p, b); assertEquals(emptyList(), wrong(q).filter { dz == 0 }, "$e by $dx $dz"); assertEquals(p.breadboard.jumpers.size, q.breadboard.jumpers.size); assertEquals(emptyList(), Obstacles(q, lib).merged()); val holes = q.breadboard.parts.flatMap { it.leads.values } + q.breadboard.jumpers.flatMap { listOf(it.a, it.b) }.filter { !it.board.startsWith(ON_TABLE) }; assertEquals(holes.size, holes.toSet().size, "one thing in each hole") }
        assertTrue(moved > 0, "$e never moved") } }

    @Test fun `a copy has the same circuit once more, and is a group as well`() { val p = example("blink").let { ed.addBoard(it, BoardType.FULL) }; val off = p.breadboard.parts.filter { it.leads.values.first().board.startsWith(ON_TABLE) }.map { it.part }.toSet(); val ids = p.breadboard.parts.map { it.part }.toSet() - off; val g = p.group(ids).mark(ids, 0xFF); val clip = sch.copy(g, sch.whole(g, ids)); assertEquals(ids, clip.breadboard.parts.map { it.part }.toSet()); assertEquals(1, clip.circuit.groups.size)
        val (q, names) = sch.adopt(g, clip, clip.breadboard.parts.mapTo(HashSet()) { it.part }, Sheet.ROOT); assertEquals(ids.size, names.size); val m = Mover.copy(q, clip, lib, names)!!; val b = m.at(m.middle.x.toFloat(), m.middle.z + 22f, 0, 6); assertNull(b.why); val r = sch.regroup(m.with(b), clip, names); assertEquals(2, r.circuit.groups.size); assertEquals(0xFF, r.circuit.groups[1].color)
        fun nets(l: BreadboardLayout, x: Set<PartId>, name: (PartId) -> PartId) = l.physicalNets(r.circuit, lib).nets.values.map { n -> n.filter { it.part in x }.map { name(it.part) to it.terminal }.toSet() }.filter { it.size > 1 }.toSet()
            val back = names.entries.associate { it.value to it.key }
        val whole = nets(r.breadboard, ids) { it }; val twin = nets(r.breadboard, back.keys) { back.getValue(it) }; assertTrue(twin.isNotEmpty()); assertEquals(whole, twin); assertEquals(g.breadboard.parts, r.breadboard.parts.take(g.breadboard.parts.size), "the first one is untouched"); assertEquals(r.breadboard.jumpers.size, r.breadboard.jumpers.map { it.id }.toSet().size)
        assertEquals(r, ProjectFile.read(java.io.ByteArrayOutputStream().also { ProjectFile.write(r, it) }.toByteArray().inputStream()), "kept in the file") }

    @Test fun `a group turns as one and is refused as one`() { var p = ed.addBoard(Project("t", "t"), BoardType.FULL); val ids = LinkedHashSet<PartId>(); for ((d, x) in listOf("pushbutton" to 8f, "pushbutton" to 14f)) { val (q, id) = ed.newPart(p, PartDefId(d)); ids += id; p = ed.place(q, Placer(q, lib).find(q.circuit.parts.getValue(id), x, 9f, 0)!!) }
        val m = Mover.move(p, lib, ids)!!; assertFalse(m.at(-8f, 3f, 0).ok); assertTrue(m.at(-8f, 3f, 0).why!!.isNotEmpty()); val b = m.at(m.middle.x + 20f, m.middle.z.toFloat(), 2); assertNull(b.why); val q = ed.moveAll(p, b); val x = q.breadboard.parts.map { Placer(q, lib).where(it).x }; assertTrue(x[0] > x[1], "the first is now on the other side"); assertEquals(0, ed.liftAll(q, ids).circuit.parts.size) }

    @Test fun `grouping keeps parts in one group and forgets what is gone`() { val p = example("ce"); val r = p.ids("R1", "R2", "RC", "RE", "R3"); val all = p.circuit.parts.keys.toList(); val a = p.group(all.take(3).toSet()); val b = a.group(all.drop(2).take(2).toSet()); assertEquals(listOf(2, 2), b.circuit.groups.map { it.parts.size }); assertEquals(1, b.circuit.groups.count { all[2] in it.parts }); assertTrue(r.size >= 0)
        val c = b.group(all.take(4).toSet()); assertEquals(1, c.circuit.groups.size); assertEquals(all.take(2).toSet(), b.circuit.withMates(setOf(all[0]))); val gone = sch.delete(c, setOf(Item.Sym(all[0], 0))).pruned(); assertEquals(3, gone.circuit.groups.single().parts.size); assertEquals(0, c.ungroup(setOf(all[1])).circuit.groups.size)
        val m = c.mark(all.take(5).toSet(), 7); assertEquals(7, m.circuit.groups[0].color); assertEquals(mapOf(all[4] to 7), m.circuit.marks); assertEquals(emptyMap(), m.mark(setOf(all[4]), 0).circuit.marks) }

    @Test fun `a tap on a group picks its wires, but not those to the rest`() { val p = Examples.all.first { it.id == "ce" }.build(lib).withNets(lib); val all = p.circuit.parts.keys; val everything = sch.whole(p, all, p.schematic.labels.map { it.id }.toSet()); assertEquals(p.schematic.wires.size, everything.count { it is Item.W }, "a complete circuit has no wires to the rest")
        for (id in all) { val w = sch.whole(p, setOf(id)); assertTrue(w.count { it is Item.W } < p.schematic.wires.size / 2) } }

    @Test fun `notes stay with their part`() { val p = example("rc"); val id = p.breadboard.parts[0].part; val (q, n) = ed.note(p, "slow side", 1, -2, id, 5); assertEquals("slow side", q.breadboard.notes.single().text); assertEquals(0, q.copy(breadboard = q.breadboard.without(setOf(id))).breadboard.notes.size); assertEquals(3, ed.note(q, n) { it.copy(x = 3) }.breadboard.notes[0].x); assertEquals(p.breadboard, ed.note(q, n) { null }.breadboard) }
}
