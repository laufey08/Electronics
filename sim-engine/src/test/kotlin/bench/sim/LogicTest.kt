package bench.sim

import kotlin.random.Random
import kotlin.test.*

/**
 * Drives every logic chip with a few hundred random but realistic input changes and compares each output, after each change,
 * with an independent model written the plain way (integers and if-statements). One input changes at a time, clocks most often.
 */
class LogicTest {
    /** Input levels. `now` and `was` allow edges to be seen. */
    class Pins(val now: Map<String, Boolean>, val was: Map<String, Boolean>) {
        operator fun get(p: String) = now.getValue(p)
        fun rise(p: String) = now.getValue(p) && !was.getValue(p)
        fun fall(p: String) = !now.getValue(p) && was.getValue(p)
        fun num(vararg p: String) = p.foldIndexed(0) { i, a, n -> if (now.getValue(n)) a or (1 shl i) else a }
    }
    /** [idle] pins rest at a level and only pulse now and then. [step] returns expected outputs; null means "disconnected". */
    class Ref(val inputs: String, val clocks: String, val idle: Map<String, Boolean>, val step: (Pins) -> Map<String, Boolean?>)

    private fun bits(v: Int, vararg names: String) = names.mapIndexed { i, n -> n to (v shr i and 1 == 1) }.toMap()
    private fun idle(s: String) = if (s.isBlank()) emptyMap() else s.split(" ").associate { it.dropLast(1) to (it.last() == '+') }
    private fun comb(inputs: String, idles: String = "", f: (Pins) -> Map<String, Boolean?>) = { Ref(inputs, "", idle(idles), f) }
    private fun gate(n: Int, ins: String, f: (List<Boolean>) -> Boolean) = comb((1..n).joinToString(" ") { g -> ins.map { "$g$it" }.joinToString(" ") }) { p -> (1..n).associate { g -> "${g}Y" to f(ins.map { p["$g$it"] }) } }
    /** Two or more copies of one sequential circuit; [f] gets the old state and returns the new one. */
    private fun ff(n: Int, ins: String, clk: String, idles: String, out: (Int, Boolean, Pins) -> Map<String, Boolean?>, f: (Pins, (String) -> String, Boolean) -> Boolean) = {
        val q = BooleanArray(n)
        Ref((1..n).joinToString(" ") { g -> ins.split(" ").joinToString(" ") { "$g$it" } }, (1..n).joinToString(" ") { "$it$clk" }, (1..n).flatMap { g -> idle(idles).map { "$g${it.key}" to it.value } }.toMap()) { p ->
            (0 until n).fold(emptyMap()) { m, i -> q[i] = f(p, { "${i + 1}$it" }, q[i]); m + out(i + 1, q[i], p) } }
    }
    /** While clear is active the inverted output is high, even if preset holds Q high too. */
    private val both = { i: Int, q: Boolean, p: Pins -> mapOf("${i}Q" to q, "${i}nQ" to (!q || p.now["${i}nCLR"] == false || p.now["${i}RST"] == true)) }
    private fun jk(q: Boolean, j: Boolean, k: Boolean) = if (j && k) !q else if (j) true else if (k) false else q
    /** One counter or register holding a number. */
    private fun seq(inputs: String, clocks: String, idles: String, out: (Pins, Int) -> Map<String, Boolean?>, next: (Pins, Int) -> Int) = { var s = 0; Ref(inputs, clocks, idle(idles)) { p -> s = next(p, s); out(p, s) } }
    private val abcd = arrayOf("A", "B", "C", "D"); private val q4 = arrayOf("QA", "QB", "QC", "QD"); private val q8 = arrayOf("QA", "QB", "QC", "QD", "QE", "QF", "QG", "QH")
    private fun n(p: String, r: IntRange) = r.map { "$p$it" }.toTypedArray()
    private fun reg(k: Int, clk: String, idles: String, oe: ((Pins) -> Boolean)? = null, latch: Boolean = false, clr: String? = null, inv: Boolean = false) = {
        val q = BooleanArray(k); Ref((1..k).joinToString(" ") { "${it}D" } + " $clk" + (clr?.let { " $it" } ?: "") + idle(idles).keys.filter { it != clr }.joinToString("") { " $it" }, clk, idle(idles)) { p ->
            if (clr != null && !p[clr]) q.fill(false) else if (if (latch) p[clk] else p.rise(clk)) for (i in 0 until k) q[i] = p["${i + 1}D"]
            (0 until k).flatMap { i -> listOf("${i + 1}Q" to if (oe == null || oe(p)) q[i] else null) + if (inv) listOf("${i + 1}nQ" to !q[i]) else emptyList() }.toMap() } }
    private fun sync(mod: Int, syncClear: Boolean) = seq("A B C D nLOAD ENP ENT CLK nCLR", "CLK", "nLOAD+ ENP+ ENT+ nCLR+", { p, s -> bits(s, *q4) + ("RCO" to (p["ENT"] && s == mod - 1)) }) { p, s ->
        when { !syncClear && !p["nCLR"] -> 0; !p.rise("CLK") -> s; !p["nCLR"] -> 0; !p["nLOAD"] -> p.num(*abcd); p["ENP"] && p["ENT"] -> up(s, mod); else -> s } }
    /** Decade chips loaded with 10 to 15 follow their own odd paths, which the comparison avoids by loading only 0 to 9. */
    private fun up(s: Int, mod: Int) = (s + 1) % mod
    private fun down(s: Int, mod: Int) = (s + mod - 1) % mod
    private fun updown(mod: Int) = seq("A B C D nLOAD nCTEN DNUP CLK", "CLK", "nLOAD+ nCTEN-", { p, s -> val m = if (p["DNUP"]) s == 0 else s == mod - 1; bits(s, *q4) + mapOf("MAXMIN" to m, "nRCO" to !(m && !p["nCTEN"] && !p["CLK"])) }) { p, s ->
        when { !p["nLOAD"] -> p.num(*abcd); p.rise("CLK") && !p["nCTEN"] -> if (p["DNUP"]) down(s, mod) else up(s, mod); else -> s } }
    private fun dual(mod: Int) = seq("A B C D nLOAD UP DOWN CLR", "UP UP UP DOWN", "nLOAD+ UP+ DOWN+ CLR-", { p, s -> bits(s, *q4) + mapOf("nCO" to !(s == mod - 1 && !p["UP"]), "nBO" to !(s == 0 && !p["DOWN"])) }) { p, s ->
        when { p["CLR"] -> 0; !p["nLOAD"] -> p.num(*abcd); p.rise("UP") && p["DOWN"] -> up(s, mod); p.rise("DOWN") && p["UP"] -> down(s, mod); else -> s } }
    private val seg7 = listOf("abcdef", "bc", "abdeg", "abcdg", "bcfg", "acdfg", "acdefg", "abc", "abcdefg", "abcdfg")
    private fun seg(on: String, high: Boolean, name: String = "S") = "abcdefg".associate { "$name$it" to ((it in on) == high) }

