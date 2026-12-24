package bench.model

import kotlin.math.*

class ExprException(message: String) : Exception(message)

/** Evaluates value expressions such as R*2 or 1/(2*pi*fc*C). */
class Expr private constructor(private val src: String, private val lookup: (String) -> Double) {
    private var pos = 0

    private fun ws() { while (pos < src.length && src[pos].isWhitespace()) pos++ }
    private fun eat(s: String): Boolean { ws(); return src.startsWith(s, pos).also { if (it) pos += s.length } }
    private fun fail(m: String): Nothing = throw ExprException("$m in \"$src\"")

    private fun all(): Double = ternary().also { ws(); if (pos != src.length) fail("Unexpected '${src[pos]}'") }

    private fun ternary(): Double {
        val c = compare()
        if (!eat("?")) return c
        val a = ternary(); if (!eat(":")) fail("Missing ':'")
        val b = ternary()
        return if (c != 0.0) a else b
    }

    private fun compare(): Double {
        val a = sum()
        fun t(b: Boolean) = if (b) 1.0 else 0.0
        return when {
            eat("<=") -> t(a <= sum()); eat(">=") -> t(a >= sum())
            eat("==") -> t(a == sum()); eat("!=") -> t(a != sum())
            eat("<") -> t(a < sum()); eat(">") -> t(a > sum())
            else -> a
        }
    }

    private fun sum(): Double {
        var v = product()
        while (true) v = if (eat("+")) v + product() else if (eat("-")) v - product() else return v
    }

    private fun product(): Double {
        var v = unary()
        while (true) {
            ws()
            v = if (!src.startsWith("**", pos) && eat("*")) v * unary() else if (eat("/")) v / unary() else return v
        }
    }

    private fun unary(): Double = if (eat("-")) -unary() else if (eat("+")) unary() else power()

    private fun power(): Double {
        val base = atom()
        return if (eat("**") || eat("^")) base.pow(unary()) else base
    }

    private fun atom(): Double {
        if (eat("(")) return ternary().also { if (!eat(")")) fail("Missing ')'") }
        ws()
        if (pos >= src.length) fail("Unexpected end")
        numberAt.matchAt(src, pos)?.let { m ->
            pos = m.range.last + 1
            return Units.parse(m.value)?.value ?: fail("\"${m.value}\" is not a number")
        }
        val name = nameAt.matchAt(src, pos)?.value ?: fail("Unexpected '${src[pos]}'")
        pos += name.length
        if (!eat("(")) return if (name.equals("pi", true)) PI else lookup(name)
        val args = mutableListOf(ternary())
        while (eat(",")) args += ternary()
        if (!eat(")")) fail("Missing ')'")
        return call(name.lowercase(), args)
    }

    private fun call(name: String, a: List<Double>): Double {
        fun x(n: Int = 1) { if (a.size != n) fail("$name() needs $n value${if (n > 1) "s" else ""}") }
        return when (name) {
            "sqrt" -> { x(); sqrt(a[0]) }; "abs" -> { x(); abs(a[0]) }; "exp" -> { x(); exp(a[0]) }
            "ln", "log" -> { x(); ln(a[0]) }; "log10" -> { x(); log10(a[0]) }
            "sin" -> { x(); sin(a[0]) }; "cos" -> { x(); cos(a[0]) }; "tan" -> { x(); tan(a[0]) }
            "atan" -> { x(); atan(a[0]) }; "asin" -> { x(); asin(a[0]) }; "acos" -> { x(); acos(a[0]) }
            "atan2" -> { x(2); atan2(a[0], a[1]) }; "pow", "pwr" -> { x(2); a[0].pow(a[1]) }
            "min" -> a.min(); "max" -> a.max(); "int" -> { x(); truncate(a[0]) }
            "floor" -> { x(); floor(a[0]) }; "ceil" -> { x(); ceil(a[0]) }
            "if" -> { x(3); if (a[0] != 0.0) a[1] else a[2] }
            else -> fail("Unknown function $name()")
        }
    }

    companion object {
        private val numberAt = Regex("""(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?[a-zA-ZµμΩ]*\d*""")
        private val nameAt = Regex("""[A-Za-z_][A-Za-z0-9_.#]*""")

        fun eval(src: String, lookup: (String) -> Double): Double = Expr(src, lookup).all()
    }
}

/** Resolves parameters that may refer to each other, and values typed as "4k7" or "{R*2}". Names ignore case. */
class ParamScope(params: List<Param>, private val overrides: Map<String, Double> = emptyMap()) {
    private val defs = params.associate { it.name.lowercase() to it.value }
    private val done = HashMap<String, Double>()
    private val active = LinkedHashSet<String>()

    fun param(name: String): Double {
        val key = name.lowercase()
        overrides.entries.firstOrNull { it.key.equals(name, true) }?.let { return it.value }
        done[key]?.let { return it }
        val text = defs[key] ?: throw ExprException("Parameter $name is not defined")
        if (!active.add(key)) throw ExprException("Parameters refer to each other in a circle: ${(active + key).joinToString(" → ")}")
        try { return value(text).also { done[key] = it } } finally { active.remove(key) }
    }

    fun value(text: String): Double {
        val t = text.trim()
        if (t.startsWith("{") && t.endsWith("}")) return Expr.eval(t.substring(1, t.length - 1), ::param)
        return Units.parse(t)?.value ?: Expr.eval(t, ::param)
    }
}
