package bench.app.board

import androidx.compose.runtime.*
import bench.app.editor.*
import bench.board.*
import bench.model.*
import bench.sim.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs

enum class MeterMode(val label: String) { VDC("V DC"), VAC("V AC"), AMPS("A"), OHMS("Ω") }

/** Where the instruments' probes go: into holes on the breadboard, onto wires and pins in the schematic. */
interface Leads { val live: LiveBench; val project: Project; /** The probe that is being put somewhere. */ val placing: String?
    /** Says where a probe is, null when it is nowhere. */ fun where(id: String): String?; fun pick(id: String?); fun remove(id: String); val ask: String; val drawn get() = live.drawn
    /** Supplies and generators that take part. */ fun sources() = project.circuit.parts.values.filter { p -> p.definition.v in SOURCES && if (drawn) project.schematic.symbols.any { it.part == p.id && it.sheet == Sheet.ROOT } else project.breadboard.parts.any { it.part == p.id } }.sortedBy { it.refDes } }

/** Waits for the next picture, but not for each one of a very fast screen: at 144 a second there is too little time to work out a circuit, and it would stutter. */
fun calmly(): suspend () -> Unit { var was = 0L; return { while (true) { val t = withFrameNanos { it }; if (t - was > 11_000_000L) { was = t; break } } } }

