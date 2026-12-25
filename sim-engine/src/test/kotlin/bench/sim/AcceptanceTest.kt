package bench.sim

import bench.model.*
import java.io.File
import kotlin.math.*
import kotlin.test.*

/** Section 14 of the brief: theory first, then desktop ngspice on the same deck. */
class AcceptanceTest {
    private fun near(want: Double, got: Double, rel: Double, what: String = "") = println("ACCEPT $what: wanted ${want.toFloat()}, got ${got.toFloat()}").also { assertTrue(abs(got - want) <= abs(want) * rel, "$what: wanted $want ± ${rel * 100} %, got $got") }

    private val rc = Build("RC").add("V1", "vsource", "in 0", "value" to "PULSE(0 1 0 1n 1n 1 2)", "ac" to "1").add("R1", "resistor", "in out", "value" to "1k").add("C1", "capacitor", "out 0", "value" to "1u")

    @Test fun `RC low-pass cutoff and step response`() {
        near(1 / (2 * PI * 1e3 * 1e-6), rc.run(".ac dec 200 1 100k").gain("out").crossings(1 / sqrt(2.0), false).single(), 0.01, "cutoff")
        near(1 - exp(-1.0), rc.run(".tran 5m").wave("out").at(1e-3), 0.01, "1 ms")
    }

    @Test fun `series RLC resonance and Q`() {
        val g = Build("RLC").add("V1", "vsource", "in 0", "value" to "0", "ac" to "1").add("R1", "resistor", "in a", "value" to "10").add("L1", "inductor", "a b", "value" to "1m", "rser" to "0").add("C1", "capacitor", "b 0", "value" to "1u")
            .run(".ac dec 2000 500 50k")
        val i = g.sig("ac").current("R1")!!; val f = g.plot("ac").sweep!!; val m = DoubleArray(i.size) { i.mag(it) }
        val f0 = f[m.indices.maxBy { m[it] }]; val w = Build.Wave(f, m)
        near(5032.9, f0, 0.01, "resonance"); near(3.162, f0 / (w.crossings(m.max() / sqrt(2.0), false).last() - w.crossings(m.max() / sqrt(2.0)).first()), 0.02, "Q")
    }

    @Test fun `555 astable`() {
        val o = Build("555").add("V1", "vsource", "vcc 0", "value" to "9").add("U1", "NE555", "RST=vcc DIS=d THR=c TRIG=c VCC=vcc OUT=out CTRL=ct GND=0").add("R1", "resistor", "vcc d", "value" to "1k").add("R2", "resistor", "d c", "value" to "10k")
            .add("C1", "capacitor", "c 0", "value" to "10u").add("C2", "capacitor", "ct 0", "value" to "10n").run(".tran 0 1.2 0 0.2m uic")
        near(1.44 / (21e3 * 10e-6), o.wave("out").frequency(4.0), 0.05, "frequency")
    }

    @Test fun `bridge rectifier peak`() {
        val o = Build("bridge").add("V1", "vsine", "a b", "value" to "{12*sqrt(2)}", "freq" to "50").add("BR1", "W04", "AC1=a AC2=b +=out -=0").add("C1", "capacitor_electrolytic", "out 0", "value" to "1000u").add("R1", "resistor", "out 0", "value" to "10k").run(".tran 100m")
        val peak = o.wave("out").y.max(); println("ACCEPT peak $peak"); assertTrue(peak in 15.2..15.9, "peak $peak")
    }

