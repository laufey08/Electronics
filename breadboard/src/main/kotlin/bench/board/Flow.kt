package bench.board

import bench.model.*
import kotlin.math.*

/** A stretch of metal between two nodes. [path] is how it is drawn; empty when the join cannot be seen, as between two ground symbols. [wires] are the wires it consists of, -1 when drawn the other way round. */
class Lane(val from: Any, val to: Any, val path: List<V3>, /** How well it conducts, compared to the others. */ val eases: Double, val wires: List<Pair<String, Int>> = emptyList()) {
    fun flipped() = Lane(to, from, path.reversed(), eases, wires.reversed().map { (w, s) -> w to -s })
}
/** Everything a current can take in one view: metal, the pins that draw from it, and the ways through parts with two pins. */
class Tracks(lanes: List<Lane>, val taps: List<Pair<PinRef, Any>>, val through: List<Pair<PinRef, List<V3>>>) {
    /** Stretches that only lead on into one another are one, so that marks run smoothly around corners. */
    val lanes: List<Lane> = run { val at = HashMap<Any, LinkedHashSet<Int>>(); val all = ArrayList<Lane?>(lanes); val fixed = taps.mapTo(HashSet()) { it.second }
        lanes.forEachIndexed { i, l -> at.getOrPut(l.from) { LinkedHashSet() } += i; at.getOrPut(l.to) { LinkedHashSet() } += i }
        for (n in at.keys.toList()) { val e = at.getValue(n).toList(); if (n in fixed || e.size != 2) continue; var a = all[e[0]]!!; var b = all[e[1]]!!; if (a.path.isEmpty() || b.path.isEmpty() || a.from == a.to || b.from == b.to) continue
            if (a.to != n) a = a.flipped(); if (b.from != n) b = b.flipped(); all[e[0]] = Lane(a.from, b.to, a.path + b.path.drop(1), 1 / (1 / a.eases + 1 / b.eases), a.wires + b.wires); all[e[1]] = null; at.remove(n); at.getValue(b.to).let { it -= e[1]; it += e[0] } }
        all.filterNotNull() }
}

/** The wires, strips and parts of the breadboard as paths for current. */
fun Project.benchTracks(lib: PartSource): Tracks { val l = breadboard; val bench = Bench(l); val scene = Scene(this, lib); val placer = Placer(this, lib); val lanes = ArrayList<Lane>(); val taps = ArrayList<Pair<PinRef, Any>>(); val through = ArrayList<Pair<PinRef, List<V3>>>()
    for (j in l.jumpers) lanes += Lane(j.a, j.b, scene.path(j) ?: continue, 1.0, listOf(j.id to 1))
    // Inside the board the metal runs from hole to hole.
    (l.parts.flatMap { it.leads.values } + l.jumpers.flatMap { listOf(it.a, it.b) }).distinct().mapNotNull { h -> bench.strip(h)?.let { it to h } }.groupBy({ it.first }, { it.second }).values.forEach { s -> s.sortedWith(compareBy({ it.col }, { it.row })).zipWithNext { a, b -> lanes += Lane(a, b, listOf(placer.end(a)!!, placer.end(b)!!).map { it + V3(0f, 0.4f, 0f) }, 1000.0) } }
    for (b in l.parts) { val part = circuit.parts[b.part] ?: continue; val d = lib.of(circuit, part) ?: continue; val pads = d.physical(part).pads; for ((t0, p) in b.leads.entries.filter { it.key in pads }.groupBy { pads.getValue(it.key) }) { val t = t0 ?: continue; taps += PinRef(b.part, t) to p[0].value; p.drop(1).forEach { lanes += Lane(p[0].value, it.value, emptyList(), 1000.0) } }
        val s = placer.shape(part) ?: continue; val ends = d.terminals.toList(); if (ends.size != 2 || b.leads.size != 2 || s.legs is Free) continue; val at = ends.map { t -> b.leads.entries.firstOrNull { pads[it.key] == t }?.value?.let(placer::end) ?: return@map null }; val x = at[0] ?: continue; val y = at[1] ?: continue; val up = V3(0f, min(s.size.y * 0.55f, 6f), 0f)
        through += PinRef(b.part, ends[0]) to listOf(x, x + up, y + up, y) }
    return Tracks(lanes, taps, through) }

