package bench.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.zip.*
import kotlin.math.abs

class BadProjectException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** Reads and writes .bench files: a zip of JSON documents. The format is described in docs/FILE_FORMAT.md. */
object ProjectFile {
    const val FORMAT = 1
    const val MIME = "application/vnd.bench.project+zip"
    private const val MAX_ENTRY = 32L shl 20
    private const val MAX_TOTAL = 96L shl 20
    private const val MAX_ENTRIES = 512

    @Serializable private data class Manifest(val app: String, val format: Int, val id: String, val name: String)

    private val json = Json { prettyPrint = true; encodeDefaults = false }

    /** Upgrades one format to the next, working on raw text by document name. Empty while there is only version 1. */
    private val migrations: Map<Int, (MutableMap<String, String>) -> Unit> = emptyMap()

    fun write(p: Project, out: OutputStream, thumbnail: ByteArray? = null) {
        val zip = ZipOutputStream(out)
        var total = 0L
        // The same limits as for reading: refuse now, while the old file is still there, instead of saving something that cannot be opened.
        fun put(name: String, bytes: ByteArray) { total += bytes.size; if (bytes.size > MAX_ENTRY || total > MAX_TOTAL) throw BadProjectException("The project is too large. Its longest waveforms or imported models have to be shorter"); zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() }
        fun <T> doc(name: String, s: KSerializer<T>, v: T) = put("$name.json", json.encodeToString(s, v).toByteArray())
        doc("manifest", Manifest.serializer(), Manifest("bench", FORMAT, p.id, p.name))
        doc("circuit", Circuit.serializer(), p.circuit)
        doc("schematic", SchematicLayout.serializer(), p.schematic)
        doc("breadboard", BreadboardLayout.serializer(), p.breadboard)
        doc("pcb", PcbLayout.serializer(), p.pcb)
        doc("analyses", ListSerializer(Analysis.serializer()), p.analyses)
        doc("models", ListSerializer(ImportedModel.serializer()), p.models)
        doc("firmware", ListSerializer(Firmware.serializer()), p.firmware)
        thumbnail?.let { put("thumbnail.png", it) }
        zip.finish()
    }

    private fun entries(input: InputStream): MutableMap<String, String> {
        val docs = HashMap<String, String>()
        var total = 0L; var count = 0
        val zip = ZipInputStream(input)
        while (true) {
            val e = zip.nextEntry ?: break
            if (++count > MAX_ENTRIES) throw BadProjectException("The file has too many parts")
            if (e.name.contains("..") || e.name.startsWith("/")) throw BadProjectException("The file contains an unsafe path")
            // Sizes in a zip header can lie, so count the bytes that really come out.
            val buf = ByteArrayOutputStream(); val chunk = ByteArray(64 shl 10); var n: Int
            while (zip.read(chunk).also { n = it } >= 0) {
                total += n
                if (buf.size() + n > MAX_ENTRY || total > MAX_TOTAL) throw BadProjectException("The file is too large to open safely")
                buf.write(chunk, 0, n)
            }
            if (e.name.endsWith(".json") && docs.put(e.name.removeSuffix(".json"), buf.toByteArray().decodeToString()) != null)
                throw BadProjectException("The file contains ${e.name} twice")
        }
        return docs
    }

    fun read(input: InputStream): Project = try {
        val docs = entries(input)
        val m = json.decodeFromString(Manifest.serializer(), docs["manifest"] ?: throw BadProjectException("This is not a BENCH project"))
        if (m.app != "bench") throw BadProjectException("This is not a BENCH project")
        if (m.format > FORMAT) throw BadProjectException("This project was made by a newer version of BENCH. Update the app to open it.")
        for (v in m.format until FORMAT) (migrations[v] ?: throw BadProjectException("Cannot upgrade format $v"))(docs)
        fun <T> doc(name: String, s: KSerializer<T>) = json.decodeFromString(s, docs[name] ?: throw BadProjectException("$name.json is missing"))
        Project(
            m.id, m.name, doc("circuit", Circuit.serializer()), doc("schematic", SchematicLayout.serializer()),
            doc("breadboard", BreadboardLayout.serializer()), doc("pcb", PcbLayout.serializer()),
            doc("analyses", ListSerializer(Analysis.serializer())), doc("models", ListSerializer(ImportedModel.serializer())),
            doc("firmware", ListSerializer(Firmware.serializer())),
        ).pruned().also(::check) /* Up to 0.5.1 a part that was only on the breadboard left its program behind when it was taken off. */
    } catch (e: BadProjectException) { throw e
    } catch (e: IOException) { throw BadProjectException("The file is damaged", e)
    } catch (e: IllegalArgumentException) { throw BadProjectException("The file is damaged: ${e.message?.lineSequence()?.first()}", e) }