/** The bench with its power on: keeps the simulator running, tells it about every change, and turns what it says into light, numbers and smoke. */
@Stable class LiveBench(private val m: EditorModel, /** Runs the circuit as it is drawn, not as it is plugged together. */ val drawn: Boolean = false) {
    var on by mutableStateOf(false); private set
    /** False from switching on until the first voltages arrive. */
    var running by mutableStateOf(false); private set
    var setup by mutableStateOf(bench.app.RunSetup())
    var paused by mutableStateOf(false); private set
    /** Simulated seconds since the power came on. */
    var time by mutableDoubleStateOf(0.0); private set
    /** Where a pause waits, in simulated time. */ private var stopAt = Double.POSITIVE_INFINITY; private var renew = false
    /** How fast it really passes, measured. */
    var measured by mutableDoubleStateOf(0.0); private set
    /** What displays show. */ var screens by mutableStateOf<Map<PartId, Screen>>(emptyMap()); private set
    private var displays: Displays? = null; private var shownAt = 0L
    var looks by mutableStateOf<Map<PartId, Map<String, Float>>>(emptyMap()); private set
    var troubles by mutableStateOf<List<Trouble>>(emptyList()); private set
    /** Parts that burned out, and why. They conduct nothing until they are replaced. */
    var broken by mutableStateOf<Map<PartId, Trouble>>(emptyMap()); private set
    /** Where results rest on simplified models. */
    var notes by mutableStateOf<List<String>>(emptyList()); private set
    /** How it is shown. The same for both views. */ var look by mutableStateOf(bench.app.LiveLook())
    /** The marks that move with the current, once the ways it can take are known. */
    var march by mutableStateOf<March?>(null); private set
    /** Changes with every picture in which the marks moved. */ var beat by mutableIntStateOf(0); private set
    private var steady = FloatArray(0)
    /** Average current through a wire, from its first end to its second. */
    fun wire(id: String): Float? { fresh; return if (running) march?.flow?.wire(id, steady) else null }
    /** Voltage of a net right now, named as in the netlist. */ fun glance(net: String): Double? = if (running) alive?.glance(net) else null
    // ---- Microcontrollers ----
    /** The running chips. */ var chips by mutableStateOf<List<ChipView>>(emptyList()); private set
    /** Where chips stand still at a breakpoint: name to program counter. */ var stopped by mutableStateOf<Map<String, Int>>(emptyMap()); private set
    /** Goes up when something came over a serial port. */ var heard by mutableIntStateOf(0); private set
    private val logs = HashMap<String, bench.firmware.SerialLog>(); private var line: LiveLink? = null
    fun chip(ref: String): ChipView? { fresh; return chips.firstOrNull { it.ref == Names.element(ref) } }
    fun log(ref: String) = logs.getOrPut(Names.element(ref)) { bench.firmware.SerialLog() }
    fun clear(ref: String) { log(ref).clear(); heard++ }
    /** An order for a chip, made by [Chips]. */ fun tell(vararg orders: String) { line?.order(orders.joinToString("\n")) }
    private fun listen(l: LiveLink, plan: LivePlan) { if (chips.isEmpty() && plan.lines.any { it.startsWith(Chips.CHIP) }) chips = ChipView.all(l.memory)
        for (c in chips) { val s = c.said(); if (s.isNotEmpty()) { logs.getOrPut(c.ref) { bench.firmware.SerialLog() }.add(s, time); heard++ } }
        val s = chips.filter { it.state == ChipView.State.STOPPED }.associate { it.ref to it.pc }; if (s != stopped) { stopped = s; fresh++ } }
    // ---- Instruments ----
    val scope = Scope(); var set by mutableStateOf(ScopeSet(channels = List(4) { Channel() })); var capture by mutableStateOf<Capture?>(null); private set
    val logic = Logic(); /** How the logic analyser is set. */ var lines by mutableStateOf(LogicSet()); private var clips = false
    /** The last curve of the Bode plotter, or why there is none. */ var bode by mutableStateOf<Response?>(null); private set; var bodeSays by mutableStateOf<String?>(null); private set
    suspend fun sweep(p: Project, source: PartId, from: Double, to: Double) { bodeSays = null; fun at(id: String) = if (drawn) p.sheetProbe(id)?.let { p.pinsAt(it, m.lib) } else p.probe(id)?.let { p.pinsAt(it.at, m.lib) }
        val a = at("CH1"); val o = at("CH2")
        val (s, why) = m.s.queue.withLock { withContext(Dispatchers.IO) { val q = Bode.prepare(if (drawn) p.drawn().withNets(m.lib) else p.built(m.lib), source); fun net(l: List<PinRef>?) = l?.let { x -> q.circuit.nets.values.firstOrNull { n -> n.pins.any { it in x } }?.let { Names.node(it.name) } }
            val out = net(o) ?: return@withContext null to "CH2 is not on anything"; val r = m.s.simulator.simulate(q, Bode.command(from, to), wired = true); val s = r.runs.firstOrNull()?.plots?.firstOrNull()?.let { Bode.read(it, net(a), out) }; s to if (s != null) null else r.problems.firstOrNull()?.what ?: "Nothing of the sine reaches ${if (a == null) "CH2" else "CH1"}" } }; bode = s; bodeSays = why }
    var meterMode by mutableStateOf(MeterMode.VDC); var meter by mutableStateOf<String?>(null); private set
    private val tally = Tally(); private var slots = IntArray(PROBES.size) { AIR }; private var ampSlot = AIR
    /** On a drawing current is measured with a clamp around the wire, so nothing has to be cut open. */ private var clamp: List<Pair<Int, Double>>? = null
    /** How the oscilloscope is looked at. */ var desk by mutableStateOf(ScopeLook())
    /** What the current clamps of the oscilloscope enclose: signals with their share. */ private var clamps: List<List<Pair<Int, Double>>?> = List(ScopeSet.INPUTS) { null }
    /** In words, such as "into R1 pin 1". */ var around by mutableStateOf<List<String?>>(List(ScopeSet.INPUTS) { null }); private set
    /** Turns an input into a current clamp, or back into a voltage probe. */
    fun clamp(ch: Int, amps: Boolean) { if (set.channels[ch].amps == amps) return; scope.forget(ch); tune(set.copy(channels = set.channels.mapIndexed { i, c -> if (i == ch) c.copy(amps = amps, volts = if (amps) 0.01 else 1.0, shift = 0.0) else c })) }
    fun arm() { scope.arm(); capture = scope.sweep(set) }
    /** The picture stands still until [arm], and can be looked at in peace. */ fun hold() { scope.hold(); capture = scope.shot }
    /** Finds a scale for one trace and leaves the others alone. */
    fun fit(ch: Int) { val seen = capture?.let { Scope.measure(it, ch) } ?: return; tune(set.copy(channels = set.channels.mapIndexed { i, c -> if (i == ch) Scope.fit(c, seen) else c })) }
    /** New settings show at once, also when time stands still. */
    fun tune(s: ScopeSet) { set = s; capture = scope.sweep(s) }
    /** Fits the screen to the signals that are there. */
    fun auto() { val wide = scope.sweep(set.copy(time = set.time.coerceAtLeast(1e-6), sweep = Repeat.AUTO)) ?: return; var s = Scope.auto(set.copy(sweep = Repeat.AUTO), List(set.channels.size) { Scope.measure(wide, it) })
        // The first look may have been too short or too long to count periods; looking again with a better guess settles it.
        if (Scope.measure(wide, s.source)?.hertz?.isNaN() != false) for (t in ScopeSet.TIMES.reversed()) { val c = scope.sweep(s.copy(time = t)) ?: continue; if (c.t.isEmpty() || c.t.last() - c.t.first() < t * ScopeSet.DIVS * 0.9) continue; val all = List(set.channels.size) { Scope.measure(c, it) }; if (all.take(ScopeSet.INPUTS).any { it != null && !it.hertz.isNaN() }) { s = Scope.auto(s, all); break } }; set = s; arm() }
    /** Resistance is measured on a bench without power, by a little simulation of its own. */
    suspend fun measureOhms(p: Project) { meter = null; if (on) return; fun at(id: String) = if (drawn) p.sheetProbe(id)?.let { p.pinsAt(it, m.lib) } else p.probe(id)?.let { p.pinsAt(it.at, m.lib) }
        val red = at("RED"); val black = at("BLACK"); if (red == null || black == null) return
        if (red.isNotEmpty() && red.toSet() == black.toSet()) { meter = "0 Ω"; return }; if (red.isEmpty() || black.isEmpty()) { meter = OPEN; return }
        val r = m.s.queue.withLock { withContext(Dispatchers.IO) { m.s.simulator.simulate(Meter.resistance(if (drawn) p.drawn().withNets(m.lib) else p.built(m.lib), red[0], black[0]), ".op", wired = true) } }; val a = r.runs.firstOrNull()?.plots?.firstOrNull()?.get(Meter.CURRENT)?.re?.lastOrNull()
        meter = if (a == null) "No reading" else Meter.ohms(a).let { if (it.isInfinite()) OPEN else Units.format(it, "Ω") } }

