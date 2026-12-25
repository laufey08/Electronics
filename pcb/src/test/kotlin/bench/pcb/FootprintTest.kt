package bench.pcb

import bench.library.PartLibrary
import bench.model.*
import java.io.File
import kotlin.math.*
import kotlin.test.*

class FootprintTest {
    private val lib = PartLibrary.bundled()
    private val all = lib.parts.values.flatMap { d -> d.packages.map { pk -> Triple(d, pk, Footprints.of(d, Part(PartId("p"), "X1", d.id, pkg = pk.id))!!) } }

    @Test fun `every package has copper for each of its pins, and nothing touches`() { val bad = ArrayList<String>()
        for ((d, pk, f) in all.distinctBy { it.second.id }) { val miss = pk.pads.keys.filter { k -> f.pads.none { it.number == k } }; if (miss.isNotEmpty()) bad += "${pk.id} (${d.id}): no pad $miss"
            if (f.id != pk.id && f.id != "DIP-4") bad += "${pk.id} is ${f.id}"; if (f.trust == Trust.LEADS) println("${pk.id}: wires") }
        for (f in all.map { it.third }.distinctBy { it.id } + Footprints.more.map { Footprints.named(it) ?: error("no $it") }) { val at = Placed(all[0].let { Part(PartId("p"), "X1", it.first.id) }, all[0].first, f, PcbPart(PartId("p"), Nm(0, 0))); for (a in f.pads) { if (a.through && a.plated && min(a.w, a.h) < min(a.hw, a.hh) + mm(0.3)) bad += "${f.id} pad ${a.number}: ring too thin"
            for (b in f.pads) if (a !== b && a.number != b.number) { val gap = at.blob(a).gap(at.blob(b)); if (gap < mm(0.149)) bad += "${f.id}: ${a.number} and ${b.number} are ${gap / MM} mm apart" } } }
        assertEquals(emptyList(), bad.distinct()) }
    @Test fun `own footprints are checked and come back from their name`() { val o = Footprints.Own(Footprints.Kind.DUAL, 10, 1.0, 6.0, 0.6, 1.5, 0.0, 5.0, 4.0); assertNull(o.fault); val f = Footprints.named(o.id)!!; assertEquals(10, f.pads.size); assertEquals(mm(3.0), f.pads[0].y); assertEquals(mm(-2.0), f.pads[0].x); assertEquals(mm(-2.0), f.pads[9].x)
        for (k in Footprints.Kind.entries) { val n = mapOf(Footprints.Kind.TWO to 2, Footprints.Kind.QUAD to 16)[k] ?: 6; assertEquals(n, Footprints.named(Footprints.Own(k, n, 1.27, 8.0, 0.6, 1.5, 0.0, 5.0, 4.0).id)?.pads?.size, "$k") }
        for (bad in listOf("own:", "own:DUAL/9/1/6/0.6/1.5/0/5/4", "own:ROW/3/1/0/1.2/1/0/5/4", "own:ROW/3/NaN/0/1/1/0/5/4", "own:ROW/3/2.54/0/1/1/0.9/5/4", "own:ROW/99999/2.54/0/1/1/0/5/4")) assertNull(Footprints.named(bad), bad) }
    /** For tools/check_footprints.py, which compares them with KiCad's, and for tools/parts_md.py. */
    @Test fun `write them down`() { File("build/part-footprints.txt").also { it.parentFile.mkdirs() }.writeText(all.distinctBy { it.first.id }.sortedBy { it.first.id.v }.joinToString("\n", postfix = "\n") { (d, _, f) -> "${d.id.v}\t${f.id}\t${f.trust}" })
        val f = File("build/footprints.txt"); f.parentFile.mkdirs(); f.writeText((all.map { it.third } + Footprints.more.map { Footprints.named(it)!! }).distinctBy { it.id }.joinToString("\n") { p -> p.id + "|" + p.trust + "|" + p.pads.joinToString(" ") { "${it.number.ifEmpty { "-" }},${it.x.mm()},${it.y.mm()},${it.w.mm()},${it.h.mm()},${it.hw.mm()}" } + "|" + listOf(p.body.l, p.body.t, p.body.r, p.body.b).joinToString(",") { "${it.mm()}" } }) }

    /** With the rules a new board starts with, no part of the library may be a fault by itself. */
    @Test fun `every footprint keeps the first rules`() { val ring = PcbLayout().rule.ring; val bad = all.map { it.third }.distinctBy { it.id }.filter { f -> f.pads.any { it.through && it.plated && minOf(it.w - it.hw, it.h - it.hh) / 2 < ring } }.map { it.id }; assertEquals(emptyList(), bad) }
}
