package bench.sim

import kotlin.math.*
import kotlin.test.*

/** Each switching, timing and mixed-signal chip works in the circuit its datasheet shows for it. */
class ChipsTest {
    private fun near(want: Double, got: Double, rel: Double, what: String) = assertTrue(abs(got - want) <= abs(want) * rel, "$what: $got, expected $want")
    private fun Build.v(ref: String, at: String, value: String) = add(ref, "vsource", at, "value" to value)
    private fun Build.r(ref: String, at: String, value: String) = add(ref, "resistor", at, "value" to value)
    private fun Build.c(ref: String, at: String, value: String, ic: String = "0") = add(ref, "capacitor", at, "value" to value, "ic" to ic)
    private fun Build.l(ref: String, at: String, value: String) = add(ref, "inductor", at, "value" to value, "rser" to "50m")
    private fun Build.Wave.mean(): Double { var s = 0.0; for (i in 1 until x.size) s += (x[i] - x[i - 1]) * (y[i] + y[i - 1]) / 2; return s / (x.last() - x.first()) }
    private fun Build.Wave.swing() = y.max() - y.min()

    // Switching regulators
    private fun buck(id: String, top: String?, vin: String = "12", load: String = "5") = Build(id).v("V1", "in 0", vin).add("U1", id, "VIN=in ON/OFF=0 OUT=sw GND=0 FB=${if (top == null) "out" else "fb"}").add("D1", "1N5822", "A=0 K=sw")
        .l("L1", "sw out", "68u").c("C1", "out 0", "220u").r("RL", "out 0", load).also { if (top != null) it.r("R1", "out fb", top).r("R2", "fb 0", "1k") }.run(".tran 4m").wave("out").after(3e-3)
    @Test fun `LM2596 steps down`() { near(5.0, buck("LM2596-5.0", null).mean(), 0.03, "5 V version"); near(3.3, buck("LM2596-3.3", null).mean(), 0.03, "3.3 V version")
        near(1.23 * 4.9, buck("LM2596-ADJ", "3.9k").mean(), 0.03, "adjustable"); assertTrue(buck("LM2596-5.0", null).swing() < 0.15) }
    @Test fun `LM2596 limits its current and switches off`() {
        val i = buck("LM2596-5.0", null, load = "0.2").mean() / 0.2; assertTrue(i in 3.0..5.5, "delivers $i A into a near short")
        assertTrue(Build().v("V1", "in 0", "12").add("U1", "LM2596-5.0", "VIN=in ON/OFF=in OUT=sw GND=0 FB=out").add("D1", "1N5822", "A=0 K=sw").l("L1", "sw out", "68u").c("C1", "out 0", "100u").r("RL", "out 0", "5").run(".tran 1m").wave("out").y.max() < 0.1) }
    @Test fun `LM2577 steps up`() = near(12.0, Build("LM2577").v("V1", "in 0", "5").l("L1", "in sw", "100u").add("U1", "LM2577-ADJ", "VIN=in COMP=cp SWITCH=sw FB=fb GND=0").add("D1", "1N5822", "A=sw K=out").c("C1", "out 0", "680u")
        .r("R1", "out fb", "17.4k").r("R2", "fb 0", "2k").r("RL", "out 0", "30").r("R3", "cp x", "2.2k").c("C2", "x 0", "330n").run(".tran 30m").wave("out").after(25e-3).mean(), 0.03, "output")
    @Test fun `MT3608 steps up`() = near(12.0, Build("MT3608").v("V1", "in 0", "5").l("L1", "in sw", "22u").add("U1", "MT3608", "IN=in EN=in GND=0 SW=sw FB=fb").add("D1", "1N5822", "A=sw K=out").c("C1", "out 0", "22u")
        .r("R1", "out fb", "19k").r("R2", "fb 0", "1k").r("RL", "out 0", "60").run(".tran 4m").wave("out").after(3e-3).mean(), 0.03, "output")
    @Test fun `MC34063 steps down and up`() {
        near(5.0, Build("MC34063 buck").v("V1", "in 0", "15").r("RS", "in s", "0.33").add("U1", "MC34063", "VCC=in IPK=s DRC=s SWC=s SWE=sw FB=fb CT=ct GND=0").c("CT", "ct 0", "470p").add("D1", "1N5819", "A=0 K=sw").l("L1", "sw out", "220u").c("C1", "out 0", "100u")
            .r("R1", "out fb", "3.6k").r("R2", "fb 0", "1.2k").r("RL", "out 0", "20").run(".tran 6m").wave("out").after(4e-3).mean(), 0.04, "step-down")
        near(28.0, Build("MC34063 boost").v("V1", "in 0", "12").r("RS", "in s", "0.22").l("L1", "s sw", "170u").add("U1", "MC34063", "VCC=in IPK=s DRC=d SWC=sw SWE=0 FB=fb CT=ct GND=0").r("RD", "s d", "180").c("CT", "ct 0", "1.5n").add("D1", "1N5819", "A=sw K=out").c("C1", "out 0", "100u")
            .r("R1", "out fb", "47k").r("R2", "fb 0", "2.2k").r("RL", "out 0", "280").run(".tran 15m").wave("out").after(12e-3).mean(), 0.05, "step-up") }

