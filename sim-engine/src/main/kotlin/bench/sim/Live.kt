package bench.sim

import bench.model.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

/** One way to start a run. It counts as working once it got past [enough] seconds. */
class LiveStart(val command: String, val extra: List<String> = emptyList(), val enough: Double = 1e-4)
class LiveJob(val lines: List<String>, val wanted: List<String>, val starts: List<LiveStart>, val ltspice: Boolean = false)

/** A run that goes on until [end]. Whoever holds it reads [memory] and sends orders from [LivePlan.change]. */
interface LiveLink { val memory: ByteBuffer; /** False once nothing will be written any more. */ val alive: Boolean; fun order(o: String); fun end() }
interface LiveRunner { /** Blocks while the simulator starts. */ fun live(job: LiveJob): LiveLink }

/** A live run on a thread of its own in this process. [lock] keeps it apart from other runs of the same engine. */
class LiveRun(engine: SpiceEngine, job: LiveJob, override val memory: ByteBuffer, lock: Any, onDead: () -> Unit = {}) : LiveLink {
    private val orders = java.util.concurrent.LinkedBlockingQueue<String>()
    private val worker = Thread({ synchronized(lock) { try { if (SpiceEngine.END in orders) LiveMemory(memory).state = LiveMemory.ENDED else engine.live(job, memory, orders) } catch (e: EngineDiedException) { onDead() } } }, "live").apply { isDaemon = true; start() }
    // The engine looks at its orders only when it is stopped, and forgets a stop that comes before it has begun, so it is stopped until the orders are taken.
    init { Thread({ while (worker.isAlive) { if (orders.isNotEmpty()) NativeSpice.liveNudge(); Thread.sleep(5) } }, "live-orders").apply { isDaemon = true; start() } }
    override val alive get() = worker.isAlive
    override fun order(o: String) { orders += o }
    override fun end() = order(SpiceEngine.END)
    fun join() = worker.join()
}

/** The first bytes of the memory that the simulator writes and the app reads. benchsim.cpp has the same layout. */
class LiveMemory(memory: ByteBuffer) {
    val b: ByteBuffer = memory.duplicate().order(ByteOrder.nativeOrder())
    val written get() = b.getLong(0); val time get() = b.getDouble(8)
    /** How fast simulated time should go: 1 is real time, 0 stands still. The app sets it, the simulator follows. */
    var rate: Double get() = b.getDouble(16); set(v) { b.putDouble(16, v) }
    var state: Int get() = b.getInt(24); set(v) { b.putInt(24, v) }
    val record get() = b.getInt(32); val capacity get() = b.getInt(36)
    var message: String get() = ByteArray(b.getInt(TEXT).coerceIn(0, HEAD - TEXT - 4)) { b.get(TEXT + 4 + it) }.decodeToString()
        set(v) { val t = v.takeLast(1500).encodeToByteArray().takeLast(HEAD - TEXT - 4); t.forEachIndexed { i, x -> b.put(TEXT + 4 + i, x) }; b.putInt(TEXT, t.size) }
    companion object { const val HEAD = 4096; private const val TEXT = 64; const val STARTING = 0; const val RUNNING = 1; const val ENDED = 2; const val FAILED = 3 }
}

/**
 * Takes the new steps out of the shared memory, once per picture.
 * It only reads what was already finished at the call before. That is one picture late, but it can never see a half-written step, whatever order the processor writes in.
 */
