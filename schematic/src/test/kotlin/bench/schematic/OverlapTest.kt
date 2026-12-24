package bench.schematic

import bench.library.PartLibrary
import bench.model.*
import kotlin.test.*

/** A wire and a part never lie on top of each other: the part goes into the wire, the wire stops at the pins, or it goes around. */
class OverlapTest {
    private val lib = PartLibrary.bundled(); private val ed = Editor(lib); private val draw = SchematicDrawing(lib); private val empty = Project("t", "t")
    private fun put(p: Project, def: String, at: Placement, ref: String) = ed.place(p, PartDefId(def), at, ref = ref).first
    /** As the screen does it: the part first snaps to the wire under it. */
    private fun drop(p: Project, def: String, at: Placement, ref: String) = put(p, def, ed.onto(p, PartDefId(def), at, Sheet.ROOT), ref)
    /** A wire from (0,0) to (40,0) with the named ends "a" and "b". */
    private fun ends(p: Project) = ed.label(ed.label(p, Pt(0, 0), "a", LabelKind.NET), Pt(40, 0), "b", LabelKind.NET)
    private fun line() = ends(ed.wire(empty, listOf(Pt(0, 0), Pt(40, 0))))
    private fun Project.pin(ref: String, i: Int): String? { val q = withNets(lib); val part = q.circuit.parts.values.first { it.refDes == ref }; val t = lib.of(q.circuit, part)!!.units[0].pins[i].t; return q.circuit.nets.values.firstOrNull { PinRef(part.id, t) in it.pins }?.name }
    private fun Project.at(ref: String, i: Int): Pt { val id = circuit.parts.values.first { it.refDes == ref }.id; val s = schematic.symbols.first { it.part == id }; val q = lib.of(circuit, circuit.parts.getValue(id))!!.units[0].pins[i]; return s.place.apply(Pt(q.x, q.y)) }
    private fun Project.ab() = withNets(lib).let { q -> val m = netMap(q.circuit, q.schematic, lib).second.getValue(Sheet.ROOT); m[Pt(0, 0)] != m[Pt(40, 0)] }
    private fun clean(p: Project, what: String = "") { for (s in p.schematic.symbols) { val b = draw.body(p, s); for (w in p.schematic.wires) assertFalse(maxOf(w.a.x, w.b.x) > b.x0 && minOf(w.a.x, w.b.x) < b.x1 && maxOf(w.a.y, w.b.y) > b.y0 && minOf(w.a.y, w.b.y) < b.y1, "$what: $w runs over ${p.circuit.parts[s.part]!!.refDes}") } }
    private fun inLine(p: Project, ref: String, what: String) { clean(p, what); assertEquals(setOf<String?>("a", "b"), setOf(p.pin(ref, 0), p.pin(ref, 1)), what) }

    @Test fun `a two-pin part dropped on or beside a wire goes into it, whichever way it was turned`() { for (def in listOf("resistor", "led_blue", "capacitor", "vsource", "inductor", "switch")) for (rot in 0..3) for (off in -1..1) inLine(drop(line(), def, Placement(Pt(20, off), rot), "X1"), "X1", "$def turned $rot, $off beside") }
    @Test fun `turning it once more swaps its ends`() { val u = drop(line(), "led_blue", Placement(Pt(20, 0), 0), "D1"); val v = drop(line(), "led_blue", Placement(Pt(20, 0), 2), "D1"); assertNotEquals(u.pin("D1", 0), v.pin("D1", 0)); assertEquals("a", u.pin("D1", 0)) }
    @Test fun `away from wires nothing snaps`() { val at = Placement(Pt(20, 9), 0); assertEquals(at, ed.onto(line(), PartDefId("resistor"), at, Sheet.ROOT)) }
    @Test fun `a part may still hang from a wire by one pin`() { val at = Placement(Pt(20, 3), 0); assertEquals(at, ed.onto(line(), PartDefId("resistor"), at, Sheet.ROOT)); val p = put(line(), "resistor", at, "R1"); assertFalse(p.ab()); assertEquals(1, listOf(p.pin("R1", 0), p.pin("R1", 1)).count { it == "a" || it == "b" }) }
    @Test fun `a loose part moved onto a wire goes into it`() { for (rot in 0..3) { val p = put(line(), "resistor", Placement(Pt(20, 20), rot), "R1"); val s = p.schematic.symbols.single(); inLine(ed.drop(p, setOf(Item.Sym(s.part, 0)), Pt(1, -19), Sheet.ROOT), "R1", "turned $rot") } }
    @Test fun `a chip dropped over a wire pushes it aside and the wire still conducts`() { for (y in -4..4) { val p = drop(line(), "74HC00", Placement(Pt(20, y)), "U1"); clean(p, "chip at $y"); if (p.schematic.symbols[0].let { s -> pinPositions(p.circuit, p.schematic, lib, Sheet.ROOT).none { it.second.y == 0 } }) assertFalse(p.ab(), "chip at $y") } }

