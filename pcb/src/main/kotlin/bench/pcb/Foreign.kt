package bench.pcb

import bench.model.*
import bench.schematic.*
import bench.sim.ModelIndex
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/** Opens the files of other programs: LTspice drawings, KiCad schematics and boards, SPICE netlists, alone or packed in a ZIP. */
class Foreign(private val lib: PartSource) {
    class Opened(val project: Project, val notConverted: List<String>)
    /** Null when it is a ZIP without any of these files, so it may be a project of BENCH. A file that cannot be opened gives an [IllegalArgumentException] in words. */
    fun open(file: String, b: ByteArray): Opened? = read(file, b)?.also { try { ProjectFile.check(it.project.copy(id = "x")) } catch (e: BadProjectException) { throw IllegalArgumentException(e.message, e) } }
    private fun read(file: String, b: ByteArray): Opened? { val name = file.substringAfterLast('/').substringBeforeLast('.').take(60).ifBlank { "Imported" }
        try { if (b.size > 3 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte()) return packed(b); val t = ModelIndex.decode(b); return one(file, t, name, mapOf(file.substringAfterLast('/') to t), emptyMap()) }
        catch (e: IllegalArgumentException) { throw e } catch (e: StackOverflowError) { throw IllegalArgumentException("The file is nested too deeply") } catch (e: java.io.IOException) { throw IllegalArgumentException("The ZIP file is damaged") } catch (e: RuntimeException) { throw IllegalArgumentException("The file is damaged") } }

    private fun one(file: String, t: String, name: String, sheets: Map<String, String>, symbols: Map<String, String>): Opened { val s = t.trimStart().trimStart('\uFEFF'); val short = file.substringAfterLast('/')
        return when { s.startsWith("Version 4", true) && "SHEET" in s.take(200) || short.endsWith(".asc", true) -> LtSpice(lib).import(s, name, symbols).let { Opened(it.project, it.notConverted) }
            s.startsWith("(kicad_sch") -> KiCad(lib).import(sheets, short, name).let { Opened(it.project, it.notConverted) }
            s.startsWith("(kicad_pcb") -> KiCadBoard(lib).import(s, name).let { Opened(it.project, it.notConverted) }
            s.startsWith("EESchema") -> throw IllegalArgumentException("This schematic is from KiCad 5 or older. Open it in KiCad 6 or later, save it, and import the new .kicad_sch file")
            s.startsWith("PCBNEW-BOARD") -> throw IllegalArgumentException("This board is from a very old KiCad. Open it in KiCad 6 or later, save it, and import it again")
            s.startsWith("Version 4") || short.endsWith(".asy", true) -> throw IllegalArgumentException("This is only a symbol of LTspice. Pack it in a ZIP together with the drawing that uses it")
            s.startsWith("(kicad_") || short.endsWith(".kicad_pro", true) -> throw IllegalArgumentException("Choose the schematic (.kicad_sch), the board (.kicad_pcb), or a ZIP of the whole project folder")
            '\u0000' in t -> throw IllegalArgumentException("$short is not a project, a netlist or a drawing that BENCH can read")
            else -> { val i = Netlists(lib).import(t, name); require(i.project.circuit.parts.isNotEmpty()) { "No parts were found in $short. A SPICE netlist has lines such as R1 in out 1k" }; Opened(i.project, i.notConverted) } } }

    private fun packed(b: ByteArray): Opened? { val files = LinkedHashMap<String, String>(); var total = 0L; var count = 0
        ZipInputStream(ByteArrayInputStream(b)).use { z -> while (true) { val e = z.nextEntry ?: break; require(++count <= 20_000) { "The ZIP file holds too many files" }; val n = e.name.replace('\\', '/'); val ext = n.substringAfterLast('.').lowercase(); if (e.isDirectory || ext !in WANTED || n.substringAfterLast('/').startsWith(".") || "_autosave" in n || "__MACOSX" in n || "-backups/" in n) continue
            // The packed size says nothing about the real one, so the limit is counted while it unpacks.
            val o = java.io.ByteArrayOutputStream(); val part = ByteArray(65536); while (true) { val k = z.read(part); if (k < 0) break; total += k; require(total <= 60_000_000) { "The files in this ZIP are too large" }; o.write(part, 0, k) }; files[n] = ModelIndex.decode(o.toByteArray()) } }
        fun kind(x: String) = files.keys.filter { it.endsWith(".$x", true) }
            fun stem(n: String) = n.substringAfterLast('/').substringBeforeLast('.')
            fun folder(n: String) = n.substringBeforeLast('/', "")
        val sheets = kind("kicad_sch"); val boards = kind("kicad_pcb"); val projects = kind("kicad_pro")
        if (sheets.isNotEmpty() || boards.isNotEmpty()) { val inner = sheets.flatMap { f -> Regex("\"Sheet ?file\"\\s+\"([^\"]+)\"").findAll(files.getValue(f)).map { it.groupValues[1].substringAfterLast('/') } }.toSet(); fun deep(n: String) = n.count { it == '/' }
            val main = (projects.sortedBy(::deep).firstNotNullOfOrNull { p -> sheets.firstOrNull { folder(it) == folder(p) && stem(it) == stem(p) } } ?: sheets.filter { it.substringAfterLast('/') !in inner }.minByOrNull(::deep) ?: sheets.firstOrNull())
            if (main == null) { val p = boards.minBy(::deep); return one(p, files.getValue(p), stem(p), emptyMap(), emptyMap()) }
            val home = folder(main); val k = KiCad(lib).import(files.filterKeys { it in sheets && it.startsWith(if (home.isEmpty()) "" else "$home/") }.mapKeys { it.key.removePrefix("$home/") }, main.removePrefix("$home/"), stem(main)); val p = boards.firstOrNull { folder(it) == home && stem(it) == stem(main) } ?: boards.singleOrNull() ?: return Opened(k.project, k.notConverted)
            return try { KiCadBoard(lib).import(files.getValue(p), stem(main), k).let { Opened(it.project, it.notConverted) } } catch (e: IllegalArgumentException) { Opened(k.project, listOf("The board: ${e.message}") + k.notConverted) } }
        val asc = kind("asc").minByOrNull { n -> n.count { it == '/' } } ?: return null; return one(asc, files.getValue(asc), stem(asc), emptyMap(), kind("asy").associate { stem(it).lowercase() to files.getValue(it) }) }
    private companion object { val WANTED = setOf("kicad_sch", "kicad_pcb", "kicad_pro", "asc", "asy") }
}
