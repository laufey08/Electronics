package bench.firmware

internal class Macro(val params: List<String>?, val body: List<Tok>, val varargs: Boolean = false)

/** Includes, macros and conditions. [open] finds a file by its name; the chip's registers are macros that are made when asked for. */
internal class Preprocessor(private val chip: Chip, private val files: Files, private val defines: Map<String, String>, private val problems: MutableList<Problem>, private val open: (String, String) -> Pair<String, String>?) {
    private val macros = HashMap<String, Macro>(); private val gone = HashSet<String>(); private val once = HashSet<String>(); private val builtin = files.add("(built in)"); private var depth = 0
    val included = LinkedHashSet<String>()
    init { for ((k, v) in defines) macros[k] = Macro(null, Lexer.lex(builtin, v)) }

    fun run(name: String, text: String): List<Tok> { val out = ArrayList<Tok>(); file(name, text, out); return out }

    private fun macro(n: String): Macro? = macros[n] ?: if (n in gone) null else chipMacro(n)?.also { macros[n] = it }
    private fun chipMacro(n: String): Macro? {
        val t = chip.regs[n]?.let { (a, w) -> "(*(volatile uint${w * 8}_t*)$a)" } ?: chip.bits[n]?.toString() ?: (if (n.endsWith("_vect")) chip.vectors[n.removeSuffix("_vect")]?.let { "__vector_$it" } else null)
            ?: (if (n.length in 2..9 && n[0] == 'B' && n.drop(1).all { it == '0' || it == '1' }) n.drop(1).toInt(2).toString() else null) ?: return null
        return Macro(null, Lexer.lex(builtin, t))
    }

    private fun file(name: String, text: String, out: MutableList<Tok>) {
        if (++depth > 40) throw Stop(posOf(files.add(name), 1), "The includes go round in a circle"); included += name
        val f = files.add(name); val t = Lexer.lex(f, text); var i = 0; val live = ArrayDeque<IntArray>() // for each #if: is this branch in use, has one been used, are we inside a used region
        fun on() = live.all { it[0] == 1 }
        while (i < t.size) {
            if (t[i].first && t[i].s == "#" && t[i].k == K.OP) {
                var e = i + 1; while (e < t.size && !t[e].first) e++; val l = t.subList(i + 1, e); val pos = t[i].pos; i = e; if (l.isEmpty()) continue; val rest = l.drop(1); fun name1() = rest.firstOrNull()?.takeIf { it.k == K.ID }?.s ?: throw Stop(pos, "#${l[0].s} needs a name")
                when (l[0].s) {
                    "if" -> live += if (on()) condition(rest, pos).let { intArrayOf(if (it) 1 else 0, if (it) 1 else 0, 1) } else intArrayOf(0, 1, 0)
                    "ifdef", "ifndef" -> live += if (on()) ((macro(name1()) != null) == (l[0].s == "ifdef")).let { intArrayOf(if (it) 1 else 0, if (it) 1 else 0, 1) } else intArrayOf(0, 1, 0)
                    "elif" -> { val c = live.lastOrNull() ?: throw Stop(pos, "#elif without #if"); if (c[1] == 1) c[0] = 0 else { c[0] = 1; val v = condition(rest, pos); c[0] = if (v) 1 else 0; c[1] = c[0] } }
                    "else" -> { val c = live.lastOrNull() ?: throw Stop(pos, "#else without #if"); c[0] = 1 - c[1]; c[1] = 1 }
                    "endif" -> live.removeLastOrNull() ?: throw Stop(pos, "#endif without #if")
                    else -> if (on()) directive(l, rest, pos, name, out, ::name1)
                }
                continue
            }
            val s = i; while (i < t.size && !(t[i].first && t[i].s == "#" && t[i].k == K.OP)) i++
            if (on()) expand(t.subList(s, i), out)
        }
        if (live.isNotEmpty()) throw Stop(posOf(f, t.lastOrNull()?.let { lineOf(it.pos) } ?: 1), "An #if is never closed: #endif is missing"); depth--
    }