    /** Goes up whenever the numbers are fresh. */
    private var fresh by mutableIntStateOf(0)
    private var alive: Alive? = null; private var netOf: Map<PinRef, String> = emptyMap()
    /** Voltages to go on from, when the run has to be started again. */
    private var held: Map<String, Double> = emptyMap()

    fun power() { on = !on; paused = false; time = 0.0; plan(); if (!on) { held = emptyMap(); rest() } else { logs.values.forEach { it.clear() }; heard++ } }
    private fun plan() { stopAt = if (setup.until > 0) time + setup.until else Double.POSITIVE_INFINITY }
    fun pause() { if (!on) return power(); paused = !paused; if (!paused) plan() }
    /** While paused: lets a tenth of a second of watching go by. */
    fun step() { if (!on) power(); stopAt = time + setup.speed * 0.1; paused = false }
    /** From the beginning, with empty capacitors. */
    fun restart() { if (!on) return power(); renew = true; paused = false; time = 0.0; plan() }
    fun replace(id: PartId) { broken = broken - id; alive?.strain?.remove(id) }
    fun reading(id: PartId): Reading? { fresh; return if (running && id !in broken) alive?.reading(id) else null }
    fun volts(pins: Collection<PinRef>): Double? { fresh; return if (running) pins.firstNotNullOfOrNull { netOf[it] }?.let { alive?.volts(it) } else null }
    private fun rest() { running = false; speaker.set(emptyMap()); pitch.clear(); measured = 0.0; meter = null; tally.reset(); looks = emptyMap(); screens = emptyMap(); displays = null; troubles = emptyList(); march = null; steady = FloatArray(0); chips = emptyList(); stopped = emptyMap(); line = null }

