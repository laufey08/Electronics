package bench.schematic

import bench.library.*
import bench.model.*
import bench.sim.*
import kotlin.math.*

/** One figure from a datasheet. [need] is false when a usual value will do. */
class Figure(val key: String, val label: String, val unit: String, val start: String, val need: Boolean = true)
/** What the finished model does where the datasheet gives a figure. [wanted] is null when the datasheet says nothing about it. */
class Proof(val label: String, val unit: String, val wanted: Double, val got: Double?) { /** In percent. */ val error get() = got?.takeIf { wanted != 0.0 }?.let { (it - wanted) / abs(wanted) * 100 } }
class Curve(val label: String, val x: DoubleArray, val y: DoubleArray)
/** The curves that a datasheet shows, with the figures that were typed in as [points]. */
class Family(val title: String, val xName: String, val xUnit: String, val yName: String, val yUnit: String, val curves: List<Curve>, val points: List<Pair<Double, Double>> = emptyList(), val logX: Boolean = false, val logY: Boolean = false)
class Tested(val proofs: List<Proof>, val family: Family?)

/** Builds a part from the figures in its datasheet, then measures the finished model in the simulator, so the two can be compared. */
class PartMaker(private val lib: PartLibrary, private val runner: DeckRunner) {
    /** [like] are the library parts whose drawing, body and pin order a new part of this kind can take. */
    class Kind(val id: String, val title: String, val maker: String, val figures: List<Figure>, val pins: List<String>, val like: (PartDefinition) -> Boolean)
    /** A body with its order of pins, and the library part that has it. */
    class Body(val pkg: String, val order: String, val def: PartDefinition)

    fun bodies(k: Kind): List<Body> = lib.parts.values.filter { d -> lib.maker(d.id) == k.maker && k.like(d) }.flatMap { d -> d.packages.map { p -> Body(p.id, p.pads.values.joinToString(" ") { it?.v ?: "–" }, d) } }.distinctBy { it.pkg to it.order }.sortedBy { it.pkg }

    /** The figures as numbers, with the usual value for each that was left empty. Throws an [ExprException] in words. */
    fun numbers(k: Kind, typed: Map<String, String>): Map<String, Double> { val v = k.figures.mapNotNull { f -> val t = (typed[f.key] ?: f.start).trim(); if (t.isEmpty()) { if (f.need) throw ExprException("${f.label} is missing"); null } else { val x = Units.parse(t)?.value ?: throw ExprException("${f.label}: \"$t\" is not a number"); if (!x.isFinite() || x <= 0) throw ExprException("${f.label} must be more than zero"); f.key to x } }.toMap()
        fun less(a: String, b: String) { if (a in v && b in v && v.getValue(a) >= v.getValue(b)) throw ExprException("${k.figures.first { it.key == a }.label} must be less than ${k.figures.first { it.key == b }.label.replaceFirstChar(Char::lowercase)}") }
        less("i1", "i2"); less("v1", "v2"); less("vth", "vgs"); less("crss", "ciss"); less("crss", "coss"); if (k.maker != "zener") less("v2", "bv"); return v }

    fun name(s: String) = s.trim().replace(Regex("[^A-Za-z0-9_]"), "_").take(40).ifEmpty { "MYPART" }.let { if (it[0].isDigit() || it[0].isLetter()) it else "M$it" }
    fun model(k: Kind, name: String, v: Map<String, Double>): String {
        if (k.maker != "opamp") return ".model $name ${lib.make(k.maker, if (k.id == "schottky") v + mapOf("n" to 1.05, "eg" to 0.69) else if (k.id == "led") v + ("n" to 2.2) else v)}"
        // The library's op-amp goes along under a name of its own, so the file works alone and beside other op-amps.
        // ngspice puts the numbers in as text, so each needs brackets in a formula.
        val core = lib["TL081"].spice!!.models.joinToString("\n").replace("bench_opamp", "${name}_core").lines().joinToString("\n") { if (it.startsWith("b")) it.replace("{", "({").replace("}", "})") else it }; fun n(x: Double) = "%.6g".format(java.util.Locale.ROOT, x)
        return ".subckt $name inp inn vp vn out\nx1 inp inn vp vn out ${name}_core ${v.entries.joinToString(" ") { "${it.key}=${n(it.value)}" }}\n.ends $name\n$core" }

