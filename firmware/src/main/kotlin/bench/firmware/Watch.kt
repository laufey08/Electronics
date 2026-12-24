package bench.firmware

/** Reads the memory of a running chip the way the program means it. */
object Watch {
    private val sizes = mapOf("bool" to 1, "char" to 1, "signed char" to 1, "unsigned char" to 1, "int" to 2, "unsigned int" to 2, "unsigned" to 2, "short" to 2, "unsigned short" to 2, "long" to 4, "unsigned long" to 4, "float" to 4, "double" to 4, "long long" to 8, "unsigned long long" to 8)
    /** The value of a variable of this [type] and [size] at [at], or null when it is something that has no short form, such as an object. */
    fun value(type: String, size: Int, at: Int, data: (Int) -> Int): String? {
        val t = type.replace("volatile ", "").replace("const ", "").trim(); val i = t.indexOf('[')
        if (i > 0) { val e = t.take(i).trim(); val rest = t.substring(t.indexOf(']') + 1); val n = t.substring(i + 1, t.indexOf(']')).trim().toIntOrNull()?.takeIf { it > 0 } ?: return null; val one = size / n
            if (rest.isEmpty() && e == "char") { val s = StringBuilder(); for (k in 0 until n) { val c = data(at + k); if (c == 0) break; s.append(if (c in 32..126) c.toChar() else '·') }; return "\"$s\"" }
            val l = (0 until minOf(n, 16)).map { value(e + rest, one, at + it * one, data) ?: return null }; return l.joinToString(", ", "{ ", if (n > 16) ", … }" else " }") }
        fun raw(n: Int): Long { var v = 0L; for (k in n - 1 downTo 0) v = v shl 8 or data(at + k).toLong(); return v }
        if (t.endsWith("*")) return "0x%04X".format(raw(2)); val n = sizes[t] ?: return null; val v = raw(n)
        return when (t) { "bool" -> if (v == 0L) "false" else "true"; "float", "double" -> Float.fromBits(v.toInt()).toString(); "char" -> v.toByte().toString() + if (v in 32..126) " '${v.toInt().toChar()}'" else ""; "unsigned long long" -> v.toULong().toString()
            else -> if (t.startsWith("unsigned")) v.toString() else ((v shl (64 - 8 * n)) shr (64 - 8 * n)).toString() } }
    /** 10110001, for registers. */
    fun bits(v: Int, n: Int = 8) = v.toString(2).padStart(n, '0')
}