    /** Works for as long as it is not cancelled. [frame] waits for the next picture. */
    suspend fun run(frame: suspend () -> Unit) {
        val runner = m.s.live ?: return stop("This build has no simulator"); var link: LiveLink? = null; var plan: LivePlan? = null; var reader: LiveReader? = null; var seen: Any? = null
        var touching: List<List<PinRef>> = emptyList(); var wall = System.nanoTime(); var sim = 0.0; var slow = wall; var tries = 0; var beatAt = wall; var base = 0.0; var marks = m.code.breaks; var stuck = 0; var stuckAt = 0.0
        try { while (true) { frame()
            if (renew) { renew = false; link?.end(); link = null; plan = null; reader = null; alive = null; held = emptyMap(); base = 0.0; broken = emptyMap(); logs.values.forEach { it.clear() }; heard++ }
            val key = listOf(m.project, broken.keys, meterMode == MeterMode.AMPS, set.channels.take(ScopeSet.INPUTS).map { it.amps }, setup.steps)
            if (key != seen || link == null) { val p = m.project; val gone = broken.keys; if (if (drawn) p.schematic.symbols.none { it.sheet == Sheet.ROOT } else p.breadboard.parts.isEmpty()) return stop(if (drawn) "Draw a circuit first" else "Put some parts on the breadboard first")
                val (built, next, ways) = withContext(Dispatchers.Default) { if (drawn) { val d = p.drawn().withNets(m.lib); touching = PROBES.keys.map { id -> p.sheetProbe(id)?.let { p.pinsAt(it, m.lib) }.orEmpty() }; return@withContext Triple(d, LivePlan(d, m.lib, setup.steps, touching.flatten().toSet()), Flow(d.sheetTracks(m.lib))) }; var b = p.built(m.lib).without(gone); val at = PROBES.keys.map { id -> p.probe(id)?.let { p.pinsAt(it.at, m.lib).filter { it.part !in gone } }.orEmpty() }
                    val red = at[RED].firstOrNull(); val black = at[RED + 1].firstOrNull(); val inLine = meterMode == MeterMode.AMPS && red != null && black != null && at[RED].toSet() != at[RED + 1].toSet()
                    if (inLine) b = Meter.inLine(b, red!!, black!!); touching = at; Triple(b, LivePlan(b, m.lib, setup.steps, touching.flatten().toSet()), Flow(b.benchTracks(m.lib))) }
                if (next.problems.isNotEmpty()) return stop(next.problems.first())
                val orders = plan?.takeIf { link?.alive == true }?.takeIf { (seen as? List<*>)?.last() == setup.steps }?.let { old -> LivePlan.change(old, next) }; val a = Alive(built, m.lib, next); val was = alive
                if (orders != null && was != null) { a.keep(was); val b = m.code.breaks; val all = (if (b != marks) b else emptyList()) + orders; marks = b; if (all.isNotEmpty()) link!!.order(all.joinToString("\n")) }
                else { link?.end(); reader?.let { hold(next, it); base += it.time.coerceAtLeast(0.0) }; val l = withContext(Dispatchers.IO) { try { marks = m.code.breaks; chips = emptyList(); runner.live(next.job(held, setup.settled, marks, stuck > 0)) } catch (e: EngineDiedException) { null } } ?: return stop("The simulator could not be started"); link = l; line = l; LiveMemory(l.memory).rate = if (paused) 0.0 else setup.speed; reader = a.reader(l.memory); was?.let(a::cool); sim = 0.0; wall = System.nanoTime() }
                march = March(ways, if (drawn) 3f else 8f); if (drawn) { clamp = if (meterMode != MeterMode.AMPS) null else p.sheetProbe("RED")?.let { ways.clamp(V3(it.x.toFloat(), it.y.toFloat(), 0f)) }?.flatMap { (pin, k) -> a.signals(pin).filter { it.first >= 0 }.map { (s, w) -> s to w * k } } }
                val held4 = List(ScopeSet.INPUTS) { i -> val id = "CH${i + 1}"; if (!set.channels[i].amps) null else if (drawn) p.sheetProbe(id)?.let { ways.clamp(V3(it.x.toFloat(), it.y.toFloat(), 0f)) }?.let { null to it } else p.probe(id)?.let { p.clamp(it.at, ways, m.lib) } }
                clamps = held4.map { q -> q?.second?.flatMap { (pin, k) -> a.signals(pin).filter { it.first >= 0 }.map { (s, w) -> s to w * k } } }; around = held4.map { it?.first }; alive = a; displays = Displays(built, m.lib); plan = next; seen = key; notes = next.notes; netOf = built.circuit.nets.values.filter { it.sheet == Sheet.ROOT }.flatMap { n -> n.pins.map { it to Names.node(n.name) } }.toMap(); slots = IntArray(0) }
            if (slots.isEmpty()) { slots = IntArray(PROBES.size) { i -> touching[i].firstNotNullOfOrNull { netOf[it] }?.let { if (it == "0") GROUNDED else reader!!.slot[it] } ?: AIR }; ampSlot = reader!!.slot[Meter.CURRENT] ?: AIR; clips = (CLIPS until slots.size).any { slots[it] != AIR }; tally.reset() }
            val l = link!!; val r = reader!!; val a = alive!!; val head = LiveMemory(l.memory); val rate = if (paused) 0.0 else setup.speed; if (head.rate != rate) head.rate = rate
            val hold = clamps; val amps = BooleanArray(ScopeSet.INPUTS) { set.channels[it].amps }
            if (r.poll { t, v -> fun at(i: Int) = slots[i].let { if (it >= 0) v(it) else if (it == GROUNDED) 0f else Float.NaN }
                    scope.add(t) { i -> if (i < ScopeSet.INPUTS && amps[i]) hold[i]?.sumOf { (s, k) -> v(s) * k }?.toFloat() ?: Float.NaN else at(if (i == 4) GND else i) }; if (look.sound) a.voices.forEach { (id, s) -> if (s >= 0) pitch.getOrPut(id) { Pitch() }.add(t, v(s).toDouble()) }; if (clips) logic.add(base + t, lines.threshold) { at(CLIPS + it) }; val c = clamp; if (c != null) tally.add(t, c.sumOf { (s, k) -> v(s) * k }) else if (ampSlot >= 0) tally.add(t, v(ampSlot).toDouble()) else tally.add(t, (at(RED) - at(RED + 1)).toDouble()) }) { running = true; time = base + r.time; val t0 = System.nanoTime(); if (time >= stopAt) { paused = true; stopAt = Double.POSITIVE_INFINITY }; val broke = a.update(); if (t0 - shownAt > 60_000_000L) { shownAt = t0; displays?.let { d -> d.read(l.memory, time, a.looks); if (d.screens !== screens) screens = d.screens } }; val turned = displays?.angles.orEmpty(); looks = if (turned.isEmpty()) a.looks else a.looks + turned.mapValues { mapOf("angle" to it.value) }; troubles = a.troubles; if (r.time > 0.05) tries = 0
                if (broke.isNotEmpty() && !drawn && setup.burn) { broken = broken + broke.associateBy { it.part }; m.message = broke.first().say + ". It burned out." } }
            sing(a); capture = scope.sweep(set); listen(l, plan!!); if (m.code.breaks != marks) { marks = m.code.breaks; l.order(marks.joinToString("\n")) }
            val t = System.nanoTime(); if (t - slow > 250_000_000L) { slow = t; if (a.settle()) { march?.let { steady = it.flow.amps(a::steady) }; fresh++ }; read() }
            march?.let { w -> if (look.flow && running && !paused) { w.step(w.flow.amps(a::amps), ((t - beatAt) / 1e9f).coerceIn(0f, 0.1f), look.pace * (if (look.electrons) -1 else 1) * if (drawn) 1f else 2.5f); beat++ } }; beatAt = t
            if (t - wall > 500_000_000L) { measured = ((head.time - sim) / ((t - wall) / 1e9)).coerceAtLeast(0.0); sim = head.time; wall = t }
            if (!l.alive) { if (head.state == LiveMemory.FAILED) { // Stuck after it ran well for a while: go on from where it was, in the calmer way. A circuit that gets stuck again and again has no answer.
                    if (time - stuckAt > 0.05) stuck = 0; if (r.time < 1e-6 || ++stuck > 5) return stop(why(head.message)); stuckAt = time; hold(plan!!, r); link = null; continue }; if (++tries > 3) return stop("The simulator keeps stopping with this circuit"); hold(plan!!, r); link = null; delay(200) } // another analysis needed the simulator
        } } finally { link?.end(); if (on) { plan?.let { p -> reader?.let { hold(p, it) } } }; rest() }
    }
    private val pitch = HashMap<PartId, Pitch>(); private val speaker = Speaker()
    /** What the ear gets. A circuit that runs slower than real time still has the pitch of the real one. */
    private fun sing(a: Alive) = speaker.set(if (!look.sound || paused) emptyMap() else a.voices.mapNotNull { (id, s) -> val loud = looks[id]?.get("sound") ?: 0f; val f = if (s < 0) Mixer.OWN else pitch[id]?.hertz ?: 0.0; if (loud > 0.02f && f > 0) id to (f to loud.toDouble()) else null }.toMap())
    private fun read() { if (tally.time == 0.0) return; val x = tally.mean; val y = tally.ripple; tally.reset(); meter = when (meterMode) { MeterMode.OHMS -> "Switch the power off to measure resistance"; MeterMode.AMPS -> if (ampSlot < 0 && clamp == null) null else Units.format(x, "A") + if (y > abs(x) * 0.01 + 1e-6) ", ${Units.format(y, "A")} AC" else ""
        MeterMode.VDC -> if (x.isNaN()) null else Units.format(if (abs(x) < 1e-6) 0.0 else x, "V"); MeterMode.VAC -> if (y.isNaN()) null else Units.format(if (y < 1e-6) 0.0 else y, "V") } }
    private fun hold(plan: LivePlan, r: LiveReader) { if (r.time > 0) held = r.slot.mapValues { r.now[it.value].toDouble() }.filterValues { it.isFinite() } }
    private fun stop(why: String) { on = false; held = emptyMap(); m.message = why }
    private fun why(log: String): String { val l = log.lowercase(); return when { "singular" in l -> "This circuit has no single answer. Look for a supply that is short-circuited or two supplies joined together"; "timestep" in l || "converge" in l -> "The simulator could not find a way past this moment. Look for a short circuit"; else -> "The simulator stopped: " + (log.lines().lastOrNull { "rror" in it } ?: log.lines().lastOrNull { it.isNotBlank() } ?: "no reason given").trim().take(160) } }

    companion object { private const val AIR = -2; private const val GROUNDED = -1; private const val RED = 4; private const val GND = 6; private const val CLIPS = 7; const val OPEN = "Open, no connection" }
}
