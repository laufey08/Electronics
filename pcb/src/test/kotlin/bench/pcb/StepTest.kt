package bench.pcb

import bench.library.PartLibrary
import bench.model.*
import bench.schematic.Examples
import java.io.File
import kotlin.test.*

/** The files are also opened by OpenCASCADE, the engine of FreeCAD: tools/ask_step.py. Here: every edge is used by exactly two faces, in opposite directions, so each body is closed. */
class StepTest { private val lib = PartLibrary.bundled(); private val edit = BoardEdit(lib)
    @Test fun `every body is closed`() { val dir = File("build/step").apply { deleteRecursively(); mkdirs() }
        for (id in listOf("mic", "psu", "smd", "blink")) { val e = Examples.all.firstOrNull { it.id == id } ?: continue; val p = e.build(lib).withNets(lib); var q = edit.corners(edit.frame(Arrange(p, lib).place(), mm(8.0))); val o = q.pcb.outline; q = edit.hole(q, Nm(o.minOf { it.x } + mm(4.0), o.minOf { it.y } + mm(4.0)), mm(3.2)); if (id == "psu") { q = edit.hole(q, Nm(o.maxOf { it.x }, o.maxOf { it.y } - mm(10.0)), mm(4.0)); q = edit.flip(q, setOf(q.pcb.parts[0].part)) }
            val v = BoardView(q, lib); val s = v.step(); val lines = s.lines().filter { it.startsWith("#") }.associate { it.substringBefore('=').drop(1).toInt() to it.substringAfter('=') }; val use = HashMap<String, MutableList<Boolean>>(); for (l in lines.values) if (l.startsWith("ORIENTED_EDGE")) use.getOrPut(l.substringAfter("*,*,").substringBefore(',')) { ArrayList() } += ".T." in l
            assertTrue(use.isNotEmpty() && use.values.all { it.sorted() == listOf(false, true) }, id); for (l in lines.values) Regex("#(\\d+)").findAll(l).forEach { assertContains(lines, it.groupValues[1].toInt()) }
            assertEquals(1 + v.placed.count { it.fp.tall > 0 }, lines.values.count { it.startsWith("MANIFOLD") }); File(dir, "$id.step").writeText(s)
            // What the volume has to be: the area without the holes, times the thickness.
            val cut = area(listOf(polygon(v.outline!!))).minus(area(v.copper.mapNotNull { it.hole }.map { it.path() }).join()).size() * THICK; File(dir, "$id.txt").writeText("%.3f %d".format(java.util.Locale.ROOT, cut, v.placed.size)) }
        assertFailsWith<IllegalArgumentException> { BoardView(Project("x", "x"), lib).step() } }
}
