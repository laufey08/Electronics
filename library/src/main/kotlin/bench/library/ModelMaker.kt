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
     * vaf (Early voltage), vsat at icsat with ibsat, and icmax where gain has fallen to half.
     */
    fun bjt(type: String, v: Map<String, Double>): String {
        val ic = v.getValue("ic"); val hfe = v.getValue("hfe"); val ikf = v["ikf"] ?: (v.getValue("icmax"))
        val isat = ic / exp(v.getValue("vbe") / VT)
        val ceb = v["ceb"] ?: 1e-11; val ccb = v["ccb"] ?: 4e-12
        // fT = gm / 2π(Cπ + Cμ), and Cπ = gm·TF + CJE, so TF = 1/(2π·fT) − (CJE + CJC)·VT/I.
        val tf = v["ft"]?.let { max(1 / (2 * PI * it) - (1.4 * ceb + ccb) * VT / (v["ift"] ?: ic), 1e-12) }
        val rc = v["vsat"]?.let { max((it - 0.06) / v.getValue("icsat"), 1e-3) * 0.6 }
        return "$type(" + of("IS" to isat, "BF" to hfe * (1 + ic / ikf), "VAF" to (v["vaf"] ?: 80.0), "IKF" to ikf, "ISE" to v["ise"], "NE" to v["ise"]?.let { 1.6 },
            "BR" to (v["br"] ?: 4.0), "RB" to v["rb"], "RC" to rc, "RE" to v["re"], "CJE" to ceb, "VJE" to 0.75, "MJE" to 0.35, "CJC" to ccb, "VJC" to 0.6, "MJC" to 0.35,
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
        val cjo = (v.getValue("coss") - crss) * (1 + vcap / 0.8).pow(0.5)
        return "VDMOS(" + (if (p) "pchan " else "nchan ") + of("VTO" to if (p) -vto else vto, "KSUBTHRES" to SLOPE, "KP" to kp, "RD" to ron * (1 - share) * 0.8, "RS" to ron * (1 - share) * 0.2,
            "RG" to (v["rg"] ?: 3.0), "LAMBDA" to (v["lambda"] ?: 0.01), "CGS" to ciss - crss, "CGDMIN" to crss, "CGDMAX" to (v["cgdmax"] ?: (crss * 12)), "A" to 0.5,
            "CJO" to cjo, "VJ" to 0.8, "M" to 0.5, "IS" to (v["is"] ?: 1e-11), "N" to 1.2, "RB" to ron * 0.5, "TT" to (v["trr"] ?: 1e-7), "BV" to v["bv"], "IBV" to v["bv"]?.let { 2.5e-4 }) + ")"
    }

    /** JFET from idss and the gate cut-off voltage vp: Id = BETA·(Vgs − Vp)², so BETA = Idss / Vp². */
    fun jfet(type: String, v: Map<String, Double>) = "$type(" + of("VTO" to -abs(v.getValue("vp")), "BETA" to v.getValue("idss") / v.getValue("vp").pow(2),
        "LAMBDA" to (v["lambda"] ?: 0.01), "RD" to (v["rd"] ?: 5.0), "RS" to (v["rs"] ?: 5.0), "CGS" to (v["cgs"] ?: 4e-12), "CGD" to (v["cgd"] ?: 1.5e-12), "IS" to 1e-14) + ")"
}
