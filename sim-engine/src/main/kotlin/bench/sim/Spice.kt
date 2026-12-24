package bench.sim

/** Direct calls into libbenchsim. One ngspice exists per process, so calls must come from one thread at a time. */
object NativeSpice {
    external fun init(): Int
    external fun command(text: String): Int
    external fun circuit(lines: Array<String>): Int
    external fun plots(): Array<String>
    external fun vectors(plot: String): Array<String>
    external fun vector(name: String, complex: BooleanArray): DoubleArray?
    external fun takeLog(): String
    external fun progress(): Int
    external fun dead(): Boolean
}

/** Numbers for one signal. [im] is present for AC results. */
class Vec(val re: DoubleArray, val im: DoubleArray? = null) {
    val size get() = re.size
    fun mag(i: Int) = if (im == null) kotlin.math.abs(re[i]) else kotlin.math.hypot(re[i], im[i])
    fun phaseDeg(i: Int) = Math.toDegrees(kotlin.math.atan2(im?.get(i) ?: 0.0, re[i]))
}

/** One plot from ngspice. [kind] is its name without the number: op, tran, ac, dc, noise, tf, pz, sens. */
class Plot(val kind: String, val vectors: Map<String, Vec>) {
    /** The horizontal axis, when the analysis has one. */
    val sweepName: String? = listOf("time", "frequency", "v-sweep", "i-sweep", "temp-sweep", "res-sweep").firstOrNull { it in vectors }
    val sweep: DoubleArray? get() = sweepName?.let { vectors.getValue(it).re }
    operator fun get(name: String): Vec? = vectors[name.lowercase()]
}

class RawRun(val plots: List<Plot>, val measured: Map<String, Double?>, val log: String, val ok: Boolean)

class EngineDiedException(val log: String) : Exception("The simulator stopped unexpectedly")

/** Runs complete jobs on ngspice, cleaning up afterwards so one job cannot affect the next. */
class SpiceEngine(private val codeModels: List<String>) {
    private var ready = false

    /** [commands] are analyses without the leading dot, each followed by its measurements. */
    data class Step(val command: String, val meas: List<Pair<String, String>> = emptyList())

    private fun open() {
        if (ready) return
        NativeSpice.init()
        codeModels.forEach { NativeSpice.command("codemodel $it") }
        NativeSpice.takeLog().lineSequence().firstOrNull { "couldn't be loaded" in it }?.let { error(it) }
        ready = true
    }

    fun run(lines: List<String>, steps: List<Step>, ltspice: Boolean = false): RawRun {
        open()
        NativeSpice.takeLog()
        val log = StringBuilder(); val plots = ArrayList<Plot>(); val measured = LinkedHashMap<String, Double?>()
        fun cmd(c: String): String {
            NativeSpice.command(c)
            val l = NativeSpice.takeLog().also { log.append(it) }
            if (NativeSpice.dead()) throw EngineDiedException(log.toString())
            return l
        }
        try {
            cmd(if (ltspice) "set ngbehavior=ltpsa" else "unset ngbehavior")
            val failed = NativeSpice.circuit(lines.toTypedArray()) != 0
            log.append(NativeSpice.takeLog())
            if (NativeSpice.dead()) throw EngineDiedException(log.toString())
            if (failed || FATAL.containsMatchIn(log)) return RawRun(plots, measured, log.toString(), false)
            var ok = true
            for (s in steps) {
                val before = NativeSpice.plots().toSet()
                val out = cmd(s.command)
                val new = NativeSpice.plots().filter { it !in before && it != "const" }.reversed()
                if (FATAL.containsMatchIn(out) || new.isEmpty()) { ok = false; continue }
                for ((name, text) in s.meas) {
                    val m = cmd("meas $text")
                    measured[name] = if ("failed" in m || "rror" in m) null else read(name)?.re?.lastOrNull()
                }
                val names = s.meas.mapTo(HashSet()) { it.first.lowercase() }
                new.forEach { p -> plots += harvest(p, names) }
            }
            return RawRun(plots, measured, log.toString(), ok)
        } finally {
            if (!NativeSpice.dead()) { NativeSpice.command("destroy all"); NativeSpice.command("remcirc"); NativeSpice.takeLog() }
        }
    }

    private fun read(name: String): Vec? {
        val cx = BooleanArray(1)
        val d = NativeSpice.vector(name, cx) ?: return null
        return if (cx[0]) Vec(d.copyOfRange(0, d.size / 2), d.copyOfRange(d.size / 2, d.size)) else Vec(d)
    }

    private fun harvest(plot: String, skip: Set<String>) = Plot(plot.trimEnd { it.isDigit() },
        NativeSpice.vectors(plot).filter { it.lowercase() !in skip }.mapNotNull { v -> read("$plot.$v")?.let { v.lowercase() to it } }.toMap())

    companion object {
        /** Messages after which there are no usable results. "Singular matrix" is not one: ngspice often recovers by itself, and says "aborted" when it does not. */
        val FATAL = Regex("""(?im)simulation\(s\) aborted|no such vector|circuit not parsed|^stderr error|there aren't any circuits loaded|run simulation\(s\) aborted""")
    }
}