    fun build(k: Kind, body: Body, title: String, typed: Map<String, String>, id: String): SavedPart { val n = name(title); val t = model(k, n, numbers(k, typed)); return SavedPart(id, title.trim(), body.def.id, pkg = body.pkg, model = ModelRef(n, k.pins.map(::TerminalId)), file = ImportedModel("$n.lib", "* Made in BENCH from the figures of a datasheet.\n$t\n")) }

    private fun run(model: String, lines: List<String>, command: String): Plot { val r = runner.run(listOf("* a part under test") + model.lines() + lines + ".end", listOf(command), false); if (!r.ok) throw ExprException("The simulator could not work with these figures. Check them for a slip in a unit"); return r.plots.first() }
    /** The voltage of a node, or as "i(v1)" the current of a source. */
    private fun Plot.v(n: String) = (if (n.startsWith("i(")) n.drop(2).dropLast(1) + "#branch" else n).let { k -> vectors.entries.firstOrNull { it.key.equals(k, true) } }?.value ?: throw ExprException("The simulator gave no $n")
    private fun Plot.at(n: String, i: Int = 0) = v(n).re[i]

    /** Measures the model the way the datasheet did. */
    fun test(k: Kind, typed: Map<String, String>): Tested { val v = numbers(k, typed); val m = model(k, "dut", v); fun g(key: String) = v.getValue(key)
        val out = ArrayList<Proof>(); fun proof(key: String, got: Double?) { val f = k.figures.first { it.key == key }; v[key]?.let { out += Proof(f.label, f.unit, it, got) } }
        fun farads(p: Plot, source: String, hz: Double) = abs(p.v("i($source)").im!![0]) / (2 * PI * hz)
        return when (k.maker) {
            "diode", "zener" -> { val z = k.maker == "zener"; val lines = arrayListOf("i1 0 a ${g("i1")}", "d1 a 0 dut"); if (!z) lines += listOf("i2 0 b ${g("i2")}", "d2 b 0 dut"); if (z) lines += listOf("i3 0 c ${g("izt")}", "d3 0 c dut") else if ("bv" in v) lines += listOf("v3 c 0 ${g("bv") * 0.7}", "d3 0 c dut")
                val op = run(m, lines, "op"); proof("v1", op.at("a")); if (!z) proof("v2", op.at("b")); if (z) { proof("vz", op.at("c")); proof("zzt", run(m, listOf("i3 0 c dc ${g("izt")} ac 1", "d3 0 c dut"), "ac lin 1 1k 1k").v("c").mag(0)) }
                // Breakdown is where 10 µA flow on top of the leakage, which alone can be more than that.
                else if ("bv" in v) proof("bv", run(m, listOf("i3 0 c ${1e-5 + abs(op.at("i(v3)"))}", "d3 0 c dut"), "op").at("c"))
                if ("cj" in v) proof("cj", farads(run(m, listOf("v1 a 0 dc 0 ac 1", "d1 0 a dut"), "ac lin 1 1meg 1meg"), "v1", 1e6))
                val top = max(v["i2"] ?: 0.0, v["i1"]!!) * 1.5; val x = run(m, listOf("i1 0 a 0", "d1 a 0 dut") + if (z) listOf("i2 0 b 0", "d2 0 b dut") else emptyList(), "dc i1 ${top / 200} $top ${top / 200}"); val fwd = Curve("Forward", x.v("a").re, x.sweep!!)
                val back = if (!z) null else { val e = g("izt") * 2; val y = run(m, listOf("i1 0 b 0", "d2 0 b dut"), "dc i1 ${e / 200} $e ${e / 200}"); Curve("Backwards", y.v("b").re.map { -it }.toDoubleArray(), y.sweep!!.map { -it }.toDoubleArray()) }
                Tested(out, Family("Current against voltage", "Voltage", "V", "Current", "A", listOfNotNull(fwd, back), listOfNotNull(v["v1"]?.let { it to g("i1") }, v["v2"]?.let { it to g("i2") }, v["vz"]?.let { -it to -g("izt") }))) }
            "npn", "pnp" -> { val s = if (k.maker == "npn") 1.0 else -1.0; val ic = g("ic"); val sat = g("icsat")
                // The emitter is pulled with a known current and the base holds still, so no search for the right base current is needed.
                val op = run(m, listOf("vb b 0 0", "vc c 0 ${s * 4.3}", "ie e 0 ${s * ic}", "q1 c b e dut", "ib2 0 b2 ${s * sat / 10}", "ic2 0 c2 ${s * sat}", "q2 c2 b2 0 dut"), "op"); val cur = abs(op.at("i(vc)")); proof("hfe", cur / abs(op.at("i(vb)"))); proof("vbe", s * -op.at("e")); proof("vsat", s * op.at("c2"))
                v["ft"]?.let { ft -> val f = ft / 5; val i = v["ift"] ?: ic
                    val ac = run(m, listOf("vb b 0 dc 0 ac 1", "e1 x 0 e 0 1", "vce c x ${s * 5}", "ie e 0 ${s * i}", "ce e 0 1", "q1 c b e dut"), "ac lin 1 $f $f"); proof("ft", ac.v("i(vce)").mag(0) / ac.v("i(vb)").mag(0) * f) }
                val ib = ic / g("hfe"); val curves = (1..5).map { n -> val x = run(m, listOf("ib 0 b ${s * ib * n * 0.4}", "vc c 0 0", "q1 c b 0 dut"), "dc vc 0 ${s * 10} ${s * 0.1}"); Curve("${Units.format(ib * n * 0.4)}A", x.sweep!!.map(::abs).toDoubleArray(), x.v("i(vc)").re.map(::abs).toDoubleArray()) }
                Tested(out, Family("Collector current for five base currents", "Collector voltage", "V", "Current", "A", curves)) }
            "nmos", "pmos" -> { val s = if (k.maker == "nmos") 1.0 else -1.0; val vd = v["vcap"] ?: 25.0; val low = 0.05
                val op = run(m, listOf("i1 0 g ${s * 2.5e-4}", "m1 g g 0 dut", "vg g2 0 ${s * g("vgs")}", "vd d2 0 ${s * low}", "m2 d2 g2 0 dut") + if ("bv" in v) listOf("i3 0 d3 ${s * 2.5e-4}", "m3 d3 0 0 dut") else emptyList(), "op"); proof("vth", s * op.at("g")); proof("ron", low / abs(op.at("i(vd)"))); if ("bv" in v) proof("bv", s * op.at("d3"))
                val a = run(m, listOf("vg g 0 dc 0 ac 1", "vd d 0 ${s * vd}", "m1 d g 0 dut"), "ac lin 1 1meg 1meg"); val b = run(m, listOf("vg g 0 0", "vd d 0 dc ${s * vd} ac 1", "m1 d g 0 dut"), "ac lin 1 1meg 1meg"); proof("ciss", farads(a, "vg", 1e6)); proof("coss", farads(b, "vd", 1e6)); proof("crss", farads(b, "vg", 1e6))
                val curves = (1..5).map { n -> val vg = g("vth") + (g("vgs") - g("vth")) * n / 10; val x = run(m, listOf("vg g 0 ${s * vg}", "vd d 0 0", "m1 d g 0 dut"), "dc vd 0 ${s * 10} ${s * 0.1}"); Curve("${Units.format(vg)}V", x.sweep!!.map(::abs).toDoubleArray(), x.v("i(vd)").re.map(::abs).toDoubleArray()) }
                Tested(out, Family("Drain current for five gate voltages", "Drain voltage", "V", "Current", "A", curves)) }
            "njf", "pjf" -> { val s = if (k.maker == "njf") 1.0 else -1.0; val op = run(m, listOf("vd d 0 ${s * 10}", "j1 d 0 0 dut", "vd2 d2 0 ${s * 10}", "i2 s2 0 ${s * g("idss") / 1e4}", "j2 d2 0 s2 dut"), "op"); proof("idss", abs(op.at("i(vd)"))); proof("vp", abs(op.at("s2")))
                val curves = (0..4).map { n -> val vg = g("vp") * n / 5; val x = run(m, listOf("vg g 0 ${-s * vg}", "vd d 0 0", "j1 d g 0 dut"), "dc vd 0 ${s * 15} ${s * 0.15}"); Curve("${if (s > 0 && n > 0) "−" else ""}${Units.format(vg)}V", x.sweep!!.map(::abs).toDoubleArray(), x.v("i(vd)").re.map(::abs).toDoubleArray()) }
                Tested(out, Family("Drain current for five gate voltages", "Drain voltage", "V", "Current", "A", curves)) }
            else -> { val supply = listOf("vp vp 0 15", "vn vn 0 -15"); fun x(n: Int, p: String, q: String, o: String) = "x$n $p $q vp vn $o dut"
                val op = run(m, supply + listOf(x(1, "0", "o1", "o1"), "vi2 i2 0 1", x(2, "i2", "0", "o2"), "vi3 i3 0 -1", x(3, "i3", "0", "o3"), "vs o4 0 0", x(4, "i2", "0", "o4")), "op"); proof("vos", abs(op.at("o1"))); proof("hi", 15 - op.at("o2")); proof("lo", op.at("o3") + 15); proof("isc", abs(op.at("i(vs)")))
                val quiet = run(m, supply + x(1, "0", "o1", "o1"), "op"); proof("iq", abs(quiet.at("i(vp)")))
                val gbw = g("gbw"); val ac = run(m, supply + listOf("vi i 0 dc 0 ac 1", x(1, "i", "f", "o"), "l1 o f 1e9", "c1 f 0 1e6"), "ac dec 20 1 ${gbw * 10}"); val f = ac.sweep!!; val o = ac.v("o"); val gain = DoubleArray(f.size) { 20 * log10(max(o.mag(it), 1e-12)) }; val at = f.indexOfFirst { it >= gbw / 20 }; proof("gbw", o.mag(at) * f[at]); proof("aol", o.mag(0) * hypot(1.0, f[0] / (gbw / g("aol"))))
                val sr = g("sr"); val t = 24 / sr; val tr = run(m, supply + listOf("vi i 0 pwl(0 -10 ${t / 1e4} 10)", x(1, "i", "o", "o")), "tran ${t / 400} $t"); val time = tr.sweep!!; val y = tr.v("o").re; fun cross(l: Double) = y.indexOfFirst { it >= l }.takeIf { it > 0 }?.let { j -> time[j - 1] + (l - y[j - 1]) / (y[j] - y[j - 1]) * (time[j] - time[j - 1]) }
                    val a = cross(-5.0); val b = cross(5.0); proof("sr", if (a == null || b == null) null else 10 / (b - a))
                Tested(out.sortedBy { p -> k.figures.indexOfFirst { it.label == p.label } }, Family("Gain without feedback", "Frequency", "Hz", "Gain", "dB", listOf(Curve("Gain", f, gain)), listOf(gbw to 0.0), logX = true)) }
        } }