    /** Rejects references to things that do not exist, so no editor ever has to cope with them. */
    fun check(p: Project) {
        fun need(ok: Boolean, what: String) { if (!ok) throw BadProjectException("The file is damaged: $what") }
        need(p.id.matches(Regex("[A-Za-z0-9_-]{1,64}")), "bad project id")
        val c = p.circuit
        need(Sheet.ROOT in c.sheets, "no main sheet")
        c.parts.forEach { (k, v) -> need(k == v.id && v.sheet in c.sheets, "part ${v.refDes}") }
        c.nets.forEach { (k, n) -> need(k == n.id && n.pins.all { it.part in c.parts }, "net ${n.name}") }
        p.schematic.symbols.forEach { need(it.part in c.parts && it.sheet in c.sheets, "symbol of ${it.part.v}") }
        p.schematic.wires.forEach { need(it.sheet in c.sheets, "wire ${it.id}") }
        val boards = p.breadboard.boards.mapTo(HashSet()) { it.id }
        val placed = p.breadboard.parts.mapTo(HashSet()) { it.part }; val posts = placed.mapTo(HashSet()) { ON_TABLE + it.v }
        fun there(h: Hole) = h.board in boards || h.board in posts
        need(p.breadboard.boards.size <= 40 && boards.size == p.breadboard.boards.size && boards.none { it.startsWith(ON_TABLE) } && posts.size == p.breadboard.parts.size, "breadboards")
        need(p.breadboard.boards.all { it.x in -9_999..9_999 && it.y in -9_999..9_999 } && p.breadboard.parts.all { it.x in -9_999..9_999 && it.y in -9_999..9_999 }, "breadboard position")
        p.breadboard.parts.forEach { b -> need(b.part in c.parts && b.leads.values.all(::there), "breadboard part") }
        p.breadboard.jumpers.forEach { j -> need(there(j.a) && there(j.b) && j.bends.size <= 40 && j.height in 0..100 && j.bends.all { it.x in -9_999..9_999 && it.y in -9_999..9_999 }, "jumper ${j.id}") }
        need(c.groups.size <= 2000 && c.groups.all { g -> g.name.length <= 200 && g.parts.all { it in c.parts } } && c.marks.keys.all { it in c.parts }, "groups")
        need(p.breadboard.notes.size <= 500 && p.breadboard.notes.all { it.text.length <= 1000 && it.x in -9_999..9_999 && it.y in -9_999..9_999 && (it.part == null || it.part in placed) }, "notes")
        need(p.breadboard.probes.size <= 40 && p.breadboard.probes.all { there(it.at) }, "probes")
        need(p.schematic.probes.size <= 40 && p.schematic.probes.all { it.at.x in -9_999_999..9_999_999 && it.at.y in -9_999_999..9_999_999 }, "schematic probes")
        need(p.firmware.map { it.part }.distinct().size == p.firmware.size && p.firmware.all { f -> f.part in c.parts && f.hex.length <= 1_500_000 && f.name.length <= 100 && f.more.size <= Firmware.MOST && f.more.all { it.name.matches(Firmware.NAME) } && f.files.sumOf { it.text.length } <= Firmware.LONGEST }, "program")
        p.pcb.parts.forEach { need(it.part in c.parts, "PCB part") }
        val b = p.pcb; fun near(n: Nm) = n.x in -METRE..METRE && n.y in -METRE..METRE
            fun wide(v: Long) = v in 1..METRE / 10
        need(b.copperLayers in listOf(1, 2, 4) && b.parts.distinctBy { it.part }.size == b.parts.size && b.parts.all { near(it.at) } && b.outline.size <= 20_000 && b.outline.all(::near) && b.rules.values.all { it in 0..METRE / 10 } && b.paint in 0..0xFFFFFF, "circuit board")
        need(b.tracks.size <= 100_000 && b.tracks.all { t -> t.points.size in 2..10_000 && wide(t.width) && t.points.all(::near) } && b.vias.size <= 100_000 && b.vias.all { near(it.at) && wide(it.drill) && wide(it.diameter) }, "tracks")
        need(b.pours.size <= 2000 && b.pours.all { a -> a.outline.size in 3..10_000 && a.outline.all(::near) } && b.holes.size <= 2000 && b.holes.all { near(it.at) && wide(it.drill) } && b.texts.size <= 500 && b.texts.all { near(it.at) && wide(it.size) && it.text.length <= 200 } && b.excused.values.all { it.length <= 1000 }, "copper areas, holes and texts")
    }
}

/**
 * Keeps one project safe on disk. A save goes to a temporary file which then replaces the old one in a single step,
 * so a crash at any instant leaves either the old or the new project, never half of one.
 */
class ProjectStore(private val dir: File, private val keep: Int = 5) {
    fun file(id: String) = File(dir, "$id.bench")
    private fun backups(id: String) = File(dir, "history/$id").listFiles()?.sortedByDescending { it.name }.orEmpty()

    fun save(p: Project, thumbnail: ByteArray? = null, nowMs: Long = System.currentTimeMillis()) {
        dir.mkdirs()
        val target = file(p.id); val tmp = File(dir, "${p.id}.tmp")
        FileOutputStream(tmp).use { f -> val b = BufferedOutputStream(f); ProjectFile.write(p, b, thumbnail); b.flush(); f.fd.sync() }
        // One backup a minute at most, so five of them span minutes of work rather than five keystrokes.
        val newest = backups(p.id).firstOrNull()?.name?.removeSuffix(".bench")?.toLongOrNull() ?: 0
        if (target.exists() && nowMs - newest >= 60_000) {
            val h = File(dir, "history/${p.id}").apply { mkdirs() }
            Files.copy(target.toPath(), File(h, "%015d.bench".format(nowMs)).toPath(), REPLACE_EXISTING)
            backups(p.id).drop(keep).forEach { it.delete() }
        }
        Files.move(tmp.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }

    /** Loads the project, or the newest backup that still opens. [Loaded.recovered] says which happened. */
    fun load(id: String): Loaded {
        val main = runCatching { file(id).inputStream().buffered().use(ProjectFile::read) }
        main.getOrNull()?.let { return Loaded(it, false) }
        for (b in backups(id)) runCatching { b.inputStream().buffered().use(ProjectFile::read) }.getOrNull()?.let { return Loaded(it, true) }
        throw main.exceptionOrNull()!!
    }

    fun delete(id: String) { file(id).delete(); File(dir, "history/$id").deleteRecursively() }
    fun ids(): List<String> = dir.listFiles { f -> f.extension == "bench" }?.map { it.nameWithoutExtension }.orEmpty()

    data class Loaded(val project: Project, val recovered: Boolean)
}

private const val METRE = 1_000_000_000L
