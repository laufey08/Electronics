package bench.board

import bench.model.*
import bench.sim.*

/** Every pin that sits on the same metal as a hole. */
fun Project.pinsAt(h: Hole, lib: PartSource): List<PinRef> { val on = touching(h, lib); return breadboard.parts.flatMap { b -> val p = circuit.parts[b.part] ?: return@flatMap emptyList(); val map = lib.of(circuit, p)?.physical(p)?.pads ?: return@flatMap emptyList(); b.leads.filter { it.value in on }.mapNotNull { map[it.key] }.distinct().map { PinRef(p.id, it) } } }
val PROBES = linkedMapOf("CH1" to 0xF2C230, "CH2" to 0x35BFE0, "CH3" to 0xE066C0, "CH4" to 0x55C878, "RED" to 0xD8322A, "BLACK" to 0x26282B, /** The ground clip of the oscilloscope. */ "GND" to 0x9AA3A8, /** The clips of the logic analyser. */ "D0" to 0x9B6B43, "D1" to 0xE0524A, "D2" to 0xF08A32, "D3" to 0xF2C230, "D4" to 0x55B95B, "D5" to 0x4A90E2, "D6" to 0x9B72D8, "D7" to 0xB9BDC2)
fun Project.probe(id: String) = breadboard.probes.firstOrNull { it.id == id }
fun Project.probe(id: String, at: Hole?) = copy(breadboard = breadboard.copy(probes = breadboard.probes.filter { it.id != id } + listOfNotNull(at?.let { Probe(id, it) })))
/** A current clamp at a hole goes around the leg or the wire that is plugged in there, or in the nearest hole on the same metal. Positive runs into the part, or away along the wire. Says what it is around, and which pins' currents add up to it. */
fun Project.clamp(h: Hole, flow: Flow, lib: PartSource): Pair<String, List<Pair<PinRef, Double>>>? { val bench = Bench(breadboard); val strip = bench.strip(h); fun off(x: Hole) = if (x == h) 0 else if (strip == null || bench.strip(x) != strip) null else 1 + kotlin.math.abs(x.col - h.col) * 10 + kotlin.math.abs(x.row[0] - h.row[0])
    val legs = breadboard.parts.flatMap { b -> val p = circuit.parts[b.part]; val pads = p?.let { lib.of(circuit, it)?.physical(it)?.pads }.orEmpty(); b.leads.mapNotNull { (pad, x) -> val t = pads[pad]; val d = off(x); if (t == null || d == null) null else d to { PinRef(b.part, t).let { "into ${said(it, lib)}" to listOf(it to 1.0) } } } }
    val wires = breadboard.jumpers.flatMap { j -> listOf(Triple(j.a, j.b, 1.0), Triple(j.b, j.a, -1.0)).mapNotNull { (x, y, s) -> off(x)?.let { d -> d to { "along the wire to ${said(y)}" to flow.through(j.id).orEmpty().map { (p, k) -> p to k * s } } } } }
    return (legs + wires).minByOrNull { it.first }?.second?.invoke() }

/** The same on the drawing: every pin joined to a point of the main sheet. */
fun Project.pinsAt(at: Pt, lib: PartSource): List<PinRef> { val (nets, where) = netMap(circuit, schematic, lib); val on = where[Sheet.ROOT].orEmpty(); val id = on[at] ?: schematic.wires.firstOrNull { it.sheet == Sheet.ROOT && it.contains(at) }?.let { on[it.a] }
    return id?.let { nets[it]?.pins?.toList() } ?: pinPositions(circuit, schematic, lib, Sheet.ROOT).filter { it.second == at }.map { it.first } }
fun Project.sheetProbe(id: String) = schematic.probes.firstOrNull { it.id == id }?.at
fun Project.sheetProbe(id: String, at: Pt?) = copy(schematic = schematic.copy(probes = schematic.probes.filter { it.id != id } + listOfNotNull(at?.let { SheetProbe(id, it) })))

/** A multimeter that measures current is a wire with very little resistance between its probes; one that measures resistance sends a little current of its own. */
object Meter {
    val ID = PartId("bench-meter"); const val REF = "BENCHMETER"; val CURRENT = Names.current(REF, TerminalId("1")); private const val OWN = 10e3; const val TOP = 5e7
    private fun Project.join(pin: PinRef, own: PinRef): Project { val n = circuit.nets.values.firstOrNull { pin in it.pins }?.let { it.copy(pins = it.pins + own) } ?: NetId("${Sheet.ROOT.v}/${own.part.v}_${own.terminal.v}").let { Net(it, it.v.substringAfter('/'), Sheet.ROOT, setOf(pin, own)) }; return copy(circuit = circuit.copy(nets = circuit.nets + (n.id to n))) }
    private fun Project.add(p: Part) = copy(circuit = circuit.copy(parts = circuit.parts + (p.id to p)))
    fun inLine(p: Project, red: PinRef, black: PinRef) = p.add(Part(ID, REF, PartDefId("resistor"), values = mapOf("value" to "0.01"))).join(red, PinRef(ID, TerminalId("1"))).join(black, PinRef(ID, TerminalId("2")))
    /** The bench with its supplies switched off and 1 V behind 10 kΩ at the probes. Needs an operating point; [ohms] reads the result. */
    fun resistance(p: Project, red: PinRef, black: PinRef): Project { val off = p.circuit.parts.values.filter { it.definition.v in SOURCES || it.definition.v == "isource" || it.definition.v == "bi" }.mapTo(HashSet()) { it.id }; val v = PartId("bench-meter-v"); val mid = NetId("${Sheet.ROOT.v}/bench_meter")
        // The probes go on before the supplies come off, because a probe may sit on a supply's own pin.
        val q = p.add(Part(ID, REF, PartDefId("resistor"), values = mapOf("value" to "$OWN"))).add(Part(v, "BENCHMETERV", PartDefId("vsource"), values = mapOf("value" to "1"))).join(red, PinRef(ID, TerminalId("2"))).join(black, PinRef(v, TerminalId("-"))).without(off)
        return q.copy(circuit = q.circuit.copy(nets = q.circuit.nets + (mid to Net(mid, "bench_meter", Sheet.ROOT, setOf(PinRef(ID, TerminalId("1")), PinRef(v, TerminalId("+"))))))) }
    /** From the current that flows out of the meter. Infinite when hardly any does. */
    fun ohms(amps: Double): Double { val r = 1 / amps - OWN; return if (amps <= 0 || r > TOP) Double.POSITIVE_INFINITY else if (r < 0.005) 0.0 else r }
}