/** The same for the drawing of a sheet, in grid steps. */
fun Project.sheetTracks(lib: PartSource, sheet: SheetId = Sheet.ROOT): Tracks { val wires = schematic.wires.filter { it.sheet == sheet && it.a != it.b }; val labels = schematic.labels.filter { it.sheet == sheet && it.kind != LabelKind.BUS }; val pins = pinPositions(circuit, schematic, lib, sheet); fun v(p: Pt) = V3(p.x.toFloat(), p.y.toFloat(), 0f)
    val points = (pins.map { it.second } + labels.map { it.at } + wires.flatMap { listOf(it.a, it.b) }).distinct(); val lanes = ArrayList<Lane>()
    for (w in wires) points.filter { w.contains(it) }.sortedBy { abs(it.x - w.a.x) + abs(it.y - w.a.y) }.zipWithNext { a, b -> lanes += Lane(a, b, listOf(v(a), v(b)), 1.0 / (v(b) - v(a)).length, listOf(w.id to 1)) }
    for (l in labels) lanes += Lane(l.at, "label:" + if (l.kind == LabelKind.GROUND || l.name == GROUND || l.name.equals("gnd", true)) GROUND else l.name.lowercase(), emptyList(), 1000.0)
    return Tracks(lanes, pins.filter { it.first.part in circuit.parts }, pins.groupBy { it.first.part }.values.filter { it.size == 2 }.map { p -> val d = lib.of(circuit, circuit.parts.getValue(p[0].first.part)); val (a, b) = if (d?.terminals?.firstOrNull() == p[1].first.terminal) p.reversed() else p; a.first to listOf(v(a.second), v(b.second)) }) }

/**
 * Kirchhoff's current law on the drawn metal: what the pins take out of each piece has to arrive through it. Where several ways lead to the same place they share.
 * The current in each lane is a fixed mix of pin currents, worked out once, because only those change while the circuit runs.
 */
class Flow(val tracks: Tracks) {
    private class Mix(val tap: IntArray, val part: DoubleArray)
    private val mixes: List<Mix>
    /** The paths that can be seen: first the metal, then the parts. */
    val paths: List<List<V3>> = tracks.lanes.map { it.path } + tracks.through.map { it.second }
    val lengths = FloatArray(paths.size) { paths[it].zipWithNext { a, b -> (b - a).length }.sum() }
    /** The point [d] along a path, and the direction there. */
    fun spot(k: Int, d: Float): Pair<V3, V3> { val p = paths[k]; var s = 0; var gone = 0f; while (s < p.size - 2 && gone + (p[s + 1] - p[s]).length < d) { gone += (p[s + 1] - p[s]).length; s++ }; val leg = p[s + 1] - p[s]; val l = max(leg.length, 1e-6f); return p[s] + leg * ((d - gone) / l).coerceIn(0f, 1f) to leg * (1 / l) }
    /** The path from [a] to [b], with its corners. */
    fun piece(k: Int, a: Float, b: Float): List<V3> { val out = arrayListOf(spot(k, a).first); var gone = 0f; for ((p, q) in paths[k].zipWithNext()) { gone += (q - p).length; if (gone > a && gone < b) out += q }; return out + spot(k, b).first }
    private val ofWire = HashMap<String, Pair<Int, Int>>()
    init { val uf = UnionFind<Any>(); tracks.lanes.forEach { uf.join(it.from, it.to) }; val taps = tracks.taps.withIndex().groupBy { uf.find(it.value.second) }; val out = arrayOfNulls<Mix>(tracks.lanes.size)
        for ((root, ls) in tracks.lanes.withIndex().groupBy { uf.find(it.value.from) }) { val at = LinkedHashMap<Any, Int>(); fun n(x: Any) = at.getOrPut(x) { at.size }
            for ((_, l) in ls) { n(l.from); n(l.to) }
            val a = Array(at.size) { DoubleArray(at.size) }
            for ((_, l) in ls) { val x = n(l.from); val y = n(l.to); if (x == y) continue; a[x][x] += l.eases; a[y][y] += l.eases; a[x][y] -= l.eases; a[y][x] -= l.eases }
            // Only differences count. Tying one node down makes the matrix invertible without changing any.
            a[0][0] += 1.0; val inv = invert(a); val here = taps[root].orEmpty()
            for ((k, l) in ls) { val x = n(l.from); val y = n(l.to); val m = here.map { (i, t) -> i to l.eases * (inv[y][n(t.second)] - inv[x][n(t.second)]) }.filter { x != y && abs(it.second) > 1e-9 }; out[k] = Mix(IntArray(m.size) { m[it].first }, DoubleArray(m.size) { m[it].second }) } }
        mixes = out.map { it!! }; tracks.lanes.forEachIndexed { k, l -> l.wires.forEach { (w, s) -> ofWire.putIfAbsent(w, k to s) } } }
    /** Amperes along every path, given the current into every pin. */
    fun amps(pin: (PinRef) -> Double): FloatArray { val i = DoubleArray(tracks.taps.size) { pin(tracks.taps[it].first) }; val m = mixes.size
        return FloatArray(paths.size) { k -> if (k < m) { val x = mixes[k]; var s = 0.0; for (j in x.tap.indices) s += i[x.tap[j]] * x.part[j]; s.toFloat() } else pin(tracks.through[k - m].first).toFloat() } }
    /** What a clamp meter around the metal at [p] encloses: pins and how much of each one's current. Positive runs right or down. Null when nothing is there. */
    fun clamp(p: V3): List<Pair<PinRef, Double>>? { var best = -1; var least = 0.6f; var way = 1.0
        for ((k, q) in paths.withIndex()) for (s in 0 until q.size - 1) { val d = q[s + 1] - q[s]; val l = d.length; if (l < 1e-6f) continue; val t = ((p - q[s]).dot(d) / (l * l)).coerceIn(0f, 1f); val off = (q[s] + d * t - p).length + if (k < mixes.size) 0f else 0.3f; if (off < least - 1e-4f) { least = off; best = k; way = if (d.x > 1e-3f || abs(d.x) <= 1e-3f && d.y > 0) 1.0 else -1.0 } }
        return if (best < 0) null else if (best < mixes.size) mixes[best].let { m -> m.tap.indices.map { tracks.taps[m.tap[it]].first to m.part[it] * way } } else listOf(tracks.through[best - mixes.size].first to way) }
    /** What flows through one wire from its first end to its second: pins and how much of each one's current. */
    fun through(id: String): List<Pair<PinRef, Double>>? = ofWire[id]?.let { (k, s) -> mixes[k].let { m -> m.tap.indices.map { tracks.taps[m.tap[it]].first to m.part[it] * s } } }
    /** Current through one wire, from its first end to its second. A wire with branches on it has several; this is the first. */
    fun wire(id: String, amps: FloatArray): Float? = ofWire[id]?.let { (k, s) -> amps.getOrNull(k)?.times(s) }
}
private fun invert(m: Array<DoubleArray>): Array<DoubleArray> { val n = m.size; val a = Array(n) { m[it].copyOf(2 * n).also { r -> r[n + it] = 1.0 } }
    for (c in 0 until n) { val p = (c until n).maxBy { abs(a[it][c]) }; val t = a[c]; a[c] = a[p]; a[p] = t; val d = a[c][c]; for (k in c until 2 * n) a[c][k] /= d; for (r in 0 until n) if (r != c) { val f = a[r][c]; if (f != 0.0) for (k in c until 2 * n) a[r][k] -= f * a[c][k] } }
    return Array(n) { a[it].copyOfRange(n, 2 * n) } }