    /** An independent, older ngspice from Ubuntu must agree on a deck using only standard parts. */
    @Test fun `matches desktop ngspice`() {
        if (!File("/usr/bin/ngspice").exists()) return
        val b = Build("diff").add("V1", "vsource", "in 0", "value" to "SINE(0 0.05 1k)").add("V2", "vsource", "vcc 0", "value" to "12").add("R1", "resistor", "vcc b", "value" to "47k").add("R2", "resistor", "b 0", "value" to "10k").add("C1", "capacitor", "in b", "value" to "10u")
            .add("R3", "resistor", "vcc c", "value" to "4k7").add("R4", "resistor", "e 0", "value" to "1k").add("Q1", "2N3904", "C=c B=b E=e").add("L1", "inductor", "c x", "value" to "1m").add("R5", "resistor", "x 0", "value" to "100k")
        val ours = b.run(".op"); val f = File.createTempFile("deck", ".cir")
        f.writeText(ours.result.deck.dropLast(1).joinToString("\n") + "\n.control\nop\nprint v(c) v(e) v(b)\ntran 1u 2m 0 1u\nmeas tran pk max v(c)\nmeas tran mn min v(c)\n.endc\n.end\n")
        val out = ProcessBuilder("/usr/bin/ngspice", "-b", f.path).redirectErrorStream(true).start().inputStream.bufferedReader().readText()
        fun theirs(k: String) = Regex("""(?m)^${Regex.escape(k)}\s*=\s*(\S+)""").find(out)?.groupValues?.get(1)?.toDouble() ?: fail("$k not in:\n$out")
        for (n in listOf("c", "e", "b")) near(theirs("v($n)"), ours.v(n), 0.001, n)
        val t = b.run(".tran 1u 2m 0 1u").wave("c"); near(theirs("pk"), t.y.max(), 0.001, "peak"); near(theirs("mn"), t.y.min(), 0.001, "low")
    }
}

class FormulaTest {
    @Test fun `braces in formulas keep their meaning`() {
        // 12/{a+b} must be 12/3, and 12-{n} with n = -1 must be 13. ngspice alone gives 14 and an error.
        val o = Build().text(".param a=1 b=2 n=-1").add("B1", "bv", "x 0", "value" to "12/{a+b}").add("B2", "bv", "y 0", "value" to "12-{n}").add("R1", "resistor", "x 0").add("R2", "resistor", "y 0").run(".op")
        assertEquals(4.0, o.v("x"), 1e-9); assertEquals(13.0, o.v("y"), 1e-9)
        val m = ImportedModel("a.lib", ".subckt div p g\nb1 p g v=12/{a+b}\n.param a=1 b=2\n.ends")
        val s = Build().add("X1", "resistor", "z 0", model = ModelRef("div", listOf(TerminalId("1"), TerminalId("2")))).add("R1", "resistor", "z 0"); s.models += m
        assertEquals(4.0, s.run(".op").v("z"), 1e-9)
    }
}

class ErrorsTest {
    private fun problem(b: Build, cmd: String = ".op"): Problem { val r = Build.sim.simulate(b.project(), cmd); assertFalse(r.ok, "should have failed"); return r.problems.last() }
    private val r1k = arrayOf("value" to "1k")

    @Test fun `mistakes are explained and point at the culprit`() {
        val loop = problem(Build().add("V1", "vsource", "a 0", "value" to "5").add("V2", "vsource", "a 0", "value" to "9").add("R1", "resistor", "a 0", *r1k))
        assertTrue(loop.blame in setOf("V1", "V2", "R1"), "$loop")
        assertContains(problem(Build().add("B1", "bv", "x 0", "value" to "V(nope)*2").add("R1", "resistor", "x 0", *r1k)).what, "nope")
        assertContains(problem(Build().add("R1", "resistor", "x 0", "value" to "{undefd}")).what, "undefd")
        assertContains(problem(Build().add("R1", "resistor", "x 0", *r1k), ".dc V9 0 5 1").what, "V9", ignoreCase = true)
        assertContains(problem(Build().add("R1", "resistor", "x 0", *r1k), ".tran").fix, ".tran")
        assertContains(problem(Build().add("R1", "resistor", "x 0", model = ModelRef("XYZ", emptyList()))).what, "XYZ")
    }

    @Test fun `project text cannot run engine scripts or open files`() {
        val b = Build().add("V1", "vsource", "x 0", "value" to "1").add("R1", "resistor", "x 0", *r1k).text(".control\nshell touch /tmp/bench-pwned\n.endc", ".include /etc/passwd")
        val r = Build.sim.simulate(b.project(), ".op")
        assertFalse(File("/tmp/bench-pwned").exists()); assertTrue(r.problems.isNotEmpty()); assertTrue(r.deck.none { "shell" in it || "passwd" in it })
    }
}