    // PWM controllers
    @Test fun `UC3842 clock, reference and current limit`() {
        fun chip(sense: String) = Build("UC3842").v("V1", "vcc 0", "PULSE(0 18 0 10u 10u 1 2)").add("U1", "UC3842", "VCC=vcc VFB=0 COMP=cp RT/CT=ct VREF=ref OUT=out ISENSE=is GND=0").r("RT", "ref ct", "10k").c("CT", "ct 0", "4.7n").c("CR", "ref 0", "100n").c("CG", "out 0", "1n").v("V2", "is 0", sense)
        val o = chip("0").run(".tran 2m"); near(5.0, o.wave("ref").after(1e-3).mean(), 0.01, "VREF"); near(1.72 / (10e3 * 4.7e-9), o.wave("out").after(5e-4).frequency(5.0), 0.06, "frequency")
        assertTrue(o.wave("out").after(5e-4).mean() > 10, "should run at nearly full duty"); assertTrue(chip("1.2").run(".tran 1m").wave("out").after(5e-4).mean() < 3, "current limit should cut the pulses short") }
    @Test fun `TL494 frequency, duty and push-pull`() {
        fun chip(oc: String, dt: String) = Build("TL494").v("V1", "vcc 0", "12").add("U1", "TL494", "1IN+=0 1IN-=ref 2IN+=0 2IN-=ref FB=nc DTC=dt CT=ct RT=rt VCC=vcc REF=ref OUTCTRL=$oc C1=vcc E1=a C2=vcc E2=b GND=0").r("RT", "rt 0", "10k").c("CT", "ct 0", "10n").r("RA", "a 0", "1k").r("RB", "b 0", "1k").v("V2", "dt 0", dt).run(".tran 2m")
        val s = chip("0", "0"); near(1.1 / (10e3 * 10e-9), s.wave("a").after(3e-4).frequency(5.0), 0.08, "frequency"); assertTrue(s.wave("a").after(3e-4).mean() > 9.5)
        val p = chip("ref", "1.5"); near(0.55 / (10e3 * 10e-9), p.wave("a").after(3e-4).frequency(5.0), 0.08, "push-pull frequency")
        val a = p.wave("a"); val b = p.wave("b"); assertTrue(a.x.indices.none { a.x[it] > 1e-4 && a.y[it] > 5 && b.y[it] > 5 }, "both outputs on together") }
    @Test fun `SG3525 frequency and soft start`() {
        val o = Build("SG3525").v("V1", "vcc 0", "PULSE(0 12 0 1u 1u 1 2)").add("U1", "SG3525", "INV=cp NI=n COMP=cp SS=ss SHDN=0 CT=ct RT=rt DISCH=ct VCC=vcc VC=vcc VREF=ref OUTA=a OUTB=b OSC=nc SYNC=nc GND=0").r("RT", "rt 0", "10k").c("CT", "ct 0", "10n").r("R1", "ref n", "10k").r("R2", "n 0", "10k").c("CS", "ss 0", "10n").c("CA", "a 0", "1n").c("CB", "b 0", "1n").run(".tran 3m")
        near(0.5 / (10e-9 * 0.7 * 10e3), o.wave("a").after(1.5e-3).frequency(5.0), 0.1, "frequency of one output"); near(5.1, o.wave("ref").after(1e-3).mean(), 0.01, "VREF")
        val duty = o.wave("a").after(1.5e-3).mean() / 10.8; assertTrue(duty in 0.25..0.42, "duty $duty"); assertTrue(o.wave("a").let { w -> w.x.indices.none { w.x[it] < 1e-4 && w.y[it] > 5 } }, "soft start should hold the outputs off") }
    @Test fun `TP4056 charges a cell`() {
        fun at(v: String) = Build("TP4056").v("V1", "vcc 0", "5").add("U1", "TP4056", "VCC=vcc CE=vcc PROG=p TEMP=0 BAT=b CHRG=c STDBY=s GND=0").r("RP", "p 0", "1.2k").r("RC", "vcc c", "1k").r("RS", "vcc s", "1k").v("VB", "x 0", v).r("RB", "b x", "10m").run(".tran 1m")
        fun amps(o: Build.Out) = (o.wave("b").y.last() - o.wave("x").y.last()) / 0.01
        val mid = at("3.7"); near(1.0, amps(mid), 0.03, "charge current"); assertTrue(mid.wave("c").y.last() < 1 && mid.wave("s").y.last() > 4); near(0.1, amps(at("2.5")), 0.1, "trickle current")
        val full = at("4.2"); assertTrue(amps(full) < 0.01 && full.wave("s").y.last() < 1 && full.wave("c").y.last() > 4, "full cell: ${amps(full)} A") }

