package bench.sim

import bench.model.*
import kotlin.math.*
import kotlin.test.*

/** Section 10.11: every simulated part is measured in a small test circuit and compared with its datasheet figures. */
class PartsTest {
    private val lib = Build.lib
    private fun check(parts: List<PartDefinition>, runsOnly: Boolean = false, body: (PartDefinition) -> String?) {
        assertTrue(parts.isNotEmpty())
        val bad = parts.mapNotNull { p -> runCatching { body(p) }.getOrElse { it.message?.lineSequence()?.first()?.take(300) ?: it.toString() }.also { if (it == null && !runsOnly) Tested.add(p.id.v) }?.let { "${p.name}: $it" } }
        assertEquals("", bad.joinToString("\n"), "${bad.size} of ${parts.size} failed")
    }
    private fun within(what: String, got: Double, want: Double, rel: Double) = if (abs(got - want) <= abs(want) * rel) null else "$what is ${Units.format(got)}, expected ${Units.format(want)}"
    private fun raw(p: PartDefinition) = rawData.getValue(p.id.v)

    @Test fun `every part runs in the engine`() = check(lib.parts.values.filter { p -> p.spice != null && p.fields.none { it.unit == "part" } }, runsOnly = true) { p ->
        // Bias every pin through a different resistor: enough to prove the model parses and the matrix solves.
        val b = Build(p.name).add("V9", "vsource", "vs 0", "value" to "5")
        val t = p.terminals.toList()
        // Chips get a proper supply, because half-powered logic has no defined state.
        val rail = mapOf("VCC" to "vcc", "VDD" to "vcc", "V+" to "vcc", "GND" to "0", "VSS" to "0").takeIf { p.id.v.startsWith("74") || p.id.v.startsWith("CD") || p.id.v.startsWith("g_") }.orEmpty()
        b.add("V8", "vsource", "vcc 0", "value" to "5")
        b.add("UUT", p.id.v, t.withIndex().joinToString(" ") { (i, x) -> "${x.v}=${rail[x.v] ?: "x$i"}" })
        t.indices.filter { t[it].v !in rail }.forEach { i -> b.add("R${i + 100}", "resistor", if (i % 2 == 0) "vs x$i" else "x$i 0", "value" to "${1 + i}k") }
        b.run(".op"); null
    }

    @Test fun `diode forward voltage`() = check(raws("diode").filter { it.category != "Displays" }) { p ->
        val d = raw(p); val i = d.getValue("i2")
        within("Vf", Build().add("I1", "isource", "0 a", "value" to "$i").add("D1", p.id.v, "A=a K=0").run(".op").v("a"), d.getValue("v2"), 0.03)
    }

    @Test fun `zener voltage and impedance`() = check(raws("zener")) { p ->
        val d = raw(p); val iz = d.getValue("izt")
        fun v(i: Double) = Build().add("I1", "isource", "0 k", "value" to "$i").add("D1", p.id.v, "A=0 K=k").run(".op").v("k")
        within("Vz", v(iz), d.getValue("vz"), 0.01) ?: within("Zzt", (v(iz * 1.05) - v(iz * 0.95)) / (iz * 0.1), d.getValue("zzt"), 0.25)
    }

    @Test fun `BJT gain, base voltage and transition frequency`() = check(raws("npn") + raws("pnp")) { p ->
        val d = raw(p); val pnp = p in raws("pnp"); val s = if (pnp) -1 else 1; val ic = d.getValue("ic")
        val b = Build().add("I1", "isource", if (pnp) "b 0" else "0 b", "value" to "${ic / d.getValue("hfe")}", "ac" to "1").add("V1", "vsource", "c 0", "value" to "${5 * s}").add("Q1", p.id.v, "C=c B=b E=0")
        val o = b.run(".op"); val i = abs(o.i("Q1", "C"))
        within("hFE", i / (ic / d.getValue("hfe")), d.getValue("hfe"), 0.2) ?: within("Vbe", abs(o.v("b")), d.getValue("vbe"), 0.12) ?: run {
            val ft = d.getValue("ft"); val ift = d.getValue("ift")
            val a = Build().add("I1", "isource", if (pnp) "b 0" else "0 b", "value" to "${ift / d.getValue("hfe")}", "ac" to "1").add("V1", "vsource", "c 0", "value" to "${5 * s}").add("Q1", p.id.v, "C=c B=b E=0").run(".ac dec 40 ${ft / 1000} ${ft * 30}")
            val g = a.sig("ac").current("Q1", "C")!!
            within("fT", Build.Wave(a.plot("ac").sweep!!, DoubleArray(g.size) { g.mag(it) }).crossings(1.0, false).first(), ft, 0.35)
        }
    }