class SweepsTest {
    private fun divider() = Build().add("V1", "vsource", "in 0", "value" to "10").add("R1", "resistor", "in out", "value" to "{Rx}", tol = 0.05).add("R2", "resistor", "out 0", "value" to "1k", tol = 0.05).text(".param Rx=1k")
    private fun out(o: Build.Out, i: Int) = Signals(o.project, Build.lib, o.result.runs[i].plots[0]).voltage("out")!!.re[0]

    @Test fun `step, worst case and Monte Carlo`() {
        val s = divider().text(".step param Rx list 1k 3k 9k").run(".op")
        assertEquals(listOf(5.0, 2.5, 1.0), (0..2).map { (out(s, it) * 1e6).roundToLong() / 1e6 }); assertContains(s.result.runs[1].label, "3k", ignoreCase = true)
        val w = divider().run(".op", Spread.WorstCase); assertEquals(5, w.result.runs.size)
        assertEquals(10 * 1.05 / 2.0, (0..4).maxOf { out(w, it) }, 1e-6)
        val a = divider().run(".op", Spread.MonteCarlo(40, 7)); val b = divider().run(".op", Spread.MonteCarlo(40, 7))
        val v = (0 until 40).map { out(a, it) }; assertEquals(v, (0 until 40).map { out(b, it) }, "same seed, same runs")
        assertTrue(v.min() > 4.75 && v.max() < 5.25 && v.max() - v.min() > 0.05, "$v")
    }

    @Test fun `measurements, currents and power`() {
        val o = Build().add("V1", "vsource", "in 0", "value" to "SINE(0 10 50)").add("R1", "resistor", "in 0", "value" to "100").text(".meas tran vrms RMS V(in) FROM 0 TO 20m", ".meas tran bad WHEN V(in)=99").run(".tran 20m")
        assertEquals(10 / sqrt(2.0), o.result.runs[0].measured["vrms"]!!, 0.01); assertNull(o.result.runs[0].measured["bad"])
        val s = o.sig("tran"); val p = s.power("R1")!!.re; val pv = s.power("V1")!!.re; val i = p.indices.maxBy { p[it] }
        assertEquals(1.0, p[i], 0.01); assertEquals(-p[i], pv[i], 1e-6, "the source gives what the resistor takes")
        assertEquals(0.1, s.current("R1")!!.re.max(), 0.001)
    }

    @Test fun `measurement language and trace calculator`() {
        val b = Build().add("V1", "vsource", "in 0", "value" to "SINE(0 10 50)").add("R1", "resistor", "in out", "value" to "1k").add("R2", "resistor", "out 0", "value" to "1k")
        b.text(".meas t1 WHEN V(in)=5 RISE=2", ".meas dt TRIG V(in)=0 FALL=1 TARG V(in) VAL=0 FALL=2", ".meas f PARAM 1/dt", ".meas pw AVG V(in)*-I(V1) FROM 0 TO 40m", ".meas p FIND V(in,out) AT=5m", ".meas lastup WHEN V(in)=0 CROSS=LAST", ".meas c INTEG I(R1) FROM=0 TO=10m")
        val m = b.run(".tran 0 41m 0 10u").result.runs[0].measured
        fun eq(k: String, want: Double, tol: Double) = assertEquals(want, m[k]!!, tol, k)
        eq("t1", 0.02 + 1.0 / 600, 2e-6); eq("dt", 0.02, 1e-6); eq("f", 50.0, 0.01); eq("pw", 0.025, 1e-5); eq("p", 5.0, 1e-3); eq("lastup", 0.04, 1e-6); eq("c", 5e-3 * 2 / PI * 0.01, 1e-8)
        assertFailsWith<ExprException> { Trace.eval("V(in)+", b.run(".tran 1m").sig("tran")) }
    }