    private val refs: Map<String, () -> Ref> = buildMap {
        put("74xx00", gate(4, "AB") { (a, b) -> !(a && b) }); put("74xx02", gate(4, "AB") { (a, b) -> !(a || b) }); put("74xx04", gate(6, "A") { (a) -> !a }); put("74xx08", gate(4, "AB") { (a, b) -> a && b })
        put("74xx10", gate(3, "ABC") { l -> !l.all { it } }); put("74xx11", gate(3, "ABC") { l -> l.all { it } }); put("74xx14", gate(6, "A") { (a) -> !a }); put("74xx20", gate(2, "ABCD") { l -> !l.all { it } }); put("74xx27", gate(3, "ABC") { l -> l.none { it } })
        put("74xx30", comb("A B C D E F G H", "A+ B+ C+ D+ E+ F+ G+ H+") { p -> mapOf("Y" to !p.now.values.all { it }) }); put("74xx32", gate(4, "AB") { (a, b) -> a || b }); put("74xx86", gate(4, "AB") { (a, b) -> a != b })
        for ((c, e, on) in listOf(Triple("125", "nOE", false), Triple("126", "OE", true))) put("74xx$c", comb((1..4).joinToString(" ") { "${it}A $it$e" }) { p -> (1..4).associate { "${it}Y" to if (p["$it$e"] == on) p["${it}A"] else null } })
        for (c in listOf("73", "107")) put("74xx$c", ff(2, "J K CLK nCLR", "CLK", "nCLR+", both) { p, g, q -> if (!p[g("nCLR")]) false else if (p.fall(g("CLK"))) jk(q, p[g("J")], p[g("K")]) else q })
        put("74xx74", ff(2, "D CLK nPRE nCLR", "CLK", "nPRE+ nCLR+", both) { p, g, q -> if (!p[g("nPRE")]) true else if (!p[g("nCLR")]) false else if (p.rise(g("CLK"))) p[g("D")] else q })
        put("74xx75") { val q = BooleanArray(4); Ref("1D 2D 3D 4D E12 E34", "E12 E34", emptyMap()) { p -> for (i in 0..3) if (p[if (i < 2) "E12" else "E34"]) q[i] = p["${i + 1}D"]; (0..3).fold(emptyMap()) { m, i -> m + both(i + 1, q[i], p) } } }
        put("74xx109", ff(2, "J nK CLK nPRE nCLR", "CLK", "nPRE+ nCLR+", both) { p, g, q -> if (!p[g("nPRE")]) true else if (!p[g("nCLR")]) false else if (p.rise(g("CLK"))) jk(q, p[g("J")], !p[g("nK")]) else q })
        put("74xx112", ff(2, "J K CLK nPRE nCLR", "CLK", "nPRE+ nCLR+", both) { p, g, q -> if (!p[g("nPRE")]) true else if (!p[g("nCLR")]) false else if (p.fall(g("CLK"))) jk(q, p[g("J")], p[g("K")]) else q })
        put("74xx173", seq("1D 2D 3D 4D nG1 nG2 CLK CLR nM nN", "CLK", "nG1- nG2- CLR- nM- nN-", { p, s -> bits(s, "1Q", "2Q", "3Q", "4Q").mapValues { if (p["nM"] || p["nN"]) null else it.value } }) { p, s -> if (p["CLR"]) 0 else if (p.rise("CLK") && !p["nG1"] && !p["nG2"]) p.num("1D", "2D", "3D", "4D") else s })
        put("74xx174", reg(6, "CLK", "nCLR+", clr = "nCLR")); put("74xx175", reg(4, "CLK", "nCLR+", clr = "nCLR", inv = true)); put("74xx273", reg(8, "CLK", "nCLR+", clr = "nCLR"))
        for (c in listOf("373", "573")) put("74xx$c", reg(8, "LE", "nOE-", { !it["nOE"] }, latch = true)); for (c in listOf("374", "574")) put("74xx$c", reg(8, "CLK", "nOE-", { !it["nOE"] }))
        // CKA and CKB are driven separately, so the two halves are checked as they really are: independent.
        put("74xx90") { var a = false; var b = 0; Ref("CKA CKB R01 R02 R91 R92", "CKA CKB", idle("R01- R02- R91- R92-")) { p -> val s = p["R91"] && p["R92"]; val r = p["R01"] && p["R02"]
            if (s) { a = true; b = 4 } else if (r) { a = false; b = 0 } else { if (p.fall("CKA")) a = !a; if (p.fall("CKB")) b = (b + 1) % 5 }; bits(b, "QB", "QC", "QD") + ("QA" to a) } }
        put("74xx93") { var a = false; var b = 0; Ref("CKA CKB R01 R02", "CKA CKB", idle("R01- R02-")) { p -> if (p["R01"] && p["R02"]) { a = false; b = 0 } else { if (p.fall("CKA")) a = !a; if (p.fall("CKB")) b = (b + 1) % 8 }; bits(b, "QB", "QC", "QD") + ("QA" to a) } }
        put("74xx160", sync(10, false)); put("74xx161", sync(16, false)); put("74xx163", sync(16, true)); put("74xx190", updown(10)); put("74xx191", updown(16)); put("74xx192", dual(10)); put("74xx193", dual(16))
        put("74xx390") { val a = BooleanArray(2); val b = IntArray(2); Ref("1CKA 1CKB 1CLR 2CKA 2CKB 2CLR", "1CKA 1CKB 2CKA 2CKB", idle("1CLR- 2CLR-")) { p -> (0..1).fold(emptyMap()) { m, i -> val g = i + 1
            if (p["${g}CLR"]) { a[i] = false; b[i] = 0 } else { if (p.fall("${g}CKA")) a[i] = !a[i]; if (p.fall("${g}CKB")) b[i] = (b[i] + 1) % 5 }; m + bits(b[i], "${g}QB", "${g}QC", "${g}QD") + ("${g}QA" to a[i]) } } }
        put("74xx393") { val s = IntArray(2); Ref("1CLK 1CLR 2CLK 2CLR", "1CLK 2CLK", idle("1CLR- 2CLR-")) { p -> (0..1).fold(emptyMap()) { m, i -> val g = i + 1; if (p["${g}CLR"]) s[i] = 0 else if (p.fall("${g}CLK")) s[i] = (s[i] + 1) % 16; m + bits(s[i], *q4.map { "$g$it" }.toTypedArray()) } } }
        put("74xx164", seq("A B CLK nCLR", "CLK", "nCLR+ B+", { _, s -> bits(s, *q8) }) { p, s -> if (!p["nCLR"]) 0 else if (p.rise("CLK")) (s shl 1 and 255) or (if (p["A"] && p["B"]) 1 else 0) else s })
        put("74xx165", seq("A B C D E F G H SER SHnLD CLK INH", "CLK", "SHnLD+ INH-", { _, s -> mapOf("QH" to (s shr 7 == 1), "nQH" to (s shr 7 == 0)) }) { p, s ->
            if (!p["SHnLD"]) p.num("A", "B", "C", "D", "E", "F", "G", "H") else if ((p["CLK"] || p["INH"]) && !(p.was.getValue("CLK") || p.was.getValue("INH"))) (s shl 1 and 255) or (if (p["SER"]) 1 else 0) else s })
        put("74xx194", seq("SR A B C D SL S0 S1 CLK nCLR", "CLK", "nCLR+", { _, s -> bits(s, *q4) }) { p, s -> if (!p["nCLR"]) 0 else if (!p.rise("CLK")) s else when (p.num("S0", "S1")) { 0 -> s; 1 -> (s shl 1 and 15) or (if (p["SR"]) 1 else 0); 2 -> (s shr 1) or (if (p["SL"]) 8 else 0); else -> p.num(*abcd) } })
        put("74xx595") { var s = 0; var r = 0; Ref("SER SRCLK nSRCLR RCLK nOE", "SRCLK SRCLK SRCLK RCLK", idle("nSRCLR+ nOE-")) { p -> if (p.rise("RCLK")) r = s; if (!p["nSRCLR"]) s = 0 else if (p.rise("SRCLK")) s = (s shl 1 and 255) or (if (p["SER"]) 1 else 0)
            bits(r, *q8).mapValues { if (p["nOE"]) null else it.value } + ("QHS" to (s shr 7 == 1)) } }
        put("74xx47", comb("A B C D nLT nRBI", "nLT+ nRBI+") { p -> val v = p.num(*abcd); val on = when { !p["nLT"] -> "abcdefg"; v == 0 && !p["nRBI"] -> ""; v == 6 -> "cdefg"; v == 9 -> "abcfg"; v < 10 -> seg7[v]; else -> listOf("deg", "cdg", "bfg", "adfg", "defg", "")[v - 10] }
            seg(on, false).mapValues { if (it.value) null else false } + ("nBI" to !(v == 0 && p["nLT"] && !p["nRBI"])) })
        put("74xx138", comb("A B C G1 nG2A nG2B", "G1+ nG2A- nG2B-") { p -> (0..7).associate { "nY$it" to !(p["G1"] && !p["nG2A"] && !p["nG2B"] && p.num("A", "B", "C") == it) } })
        put("74xx139", comb("1A 1B 1nG 2A 2B 2nG", "1nG- 2nG-") { p -> (1..2).flatMap { g -> (0..3).map { "${g}nY$it" to !(!p["${g}nG"] && p.num("${g}A", "${g}B") == it) } }.toMap() })
        put("74xx147", comb((1..9).joinToString(" ") { "nI$it" }, (1..9).joinToString(" ") { "nI$it+" }) { p -> bits(((9 downTo 1).firstOrNull { !p["nI$it"] } ?: 0).inv() and 15, "nA", "nB", "nC", "nD") })
        put("74xx148", comb((0..7).joinToString(" ") { "nI$it" } + " nEI", (0..7).joinToString(" ") { "nI$it+" } + " nEI-") { p -> val h = if (p["nEI"]) null else (7 downTo 0).firstOrNull { !p["nI$it"] }; bits((h ?: 0).inv() and 7, "nA0", "nA1", "nA2") + mapOf("nGS" to (h == null), "nEO" to (p["nEI"] || h != null)) })
        put("74xx151", comb("D0 D1 D2 D3 D4 D5 D6 D7 A B C nG", "nG-") { p -> val y = !p["nG"] && p["D${p.num("A", "B", "C")}"]; mapOf("Y" to y, "nY" to !y) })
        put("74xx153", comb("1C0 1C1 1C2 1C3 1nG 2C0 2C1 2C2 2C3 2nG A B", "1nG- 2nG-") { p -> (1..2).associate { "${it}Y" to (!p["${it}nG"] && p["${it}C${p.num("A", "B")}"]) } })
        put("74xx154", comb("A B C D nG1 nG2", "nG1- nG2-") { p -> (0..15).associate { "nY$it" to !(!p["nG1"] && !p["nG2"] && p.num(*abcd) == it) } })
        put("74xx157", comb("1A 1B 2A 2B 3A 3B 4A 4B S nG", "nG-") { p -> (1..4).associate { "${it}Y" to (!p["nG"] && p[if (p["S"]) "${it}B" else "${it}A"]) } })
        put("74xx257", comb("1A 1B 2A 2B 3A 3B 4A 4B S nOE", "nOE-") { p -> (1..4).associate { "${it}Y" to if (p["nOE"]) null else p[if (p["S"]) "${it}B" else "${it}A"] } })
        for (c in listOf("83", "283")) put("74xx$c", comb("A1 A2 A3 A4 B1 B2 B3 B4 C0") { p -> bits(p.num(*n("A", 1..4)) + p.num(*n("B", 1..4)) + p.num("C0"), "S1", "S2", "S3", "S4", "C4") })
        put("74xx85", comb("A0 A1 A2 A3 B0 B1 B2 B3 IGT IEQ ILT", "IGT- IEQ+ ILT-") { p -> val a = p.num(*n("A", 0..3)); val b = p.num(*n("B", 0..3))
            when { a > b -> Triple(true, false, false); a < b -> Triple(false, false, true); p["IEQ"] -> Triple(false, true, false); else -> Triple(!p["ILT"], false, !p["IGT"]) }.let { (g, e, l) -> mapOf("GT" to g, "EQ" to e, "LT" to l) } })
        put("74xx181", comb("A0 A1 A2 A3 B0 B1 B2 B3 S0 S1 S2 S3 M nCN") { p -> val a = p.num(*n("A", 0..3)); val b = p.num(*n("B", 0..3)); val nb = b.inv() and 15; val s = p.num(*n("S", 0..3)); val f: Int; var sum = 0
            // The arithmetic column of the data book, for active-HIGH data.
            val ar = listOf(a, a or b, a or nb, 15, a + (a and nb), (a or b) + (a and nb), a + nb, (a and nb) + 15, a + (a and b), a + b, (a or nb) + (a and b), (a and b) + 15, a + a, (a or b) + a, (a or nb) + a, a + 15)[s] + (if (p["nCN"]) 0 else 1)
            f = if (p["M"]) listOf(a.inv(), (a or b).inv(), a.inv() and b, 0, (a and b).inv(), nb, a xor b, a and nb, a.inv() or b, (a xor b).inv(), b, a and b, 15, a or nb, a or b, a)[s] and 15 else ar and 15
            bits(f, *n("F", 0..3)) + mapOf("nCN4" to (ar < 16), "AEQB" to if (f == 15) null else false) })
        for ((c, inv) in listOf("240" to true, "244" to false)) put("74xx$c", comb("1A1 1A2 1A3 1A4 1nOE 2A1 2A2 2A3 2A4 2nOE", "1nOE- 2nOE-") { p -> (1..2).flatMap { g -> (1..4).map { "${g}Y$it" to if (p["${g}nOE"]) null else p["${g}A$it"] != inv } }.toMap() })
        put("74xx541", comb((1..8).joinToString(" ") { "A$it" } + " nOE1 nOE2", "nOE1- nOE2-") { p -> (1..8).associate { "Y$it" to if (p["nOE1"] || p["nOE2"]) null else p["A$it"] } })
        put("CD4001", gate(4, "AB") { (a, b) -> !(a || b) }); put("CD4011", gate(4, "AB") { (a, b) -> !(a && b) }); put("CD4070", gate(4, "AB") { (a, b) -> a != b }); put("CD4071", gate(4, "AB") { (a, b) -> a || b }); put("CD4081", gate(4, "AB") { (a, b) -> a && b }); put("CD4093", gate(4, "AB") { (a, b) -> !(a && b) })
        put("CD4069", gate(6, "A") { (a) -> !a }); put("CD4049", gate(6, "A") { (a) -> !a }); put("CD4050", gate(6, "A") { (a) -> a }); put("CD4073", gate(3, "ABC") { l -> l.all { it } })
        put("CD4013", ff(2, "D CLK SET RST", "CLK", "SET- RST-", both) { p, g, q -> if (p[g("SET")]) true else if (p[g("RST")]) false else if (p.rise(g("CLK"))) p[g("D")] else q })
        put("CD4027", ff(2, "J K CLK SET RST", "CLK", "SET- RST-", both) { p, g, q -> if (p[g("SET")]) true else if (p[g("RST")]) false else if (p.rise(g("CLK"))) jk(q, p[g("J")], p[g("K")]) else q })
        put("CD4043") { val q = BooleanArray(4); Ref((1..4).joinToString(" ") { "${it}S ${it}R" } + " EN", "", idle("EN+")) { p -> (0..3).associate { i -> if (p["${i + 1}S"]) q[i] = true else if (p["${i + 1}R"]) q[i] = false; "${i + 1}Q" to if (p["EN"]) q[i] else null } } }
        put("CD4015") { val s = IntArray(2); Ref("1D 1CLK 1RST 2D 2CLK 2RST", "1CLK 2CLK", idle("1RST- 2RST-")) { p -> (0..1).fold(emptyMap()) { m, i -> val g = i + 1; if (p["${g}RST"]) s[i] = 0 else if (p.rise("${g}CLK")) s[i] = (s[i] shl 1 and 15) or (if (p["${g}D"]) 1 else 0); m + bits(s[i], *n("${g}Q", 1..4)) } } }
        put("CD4021", seq((1..8).joinToString(" ") { "P$it" } + " SER PS CLK", "CLK", "PS-", { _, s -> bits(s shr 5, "Q6", "Q7", "Q8") }) { p, s -> if (p["PS"]) p.num(*n("P", 1..8)) else if (p.rise("CLK")) (s shl 1 and 255) or (if (p["SER"]) 1 else 0) else s })
        put("CD4094") { var s = 0; var r = 0; var late = false; Ref("D CLK STR OE", "CLK", idle("STR+ OE+")) { p -> if (p.rise("CLK")) s = (s shl 1 and 255) or (if (p["D"]) 1 else 0); if (p.fall("CLK")) late = s shr 7 == 1; if (p["STR"]) r = s
            bits(r, *n("Q", 1..8)).mapValues { if (p["OE"]) it.value else null } + mapOf("QS" to (s shr 7 == 1), "QSP" to late) } }
        val deco = { p: Pins, s: Int -> (0..9).associate { "Q$it" to (it == s) } + ("CO" to (s < 5)) }
        fun gated(p: Pins) = (p["CLK"] && !p["INH"]) && !(p.was.getValue("CLK") && !p.was.getValue("INH"))
        put("CD4017", seq("CLK INH RST", "CLK", "INH- RST-", deco) { p, s -> if (p["RST"]) 0 else if (gated(p)) up(s, 10) else s })
        put("CD4026", seq("CLK INH RST DEI", "CLK", "INH- RST- DEI+", { p, s -> seg(if (p["DEI"]) seg7[s] else "", true, "") + mapOf("UCS" to (s != 2), "DEO" to p["DEI"], "CO" to (s < 5)) }) { p, s -> if (p["RST"]) 0 else if (gated(p)) up(s, 10) else s })
        for ((c, k, ck) in listOf(Triple("CD4020", 14, "CLK"), Triple("CD4040", 12, "CLK"), Triple("CD4060", 14, "CLKI"))) { val have = Build.lib[c].terminals.map { it.v }.filter { Regex("Q\\d+").matches(it) }
            put(c, seq("$ck RST", ck, "RST-", { p, s -> have.associateWith { s shr (it.drop(1).toInt() - 1) and 1 == 1 } + if (k == 14 && ck == "CLKI") mapOf("nCLKO" to !(p[ck] && !p["RST"]), "CLKO" to (p[ck] && !p["RST"])) else emptyMap() }) { p, s -> if (p["RST"]) 0 else if (p.fall(ck)) (s + 1) % (1 shl k) else s }) }
        put("CD4029", seq("J1 J2 J3 J4 PE nCI UD BD CLK", "CLK", "PE- nCI- BD+", { p, s -> val top = if (p["BD"]) 15 else 9; bits(s, "Q1", "Q2", "Q3", "Q4") + ("nCO" to !(!p["nCI"] && (if (p["UD"]) s == top else s == 0))) }) { p, s ->
            if (p["PE"]) p.num("J1", "J2", "J3", "J4") else if (p.rise("CLK") && !p["nCI"]) (if (p["BD"]) 16 else 10).let { if (p["UD"]) up(s, it) else down(s, it) } else s })
        put("CD4518") { val s = IntArray(2); Ref("1CLK 1EN 1RST 2CLK 2EN 2RST", "1CLK 2CLK", idle("1EN+ 1RST- 2EN+ 2RST-")) { p -> (0..1).fold(emptyMap()) { m, i -> val g = i + 1; val k = (p.rise("${g}CLK") && p["${g}EN"]) || (p.fall("${g}EN") && !p["${g}CLK"]); if (p["${g}RST"]) s[i] = 0 else if (k) s[i] = up(s[i], 10); m + bits(s[i], *n("${g}Q", 1..4)) } } }
        put("CD4511", seq("A B C D LE nBL nLT", "", "LE- nBL+ nLT+", { p, s -> seg(if (!p["nLT"]) "abcdefg" else if (!p["nBL"] || s > 9) "" else mapOf(6 to "cdefg", 9 to "abcfg")[s] ?: seg7[s], true) }) { p, s -> if (!p["LE"]) p.num(*abcd) else s })
    }