    private fun directive(l: List<Tok>, rest: List<Tok>, pos: Int, from: String, out: MutableList<Tok>, name: () -> String) {
        when (l[0].s) {
            "include" -> {
                val r = if (rest.firstOrNull()?.k == K.ID) ArrayList<Tok>().also { expand(rest, it) } else rest
                val n = if (r.firstOrNull()?.k == K.STR) r[0].s else if (r.firstOrNull()?.s == "<") r.drop(1).takeWhile { it.s != ">" }.joinToString("") { it.s } else throw Stop(pos, "Write #include <Name.h> or #include \"name.h\"")
                val (path, text) = open(n, from) ?: throw Stop(pos, "There is no file or library called $n. ${Suggest.include(n)}")
                if (path !in once) file(path, text, out)
            }
            "define" -> {
                val n = name(); if (n == "defined") throw Stop(pos, "“defined” cannot be a macro"); var i = 1; var params: ArrayList<String>? = null; var va = false
                if (i < rest.size && rest[i].s == "(" && !rest[i].gap) { params = ArrayList(); i++; while (true) { val p = rest.getOrNull(i++) ?: throw Stop(pos, "The list of this macro is not closed: ) is missing"); if (p.s == ")") break; if (p.s == ",") continue; if (p.s == "...") { va = true; if (rest.getOrNull(i - 2)?.k != K.ID) params += "__VA_ARGS__" } else params += p.s } }
                macros[n] = Macro(params, rest.drop(i), va); gone -= n
                if (params == null && rest.size > 2 && rest.last().let { it.k == K.OP && it.s == ";" } && !from.startsWith("<")) problems += Problem(files.names[fileOf(pos)], lineOf(pos), "The ; at the end belongs to $n too and is put wherever $n is written. Remove it", true)
            }
            "undef" -> { macros -= name(); gone += name() }
            "error" -> throw Stop(pos, rest.joinToString(" ") { it.s }.ifEmpty { "#error" })
            "warning" -> problems += Problem(files.names[fileOf(pos)], lineOf(pos), rest.joinToString(" ") { it.s }, true)
            "pragma" -> if (rest.firstOrNull()?.s == "once") once += from
            "line" -> {}
            else -> throw Stop(pos, "#${l[0].s} is not known")
        }
    }

    // ---- Macros ----
    private fun expand(input: List<Tok>, out: MutableList<Tok>) {
        val q = ArrayDeque<Tok>(input.size + 16); q.addAll(input)
        while (q.isNotEmpty()) {
            val t = q.removeFirst(); if (t.k != K.ID || t.s in t.hide) { out += t; continue }
            if (t.s == "__LINE__") { out += Tok(K.NUM, lineOf(t.pos).toString(), t.pos); continue }; if (t.s == "__FILE__") { out += Tok(K.STR, files.names[fileOf(t.pos)], t.pos); continue }
            val m = macro(t.s); if (m == null) { out += t; continue }
            if (m.params == null) { val h = t.hide + t.s; val l = substitute(m, emptyList(), t); val whole = l.size == 1; for (b in l.asReversed()) q.addFirst(b.at(t.pos, false, if (whole) t.said else b.from).hiding(h)); continue }
            if (q.firstOrNull()?.s != "(" || q.first().k != K.OP) { out += t; continue }
            q.removeFirst(); val args = ArrayList<List<Tok>>(); var cur = ArrayList<Tok>(); var d = 0
            while (true) { val a = q.removeFirstOrNull() ?: throw Stop(t.pos, "The brackets after ${t.s} are not closed"); if (a.k == K.OP) { if (a.s == "(") d++ else if (a.s == ")") { if (d-- == 0) break } else if (a.s == "," && d == 0 && !(m.varargs && args.size == m.params.size - 1)) { args += cur; cur = ArrayList(); continue } }; cur += a }
            if (cur.isNotEmpty() || args.isNotEmpty() || m.params.isNotEmpty()) args += cur
            if (m.varargs && args.size == m.params.size - 1) args += emptyList<Tok>()
            if (args.size != m.params.size) throw Stop(t.pos, "${t.s} takes ${m.params.size} value${if (m.params.size == 1) "" else "s"}, but ${args.size} ${if (args.size == 1) "is" else "are"} given")
            val h = t.hide + t.s; for (b in substitute(m, args, t).asReversed()) q.addFirst(b.at(t.pos, false).hiding(h))
        }
    }
    private fun substitute(m: Macro, args: List<List<Tok>>, at: Tok): List<Tok> {
        val out = ArrayList<Tok>(); val b = m.body; var i = 0; val full = arrayOfNulls<List<Tok>>(args.size); fun arg(t: Tok) = if (t.k == K.ID && m.params != null) m.params.indexOf(t.s) else -1
        while (i < b.size) {
            val t = b[i]
            if (t.s == "#" && t.k == K.OP && m.params != null && i + 1 < b.size && arg(b[i + 1]) >= 0) { out += Tok(K.STR, args[arg(b[i + 1])].mapIndexed { k, x -> (if (k > 0 && x.gap) " " else "") + if (x.k == K.STR) "\"${x.s}\"" else if (x.k == K.CHAR) "'${x.s}'" else x.s }.joinToString(""), at.pos); i += 2; continue }
            if (i + 1 < b.size && b[i + 1].s == "##" && b[i + 1].k == K.OP) {
                var left = arg(t).let { if (it >= 0) args[it] else listOf(t) }; i++
                while (i < b.size && b[i].s == "##" && b[i].k == K.OP) { val r = b.getOrNull(i + 1) ?: throw Stop(at.pos, "## needs something on both sides"); val right = arg(r).let { if (it >= 0) args[it] else listOf(r) }; i += 2
                    left = if (left.isEmpty()) right else if (right.isEmpty()) (if (left.last().s == ",") left.dropLast(1) else left) else if (left.last().s == ",") left + right else left.dropLast(1) + Lexer.lex(builtin, left.last().s + right[0].s) + right.drop(1) }
                out += left; continue
            }
            val a = arg(t); if (a >= 0) out += full[a] ?: ArrayList<Tok>().also { expand(args[a], it); full[a] = it } else out += t; i++
        }
        return out
    }

