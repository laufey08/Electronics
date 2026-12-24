package bench.firmware

/** Writes the instructions for one routine as text, one a line; [name] gives the short name of an address. */
internal class Emitter(private val chip: Chip, private val r: Routine, private val name: (String) -> String) {
    private var out = ArrayList<String>(); private var z: V? = null; private var labels = 0; private var saved = 0; private var incoming = false; private val id = name(r.label); private var lastPos = -1; private var returns = 0
    private val framed get() = r.frame > 0 || incoming
    private fun p(s: String) { out += s }
    private fun label() = ".x${labels++}_$id"
    private fun at(b: Blk) = ".b${b.id}_$id"

    fun write(): List<String> {
        incoming = r.order.any { b -> b.l.any { it.mem?.slot?.incoming == true } }; body(); var used = scan(); if (incoming) { saved = saves(used).size + 2; out = ArrayList(); body(); used = scan() }
        val code = out; out = ArrayList(); p("$id:"); if (!r.naked) prologue(used); out += code; if (!r.naked && returns > 0) { p(".ret_$id:"); epilogue(used) }; return out
    }
    private fun saves(used: Set<Int>) = if (r.endless) emptyList() else used.filter { it in 2..17 }.sorted()
    private fun lost(used: Set<Int>) = (listOf(18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 30, 31)).filter { r.calls || it in used }
    private fun prologue(used: Set<Int>) {
        if (r.interrupt) { if (r.nested) p("sei"); p("push r1"); p("push r0"); p("in r0, 63"); p("push r0"); p("eor r1, r1"); for (x in lost(used)) p("push r$x") }
        for (x in saves(used)) p("push r$x"); if (!framed) return; if (!r.endless) { p("push r28"); p("push r29") }; val n = r.frame
        if (n in 1..6) { var k = n; while (k >= chip.pcBytes && !chip.long) { p("rcall .+0"); k -= chip.pcBytes }; while (k-- > 0) p("push r1"); p("in r28, 61"); p("in r29, 62"); return }
        p("in r28, 61"); p("in r29, 62"); if (n == 0) return; add(28, -n, 2); p("in r0, 63"); p("cli"); p("out 62, r29"); p("out 63, r0"); p("out 61, r28")
    }
    private fun epilogue(used: Set<Int>) {
        if (r.endless) { p("jmp __exit"); return }
        if (framed) { val n = r.frame; if (n in 1..6) repeat(n) { p("pop r0") } else if (n > 0) { add(28, n, 2); p("in r0, 63"); p("cli"); p("out 62, r29"); p("out 63, r0"); p("out 61, r28") }; p("pop r29"); p("pop r28") }
        for (x in saves(used).asReversed()) p("pop r$x"); if (r.interrupt) { for (x in lost(used).asReversed()) p("pop r$x"); p("pop r0"); p("out 63, r0"); p("pop r0"); p("pop r1"); p("reti") } else p("ret")
    }
    private fun scan(): Set<Int> { val s = HashSet<Int>(); for (l in out) { if (l[0] == '.' || l.endsWith(':')) continue; if ('X' in l) { s += 26; s += 27 }; if ('Z' in l) { s += 30; s += 31 }; var i = l.indexOf(" r"); val two = l.startsWith("movw") || l.startsWith("adiw") || l.startsWith("sbiw"); while (i >= 0) { var j = i + 2; var n = 0; while (j < l.length && l[j].isDigit()) n = n * 10 + (l[j++] - '0'); if (j > i + 2) { s += n; if (two) s += n + 1 }; i = l.indexOf(" r", i + 1) } }; return s }

    private fun body() { z = null; lastPos = -1; returns = 0; for ((k, b) in r.order.withIndex()) { if (k > 0) { p(at(b) + ":"); z = null }; val next = r.order.getOrNull(k + 1); var i = 0; while (i < b.l.size) { val x = b.l[i]; if (x.pos != lastPos) { lastPos = x.pos; p(".pos ${x.pos}") }
            when (x.op) { Op.JUMP -> if (x.to !== next) p("jmp ${at(x.to!!)}"); Op.BRANCH, Op.TEST -> { val j = b.l[i + 1]; val other = j.to!!; if (x.op == Op.BRANCH) { if (x.to === other) { if (other !== next) p("jmp ${at(other)}") } else { val c = compare(x.a as V, x.b!!, x.n, x.cc!!); if (x.to === next) p("${br(c.not)} ${at(other)}") else { p("${br(c)} ${at(x.to!!)}"); if (other !== next) p("jmp ${at(other)}") } } } else { val a = (x.a as V).reg + x.n / 8; val on = x.cc == CC.NE; if (x.to === next) { p("${if (on) "sbrs" else "sbrc"} r$a, ${x.n % 8}"); p("jmp ${at(other)}") } else { p("${if (on) "sbrc" else "sbrs"} r$a, ${x.n % 8}"); p("jmp ${at(x.to!!)}"); if (other !== next) p("jmp ${at(other)}") } }; i++ }
                else -> one(x, next == null && i == b.l.size - 1) }; i++ } } }
    private fun br(c: CC) = when (c) { CC.EQ -> "breq"; CC.NE -> "brne"; CC.LT -> "brlt"; CC.GE -> "brge"; CC.LTU -> "brcs"; CC.GEU -> "brcc" }

