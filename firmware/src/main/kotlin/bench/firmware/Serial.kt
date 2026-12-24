package bench.firmware

/** What came over the serial port, kept as lines, and the numbers in it for the plotter. */
class SerialLog(private val keep: Int = 2000, private val points: Int = 1000) {
    class Line(val time: Double, val text: String)
    val lines = ArrayDeque<Line>(); /** The line that is still being sent. */ var open = ""; private set
    /** Goes up with everything that arrives. */ var count = 0; private set
    /** The plotter's names, in the order in which they appeared, and one row of numbers for every line. */
    val names = ArrayList<String>(); val rows = ArrayDeque<DoubleArray>()
    private var from = 0.0; private val part = java.io.ByteArrayOutputStream()

    fun add(b: ByteArray, time: Double) { if (b.isEmpty()) return; count++
        for (x in b) { if (part.size() == 0) from = time; if (x == '\n'.code.toByte() || part.size() >= 2000) { if (x != '\n'.code.toByte()) part.write(x.toInt()); close() } else part.write(x.toInt()) }; open = text() }
    private fun text() = part.toByteArray().decodeToString().trimEnd('\r')
    private fun close() { val l = Line(from, text()); part.reset(); lines.addLast(l); if (lines.size > keep) lines.removeFirst(); plot(l.text) }
    fun clear() { lines.clear(); rows.clear(); names.clear(); part.reset(); open = ""; count++ }
    fun all() = (lines.map { it.text } + listOf(open).filter { it.isNotEmpty() }).joinToString("\n")

    /** "12 40", "12,40", "temp:21.5, light:300". Words between numbers are left out; a line without numbers draws nothing. */
    private fun plot(t: String) { val found = ArrayList<Pair<String?, Double>>()
        for (w in t.split(',', ';', '\t', ' ').filter { it.isNotEmpty() }) { val i = maxOf(w.lastIndexOf(':'), w.lastIndexOf('=')); val v = w.substring(i + 1).toDoubleOrNull()?.takeIf { it.isFinite() && w.last().let { c -> c.isDigit() || c == '.' } }
            if (v == null) { if (i == w.length - 1 && i > 0) found += w.take(i) to Double.NaN; continue } // "temp: 21" is a name, and then its number
            if (i <= 0 && found.lastOrNull()?.second?.isNaN() == true) found[found.size - 1] = found.last().first to v else found += w.take(maxOf(i, 0)).ifEmpty { null } to v }
        val good = found.filter { !it.second.isNaN() }.take(8); if (good.isEmpty()) return
        val row = ArrayList<Double>(); good.forEachIndexed { i, (n, v) -> val name = n ?: "Value ${i + 1}"; var k = names.indexOf(name); if (k < 0) { if (names.size >= 8) return@forEachIndexed; names += name; k = names.size - 1 }; while (row.size <= k) row += Double.NaN; row[k] = v }
        rows.addLast(row.toDoubleArray()); if (rows.size > points) rows.removeFirst() }
}