    // Oscillators
    @Test fun `ICL8038 frequency and shapes`() {
        val o = Build("ICL8038").v("V1", "p 0", "10").v("V2", "n 0", "-10").add("U1", "ICL8038", "V+=p V-=n RA=a RB=b FMBIAS=fm FMIN=fm CAP=c SINE=s TRI=t SQ=q SINADJ=nc SINADJ2=nc").r("RA", "p a", "10k").r("RB", "p b", "10k").c("C1", "c n", "10n").r("RL", "p q", "10k").run(".tran 0 3m 0 1u")
        near(0.33 / (10e3 * 10e-9), o.wave("s").after(1e-3).frequency(0.0), 0.06, "frequency"); near(0.22 * 20, o.wave("s").after(1e-3).swing(), 0.05, "sine height"); near(0.33 * 20, o.wave("t").after(1e-3).swing(), 0.05, "triangle height"); assertTrue(o.wave("q").after(1e-3).swing() > 18) }
    @Test fun `XR2206 frequency and FSK`() {
        fun f(fsk: String) = Build("XR2206").v("V1", "vcc 0", "12").add("U1", "XR2206", "VCC=vcc GND=0 AMSI=0 TC1=a TC2=b TR1=r1 TR2=r2 FSKI=$fsk BIAS=bi MO=mo STO=out SYNCO=sy WAVEA1=w1 WAVEA2=w2 SYMA1=nc SYMA2=nc").c("C1", "a b", "10n").r("R1", "r1 0", "10k").r("R2", "r2 0", "20k").r("RW", "w1 w2", "200").r("RM", "mo bi", "50k").c("CB", "bi 0", "100n").r("RS", "vcc sy", "10k").run(".tran 0 3m 0 1u UIC").wave("out").after(1e-3)
        near(10e3, f("vcc").let { it.frequency((it.y.max() + it.y.min()) / 2) }, 0.05, "with R1"); near(5e3, f("0").let { it.frequency((it.y.max() + it.y.min()) / 2) }, 0.05, "with R2"); near(6.0, f("vcc").swing(), 0.1, "60 mV per kilohm, both ways") }
    @Test fun `CD4046 oscillates and locks`() {
        fun chip(ctl: Build.() -> Unit) = Build("CD4046").v("V1", "vdd 0", "10").add("U1", "CD4046", "VDD=vdd VSS=0 INH=0 C1A=a C1B=b R1=r1 R2=nc VCOOUT=vco COMPIN=vco VCOIN=vc SIGIN=sig PC1OUT=nc PC2OUT=pd PP=nc SFOUT=nc ZENER=nc").c("C1", "a b", "1n").r("R1", "r1 0", "10k").apply(ctl)
        fun open(v: String) = chip { v("V2", "vc 0", v); r("RS", "sig 0", "1k") }.run(".tran 400u").wave("vco").after(5e-5).frequency(5.0)
        near(2.0, open("8") / open("4"), 0.1, "frequency follows the control voltage")
        val want = open("5"); val lock = chip { v("V3", "sig 0", "PULSE(0 10 0 20n 20n ${0.5 / want} ${1 / want})"); r("RF", "pd vc", "10k"); r("RZ", "vc z", "1k"); c("CF", "z 0", "22n") }.run(".tran 4m UIC").wave("vco").after(3e-3)
        near(want, lock.frequency(5.0), 0.005, "locked frequency") }
    @Test fun `CD4047 astable and one-shot`() {
        fun chip(pins: String) = Build("CD4047").v("V1", "vdd 0", "10").add("U1", "CD4047", "VDD=vdd VSS=0 C=c R=r RC=x RETRIG=0 RESET=rs $pins").v("V2", "rs 0", "PULSE(10 0 5u 10n 10n 1 2)").c("C1", "c x", "10n").r("R1", "r x", "10k")
        near(1 / (4.4 * 10e3 * 10e-9), chip("AST=vdd NAST=vdd PTRIG=0 NTRIG=0 Q=q NQ=nq OSC=o").run(".tran 6m").wave("q").after(1e-3).frequency(5.0), 0.06, "astable frequency")
        val q = chip("AST=0 NAST=vdd PTRIG=t NTRIG=0 Q=q NQ=nq OSC=o").v("V3", "t 0", "PULSE(0 10 100u 10n 10n 10u 1)").run(".tran 1.5m").wave("q").after(50e-6); assertEquals(1, q.crossings(5.0).size)
        near(2.48e-4, q.crossings(5.0, false).first() - q.crossings(5.0).first(), 0.08, "pulse") }
    @Test fun `CD4538 pulse width`() {
        val q = Build("CD4538").v("V1", "vdd 0", "5").add("U1", "CD4538", "VDD=vdd VSS=0 1+TR=t 1-TR=vdd 1NRST=rs 1Q=q 1NQ=nq 1RCX=x 1CX=0 2+TR=0 2-TR=vdd 2NRST=vdd 2Q=nc 2NQ=nc 2RCX=y 2CX=0").v("V2", "rs 0", "PULSE(0 5 20u 10n 10n 1 2)").r("R1", "vdd x", "100k").c("C1", "x 0", "10n").r("R2", "vdd y", "100k").c("C2", "y 0", "10n").v("V3", "t 0", "PULSE(0 5 100u 10n 10n 10u 3m)").run(".tran 6m").wave("q").after(50e-6)
        assertEquals(2, q.crossings(2.5).size); near(1e-3, q.crossings(2.5, false).first() - q.crossings(2.5).first(), 0.05, "pulse") }
    @Test fun `LM567 hears only its own tone`() {
        val f0 = 1 / (1.1 * 10e3 * 10e-9)
        fun out(f: Double) = Build("LM567").v("V1", "vcc 0", "5").add("U1", "LM567", "V+=vcc GND=0 IN=in RT=rt CT=ct OUT=out OFLT=of LFLT=lf").r("R1", "rt ct", "10k").c("C1", "ct 0", "10n").c("C2", "lf 0", "100n").c("C3", "of 0", "220n").r("RL", "vcc out", "10k").add("V2", "vsine", "in 0", "value" to "0.15", "freq" to "$f").run(".tran 15m").wave("out").after(10e-3).mean()
        assertTrue(out(f0) < 1, "own tone"); assertTrue(out(f0 * 1.4) > 4, "a higher tone"); assertTrue(out(f0 * 0.6) > 4, "a lower tone") }