    @Test fun `MOSFET threshold and on-resistance`() = check(raws("nmos") + raws("pmos")) { p ->
        val d = raw(p); val s = if (p in raws("pmos")) -1 else 1; val i = p.ratings.getValue("ID") / 10
        val on = Build().add("V1", "vsource", "g 0", "value" to "${s * d.getValue("vgs")}").add("I1", "isource", if (s > 0) "0 d" else "d 0", "value" to "$i").add("Q1", p.id.v, "D=d G=g S=0").run(".op")
        within("RDS(on)", abs(on.v("d")) / i, d.getValue("ron"), 0.15) ?: run {
            val th = Build().add("I1", "isource", if (s > 0) "0 d" else "d 0", "value" to "250u").add("Q1", p.id.v, "D=d G=d S=0").run(".op")
            within("Vth at 250 µA", abs(th.v("d")), d.getValue("vth"), 0.15)
        }
    }

    @Test fun `JFET saturation current and cut-off`() = check(raws("njf") + raws("pjf")) { p ->
        val d = raw(p); val s = if (p in raws("pjf")) -1 else 1
        fun id(vgs: Double) = abs(Build().add("V1", "vsource", "d 0", "value" to "${10 * s}").add("V2", "vsource", "g 0", "value" to "${vgs * s}").add("J1", p.id.v, "D=d G=g S=0").run(".op").i("J1", "D"))
        within("IDSS", id(0.0), d.getValue("idss"), 0.2) ?: if (id(-1.05 * d.getValue("vp")) < d.getValue("idss") / 100) null else "still conducts past cut-off"
    }

    @Test fun `op-amp bandwidth, slew rate and swing`() = check(lib.parts.values.filter { "gbw" in raw(it) }) { p ->
        val d = raw(p); val multi = p.terminals.any { it.v == "INA+" }; val a = if (multi) "A" else ""
        val vs = if (p.id.v in setOf("MCP6002", "LMV358")) 2.5 else 15.0
        fun amp(src: Array<Pair<String, String>>, rf: String, rg: String) = Build().add("VP", "vsource", "vp 0", "value" to "$vs").add("VN", "vsource", "vn 0", "value" to "${-vs}").add("V1", "vsource", "in 0", *src)
            .add("U1", p.id.v, "IN$a+=in IN$a-=n OUT$a=out V+=vp V-=vn").add("R1", "resistor", "out n", "value" to rf).add("R2", "resistor", "n 0", "value" to rg).add("RL", "resistor", "out 0", "value" to "10k")
        val g = amp(arrayOf("value" to "0", "ac" to "1"), "9.9k", "100").run(".ac dec 50 10 100meg").gain("out")
        within("gain-bandwidth", 100 * g.crossings(100 / sqrt(2.0), false).first(), d.getValue("gbw"), 0.2) ?: run {
            val h = vs * 0.6; val t = h * 2 / d.getValue("sr")
            val w = amp(arrayOf("value" to "PULSE(${-h} $h $t 10n 10n ${8 * t} ${20 * t})"), "1", "1g").run(".tran ${4 * t}").wave("out")
            within("slew rate", h / (w.crossings(h / 2).first() - w.crossings(-h / 2).first()), d.getValue("sr"), 0.2)
        } ?: amp(arrayOf("value" to "$vs"), "9k", "1k").run(".op").v("out").let { if (it < vs && it > vs - 3.5) null else "output saturates at $it V with ±$vs V supplies" }
    }

