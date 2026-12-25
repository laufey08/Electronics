package bench.schematic

import bench.model.*
import bench.sim.ModelIndex
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** A library part with the user's own values and, if there is one, an imported model. Placing it copies everything into the project, so the project opens anywhere. */
@Serializable data class SavedPart(val id: String, val name: String, val definition: PartDefId, val values: Map<String, String> = emptyMap(), val tolerance: Double? = null, val pkg: String? = null, val model: ModelRef? = null, val file: ImportedModel? = null) {
    /** Applies this to a part that was just placed. */
    fun fill(p: Project, part: PartId): Project {
        val f = file; val old = f?.let { n -> p.models.firstOrNull { it.file == n.file } }
        require(f == null || old == null || old.text == f.text) { "This project already holds a different model file called ${f!!.file}. Rename one of the two" }
        require(old != null || model == null || ModelIndex.kindOf(p.models, model.name) == null) { "This project already holds a different model called ${model!!.name}. Rename one of the two" }
        val q = if (f == null || old != null) p else p.copy(models = p.models + f)
        return q.copy(circuit = q.circuit.copy(parts = q.circuit.parts + (part to q.circuit.parts.getValue(part).copy(values = values, tolerance = tolerance, pkg = pkg, model = model))))
    }
    companion object {
        fun of(p: Project, part: Part, id: String, name: String) = SavedPart(id, name, part.definition, part.values, part.tolerance, part.pkg, part.model,
            part.model?.let { m -> p.models.firstOrNull { f -> ModelIndex.entries(f.text).any { it.name.equals(m.name, true) } } })
    }
}

/** One small file per saved part. A file that cannot be read is skipped, never deleted. */
class SavedParts(private val dir: File) {
    private val json = Json { ignoreUnknownKeys = true }
    fun all(): List<SavedPart> = dir.listFiles { f -> f.extension == "json" }.orEmpty().mapNotNull { runCatching { json.decodeFromString(SavedPart.serializer(), it.readText()) }.getOrNull() }.sortedBy { it.name.lowercase() }
    fun save(p: SavedPart) { dir.mkdirs(); val t = File(dir, "${p.id}.tmp"); t.writeText(json.encodeToString(SavedPart.serializer(), p)); check(t.renameTo(File(dir, "${p.id}.json"))) { "The part could not be saved" } }
    fun remove(id: String) { File(dir, "$id.json").delete() }
}
