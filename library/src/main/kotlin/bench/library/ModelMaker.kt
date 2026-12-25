package bench.library

import kotlin.math.*

/**
 * Turns figures printed in a datasheet into SPICE model text. Each formula is the textbook relation it names,
 * so the only judgement is which datasheet figures to use, and those are visible in the library data.
 */
object ModelMaker {
    private const val VT = 0.025852 // kT/q at 27 °C
    private const val SLOPE = 0.06
    private fun f(x: Double) = "%.4g".format(java.util.Locale.ROOT, x)
    private fun of(vararg p: Pair<String, Double?>) = p.filter { it.second != null }.joinToString(" ") { "${it.first}=${f(it.second!!)}" }

    /**
     * Diode from two points on its forward curve, (i1, v1) and (i2, v2): V = N·VT·ln(I/IS) + I·RS.
     * With no RS given, N is taken as [n] and RS explains whatever the logarithm does not.
     */
    fun diode(v: Map<String, Double>, extra: String = ""): String {
        val i1 = v.getValue("i1"); val v1 = v.getValue("v1"); val i2 = v.getValue("i2"); val v2 = v.getValue("v2")
        val n0 = v["n"] ?: 1.8
        var n = n0; var rs = (v2 - v1 - n * VT * ln(i2 / i1)) / (i2 - i1)
        if (rs < 0) { rs = 0.0; n = (v2 - v1) / (VT * ln(i2 / i1)) }
        val isat = i1 / exp((v1 - i1 * rs) / (n * VT))
        // trr/1.4 is the usual estimate of transit time for a measurement with equal forward and reverse current.
        return "D(" + of("IS" to isat, "N" to n, "RS" to rs, "BV" to v["bv"], "IBV" to v["bv"]?.let { v["ibv"] ?: 1e-5 },
            "NBV" to v["nbv"], "CJO" to v["cj"], "VJ" to v["cj"]?.let { v["vj"] ?: 0.7 }, "M" to v["cj"]?.let { v["m"] ?: 0.4 }, "TT" to v["trr"]?.let { it / 1.4 },
            "EG" to v["eg"]) + " $extra".trimEnd() + ")"
    }

    /** Zener: breakdown at (izt, vz), with the slope of the curve there equal to the datasheet impedance zzt. */
    fun zener(vz: Double, izt: Double, zzt: Double, fwd: Map<String, Double>): String {
        // Near breakdown I = IBV·exp((V−BV)/(NBV·VT)), whose slope is NBV·VT/I. RS supplies the rest.
        // RS also carries the forward current, so it may only explain a small part of the forward drop.
        val i1 = fwd.getValue("i1"); val n = 1.6
        val rs = min(zzt * 0.3, 0.15 / i1); val nbv = (zzt - rs) * izt / VT
        return "D(" + of("IS" to i1 / exp((fwd.getValue("v1") - i1 * rs) / (n * VT)), "N" to n, "RS" to rs, "BV" to vz - izt * rs, "IBV" to izt,
            "NBV" to nbv, "CJO" to (fwd["cj"] ?: 1e-10), "VJ" to 0.75, "M" to 0.4) + ")"
    }

    /**
     * BJT from: hfe (typical, at collector current ic), vbe at ic, ft at ift, ccb and ceb (junction capacitances),
     * vaf (Early voltage), vsat at icsat, and icmax where gain has fallen to half. The gain counts at 5 V between collector and emitter.
     */
    fun bjt(type: String, v: Map<String, Double>): String {
        val ic = v.getValue("ic"); val hfe = v.getValue("hfe"); val ikf = v["ikf"] ?: (v.getValue("icmax"))
        val isat = ic / exp(v.getValue("vbe") / VT)
        val ceb = v["ceb"] ?: 1e-11; val ccb = v["ccb"] ?: 4e-12
        // fT = gm / 2π(Cπ + Cμ), and Cπ = gm·TF + CJE, so TF = 1/(2π·fT) − (CJE + CJC)·VT/I.
        val tf = v["ft"]?.let { max(1 / (2 * PI * it) - (1.4 * ceb + ccb) * VT / (v["ift"] ?: ic), 1e-12) }
        val vaf = v["vaf"] ?: 80.0; val br = v["br"] ?: 4.0
        // Saturation is measured with a base current of a tenth. The junctions alone keep a few tens of millivolts apart, and resistance explains the rest.
        val rc = v["vsat"]?.let { val sat = v.getValue("icsat"); val fallen = hfe * (1 + ic / ikf) / (1 + sat / ikf); val own = VT * ln((1 + 11 / br) / (1 - 10 / max(fallen, 11.0))); max((it - own) / sat, 1e-3) }
        return "$type(" + of("IS" to isat, "BF" to hfe * (1 + ic / ikf) / (1 + 4.3 / vaf), "VAF" to vaf, "IKF" to ikf, "ISE" to v["ise"], "NE" to v["ise"]?.let { 1.6 },
            "BR" to br, "RB" to v["rb"], "RC" to rc, "RE" to v["re"], "CJE" to ceb, "VJE" to 0.75, "MJE" to 0.35, "CJC" to ccb, "VJC" to 0.6, "MJC" to 0.35,
            "TF" to tf, "TR" to (v["ts"]?.let { it / 2 } ?: tf?.let { it * 50 })) + ")"
    }

