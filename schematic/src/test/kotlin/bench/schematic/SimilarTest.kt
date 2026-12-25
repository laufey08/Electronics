package bench.schematic

import bench.library.PartLibrary
import bench.model.*
import kotlin.test.*

class SimilarTest {
    private val lib = PartLibrary.bundled(); private val s = Similar(lib)
    @Test fun `suggestions fit the drawing and name what differs`() { val l = s.of(lib["2N3904"]); val ids = l.map { it.def.id.v }; assertTrue("2N2222A" in ids, "$ids"); assertTrue(ids.none { it.startsWith("2N39") && it != "2N3904" }, "a PNP is no substitute")
        val bc = l.first { it.def.id.v == "BC547" }.unlike; assertTrue(bc.any { "Order of the pins" in it.what && it.worse && it.there == "C B E" }, "${bc.map { it.what }}"); assertTrue(bc.any { it.what == "Highest collector current" && it.worse && it.there == "100 mA" }, "${bc.map { it.there }}")
        assertTrue("74LS00" in s.of(lib["74HC00"]).map { it.def.id.v }, "${s.of(lib["74HC00"]).map { it.def.id.v }}"); assertTrue(s.of(lib["74HC00"]).first { it.def.id.v == "74LS00" }.unlike.any { it.what == "Supply" }) }
    @Test fun `every suggestion can take the place of the part`() { var n = 0; for (d in lib.parts.values) for (o in s.of(d)) { n++; assertEquals(d.terminals, o.def.terminals); val (p, id) = Editor(lib).place(Project("x", "x"), d.id, Placement(Pt(0, 0))); val q = s.swap(p, id, o.def); assertEquals(pinPositions(p.circuit, p.schematic, lib, Sheet.ROOT).toSet(), pinPositions(q.circuit, q.schematic, lib, Sheet.ROOT).toSet()) }; assertTrue(n > 400, "$n") }
}