    @Test fun `spectrum, THD and WAV`() {
        // A square wave's third harmonic is a third of its first, and its THD over 9 harmonics is 42.9 %.
        val o = Build().add("V1", "vpulse", "a 0", "value" to "1", "low" to "-1", "width" to "0.5m", "period" to "1m", "rise" to "10n", "fall" to "10n").add("R1", "resistor", "a 0").run(".tran 0 8m 0 2u")
        val w = o.wave("a"); val h = Fourier.harmonics(w.x, w.y, 1000.0)!!
        assertEquals(4 / PI, h.amps[0], 2e-3); assertEquals(h.amps[0] / 3, h.amps[2], 2e-3); assertEquals(0.4289, h.thd, 2e-3)
        for (win in Fourier.Window.entries) { val s = Fourier.spectrum(w.x, w.y, win); assertEquals(4 / PI, s.amp[s.freq.indices.minBy { abs(s.freq[it] - 1000) }], 0.01, win.label) }
        val a = Wav.read(Wav.write(w.x, w.y, 8000)); assertEquals(8000, a.rate); assertEquals(64, a.samples.size); assertEquals(1.0, a.samples[1], 1e-3)
        assertFailsWith<IllegalArgumentException> { Wav.read(ByteArray(100)) }
        val played = Build().add("V1", "vpwl", "a 0", "value" to Wav.toPwl(a, 2.0)).add("R1", "resistor", "a 0").run(".tran 5m"); assertEquals(2.0, played.wave("a").at(1.0 / 8000), 1e-3)
    }

    @Test fun `loop gain with loading matches theory`() {
        // Ideal amplifier A = 1000/(1+s/ω) with 1 kΩ output resistance driving a 9k/1k divider. Loaded loop gain at DC = 1000·1k/(1k+9k+1k) = 90.9.
        val o = Build().add("V1", "vsource", "in 0", "value" to "0").add("E1", "vcvs", "+=x -=0 C+=in C-=fb", "value" to "1000").add("Rp", "resistor", "x y", "value" to "1k").add("Cp", "capacitor", "y 0", "value" to "159.155n")
            .add("E2", "vcvs", "+=z -=0 C+=y C-=0", "value" to "1").add("Ro", "resistor", "z out", "value" to "1k").add("LP1", "loopprobe", "OUT=out IN=q").add("R1", "resistor", "q fb", "value" to "9k").add("R2", "resistor", "fb 0", "value" to "1k").run(".loop dec 50 1 1meg")
        val m = LoopGain.margins(o.plot("ac")); val g = o.plot("ac")["loopgain"]!!
        assertEquals(1000 / 11.0, g.mag(0), 0.1); assertEquals(1000.0 * 1000 / 11, m.crossover!!, 1500.0); assertEquals(90.6, m.phaseMargin!!, 1.0)
    }

    @Test fun `other analyses`() {
        val dc = Build().add("V1", "vsource", "in 0", "value" to "0").add("R1", "resistor", "in a", "value" to "1k").add("D1", "1N4148", "A=a K=0").run(".dc V1 0 5 0.1")
        assertTrue(dc.sig("dc").voltage("a")!!.re.last() in 0.6..0.8)
        val rc = Build().add("V1", "vsource", "in 0", "value" to "1", "ac" to "1").add("R1", "resistor", "in out", "value" to "1k").add("C1", "capacitor", "out 0", "value" to "1n")
        // Total noise of an RC filter is sqrt(kT/C) whatever the resistor.
        val n = rc.run(".noise V(out) V1 dec 20 1 1g"); val total = n.result.runs[0].plots.flatMap { it.vectors.entries }.first { it.key == "onoise_total" }.value.re[0]
        assertEquals(sqrt(1.380649e-23 * 300.15 / 1e-9), total, 1e-7)
        val tf = rc.run(".tf V(out) V1").result.runs[0].plots[0].vectors; assertEquals(1.0, tf.getValue("transfer_function").re[0], 1e-6)
        val pz = rc.run(".pz in 0 out 0 vol pz").result.runs[0].plots[0].vectors; assertEquals(-1e6, pz.entries.first { it.key.startsWith("pole") }.value.re[0], 1e3)
        assertTrue(rc.run(".sens V(out)").result.runs[0].plots[0].vectors.isNotEmpty())
    }
}
