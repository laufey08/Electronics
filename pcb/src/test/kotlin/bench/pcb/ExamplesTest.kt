package bench.pcb

import bench.board.*
import bench.library.PartLibrary
import bench.model.*
import bench.schematic.*
import java.io.*
import kotlin.test.*

/** The examples that come finished: drawn, plugged together, and one of them laid out as a circuit board. After a change to them run this with BENCH_WRITE=1. */
class ExamplesTest {
    private val lib = PartLibrary.bundled(); private val dir = File("../app/src/main/assets/examples"); private val edit = BoardEdit(lib)
    private fun make(id: String): Project { val p = Builder(lib).all(Examples.all.first { it.id == id }.build(lib).withNets(lib)); if (id != Examples.BOARD) return p
        var q = edit.corners(edit.frame(Arrange(p, lib).place(), mm(8.0))); val o = q.pcb.outline
        q = edit.text(q, "Mic amplifier", Nm((o.minOf { it.x } + o.maxOf { it.x }) / 2, o.maxOf { it.y } - mm(3.0)))
        q = edit.pour(q, q.circuit.nets.keys.first { it.v.endsWith("/0") }, Layer.BACK, q.pcb.outline); return autoroute(q, lib, seconds = 20).first }

    @Test fun `the finished examples are complete and right`() { if (System.getenv("BENCH_WRITE") != null) { dir.mkdirs(); for (id in Examples.ready) FileOutputStream(File(dir, "$id.bench")).use { ProjectFile.write(make(id), it) } }
        assertEquals(Examples.ready, dir.list()!!.map { it.removeSuffix(".bench") }.toSet()); for (id in Examples.ready) { val p = File(dir, "$id.bench").inputStream().use(ProjectFile::read); val now = Examples.all.first { it.id == id }.build(lib).withNets(lib)
            assertEquals(now.circuit, p.circuit, "$id: changed since it was built. Run this test with BENCH_WRITE=1"); assertEquals(now.schematic, p.schematic, id); assertEquals(now.analyses, p.analyses, id)
            assertEquals(emptyList(), p.waiting().map { it.refDes }, id); assertEquals(emptyList(), compareNetlists(p.circuit.intent(), p.breadboard.physicalNets(p.circuit, lib), p.breadboard.parts.mapTo(HashSet()) { it.part }), id)
            if (id == Examples.BOARD) { val v = BoardView(p, lib).filled(); File("build/example-board.svg").writeText(v.svg()); assertEquals(emptyList(), v.waiting.map { it.refDes }); assertEquals(emptyList(), v.guides.map { "${it.from.name} ${it.to.name}" }); assertEquals(emptyList(), v.faults().map { it.say }); assertEquals(emptyList(), v.compare(v.files())) } } }
}
