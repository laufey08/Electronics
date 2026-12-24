package bench.app.board

import androidx.compose.runtime.*
import bench.app.editor.*
import bench.board.*
import bench.model.*
import bench.sim.*
import kotlinx.coroutines.*

/** The bench with its power on: keeps the simulator running, tells it about every change, and turns what it says into light, numbers and smoke. */
@Stable class LiveBench(private val m: EditorModel) {
    var on by mutableStateOf(false); private set
    /** False from switching on until the first voltages arrive. */
    var running by mutableStateOf(false); private set
    /** How fast time should pass on the bench. 1 is real time. */
    var speed by mutableDoubleStateOf(1.0)
    /** How fast it really passes, measured. */
    var measured by mutableDoubleStateOf(0.0); private set
    var looks by mutableStateOf<Map<PartId, Map<String, Float>>>(emptyMap()); private set
    var troubles by mutableStateOf<List<Trouble>>(emptyList()); private set
    /** Parts that burned out, and why. They conduct nothing until they are replaced. */
    var broken by mutableStateOf<Map<PartId, Trouble>>(emptyMap()); private set
    /** Where results rest on simplified models. */
    var notes by mutableStateOf<List<String>>(emptyList()); private set
    var showFlow by mutableStateOf(false)
    /** Amperes through every jumper, from its first end to its second. */
    var flow by mutableStateOf(FloatArray(0)); private set
    /** Goes up whenever the numbers are fresh. */
    private var fresh by mutableIntStateOf(0)
    private var alive: Alive? = null; private var netOf: Map<PinRef, String> = emptyMap()
    /** Voltages to go on from, when the run has to be started again. */
    private var held: Map<String, Double> = emptyMap()

    fun power() { on = !on; if (!on) { held = emptyMap(); rest() } }
    fun replace(id: PartId) { broken = broken - id; alive?.strain?.remove(id) }
    fun reading(id: PartId): Reading? { fresh; return if (running && id !in broken) alive?.reading(id) else null }
    fun volts(pins: Collection<PinRef>): Double? { fresh; return if (running) pins.firstNotNullOfOrNull { netOf[it] }?.let { alive?.volts(it) } else null }
    private fun rest() { running = false; measured = 0.0; looks = emptyMap(); troubles = emptyList(); flow = FloatArray(0) }

    /** Works for as long as it is not cancelled. [frame] waits for the next picture. */
    suspend fun run(frame: suspend () -> Unit) {
        val runner = m.s.live ?: return stop("This build has no simulator"); var link: LiveLink? = null; var plan: LivePlan? = null; var reader: LiveReader? = null; var seen: Any? = null
        var wall = System.nanoTime(); var sim = 0.0; var slow = wall; var tries = 0
        try { while (true) { frame()
            val key = m.project to broken.keys
            if (key != seen || link == null) { val p = m.project; val gone = broken.keys; if (p.breadboard.parts.isEmpty()) return stop("Put some parts on the breadboard first")
                val (built, next) = withContext(Dispatchers.Default) { val b = p.built(m.lib).without(gone); b to LivePlan(b, m.lib) }
                if (next.problems.isNotEmpty()) return stop(next.problems.first())
                val orders = plan?.takeIf { link?.alive == true }?.let { old -> LivePlan.change(old, next) }; val a = Alive(built, m.lib, next); val was = alive
                if (orders != null && was != null) { a.keep(was); if (orders.isNotEmpty()) link!!.order(orders.joinToString("\n")) }
                else { link?.end(); reader?.let { hold(next, it) }; val l = withContext(Dispatchers.IO) { try { runner.live(next.job(held)) } catch (e: EngineDiedException) { null } } ?: return stop("The simulator could not be started"); link = l; LiveMemory(l.memory).rate = speed; reader = a.reader(l.memory); was?.let(a::cool); sim = 0.0; wall = System.nanoTime() }
                alive = a; plan = next; seen = key; notes = next.notes; netOf = built.circuit.nets.values.filter { it.sheet == Sheet.ROOT }.flatMap { n -> n.pins.map { it to Names.node(n.name) } }.toMap() }
            val l = link!!; val r = reader!!; val a = alive!!; val head = LiveMemory(l.memory); if (head.rate != speed) head.rate = speed
            if (r.poll()) { running = true; val broke = a.update(); looks = a.looks; troubles = a.troubles; if (r.time > 0.05) tries = 0
                if (broke.isNotEmpty()) { broken = broken + broke.associateBy { it.part }; m.message = broke.first().say + ". It burned out." } }
            val t = System.nanoTime(); if (t - slow > 250_000_000L) { slow = t; if (a.settle()) { if (showFlow) flow = a.wires(); fresh++ } }
            if (t - wall > 500_000_000L) { measured = ((head.time - sim) / ((t - wall) / 1e9)).coerceAtLeast(0.0); sim = head.time; wall = t }
            if (!l.alive) { if (head.state == LiveMemory.FAILED) return stop(why(head.message)); if (++tries > 3) return stop("The simulator keeps stopping with this circuit"); hold(plan!!, r); link = null; delay(200) } // another analysis needed the simulator
        } } finally { link?.end(); if (on) { plan?.let { p -> reader?.let { hold(p, it) } } }; rest() }
    }
    private fun hold(plan: LivePlan, r: LiveReader) { if (r.time > 0) held = r.slot.mapValues { r.now[it.value].toDouble() }.filterValues { it.isFinite() } }
    private fun stop(why: String) { on = false; held = emptyMap(); m.message = why }
    private fun why(log: String): String { val l = log.lowercase(); return when { "singular" in l -> "This circuit has no single answer. Look for a supply that is short-circuited or two supplies joined together"; "timestep" in l || "converge" in l -> "The simulator could not find a way past this moment. Look for a short circuit"; else -> "The simulator stopped: " + (log.lines().lastOrNull { "rror" in it } ?: log.lines().lastOrNull { it.isNotBlank() } ?: "no reason given").trim().take(160) } }

    companion object { val SPEEDS = listOf(1.0 to "Real time", 0.1 to "10 times slower", 0.01 to "100 times slower", 1e-3 to "1,000 times slower", 1e-5 to "100,000 times slower") }
}