    @Test fun `regulator output and dropout`() = check(lib.parts.values.filter { "vdo" in raw(it) }) { p ->
        val d = raw(p); val neg = p.name.startsWith("79") || p.name == "LM337"; val s = if (neg) -1 else 1; val g = p.terminals.last().v
        fun out(vin: Double, r: String) = abs(Build().add("V1", "vsource", "in 0", "value" to "${vin * s}").add("U1", p.id.v, "IN=in OUT=out $g=0").add("R1", "resistor", "out 0", "value" to r).run(".op").v("out"))
        val vo = d.getValue("vo"); val light = "${vo / (0.05 * d.getValue("ilim"))}"
        within("output", out(vo + 5, light), vo, 0.02) ?: within("output in dropout", out(vo + d.getValue("vdo") - 0.5, light), vo - 0.5, 0.08) ?: run {
            val i = out(vo + 5, "${vo / d.getValue("ilim") / 20}") / (vo / d.getValue("ilim") / 20); if (i < d.getValue("ilim") * 1.2) null else "delivers $i A into a near short"
        }
    }

    @Test fun `555 family frequency`() = check(listOf("NE555", "TLC555").map { lib[it] }) { p ->
        val o = Build().add("V1", "vsource", "vcc 0", "value" to "5").add("U1", p.id.v, "RST=vcc DIS=d THR=c TRIG=c VCC=vcc OUT=out CTRL=ct GND=0").add("R1", "resistor", "vcc d", "value" to "10k").add("R2", "resistor", "d c", "value" to "10k").add("C1", "capacitor", "c 0", "value" to "10n").add("C2", "capacitor", "ct 0", "value" to "10n").run(".tran 0 2.5m 0 1u uic")
        within("frequency", o.wave("out").frequency(1.5), 1.44 / (30e3 * 10e-9), 0.05)
    }

    @Test fun `displays drop their forward voltage in every segment`() = check(lib.parts.values.filter { it.category == "Displays" && "v2" in raw(it) }) { p -> val d = raw(p)
        p.shows.keys.firstNotNullOfOrNull { n -> val l = p.spice!!.lines.first { it.startsWith("d@_$n ") }.split(' '); val r = p.spice!!.lines.first { it.startsWith("r@_$n ") }.split(' '); val (a, k) = listOf(l[1], l[2], r[1], r[2]).filter { it[0] == '<' }.map { it.trim('<', '>') }.let { (x, y) -> if (l[1] == "<$x>") x to y else y to x }
            within("segment $n", Build().add("I1", "isource", "0 a", "value" to "20m").add("U1", p.id.v, p.terminals.joinToString(" ") { "${it.v}=" + when (it.v) { a -> "a"; k -> "0"; else -> "n_${it.v}" } }).run(".op").v("a"), d.getValue("v2") + 0.02, 0.03) } }
    @Test fun `a lamp takes its rated power, and ten times as much when cold`() = check(listOf(lib["lamp"])) { p -> val r = Build().add("V1", "vsource", "a 0", "value" to "PULSE(0 12 1m 1u 1u 5)").add("X1", p.id.v, "1=a 2=0").run(".tran 10u 1"); val i = r.flow("X1", "1"); println("lamp: ${i.at(1.1e-3)} A at first, ${i.at(0.9)} A later"); within("power", 12 * i.at(0.9), 3.0, 0.03) ?: if (i.at(1.1e-3) / i.at(0.9) in 6.0..16.0) null else "cold it draws ${i.at(1.1e-3)} A" }
    @Test fun `motors draw their figures free and held`() = check(listOf(lib["motor_dc"], lib["fan_dc"])) { p -> fun f(k: String) = Units.parse(p.fields.first { it.key == k }.default)!!.value
        fun amps(load: String) = Build().add("V1", "vsource", "a 0", "value" to "${f("value")}").add("X1", p.id.v, "1=a 2=0", "load" to load).run(".tran 10u 4").flow("X1", "1").at(3.9)
        return@check within("free", amps("0"), f("inone"), 0.05) ?: within("held", amps("1"), f("istall"), 0.1) }
    @Test fun `buzzers and speakers`() = check(listOf("buzzer_active", "buzzer_passive", "speaker", "piezo").map { lib[it] }) { p -> fun f(k: String) = Units.parse(p.fields.first { it.key == k }.default)!!.value
        if (p.id.v == "buzzer_active") return@check within("current", Build().add("V1", "vsource", "a 0", "value" to "5").add("X1", p.id.v, "1=a 2=0").run(".op").i("X1", "1"), 0.025, 0.05)
        // Driven by one ampere, the voltage is the impedance.
        val z = Build().add("I1", "isource", "0 a", "value" to "0", "ac" to "1").add("X1", p.id.v, "1=a 2=0").add("R9", "resistor", "a 0", "value" to "1g").run(".ac dec 200 20 20k"); val g = z.sig("ac").voltage("a")!!; val fr = z.plot("ac").sweep!!; val near = fr.indices.filter { fr[it] in f("fres") / 2..f("fres") * 2 }
        val peak = if (p.id.v == "piezo") near.minBy { g.mag(it) * fr[it] } else near.maxBy { g.mag(it) }; within("resonance", fr[peak], f("fres"), 0.2) ?: if (p.id.v == "piezo") within("reactance at 100 Hz", g.mag(fr.indices.first { fr[it] >= 100 }), 1 / (2 * PI * 100 * 20e-9 * 1.125), 0.05) else within("resistance", g.mag(0), f("value") * 0.85, 0.1) }
    @Test fun `relays pull in and drop out where they say`() = check(lib.parts.values.filter { it.group == "Relays" }) { p -> val coil = Units.parse(p.fields.first { it.key == "value" }.default)!!.value; val c = if (p.id.v.startsWith("relay_dpdt")) "2" else ""; val no = if (c == "2") "NO2" else "NO1"
        val w = Build().add("V1", "vsource", "a 0", "value" to "PWL(0 0 1 $coil 2 0)").add("V2", "vsource", "s 0", "value" to "1").add("K1", p.id.v, p.terminals.joinToString(" ") { "${it.v}=" + when (it.v) { "L1" -> "a"; "L2" -> "0"; "COM$c" -> "s"; no -> "o"; else -> "n_${it.v}" } }).add("R1", "resistor", "o 0", "value" to "1k").run(".tran 1m 2").wave("o")
        within("pull-in", w.crossings(0.5).first(), 0.7, 0.05) ?: within("drop-out", 2 - w.crossings(0.5, false).first(), 0.2, 0.15) }