class LiveReader(memory: ByteBuffer, names: List<String>, /** Pairs of signals to multiply step by step, for power. */ private val pairs: List<Pair<Int, Int>> = emptyList(), /** Pairs of signals whose largest distance matters. */ private val gaps: List<Pair<Int, Int>> = emptyList()) {
    private val head = LiveMemory(memory); private val b = head.b; val slot = names.withIndex().associate { it.value to it.index }; private val n = names.size
    private var safe = 0L; private var next = 0L; private var last = Double.NaN
    /** For each signal over the time since the call before: average, mean of squares, lowest, highest and last value. */
    val mean = DoubleArray(n); val square = DoubleArray(n); val low = FloatArray(n); val high = FloatArray(n); val now = FloatArray(n) { Float.NaN }; val product = DoubleArray(pairs.size); val apart = FloatArray(gaps.size)
    var time = 0.0; private set; var steps = 0; private set; var span = 0.0; private set
    /** [each] sees every step: its time, and a way to read any signal at it. */
    fun poll(each: ((Double, (Int) -> Float) -> Unit)? = null): Boolean {
        val upTo = safe; safe = head.written; if (safe < upTo) { next = 0; last = Double.NaN; return false } // a new run began
        if (upTo <= next) { steps = 0; return false }; val cap = head.capacity; val size = head.record; if (safe - next > cap - cap / 8) next = safe - cap + cap / 8; if (next >= upTo) { steps = 0; return false }
        mean.fill(0.0); square.fill(0.0); product.fill(0.0); apart.fill(0f); low.fill(Float.POSITIVE_INFINITY); high.fill(Float.NEGATIVE_INFINITY); var sum = 0.0; steps = (upTo - next).toInt()
        // Averages need no more than some two thousand points a picture; a scope still gets every one.
        val every = max(1L, (upTo - next) / 2000)
        for (k in next until upTo) { val at = LiveMemory.HEAD + (k % cap).toInt() * size; val t = b.getDouble(at); if (each != null) each(t) { s -> b.getFloat(at + 8 + 4 * s) }
            if ((k - next) % every != 0L && k != upTo - 1) continue; val dt = if (last.isNaN() || t < last) 0.0 else t - last; last = t; sum += dt
            for (i in 0 until n) { val v = b.getFloat(at + 8 + 4 * i); mean[i] += v * dt; square[i] += v.toDouble() * v * dt; if (v < low[i]) low[i] = v; if (v > high[i]) high[i] = v; now[i] = v }
            for (i in pairs.indices) product[i] += now[pairs[i].first].toDouble() * now[pairs[i].second] * dt
            for (i in gaps.indices) apart[i] = max(apart[i], abs(now[gaps[i].first] - now[gaps[i].second])) }
        for (i in 0 until n) if (sum > 0) { mean[i] /= sum; square[i] /= sum } else { mean[i] = now[i].toDouble(); square[i] = mean[i] * mean[i] }
        for (i in pairs.indices) if (sum > 0) product[i] /= sum else product[i] = now[pairs[i].first].toDouble() * now[pairs[i].second]
        time = last; span = sum; next = upTo; return true
    }
}

/** Something to see or hear on a running part: the voltage between two points inside it, times [scale]. [kind] tells how it is shown. */
class Show(val kind: String, val plus: String, val minus: String, val scale: Double)

