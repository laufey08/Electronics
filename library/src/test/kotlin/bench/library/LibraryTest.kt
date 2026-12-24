package bench.library

import bench.model.*
import kotlin.test.*

class LibraryTest {
    private val lib = PartLibrary.bundled()

    @Test fun `every part has one consistent pin map`() {
        assertTrue(lib.parts.size > 400, "only ${lib.parts.size} parts")
        val wrong = ArrayList<String>()
        for (p in lib.parts.values) {
            val pins = p.units.flatMap { it.pins }
            if (pins.groupBy { it.t.v.lowercase() }.any { it.value.size > 1 }) wrong += "${p.name}: a terminal is drawn twice"
            for (u in p.units) if (u.pins.groupBy { it.x to it.y }.any { it.value.size > 1 }) wrong += "${p.name}: two pins in one place"
            // Every terminal must reach the simulator, and nothing else may.
            p.spice?.let { s ->
                val used = s.lines.flatMap { l -> Regex("<([^>]+)>").findAll(l).map { it.groupValues[1] } }.toSet()
                if (used != p.terminals.map { it.v }.toSet()) wrong += "${p.name}: model uses $used, symbol has ${p.terminals.map { it.v }}"
                val keys = s.lines.flatMap { l -> Regex("""\{(\w+)}""").findAll(l).map { it.groupValues[1] } }
                (keys - p.fields.map { it.key }.toSet()).forEach { wrong += "${p.name}: no field for {$it}" }
            }
            // Every terminal must have a pad on every package.
            for (k in p.packages) {
                val missing = p.terminals - k.pads.values.filterNotNull().toSet()
                if (missing.isNotEmpty()) wrong += "${p.name} ${k.id}: no pad for ${missing.map { it.v }}"
                Regex("(?:DIP|SOIC|SIP|TSSOP)-(\\d+)$").find(k.id)?.let { m -> if (k.pads.size != m.groupValues[1].toInt()) wrong += "${p.name} ${k.id} has ${k.pads.size} pads" }
            }
            if (Badge.PCB in p.badges && p.pinoutSource == null) wrong += "${p.name}: PCB badge without a checked pinout"
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    @Test fun `search finds parts by name, use and package`() {
        assertEquals("2N3904", lib.search("2n3904").first().name)
        assertTrue(lib.search("npn to-92").any { it.name == "BC547" }); assertTrue(lib.search("zener 5.1").isNotEmpty()); assertTrue(lib.search("xyzzy").isEmpty())
    }

    @Test fun `every item of the specification has a part or a reason`() {
        val r = ProcessBuilder("python3", "../tools/parts_md.py").redirectErrorStream(true).start(); val text = r.inputStream.bufferedReader().readText()
        assertEquals(0, r.waitFor(), text)
    }
}
