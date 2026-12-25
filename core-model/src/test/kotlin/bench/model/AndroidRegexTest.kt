package bench.model

import java.io.File
import kotlin.test.*

/** Android's regex engine refuses a closing brace that is not escaped; Java's accepts it, so only a device would show the crash. */
class AndroidRegexTest {
    private fun stray(p: String): Boolean {
        val bare = p.replace(Regex("""\\."""), "").replace(Regex("""\[\^?]?[^\]]*]"""), "").replace(Regex("""\{\d+(,\d*)?\}"""), "")
        return '}' in bare || '{' in bare
    }
    @Test fun `patterns also compile on Android`() {
        assertTrue(stray("""\{([^}]*)}""")); assertFalse(stray("""\{[^}]*\}|a{2,3}"""))
        val all = File("..").listFiles()!!.map { File(it, "src/main") }.filter { it.isDirectory }.flatMap { it.walk().filter { f -> f.extension == "kt" }.toList() }
            .flatMap { f -> Regex("(?:Regex|rule)\\((?:\"\"\"(.*?)\"\"\"|\"((?:[^\"\\\\]|\\\\.)*)\")").findAll(f.readText()).map { m -> f.name to (m.groupValues[1].ifEmpty { m.groupValues[2].replace("\\\\", "\\") }) } }
        assertTrue(all.size > 40, "only ${all.size} patterns found"); assertEquals(emptyList(), all.filter { stray(it.second.replace(Regex("\\$\\{[^}]*\\}"), "x")) })
    }
}