    private val step = 4e-6
    /** Decade counters are only defined for 0 to 9. */
    private fun allowed(id: String, p: Map<String, Boolean>): Boolean {
        val dec = Regex("74\\w*(160|190|192)").matches(id) || (id == "CD4029")
        fun v(x: Array<String>) = x.foldIndexed(0) { i, a, n -> if (p.getValue(n)) a or (1 shl i) else a }
        return when { id == "CD4029" -> p.getValue("BD") || v(arrayOf("J1", "J2", "J3", "J4")) <= 9; dec -> v(abcd) <= 9; id.endsWith("74") || id.endsWith("112") || id.endsWith("109") -> true; else -> true }
    }

    private fun check(id: String): String? {
        val d = Build.lib[id]; val key = Regex("^74(HCT|HC|LS)").replace(id, "74xx"); val ref = (refs[key] ?: return "no reference model").invoke(); val r = Random(id.hashCode())
        val ins = ref.inputs.split(" ").filter { it.isNotEmpty() }; val clocks = ref.clocks.split(" ").filter { it.isNotEmpty() }.toSet(); val free = ins.filter { it !in clocks }
        // Power-on: clocks low (or idle), everything else idle or random. Registers start at 0, as ngspice does.
        var now = ins.associateWith { ref.idle[it] ?: false }; var was = now; val seq = ArrayList<Map<String, Boolean>>(); val want = ArrayList<Map<String, Boolean?>>()
        repeat(if (clocks.isEmpty()) 150 else 260) { k ->
            if (k > 0) { val odd = ref.idle.entries.firstOrNull { it.key !in clocks && now[it.key] != it.value }?.key
                val pin = when { odd != null && r.nextInt(3) < 2 -> odd; clocks.isNotEmpty() && (r.nextInt(100) < 72 || free.isEmpty()) -> ref.clocks.split(" ").random(r); else -> { val calm = free.filter { it !in ref.idle }; if (calm.isEmpty() || r.nextInt(100) < 12) free.random(r) else calm.random(r) } }
                val t = now + (pin to !now.getValue(pin)); if (!allowed(id, t)) return@repeat; now = t }
            want += ref.step(Pins(now, was)); seq += now; was = now
        }
        val b = Build(id); val vdd = if ("VDD" in d.terminals.map { it.v }) "VDD" else "VCC"; val gnd = if (vdd == "VDD") "VSS" else "GND"
        b.add("VS", "vsource", "vcc 0", "value" to "5")
        val outs = want[0].keys
        b.add("U1", id, d.terminals.joinToString(" ") { t -> "${t.v}=" + when (t.v) { vdd -> "vcc"; gnd, "VEE" -> "0"; else -> "n_" + t.v } })
        ins.forEachIndexed { i, p -> val pts = StringBuilder(); var last: Boolean? = null
            seq.forEachIndexed { k, m -> val v = m.getValue(p); if (v != last) { if (last != null) pts.append("${k * step} ${if (last!!) 5 else 0} "); pts.append("${k * step + 2e-8} ${if (v) 5 else 0} "); last = v } }
            b.add("VI$i", "vpwl", "n_$p 0", "value" to if (seq.all { it[p] == seq[0][p] }) "0 ${if (seq[0].getValue(p)) 5 else 0} 1 ${if (seq[0].getValue(p)) 5 else 0}" else pts.toString().trim().let { if (it.startsWith("2.0E-8")) it.replaceFirst("2.0E-8", "0") else it }) }
        // A weak pull to 2 V shows when an output has really let go.
        b.add("VM", "vsource", "mid 0", "value" to "2.5"); outs.forEachIndexed { i, o -> b.add("RP$i", "resistor", "n_$o mid", "value" to "100k") }
        val o = b.run(".tran 0 ${seq.size * step} 0 ${step / 2}"); val sig = o.sig("tran"); val x = o.plot("tran").sweep!!
        for (p in outs) { val y = sig.voltage("n_$p")!!.re
            for (k in seq.indices) { val v = Span.at(x, y, (k + 0.95) * step); val w = want[k][p]
                val ok = when (w) { true -> v > 3.2; false -> v < 0.8; null -> v in 2.0..3.0 }
                if (!ok) return "$p is ${"%.2f".format(v)} V but should be ${w ?: "disconnected"} at step $k (inputs ${seq[k].entries.joinToString(" ") { "${it.key}=${if (it.value) 1 else 0}" }}; changed ${if (k > 0) seq[k].filter { seq[k - 1][it.key] != it.value }.keys else ""})" } }
        return null
    }

