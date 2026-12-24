package bench.sim

import bench.library.PartLibrary
import bench.model.*

/** Which parts were measured by which test; tools/parts_md.py puts this into PARTS.md. Only meaningful after a run in which every test passed. */
object Tested {
    private val file = java.io.File("build/tested.txt").apply { parentFile.mkdirs() }
    fun add(part: String) { Throwable().stackTrace.firstOrNull { ' ' in it.methodName && it.className.startsWith("bench.sim") }?.let { file.appendText("$part\t${it.methodName.substringBefore('$')}\n") } }
}

/** Builds circuits for tests by naming nets, without drawing them. */
class Build(val name: String = "test") {
    val parts = LinkedHashMap<PartId, Part>(); val pins = LinkedHashMap<String, MutableSet<PinRef>>(); val text = ArrayList<String>(); val models = ArrayList<ImportedModel>(); val programs = ArrayList<Firmware>()
    /** [at] is "terminal=net terminal=net"; the short form "a b" follows the part's own pin order. */
    fun add(ref: String, def: String, at: String, vararg values: Pair<String, String>, tol: Double? = null, model: ModelRef? = null) = apply {
        val d = lib[def]; val id = PartId(ref); parts[id] = Part(id, ref, d.id, values = values.toMap(), tolerance = tol, model = model)
        val w = at.trim().split(Regex("\\s+")); val terms = d.terminals.toList()
        w.forEachIndexed { i, s -> val (t, n) = if ('=' in s) s.substringBeforeLast("=") to s.substringAfterLast("=") else terms[i].v to s
            check(TerminalId(t) in terms) { "$ref has no pin $t, only ${terms.map { it.v }}" }
            if (n != "nc") pins.getOrPut(n) { LinkedHashSet() } += PinRef(id, TerminalId(t)) }
    }
    fun text(vararg s: String) = apply { text += s }
    /** Nets become same-named labels sitting on each pin, so the normal drawing-to-nets path is tested too. */
    fun project(): Project {
        val sym = ArrayList<SchSymbol>(); val labels = ArrayList<Label>(); var y = 0
        for (p in parts.values) lib.find(p.definition)!!.units.forEachIndexed { u, unit ->
            val at = Placement(Pt(0, y)); sym += SchSymbol(p.id, u, Sheet.ROOT, at); y += 100
            unit.pins.forEach { pin -> pins.entries.firstOrNull { PinRef(p.id, pin.t) in it.value }?.let { labels += Label("l${labels.size}", Sheet.ROOT, at.apply(Pt(pin.x, pin.y)), it.key, LabelKind.NET) } }
        }
        return Project("t", name, Circuit(parts = parts.toMap()), SchematicLayout(sym, labels = labels, directives = text.mapIndexed { i, t -> Directive("d$i", Sheet.ROOT, Pt(0, 0), t) }), models = models, firmware = programs).withNets(lib)
    }
    fun run(command: String, spread: Spread? = null): Out { val p = project(); val r = sim.simulate(p, command, spread); java.io.File("build/decks").apply { mkdirs() }.resolve("$name.cir").writeText(r.deck.joinToString("\n")); check(r.ok) { r.problems.joinToString("\n") + "\n" + r.notes + "\n" + r.log.takeLast(1500) + "\n" + r.deck.joinToString("\n") }; parts.values.firstOrNull { it.refDes == "U1" }?.let { Tested.add(it.definition.v) }; return Out(p, r) }

    class Out(val project: Project, val result: SimResult) {
        fun plot(kind: String, run: Int = 0) = result.runs[run].plots.first { it.kind == kind }
        fun sig(kind: String, run: Int = 0) = Signals(project, lib, plot(kind, run))
        fun v(net: String) = sig("op").voltage(net)!!.re[0]
        fun i(ref: String, t: String? = null) = sig("op").current(ref, t)!!.re[0]
        fun flow(ref: String, pin: String) = Wave(plot("tran", 0).sweep!!, sig("tran", 0).current(ref, pin)!!.re)
        fun wave(net: String, run: Int = 0) = Wave(plot("tran", run).sweep!!, sig("tran", run).voltage(net)!!.re)
        fun gain(net: String, run: Int = 0): Wave { val s = sig("ac", run).voltage(net)!!; return Wave(plot("ac", run).sweep!!, DoubleArray(s.size) { s.mag(it) }) }
    }
    class Wave(val x: DoubleArray, val y: DoubleArray) {
        fun at(t: Double): Double { val i = x.indexOfFirst { it >= t }.coerceAtLeast(1); val f = (t - x[i - 1]) / (x[i] - x[i - 1]); return y[i - 1] + f * (y[i] - y[i - 1]) }
        /** Every place where the signal passes [level] in the given direction. */
        fun crossings(level: Double, rising: Boolean = true) = (1 until x.size).filter { if (rising) y[it - 1] < level && y[it] >= level else y[it - 1] > level && y[it] <= level }
            .map { x[it - 1] + (level - y[it - 1]) / (y[it] - y[it - 1]) * (x[it] - x[it - 1]) }
        fun frequency(level: Double): Double { val c = crossings(level).drop(1); check(c.size >= 2) { "only ${c.size} crossings of $level; range ${y.min()}..${y.max()}" }; return (c.size - 1) / (c.last() - c.first()) }
        fun after(t: Double) = Wave(x.filter { it >= t }.toDoubleArray(), y.filterIndexed { i, _ -> x[i] >= t }.toDoubleArray())
    }
    companion object {
        val lib = PartLibrary.bundled()
        private val dir = System.getProperty("bench.codemodels")
        init { System.loadLibrary("benchsim") }
        val engine = SpiceEngine(java.io.File(dir).listFiles()!!.filter { it.name.startsWith("libcm_") }.map { it.path }.sorted())
        /** ngspice cannot continue after a fatal error in this process, so later tests must name the circuit that caused it. */
        private var killer: String? = null
        /** The engine cannot be interrupted from inside, so a run that hangs is written to a file and ends the test process. */
        @Volatile private var busy: Pair<Long, String>? = null
        init { Thread { while (true) { Thread.sleep(500); busy?.let { (t, deck) -> if (System.nanoTime() - t > 60e9) { java.io.File("build/hung.cir").writeText(deck); Runtime.getRuntime().halt(77) } } } }.apply { isDaemon = true }.start() }
        val sim = Simulator(lib) { l, s, lt ->
            killer?.let { error("engine already dead, killed by $it") }
            busy = System.nanoTime() to (l.joinToString("\n") + "\n* " + s)
            try { engine.run(l, s, lt).also { busy = null } } catch (e: EngineDiedException) { killer = l.first() + " :: " + e.log.lines().filter { "stderr" in it }.joinToString(" | ") + "\n" + l.joinToString("\n"); throw e }
        }
    }
}