/** What to simulate for a circuit that is plugged together, and how to change it while it runs. [project] is `Project.built`. */
class LivePlan(val project: Project, private val lib: PartSource, /** Shorter steps than needed (below 1) show more, longer ones run faster. */ private val fineness: Double = 1.0, /** Pins that a probe touches. */ watched: Set<PinRef> = emptySet()) {
    private val free: Chips.Free = Chips.loose(project, lib, watched); private val loose: Set<PinRef> = free.pins
    private val deck = write(project)
    /** No supply on a bench gives endless current. Without a limit of its own it stops at [BENCH_AMPS], so a short circuit is a warning and not a circuit without a solution. */
    private fun limited(p: Project) = p.copy(circuit = p.circuit.copy(parts = p.circuit.parts.mapValues { (_, x) -> if (x.definition.v !in SOURCES || lib.of(p.circuit, x)?.fields?.none { it.key == "limit" } != false || Units.parse(x.values["limit"] ?: "0")?.value != 0.0) x else x.copy(values = x.values + ("limit" to "$BENCH_AMPS")) }))
    private fun write(q: Project): SpiceDeck = limited(q).let { p -> NetlistWriter(p, lib, loose = loose).write(DirectiveParser.parse(p.schematic.directives.map { it.text }.filter { !it.trim().startsWith(".ic", true) })).let { d -> if (free.lines.isEmpty()) d else SpiceDeck(d.lines.take(1) + free.lines + d.lines.drop(1), d.problems, d.notes, d.usesImported) } }
    val problems get() = deck.problems; val notes get() = deck.notes; val lines get() = deck.lines
    private val nets = project.circuit.nets.values.filter { it.sheet == Sheet.ROOT }; private val netOf = nets.flatMap { n -> n.pins.map { it to Names.node(n.name) } }.toMap()
    /** What the running parts show, by part and by name. */
    val shows: Map<PartId, Map<String, Show>> = project.circuit.parts.values.filter { it.sheet == Sheet.ROOT && it.model == null }.mapNotNull { p -> val d = lib.of(project.circuit, p) ?: return@mapNotNull null
        if (d.shows.isEmpty() || pins(p).none { netOf[PinRef(p.id, it)] != null }) null else p.id to d.shows.mapValues { (_, t) -> show(p, d, t) } }.toMap()
    private fun show(p: Part, d: PartDefinition, text: String): Show { val w = text.split(' ', limit = 4); val ref = Names.element(p.refDes); val scope = ParamScope(project.circuit.params); val last = pins(p).last()
        fun point(s: String) = when { s == "0" -> s; s.startsWith("I<") -> Names.current(p.refDes, TerminalId(s.drop(2).dropLast(1)))
            s.startsWith("<") -> TerminalId(s.drop(1).dropLast(1)).let { t -> if (t != last) Names.inner(p.refDes, t) else netOf[PinRef(p.id, t)] ?: "nc_${ref}_${Names.node(t.v)}" }; else -> s.replace("@", ref) }
        return Show(w[0], point(w[1]), point(w[2]), w.getOrNull(3)?.let { e -> runCatching { Expr.eval(e) { k -> scope.value(p.values[k] ?: d.fields.first { it.key == k }.default) } }.getOrNull() } ?: 1.0) }
    val wanted: List<String> = (nets.map { Names.node(it.name) }.filter { it != "0" } + project.circuit.parts.values.filter { it.sheet == Sheet.ROOT }.flatMap { p -> pins(p).dropLast(1).filter { PinRef(p.id, it) !in loose }.map { Names.current(p.refDes, it) } } + shows.values.flatMap { it.values }.flatMap { listOf(it.plus, it.minus) }.filter { it != "0" }).distinct()
    private fun pins(p: Part) = lib.of(project.circuit, p)?.terminals?.toList().orEmpty()
    fun node(pin: PinRef): String? = netOf[pin]
    /** The current into a pin is one signal, or for the last pin the sum of the others turned round. */
    fun current(pin: PinRef): Pair<List<String>, Int>? { val p = project.circuit.parts[pin.part] ?: return null; val t = pins(p); if (pin.terminal !in t || pin in loose) return null; return if (pin.terminal != t.last()) listOf(Names.current(p.refDes, pin.terminal)) to 1 else t.dropLast(1).filter { PinRef(p.id, it) !in loose }.map { Names.current(p.refDes, it) } to -1 }

    /** Steps short enough to draw the fastest source properly. Everything else ngspice finds out by itself. */
    val step: Double get() { val f = lines.mapNotNull { l -> val w = l.lowercase(); val a = wave.find(w)?.let { m -> m.groupValues[2].trim().split(Regex("[\\s,]+")).map { it.toDoubleOrNull() ?: 0.0 } } ?: return@mapNotNull if (w[0] == 'b' && "time" in w.replace("time>0", "")) 2000.0 else null
        when (wave.find(w)!!.groupValues[1]) { "sin" -> a.getOrNull(2); "sffm" -> a.getOrNull(2)?.let { it + abs((a.getOrNull(3) ?: 0.0) * (a.getOrNull(4) ?: 0.0)) }; "am" -> a.getOrNull(3); "pulse" -> a.getOrNull(6)?.takeIf { it > 0 }?.let { 0.4 / it }; "trnoise" -> a.getOrNull(1)?.takeIf { it > 0 }?.let { 0.02 / it }; else -> null } }.maxOrNull() ?: 0.0
        return min(1e-3, if (f > 0) 1 / (50 * f) else 1.0) * fineness }