    companion object {
        private val two = listOf(Figure("i1", "A small forward current", "A", "1m"), Figure("v1", "Forward voltage there", "V", "0.62"), Figure("i2", "A large forward current", "A", "10m"), Figure("v2", "Forward voltage there, large", "V", "0.72"))
        private val rest = listOf(Figure("bv", "Highest reverse voltage", "V", "100", false), Figure("cj", "Capacitance at 0 V", "F", "2p", false), Figure("trr", "Reverse recovery time", "s", "4n", false))
        private fun List<Figure>.with(vararg s: Pair<String, String>) = map { f -> s.firstOrNull { it.first == f.key }?.let { Figure(f.key, f.label, f.unit, it.second, f.need) } ?: f }
        private val bjt = listOf(Figure("hfe", "Current gain, hFE", "", "200"), Figure("ic", "Collector current of that gain", "A", "10m"), Figure("vbe", "Base voltage at that current", "V", "0.7"), Figure("vsat", "Saturation voltage, VCE(sat)", "V", "0.2"), Figure("icsat", "Collector current of that saturation", "A", "50m"), Figure("icmax", "Highest collector current", "A", "200m"), Figure("ft", "Transition frequency, fT", "Hz", "300meg", false), Figure("ift", "Collector current of that frequency", "A", "10m", false), Figure("ccb", "Collector capacitance", "F", "4p", false), Figure("ceb", "Emitter capacitance", "F", "10p", false), Figure("vaf", "Early voltage", "V", "", false))
        private val mos = listOf(Figure("vth", "Gate threshold voltage", "V", "3"), Figure("ron", "Resistance when on, RDS(on)", "Ω", "50m"), Figure("vgs", "Gate voltage of that resistance", "V", "10"), Figure("ciss", "Input capacitance, Ciss", "F", "1n"), Figure("coss", "Output capacitance, Coss", "F", "300p"), Figure("crss", "Feedback capacitance, Crss", "F", "100p"), Figure("vcap", "Drain voltage of the capacitances", "V", "25", false), Figure("bv", "Highest drain voltage", "V", "60", false), Figure("trr", "Recovery time of the body diode", "s", "", false))
        private val jfet = listOf(Figure("idss", "Drain current with gate at source, IDSS", "A", "8m"), Figure("vp", "Gate voltage that shuts it off, without its sign", "V", "3"))
        val KINDS = listOf(
            Kind("diode", "Diode", "diode", two + rest, listOf("A", "K")) { it.category == "Diodes" && it.group == "Rectifier and signal" },
            Kind("schottky", "Schottky diode", "diode", two.with("i1" to "0.1", "v1" to "0.3", "i2" to "1", "v2" to "0.45") + rest.with("bv" to "40", "cj" to "200p", "trr" to ""), listOf("A", "K")) { it.category == "Diodes" && it.group == "Schottky" },
            Kind("led", "LED", "diode", two.with("i1" to "2m", "v1" to "1.75", "i2" to "20m", "v2" to "2.0") + rest.with("bv" to "5", "cj" to "20p", "trr" to ""), listOf("A", "K")) { it.category == "LEDs" },
            Kind("zener", "Zener diode", "zener", listOf(Figure("vz", "Zener voltage", "V", "5.1"), Figure("izt", "Test current", "A", "49m"), Figure("zzt", "Impedance at the test current", "Ω", "7"), Figure("i1", "A forward current", "A", "200m"), Figure("v1", "Forward voltage there", "V", "0.9"), Figure("cj", "Capacitance at 0 V", "F", "200p", false)), listOf("A", "K")) { it.group == "Zener" },
            Kind("npn", "NPN transistor", "npn", bjt, listOf("C", "B", "E")) { it.group == "NPN" }, Kind("pnp", "PNP transistor", "pnp", bjt, listOf("C", "B", "E")) { it.group == "PNP" },
            Kind("nmos", "N-channel MOSFET", "nmos", mos, listOf("D", "G", "S")) { it.group == "N-channel MOSFET" }, Kind("pmos", "P-channel MOSFET, without signs", "pmos", mos, listOf("D", "G", "S")) { it.group == "P-channel MOSFET" },
            Kind("njf", "N-channel JFET", "njf", jfet, listOf("D", "G", "S")) { it.group == "JFET" }, Kind("pjf", "P-channel JFET, without signs", "pjf", jfet, listOf("D", "G", "S")) { it.group == "JFET" },
            Kind("opamp", "Op-amp", "opamp", listOf(Figure("gbw", "Gain-bandwidth", "Hz", "3meg"), Figure("sr", "Slew rate, per second", "V/s", "13meg"), Figure("aol", "Gain without feedback", "", "200k"), Figure("vos", "Input offset voltage", "V", "1m"), Figure("ib", "Input bias current", "A", "65p"), Figure("rin", "Input resistance", "Ω", "1T"), Figure("hi", "Output stays below the + supply by", "V", "1.5"), Figure("lo", "Output stays above the − supply by", "V", "1.5"), Figure("isc", "Short-circuit current", "A", "26m"), Figure("iq", "Supply current", "A", "1.4m"), Figure("en", "Input noise, per √Hz", "V", "18n")), listOf("IN+", "IN-", "V+", "V-", "OUT")) { it.id.v in setOf("TL081", "LM741") })
    }
}
