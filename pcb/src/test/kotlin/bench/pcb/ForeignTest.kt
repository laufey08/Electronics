package bench.pcb

import bench.library.PartLibrary
import bench.model.*
import bench.schematic.Examples
import java.io.ByteArrayOutputStream
import java.util.zip.*
import kotlin.random.Random
import kotlin.test.*

/** Files of other programs, whole, packed and damaged. */
class ForeignTest {
    private val lib = PartLibrary.bundled(); private val open = Foreign(lib)
    private val asc = "Version 4\nSHEET 1 880 680\nWIRE 192 96 96 96\nWIRE 336 96 272 96\nWIRE 96 128 96 96\nWIRE 336 128 336 96\nWIRE 96 240 96 208\nWIRE 336 240 336 192\nFLAG 96 240 0\nFLAG 336 240 0\nFLAG 336 96 out\nSYMBOL voltage 96 112 R0\nSYMATTR InstName V1\nSYMATTR Value PULSE(0 1 0 1n 1n 1 2)\nSYMBOL res 288 80 R90\nSYMATTR InstName R1\nSYMATTR Value 1k\nSYMBOL cap 320 128 R0\nSYMATTR InstName C1\nSYMATTR Value 1µ\nTEXT 64 280 Left 2 !.tran 5m\n"
    private val kicad by lazy { val edit = BoardEdit(lib); val p = Examples.all.first { it.id == "mic" }.build(lib).withNets(lib); var q = edit.corners(edit.frame(Arrange(p, lib).place(), mm(8.0))); q = edit.pour(q, q.circuit.nets.keys.first { it.v.endsWith("/0") }, Layer.BACK, q.pcb.outline); KiCadProject(autoroute(q, lib, seconds = 5).first, lib) }
    private fun zip(f: Map<String, ByteArray>) = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> f.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } } }.toByteArray()
    private fun bad(name: String, b: ByteArray) = assertFailsWith<IllegalArgumentException> { open.open(name, b) }.message!!

    @Test fun `a packed KiCad project opens with its board, also from inside a folder`() { val files = kicad.files(); for (dir in listOf("", "my project/")) { val o = open.open("x.zip", zip(files.entries.associate { (n, t) -> dir + n to t.toByteArray() } + (dir + "mic-backups/old.kicad_sch" to "junk".toByteArray())))!!; assertEquals(emptyList(), o.notConverted); assertTrue(o.project.pcb.tracks.size > 5 && o.project.schematic.symbols.size > 5, "$dir ${o.project.pcb.tracks.size}") }
        val board = open.open("b.kicad_pcb", files.entries.first { it.key.endsWith(".kicad_pcb") }.value.toByteArray())!!; assertTrue(BoardView(board.project, lib).filled().guides.isEmpty()); assertTrue(open.open("s.kicad_sch", files.values.first().toByteArray())!!.project.circuit.parts.size > 5) }
    @Test fun `each kind is known and what cannot be opened is explained`() { assertEquals(3, open.open("rc.asc", asc.toByteArray())!!.project.circuit.parts.size); assertEquals(3, open.open("rc.zip", zip(mapOf("a/rc.asc" to asc.toByteArray())))!!.project.circuit.parts.size); assertEquals(2, open.open("d.cir", "* x\nV1 a 0 1\nR1 a 0 1k\n".toByteArray())!!.project.circuit.parts.size)
        assertNull(open.open("own.bench", zip(mapOf("project.json" to "{}".toByteArray())))); assertTrue("KiCad 6" in bad("old.sch", "EESchema Schematic File Version 4\n".toByteArray())); assertTrue("ZIP" in bad("x.kicad_pro", "{}".toByteArray())); bad("photo.jpg", ByteArray(500) { (it * 7).toByte() }); bad("empty", ByteArray(0)) }
    @Test fun `a ZIP that would fill the memory is stopped`() { val much = ByteArray(1_000_000) { ' '.code.toByte() }; val o = ByteArrayOutputStream(); ZipOutputStream(o).use { z -> repeat(70) { z.putNextEntry(ZipEntry("$it.kicad_sch")); z.write(much); z.closeEntry() } }; assertTrue(o.size() < 200_000); assertTrue("too large" in bad("bomb.zip", o.toByteArray())); bad("deep.kicad_sch", ("(kicad_sch " + "(a ".repeat(100_000)).toByteArray()) }

    /** Cuts, swaps and wild numbers. Whatever still opens has to work in the rest of BENCH as well. */
    @Test fun `damaged files never crash`() { val f = kicad.files(); val whole = zip(f.mapValues { it.value.toByteArray() }); val sources = listOf("a.kicad_sch" to f.values.first(), "b.kicad_pcb" to f.entries.first { it.key.endsWith("pcb") }.value, "c.asc" to asc); val opened = java.util.concurrent.atomic.AtomicInteger()
        fun check(name: String, b: ByteArray, how: String) { try { val o = open.open(name, b) ?: return; val v = BoardView(o.project, lib); v.filled().faults(); val t = ByteArrayOutputStream(); ProjectFile.write(o.project, t); ProjectFile.read(t.toByteArray().inputStream()); KiCadProject(o.project, lib).zip(); opened.incrementAndGet() } catch (e: IllegalArgumentException) { assertFalse(e.message.isNullOrBlank() || "Failed requirement" in e.message!!, how) } catch (e: Throwable) { throw AssertionError("$how: $e", e) } }
        (0 until 480).toList().parallelStream().forEach { i -> val r = Random(i); if (i % 8 == 7) { val b = whole.copyOf(); repeat(1 + r.nextInt(20)) { b[r.nextInt(b.size)] = r.nextInt().toByte() }; check("p.zip", b, "zip $i"); return@forEach }
            val (name, text) = sources[i % 3]; var s = text; repeat(1 + r.nextInt(4)) { val a = r.nextInt(s.length); val z = minOf(s.length, a + r.nextInt(200)); s = when (r.nextInt(6)) { 0 -> s.substring(0, a); 1 -> s.removeRange(a, z); 2 -> s.substring(0, z) + s.substring(a); 3 -> s.replaceRange(a, minOf(s.length, a + 1), "()\"\\ -e9\u0000".random(r).toString()); 4 -> { val m = Regex("-?\\d+(\\.\\d+)?").find(s, a); if (m == null) s else s.replaceRange(m.range, listOf("1e300", "-1", "0", "NaN", "99999999999999999999", "", "0.000001", "4999").random(r)) }; else -> { val w = s.substring(a, z); s.replace(w.take(6).ifEmpty { "x" }, "") } }; if (s.isEmpty()) s = " " }
            check(name, s.toByteArray(), "$name $i") }; assertTrue(opened.get() > 40, "${opened.get()} opened") }
}
