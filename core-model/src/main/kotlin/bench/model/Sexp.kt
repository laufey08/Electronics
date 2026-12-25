package bench.model

/** Text in brackets within brackets, as KiCad writes its files. A word has [text], a bracket has [items] and its first word is its [name]. */
class Sexp private constructor(val text: String?, val items: List<Sexp>) {
    val name: String? get() = items.firstOrNull()?.text
    /** The first bracket inside with this name. */ operator fun get(k: String): Sexp? = items.firstOrNull { it.name == k }
    fun all(k: String): List<Sexp> = items.filter { it.name == k }
    /** The word at a place; 0 is the name. */ fun word(i: Int): String? = items.getOrNull(i)?.text
    fun num(i: Int): Double? = word(i)?.toDoubleOrNull()?.takeIf { it.isFinite() }
    /** Whether a bare word stands in it, or "(k yes)". */ fun flag(k: String) = items.any { it.text == k } || get(k)?.let { it.word(1) != "no" } == true
    companion object {
        /** Reads the first bracket. A broken file gives an [IllegalArgumentException] in words. */
        fun read(s: String): Sexp { require(s.length <= 60_000_000) { "The file is too large" }; val open = ArrayList<ArrayList<Sexp>>(); var i = 0
            while (i < s.length) { val c = s[i]; when {
                c == '(' -> { require(open.size < 200) { "The file is nested too deeply" }; open += ArrayList<Sexp>(); i++ }
                c == ')' -> { require(open.isNotEmpty()) { "The file has a bracket too many" }; val e = Sexp(null, open.removeAt(open.size - 1)); if (open.isEmpty()) return e; open.last() += e; i++ }
                c <= ' ' -> i++
                c == '"' -> { val b = StringBuilder(); i++; while (i < s.length && s[i] != '"') { if (s[i] == '\\' && i + 1 < s.length) { i++; b.append(when (s[i]) { 'n' -> '\n'; 't' -> '\t'; 'r' -> ' '; else -> s[i] }) } else b.append(s[i]); i++ }; require(i < s.length) { "The file ends in the middle of a word" }; i++; if (open.isNotEmpty()) open.last() += Sexp(b.toString(), emptyList()) }
                else -> { val from = i; while (i < s.length && s[i] > ' ' && s[i] != '(' && s[i] != ')' && s[i] != '"') i++; if (open.isNotEmpty()) open.last() += Sexp(s.substring(from, i), emptyList()) } } }
            throw IllegalArgumentException(if (open.isEmpty()) "The file is empty" else "The file ends too early") }
        fun quote(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""
    }
}