    // Audio, converters, drivers
    @Test fun `PAM8403 gain`() = near(2 * 142.0 / 38, Build("PAM8403").v("V1", "vdd 0", "5").add("U1", "PAM8403", "VDD=vdd PVDD=vdd GND=0 PGND=0 MUTE=vdd SHDN=vdd VREF=vr INL=a INR=nc OUTL+=op OUTL-=on OUTR+=nc OUTR-=nc").add("V2", "vsine", "in 0", "value" to "0.2", "freq" to "1k").c("C1", "in b", "10u").r("R1", "b a", "20k").c("CV", "vr 0", "1u").r("RL", "op on", "4").run(".tran 20m")
        .let { it.wave("op").after(15e-3).swing() + it.wave("on").after(15e-3).swing() } / 0.4, 0.1, "gain")
    @Test fun `DAC0808 current follows the code`() { for (code in listOf(0, 1, 100, 128, 255)) {
        val b = Build("DAC0808").v("V1", "vcc 0", "5").v("V2", "vee 0", "-15").v("V3", "ref 0", "10").r("R1", "ref rp", "5k").r("RL", "io 0", "1k").c("CC", "co vee", "100n"); (0..7).forEach { b.v("B$it", "a$it 0", if (code shr (7 - it) and 1 == 1) "5" else "0") }
        assertEquals(-2.0 * code / 256, b.add("U1", "DAC0808", (0..7).joinToString(" ") { "A${it + 1}=a$it" } + " VCC=vcc VREF+=rp VREF-=0 IO=io COMP=co VEE=vee GND=0").run(".op").v("io"), 0.01) } }
    @Test fun `ADC0804 converts`() { for (v in listOf(0.0, 1.234, 3.5, 5.0)) {
        val b = Build("ADC0804 $v").v("V1", "vcc 0", "5").add("U1", "ADC0804", "VCC=vcc VIN+=in VIN-=0 VREF/2=nc CLKIN=ck CLKR=cr NCS=0 NRD=rd NWR=wr AGND=0 DGND=0 NINTR=ir " + (0..7).joinToString(" ") { "DB$it=d$it" }).v("V2", "in 0", "$v").r("R1", "cr ck", "10k").c("C1", "ck 0", "150p").v("V3", "wr 0", "PULSE(5 0 5u 10n 10n 2u 1)").v("V4", "rd 0", "PULSE(5 0 200u 10n 10n 50u 1)")
        (0..7).forEach { b.r("R${it + 10}", "d$it 0", "100k") }; val o = b.run(".tran 300u")
        assertEquals((v / 5 * 256).roundToInt().coerceAtMost(255), (0..7).sumOf { if (o.wave("d$it").at(230e-6) > 2.5) 1 shl it else 0 }, "code at $v V")
        assertTrue(o.wave("ir").at(50e-6) > 4 && o.wave("ir").at(195e-6) < 0.5 && o.wave("ir").at(240e-6) > 4, "INTR"); assertTrue(o.wave("d7").at(190e-6) < 0.5, "outputs should be off until read") } }
    @Test fun `TB6612FNG turns the motor both ways`() {
        fun m(a: String, b: String, pwm: String = "5") = Build("TB6612").v("V1", "vm 0", "12").v("V2", "vcc 0", "5").v("VA", "a 0", a).v("VB", "b 0", b).v("VP", "p 0", pwm).add("U1", "TB6612FNG", "VM=vm VCC=vcc STBY=vcc AIN1=a AIN2=b PWMA=p BIN1=0 BIN2=0 PWMB=0 AO1=x AO2=y BO1=nc BO2=nc GND=0 PGND=0").r("RM", "x y", "24").run(".op").let { it.v("x") - it.v("y") }
        near(12 * 24 / 24.5, m("5", "0"), 0.02, "forward"); near(-12 * 24 / 24.5, m("0", "5"), 0.02, "reverse"); assertTrue(abs(m("5", "0", "0")) < 0.01 && abs(m("0", "0")) < 0.01) }
    @Test fun `A4988 steps the coils`() {
        fun run(ms: String) = Build("A4988").v("V1", "vm 0", "12").v("V2", "vdd 0", "5").add("U1", "A4988", "VMOT=vm GND=0 GND2=0 VDD=vdd NEN=0 MS1=$ms MS2=$ms MS3=$ms NRST=rs NSLP=vdd STEP=st DIR=vdd 1A=a 1B=b 2A=c 2B=d", "value" to "0.5").v("V3", "rs 0", "PULSE(0 5 20u 10n 10n 1 2)").v("V4", "st 0", "PULSE(0 5 100u 10n 10n 50u 100u)").r("R1", "a b", "5").r("R2", "c d", "5").run(".tran 0 2.5m 0 2u")
        fun amps(o: Build.Out, t: Double) = ((o.wave("a").at(t) - o.wave("b").at(t)) / 5) to ((o.wave("c").at(t) - o.wave("d").at(t)) / 5)
        val full = run("0"); val seen = (0..4).map { amps(full, 90e-6 + it * 100e-6) }.map { (a, b) -> (a > 0) to (b > 0) }; assertEquals(listOf(true to true, false to true, false to false, true to false, true to true), seen); near(0.5 * sqrt(0.5), amps(full, 90e-6).first, 0.05, "coil current")
        val micro = run("vdd"); val (a, b) = amps(micro, 90e-6 + 8 * 100e-6); assertTrue(abs(a) < 0.03, "after 8 of 16 microsteps coil 1 is off, got $a"); near(0.5, b, 0.05, "coil 2") }
    @Test fun `IR2110 lifts the high side`() {
        val o = Build("IR2110").v("V1", "vcc 0", "12").v("V2", "vdd 0", "5").v("VH", "hv 0", "100").add("U1", "IR2110", "HIN=h LIN=l SD=0 VDD=vdd VSS=0 VB=vb HO=ho VS=sw VCC=vcc LO=lo COM=0").add("D1", "UF4007", "A=vcc K=vb").c("CB", "vb sw", "100n").r("RG1", "ho g1", "10").r("RG2", "lo g2", "10")
            .add("Q1", "IRF540N", "D=hv G=g1 S=sw").add("Q2", "IRF540N", "D=sw G=g2 S=0").r("RL", "sw 0", "100").v("V3", "l 0", "PULSE(5 0 9u 10n 10n 11u 20u)").v("V4", "h 0", "PULSE(0 5 10u 10n 10n 9u 20u)").run(".tran 100u")
        assertTrue(o.wave("sw").at(95e-6) > 95, "high side should pull to 100 V, got ${o.wave("sw").at(95e-6)}"); assertTrue(o.wave("sw").at(85e-6) < 1); near(11.5, o.wave("ho").at(95e-6) - o.wave("sw").at(95e-6), 0.1, "gate drive above the switch node") }

