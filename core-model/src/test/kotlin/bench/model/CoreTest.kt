package bench.model

import java.io.*
import java.nio.file.Files
import java.util.zip.*
import kotlin.test.*

class CoreTest {
    private fun v(s: String) = Units.parse(s)?.value

    @Test fun `values follow SPICE rules`() {
        val cases = mapOf("4k7" to 4700.0, "100n" to 100e-9, "1meg" to 1e6, "2.2u" to 2.2e-6, "2.2µF" to 2.2e-6, "1M" to 1e-3, "1MEG5" to 1.5e6,
            "4R7" to 4.7, "10kOhm" to 10e3, "47Ω" to 47.0, "1e-6" to 1e-6, "-3.3" to -3.3, "2A" to 2.0, "1k5" to 1500.0, "5V" to 5.0, ".5m" to .5e-3, "60Hz" to 60.0)
        cases.forEach { (s, x) -> assertEquals(x, v(s), s) }
        listOf("", "k", "abc", "1.2.3", "10 bananas", "--1", "1e999").forEach { assertNull(v(it), it) }
    }

    @Test fun `ambiguous values warn`() {
        assertContains(Units.parse("1M")!!.warning!!, "milli")
        assertContains(Units.parse("1M5")!!.warning!!, "milli")
        assertContains(Units.parse("1F")!!.warning!!, "femto")
        listOf("1m", "1meg", "1uF", "4k7").forEach { assertNull(Units.parse(it)!!.warning, it) }
    }

    @Test fun `formatting round trips`() {
        assertEquals("4.7k", Units.format(4700.0)); assertEquals("100 nF", Units.format(100e-9, "F"))
        assertEquals("1k", Units.format(999.99)); assertEquals("1Meg", Units.format(1e6)); assertEquals("159.2 Hz", Units.format(159.155, "Hz"))
        for (x in listOf(1.0, 4.7e3, 3.3e-9, 1e6, 2.2e-12, -5.0, 120.0)) assertEquals(x, v(Units.format(x, digits = 6))!!, Math.abs(x) * 1e-9)
    }

    @Test fun `expressions and parameters`() {
        val s = ParamScope(listOf(Param("R", "4k7"), Param("G", "{R*2}"), Param("a", "{b}"), Param("b", "{a+1}")))
        assertEquals(9400.0, s.value("{G}")); assertEquals(9400.0, s.value("{r*2}")); assertEquals(14.0, s.value("{2+3*4}"))
        assertEquals(-9.0, s.value("{-3^2}")); assertEquals(512.0, s.value("{2**3**2}")); assertEquals(1.0, s.value("{R>1k ? 1 : 0}"))
        assertContains(assertFailsWith<ExprException> { s.value("{a}") }.message!!, "circle")
        assertFailsWith<ExprException> { s.value("{nope}") }; assertFailsWith<ExprException> { s.value("{1+}") }
    }

    private fun two(id: String) = PartDefinition(PartDefId(id), id, "test", id, units = listOf(SymbolUnit("",
        listOf(SymbolPin(TerminalId("1"), 0, -2), SymbolPin(TerminalId("2"), 0, 2)), emptyList())),
        packages = listOf(PackageMap("ax", mapOf("1" to TerminalId("1"), "2" to TerminalId("2")))))
    private val lib = PartSource { if (it.v == "R") two("R") else null }
    private fun part(n: String) = PartId(n) to Part(PartId(n), n, PartDefId("R"))
    private fun pin(p: String, t: String) = PinRef(PartId(p), TerminalId(t))
    private val root = Sheet.ROOT

    private val divider = Project("p1", "Divider",
        Circuit(parts = mapOf(part("R1"), part("R2"))),
        SchematicLayout(
            symbols = listOf(SchSymbol(PartId("R1"), 0, root, Placement(Pt(0, 0))), SchSymbol(PartId("R2"), 0, root, Placement(Pt(0, 6)))),
            wires = listOf(Wire("w1", root, Pt(0, 2), Pt(0, 4)), Wire("w2", root, Pt(0, 3), Pt(5, 3)), Wire("cross", root, Pt(3, 0), Pt(3, 9))),
            labels = listOf(Label("l1", root, Pt(5, 3), "OUT", LabelKind.NET), Label("g", root, Pt(0, 8), "GND", LabelKind.GROUND)),
        )).withNets(lib)

    @Test fun `nets come from the drawing`() {
        val n = divider.circuit.intent()
        assertEquals(setOf(pin("R1", "2"), pin("R2", "1")), n.nets["OUT"], "T junction joins, crossing wire does not")
        assertEquals(setOf(pin("R2", "2")), n.nets["0"])
        assertEquals("n001", n.netOf(pin("R1", "1")))
    }

    @Test fun `rotation and mirroring`() {
        assertEquals(Pt(-2, 1), Placement(Pt(0, 0), 1).apply(Pt(1, 2))); assertEquals(Pt(-1, 2), Placement(Pt(0, 0), 0, true).apply(Pt(1, 2)))
        for (r in 0..3) assertEquals(Pt(5, 5), Placement(Pt(5, 5), r, true).apply(Pt(0, 0)))
    }