    // ---- Pieces ----
    private fun lit(c: C, i: Int): String = if (c.sym == null) c.byte(i).toString() else if (i > 1) "0" else "${if (i == 0) "lo8" else "hi8"}(${if (c.fn) "pm:" else ""}${name(c.sym)}+${c.n})"
    private fun zero(c: C, i: Int) = c.sym == null && c.byte(i) == 0 || i > 1 && c.sym != null
    private fun ldi(d: Int, s: String) { if (d >= 16) p("ldi r$d, $s") else { p("ldi r26, $s"); p("mov r$d, r26") } }
    private fun set(d: Int, c: C, i: Int) { if (zero(c, i)) p("mov r$d, r1") else ldi(d, lit(c, i)) }
    private fun set(d: Int, c: C, n: Int, all: Boolean) { for (i in 0 until n) set(d + i, c, i) }
    /** All at once, as far as the program can tell: nothing is overwritten that is still needed. */
    private fun moves(l: List<Pair<Int, Int>>) {
        val todo = l.filter { it.first != it.second }.toMutableList()
        while (todo.isNotEmpty()) {
            val ok = todo.filter { m -> todo.none { it !== m && it.second == m.first } }
            if (ok.isEmpty()) { val m = todo[0]; p("mov r0, r${m.second}"); val held = m.second; for (i in todo.indices) if (todo[i].second == held) todo[i] = todo[i].first to 0; continue }
            val m = ok[0]; val even = m.first and 1.inv(); val lo = todo.firstOrNull { it.first == even }; val hi = todo.firstOrNull { it.first == even + 1 }
            if (lo != null && hi != null && lo.second % 2 == 0 && hi.second == lo.second + 1 && todo.none { it !== lo && it !== hi && (it.second == even || it.second == even + 1) }) { p("movw r$even, r${lo.second}"); todo -= lo; todo -= hi } else { p("mov r${m.first}, r${m.second}"); todo -= m }
        }
    }
    private fun move(d: Int, s: Int, n: Int) { if (d != s) moves((0 until n).map { d + it to s + it }) }
    private fun add(d: Int, k: Int, n: Int) { add(d, C(k.toLong() and ((1L shl 8 * n) - 1)), n) }
    private fun add(d: Int, c: C, n: Int) {
        if (c.sym != null) { if (d >= 16) { p("subi r$d, lo8(-(${name(c.sym)}+${c.n}))"); p("sbci r${d + 1}, hi8(-(${name(c.sym)}+${c.n}))") } else { p("ldi r26, ${lit(c, 0)}"); p("add r$d, r26"); p("ldi r26, ${lit(c, 1)}"); p("adc r${d + 1}, r26") }; return }
        val m = (1L shl 8 * n) - 1; val k = c.n and m; if (k == 0L) return; val neg = -k and m; if (n == 1 && k == 1L) { p("inc r$d"); return }; if (n == 1 && k == 255L) { p("dec r$d"); return }
        if (n == 2 && d in listOf(24, 26, 28, 30)) { if (k <= 63) { p("adiw r$d, $k"); return }; if (neg <= 63) { p("sbiw r$d, $neg"); return } }
        if (d >= 16) { for (i in 0 until n) p("${if (i == 0) "subi" else "sbci"} r${d + i}, ${neg shr (8 * i) and 255}"); return }
        if (k == 1L && n > 1) { p("sec"); for (i in 0 until n) p("adc r${d + i}, r1"); return }
        for (i in 0 until n) { val b = (k shr (8 * i)).toInt() and 255; val s = if (b == 0) "r1" else { p("ldi r26, $b"); "r26" }; p("${if (i == 0) "add" else "adc"} r${d + i}, $s") }
    }
    private fun load(mem: Mem, n: Int): (Int) -> String {
        if (mem.base != null) { val o = mem.off; if (z !== mem.base) { move(30, mem.base.reg, 2); z = mem.base }; if (o >= 0 && o + n - 1 <= 63) return { "Z+${o + it}" }; add(30, o, 2); z = null; return { "Z+$it" } }
        val s = mem.slot!!; val o = 1 + s.off + mem.off + if (s.incoming) r.frame + saved + chip.pcBytes else 0; if (o >= 0 && o + n - 1 <= 63) return { "Y+${o + it}" }; p("movw r30, r28"); add(30, o, 2); z = null; return { "Z+$it" }
    }
    private fun direct(m: Mem) = m.base == null && m.slot == null
    private fun where(m: Mem, i: Int) = if (m.sym != null) "${name(m.sym)}+${m.off + i}" else "${(m.off + i) and 0xFFFF}"
    private fun io(m: Mem, i: Int) = m.sym == null && m.off + i in 0x20..0x5F

