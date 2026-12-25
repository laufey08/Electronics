package bench.library

/**
 * Compiles short logic descriptions into an ngspice subcircuit of real event-driven gates.
 *
 *   1Y = !(1A & 1B)            gates: ! & ^ | and brackets, 0 and 1
 *   Q  = DFF(d, clk, set, rst)     also DLATCH(d, en, set, rst) and JKFF(j, k, clk, set, rst); all inputs active high
 *   Y  = TRI(value, enable)        disconnected when enable is 0
 *   Y  = OC(value)                 open collector: pulls low or lets go
 *   A ~ B : enable, ohms           analog switch
 *   RAM out | in | address | write | select
 *
 * An output pin's name means the value the chip drives. Add _pin (A1_pin) to read the real voltage on it, for pins that work both ways.
 *
 * {0-3} or {A,B,C} repeats a line; all groups in one line count together. A name that is not a pin is an internal signal.
 */
object LogicCompiler {
    /** Input thresholds are fractions of the supply when [ratio], else volts. Output is a resistance to each rail. */
    class Family(val ratio: Boolean, val low: Double, val high: Double, val rHigh: Double, val rLow: Double, val drop: Double, val tpd: Double, val pull: Double, val schmitt: Pair<Double, Double>)

    // Typical figures at a 5 V supply. HC/HCT: Rout ≈ 0.16 V / 4 mA. LS: Vol ≈ 0.35 V / 8 mA, Voh ≈ Vcc − 1.4 V. CD4000: Iol ≈ 1 mA at 0.4 V.
    val families = mapOf(
        "HC" to Family(true, 0.3, 0.7, 40.0, 40.0, 0.0, 9e-9, 0.0, 0.36 to 0.54),
        "HCT" to Family(false, 0.8, 2.0, 40.0, 40.0, 0.0, 10e-9, 0.0, 0.8 to 1.6),
        "LS" to Family(false, 0.8, 2.0, 110.0, 40.0, 1.4, 10e-9, 20e3, 0.8 to 1.6),
        "CD" to Family(true, 0.3, 0.7, 400.0, 400.0, 0.0, 125e-9, 0.0, 0.4 to 0.58),
    )

    class Result(val call: String, val text: String)

    private sealed interface E
    private data class Sig(val name: String) : E
    private data class Const(val one: Boolean) : E
    private data class Not(val a: E) : E
    private data class Op(val gate: String, val args: List<E>) : E

    private class Parser(val s: String) {
        val t = Regex("""[A-Za-z0-9_]+|[!&|^(),]""").findAll(s).map { it.value }.toList().also { l ->
            check(l.joinToString("") == s.filterNot { it.isWhitespace() }) { "cannot read \"$s\"" } }
        var i = 0
        fun eat(x: String) = (t.getOrNull(i) == x).also { if (it) i++ }
        fun chain(sym: String, gate: String, next: () -> E): E { val l = mutableListOf(next()); while (eat(sym)) l += next(); return if (l.size == 1) l[0] else Op(gate, l) }
        fun or(): E = chain("|", "or") { chain("^", "xor") { chain("&", "and") { un() } } }
        fun un(): E = when {
            eat("!") -> un().let { if (it is Not) it.a else Not(it) }
            eat("(") -> or().also { check(eat(")")) { "missing ) in \"$s\"" } }
            else -> { val n = t.getOrNull(i++) ?: error("\"$s\" ends too soon"); check(n[0].isLetterOrDigit()) { "unexpected $n in \"$s\"" }
                if (n == "0" || n == "1") Const(n == "1") else Sig(n) }
        }
        fun list(): List<E> { val l = mutableListOf(or()); while (eat(",")) l += or(); check(i == t.size) { "unexpected ${t[i]} in \"$s\"" }; return l }
    }

