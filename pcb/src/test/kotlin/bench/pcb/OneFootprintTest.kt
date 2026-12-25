package bench.pcb

import bench.board.Sink
import bench.library.PartLibrary
import bench.model.*
import java.io.File
import kotlin.random.Random
import kotlin.test.*

class OneFootprintTest {
    private val lib = PartLibrary.bundled(); private val kicad = KiCadBoard(lib)
    private val mod = """(footprint "Two" (version 20211014) (generator pcbnew) (layer "F.Cu") (attr through_hole)
        (fp_line (start -2 -2) (end 7 2) (layer "F.CrtYd") (width 0.05))
        (pad "1" thru_hole rect (at 0 0) (size 1.6 1.6) (drill 0.8) (layers *.Cu *.Mask))
        (pad "2" thru_hole circle (at 5 0) (size 1.6 1.6) (drill 0.8) (layers *.Cu *.Mask))
        (pad "" np_thru_hole circle (at 2.5 1) (size 1 1) (drill 1) (layers *.Cu *.Mask)))"""

    @Test fun `a KiCad footprint takes the place of our own`() { val (id, notes) = kicad.footprint(mod); assertEquals(emptyList(), notes); val f = assertNotNull(Footprints.named(id)); assertEquals(listOf("1", "2", ""), f.pads.map { it.number }); assertEquals(mm(5.0), f.pads[1].x - f.pads[0].x); assertEquals(mm(0.8), f.pads[0].hw); assertEquals(mm(8.5), f.body.w)
        val d = lib["resistor"]!!; assertEquals(id, Footprints.of(d, Part(PartId("r"), "R1", d.id, values = mapOf(Footprints.OWN to id)))!!.id) }

    @Test fun `damaged footprints give words and never a crash`() { val r = Random(7); var good = 0; repeat(500) { val b = StringBuilder(mod); repeat(1 + r.nextInt(4)) { val i = r.nextInt(b.length); when (r.nextInt(3)) { 0 -> b.deleteCharAt(i); 1 -> b.insert(i, "()\"9-e\n"[r.nextInt(7)]); else -> b.setLength(maxOf(9, i)) } }
        try { assertNotNull(Footprints.named(kicad.footprint(b.toString()).first), b.toString()); good++ } catch (e: IllegalArgumentException) { assertFalse(e.message.isNullOrBlank()) } }; assertTrue(good > 50, "$good") }

    @Test fun `every footprint of KiCad at hand opens`() { val dir = File(System.getenv("BENCH_FOOTPRINTS") ?: return); val bad = ArrayList<String>(); var n = 0; dir.walk().filter { it.extension == "kicad_mod" }.forEach { f -> n++; try { val (id, _) = kicad.footprint(f.readText()); if (Footprints.named(id) == null) bad += "${f.name}: not kept" } catch (e: Exception) { bad += "${f.name}: $e" } }; File("build/footprints-kicad.txt").writeText("$n\n" + bad.joinToString("\n")) ; assertTrue(bad.size < n / 50, bad.take(30).joinToString("\n")) }

    @Test fun `a heatsink takes room behind the part`() { val d = lib.parts.values.first { it.packages.firstOrNull()?.id == "TO-220" }; val p = Part(PartId("q"), "Q1", d.id); val a = Footprints.of(d, p)!!; val b = Footprints.of(d, p.copy(values = mapOf(Sink.KEY to "MEDIUM")))!!
        assertEquals(a.pads, b.pads); assertEquals(a.body.b, b.body.b); assertEquals(a.body.t - mm(13.0), b.body.t); assertEquals(mm(35.0), b.body.w); assertTrue(b.tall > 40) }
}