    // Logic blocks
    @Test fun `logic blocks count, toggle and store`() {
        fun chip(id: String, pins: String, more: Build.() -> Unit = {}) = Build(id).v("V1", "vcc 0", "5").add("U1", id, "$pins VCC=vcc GND=0").v("V2", "ck 0", "PULSE(0 5 10u 10n 10n 5u 10u)").v("V3", "rs 0", "PULSE(5 0 5u 10n 10n 1 2)").apply(more).run(".tran 215u")
        val n = chip("g_cnt4", "CLK=ck EN=vcc R=rs Q0=a Q1=b Q2=c Q3=d"); (0..19).forEach { k -> assertEquals((k + 1) % 16, "abcd".withIndex().sumOf { (i, x) -> if (n.wave("$x").at(18e-6 + k * 10e-6) > 2.5) 1 shl i else 0 }, "count") }
        near(50e3, chip("g_t", "T=vcc CLK=ck S=0 R=rs Q=q NQ=nq").wave("q").frequency(2.5), 0.01, "toggle")
        val sr = chip("g_sr", "S=s R=r Q=q NQ=nq") { v("VS", "s 0", "PULSE(0 5 20u 10n 10n 1u 1)"); v("VR", "r 0", "PULSE(0 5 60u 10n 10n 1u 1)") }.wave("q"); assertTrue(sr.at(50e-6) > 4 && sr.at(80e-6) < 1) }
    @Test fun `level bridges use the right thresholds`() { for ((id, lo, hi, out) in listOf(listOf("br_ttl", 0.8, 2.0, 5.0), listOf("br_cmos5", 1.5, 3.5, 5.0), listOf("br_cmos3", 0.99, 2.31, 3.3))) {
        fun o(v: Double) = Build().v("V1", "a 0", "$v").add("U1", id as String, "IN=a OUT=y").r("R1", "y 0", "100k").run(".op").v("y")
        near(out as Double, o(hi as Double + 0.05), 0.01, "$id high"); assertEquals(0.0, o(lo as Double - 0.05), 0.01); near(out / 2, o((lo + hi) / 2), 0.02, "$id in between") } }