    /** Power is switched on at time 0, or the run goes on from the voltages in [from], for instance after a part was added. */
    fun job(from: Map<String, Double> = emptyMap(), /** Begin as if the power had been on for a long time. */ settled: Boolean = false, /** Breakpoints, as orders to the chips. */ first: List<String> = emptyList(), /** The last run got stuck: go on in the calmer way. */ stuck: Boolean = false): LiveJob { val s = step; val t = "tran $s 1e7 0 $s"; val known = from.filter { (k, v) -> k in wanted && v.isFinite() && '#' !in k }
        // Every pin but the last has a meter in front of it, so the part itself hangs on a point of its own.
        val inner = project.circuit.parts.values.filter { it.sheet == Sheet.ROOT }.flatMap { p -> pins(p).dropLast(1).mapNotNull { t -> known[node(PinRef(p.id, t))]?.let { Names.inner(p.refDes, t) to it } } }
        val ic = (known.toList() + inner).chunked(20).map { c -> ".ic " + c.joinToString(" ") { (n, v) -> "v($n)=$v" } }
        val ways = listOf(LiveStart("$t uic", ic), LiveStart(t), LiveStart("$t uic", ic + ".options method=gear itl1=500 itl4=200"), LiveStart(t, listOf(".options method=gear reltol=0.01 abstol=1n vntol=10u itl1=1000 itl4=300")))
        val deck = if (from.isEmpty()) lines else write(charged(from)).lines.let { listOf(it[0], Chips.KEEP) + it.drop(1) }
        return LiveJob(deck.take(1) + first + deck.drop(1), wanted, if (stuck) listOf(ways[2], ways[0], ways[3], ways[1]) else if (settled && from.isEmpty()) listOf(ways[1], ways[3], ways[0], ways[2]) else ways) }

    /** Capacitors keep their voltage and coils their current. */
    private fun charged(from: Map<String, Double>): Project = project.copy(circuit = project.circuit.copy(parts = project.circuit.parts.mapValues { (_, p) -> val t = pins(p); if (t.size != 2 || lib.of(project.circuit, p)?.fields?.none { it.key == "ic" } != false) return@mapValues p
        fun v(x: TerminalId) = when (val n = node(PinRef(p.id, x))) { null -> null; "0" -> 0.0; else -> from[n] }
        val x = if (lib.of(project.circuit, p)!!.spice?.lines?.first()?.startsWith("l") == true) from[Names.current(p.refDes, t[0])] else v(t[0])?.let { a -> v(t[1])?.let { a - it } }
        if (x == null || !x.isFinite()) p else p.copy(values = p.values + ("ic" to java.math.BigDecimal(x).toPlainString())) }))

    companion object {
        const val BENCH_AMPS = 10
        private val wave = Regex("\\b(sin|pulse|sffm|am|trnoise)\\s*\\(([^)]*)\\)")
        /** The orders that turn a running [old] into [new], or null when the circuit itself changed and a new run is needed. */
        fun change(old: LivePlan, new: LivePlan): List<String>? { if (old.lines.size != new.lines.size || old.wanted != new.wanted) return null; if (new.step < old.step * 0.99) return null
            return old.lines.zip(new.lines).drop(1).filter { (a, b) -> a != b }.map { (a, b) -> alter(a, b) ?: return null } }
        private fun alter(a: String, b: String): String? { if (b.startsWith(Chips.FLASH) || b.startsWith(Chips.SET)) return b.takeIf { it.length < 200_000 && it.split(' ').take(if (it.startsWith(Chips.SET)) 3 else 2) == a.split(' ').take(if (it.startsWith(Chips.SET)) 3 else 2) }; val x = a.trim().split(Regex("\\s+"), 4); val y = b.trim().split(Regex("\\s+"), 4); if (x.size < 4 || y.size < 4 || x.take(3) != y.take(3)) return null; val name = y[0].lowercase(); val v = y[3].trim()
            return when (name[0]) { 'r', 'c', 'l' -> { val p = x[3].split(' ', limit = 2); val q = v.split(' ', limit = 2); if (p.drop(1) != q.drop(1)) null else q[0].toDoubleOrNull()?.let { "alter $name = $it" } }
                'v', 'i' -> v.toDoubleOrNull()?.takeIf { x[3].trim().toDoubleOrNull() != null }?.let { "alter $name dc = $it" } ?: source.matchEntire(v)?.let { m -> val k = m.groupValues[1].lowercase(); if (source.matchEntire(x[3].trim())?.let { it.groupValues[1].lowercase() == k && it.groupValues[3] == m.groupValues[3] && "r=" !in m.groupValues[3] /* the engine loses its place in a list that repeats */ } != true) null else "alter $name $k = [ ${m.groupValues[2].trim().replace(',', ' ')} ]" }
                else -> null } }
        private val source = Regex("(?i)(sin|pulse|exp|sffm|am|pwl)\\s*\\(([-+0-9.eE\\s,]*)\\)(.*)")
    }
}
