package bench.pcb

import bench.library.PartLibrary
import bench.model.*
import bench.schematic.KiCad
import java.io.File
import kotlin.test.*

class KiCadBoardTest {
    private val lib = PartLibrary.bundled()
    @Test fun `KiCad's own boards open with their copper in place`() { val dir = System.getenv("BENCH_KICAD")?.let(::File) ?: return; val out = StringBuilder(); File("build/kicad").mkdirs()
        for (f in dir.walk().filter { it.extension == "kicad_pcb" }.sorted()) for (alone in listOf(false, true)) { val n = f.nameWithoutExtension + if (alone) "-alone" else ""; val t = System.nanoTime()
            try { val files = f.parentFile.walk().filter { it.extension == "kicad_sch" }.associate { it.relativeTo(f.parentFile).path to it.readText() }; val main = f.nameWithoutExtension + ".kicad_sch"; if (!alone && main !in files) continue
                val o = KiCadBoard(lib).import(f.readText(), n, if (alone) null else KiCad(lib).import(files, main, n)); ProjectFile.check(o.project.copy(id = "x")); val ms = (System.nanoTime() - t) / 1_000_000; val v = BoardView(o.project, lib); val w = v.filled()
                out.append("$n: ${v.placed.size} parts, ${v.layout.tracks.size} tracks, ${v.layout.vias.size} vias, ${v.layout.pours.size} pours, ${v.layout.holes.size} holes, outline ${v.layout.outline.size}, waiting ${v.waiting.size}, missing ${w.guides.size}, $ms ms\n"); o.notConverted.filter { "BENCH has no" !in it }.forEach { out.append("    $it\n") }
                w.guides.take(3).forEach { g -> out.append("    MISSING ${w.name(g.net)} ${g.from.name} to ${g.to.name}\n") }; File("build/kicad/$n.svg").writeText(w.svg())
            } catch (e: Exception) { out.append("$n: FAILED ${if (e is IllegalArgumentException) "" else e.stackTraceToString().take(600)} ${e.message}\n") } }
        File("build/kicad.txt").writeText(out.toString()) }

    /** Boards that BENCH writes, read again by BENCH. KiCad itself is asked with tools/ask_kicad_board.py. */
    @Test fun `our boards survive the way to KiCad and back`() { val edit = BoardEdit(lib); val dir = File("build/kicadout").also { it.deleteRecursively() }
        for (id in listOf("mic", "blink", "barrier", "psu", "smd")) { val p = bench.schematic.Examples.all.first { it.id == if (id == "smd") "blink" else id }.build(lib).let { p -> if (id != "smd") p else p.copy(circuit = p.circuit.copy(parts = LinkedHashMap(p.circuit.parts.mapValues { (_, q) -> if (q.refDes.first() !in "RC" || "electrolytic" in q.definition.v) q else q.copy(values = q.values + (Footprints.OWN to "0805")) }))) }.withNets(lib)
            var q = edit.corners(edit.frame(Arrange(p, lib).place(), mm(8.0))); if (id == "barrier") q = edit.flip(q, setOf(q.pcb.parts.last().part)); if (id == "smd") q = edit.flip(q.copy(pcb = q.pcb.copy(copperLayers = 4)), q.pcb.parts.takeLast(3).mapTo(HashSet()) { it.part }); q = edit.pour(q, q.circuit.nets.keys.first { it.v.endsWith("/0") }, Layer.BACK, q.pcb.outline)
            val o = q.pcb.outline; q = edit.text(q, "Board 1", Nm(o.minOf { it.x } + mm(9.0), o.maxOf { it.y } - mm(2.0))); q = edit.hole(q, Nm(o.minOf { it.x } + mm(9.0), o.minOf { it.y } + mm(2.5)), mm(2.2)); q = autoroute(q, lib, seconds = 8).first; val v = BoardView(q, lib).filled(); if (id == "smd") assertTrue(v.placed.count { it.fp.smd } > 3 && v.placed.any { it.at.bottom })
            val files = KiCadProject(q, lib).files(); files.forEach { (n, t) -> File(dir, "$id/$n").also { it.parentFile.mkdirs() }.writeText(t) }; File(dir, "$id/bench.txt").writeText("${v.guides.size} ${v.faults().count { it.kind.stops }}")
            val sch = KiCad(lib).import(files.filterKeys { it.endsWith(".kicad_sch") }, files.keys.first(), "back"); val back = KiCadBoard(lib).import(files.entries.first { it.key.endsWith(".kicad_pcb") }.value, "back", sch); val w = BoardView(back.project, lib).filled(); assertEquals(emptyList(), back.notConverted, id)
            fun BoardView.sum(at: Nm) = copper.map { c -> val b = c.blob.box; listOf(c.kind, c.layers, b.l - at.x, b.t - at.y, b.w, b.h).joinToString() + " " + (c.placed?.part?.refDes ?: "") }.sorted()
                val corner = Nm(o.minOf { it.x }, o.minOf { it.y })
            // A corner in a track counts once here and once more after KiCad cut it up, so tracks are compared as pieces, which they are on both sides.
            assertEquals(v.sum(corner), w.sum(Nm(0, 0)), id); assertEquals(v.guides.size, w.guides.size, id); assertEquals(v.fills.sumOf { it.pieces.size }, w.fills.sumOf { it.pieces.size }, id); assertEquals(q.pcb.texts.size, back.project.pcb.texts.size) } }
}
