package bench.pcb

import bench.library.PartLibrary
import bench.model.*
import bench.schematic.Examples
import java.io.File
import kotlin.math.*
import kotlin.test.*

/** The files for the maker, read back by our own reader and by gerbv, which shares no code with us. */
class FilesTest {
    private val lib = PartLibrary.bundled(); private val edit = BoardEdit(lib)
    private val done: Map<String, BoardView> by lazy { listOf("mic", "blink", "barrier", "psu").associateWith { id -> val p = Examples.all.first { it.id == id }.build(lib).withNets(lib); var q = edit.corners(edit.frame(Arrange(p, lib).place(), mm(7.0))); if (id != "psu") q = edit.pour(q, q.circuit.nets.keys.first { it.v.endsWith("/0") }, Layer.BACK, q.pcb.outline)
        if (id == "mic") q = edit.text(q, "Mic amplifier 1.0", Nm(q.pcb.outline.sumOf { it.x } / q.pcb.outline.size, q.pcb.outline.maxOf { it.y } - mm(2.0))); BoardView(autoroute(q, lib).first, lib).filled() } }

    @Test fun `the files show the same copper and the same connections as the design`() { for ((id, v) in done) { assertEquals(emptyList(), v.faults().filter { it.kind.stops }.map { it.say }, id); val f = v.files(); val dir = File("build/fab/$id").apply { deleteRecursively(); mkdirs() }; f.forEach { File(dir, it.name).writeBytes(it.bytes) }; File(dir, "paper.pdf").writeBytes(v.pages().pdf()); v.pages().forEachIndexed { i, p -> File(dir, "page$i.svg").writeText(p.svg()) }; File(dir, "view.svg").writeText(v.svg())
        assertEquals(emptyList(), v.compare(f), id); for (m in f) if (!m.name.endsWith(".csv") && !m.name.endsWith(".drl")) readGerber(m.text) } }
    @Test fun `a changed file is noticed`() { val v = done.getValue("mic"); val f = v.files(); val g = f.first { it.name.endsWith(".gtl") }
        val flash = Regex("X-?\\d+Y-?\\d+D03\\*\n").find(g.text)!!; assertTrue(v.compare(f.map { if (it === g) Made(it.name, it.label, it.text.replaceFirst(flash.value, "")) else it }).isNotEmpty(), "a pad is missing")
        val line = Regex("(X-?\\d+Y-?\\d+D02\\*\n)(X-?\\d+Y-?\\d+D01\\*\n)+").find(g.text)!!; assertTrue(v.compare(f.map { if (it === g) Made(it.name, it.label, it.text.replaceFirst(line.value, "")) else it }).any { "cut off" in it }, "a track is missing")
        val a = v.pads.first { it.net != null && it.layers and Layer.FRONT.bit != 0 }; val b = v.pads.first { it.net != null && it.net != a.net }; fun c(n: Nm) = "X${n.x}Y${-n.y}"
            assertTrue(v.compare(f.map { if (it === g) Made(it.name, it.label, it.text.replace("M02*", c(a.blob.middle()) + "D02*\n" + c(b.blob.middle()) + "D01*\nM02*").let { t -> t.replace("%LPD*%", "%LPD*%\nD10*") }) else it }).any { "touches" in it }, "a short") }
    /** gerbv draws the file; the share of black must be the area that the design has. */
    @Test fun `gerbv sees the same area`() { if (!File("/usr/bin/gerbv").exists()) return; val dir = File("build/fab/gerbv").apply { mkdirs() }; for ((id, v) in done) { val f = v.files(); for (l in v.layers) { val m = f.first { it.label == l.label }; val file = File(dir, id + m.name.takeLast(4)).apply { writeBytes(m.bytes) }; val png = File(dir, file.name + ".png"); val dpi = 1000
            val p = ProcessBuilder("gerbv", "-x", "png", "-D", "$dpi", "-B", "0", "-b", "#ffffff", "-f", "#000000ff", "-o", png.path, file.path).redirectErrorStream(true).start(); val say = p.inputStream.bufferedReader().readText(); assertEquals(0, p.waitFor(), say); assertFalse("error" in say.lowercase() || "warning" in say.lowercase() || "critical" in say.lowercase(), say)
            val im = javax.imageio.ImageIO.read(png); var black = 0L; for (y in 0 until im.height) for (x in 0 until im.width) black += 255 - (im.getRGB(x, y) and 255); val got = black / 255.0 * (25.4 / dpi).pow(2); val want = v.solid(l).size(); println("$id ${l.label}: gerbv ${got.short()} mm², design ${want.short()} mm²"); assertTrue(abs(got - want) < 0.01 * want + 0.3, "$id ${l.label}: $got $want") } } }
    @Test fun `gerber from elsewhere`() { val s = readGerber("%FSLAX24Y24*%\n%MOIN*%\n%AMTURN*21,1,\$1,\$2,0,0,\$3*%\n%ADD10C,0.01*%\n%ADD11R,0.1X0.05X0.02*%\n%ADD12O,0.1X0.05*%\n%ADD13TURN,0.1X0.05X90*%\nD11*\nX0Y0D03*\nD12*\nX5000D03*\nD13*\nX10000D03*\nG36*\nX20000Y0D02*\nG75*\nG03*\nX20000Y0I-1000J0D01*\nG37*\nM02*\n").area
        val i2 = 25.4 * 25.4; assertEquals((0.005 - PI * 0.0001 + 0.0025 + PI * 0.025 * 0.025 + 0.005 + PI * 0.01) * i2, s.size(), 0.15)
        for (bad in listOf("", "G01*", "%FSLAX24Y24*%\nD10*\nX0Y0D03*", "%SRX2Y1I1J1*%", "%ADD10", "hello*")) if (bad.length > 5) assertFailsWith<BadGerber>(bad) { readGerber(bad) } else assertEquals(0.0, readGerber(bad).area.size()) }
}