    private fun compare(a: V, b: Opd, n: Int, c: CC): CC {
        val x = a.reg; if (b is V) { for (i in 0 until n) p("${if (i == 0) "cp" else "cpc"} r${x + i}, r${b.reg + i}"); return c }
        b as C; if (b.sym == null && (0 until n).all { b.byte(it) == 0 }) { if (c == CC.LT || c == CC.GE) { p("cp r${x + n - 1}, r1"); return c }; if (n == 2 && x == 24 && (c == CC.EQ || c == CC.NE)) { p("sbiw r24, 0"); return c } }
        for (i in 0 until n) if (zero(b, i)) p("${if (i == 0) "cp" else "cpc"} r${x + i}, r1") else if (i == 0 && x >= 16) p("cpi r$x, ${lit(b, 0)}") else { p("ldi r26, ${lit(b, i)}"); p("${if (i == 0) "cp" else "cpc"} r${x + i}, r26") }; return c
    }

    private fun one(i: I, last: Boolean) {
        val d = i.d?.reg ?: -1; val n = i.d?.size ?: i.n; if (i.d != null && i.d === z) z = null
        when (i.op) {
            Op.MOV -> { val a = i.a; if (a is V) move(d, a.reg, n) else set(d, a as C, n, true) }
            Op.ZEXT -> { val a = i.a as V; move(d, a.reg, a.size); for (k in a.size until n) p("mov r${d + k}, r1") }
            Op.SEXT -> { val a = i.a as V; move(d, a.reg, a.size); p("mov r0, r${d + a.size - 1}"); p("add r0, r0"); p("sbc r${d + a.size}, r${d + a.size}"); if (n - a.size == 1) return; if (a.size == 1) p("mov r${d + 2}, r${d + 1}").also { p("mov r${d + 3}, r${d + 1}") } else p("mov r${d + 3}, r${d + 2}") }
            Op.ADD -> { val b = i.b!!; move(d, (i.a as V).reg, n); if (b is C) add(d, b, n) else for (k in 0 until n) p("${if (k == 0) "add" else "adc"} r${d + k}, r${(b as V).reg + k}") }
            Op.SUB -> { val b = i.b!!; val a = i.a as V; if (b is V && b.reg == d) { p("sub r$d, r${a.reg}"); throw IllegalStateException("sub") }; move(d, a.reg, n); if (b is C) { if (b.sym == null) add(d, C(-b.n and ((1L shl 8 * n) - 1)), n) else { p("ldi r26, ${lit(b, 0)}"); p("sub r$d, r26"); p("ldi r26, ${lit(b, 1)}"); p("sbc r${d + 1}, r26") } } else for (k in 0 until n) p("${if (k == 0) "sub" else "sbc"} r${d + k}, r${(b as V).reg + k}") }
            Op.AND, Op.OR, Op.XOR -> logic(i, d, n)
            Op.NEG -> { move(d, (i.a as V).reg, n); if (n == 1) p("neg r$d") else if (n == 2) { p("neg r${d + 1}"); p("neg r$d"); p("sbc r${d + 1}, r1") } else { for (k in 0 until n) p("com r${d + k}"); for (k in 0 until n) p("adc r${d + k}, r1") } }
            Op.COM -> { move(d, (i.a as V).reg, n); for (k in 0 until n) p("com r${d + k}") }
            Op.MULU8 -> { p("mul r${(i.a as V).reg}, r${(i.b as V).reg}"); p("movw r$d, r0"); p("eor r1, r1") }
            Op.MUL -> { val a = (i.a as V).reg; if (n == 1) { p("mul r$a, r${(i.b as V).reg}"); p("mov r$d, r0"); p("eor r1, r1"); return }; val b = i.b!!; val x: Int; var one = false; if (b is C) { x = 26; p("ldi r26, ${lit(b, 0)}"); if (zero(b, 1)) one = true else p("ldi r27, ${lit(b, 1)}") } else x = (b as V).reg; z = null; p("mul r$a, r$x"); p("movw r30, r0"); if (!one) { p("mul r$a, r${x + 1}"); p("add r31, r0") }; p("mul r${a + 1}, r$x"); p("add r31, r0"); p("eor r1, r1"); p("movw r$d, r30") }
            Op.SHL, Op.SHR, Op.SAR -> shift(i, d, n)
            Op.SET -> { val c = compare(i.a as V, i.b!!, i.n, i.cc!!); val t = if (d >= 16) d else 26; val l = label(); p("ldi r$t, 1"); p("${br(c)} $l"); p("ldi r$t, 0"); p("$l:"); if (t != d) p("mov r$d, r$t") }
            Op.LEA -> { val m = i.mem!!; if (m.slot == null) set(d, C(m.off.toLong(), m.sym), 2, true) else { p("movw r$d, r28"); add(d, 1 + m.slot.off + m.off + if (m.slot.incoming) r.frame + saved + chip.pcBytes else 0, 2) } }
            Op.LD -> { val m = i.mem!!
                if (m.flash) { if (direct(m)) { val c = C(m.off.toLong(), m.sym); p("ldi r30, ${lit(c, 0)}"); p("ldi r31, ${lit(c, 1)}") } else { move(30, m.base!!.reg, 2); add(30, m.off, 2) }; z = null; for (k in 0 until n) p("lpm r${d + k}, Z${if (k < n - 1) "+" else ""}") }
                else if (direct(m)) for (k in 0 until n) p(if (io(m, k)) "in r${d + k}, ${m.off + k - 0x20}" else "lds r${d + k}, ${where(m, k)}") else { val w = load(m, n); for (k in 0 until n) p("ldd r${d + k}, ${w(k)}"); if (m.base === i.d) z = null } }
            Op.ST -> { val m = i.mem!!; val a = i.a!!; val w = if (direct(m)) null else load(m, n); var held = -1; val order = if (m.fixed || m.vol) (n - 1 downTo 0) else (0 until n); for (k in order) { val s = if (a is V) "r${a.reg + k}" else if (zero(a as C, k)) "r1" else { val b = if (a.sym == null) a.byte(k) else -1; if (b < 0 || b != held) p("ldi r26, ${lit(a, k)}"); held = b; "r26" }; p(if (w != null) "std ${w(k)}, $s" else if (io(m, k)) "out ${m.off + k - 0x20}, $s" else "sts ${where(m, k)}, $s") } }
            Op.SBI -> p("sbi ${i.mem!!.off - 0x20}, ${i.n}"); Op.CBI -> p("cbi ${i.mem!!.off - 0x20}, ${i.n}")
            Op.PUSH -> { val a = i.a!!; for (k in i.n - 1 downTo 0) if (a is V) p("push r${a.reg + k}") else if (zero(a as C, k)) p("push r1") else { p("ldi r26, ${lit(a, k)}"); p("push r26") } }
            Op.POP -> { if (i.n <= 5) repeat(i.n) { p("pop r0") } else { z = null; p("in r30, 61"); p("in r31, 62"); add(30, i.n, 2); p("in r0, 63"); p("cli"); p("out 62, r31"); p("out 63, r0"); p("out 61, r30") } }
            Op.CALL -> { val a = i.a as? V; if (a != null) move(30, a.reg, 2); val m = ArrayList<Pair<Int, Int>>(); var room = 26; val at = IntArray(i.args.size); for ((k, x) in i.args.withIndex()) { val s = i.n shr (4 * k) and 15; room -= (s + 1) and 1.inv(); at[k] = room; if (x is V) for (j in 0 until s) m += room + j to x.reg + j }; moves(m); for ((k, x) in i.args.withIndex()) if (x is C) set(at[k], x, i.n shr (4 * k) and 15, true); p(if (a != null) "icall" else "call ${name(i.text)}"); z = null; if (i.d != null) move(d, if (n == 4) 22 else 24, n) }
            Op.ENTRY -> { val m = ArrayList<Pair<Int, Int>>(); var room = 26; for (x in i.args) { x as V; room -= (x.size + 1) and 1.inv(); if (x.reg >= 0) for (j in 0 until x.size) m += x.reg + j to room + j }; moves(m) }
            Op.RET -> { val a = i.a; if (a is V) move(if (i.n == 4) 22 else 24, a.reg, i.n) else if (a is C && i.n > 0) set(if (i.n == 4) 22 else 24, a, i.n, true); if (!r.naked) { returns++; if (!last) p("jmp .ret_$id") } }
            Op.ASM -> { z = null; for (l in i.text.split('\n', ';', '\r')) if (l.isNotBlank()) p("!" + l.trim()) }
            Op.JUMP, Op.BRANCH, Op.TEST -> {}
        }
    }
    private fun logic(i: I, d: Int, n: Int) {
        val b = i.b!!; val o = when (i.op) { Op.AND -> "and"; Op.OR -> "or"; else -> "eor" }; if (b is C && i.op == Op.AND) moves((0 until n).filter { !zero(b, it) }.map { d + it to (i.a as V).reg + it }) else move(d, (i.a as V).reg, n)
        for (k in 0 until n) { if (b is V) { p("$o r${d + k}, r${b.reg + k}"); continue }; b as C; val x = if (b.sym == null) b.byte(k) else -1
            if (i.op == Op.AND) { if (x == 255) continue; if (x == 0) { p("mov r${d + k}, r1"); continue } } else { if (x == 0) continue; if (x == 255 && i.op == Op.XOR) { p("com r${d + k}"); continue } }; if (d + k >= 16 && i.op != Op.XOR) p("${o}i r${d + k}, ${lit(b, k)}") else { p("ldi r26, ${lit(b, k)}"); p("$o r${d + k}, r26") } }
    }
    private fun shift(i: I, d: Int, n: Int) {
        val a = (i.a as V).reg; val b = i.b!!; val left = i.op == Op.SHL; val sar = i.op == Op.SAR
        fun once(lo: Int = 0, hi: Int = n - 1) { if (left) for (k in lo..hi) p(if (k == lo) "add r${d + k}, r${d + k}" else "adc r${d + k}, r${d + k}") else for (k in hi downTo lo) p(if (k == hi) (if (sar) "asr r${d + k}" else "lsr r${d + k}") else "ror r${d + k}") }
        if (b is V) { move(d, a, n); val top = label(); val test = label(); p("mov r26, r${b.reg}"); p("jmp $test"); p("$top:"); once(); p("$test:"); p("dec r26"); p("brpl $top"); return }
        var k = (b as C).n.toInt() and 255; if (k >= 8 * n) { if (sar) k = 8 * n - 1 else { for (j in 0 until n) p("mov r${d + j}, r1"); return } }; val by = k / 8; k %= 8
        // All but one: the sign, or the lowest bit.
        if (sar && by == n - 1 && k == 7) { p("mov r0, r${a + n - 1}"); p("add r0, r0"); for (j in 0 until n) p(if (j == 0) "sbc r$d, r$d" else "mov r${d + j}, r$d"); return }
        if (by > 0) { if (left) { moves((by until n).map { d + it to a + it - by }); for (j in 0 until by) p("mov r${d + j}, r1") } else { moves((0 until n - by).map { d + it to a + it + by }); if (sar) { p("mov r0, r${d + n - by - 1}"); p("add r0, r0"); for (j in n - by until n) p(if (j == n - by) "sbc r${d + j}, r${d + j}" else "mov r${d + j}, r${d + n - by}") } else for (j in n - by until n) p("mov r${d + j}, r1") } } else move(d, a, n)
        if (k == 0) return; val lo = if (left) by else 0; val hi = if (left) n - 1 else n - 1 - by; val w = hi - lo + 1
        if (w == 1 && k >= 4 && !sar && d + lo >= 16) { p("swap r${d + lo}"); p("andi r${d + lo}, ${if (left) 0xF0 else 0x0F}"); repeat(k - 4) { once(lo, hi) }; return }
        fun sh() { if (sar && by > 0 && !left) { for (j in hi downTo lo) p(if (j == hi) "asr r${d + j}" else "ror r${d + j}") } else once(lo, hi) }
        if (w * k <= 9) repeat(k) { sh() } else { val top = label(); p("ldi r26, $k"); p("$top:"); sh(); p("dec r26"); p("brne $top") }
    }
}
