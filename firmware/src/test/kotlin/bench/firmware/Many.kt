package bench.firmware

import java.io.File

/** By hand: compiles every program of a folder: name.cpp to name.bin. `Many chip folder` */
fun main(a: Array<String>) {
    val lib = File("native/chips/test/programs/speak.h"); val speak = Source("speak.h", lib.readText())
    for (f in File(a[1]).listFiles()!!.filter { it.name.endsWith(".cpp") }.sorted()) {
        val b = try { Compiler.build(Target(Chip.of(a[0]), 16000000), listOf(Source(f.name, f.readText()), speak)) } catch (e: Throwable) { println("${f.name}: $e ${e.stackTrace.take(3)}"); continue }
        val i = b.image; if (i == null) println("${f.name}: ${b.problems.filter { !it.warning }.take(3).map { "${it.line} ${it.text}" }}") else File(f.path.replace(".cpp", ".bin")).writeBytes(i.flash)
    }
}
