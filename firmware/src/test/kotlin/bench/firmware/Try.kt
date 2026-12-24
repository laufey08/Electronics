package bench.firmware

import java.io.File

/** By hand: compiles files for a chip and writes program.bin and the listing. `Try chip out file…` */
fun main(a: Array<String>) {
    val list = StringBuilder(); val b = Compiler.build(Target(Chip.of(a[0]), 16000000), a.drop(2).map { Source(File(it).name, File(it).readText()) }) { list.append(it).append('\n') }
    for (p in b.problems) println("${p.file}:${p.line}: ${if (p.warning) "note: " else ""}${p.text}"); File(a[1] + ".s").writeText(list.toString()); val i = b.image ?: return System.exit(1); File(a[1] + ".bin").writeBytes(i.flash); System.err.println("${i.flash.size} bytes, ${i.ram} of memory")
}
