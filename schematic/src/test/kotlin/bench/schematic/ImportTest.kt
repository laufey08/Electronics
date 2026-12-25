package bench.schematic

import bench.library.PartLibrary
import bench.model.*
import bench.sim.*
import java.io.File
import kotlin.test.*

class ImportTest {
    private val lib = PartLibrary.bundled()
    private fun Project.pins(net: String) = circuit.nets.values.first { it.name == net }.pins.map { circuit.parts.getValue(it.part).refDes + "." + it.terminal.v }.toSet()

    private val rc = """Version 4
SHEET 1 880 680
WIRE 192 96 96 96
WIRE 336 96 272 96
WIRE 96 128 96 96
WIRE 336 128 336 96
WIRE 96 240 96 208
WIRE 336 240 336 192
FLAG 96 240 0
FLAG 336 240 0
FLAG 336 96 out
SYMBOL voltage 96 112 R0
SYMATTR InstName V1
SYMATTR Value PULSE(0 1 0 1n 1n 1 2)
SYMATTR Value2 AC 1
SYMBOL res 288 80 R90
WINDOW 0 0 56 VBottom 2
SYMATTR InstName R1
SYMATTR Value 1k
SYMBOL cap 320 128 R0
SYMATTR InstName C1
SYMATTR Value 1µ
TEXT 64 280 Left 2 !.tran 5m
TEXT 64 320 Left 2 ;A low-pass filter
"""
    @Test fun `an LTspice drawing keeps its connections and gives the same result`() { val r = LtSpice(lib).import(rc, "rc"); val p = r.project; assertEquals(emptyList(), r.notConverted)
        assertEquals(setOf("R1.1", "C1.1"), p.pins("out").map { it.replace("R1.2", "R1.1") }.toSet()); assertEquals(setOf("V1.-", "C1.2"), p.pins(GROUND)); assertEquals(listOf(".tran 5m"), p.analyses.map { it.command })
        val s = Sim.sim.simulate(p, ".tran 5m"); val v = Signals(p, lib, s.runs[0].plots[0]); assertEquals(0.632, Span.at(v.x, Trace.eval("V(out)", v).re, 1e-3), 0.004) }

    private val drawing = SchematicDrawing(lib)
    private fun draw(p: Project, name: String) { val pen = SvgPen(mapOf(Ink.WIRE to "#1f7a4d", Ink.NET to "#8a4b00", Ink.REF to "#111111", Ink.VALUE to "#555555", Ink.SYMBOL to "#9b1c31", Ink.PIN to "#2b5a86", Ink.JUNCTION to "#1f7a4d")); drawing.draw(p, Sheet.ROOT, pen); File("build/imported").mkdirs(); File("build/imported/${name.replace(' ', '_')}.svg").writeText(pen.document(drawing.extents(p, Sheet.ROOT)!!.grow(3.0), "#ffffff")) }

    @Test fun `every collected LTspice drawing opens or says why`() { val dir = System.getenv("BENCH_ASC")?.let(::File) ?: return; val out = StringBuilder(); var ok = 0; var bad = 0
        for (f in dir.walk().filter { it.extension == "asc" }.sorted()) { val r = runCatching { LtSpice(lib).import(ModelIndex.decode(f.readBytes()), f.nameWithoutExtension) }; if (r.isSuccess) ok++ else bad++
            r.onSuccess { draw(it.project, f.nameWithoutExtension) }
            out.append("${f.relativeTo(dir)}: ").append(r.fold({ i -> "${i.project.circuit.parts.size} parts, ${i.project.schematic.wires.size} wires, ${i.project.schematic.labels.size} labels" + i.notConverted.joinToString("") { "\n    $it" } }, { "FAILED ${it::class.simpleName} ${it.message}" })).append('\n') }
        File("build/asc.txt").writeText("$ok opened, $bad not\n$out") }

    /** Netlists written by KiCad itself stand beside the drawings: name.net for name.kicad_sch. */
    @Test fun `KiCad's own projects keep every connection`() { val dir = System.getenv("BENCH_KICAD")?.let(::File) ?: return; val out = StringBuilder(); val bad = ArrayList<String>()
        for (net in dir.walk().filter { it.extension == "net" }.sorted()) { val here = net.parentFile; val files = here.walk().filter { it.extension == "kicad_sch" }.associate { it.relativeTo(here).path to it.readText() }; val t = System.nanoTime()
            val o = try { KiCad(lib).import(files, net.nameWithoutExtension + ".kicad_sch", net.nameWithoutExtension) } catch (e: IllegalArgumentException) { out.append("${net.name}: FAILED ${e.message}\n"); bad += "${net.name}: ${e.message}"; continue }
            val p = o.project; draw(p, net.nameWithoutExtension); val refs = p.circuit.parts.values.associateBy { it.refDes }; val mine = p.circuit.nets.values.flatMap { n -> n.pins.map { it to n.id } }.toMap(); var pins = 0; var lost = 0; val wrong = ArrayList<String>(); val seen = HashMap<NetId, String>()
            for (n in Sexp.read(net.readText())["nets"]!!.all("net")) { val name = n["name"]!!.word(1)!!; val to = n.all("node").mapNotNull { x -> val ref = x["ref"]!!.word(1)!!.replace(Regex("[^A-Za-z0-9_]"), "_"); val pin = x["pin"]!!.word(1)!!; val q = refs[ref]; val te = o.pins[ref]?.get(pin); pins++; if (q == null || te == null) { lost++; null } else "$ref.$pin" to mine[PinRef(q.id, te)] }
                if (to.map { it.second }.distinct().size > 1) wrong += "$name is split: ${to.groupBy({ it.second?.v }, { it.first }).values.map { it.take(3) }}"; to.firstOrNull()?.second?.let { id -> seen.put(id, name)?.let { wrong += "$name and $it are one" } } }
            out.append("${net.name}: ${p.circuit.parts.size} parts (${p.circuit.parts.values.count { it.definition.v.startsWith(BOX) }} boxes), $pins pins, $lost not found, ${wrong.size} wrong, ${(System.nanoTime() - t) / 1_000_000} ms, ${p.schematic.wires.size} wires ${p.schematic.labels.size} labels\n"); wrong.take(12).forEach { out.append("    WRONG $it\n") }; o.notConverted.forEach { out.append("    $it\n") }; if (wrong.isNotEmpty() || lost > 0) bad += "${net.name}: ${wrong.size} wrong, $lost lost" }
        File("build/kicad.txt").writeText(out.toString()); assertEquals(emptyList(), bad) }

    @Test fun `a damaged drawing never does worse than an explanation`() { val rnd = kotlin.random.Random(3); repeat(300) { n -> val c = StringBuilder(rc); repeat(1 + n % 8) { when (rnd.nextInt(3)) { 0 -> c.deleteCharAt(rnd.nextInt(c.length)); 1 -> c.insert(rnd.nextInt(c.length), rnd.nextInt(32, 255).toChar()); else -> { val i = rnd.nextInt(c.length); c.delete(i, minOf(c.length, i + rnd.nextInt(60))) } } }
        try { LtSpice(lib).import(c.toString(), "x") } catch (_: IllegalArgumentException) {} } }
}
