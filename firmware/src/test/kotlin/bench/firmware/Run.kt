package bench.firmware

import java.io.File
import kotlin.test.fail

/** Runs compiled programs on the simulated chip, by way of the small program native/chips/test/world.cpp. */
object Run {
    private val top = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
    private val world: File by lazy {
        val out = File(top, "native/build/chips/world"); val src = listOf("test/world.cpp", "avr_cpu.cpp", "avr_io.cpp", "avr.h").map { File(top, "native/chips/$it") }
        if (!out.exists() || src.any { it.lastModified() > out.lastModified() }) { out.parentFile.mkdirs(); val p = ProcessBuilder(listOf("g++", "-std=c++17", "-O2", "-w", "-o", out.path) + src.dropLast(1).map { it.path }).redirectErrorStream(true).start(); val s = p.inputStream.bufferedReader().readText(); if (p.waitFor() != 0) fail("g++ is needed for this test: $s") }; out
    }
    fun sketch(n: String) = File(top, "firmware/src/test/resources/sketches/$n.ino").readText()
    fun expected(n: String) = File(top, "firmware/src/test/resources/expected/$n.txt").readText(Charsets.ISO_8859_1)
    fun program(n: String) = Source("$n.cpp", File(top, "native/chips/test/programs/$n.cpp").readText()) to Source("speak.h", File(top, "native/chips/test/programs/speak.h").readText())
    fun build(chip: String, tabs: List<Source>, hz: Long = 16_000_000): Image { val b = Compiler.build(Target(Chip.of(chip), hz.toInt()), tabs); return b.image ?: fail(b.problems.joinToString("\n")) }
    /** [chips] are pairs of a chip's name and its program; [wires] are the words that world.cpp takes. */
    fun world(ms: Int, chips: List<Pair<String, Image>>, wires: String = ""): String {
        val files = chips.flatMap { (c, i) -> val f = File.createTempFile("bench", ".bin"); f.deleteOnExit(); f.writeBytes(i.flash); listOf("$top/firmware/src/main/resources/chips/$c.txt", f.path) }
        val p = ProcessBuilder(listOf(world.path, "$ms") + files + "--" + Regex("\"[^\"]*\"|\\S+").findAll(wires).map { it.value.trim('"') }).redirectErrorStream(true).start(); return p.inputStream.bufferedReader(Charsets.ISO_8859_1).readText().replace("\r", "").also { p.waitFor() }
    }
    fun sketch(chip: String, name: String, ms: Int, wires: String = "") = world(ms, listOf(chip to build(chip, listOf(Source("$name.ino", sketch(name))))), wires)
}