    /**
     * Power MOSFET (VDMOS) from: vth, ron at vgs, ciss, coss, crss (at vds = 25 V unless vcap is given), bv, and the body diode drop.
     * At low vds the channel resistance is 1/(KP·(vgs−vth)). Half of ron is given to the channel and half to the drain.
     */
    fun vdmos(p: Boolean, v: Map<String, Double>): String {
        val vth = v.getValue("vth"); val ron = v.getValue("ron"); val share = v["share"] ?: 0.5
        // The datasheet threshold is measured at 250 µA with gate and drain joined. The model's own threshold must sit
        // slightly higher, because current starts rising gently (over SLOPE volts) before it: I = KP/2·(SLOPE·ln(1+e^((V−VTO)/SLOPE)))².
        var vto = vth; var kp = 0.0
        repeat(4) { kp = 1 / (ron * share * (v.getValue("vgs") - vto)); vto = vth - SLOPE * ln(exp(sqrt(2 * 2.5e-4 / kp) / SLOPE) - 1) }
        val ciss = v.getValue("ciss"); val crss = v.getValue("crss"); val vcap = v["vcap"] ?: 25.0
        // The model lets the feedback capacitance fall along an arctangent, from its largest to its smallest value. This picks the smallest so that the curve passes through crss at vcap.
        val k = (PI / 2 - atan(0.5 * vcap)) / (1 + PI / 2); val most = v["cgdmax"] ?: (crss * min(12.0, (1 - 0.3 * (1 - k)) / k)); val least = max((crss - k * most) / (1 - k), crss * 0.05)
        val cjo = (v.getValue("coss") - crss) * (1 + vcap / 0.8).pow(0.5)
        return "VDMOS(" + (if (p) "pchan " else "nchan ") + of("VTO" to if (p) -vto else vto, "KSUBTHRES" to SLOPE, "KP" to kp, "RD" to ron * (1 - share) * 0.8, "RS" to ron * (1 - share) * 0.2,
            "RG" to (v["rg"] ?: 3.0), "LAMBDA" to (v["lambda"] ?: 0.01), "CGS" to ciss - crss, "CGDMIN" to least, "CGDMAX" to most, "A" to 0.5,
            "CJO" to cjo, "VJ" to 0.8, "M" to 0.5, "IS" to (v["is"] ?: 1e-11), "N" to 1.2, "RB" to ron * 0.5, "TT" to (v["trr"] ?: 1e-7), "BV" to v["bv"], "IBV" to v["bv"]?.let { 2.5e-4 }) + ")"
    }

    /** JFET from idss and the gate cut-off voltage vp: Id = BETA·(Vgs − Vp)²·(1 + LAMBDA·Vds). Idss counts at 10 V, where the current through RS already closes the gate a little. */
    fun jfet(type: String, v: Map<String, Double>): String { val vp = abs(v.getValue("vp")); val idss = v.getValue("idss"); val rs = v["rs"] ?: 5.0; val lambda = v["lambda"] ?: 0.01
        return "$type(" + of("VTO" to -vp, "BETA" to idss / (vp - min(idss * rs, vp / 2)).pow(2) / (1 + lambda * 10),
        "LAMBDA" to lambda, "RD" to (v["rd"] ?: 5.0), "RS" to rs, "CGS" to (v["cgs"] ?: 4e-12), "CGD" to (v["cgd"] ?: 1.5e-12), "IS" to 1e-14) + ")" }
}
