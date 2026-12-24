package bench.board

import bench.model.*
import java.io.File
import java.nio.*
import java.util.Base64

/** Writes a scene to a file that tools/scene.html can show in a browser with the same renderer as the app. */
object Dump {
    private fun b(f: FloatArray) = ByteBuffer.allocate(f.size * 4).order(ByteOrder.LITTLE_ENDIAN).also { it.asFloatBuffer().put(f) }.array().let { Base64.getEncoder().encodeToString(it) }
    private fun b(f: IntArray) = ByteBuffer.allocate(f.size * 4).order(ByteOrder.LITTLE_ENDIAN).also { it.asIntBuffer().put(f) }.array().let { Base64.getEncoder().encodeToString(it) }
    fun write(name: String, things: List<Drawn>, eye: V3, at: V3) { val meshes = LinkedHashMap<String, Mesh>(); val pieces = things.flatMap { it.pieces }; pieces.forEach { p -> meshes.getOrPut(p.key) { Mesher().apply(p.build).build() } }; val index = meshes.keys.withIndex().associate { it.value to it.index }
        val out = File("build/scene").also { it.mkdirs() }.resolve("$name.json")
        out.writeText(buildString { append("{\"eye\":[${eye.x},${eye.y},${eye.z}],\"at\":[${at.x},${at.y},${at.z}],\"meshes\":["); append(meshes.values.joinToString(",") { m -> "{\"p\":\"${b(m.positions)}\",\"t\":\"${b(m.tangents())}\",\"c\":\"${Base64.getEncoder().encodeToString(m.colours)}\",\"f\":\"${b(m.finish)}\",\"i\":\"${b(m.indices)}\",\"lo\":[${m.low.x},${m.low.y},${m.low.z}],\"hi\":[${m.high.x},${m.high.y},${m.high.z}]}" })
            append("],\"pieces\":["); append(pieces.joinToString(",") { p -> "{\"m\":${index[p.key]},\"at\":[${p.at.m.joinToString(",")}],\"clear\":${p.clear},\"glow\":[${p.glow?.let { "${it.x},${it.y},${it.z}" } ?: "0,0,0"}]}" }); append("]}") })
        println("$name: ${pieces.size} pieces, ${meshes.size} meshes, ${meshes.values.sumOf { it.indices.size / 3 }} triangles") }
}
