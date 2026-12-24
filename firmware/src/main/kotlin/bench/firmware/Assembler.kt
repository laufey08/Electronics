package bench.firmware

/** Turns instructions written as text into machine code. Jumps start short and grow until everything is in reach. */
internal class Assembler(private val chip: Chip, private val fail: (Int, String) -> Nothing) {
    private class Item(val op: String, val a: String, val b: String, val pos: Int) { var size = 1; var at = 0 }
    private val items = ArrayList<Item>(); private val marks = HashMap<String, Int>(); private var pos = 0; val values = HashMap<String, Int>()
    /** Where each statement starts: word address and place in the program. */
    val lines = ArrayList<Pair<Int, Int>>(); private val lineItems = ArrayList<Pair<Int, Int>>(); private var numbered = 0

    fun add(l: String) {
        if (l.startsWith(".pos ")) { pos = l.substring(5).toInt(); if (lineItems.lastOrNull()?.first == items.size) lineItems.removeAt(lineItems.size - 1); lineItems += items.size to pos; return }
        if (l[0] == '!') { inline(l.substring(1)); return }; if (l.endsWith(':')) { marks[l.dropLast(1)] = items.size; return }
        val sp = l.indexOf(' '); val op = if (sp < 0) l else l.substring(0, sp); val rest = if (sp < 0) "" else l.substring(sp + 1); val c = rest.indexOf(", "); push(op, if (c < 0) rest else rest.substring(0, c), if (c < 0) "" else rest.substring(c + 2))
    }
    private fun push(op: String, a: String, b: String) { items += Item(op, a, b, pos).also { it.size = if (op == "lds" || op == "sts") 2 else if (op == ".words") a.length / 4 else 1 } }
    fun words(hex: String) = push(".words", hex, "")
    /** asm("…") as people write it for avr-gcc. */
    private fun inline(l0: String) {
        var l = l0.substringBefore("//").trim(); if (l.isEmpty()) return; Regex("^(\\w+):").find(l)?.let { m -> val n = m.groupValues[1]; marks["asm.$n" + if (n.all { it.isDigit() }) ".${numbered++}" else ""] = items.size; l = l.substring(m.range.last + 1).trim(); if (l.isEmpty()) return }
        val op = l.substringBefore(' ').substringBefore('\t').lowercase(); val r = l.substring(op.length).trim().split(',').map { it.trim() }; fun reg(s: String) = if (s.matches(Regex("[rR]\\d+"))) "r" + s.drop(1) else when (s) { "__zero_reg__" -> "r1"; "__tmp_reg__" -> "r0"; "__SREG__" -> "63"; "__SP_L__" -> "61"; "__SP_H__" -> "62"; else -> s }
        if (op !in plain && op !in simple && op !in setOf("jmp", "call", "rjmp", "rcall", "lds", "sts", "in", "out", "sbi", "cbi", "sbic", "sbis", "sbrc", "sbrs", "lpm", "elpm", "ld", "st", "ldd", "std", "movw", "adiw", "sbiw", "tst", "clr", "lsl", "rol", "ser", "cbr", "sbr", "bst", "bld") && op !in immediate && op !in branches) fail(pos, "asm: “$op” is not an instruction of this chip")
        val a = reg(r[0]); val b = reg(r.getOrElse(1) { "" }); when (op) { "tst" -> push("and", a, a); "clr" -> push("eor", a, a); "lsl" -> push("add", a, a); "rol" -> push("adc", a, a); "ser" -> push("ldi", a, "255"); "sbr" -> push("ori", a, b); "cbr" -> push("andi", a, (255 - (number(b) ?: 0)).toString())
            "jmp", "rjmp", "call", "rcall" -> { val t = target(a); push(if (op.endsWith("jmp")) "jmp" else "call", t, "") }; else -> if (op in branches) push(op, target(a), "") else push(op, a, b) }
    }
    private fun target(a: String): String = number(a)?.let { "=" + it / 2 } ?: Regex("(\\d+)([bf])").matchEntire(a)?.let { m -> val n = m.groupValues[1]; if (m.groupValues[2] == "b") "=~" + (marks.entries.filter { it.key.startsWith("asm.$n.") }.maxOfOrNull { it.value } ?: fail(pos, "asm: there is no label $n before this")) else fail(pos, "asm: jumps forward to a number are not supported; use a name") } ?: if (a.startsWith(".+") || a.startsWith(".-")) "=+" + (1 + a.drop(1).toInt() / 2 + items.size) else "asm.$a"
    private fun number(s: String): Int? = if (s.startsWith("0x", true)) s.drop(2).toIntOrNull(16) else s.toIntOrNull()