    @Test fun `ROM reads back its table`() { for (a in listOf(0, 5, 10, 15)) {
        val b = Build("rom").add("U1", "rom", (0..3).joinToString(" ") { "A$it=a$it" } + " " + (0..7).joinToString(" ") { "Q$it=q$it" }, "hi" to "0123456789ABCDEF", "lo" to "FEDCBA9876543210"); (0..3).forEach { b.v("V$it", "a$it 0", if (a shr it and 1 == 1) "5" else "0") }; (0..7).forEach { b.r("R$it", "q$it 0", "10k") }
        val o = b.run(".op"); assertEquals(a * 16 + 15 - a, (0..7).sumOf { if (o.v("q$it") > 2.5) 1 shl it else 0 }) } }
    @Test fun `state machine follows its tables`() {
        val b = Build("fsm").add("U1", "fsm", "CLK=c IN0=i IN1=0 RST=r Q0=q0 Q1=q1 Q2=q2 Q3=q3", "nx" to "1200 2000 3000 0000", "out" to "8421").v("V1", "c 0", "PULSE(0 5 10u 10n 10n 5u 10u)").v("V2", "r 0", "PULSE(5 0 5u 10n 10n 1 2)").v("V3", "i 0", "PULSE(0 5 45u 10n 10n 1 2)"); (0..3).forEach { b.r("R$it", "q$it 0", "10k") }
        val o = b.run(".tran 75u"); fun out(t: Double) = (0..3).sumOf { if (o.wave("q$it").at(t) > 2.5) 1 shl it else 0 }
        assertEquals(listOf(8, 4, 2, 1, 8, 2, 8), listOf(8, 18, 28, 38, 48, 58, 68).map { out(it * 1e-6) }) } // with IN0 high, state 0 skips to 2, and 2 returns to 0
    @Test fun `setup and hold violations are caught`() {
        fun err(d: String) = Build("setup_hold").add("U1", "setup_hold", "D=d CLK=c RST=r ERR=e").v("V1", "d 0", "PULSE(0 5 $d 1n 1n 1 2)").v("V2", "c 0", "PULSE(0 5 1u 1n 1n 1u 2u)").v("V3", "r 0", "PULSE(5 0 100n 1n 1n 1 2)").r("R1", "e 0", "10k").run(".tran 1.5u").wave("e").y.last() > 2.5
        assertFalse(err("970n"), "30 ns before is early enough"); assertTrue(err("990n"), "10 ns before breaks the setup time"); assertTrue(err("1.002u"), "2 ns after breaks the hold time"); assertFalse(err("1.02u"), "20 ns after is late enough") }
    @Test fun `junction temperature follows the power lost`() {
        val b = Build("thermal").v("V1", "a 0", "10").r("R1", "a 0", "20").add("U1", "thermal", "CASE=c TJ=j", "part" to "R1", "rjc" to "2", "rca" to "10", "cc" to "0.1", "ta" to "25")
        near(25 + 5 * 12.0, b.run(".op").v("j"), 0.001, "TJ"); near(25 + 5 * 10.0, b.run(".op").v("c"), 0.001, "case")
        val q = Build("thermal bjt").v("V1", "c 0", "10").add("I1", "isource", "0 b", "value" to "1m").add("Q1", "2N3904", "C=c B=b E=0").add("U1", "thermal", "CASE=nc TJ=j", "part" to "q1", "rjc" to "80", "rca" to "120").run(".op")
        near(25 + 200 * (10 * q.i("Q1", "C") + q.v("b") * q.i("Q1", "B")), q.v("j"), 0.001, "transistor")
        val bad = Build().v("V1", "a 0", "10").r("R1", "a 0", "20").add("U1", "thermal", "CASE=c TJ=j", "part" to "Q9"); assertTrue(Build.sim.simulate(bad.project(), ".op").problems.any { "Q9" in it.toString() }) }
}
