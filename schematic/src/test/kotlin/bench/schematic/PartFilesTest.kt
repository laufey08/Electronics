package bench.schematic

import bench.library.PartLibrary
import bench.model.*
import java.io.File
import kotlin.random.Random
import kotlin.test.*

class PartFilesTest {
    private val lib = PartLibrary.bundled(); private val files = PartFiles(lib)
    private val sym = """(kicad_symbol_lib (version 20211014) (generator x)
      (symbol "OP X" (property "Reference" "U" (at 0 0 0)) (symbol "OP X_0_1" (rectangle (start -5.08 5.08) (end 5.08 -5.08)))
        (symbol "OP X_1_1" (pin input line (at -7.62 2.54 0) (length 2.54) (name "+" (effects)) (number "3" (effects))) (pin input line (at -7.62 -2.54 0) (length 2.54) (name "-" (effects)) (number "2" (effects))) (pin output line (at 7.62 0 180) (length 2.54) (name "~" (effects)) (number "6" (effects)))))
      (symbol "OPY" (extends "OP X") (property "Reference" "U" (at 0 0 0))))"""
    private val asy = "Version 4\nSymbolType CELL\nLINE Normal 0 0 32 32\nSYMATTR Prefix X\nPIN -32 80 NONE 0\nPINATTR PinName In+\nPINATTR SpiceOrder 2\nPIN -32 48 NONE 0\nPINATTR PinName In-\nPINATTR SpiceOrder 1\nPIN 32 64 NONE 0\nPINATTR PinName Out\nPINATTR SpiceOrder 3\n"
    private val spice = ".model MYD D(Is=1e-14)\n.model QX NPN(Bf=99)\n.subckt AMP in out gnd\nE1 out gnd in gnd 10\nR1 in gnd 1meg\n.ends\n"

    @Test fun `symbols and models of other programs become parts`() { val k = files.open("a.kicad_sym", sym.encodeToByteArray()); assertEquals(listOf("OP_X", "OPY"), k.map { it.name }); val d = lib.of(Circuit(), Part(PartId("x"), "X1", k[1].definition))!!; assertEquals(setOf("+", "-", "6"), d.terminals.map { it.v }.toSet()); assertEquals(TerminalId("+"), d.packages.single().pads["3"]); assertEquals(Pt(-6, -2), d.units[0].pins.first { it.t.v == "+" }.let { Pt(it.x, it.y) })
        val a = files.open("amp.asy", asy.encodeToByteArray()).single(); assertEquals(listOf("In-", "In+", "Out"), lib.of(Circuit(), Part(PartId("x"), "X1", a.definition))!!.terminals.map { it.v })
        val m = files.open("my.lib", spice.encodeToByteArray()); assertEquals(listOf("MYD", "QX", "AMP"), m.map { it.name })
        // The amplifier of the file amplifies.
        var (p, id) = Editor(lib).place(Project("x", "x"), m[2].definition, Placement(Pt(0, 0))); p = m[2].fill(p, id); val (q, v) = Editor(lib).place(p, PartDefId("vsource"), Placement(Pt(30, 0))); p = q.copy(circuit = q.circuit.copy(parts = q.circuit.parts + (v to q.circuit.parts.getValue(v).copy(values = mapOf("value" to "0.2")))))
        pinPositions(p.circuit, p.schematic, lib, Sheet.ROOT).forEachIndexed { i, (r, at) -> p = p.copy(schematic = p.schematic.copy(labels = p.schematic.labels + Label("l$i", Sheet.ROOT, at, when (r.terminal.v) { "gnd", "-" -> "0"; "in", "+" -> "a"; else -> "b" }, LabelKind.NET))) }
        val r = Sim.sim.simulate(p, ".op"); assertEquals(2.0, r.runs.single().plots.single().vectors.getValue("b").re[0], 1e-6) }

    @Test fun `a pack comes back whole, and one that is not sound is refused`() { val k = PartMaker.KINDS.first { it.id == "npn" }; val m = PartMaker(lib, Sim.runner); val own = m.build(k, m.bodies(k)[0], "BC550", emptyMap(), "p1"); val r = SavedPart("p2", "Pull-up", PartDefId("resistor"), mapOf("value" to "4k7"), 0.01)
        assertEquals(listOf(own, r), files.open("x", files.pack(listOf(own, r)))); fun bad(vararg p: SavedPart) = assertFailsWith<IllegalArgumentException> { files.open("x", files.pack(p.toList())) }
        bad(r.copy(definition = PartDefId("no such part"))); bad(r.copy(name = "")); bad(own.copy(model = ModelRef("other", own.model!!.nodes))); bad(own.copy(model = ModelRef("BC550", listOf(TerminalId("Z"))))); bad(r.copy(pkg = "NONE")); bad(r.copy(definition = PartDefId("sheet:main"))); assertEquals(1, files.open("x", files.pack(listOf(r, r.copy(name = "")))).size)
        assertFailsWith<IllegalArgumentException> { files.open("x", "{\"a\":1}".encodeToByteArray()) }; assertFailsWith<IllegalArgumentException> { files.open("x.txt", "hello".encodeToByteArray()) } }

    @Test fun `damaged files give words and never a crash`() { val r = Random(5); val good = listOf("a.kicad_sym" to sym, "a.asy" to asy, "a.lib" to spice, "a" to files.pack(listOf(SavedPart("p", "R", PartDefId("resistor")))).decodeToString()); var opened = 0
        repeat(600) { val (n, t) = good[it % 4]; val b = StringBuilder(t); repeat(1 + r.nextInt(4)) { val i = r.nextInt(b.length); when (r.nextInt(3)) { 0 -> b.deleteCharAt(i); 1 -> b.insert(i, "()\"{}|9-\n\u0000"[r.nextInt(10)]); else -> b.setLength(maxOf(9, i)) } }
            try { files.open(n, b.toString().encodeToByteArray()); opened++ } catch (e: IllegalArgumentException) { assertFalse(e.message.isNullOrBlank()) } }; assertTrue(opened > 50, "$opened") }

    @Test fun `all symbol files at hand open`() { val dir = File(System.getenv("BENCH_SYMBOLS") ?: return); val told = ArrayList<String>(); var n = 0; dir.walk().filter { it.extension == "kicad_sym" || it.extension == "asy" }.forEach { f -> try { n += files.open(f.name, f.readBytes()).size } catch (e: Exception) { if ("another file" !in e.message.orEmpty() && "no p" !in e.message.orEmpty()) told += "${f.name}: $e" } }; println("$n parts"); assertTrue(told.isEmpty(), told.take(30).joinToString("\n")) }
}
