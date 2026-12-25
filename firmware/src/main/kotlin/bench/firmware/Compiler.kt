package bench.firmware

class Source(val name: String, val text: String)
/** A board or bare chip that a program can be made for. [defines] are the names its programs may ask for with #ifdef. */
class Target(val chip: Chip, val hz: Int, val defines: Map<String, String> = emptyMap())
class Symbol(val name: String, val type: String, val address: Int, val size: Int)
/** A finished program. [lines] says which line of which file starts at which word of the flash. */
class Image(val chip: String, val hz: Int, val flash: ByteArray, val ram: Int, val lines: List<Triple<Int, String, Int>>, val globals: List<Symbol>, val routines: List<Pair<Int, String>>) {
    val hex: String by lazy { IntelHex.write(flash) }
    /** Where a new line of the program begins; the places at which one can stop. */
    val stops: List<Triple<Int, String, Int>> by lazy { lines.filterIndexed { i, l -> i == 0 || lines[i - 1].let { it.second != l.second || it.third != l.third } } }
    /** The first place at this line, or at the next line that does something. */
    fun stop(file: String, line: Int) = stops.filter { it.second == file && it.third >= line }.minWithOrNull(compareBy({ it.third }, { it.first }))
    /** The line that is about to run when the chip stands at [pc]. */
    fun where(pc: Int): Pair<String, Int>? = lines.lastOrNull { it.first <= pc }?.let { it.second to it.third }
}
class Build(val image: Image?, val problems: List<Problem>)

object Compiler {
    fun build(target: Target, tabs: List<Source>, listing: ((String) -> Unit)? = null): Build {
        val problems = ArrayList<Problem>(); val files = Files(); val chip = target.chip
        fun fail(e: Stop): Build { val p = Problem(files.names.getOrElse(fileOf(e.pos)) { "?" }, lineOf(e.pos), e.message!!); if (p !in problems) problems += p; return Build(null, order(problems)) }
        try {
            val open = { n: String, from: String -> tabs.firstOrNull { it.name == n }?.let { it.name to it.text } ?: Library.file(n)?.let { "<$n>" to it } }
            val pre = Preprocessor(chip, files, Library.defines(target), problems, open); val front = Front(chip, files, problems)
            val main = tabs.filter { it.name.endsWith(".ino") || !it.name.contains('.') }; val others = tabs.filter { it.name.endsWith(".cpp") || it.name.endsWith(".c") }; val sketch = main.isNotEmpty()
            val words = ArrayList<Tok>(); words += pre.run("<start>", if (sketch) "#include <Arduino.h>\n" else "#include <builtin.h>\n"); for (t in main + others) words += pre.run(t.name, t.text); front.program(words)
            if (front.root.names["main"] == null) { if (problems.none { !it.warning }) for (n in listOf("setup", "loop")) if (front.root.names[n] == null) problems += Problem(tabs.firstOrNull()?.name ?: "", 1, "The program has no $n(): " + (front.functions.firstOrNull { it.name.equals(n, true) }?.let { "${it.name}() is spelled with other letters; capitals count" } ?: "write void $n() { }")); if (problems.any { !it.warning }) return Build(null, order(problems)); front.program(pre.run("<main>", Library.file("main.h")!!)) }
            front.finish(); if (problems.any { !it.warning }) return Build(null, order(problems)); val image = Linker(front, target, files, listing).link(); if (problems.any { !it.warning }) return Build(null, order(problems)); return Build(image, order(problems))
        } catch (e: Stop) { return fail(e) }
    }
    private fun order(l: List<Problem>) = l.distinct().sortedWith(compareBy({ it.warning }, { it.file }, { it.line }))
}

/** Generates what is used, gives everything an address, and writes the flash. */
internal class Linker(private val front: Front, private val target: Target, private val files: Files, private val listing: ((String) -> Unit)?) {
    private val chip = target.chip; private val ids = HashMap<String, String>(); private fun id(s: String) = ids.getOrPut(s) { if (s.all { it.isLetterOrDigit() || it == '_' || it == '.' }) s else "$${ids.size}" }
    private val asm = Assembler(chip) { p, m -> throw Stop(p, m) }

