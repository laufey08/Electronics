package bench.firmware

enum class Ink { WORD, TYPE, CALL, NUMBER, TEXT, COMMENT, HASH }
/** A piece of program text that gets a colour of its own. */
class Span(val from: Int, val to: Int, val ink: Ink)

/** What an editor does for whoever types a program: colours, indentation, finding. Works on unfinished text as well. */
object Typing {
    private val words = "if else for while do switch case default break continue return goto new delete this operator class struct union enum public private protected virtual template typename typedef using namespace true false nullptr sizeof static const volatile extern inline constexpr PROGMEM HIGH LOW INPUT OUTPUT INPUT_PULLUP LED_BUILTIN CHANGE RISING FALLING LSBFIRST MSBFIRST DEC HEX BIN OCT".split(' ').toSet()
    private val types = "void bool boolean char byte int unsigned signed long short float double word String auto size_t int8_t uint8_t int16_t uint16_t int32_t uint32_t int64_t uint64_t Servo LiquidCrystal SoftwareSerial Stepper Serial Serial1 Serial2 Serial3 Wire SPI EEPROM".split(' ').toSet()

    fun spans(t: String): List<Span> { val out = ArrayList<Span>(); var i = 0; val n = t.length; var fresh = true
        while (i < n) { val c = t[i]; val s = i
            when {
                c == '\n' -> { fresh = true; i++; continue }
                c.isWhitespace() -> { i++; continue }
                t.startsWith("//", i) -> { while (i < n && t[i] != '\n') i++; out += Span(s, i, Ink.COMMENT) }
                t.startsWith("/*", i) -> { i = t.indexOf("*/", i + 2).let { if (it < 0) n else it + 2 }; out += Span(s, i, Ink.COMMENT) }
                c == '#' && fresh -> { while (i < n && t[i] != '\n' && !t.startsWith("//", i) && !t.startsWith("/*", i)) i++; out += Span(s, i, Ink.HASH) }
                c == '"' || c == '\'' -> { i++; while (i < n && t[i] != c && t[i] != '\n') i += if (t[i] == '\\' && i + 1 < n && t[i + 1] != '\n') 2 else 1; if (i < n && t[i] == c) i++; out += Span(s, i, Ink.TEXT) }
                c.isDigit() -> { while (i < n && (t[i].isLetterOrDigit() || t[i] == '.')) i++; out += Span(s, i, Ink.NUMBER) }
                c.isLetter() || c == '_' -> { while (i < n && (t[i].isLetterOrDigit() || t[i] == '_')) i++; val w = t.substring(s, i); var k = i; while (k < n && t[k] == ' ') k++
                    val ink = if (w in words) Ink.WORD else if (w in types) Ink.TYPE else if (k < n && t[k] == '(') Ink.CALL else null; if (ink != null) out += Span(s, i, ink) }
                else -> i++
            }
            fresh = false }
        return out }

    /** After Enter the new line starts where it should; a } goes back one step. Gives null when nothing is to be changed: [old] became [new] with the cursor at [at]. */
    fun help(old: String, new: String, at: Int): Pair<String, Int>? { if (new.length != old.length + 1 || at < 1 || at > new.length || !new.startsWith(old.take(at - 1)) || new.substring(at) != old.substring(at - 1)) return null
        val line = new.lastIndexOf('\n', at - 2) + 1
        when (new[at - 1]) {
            '\n' -> { val was = new.substring(line, at - 1); val pad = was.takeWhile { it == ' ' || it == '\t' }; val open = was.substringBefore("//").trimEnd().endsWith("{"); if (pad.isEmpty() && !open) return null; val ins = pad + if (open) "  " else ""
                // Between { and } the closing one gets a line of its own.
                return if (open && new.startsWith("}", at)) new.take(at) + ins + "\n" + pad + new.substring(at) to at + ins.length else new.take(at) + ins + new.substring(at) to at + ins.length }
            '}' -> { val pad = new.substring(line, at - 1); if (pad.isEmpty() || pad.any { it != ' ' && it != '\t' }) return null
                var depth = 1; var k = line - 1; while (k >= 0) { if (new[k] == '}') depth++ else if (new[k] == '{' && --depth == 0) break; k-- }; if (k < 0) return null
                val from = new.lastIndexOf('\n', k - 1) + 1; val want = new.substring(from).takeWhile { it == ' ' || it == '\t' }; if (want == pad) return null; return new.take(line) + want + new.substring(at - 1) to line + want.length + 1 }
        }
        return null }

    /** Puts // in front of every line from [a] to [b], or takes it away when all have it. */
    fun comment(t: String, a: Int, b: Int): Triple<String, Int, Int> { val from = t.lastIndexOf('\n', a - 1) + 1; val to = t.indexOf('\n', maxOf(a, b - 1)).let { if (it < 0) t.length else it }
        val lines = t.substring(from, to).split('\n'); val off = lines.filter { it.isNotBlank() }.let { l -> l.isNotEmpty() && l.all { it.trimStart().startsWith("//") } }
        val new = lines.joinToString("\n") { l -> if (l.isBlank()) l else if (off) { val k = l.indexOf("//"); l.take(k) + l.substring(k + 2).removePrefix(" ") } else "// $l" }; return Triple(t.take(from) + new + t.substring(to), from, from + new.length) }

    /** Where [what] stands, capitals or not. */
    fun find(t: String, what: String): List<Int> { if (what.isEmpty()) return emptyList(); val r = ArrayList<Int>(); var i = t.indexOf(what, 0, true); while (i >= 0) { r += i; i = t.indexOf(what, i + what.length, true) }; return r }
    fun line(t: String, at: Int): Int { var n = 1; for (i in 0 until minOf(at, t.length)) if (t[i] == '\n') n++; return n }
    /** Where line [n] begins, counted from 1. */
    fun start(t: String, n: Int): Int { var i = 0; repeat(n - 1) { i = t.indexOf('\n', i) + 1; if (i == 0) return t.length }; return i }
}