    private fun place(s: String): Int = when { s.startsWith("=~") -> address[s.drop(2).toInt()]; s.startsWith("=+") -> address[s.drop(2).toInt()]; s.startsWith("=") -> s.drop(1).toInt(); else -> marks[s]?.let { address[it] } ?: marks[s.removePrefix("asm.")]?.let { address[it] } ?: fail(pos, "“${s.removePrefix("asm.")}” is asked for but does not exist") }
    private var address = IntArray(0)
    private val words get() = chip.flash / 2
    /** Lays everything out from the word address [from]; gives the word address after the end. */
    fun layout(from: Int): Int {
        address = IntArray(items.size + 1)
        while (true) { var at = from; for ((i, x) in items.withIndex()) { address[i] = at; x.at = at; at += x.size }; address[items.size] = at; var grown = false
            for (x in items) { pos = x.pos; val near = when (x.op) { "jmp", "call" -> { val d = distance(place(x.a), x.at + 1); if (d in -2048..2047) 1 else 2 }; in branches -> { val d = distance(place(x.a), x.at + 1); if (d in -64..63) 1 else if (distance(place(x.a), x.at + 2) in -2048..2047) 2 else 3 }; else -> x.size }; if (near > x.size) { x.size = near; grown = true } }
            if (!grown) { lines.clear(); for ((i, p) in lineItems) if (i < items.size) lines += address[i] to p; return at } }
    }
    private fun distance(to: Int, from: Int): Int { val d = to - from; return if (chip.long) d else ((d + words / 2) and (words - 1)) - words / 2 }
    fun mark(s: String): Int? = marks[s]?.let { address[it] }

    private fun value(s0: String): Int { var s = s0; if (s.startsWith("-(")) return -value(s.substring(2, s.length - 1)); val pm = s.startsWith("pm:"); if (pm) s = s.drop(3); number(s)?.let { return it }; val i = s.lastIndexOf('+'); val n = if (i > 0) s.substring(i + 1).toInt() else 0; val b = if (i > 0) s.substring(0, i) else s; if (pm) return place(b) + n; return (values[b] ?: marks[b]?.let { address[it] * 2 } ?: fail(pos, "“$b” is asked for but does not exist")) + n }
    private fun imm(s: String): Int = if (s.startsWith("lo8(")) value(s.substring(4, s.length - 1)) and 255 else if (s.startsWith("hi8(")) value(s.substring(4, s.length - 1)) shr 8 and 255 else value(s)
    private fun reg(s: String, from: Int = 0, step: Int = 1): Int { val n = if (s.startsWith("r")) s.drop(1).toIntOrNull() else null; if (n == null || n !in from..31 || (n - from) % step != 0) fail(pos, "asm: “$s” cannot be used here"); return n }