    @Test fun `a wire drawn along a part stops at its pins`() { for (def in listOf("resistor", "led_blue", "vsource", "capacitor", "potentiometer")) for (y in -1..1) for (back in listOf(false, true)) {
        val p = put(empty, def, Placement(Pt(20, y), 3), "X1"); val b = draw.body(p, p.schematic.symbols[0]); if (!(b.y0 < 0 && b.y1 > 0)) continue; val g = listOf(Pt(0, 0), Pt(40, 0)); val q = ends(ed.wire(p, if (back) g.reversed() else g)); clean(q, def); assertTrue(q.ab(), "$def $y shorted")
        assertEquals(setOf<String?>("a", "b"), lib[def].units[0].pins.indices.filter { q.at("X1", it).y == y }.map { q.pin("X1", it) }.toSet(), "$def $y") } }
    @Test fun `a wire that starts at the far pin and runs through the part starts at the near pin`() { val p = put(empty, "resistor", Placement(Pt(20, 0), 3), "R1"); val far = if (p.at("R1", 0).x < 20) 0 else 1; val q = ends(ed.wire(p, listOf(p.at("R1", far), Pt(40, 0)))); clean(q); assertEquals("b", q.pin("R1", 1 - far)); assertNotEquals("b", q.pin("R1", far)) }
    @Test fun `a wire with a corner still reaches the pin it was aimed at`() { val p = put(empty, "resistor", Placement(Pt(40, 3), 0), "R1"); val low = if (p.at("R1", 0).y > p.at("R1", 1).y) 0 else 1; val top = p.at("R1", 1 - low); assertEquals(Pt(40, 0), top); val q = ed.label(ed.wire(p, listOf(Pt(0, 6), Pt(40, 6), top)), Pt(0, 6), "a", LabelKind.NET); clean(q); assertEquals("a", q.pin("R1", 1 - low)); assertNotEquals("a", q.pin("R1", low)) }
    @Test fun `a wire that crosses the leg of a part joins that pin`() { val p = put(empty, "resistor", Placement(Pt(20, 0), 0), "R1"); val pin = p.at("R1", 0); val y = if (pin.y > 0) pin.y - 1 else pin.y + 1; val q = ed.label(ed.wire(p, listOf(Pt(0, y), Pt(40, y))), Pt(0, y), "a", LabelKind.NET); clean(q); assertEquals("a", q.pin("R1", 0)); assertNotEquals("a", q.pin("R1", 1)) }
    @Test fun `a wire across the middle of a part goes around it and joins nothing`() { for (def in listOf("resistor", "74HC00")) { val p = put(empty, def, Placement(Pt(20, 0), 0), "X1"); val q = ends(ed.wire(p, listOf(Pt(0, 0), Pt(40, 0)))); if (def == "74HC00" && pinPositions(p.circuit, p.schematic, lib, Sheet.ROOT).any { it.second.y == 0 }) continue; clean(q, def); assertFalse(q.ab()); assertEquals(1, q.withNets(lib).circuit.nets.values.count { it.name == "a" || it.name == "b" }); assertTrue(q.withNets(lib).circuit.nets.values.none { (it.name == "a" || it.name == "b") && it.pins.isNotEmpty() }) } }
    @Test fun `a wire that ends inside a part joins the nearest pin`() { val p = put(empty, "resistor", Placement(Pt(20, 0), 3), "R1"); val near = if (p.at("R1", 0).x < 20) 0 else 1; val q = ed.label(ed.wire(p, listOf(Pt(0, 0), Pt(19, 0))), Pt(0, 0), "a", LabelKind.NET); clean(q); assertEquals("a", q.pin("R1", near)); assertNotEquals("a", q.pin("R1", 1 - near)) }
    @Test fun `a part dropped on a joint keeps every branch`() { val p = ed.wire(line(), listOf(Pt(20, 0), Pt(20, 20))); val q = drop(p, "resistor", Placement(Pt(20, 0), 3), "R1"); inLine(q, "R1", "joint"); val m = netMap(q.circuit, q.schematic, lib).second.getValue(Sheet.ROOT); assertTrue(m[Pt(20, 20)] in setOf(m[Pt(0, 0)], m[Pt(40, 0)])) }

