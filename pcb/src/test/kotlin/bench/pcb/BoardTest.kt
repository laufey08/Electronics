package bench.pcb

import bench.library.PartLibrary
import bench.model.*
import bench.schematic.Examples
import java.io.File
import kotlin.math.*
import kotlin.test.*

/** The examples as circuit boards, from the drawing to finished copper. */
class BoardTest {
    private val lib = PartLibrary.bundled(); private val edit = BoardEdit(lib)
    fun board(id: String): Project = Examples.all.first { it.id == id }.build(lib).withNets(lib)

    @Test fun `every example becomes a board without faults`() { val bad = java.util.Collections.synchronizedList(ArrayList<String>())
        Examples.all.parallelStream().forEach { e -> val p = board(e.id); if (p.circuit.sheets.size > 1 || boardParts(p, lib).size < 2) return@forEach
            var t = System.nanoTime(); fun ms() = ((System.nanoTime() - t) / 1_000_000).also { t = System.nanoTime() }
            val a = Arrange(p, lib); val q = edit.frame(a.place()); val place = ms(); val (z, r) = autoroute(q, lib); val route = ms(); val v = BoardView(z, lib).filled(); val f = v.faults(); val check = ms()
            println("${e.id}: ${v.placed.size} parts ${z.pcb.outline.let { o -> "${(o.maxOf { it.x } - o.minOf { it.x }) / MM}x${(o.maxOf { it.y } - o.minOf { it.y }) / MM}" }} place $place ms, route $route ms, ${r.tracks.size} tracks ${r.vias.size} vias, ${r.rounds} rounds, ${r.left.size} left, ${r.narrow} narrow, check $check ms")
            File("build/svg").mkdirs(); File("build/svg/${e.id}.svg").writeText(v.svg())
            f.filter { it.kind.stops }.take(4).forEach { bad += "${e.id}: ${it.say}" } }
        assertEquals(emptyList<String>(), bad.toList()) }

    /** Chips and resistors with random connections between near neighbours, much denser than a hobby board. */
    private fun random(seed: Int, chips: Int, small: Int, pkg: String, pkg2: String): Project { val rnd = kotlin.random.Random(seed); val ic = lib.parts.values.first { d -> d.packages.any { it.id == pkg } && d.packages.any { it.id == "DIP-14" } }; val parts = LinkedHashMap<PartId, Part>()
        repeat(chips) { parts[PartId("u$it")] = Part(PartId("u$it"), "U${it + 1}", ic.id, pkg = pkg) }; repeat(small) { parts[PartId("r$it")] = Part(PartId("r$it"), "R${it + 1}", PartDefId("resistor"), pkg = pkg2) }
        val gnd = ic.terminals.first { it.v in setOf("GND", "VSS", "V-") }; val vcc = ic.terminals.first { it.v in setOf("VCC", "VDD", "V+") }; val nets = ArrayList<Pair<String, MutableSet<PinRef>>>(); nets += "0" to (0 until chips).mapTo(HashSet()) { PinRef(PartId("u$it"), gnd) }; nets += "VCC" to (0 until chips).mapTo(HashSet()) { PinRef(PartId("u$it"), vcc) }
        val pins = (parts.values.flatMap { p -> lib.of(Circuit(), p)!!.terminals.filter { it != gnd && it != vcc }.map { PinRef(p.id, it) } }).shuffled(rnd).toMutableList(); var i = 0; while (pins.size > 1) { val a = pins.removeAt(0); val k = a.part.v.drop(1).toInt() * chips / (if (a.part.v[0] == 'u') chips else small); val near = pins.filter { b -> b.part != a.part && abs(b.part.v.drop(1).toInt() * chips / (if (b.part.v[0] == 'u') chips else small) - k) <= 1 }; if (near.isEmpty()) continue; val set = hashSetOf(a); repeat(if (rnd.nextInt(4) == 0) 2 else 1) { near.randomOrNull(rnd)?.let { set += it } }; pins -= set; nets += "s${i++}" to set }
        return Project("x", "x", Circuit(parts = parts, nets = nets.associate { (n, s) -> NetId("${Sheet.ROOT.v}/$n").let { it to Net(it, n, Sheet.ROOT, s) } })) }

    @Test fun `dense random boards`() { val bad = java.util.Collections.synchronizedList(ArrayList<String>())
        class Case(val name: String, val chips: Int, val small: Int, val pkg: String, val r: String, val layers: Int, val pour: Boolean, val left: Int)
        listOf(Case("dip2", 8, 16, "DIP-14", "AXIAL-10.16", 2, false, 0), Case("so2", 10, 24, "SOIC-14", "0805", 2, false, 4), Case("so2pour", 10, 24, "SOIC-14", "0805", 2, true, 4), Case("so4", 20, 40, "SOIC-14", "0805", 4, true, 4), Case("dip1", 2, 6, "DIP-14", "AXIAL-10.16", 1, false, 4)).parallelStream().forEach { c -> val p0 = random(7, c.chips, c.small, c.pkg, c.r).let { edit.layers(it, c.layers) }; var t = System.nanoTime(); fun ms() = ((System.nanoTime() - t) / 1_000_000).also { t = System.nanoTime() }
            var p = edit.frame(Arrange(p0, lib).place()); if (c.pour) for (l in p.pcb.layers.takeLast(1)) p = edit.pour(p, p.circuit.nets.keys.first { it.v.endsWith("/0") }, l, p.pcb.outline); val place = ms(); val (z, r) = autoroute(p, lib, seconds = 40); val route = ms(); val v = BoardView(z, lib).filled(); val f = v.faults(); val check = ms()
            println("${c.name}: ${v.placed.size} parts ${v.nets.size} nets ${z.pcb.outline.let { o -> "${(o.maxOf { it.x } - o.minOf { it.x }) / MM}x${(o.maxOf { it.y } - o.minOf { it.y }) / MM}" }} place $place ms, route $route ms, ${r.tracks.size} tracks ${r.vias.size} vias, ${r.rounds} rounds, ${r.left.size} left, ${r.narrow} narrow, check $check ms, open ${v.guides.size}")
            File("build/svg").mkdirs(); File("build/svg/${c.name}.svg").writeText(v.svg()); if (v.guides.size > c.left) bad += "${c.name}: ${v.guides.size} not joined"; f.filter { it.kind.stops && it.kind != Fault.Kind.OPEN }.take(4).forEach { bad += "${c.name}: ${it.say}" } }
        assertEquals(emptyList<String>(), bad.toList()) }
}
