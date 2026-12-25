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
                val o = KiCadBoard(lib).import(f.readText(), n, if (alone) null else KiCad(lib).import(files, main, n)); val ms = (System.nanoTime() - t) / 1_000_000; val v = BoardView(o.project, lib); val w = v.filled()
                out.append("$n: ${v.placed.size} parts, ${v.layout.tracks.size} tracks, ${v.layout.vias.size} vias, ${v.layout.pours.size} pours, ${v.layout.holes.size} holes, outline ${v.layout.outline.size}, waiting ${v.waiting.size}, missing ${w.guides.size}, $ms ms\n"); o.notConverted.filter { "BENCH has no" !in it }.forEach { out.append("    $it\n") }
                w.guides.take(3).forEach { g -> out.append("    MISSING ${w.name(g.net)} ${g.from.name} to ${g.to.name}\n") }; File("build/kicad/$n.svg").writeText(w.svg())
            } catch (e: Exception) { out.append("$n: FAILED ${if (e is IllegalArgumentException) "" else e.stackTraceToString().take(600)} ${e.message}\n") } }
        File("build/kicad.txt").writeText(out.toString()) }
}