    @Test fun `random drawings never overlap and never lose a connection`() {
        val defs = listOf("resistor", "led_blue", "vsource", "capacitor", "potentiometer", "2N3904", "74HC00", "LM358", "switch"); var steps = 0; val over = ArrayList<String>(); var slow = 0L
        fun Project.crossed() = schematic.symbols.flatMap { s -> val b = draw.body(this, s); schematic.wires.filter { w -> maxOf(w.a.x, w.b.x) > b.x0 && minOf(w.a.x, w.b.x) < b.x1 && maxOf(w.a.y, w.b.y) > b.y0 && minOf(w.a.y, w.b.y) < b.y1 }.map { "$it over ${circuit.parts[s.part]!!.refDes}" } }.toSet()
        for (seed in 1..40) { val r = kotlin.random.Random(seed); var p = empty; fun spot() = Pt(r.nextInt(-30, 31), r.nextInt(-20, 21))
            for (i in 0 until 24) { val was = p; val nets = p.withNets(lib).circuit.nets.values.map { it.pins }.filter { it.size > 1 }; val t = System.nanoTime(); val wire = i > 4 && r.nextInt(3) > 0
                if (wire) { val a = spot(); val b = spot(); p = ed.wire(p, ed.route(a, b, r.nextBoolean())) } else { val d = PartDefId(defs.random(r)); val at = ed.onto(p, d, Placement(spot(), r.nextInt(4)), Sheet.ROOT)
                    // Two parts on top of each other is another matter.
                    val u = lib[d.v].units[0]; val b = draw.place(draw.bounds(u), at).grow(1.0); if (lib[d.v].units.size > 1 || p.schematic.symbols.any { draw.box(p, it).meets(b) }) continue; p = ed.place(p, d, at).first }
                slow = maxOf(slow, System.nanoTime() - t); steps++; (p.crossed() - was.crossed()).forEach { over += "seed $seed step $i ${if (wire) "wire" else "part"}: $it" }
                if (wire) { val now = p.withNets(lib).circuit.nets.values.map { it.pins }; nets.forEach { old -> assertTrue(now.any { it.containsAll(old) }, "seed $seed step $i lost $old") } } } }
        assertTrue(over.size * 100 <= steps, "${over.size} overlaps in $steps steps, slowest ${slow / 1_000_000} ms\n" + over.take(12).joinToString("\n")); println("overlaps ${over.size} of $steps, slowest ${slow / 1_000_000} ms") }

    private fun Project.wireAt(x: Int, y: Int) = schematic.wires.single { it.contains(Pt(x, y)) }
    private fun Project.joins(a: Pt, b: Pt) = withNets(lib).let { q -> val m = netMap(q.circuit, q.schematic, lib).second.getValue(Sheet.ROOT); m[a] != null && m[a] == m[b] }
    /** The stub to ground goes straight on from the left side of the loop, whichever of the two was drawn first. */
    @Test fun `deleting the wire to ground leaves the loop alone`() { val left = listOf(Pt(0, 0), Pt(0, 30)); val side = listOf(Pt(0, 20), Pt(30, 20), Pt(30, 0))
        for (order in listOf(listOf(left, side), listOf(side, left))) { val p = order.fold(empty) { q, w -> ed.wire(q, w) }; assertTrue(p.joins(Pt(0, 0), Pt(30, 0)) && p.joins(Pt(0, 30), Pt(30, 0)))
            assertEquals(4, p.schematic.wires.size); assertEquals(4, p.schematic.wires.map { it.id }.toSet().size)
            val q = ed.delete(p, setOf(Item.W(p.wireAt(0, 25).id))); assertTrue(q.joins(Pt(0, 0), Pt(30, 0)), "the loop is whole"); assertEquals(3, q.schematic.wires.size)
            val r = ed.delete(p, setOf(Item.W(p.wireAt(0, 10).id))); assertTrue(r.joins(Pt(0, 30), Pt(30, 0))); assertTrue(r.schematic.wires.none { it.contains(Pt(0, 10)) }) } }
    @Test fun `an old drawing is split too, and wires that only cross are not`() { val w = { id: String, a: Pt, b: Pt -> Wire(id, Sheet.ROOT, a, b) }
        val p = ed.tidy(empty.copy(schematic = SchematicLayout(wires = listOf(w("w1", Pt(0, 0), Pt(0, 30)), w("w2", Pt(0, 20), Pt(20, 20)), w("w3", Pt(10, 0), Pt(10, 40))))), Sheet.ROOT)
        assertEquals(4, p.schematic.wires.size); assertEquals(p, ed.tidy(p, Sheet.ROOT)); assertFalse(p.joins(Pt(0, 0), Pt(10, 0))) }
    @Test fun `once a branch is gone the straight wire is one piece again`() { val p = ed.wire(ed.wire(empty, listOf(Pt(0, 0), Pt(0, 30))), listOf(Pt(0, 20), Pt(30, 20))); assertEquals(3, p.schematic.wires.size)
        assertEquals(1, ed.delete(p, setOf(Item.W(p.wireAt(10, 20).id))).schematic.wires.size) }
    @Test fun `a lock is remembered and says what it holds`() { val p = put(put(empty, "resistor", Placement(Pt(0, 0)), "R1"), "resistor", Placement(Pt(20, 0)), "R2"); val all = p.schematic.symbols.mapTo(HashSet<Item>()) { Item.Sym(it.part, it.unit) }; val one = setOf(all.first())
        val q = ed.lock(p, one, true); assertEquals(one, ed.locked(q, all)); assertEquals(q, ProjectFile.read(java.io.ByteArrayInputStream(java.io.ByteArrayOutputStream().also { ProjectFile.write(q, it) }.toByteArray()))); assertEquals(p, ed.lock(q, all, false)) }
}
