package bench.firmware

enum class K { ID, NUM, CHAR, STR, OP, END }

/** One word of the program. [pos] is the file and line it came from. */
class Tok(val k: K, val s: String, val pos: Int, val first: Boolean = false, val gap: Boolean = false, val hide: Set<String> = emptySet(), val from: String? = null) {
    /** As it stands in the program: HIGH, not the 1 that a macro makes of it. */
    val said get() = from ?: s
    fun at(p: Int, first: Boolean = this.first, from: String? = this.from) = Tok(k, s, p, first, gap, hide, from)
    fun hiding(h: Set<String>) = if (h.isEmpty()) this else Tok(k, s, pos, first, gap, hide + h, from)
    override fun toString() = s
}

/** Something that the person has to change (or, for a warning, should look at). */
data class Problem(val file: String, val line: Int, val text: String, val warning: Boolean = false) { override fun toString() = "$file:$line: ${if (warning) "warning: " else ""}$text" }
class Stop(val pos: Int, message: String) : Exception(message)

class Files { val names = ArrayList<String>(); fun add(n: String): Int { names.indexOf(n).let { if (it >= 0) return it }; names += n; return names.size - 1 } }
internal fun posOf(file: Int, line: Int) = (file shl 20) or line
internal fun lineOf(pos: Int) = pos and 0xFFFFF
internal fun fileOf(pos: Int) = pos ushr 20

internal object Lexer {
    private val ops3 = arrayOf("<<=", ">>=", "...", "->*"); private val ops2 = arrayOf("##", "::", "->", "++", "--", "<<", ">>", "<=", ">=", "==", "!=", "&&", "||", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", ".*")
    fun lex(file: Int, text: String): List<Tok> {
        val out = ArrayList<Tok>(text.length / 4 + 4); var i = 0; var line = 1; val n = text.length; var first = true; var gap = false
        fun add(k: K, s: String, at: Int) { out += Tok(k, s, posOf(file, at), first, gap); first = false; gap = false }
        while (i < n) {
            val c = text[i]
            if (c == '\n') { line++; i++; first = true; gap = true; continue }
            if (c == '\\' && i + 1 < n && (text[i + 1] == '\n' || text[i + 1] == '\r')) { i += if (text[i + 1] == '\r') 3 else 2; line++; gap = true; continue }
            if (c.isWhitespace() || c == '\uFEFF' || c == '\u200B') { i++; gap = true; continue }
            if (c == '/' && i + 1 < n && text[i + 1] == '/') { while (i < n && text[i] != '\n') { if (text[i] == '\\' && i + 1 < n && text[i + 1] == '\n') { line++; i++ }; i++ }; continue }
            if (c == '/' && i + 1 < n && text[i + 1] == '*') { val from = line; i += 2; while (true) { if (i + 1 >= n) throw Stop(posOf(file, from), "This comment is never closed: */ is missing"); if (text[i] == '*' && text[i + 1] == '/') break; if (text[i] == '\n') line++; i++ }; i += 2; gap = true; continue }
            if (c.isLetter() || c == '_' || c == '$') {
                val s = i; while (i < n && (text[i].isLetterOrDigit() || text[i] == '_' || text[i] == '$')) i++; val w = text.substring(s, i)
                if (w == "R" && i < n && text[i] == '"') { val p = text.indexOf('(', i); val end = ")" + text.substring(i + 1, p) + "\""; val e = text.indexOf(end, p); if (p < 0 || e < 0) throw Stop(posOf(file, line), "This raw text is never closed"); val body = text.substring(p + 1, e); add(K.STR, body, line); line += body.count { it == '\n' }; i = e + end.length; continue }
                if ((w == "L" || w == "u8" || w == "u" || w == "U") && i < n && (text[i] == '"' || text[i] == '\'')) continue
                add(K.ID, w, line); continue
            }
            if (c.isDigit() || (c == '.' && i + 1 < n && text[i + 1].isDigit())) {
                val s = i; val hex = text.startsWith("0x", i, true); while (i < n && (text[i].isLetterOrDigit() || text[i] == '.' || (text[i] == '\'' && i + 1 < n && text[i + 1].isLetterOrDigit()) || ((text[i] == '+' || text[i] == '-') && !hex && text[i - 1] in "eE"))) i++
                add(K.NUM, text.substring(s, i).replace("'", ""), line); continue
            }
            if (c == '"' || c == '\'') {
                val sb = StringBuilder(); val at = line; i++
                while (true) {
                    if (i >= n || text[i] == '\n') throw Stop(posOf(file, at), if (c == '"') "This text is not closed: a \" is missing" else "This character is not closed: a ' is missing")
                    val d = text[i++]; if (d == c) break; if (d != '\\') { if (d.code < 128) sb.append(d) else { val e = if (d.isHighSurrogate() && i < n) i + 1 else i; for (b in text.substring(i - 1, e).encodeToByteArray()) sb.append((b.toInt() and 255).toChar()); i = e }; continue }
                    if (i >= n) continue; val e = text[i++]
                    when (e) { 'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r'); 'a' -> sb.append('\u0007'); 'b' -> sb.append('\b'); 'f' -> sb.append('\u000C'); 'v' -> sb.append('\u000B'); 'e' -> sb.append('\u001B'); '\n' -> line++
                        'x' -> { var v = 0; while (i < n && text[i].digitToIntOrNull(16) != null) v = v * 16 + text[i++].digitToInt(16); sb.append((v and 255).toChar()) }
                        in '0'..'7' -> { var v = e - '0'; var k = 0; while (k < 2 && i < n && text[i] in '0'..'7') { v = v * 8 + (text[i++] - '0'); k++ }; sb.append((v and 255).toChar()) }
                        else -> sb.append(e) }
                }
                add(if (c == '"') K.STR else K.CHAR, sb.toString(), at); continue
            }
            val o = ops3.firstOrNull { text.startsWith(it, i) } ?: ops2.firstOrNull { text.startsWith(it, i) } ?: c.toString()
            if (o.length == 1 && o[0] !in "+-*/%=<>!&|^~?:;,.(){}[]#@\\") throw Stop(posOf(file, line), if (c in "“”„‘’") "These are typographic quotes ($c). Type the straight ones: \" for a text, ' for one character" else "The character “$c” cannot be used here")
            add(K.OP, o, line); i += o.length
        }
        return out
    }
}