    fun expand(line: String): List<String> {
        val groups = Regex("""\{([^}]*)\}""").findAll(line).toList()
        if (groups.isEmpty()) return listOf(line)
        val lists = groups.map { g ->
            Regex("""^(\d+)-(\d+)$""").matchEntire(g.groupValues[1])?.let { m -> val a = m.groupValues[1].toInt(); val b = m.groupValues[2].toInt(); (if (a <= b) (a..b) else (a downTo b)).map { it.toString() } }
                ?: g.groupValues[1].split(",")
        }
        check(lists.all { it.size == lists[0].size }) { "groups differ in length in \"$line\"" }
        return lists[0].indices.map { k -> var n = 0; Regex("""\{[^}]*\}""").replace(line) { lists[n++][k] } }
    }

    fun compile(name: String, source: List<String>, familyId: String, terminals: List<String>): Result {
        val fam = families[familyId.removeSuffix("-ST")] ?: error("unknown logic family $familyId")
        val allSchmitt = familyId.endsWith("-ST")
        val vcc = listOf("VCC", "VDD").first { it in terminals }; val gnd = listOf("GND", "VSS").first { it in terminals }
        val pins = terminals.toSet()
        val out = ArrayList<String>(); var n = 0
        val inputs = LinkedHashSet<String>(); val assigned = HashSet<String>(); var consts = 0
        fun id() = "x${n++}"
        fun pin(p: String) = "p_" + p.lowercase()
        // Internal signals get their own prefix, because ngspice ignores case and q1 may exist beside pin Q1.
        fun dig(s: String) = (if (s in pins) "d_" else "n_") + s.lowercase()
        fun g(kind: String, a: List<String>, o: String) { out += if (a.size == 1) "a${n++} ${a[0]} $o $kind" else "a${n++} [${a.joinToString(" ")}] $o $kind" }

        val stmts = source.flatMap(::expand)
        stmts.forEach { l -> if (l.startsWith("RAM ")) assigned += l.removePrefix("RAM ").substringBefore('|').split(',').map { it.trim() } else if ('=' in l) { val o = l.substringBefore('=').trim(); check(assigned.add(o)) { "$o is driven twice" } } }

        /** The digital node carrying [e], creating gates as needed. */
        fun net(e: E): String = when (e) {
            is Const -> if (e.one) { consts = consts or 1; "one" } else { consts = consts or 2; "zero" }
            is Sig -> when {
                e.name in assigned -> dig(e.name)
                e.name.removeSuffix("_pin") in pins -> { val p = e.name.removeSuffix("_pin"); inputs += p; "i_" + p.lowercase() }
                else -> error("unknown signal ${e.name}")
            }
            is Not -> id().also { o -> if (e.a is Op) g("n" + e.a.gate, e.a.args.map(::net), o) else g("inv", listOf(net(e.a)), o) }
            is Op -> id().also { o -> g(e.gate, e.args.map(::net), o) }
        }
        fun digital(o: String, src: String) { out += "a${n++} $src ${dig(o)} buf" }
        fun drive(o: String, d: String, en: String?, open: Boolean) {
            val p = pin(o); val h = id()
            out += "a${n++} [$d] [$h] dac"
            val e = en?.let { id().also { k -> out += "a${n++} [$it] [$k] dac" } }?.let { "v($it)*" }.orEmpty()
            if (!open) out += "b${n++} ${pin(vcc)} $p i=${e}v($h)*max(v(${pin(vcc)},$p)-${fam.drop},0)/${fam.rHigh}"
            out += "b${n++} $p ${pin(gnd)} i=${e}(1-v($h))*v($p,${pin(gnd)})/${fam.rLow}"
            out += "r${n++} $p ${pin(gnd)} 1e9"
        }
        for (l in stmts) when {
            l.startsWith("RAM ") -> {
                val (o, i, a, w) = l.removePrefix("RAM ").split("|").map { s -> Parser(s.trim()).list().map { it } }
                val sel = Parser(l.substringAfterLast('|').trim()).list()
                fun v(x: List<E>) = x.joinToString(" ", "[", "]") { net(it) }
                out += "a${n++} ${v(i)} ${o.joinToString(" ", "[", "]") { dig((it as Sig).name) }} ${v(a)} ${net(w[0])} ${v(sel)} ram"
            }
            '~' in l -> {
                val (a, rest) = l.split("~"); val (b, c) = rest.split(":")
                val parts = c.split(","); val h = id()
                out += "a${n++} [${net(Parser(parts[0].trim()).list().single())}] [$h] dac"
                out += "s${n++} ${pin(a.trim())} ${pin(b.trim())} $h 0 asw${out.size}"
                out += ".model asw${out.size - 1} sw(vt=0.5 vh=0.1 ron=${parts[1].trim()} roff=1e9)"
            }
            else -> {
                val o = l.substringBefore('=').trim(); val body = l.substringAfter('=').trim()
                val fn = Regex("""^(DFF|DLATCH|JKFF|TRI|OC)\((.*)\)$""").matchEntire(body)
                val a = Parser(fn?.groupValues?.get(2) ?: body).list()
                val own = dig(o); var en: String? = null; var open = false
                when (fn?.groupValues?.get(1)) {
                    null -> digital(o, net(a.single()))
                    "TRI" -> { digital(o, net(a[0])); en = net(a[1]) }
                    "OC" -> { digital(o, net(a.single())); open = true }
                    else -> out += "a${n++} ${a.joinToString(" ") { net(it) }} $own null ff_${fn.groupValues[1].lowercase()}"
                }
                if (o in pins) drive(o, own, en, open)
            }
        }
        for (i in inputs) {
            val level = "v(${pin(i)},${pin(gnd)})" + if (fam.ratio) "/max(v(${pin(vcc)},${pin(gnd)}),0.5)" else ""
            out += "b${n++} s_${i.lowercase()} 0 v=$level"
            // Schmitt inputs are there for slow voltages. The simulator would notice the crossing only after a long step, so two steep curves show it the way.
            if (allSchmitt) { val k = i.lowercase(); out += listOf("b${n++} c_$k 0 v=0.5+0.25*(tanh((v(s_$k)-${fam.schmitt.first})/1m)+tanh((v(s_$k)-${fam.schmitt.second})/1m))", "r${n++} c_$k e_$k 1k", "c${n++} e_$k 0 1p", "a${n++} [e_$k] [i_$k] adc") }
            else out += "a${n++} [s_${i.lowercase()}] [i_${i.lowercase()}] adc"
            out += if (fam.pull > 0) "r${n++} ${pin(i)} ${pin(vcc)} ${fam.pull}" else "r${n++} ${pin(i)} ${pin(gnd)} 1e9"
        }
        if (consts and 1 != 0) out += "aone one pu"
        if (consts and 2 != 0) out += "azero zero pd"
        // Internal gates take 1 ns; the family delay is spent in the last stage and in flip-flops.
        val last = "rise_delay=${fam.tpd} fall_delay=${fam.tpd}"
        val (lo, hi) = if (allSchmitt) 0.75 to 0.25 else fam.low to fam.high
        out += listOf(".model adc adc_bridge(in_low=$lo in_high=$hi)", ".model dac dac_bridge(t_rise=2n t_fall=2n)", ".model buf d_buffer($last)", ".model inv d_inverter()",
            ".model pu d_pullup()", ".model pd d_pulldown()", ".model ram d_ram(read_delay=70n)") +
            listOf("and", "or", "xor", "nand", "nor", "nxor").map { ".model $it d_${if (it == "nxor") "xnor" else it}()" } +
            listOf("ff_dff" to "d_dff", "ff_jkff" to "d_jkff").map { (m, k) -> ".model $m $k(clk_delay=${fam.tpd} set_delay=${fam.tpd} reset_delay=${fam.tpd})" } +
            ".model ff_dlatch d_dlatch(data_delay=${fam.tpd} enable_delay=${fam.tpd} set_delay=${fam.tpd} reset_delay=${fam.tpd})"
        out += "r_q ${pin(vcc)} ${pin(gnd)} 1e6"
        // Only keep the models this chip uses.
        val body = out.filter { l -> !l.startsWith(".model ") || l.split(" ")[1].let { m -> out.any { o -> o !== l && !o.startsWith(".model") && o.endsWith(" $m") } } }
        val order = terminals.filter { it != "NC" }
        return Result("x@ ${order.joinToString(" ") { "<$it>" }} $name",
            (listOf(".subckt $name ${order.joinToString(" ") { pin(it) }}") + body + ".ends").joinToString("\n"))
    }
}