    private fun h(row: String, col: Int) = Hole("b", row, col)
    @Test fun `breadboard strips and mismatch report`() {
        val b = Board("b", BoardType.FULL, 0, 0, splitRails = true)
        assertEquals(b.strip(h("a", 5)), b.strip(h("e", 5))); assertNotEquals(b.strip(h("e", 5)), b.strip(h("f", 5)))
        assertNotEquals(b.strip(h("T+", 3)), b.strip(h("T+", 61))); assertEquals(b.strip(h("T+", 3)), b.copy(splitRails = false).strip(h("T+", 3)))
        assertNull(b.strip(h("a", 64))); assertNull(Board("m", BoardType.MINI, 0, 0).strip(Hole("m", "T+", 1)))
        val rows = "abcdefghij".map { "$it" } + listOf("T+", "T-", "B+", "B-")
        assertEquals(listOf(170, 400, 830, 400), BoardType.entries.map { t -> rows.sumOf { r -> (1..t.columns).count { Board("b", t, 0, 0).strip(h(r, it)) != null } } }, "the number of holes on real boards")
        fun layout(r2: Int) = BreadboardLayout(listOf(b), listOf(
            BbPart(PartId("R1"), mapOf("1" to h("a", 1), "2" to h("a", 5))), BbPart(PartId("R2"), mapOf("1" to h("c", r2), "2" to h("a", 9)))))
        val placed = setOf(PartId("R1"), PartId("R2"))
        assertEquals(emptyList(), compareNetlists(divider.circuit.intent(), layout(5).physicalNets(divider.circuit, lib), placed))
        val bad = compareNetlists(divider.circuit.intent(), layout(6).physicalNets(divider.circuit, lib), placed)
        assertEquals(listOf(pin("R1", "2"), pin("R2", "1")), bad.map { it.pin }); assertEquals("OUT", bad[0].intentNet)
        assertEquals(emptyList(), compareNetlists(divider.circuit.intent(), layout(6).physicalNets(divider.circuit, lib), setOf(PartId("R1"))), "unplaced parts are not errors")
    }

    @Test fun `undo and redo cover everything and group drags`() {
        val h = History(divider)
        h.apply("Rename", divider.copy(name = "A")); h.apply("Drag", divider.copy(name = "B"), "d1"); h.apply("Drag", divider.copy(name = "C"), "d1")
        assertEquals("C", h.now.name); h.undo(); assertEquals("A", h.now.name); h.undo(); assertEquals(divider, h.now); assertFalse(h.undo())
        h.redo(); h.redo(); assertEquals("C", h.now.name); h.undo(); h.apply("X", divider.copy(name = "Z")); assertFalse(h.redo())
    }

    private fun bytes(p: Project) = ByteArrayOutputStream().also { ProjectFile.write(p, it) }.toByteArray()
    private fun rezip(src: ByteArray, edit: (String, String) -> String?): ByteArray {
        val out = ByteArrayOutputStream(); val z = ZipOutputStream(out); val i = ZipInputStream(src.inputStream())
        while (true) { val e = i.nextEntry ?: break; edit(e.name, i.readBytes().decodeToString())?.let { z.putNextEntry(ZipEntry(e.name)); z.write(it.toByteArray()); z.closeEntry() } }
        z.finish(); return out.toByteArray()
    }

    @Test fun `project file round trips and refuses bad input`() {
        val good = bytes(divider); assertEquals(divider, ProjectFile.read(good.inputStream()))
        fun bad(b: ByteArray) = assertFailsWith<BadProjectException> { ProjectFile.read(b.inputStream()) }.message!!
        bad(ByteArray(0)); bad("hello".toByteArray()); bad(good.copyOf(good.size / 2))
        assertContains(bad(rezip(good) { n, t -> if (n == "manifest.json") t.replace("\"format\": 1", "\"format\": 99") else t }), "newer version")
        bad(rezip(good) { n, t -> if (n == "schematic.json") t.replace("\"R2\"", "\"GHOST\"") else t })
        bad(rezip(good) { n, t -> if (n == "pcb.json") null else t }); bad(rezip(good) { n, t -> if (n == "circuit.json") "{\"parts\":[" else t })
        bad(rezip(good) { n, t -> if (n == "manifest.json") t.replace("\"p1\"", "\"../../etc\"") else t })
        assertContains(bad(rezip(good) { n, t -> if (n == "pcb.json") " ".repeat(40 shl 20) else t }), "too large")
    }

    @Test fun `a crash during save never loses the project`() {
        val dir = Files.createTempDirectory("bench").toFile(); val store = ProjectStore(dir)
        store.save(divider, nowMs = 100_000); store.save(divider.copy(name = "v2"), nowMs = 200_000)
        File(dir, "p1.tmp").writeText("half written"); assertEquals("v2", store.load("p1").project.name)
        store.file("p1").writeBytes(ByteArray(10)); store.load("p1").let { assertTrue(it.recovered); assertEquals("Divider", it.project.name) }
        repeat(9) { store.save(divider, nowMs = 300_000L + it * 60_000) }; assertEquals(5, File(dir, "history/p1").list()!!.size)
        assertEquals(listOf("p1"), store.ids()); dir.deleteRecursively()
    }
}