    fun write(out: ByteArray) {
        fun put(at: Int, w: Int) { if (2 * at + 1 < out.size) { out[2 * at] = w.toByte(); out[2 * at + 1] = (w shr 8).toByte() } }
        for (x in items) { pos = x.pos; val at = x.at; val a = x.a; val b = x.b
            fun two(base: Int) = put(at, base or (reg(a) shl 4) or (reg(b) and 15) or (reg(b) and 16 shl 5))
                fun imm(base: Int) { val k = this.imm(b) and 255; put(at, base or (reg(a, 16) - 16 shl 4) or (k and 15) or (k and 0xF0 shl 4)) }; fun jump(base: Int, t: Int, from: Int) = put(from, base or (distance(t, from + 1) and 0xFFF))
            fun long(base: Int, t: Int, from: Int) { put(from, base or (t shr 16 and 1) or (t shr 17 and 31 shl 4)); put(from + 1, t and 0xFFFF) }
            fun bit(base: Int) { put(at, base or (reg(a) shl 4) or (value(b) and 7)) }; fun ioBit(base: Int) { val p = value(a); if (p !in 0..31) fail(pos, "asm: only ports 0 to 31 have single bits"); put(at, base or (p shl 3) or (value(b) and 7)) }
            when (x.op) {
                in plain -> put(at, plain[x.op]!!); in simple -> simple[x.op]!!.let { (base, n) -> if (n == 2) two(base) else put(at, base or (reg(a) shl 4)) }; in immediate -> imm(immediate[x.op]!!)
                "movw" -> put(at, 0x0100 or (reg(a, 0, 2) / 2 shl 4) or reg(b, 0, 2) / 2); "adiw", "sbiw" -> { val k = this.imm(b); put(at, (if (x.op == "adiw") 0x9600 else 0x9700) or ((reg(a, 24, 2) - 24) / 2 shl 4) or (k and 15) or (k and 0x30 shl 2)) }
                "in" -> { val k = value(b); put(at, 0xB000 or (reg(a) shl 4) or (k and 15) or (k and 0x30 shl 5)) }; "out" -> { val k = value(a); put(at, 0xB800 or (reg(b) shl 4) or (k and 15) or (k and 0x30 shl 5)) }
                "sbi" -> ioBit(0x9A00); "cbi" -> ioBit(0x9800); "sbic" -> ioBit(0x9900); "sbis" -> ioBit(0x9B00); "sbrc" -> bit(0xFC00); "sbrs" -> bit(0xFE00); "bst" -> bit(0xFA00); "bld" -> bit(0xF800)
                "lds" -> { put(at, 0x9000 or (reg(a) shl 4)); put(at + 1, value(b)) }; "sts" -> { put(at, 0x9200 or (reg(b) shl 4)); put(at + 1, value(a)) }
                "ldd", "ld" -> memory(b, reg(a), 0) { put(at, it) }; "std", "st" -> memory(a, reg(b), 0x200) { put(at, it) }
                "lpm" -> put(at, if (a.isEmpty()) 0x95C8 else (if (b == "Z+") 0x9005 else 0x9004) or (reg(a) shl 4)); "elpm" -> put(at, if (a.isEmpty()) 0x95D8 else (if (b == "Z+") 0x9007 else 0x9006) or (reg(a) shl 4))
                "jmp" -> { val t = place(a); if (x.size == 1) jump(0xC000, t, at) else long(0x940C, t, at) }; "call" -> { val t = place(a); if (x.size == 1) jump(0xD000, t, at) else long(0x940E, t, at) }; "rcall" -> put(at, 0xD000 or (a.drop(2).toInt() / 2 and 0xFFF))
                in branches -> { val t = place(a); val c = branches[x.op]!!; if (x.size == 1) put(at, c or (distance(t, at + 1) and 127 shl 3)) else { put(at, (c xor 0x0400) or (x.size - 1 shl 3)); if (x.size == 2) jump(0xC000, t, at + 1) else long(0x940C, t, at + 1) } }
                ".words" -> for (i in 0 until x.size) put(at + i, a.substring(4 * i, 4 * i + 4).toInt(16))
                else -> fail(pos, "asm: “${x.op}” is not known")
            } }
    }
    private fun memory(m: String, r: Int, store: Int, put: (Int) -> Unit) {
        val base = when (m) { "X" -> 0x900C; "X+" -> 0x900D; "-X" -> 0x900E; "Y+" -> 0x9009; "-Y" -> 0x900A; "Z+" -> 0x9001; "-Z" -> 0x9002; else -> 0 }; if (base != 0) { put(base or store or (r shl 4)); return }
        val q = if (m.length > 1) m.drop(2).toInt() else 0; if (q !in 0..63 || m[0] !in "YZ") fail(pos, "asm: “$m” is out of reach"); put(0x8000 or store or (if (m[0] == 'Y') 8 else 0) or (r shl 4) or (q and 7) or (q and 0x18 shl 7) or (q and 0x20 shl 8))
    }

    companion object {
        val plain = mapOf("nop" to 0, "ret" to 0x9508, "reti" to 0x9518, "sleep" to 0x9588, "break" to 0x9598, "wdr" to 0x95A8, "ijmp" to 0x9409, "icall" to 0x9509, "eijmp" to 0x9419, "eicall" to 0x9519, "spm" to 0x95E8, "sec" to 0x9408, "clc" to 0x9488, "sez" to 0x9418, "clz" to 0x9498, "sen" to 0x9428, "cln" to 0x94A8, "sev" to 0x9438, "clv" to 0x94B8, "set" to 0x9468, "clt" to 0x94E8, "sei" to 0x9478, "cli" to 0x94F8, "seh" to 0x9458, "clh" to 0x94D8, "ses" to 0x9448, "cls" to 0x94C8)
        val simple = mapOf("add" to (0x0C00 to 2), "adc" to (0x1C00 to 2), "sub" to (0x1800 to 2), "sbc" to (0x0800 to 2), "and" to (0x2000 to 2), "or" to (0x2800 to 2), "eor" to (0x2400 to 2), "mov" to (0x2C00 to 2), "cp" to (0x1400 to 2), "cpc" to (0x0400 to 2), "cpse" to (0x1000 to 2), "mul" to (0x9C00 to 2), "com" to (0x9400 to 1), "neg" to (0x9401 to 1), "swap" to (0x9402 to 1), "inc" to (0x9403 to 1), "asr" to (0x9405 to 1), "lsr" to (0x9406 to 1), "ror" to (0x9407 to 1), "dec" to (0x940A to 1), "push" to (0x920F to 1), "pop" to (0x900F to 1))
        val immediate = mapOf("ldi" to 0xE000, "subi" to 0x5000, "sbci" to 0x4000, "andi" to 0x7000, "ori" to 0x6000, "cpi" to 0x3000)
        val branches = mapOf("breq" to 0xF001, "brne" to 0xF401, "brcs" to 0xF000, "brlo" to 0xF000, "brcc" to 0xF400, "brsh" to 0xF400, "brlt" to 0xF004, "brge" to 0xF404, "brmi" to 0xF002, "brpl" to 0xF402, "brts" to 0xF006, "brtc" to 0xF406, "brie" to 0xF007, "brid" to 0xF407, "brvs" to 0xF003, "brvc" to 0xF403)
    }
}