    // ---- Conditions ----
    private fun condition(l: List<Tok>, pos: Int): Boolean {
        val pre = ArrayList<Tok>(); var i = 0
        while (i < l.size) { if (l[i].s == "defined" && l[i].k == K.ID) { val b = l.getOrNull(i + 1)?.s == "("; val n = l.getOrNull(if (b) i + 2 else i + 1)?.s ?: throw Stop(pos, "“defined” needs a name"); pre += Tok(K.NUM, if (macro(n) != null) "1" else "0", pos); i += if (b) 4 else 2 } else pre += l[i++] }
        val t = ArrayList<Tok>(); expand(pre, t); if (t.isEmpty()) throw Stop(pos, "This condition is empty"); var p = 0
        fun peek() = t.getOrNull(p)?.s
            fun bad(): Nothing = throw Stop(pos, "This condition cannot be worked out")
        lateinit var expr: () -> Long
        fun unary(): Long { val k = t.getOrNull(p++) ?: bad(); return when { k.k == K.NUM -> Numbers.integer(k.s) ?: bad(); k.k == K.CHAR -> k.s[0].code.toLong(); k.k == K.ID -> if (k.s == "true") 1 else { if (peek() == "(") bad(); 0 }; k.s == "!" -> if (unary() == 0L) 1 else 0; k.s == "-" -> -unary(); k.s == "+" -> unary(); k.s == "~" -> unary().inv(); k.s == "(" -> expr().also { if (t.getOrNull(p++)?.s != ")") bad() }; else -> bad() } }
        fun binary(level: Int): Long {
            if (level == levels.size) return unary(); var a = binary(level + 1)
            while (peek() != null && t[p].k == K.OP && peek() in levels[level]) { val o = t[p++].s; val b = binary(level + 1); fun y(c: Boolean) = if (c) 1L else 0L
                a = when (o) { "||" -> y(a != 0L || b != 0L); "&&" -> y(a != 0L && b != 0L); "|" -> a or b; "^" -> a xor b; "&" -> a and b; "==" -> y(a == b); "!=" -> y(a != b); "<" -> y(a < b); ">" -> y(a > b); "<=" -> y(a <= b); ">=" -> y(a >= b); "<<" -> a shl b.toInt(); ">>" -> a shr b.toInt(); "+" -> a + b; "-" -> a - b; "*" -> a * b; "/" -> if (b == 0L) bad() else a / b; else -> if (b == 0L) bad() else a % b } }
            return a
        }
        expr = { val c = binary(0); if (peek() == "?") { p++; val a = expr(); if (t.getOrNull(p++)?.s != ":") bad(); val b = expr(); if (c != 0L) a else b } else c }
        val v = expr(); if (p < t.size) bad(); return v != 0L
    }
    private companion object { val levels = listOf(setOf("||"), setOf("&&"), setOf("|"), setOf("^"), setOf("&"), setOf("==", "!="), setOf("<", ">", "<=", ">="), setOf("<<", ">>"), setOf("+", "-"), setOf("*", "/", "%")) }
}

internal object Numbers {
    /** The value of 12, 0x1F, 0b101, 017, 5UL; null if it is not a whole number. */
    fun integer(s: String): Long? {
        val t = s.lowercase().trimEnd('u', 'l'); return when { t.startsWith("0x") -> t.drop(2).toULongOrNull(16)?.toLong(); t.startsWith("0b") -> t.drop(2).toULongOrNull(2)?.toLong(); t.length > 1 && t[0] == '0' && t.all { it.isDigit() } -> t.toULongOrNull(8)?.toLong(); else -> t.toULongOrNull()?.toLong() }
    }
}

internal object Suggest {
    fun include(n: String): String { val have = Library.headers; val close = have.firstOrNull { it.equals(n, true) } ?: have.firstOrNull { it.substringBefore('.').equals(n.substringBefore('.'), true) }; return if (close != null) "Did you mean $close?" else "BENCH has ${have.filter { !it.contains('/') && it[0].isUpperCase() }.sorted().joinToString(", ")}. Another library's files can be added as tabs of the program." }
    fun near(n: String, among: Collection<String>): String? = among.firstOrNull { it != n && it.equals(n, true) } ?: among.filter { it != n && kotlin.math.abs(it.length - n.length) < 3 }.map { it to distance(n.lowercase(), it.lowercase()) }.filter { it.second <= if (n.length < 4) 1 else 2 }.minByOrNull { it.second }?.first
    private fun distance(a: String, b: String): Int { var p = IntArray(b.length + 1) { it }; for (i in 1..a.length) { val c = IntArray(b.length + 1); c[0] = i; for (j in 1..b.length) c[j] = minOf(p[j] + 1, c[j - 1] + 1, p[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1); p = c }; return p[b.length] }
}