    @Test fun `optocoupler transfer ratio`() = check(listOf("PC817" to 1.2, "4N25" to 0.5, "4N35" to 1.0).map { lib[it.first] }) { p ->
        val want = mapOf("PC817" to 1.2, "4N25" to 0.5, "4N35" to 1.0).getValue(p.name)
        within("CTR", Build().add("I1", "isource", "0 a", "value" to "10m").add("V1", "vsource", "c 0", "value" to "5").add("U1", p.id.v, "A=a K=0 C=c E=0").run(".op").i("U1", "C") / 0.01, want, 0.05)
    }

    @Test fun `thyristors latch and release`() = check(listOf("C106", "2N5060", "BT151", "TYN612", "BT136", "BTA16").map { lib[it] }) { p ->
        val tri = p.terminals.any { it.v == "MT2" }
        val o = Build().add("V1", "vsine", "ac 0", "value" to "25", "freq" to "50").add("R1", "resistor", "ac a", "value" to "50").add("V2", "vpulse", "gg 0", "value" to "10", "delay" to "3m", "width" to "0.2m", "period" to "10m", "rise" to "1u", "fall" to "1u").add("R2", "resistor", "gg g", "value" to "100")
            .add("Q1", p.id.v, if (tri) "MT2=a MT1=0 G=g" else "A=a K=0 G=g").run(".tran 0 40m 0 10u").wave("a")
        when { o.at(22e-3) < 10 -> "conducts before the gate pulse"; o.at(25e-3) > 3 -> "does not latch on"; !tri && o.at(35e-3) > -15 -> "conducts backwards"; tri && o.at(35e-3) < -3 -> "does not latch in the negative half"; else -> null }
    }

    private fun raws(maker: String) = lib.parts.values.filter { makers[it.id.v] == maker }
    companion object {
        private val files = listOf("basic", "discrete", "analog", "mixed", "logic", "io").mapNotNull { n -> bench.library.PartLibrary::class.java.getResourceAsStream("/library/$n.json")?.use { bench.library.PartLibrary.parse(it.readBytes().decodeToString()) } }.flatMap { it.parts }.associateBy { it.id }
        private fun up(id: String): List<bench.library.RawPart> = files.getValue(id).let { p -> listOf(p) + (p.base?.let(::up) ?: emptyList()) }
        val rawData = files.keys.associateWith { id -> up(id).asReversed().fold(emptyMap<String, Double>()) { m, p -> m + p.data } }
        val makers = files.filter { !it.value.abstract }.keys.associateWith { id -> up(id).firstNotNullOfOrNull { it.maker } }
    }
}