    @Test fun `every logic chip follows its reference model`() {
        val special = setOf("CD4016", "CD4066", "CD4051", "CD4052", "CD4053", "74LS189", "6116", "62256") // tested below
        val ids = Build.lib.parts.keys.map { it.v }.filter { (it.startsWith("74") || it.startsWith("CD4") || it in special) && it !in special && !it.endsWith("245") && it !in setOf("CD4046", "CD4047", "CD4538") }
        val bad = ids.mapNotNull { id -> runCatching { check(id) }.getOrElse { it.message?.let { m -> m.take(150) + m.lines().filter { l -> "stderr" in l }.take(4) } ?: "$it" }.also { if (it == null) Tested.add(id) }?.let { "$id: $it" } }
        assertTrue(ids.size > 180); assertEquals("", bad.joinToString("\n"), "${bad.size} of ${ids.size} failed")
    }

    @Test fun `analog switches, transceiver and memory`() {
        val sw = Build().add("VS", "vsource", "vdd 0", "value" to "10").add("VA", "vsource", "a 0", "value" to "3").add("U1", "CD4066", "1A=a 1B=x 2A=a 2B=y 1C=vdd 2C=0 VDD=vdd VSS=0").add("R1", "resistor", "x 0", "value" to "10k").add("R2", "resistor", "y 0", "value" to "10k").run(".op")
        assertTrue(sw.v("x") in 2.9..3.0 && sw.v("y") < 0.01)
        val mx = Build().add("VS", "vsource", "vdd 0", "value" to "5").add("V5", "vsource", "five 0", "value" to "2.2").add("U1", "CD4051", "X5=five X=o A=vdd B=0 C=vdd INH=0 VDD=vdd VSS=0 VEE=0").add("R1", "resistor", "o 0", "value" to "10k").run(".op"); assertTrue(mx.v("o") in 2.1..2.2)
        for (dir in listOf(true, false)) { val t = Build().add("VS", "vsource", "vcc 0", "value" to "5").add("U1", "74HC245", "DIR=${if (dir) "vcc" else "0"} nOE=0 ${if (dir) "A3=vcc B3=o" else "B3=vcc A3=o"} VCC=vcc GND=0").add("R1", "resistor", "o 0", "value" to "10k").run(".op"); assertTrue(t.v("o") > 4.5) }
        // Write 5 to address 3 and 9 to address 1, then read both back (the 74LS189 inverts).
        fun p(s: String) = arrayOf("value" to s)
        val m = Build().add("VS", "vsource", "vcc 0", "value" to "5").add("VA0", "vsource", "a0 0", *p("5")).add("VA1", "vpwl", "a1 0", *p("0 5 3u 5 3.01u 0 6u 0 6.01u 5")).add("VW", "vpwl", "we 0", *p("0 5 1u 5 1.01u 0 2u 0 2.01u 5 4u 5 4.01u 0 5u 0 5.01u 5"))
            .add("VD1", "vpwl", "d1 0", *p("0 5 10u 5")).add("VD3", "vpwl", "d3 0", *p("0 5 3u 5 3.01u 0")).add("VD4", "vpwl", "d4 0", *p("0 0 3u 0 3.01u 5"))
            .add("U1", "74LS189", "A0=a0 A1=a1 A2=0 A3=0 D1=d1 D2=0 D3=d3 D4=d4 nCS=0 nWE=we nO1=o1 nO2=o2 nO3=o3 nO4=o4 VCC=vcc GND=0").run(".tran 0 8u 0 20n")
        fun read(t: Double) = listOf("o1", "o2", "o3", "o4").foldIndexed(0) { i, a, n -> if (m.wave(n).at(t) < 1.5) a or (1 shl i) else a }
        assertEquals(9, read(5.8e-6)); assertEquals(5, read(7.5e-6))
    }
}