    fun link(): Image {
        val gen = Generator(front, chip); val done = HashSet<String>(); val code = ArrayList<Pair<String, List<String>>>(); val q = ArrayDeque<Fn>(); val runtime = LinkedHashSet<String>()
        fun ask(f: Fn) { if (f.label in done) return; done += f.label; q += f }
        fun routine(n: String) { if (!runtime.add(n)) return; val l = Library.routine(n, chip) ?: throw Stop(0, "(inside) there is no routine $n"); for (x in l) { val t = x.trim(); if (t.startsWith("call __") || t.startsWith("jmp __")) t.substringAfter(' ').let { if (it != "__exit") routine(it) } } }
        fun emit(r: Routine) { Registers.assign(r); code += r.label to Emitter(chip, r) { id(it) }.write() }
        ask(front.named("main")); front.functions.filter { it.interrupt >= 0 && it.needs == null }.forEach { ask(it) }
        // Objects and interrupts of the library that nobody uses cost nothing.
        val unused = front.startup.filter { (v, _) -> v != null && front.quietly(v.pos) }.toMutableList(); val own = front.startup.filter { it !in unused }.toMutableList(); own.forEach { (v, _) -> v?.used = true }; val extra = front.functions.filter { it.interrupt >= 0 && it.needs != null }.toMutableList()
        fun wanted(n: String): Boolean = when (val x = front.root.names[n]) { is Var -> x.used; is List<*> -> x.any { (it as Fn).label in done }; else -> false }
        for (v in front.globals.toList()) v.data?.refs?.forEach { (_, s, _) -> if (s.startsWith("()")) front.functions.firstOrNull { it.label == s.drop(2) }?.let { ask(it) } }
        var init = false; val tables = LinkedHashSet<Cls>()
        while (true) {
            while (q.isNotEmpty()) { val f = q.removeFirst(); front.use(f); front.finish(); if (front.problems.any { !it.warning }) throw Stop(front.problems.first { !it.warning }.let { p -> posOf(files.names.indexOf(p.file), p.line) }, front.problems.first { !it.warning }.text)
                if (!f.defined) { if (Library.routine(f.name, chip) != null) { routine(f.name); ids[f.label] = f.name; continue }; if (f.pure) continue; throw front.undefined(f) }; emit(gen.routine(f)); gen.asked.forEach { ask(it) }; gen.asked.clear() }
            val now = extra.filter { wanted(it.needs!!) }; if (now.isNotEmpty()) { extra -= now.toSet(); now.forEach { ask(it) }; continue }
            val more = unused.filter { it.first!!.used } + own; if (more.isNotEmpty()) { unused -= more.toSet(); own.clear(); for ((_, e) in more) Walk.each(e) { x -> if (x is Call && x.fn != null) ask(x.fn) }; continue }
            val fresh = gen.vtables.filter { tables.add(it) }; if (fresh.isNotEmpty()) { for (c in fresh) for (f in c.vtable) if (!f.pure) ask(f); continue }
            if (init) break; init = true; val l = front.startup.filter { it !in unused }.map { it.second }; if (l.isNotEmpty()) { emit(gen.startup(l)); gen.asked.forEach { ask(it) }; gen.asked.clear() }
        }
        // The jump table, the constants, the start, the program.
        val vectors = HashMap<Int, Fn>(); for (f in front.functions) if (f.interrupt >= 0 && (f.needs == null || f.label in done)) { val o = vectors.put(f.interrupt, f); if (o != null) { val (own, lib) = if (o.needs == null) o to f else f to o; throw Stop(own.pos, if (lib.needs == null) "This interrupt has two functions" else "This interrupt is already used by ${lib.needs} of the library, so the program cannot have its own ISR for it") } }; val table = chip.vectorCount * chip.vectorSize; var at = table; val flash = ArrayList<Pair<Data, Int>>()
        val text = StringBuilder(); fun line(s: String) { asm.add(s); if (listing != null) listing.invoke(s) }
        val live = front.globals.filter { it.data != null && (it.used || it.type.isVol) }; for (v in live) if (v.data!!.flash) { asm.values[id(v.label)] = at; flash += v.data!! to at; at += v.data!!.bytes.size }
        for (c in tables) { asm.values[id("vt.${c.name}")] = at; at += 2 * c.vtable.size }; at = (at + 1) and 1.inv(); val codeStart = at / 2
        var ram = chip.ramStart; val copied = ArrayList<Pair<Data, Int>>(); val inits = live.filter { !it.data!!.flash && !it.noinit && (it.data!!.bytes.any { b -> b.toInt() != 0 } || it.data!!.refs.isNotEmpty()) }.map { it.data!! } + front.texts.values; for (d in inits) { asm.values[id(d.label)] = ram; copied += d to ram; ram += d.bytes.size }; val dataEnd = ram
        for (v in live) if (!v.data!!.flash && !v.noinit && v.data !in inits) { asm.values[id(v.label)] = ram; ram += v.data!!.bytes.size }; val bssEnd = ram; var kept = 0; for (v in live) if (v.kept) { asm.values[id(v.label)] = kept; kept += v.data!!.bytes.size; if (kept > chip.eeprom) throw Stop(v.pos, "The EEPROM of the ${chip.title} has only ${chip.eeprom} bytes") } else if (v.noinit && !v.data!!.flash) { asm.values[id(v.label)] = ram; ram += v.data!!.bytes.size }
        asm.values["__heap_start"] = ram; asm.values["__ram_end"] = chip.ramStart + chip.ram; if (ram > chip.ramStart + chip.ram) throw Stop(posOf(files.add(""), 0), "The variables need ${ram - chip.ramStart} bytes, but the ${chip.title} has ${chip.ram} bytes of memory. Large tables and texts can stay in the flash: PROGMEM and F(\"…\")")
        val end = chip.ramStart + chip.ram - 1; val dataSize = dataEnd - chip.ramStart; line("__start:"); line("eor r1, r1"); line("out 63, r1"); line("ldi r28, ${end and 255}"); line("ldi r29, ${end shr 8}"); line("out 62, r29"); line("out 61, r28")
        if (dataSize > 0) { line("ldi r26, ${chip.ramStart and 255}"); line("ldi r27, ${chip.ramStart shr 8}"); line("ldi r30, lo8(__image+0)"); line("ldi r31, hi8(__image+0)"); if (chip.pcBytes == 3) { line("ldi r16, bank"); line("out 59, r16") }; line("ldi r17, ${dataEnd shr 8}"); line(".copy:"); line(if (chip.pcBytes == 3) "elpm r0, Z+" else "lpm r0, Z+"); line("st X+, r0"); line("cpi r26, ${dataEnd and 255}"); line("cpc r27, r17"); line("brne .copy") }
        if (bssEnd > dataEnd) { line("ldi r26, ${dataEnd and 255}"); line("ldi r27, ${dataEnd shr 8}"); line("ldi r17, ${bssEnd shr 8}"); line(".clear:"); line("st X+, r1"); line("cpi r26, ${bssEnd and 255}"); line("cpc r27, r17"); line("brne .clear") }
        if (code.any { it.first == "__init" }) line("call __init"); line("call main"); line("__exit:"); line("cli"); line(".stop:"); line("jmp .stop"); line("__none:"); line("jmp __start")
        for ((n, l) in code) { listing?.invoke("; $n"); l.forEach { line(it) } }; for (n in runtime) { line("$n:"); Library.routine(n, chip)!!.forEach { line(it.trim()) } }
        asm.values["__image"] = 0; asm.values["bank"] = 0; var stop = asm.layout(codeStart); asm.values["__image"] = 2 * stop and 0xFFFF; asm.values["bank"] = 2 * stop shr 16; val size = 2 * stop + dataSize
        if (size > chip.flash) throw Stop(0, "The program is ${size} bytes, but the ${chip.title} has ${chip.flash} bytes of flash"); if (at > 65535) throw Stop(0, "The constants in the flash are more than 64 kB"); val out = ByteArray(size)
        fun word(p: Int, w: Int) { out[p] = w.toByte(); out[p + 1] = (w shr 8).toByte() }; fun jump(p: Int, t: Int) { if (chip.vectorSize == 4) { word(p, 0x940C or (t shr 16 and 1) or (t shr 17 and 31 shl 4)); word(p + 2, t and 0xFFFF) } else word(p, 0xC000 or (t - p / 2 - 1 and 0xFFF)) }
        for (i in 0 until chip.vectorCount) jump(i * chip.vectorSize, if (i == 0) asm.mark("__start")!! else vectors[i]?.let { asm.mark(id(it.label)) } ?: asm.mark("__none")!!)
        fun fill(d: Data, p: Int) { d.bytes.copyInto(out, p); for ((o, s, n) in d.refs) word(p + o, if (s.startsWith("()")) asm.mark(id(s.drop(2)))!! else asm.values[id(s)]!! + n) }
        for ((d, p) in flash) fill(d, p); for (c in tables) { var p = asm.values[id("vt.${c.name}")]!!; for (f in c.vtable) { word(p, if (f.pure) 0 else asm.mark(id(f.label))!!); p += 2 } }; for ((d, p) in copied) fill(d, 2 * stop + p - chip.ramStart); asm.write(out)
        val lines = asm.lines.filter { fileOf(it.second) < files.names.size }.map { Triple(it.first, files.names[fileOf(it.second)], lineOf(it.second)) }.filter { !it.second.startsWith("<") && !it.second.startsWith("(") }
        return Image(chip.id, target.hz, out, ram - chip.ramStart, lines, live.filter { !it.data!!.flash && !front.quietly(it.pos) }.map { Symbol(it.name, it.type.toString(), asm.values[id(it.label)]!!, it.type.size) }, (code.map { it.first } + runtime).mapNotNull { n -> asm.mark(id(n))?.let { it to n.substringBefore('@') } }.sortedBy { it.first })
    }
}