/** Marks that travel along the paths, faster for more current. A picture to help understanding: real electrons crawl, and ten times the current moves the marks only a little faster, so that microamperes and amperes can be seen side by side. */
class March(val flow: Flow, /** Between two marks, about. */ gap: Float) {
    /** A whole number of marks fits on every path, so that one enters the next path exactly when one leaves. Very short paths only show a mark passing. */
    val gaps = FloatArray(flow.paths.size) { val l = flow.lengths[it]; if (l < gap * 0.6f) gap else l / (l / gap).roundToInt() }
    /** How far the marks have gone to the next one's place, 0 to 1. Paths in a row carry the same current, so they stay in step. */
    private val at = FloatArray(flow.paths.size); private val nominal = gap; private var ahead = 1f; var amps = FloatArray(flow.paths.size); private set
    /** The largest current lately. Next to it a leak through a diode that is off is nothing, and showing it would only mislead. */ private var peak = 0f
    fun step(now: FloatArray, seconds: Float, /** Negative to go against the current, as electrons do. */ pace: Float) { amps = now; ahead = if (pace < 0) -1f else 1f; peak = max(peak * exp(-seconds / 2), now.maxOfOrNull { if (it.isFinite()) abs(it) else 0f } ?: 0f); for (k in at.indices) at[k] = (at[k] + speed(now[k]) * pace * seconds / nominal).mod(1f) }
    /** Every mark of a path: where it is and which way it goes. */
    fun marks(k: Int, each: (V3, V3) -> Unit) { if (speed(amps[k]) == 0f) return; val way = sign(amps[k]) * ahead; val end = flow.lengths[k]; var d = at[k] * gaps[k]; while (d < end) { val (p, dir) = flow.spot(k, d); each(p, dir * way); d += gaps[k] } }
    /** The same as pieces of the path, each [share] of the way to the next and trailing behind its mark. Cut into [parts], numbered from the end of the tail, so that it can fade. */
    fun trails(k: Int, share: Float, parts: Int, each: (Int, List<V3>) -> Unit) { if (speed(amps[k]) == 0f) return; val g = gaps[k]; val end = flow.lengths[k]; val way = sign(amps[k]) * ahead; val bit = share * g / parts; var d = (at[k] - 1) * g
        while (d < end + g) { for (j in 0 until parts) { val p = d - way * bit * j; val q = d - way * bit * (j + 1); val a = max(min(p, q), 0f); val b = min(max(p, q), end); if (b - a > 1e-3f) each(parts - 1 - j, flow.piece(k, a, b)) }; d += g } }
    /** Lengths per second: nothing below a tenth of a microampere or a ten-thousandth of the largest current, twelve at an ampere. */
    fun speed(i: Float) = if (!i.isFinite() || abs(i) < max(1e-7f, peak * 1e-4f)) 0f else sign(i) * (1.5f + 1.5f * (log10(abs(i)) + 7).coerceIn(0f, 8f))
}
