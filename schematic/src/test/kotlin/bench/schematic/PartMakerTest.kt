package bench.schematic

import bench.library.PartLibrary
import bench.model.*
import kotlin.math.*
import kotlin.test.*

class PartMakerTest {
    private val lib = PartLibrary.bundled(); private val maker = PartMaker(lib, Sim.runner)
    /** How far a model may be from each figure, in percent. Saturation hangs on more than resistance alone. */
    private fun allowed(label: String) = if ("Saturation" in label) 15.0 else 5.0
    private fun look(k: PartMaker.Kind, who: String, typed: Map<String, String>, seen: StringBuilder, told: MutableList<String>) { val t = runCatching { maker.test(k, typed) }.getOrElse { told += "$who: $it"; return }
        for (p in t.proofs) { val e = p.error; seen.append("%-14s %-42s %10s %10s %s\n".format(who, p.label, Units.format(p.wanted), p.got?.let { Units.format(it) }, e?.let { "%.1f %%".format(it) })); if (p.got == null || !p.got!!.isFinite() || e != null && abs(e) > allowed(p.label)) told += "$who: ${p.label} should be ${p.wanted} and is ${p.got}" }
        val f = assertNotNull(t.family); assertTrue(f.curves.isNotEmpty() && f.curves.all { c -> c.x.size == c.y.size && c.x.size > 20 && c.y.all { it.isFinite() } }, "$who: curves") }

    /** Doubles as a check of the library: its parts are built from datasheet figures in the same way. */
    @Test fun `a model does what its datasheet figures say, for every kind and every library part`() { val seen = StringBuilder(); val told = ArrayList<String>()
        for (k in PartMaker.KINDS) { look(k, k.id, emptyMap(), seen, told)
            for (d in lib.parts.values.filter { lib.maker(it.id) == k.maker && k.like(it) && k.maker != "opamp" }) look(k, d.id.v, k.figures.associate { f -> f.key to (lib.data(d.id)[f.key]?.toString() ?: "") }, seen, told) }
        java.io.File("build/parts-made.txt").writeText(seen.toString()); assertTrue(told.isEmpty(), told.joinToString("\n")) }

    @Test fun `a part that was made works in a circuit, on the breadboard and in a pack`() { for (k in PartMaker.KINDS) { val bodies = maker.bodies(k); assertTrue(bodies.isNotEmpty(), k.id); val own = maker.build(k, bodies.last(), "My 5 V part ${k.id}", emptyMap(), "p1")
        var (p, id) = Editor(lib).place(Project("x", "x"), own.definition, Placement(Pt(0, 0))); p = own.fill(p, id); val d = assertNotNull(lib.of(p.circuit, p.circuit.parts.getValue(id))); assertEquals(d.terminals.toSet(), own.model!!.nodes.toSet(), k.id); assertEquals(bodies.last().pkg, d.physical(p.circuit.parts.getValue(id)).id)
        // One end of a supply on every pin is circuit enough to see that the engine takes the model.
        pinPositions(p.circuit, p.schematic, lib, Sheet.ROOT).forEachIndexed { i, (r, at) -> p = p.copy(schematic = p.schematic.copy(labels = p.schematic.labels + Label("l$i", Sheet.ROOT, at, if (i == 0) "0" else "n$i", LabelKind.NET))) }
        val r = Sim.sim.simulate(p, ".op"); assertTrue(r.ok, "${k.id}: ${r.problems.map { it.what }} ${r.log.takeLast(400)}") } }

    @Test fun `slips are refused in words`() { val d = PartMaker.KINDS.first(); fun say(t: Map<String, String>) = assertFailsWith<ExprException> { maker.numbers(d, t) }.message!!
        assertTrue("missing" in say(mapOf("v1" to ""))); assertTrue("not a number" in say(mapOf("v1" to "abc"))); assertTrue("more than zero" in say(mapOf("v1" to "-1"))); assertTrue("less than" in say(mapOf("i1" to "20m"))); assertEquals("BC_550_C", maker.name("BC 550-C")) }
}
