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
    external fun liveOpen(memory: java.nio.ByteBuffer, names: Array<String>)
    /** The only call that may come from another thread: makes the live run stop at its next step. */
    external fun liveNudge()
    external fun livePaused(): Boolean
    external fun liveRefresh(step: Double): Int
    external fun liveClose()
    external fun chipsClear(keep: Boolean)
    external fun chip(ref: String, info: String, hz: Double, spec: String, flash: ByteArray)
    external fun part(ref: String, kind: String, spec: String)
    external fun pull(node: String, rail: String, ohms: Double)
    external fun chipOrder(ref: String, what: String, data: ByteArray)
    external fun chipSaid(index: Int): ByteArray?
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

class RawRun(val plots: List<Plot>, val log: String, val ok: Boolean, val chips: List<ChipOutput> = emptyList())

class EngineDiedException(val log: String) : Exception("The simulator stopped unexpectedly")

/** Runs complete jobs on ngspice, cleaning up afterwards so one job cannot affect the next. */
class SpiceEngine(private val codeModels: List<String>) {
    private var ready = false

    private fun open() {
        if (ready) return
        NativeSpice.init()
        codeModels.forEach { NativeSpice.command("codemodel $it") }
        NativeSpice.takeLog().lineSequence().firstOrNull { "couldn't be loaded" in it }?.let { error(it) }
        ready = true
    }

    fun run(lines: List<String>, commands: List<String>, ltspice: Boolean = false): RawRun {
        open()
        NativeSpice.takeLog()
        val log = StringBuilder(); val plots = ArrayList<Plot>()
        fun cmd(c: String): String {
            NativeSpice.command(c)
            val l = NativeSpice.takeLog().also { log.append(it) }
            if (NativeSpice.dead()) throw EngineDiedException(log.toString())
            return l
        }
        try {
            cmd(if (ltspice) "set ngbehavior=ltpsa" else "unset ngbehavior")
            Chips.load(lines); val failed = NativeSpice.circuit(lines.filterNot(Chips::mine).toTypedArray()) != 0
            log.append(NativeSpice.takeLog())
            if (NativeSpice.dead()) throw EngineDiedException(log.toString())
            if (failed || FATAL.containsMatchIn(log)) return RawRun(plots, log.toString(), false)
            var ok = true
            for (c in commands) {
                val before = NativeSpice.plots().toSet()
                val out = cmd(c)
                val new = NativeSpice.plots().filter { it !in before && it != "const" }.reversed()
                if (FATAL.containsMatchIn(out) || new.isEmpty()) { ok = false; continue }
                new.forEach { p -> plots += harvest(p) }
            }
            return RawRun(plots, log.toString(), ok, Chips.output())
        } finally {
            if (!NativeSpice.dead()) { NativeSpice.command("destroy all"); NativeSpice.command("remcirc"); NativeSpice.takeLog() }
        }
    }

    /**
     * Runs a circuit until [orders] says [END]. Each other order is one or more lines of "alter", carried out between two steps of the same run.
     * Every start is tried in turn until the circuit moves; the state and any message go into the shared [memory].
     */
    fun live(job: LiveJob, memory: java.nio.ByteBuffer, orders: java.util.concurrent.BlockingQueue<String>) {
        open(); val head = LiveMemory(memory); head.state = LiveMemory.STARTING; val log = StringBuilder()
        fun cmd(c: String) { NativeSpice.command(c); log.append(NativeSpice.takeLog()); if (log.length > 20_000) log.delete(0, 10_000); if (NativeSpice.dead()) { head.message = log.toString(); head.state = LiveMemory.FAILED; throw EngineDiedException(log.toString()) } }
        try {
            for (start in job.starts) {
                log.clear(); cmd(if (job.ltspice) "set ngbehavior=ltpsa" else "unset ngbehavior"); NativeSpice.liveOpen(memory, job.wanted.toTypedArray())
                Chips.load(job.lines); val bad = NativeSpice.circuit((job.lines.dropLast(1).filterNot(Chips::mine) + start.extra + ".save none" + job.lines.last()).toTypedArray()) != 0; log.append(NativeSpice.takeLog()); if (NativeSpice.dead()) throw EngineDiedException(log.toString())
                if (!bad) { cmd(start.command)
                    while (NativeSpice.livePaused()) { val todo = generateSequence { orders.poll() }.toList(); if (END in todo) { head.state = LiveMemory.ENDED; return }
                        todo.flatMap { it.lines() }.filter { it.isNotBlank() }.let { l -> if (l.isNotEmpty()) { l.forEach { if (Chips.mine(it)) Chips.order(it) else cmd(it) }; NativeSpice.liveRefresh(1e-9) } }; cmd("resume") } }
                val got = head.time; NativeSpice.liveClose(); NativeSpice.command("destroy all"); NativeSpice.command("remcirc")
                // A circuit that ran for a while and then got stuck has a problem that another way of starting would only repeat.
                if (got > start.enough || END in orders) break
            }
            head.message = log.toString(); head.state = LiveMemory.FAILED
        } finally { NativeSpice.liveClose(); if (!NativeSpice.dead()) { NativeSpice.command("destroy all"); NativeSpice.command("remcirc"); NativeSpice.takeLog() } }
    }

    private fun read(name: String): Vec? {
        val cx = BooleanArray(1)
        val d = NativeSpice.vector(name, cx) ?: return null
        return if (cx[0]) Vec(d.copyOfRange(0, d.size / 2), d.copyOfRange(d.size / 2, d.size)) else Vec(d)
    }

    private fun harvest(plot: String) = Plot(plot.trimEnd { it.isDigit() },
        NativeSpice.vectors(plot).mapNotNull { v -> read("$plot.$v")?.let { v.lowercase() to it } }.toMap())

    companion object {
        const val END = "end"
        /** Messages after which there are no usable results. "Singular matrix" is not one: ngspice often recovers by itself, and says "aborted" when it does not. */
        val FATAL = Regex("""(?im)simulation\(s\) aborted|no such vector|circuit not parsed|^stderr error|there aren't any circuits loaded|run simulation\(s\) aborted""")
    }
}
