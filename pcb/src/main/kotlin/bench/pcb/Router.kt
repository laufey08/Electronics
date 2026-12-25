package bench.pcb

import bench.model.*
import com.github.micycle1.clipper2.core.Path64
import kotlin.math.*

/** What the autorouter made. [left] are the connections it found no way for. */
class Routed(val tracks: List<Track>, val vias: List<Via>, val left: List<Guide>, /** Connections that had to be thinner than the rule for their net. */ val narrow: Int, val rounds: Int)

/**
 * Draws the missing connections. The board is a fine grid of points on every copper layer. A search from pad to pad takes the cheapest way,
 * where length, corners and vias cost. At first tracks of different nets may cross, at a price. Then every net that crosses another
 * is taken up and laid again while crowded points get dearer round by round, until each net finds a way of its own. (The method is known as negotiated congestion.)
 * What is on the board already stays, and is an obstacle.
 */
class Router(private val v: BoardView, private val nets: Set<NetId>? = null, private val rounds: Int = 60, private val seconds: Int = 120, private val stop: () -> Boolean = { false }, private val progress: (Float, String) -> Unit = { _, _ -> }) {
    private val r = v.rules; private val layers = v.layers; private val lay = layers.size; private val guides = v.guides.filter { nets == null || it.net in nets }
    private val area: Box = (v.outline?.let { o -> Box(o.minOf { it.x }, o.minOf { it.y }, o.maxOf { it.x }, o.maxOf { it.y }) } ?: v.copper.map { it.blob.box }.reduceOrNull(Box::plus)?.grow(mm(5.0)) ?: Box(0, 0, MM, MM))
    // Fine enough to pass between the pins of a chip, but not so fine that a large board takes for ever.
    private val g: Long = longArrayOf(127_000, 158_750, 254_000, 317_500, 508_000).first { s -> (area.w / s) * (area.h / s) * lay <= 3_000_000 || s == 508_000L }
    private val x0 = Math.floorDiv(area.l, g) * g; private val y0 = Math.floorDiv(area.t, g) * g; private val w = ((area.r - x0) / g + 2).toInt(); private val h = ((area.b - y0) / g + 2).toInt(); private val n = w * h; private val spare = g / 10
    private fun at(c: Int) = Nm(x0 + (c % w) * g, y0 + (c / w) * g)

    /** One net on its way: groups of copper that hang together, and the ways found so far. */
    private class Job(val net: NetId, val k: Int, val widths: IntArray, val groups: List<List<Copper>>, /** Layers where a copper area of this net waits, with its edge. */ val planes: Map<Int, Path64>) { val ways = ArrayList<Way>(); var left = 0 }
    /** Points of one way, each layer * n + cell, and the width it has. */ private class Way(val cells: IntArray, val c: Int, val a: Int, val b: Int)
    private val widths = ArrayList<Long>(); private val key = HashMap<NetId?, Int>()
    private val jobs: List<Job> = guides.map { it.net }.distinct().map { net -> val all = listOf(r.width(v.nets[net]), min(r.track, r.width(v.nets[net])), r.thin).distinct().filter { it <= r.width(v.nets[net]) }; val c = all.map { q -> widths.indexOf(q).takeIf { it >= 0 } ?: widths.size.also { widths += q } }.toIntArray()
        Job(net, key(net), c, v.copper.filter { it.net == net && it.kind != Copper.Kind.HOLE }.groupBy { v.groups.find(it) }.values.toList(), if (v.fills.isNotEmpty()) emptyMap() else v.layout.pours.filter { it.net == net }.mapNotNull { a -> layers.indexOfFirst { it.id == a.layer }.takeIf { it >= 0 }?.let { it to polygon(a.outline) } }.toMap()) }
    private fun key(net: NetId?) = key.getOrPut(net) { key.size + 1 }

    /** For each width and layer: 0 is free, k is only for net k, -1 is for nobody. */ private val wall = Array(widths.size) { Array(lay) { IntArray(n) } }; private val viaWall = IntArray(n)
    /** How many nets of this run cover a point, for a track of each width or a via. */ private val busy = Array(widths.size) { Array(lay) { ShortArray(n) } }; private val viaBusy = ShortArray(n)
    private val worn = Array(lay) { FloatArray(n) }; private val viaWorn = FloatArray(n)

    private fun mark(m: IntArray, b: Blob, grow: Long, k: Int) { val x = b.box.grow(grow); for (cy in max(0L, (x.t - y0) / g).toInt()..min(h - 1L, (x.b - y0) / g + 1).toInt()) for (cx in max(0L, (x.l - x0) / g).toInt()..min(w - 1L, (x.r - x0) / g + 1).toInt()) { val i = cy * w + cx; if (m[i] == -1 || k > 0 && m[i] == k) continue; if (b.gap(Nm(x0 + cx * g, y0 + cy * g)) < grow) m[i] = if (m[i] == 0) k else -1 } }
    private fun build() { val o = v.outline
        for (a in v.copper) { val k = if (!a.plated || a.net == null) -1 else key(a.net); for (l in 0 until lay) if (a.layers and layers[l].bit != 0) for (c in widths.indices) mark(wall[c][l], a.blob, r.gap + widths[c] / 2 + spare, k)
            mark(viaWall, a.blob, r.gap + r.via / 2 + spare, k); a.hole?.let { mark(viaWall, it, r.holes + r.viaHole / 2 + spare, -1) }; if (a.kind == Copper.Kind.PAD && a.hole == null) mark(viaWall, a.blob, r.viaHole / 2, -1) }
        if (o != null) { val ring = polygon(o); val xs = LongArray(w) { x0 + it * g }
            for (i in o.indices) { val s = Blob(listOf(o[i], o[(i + 1) % o.size]).distinct(), 0); for (c in widths.indices) for (l in 0 until lay) mark(wall[c][l], s, r.edge + widths[c] / 2 + spare, -1); mark(viaWall, s, r.edge + r.via / 2 + spare, -1) }
            // Outside the edge: row by row, count how often the edge is crossed on the way there.
            for (cy in 0 until h) { val y = y0 + cy * g; val cut = ArrayList<Double>(); for (i in o.indices) { val a = o[i]; val b = o[(i + 1) % o.size]; if ((a.y <= y) != (b.y <= y)) cut += a.x + (y - a.y).toDouble() * (b.x - a.x) / (b.y - a.y) }; cut.sort(); for (cx in 0 until w) if (cut.count { it <= xs[cx] } % 2 == 0) { val i = cy * w + cx; viaWall[i] = -1; for (m in wall) for (q in m) q[i] = -1 } }; ring.size } }

    // ---- What a way covers ----
    private fun brush(radius: Long): IntArray { val e = (radius / g).toInt() + 1; val out = ArrayList<Int>(); for (dy in -e..e) for (dx in -e..e) if (hypot(dx.toDouble(), dy.toDouble()) * g < radius) { out += dx; out += dy }; return out.toIntArray() }
    private val brushes = Array(widths.size) { a -> Array(widths.size + 1) { c -> brush(widths[a] / 2 + r.gap + spare + (if (c < widths.size) widths[c] / 2 else r.via / 2)) } }
    private val viaBrushes = Array(widths.size + 1) { c -> brush(if (c < widths.size) r.via / 2 + r.gap + spare + widths[c] / 2 else max(r.via + r.gap, r.viaHole + r.holes) + spare) }
    private val seen = IntArray(n); private var mark = 0
    private fun stamp(j: Job, d: Int) { for (c in 0..widths.size) for (l in 0 until if (c < widths.size) lay else 1) { val m = if (c < widths.size) busy[c][l] else viaBusy; mark++
        for (q in j.ways) for (i in q.cells.indices) { val s = q.cells[i]; val via = i > 0 && q.cells[i - 1] % n == s % n; if (via) put(m, s % n, viaBrushes[c], d) else if (c == widths.size || s / n == l) put(m, s % n, brushes[q.c][c], d) } } }
    private fun put(m: ShortArray, cell: Int, b: IntArray, d: Int) { val cx = cell % w; val cy = cell / w; var i = 0; while (i < b.size) { val x = cx + b[i]; val y = cy + b[i + 1]; i += 2; if (x < 0 || y < 0 || x >= w || y >= h) continue; val q = y * w + x; if (seen[q] != mark) { seen[q] = mark; m[q] = (m[q] + d).toShort() } } }

    // ---- The search ----
    private val cost = FloatArray(n * lay); private val back = IntArray(n * lay); private val epoch = IntArray(n * lay); private val goal = IntArray(n * lay); private var round = 0
    /** Where this net may not drill, because it has a hole close by. */ private val drilled = IntArray(n); private var laying = 0; private val holeBrush by lazy { brush(r.viaHole + r.holes + spare) }; private val apart = ((r.viaHole + r.holes) / g + 1).toInt()
    private fun bored(s: Int): Boolean { var q = s; repeat(apart) { val p = back[q]; if (p < 0) return false; if (p / n != q / n) return true; q = p }; return false }
    private val luck = kotlin.random.Random(1)
    private var heapF = FloatArray(1024); private var heapS = IntArray(1024); private var heap = 0
    private fun push(f: Float, s: Int) { if (heap == heapF.size) { heapF = heapF.copyOf(heap * 2); heapS = heapS.copyOf(heap * 2) }; var i = heap++; while (i > 0) { val p = (i - 1) / 2; if (heapF[p] <= f) break; heapF[i] = heapF[p]; heapS[i] = heapS[p]; i = p }; heapF[i] = f; heapS[i] = s }
    private fun pop(): Int { val top = heapS[0]; heap--; if (heap > 0) { val f = heapF[heap]; val s = heapS[heap]; var i = 0; while (true) { var c = 2 * i + 1; if (c >= heap) break; if (c + 1 < heap && heapF[c + 1] < heapF[c]) c++; if (heapF[c] >= f) break; heapF[i] = heapF[c]; heapS[i] = heapS[c]; i = c }; heapF[i] = f; heapS[i] = s }; return top }
    private val dx = intArrayOf(1, 1, 0, -1, -1, -1, 0, 1); private val dy = intArrayOf(0, 1, 1, 1, 0, -1, -1, -1); private val viaCost = (mm(3.0) / g).toFloat()

    /** Points of the grid that lie on a piece of copper, close to where a track should end. */
    private fun ends(c: Copper): List<Int> { val out = ArrayList<Int>(); val b = c.blob.box; val m = c.blob.middle(); val near = g * 0.75
        fun look(x: Box, ok: (Nm) -> Boolean) { for (cy in max(0L, (x.t - y0) / g).toInt()..min(h - 1L, (x.b - y0) / g + 1).toInt()) for (cx in max(0L, (x.l - x0) / g).toInt()..min(w - 1L, (x.r - x0) / g + 1).toInt()) if (ok(Nm(x0 + cx * g, y0 + cy * g))) for (l in 0 until lay) if (c.layers and layers[l].bit != 0) out += l * n + cy * w + cx }
        if (c.kind == Copper.Kind.TRACK) look(b) { p -> c.blob.gap(p) <= -min(c.blob.r / 2, g / 2) } else look(Box(m.x, m.y, m.x, m.y).grow(g)) { p -> p.far(m) < near }; return out }

    /** The cheapest way from [from] to one of the marked goals. With [hard], ground that another net has taken is closed. */
    private fun search(j: Job, c: Int, from: List<Int>, boxes: List<IntArray>, price: Float, hard: Boolean): IntArray? { round++; heap = 0; val k = j.k; val wc = wall[c]; val bc = busy[c]
        fun h(s: Int): Float { val x = s % n % w; val y = s % n / w; if (boxes.isEmpty()) return 0f; var best = Float.MAX_VALUE; for (b in boxes) { val ex = max(0, max(b[0] - x, x - b[2])); val ey = max(0, max(b[1] - y, y - b[3])); val d = if (ex > ey) ex + 0.4142f * ey else ey + 0.4142f * ex; if (d < best) best = d }; return best }
        for (s in from) { epoch[s] = round; cost[s] = 0f; back[s] = -1; push(h(s), s) }
        var tick = 0
        while (heap > 0) { val f = heapF[0]; val s = pop(); val cs = cost[s]; val cell = s % n; val l = s / n; if (f > cs + h(s) + 0.01f) continue; if (goal[s] == j.k || j.planes.isNotEmpty() && j.planes[l]?.holds(at(cell)) == true) { val out = ArrayList<Int>(); var q = s; while (q >= 0) { out += q; q = back[q] }; out.reverse(); return out.toIntArray() }
            if (++tick and 4095 == 0 && stop()) return null
            val x = cell % w; val y = cell / w; val p = back[s]; val dir = if (p < 0 || p / n != l) -1 else dirOf(x - p % n % w, y - p % n / w)
            for (d in 0..7) { val nx = x + dx[d]; val ny = y + dy[d]; if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue; val turn = if (dir < 0) 0 else { val t = abs(d - dir); if (t > 4) 8 - t else t }; if (turn > 2) continue; val m = ny * w + nx; val q = l * n + m; val wl = wc[l][m]; if (wl != 0 && wl != k) continue; val full = bc[l][m].toInt(); if (hard && full > 0) continue
                var e = if (d and 1 == 0) 1f else 1.4142f; if (lay > 1) { if (l == 0 && (d == 2 || d == 6) || l == lay - 1 && (d == 0 || d == 4)) e *= 1.15f else if (l in 1..lay - 2) e *= 1.2f }; e = e * (1 + worn[l][m] + price * full) + (if (turn == 1) 0.6f else if (turn == 2) 2.5f else 0f)
                val nc = cs + e; if (epoch[q] != round || nc < cost[q] - 1e-4f) { epoch[q] = round; cost[q] = nc; back[q] = s; push(nc + h(q), q) } }
            if (lay > 1 && (p < 0 || p / n == l) && drilled[cell] != laying) { val vw = viaWall[cell]; if ((vw == 0 || vw == k) && !(hard && viaBusy[cell] > 0) && !bored(s)) { val e = viaCost * (1 + viaWorn[cell] + price * viaBusy[cell]); for (o in 0 until lay) if (o != l) { val q = o * n + cell; val wl = wc[o][cell]; if (wl != 0 && wl != k) continue; val nc = cs + e; if (epoch[q] != round || nc < cost[q] - 1e-4f) { epoch[q] = round; cost[q] = nc; back[q] = s; push(nc + h(q), q) } } } } }
        return null }
    private fun dirOf(x: Int, y: Int) = when { x > 0 -> if (y > 0) 1 else if (y < 0) 7 else 0; x < 0 -> if (y > 0) 3 else if (y < 0) 5 else 4; else -> if (y > 0) 2 else 6 }

    /** Lays a whole net, from its first group to the nearest next one and so on. */
    private fun lay(j: Job, price: Float, hard: Boolean) { j.ways.clear(); j.left = 0; laying++; if (j.planes.isNotEmpty()) { sink(j, price, hard); return }; val pts = j.groups.map { gr -> gr.flatMap(::ends).distinct() }; val left = (1 until pts.size).toMutableSet(); var tree = ArrayList(pts[0]); val owner = HashMap<Int, Int>(); for (i in left) for (s in pts[i]) { goal[s] = j.k; owner[s] = i }
        while (left.isNotEmpty()) { val boxes = (if (left.size <= 12) left.map { listOf(it) } else listOf(left.toList())).mapNotNull { l -> val c = l.flatMap { pts[it] }.map { it % n }; if (c.isEmpty()) null else intArrayOf(c.minOf { it % w }, c.minOf { it / w }, c.maxOf { it % w }, c.maxOf { it / w }) }
            var way: IntArray? = null; var used = 0; for (c in j.widths) { way = search(j, c, tree, boxes, price, hard); used = c; if (way != null || stop()) break }
            if (way == null) { j.left++; if (stop()) { j.left += left.size - 1; break }
                // This piece cannot be reached from here. The others can perhaps be joined with each other.
                val i = left.first(); left -= i; for (s in pts[i]) goal[s] = 0; tree = ArrayList(pts[i]); continue }
            val i = owner.getValue(way.last()); left -= i; for (s in pts[i]) goal[s] = 0; tree += pts[i]; for (s in way) tree += s; j.ways += Way(way, used, way.first(), way.last())
            bore(way) }
        for (i in left) for (s in pts[i]) goal[s] = 0 }
    private fun bore(way: IntArray) { for (q in 1 until way.size) if (way[q] % n == way[q - 1] % n) { val c = way[q] % n; var b = 0; while (b < holeBrush.size) { val x = c % w + holeBrush[b]; val y = c / w + holeBrush[b + 1]; b += 2; if (x in 0 until w && y in 0 until h) drilled[y * w + x] = laying } } }
    /** A net with a copper area: every pad that does not reach into it gets a short track and a via. */
    private fun sink(j: Job, price: Float, hard: Boolean) { for (gr in j.groups) { if (gr.any { c -> j.planes.any { (l, a) -> c.layers and layers[l].bit != 0 && a.holds(c.blob.middle()) } }) continue
        var way: IntArray? = null; var used = 0; val from = gr.flatMap(::ends).distinct(); for (c in j.widths) { way = search(j, c, from, emptyList(), price, hard); used = c; if (way != null || stop()) break }
        if (way == null) j.left++ else { j.ways += Way(way, used, way.first(), way.last()); bore(way) } } }
    private fun crowded(j: Job) = j.ways.any { q -> q.cells.indices.any { i -> val s = q.cells[i]; busy[q.c][s / n][s % n] > 1 || i > 0 && q.cells[i - 1] % n == s % n && viaBusy[s % n] > 1 } }

    fun run(): Routed { if (jobs.isEmpty()) return Routed(emptyList(), emptyList(), emptyList(), 0, 0); build(); val end = System.nanoTime() + seconds * 1_000_000_000L; fun late() = stop() || System.nanoTime() > end
        val order = jobs.sortedBy { j -> guides.filter { it.net == j.net }.sumOf { it.long } }; var price = 0.6f; var turn = 0
        for ((i, j) in order.withIndex()) { if (stop()) break; progress(0.3f * i / order.size, "Laying ${v.name(j.net)}"); lay(j, price, false); stamp(j, 1) }
        var best = Int.MAX_VALUE; var keep: List<Pair<List<Way>, Int>> = emptyList(); var stuck = 0; var times = 0
        while (turn < rounds && !late()) { val bad = order.filter(::crowded); if (bad.size < best) { best = bad.size; keep = order.map { it.ways.toList() to it.left }; stuck = 0 } else stuck++; if (bad.isEmpty()) break
            turn++; progress(0.3f + 0.6f * turn / rounds, "$best nets still cross"); price = min(price * 1.5f, 60f); val spots = ArrayList<Int>()
            for (j in order) for (q in j.ways) for (i in q.cells.indices) { val s = q.cells[i]; if (busy[q.c][s / n][s % n] > 1) { worn[s / n][s % n] += 0.35f; spots += s % n }; if (i > 0 && q.cells[i - 1] % n == s % n && viaBusy[s % n] > 1) { viaWorn[s % n] += 0.35f; spots += s % n } }
            // No progress any more: the nets that cross are walled in by others. Let those move too, and make crossing cheap again so that new ways are tried.
            val again = if (stuck < 4) bad else { stuck = 0; price = 1.5f; times++; val reach = (mm(2.0 + 1.5 * (times % 4)) / g).toInt(); fun by(c: Int) = spots.any { abs(it % w - c % w) <= reach && abs(it / w - c / w) <= reach }
                order.filter { j -> j in bad || j.ways.any { q -> q.cells.indices.any { it % 8 == 0 && by(q.cells[it] % n) } } }.shuffled(luck) }
            for (j in again) { if (late()) break; stamp(j, -1); lay(j, price, false); stamp(j, 1) } }
        if (order.count(::crowded) > best) { for (j in order) stamp(j, -1); order.zip(keep) { j, (ways, left) -> j.ways.clear(); j.ways += ways; j.left = left }; for (j in order) stamp(j, 1) }
        // Whatever still crosses is taken up and gets only free ground. The net with most crossings goes first.
        for (j in order.filter(::crowded)) if (crowded(j)) { stamp(j, -1); lay(j, 0f, true); stamp(j, 1) }
        for (j in order.filter { it.left > 0 }) { if (stop()) break; val had = j.left; val old = j.ways.toList(); stamp(j, -1); lay(j, 0f, true); if (j.left > had) { j.ways.clear(); j.ways += old; j.left = had }; stamp(j, 1) }
        progress(0.95f, "Tidying up"); return finish(turn) }

    // ---- From grid points to tidy tracks ----
    private class Bit(val net: NetId, val l: Int, val blob: Blob) { var live = true }
    private fun finish(turn: Int): Routed { val chains = ArrayList<Chain>(); val vias = LinkedHashMap<Pair<Int, NetId>, Via>(); val pads = HashMap<Pair<Int, NetId>, Nm>(); var id = v.layout.tracks.size; var vid = v.layout.vias.size; val usedT = v.layout.tracks.mapTo(HashSet()) { it.id }; val usedV = v.layout.vias.mapTo(HashSet()) { it.id }
        fun tid(): String { do id++ while ("t$id" in usedT); return "t$id" }; fun nid(): String { do vid++ while ("v$vid" in usedV); return "v$vid" }
        for (j in jobs) { for (gr in j.groups) for (c in gr) if (c.kind != Copper.Kind.TRACK) for (s in ends(c)) pads[s to j.net] = c.blob.middle()
            // The net as a set of short steps. Points where three meet, layers change or pads are, stay where they are.
            val next = HashMap<Int, LinkedHashMap<Int, Int>>(); val hold = HashSet<Int>()
            for (q in j.ways) { hold += q.a; hold += q.b; for (i in 1 until q.cells.size) { val a = q.cells[i - 1]; val b = q.cells[i]; if (a % n == b % n) { hold += a; hold += b; vias.getOrPut(a % n to j.net) { Via(nid(), j.net, at(a % n), r.viaHole, r.via) } } else { next.getOrPut(a) { LinkedHashMap() }.putIfAbsent(b, q.c); next.getOrPut(b) { LinkedHashMap() }.putIfAbsent(a, q.c) } } }
            for ((s, m) in next) if (m.size != 2 || m.values.distinct().size > 1) hold += s
            val gone = HashSet<Long>(); for (s in hold) for ((t, c) in next[s].orEmpty()) { if (s * 4_000_000_000L + t in gone) continue; val pts = arrayListOf(s); var a = s; var b = t; while (true) { gone += a * 4_000_000_000L + b; gone += b * 4_000_000_000L + a; pts += b; if (b in hold) break; val o = next.getValue(b).keys.first { it != a }; a = b; b = o }
                val l = pts.map { at(it % n) }.toMutableList(); pads[pts.first() to j.net]?.let { l.add(0, it) }; pads[pts.last() to j.net]?.let { l.add(it) }; chains += Chain(j.net, s / n, widths[c], BoardEdit.tidy(l)) } }
        val near = Near<Bit>(MM); for (c in chains) c.lay(near); for (q in vias.values) for (l in 0 until lay) Bit(q.net!!, l, Blob.disc(q.at, q.diameter)).let { near.add(it.blob.box, it) }
        val rim = Near<Blob>(5 * MM); v.outline?.let { o -> o.indices.forEach { i -> val b = Blob(listOf(o[i], o[(i + 1) % o.size]).distinct(), 0); rim.add(b.box, b) } }
        repeat(3) { for (c in chains) if (!stop()) c.tidy(near, rim) }
        return Routed(chains.filter { it.pts.size > 1 }.map { Track(tid(), it.net, layers[it.l].id, it.width, it.pts) }, vias.values.toList(), emptyList(), jobs.sumOf { j -> j.ways.count { it.c != j.widths[0] } }, turn) }
    private inner class Chain(val net: NetId, val l: Int, val width: Long, var pts: List<Nm>) { private var bits: List<Bit> = emptyList()
        fun lay(near: Near<Bit>) { bits.forEach { it.live = false }; bits = pts.zipWithNext { a, b -> Bit(net, l, Blob.line(a, b, width)) }; bits.forEach { near.add(it.blob.box, it) } }
        private fun clear(a: Nm, b: Nm, near: Near<Bit>, rim: Near<Blob>): Boolean { val s = Blob.line(a, b, width); val x = s.box.grow(r.gap); return v.grid.at(x).none { (it.net != net || !it.plated) && it.layers and layers[l].bit != 0 && it.blob.gap(s) < r.gap } && near.at(x).none { it.live && it.net != net && it.l == l && it.blob.gap(s) < r.gap } && rim.at(s.box.grow(r.edge)).none { it.gap(s) < r.edge } }
        /** Replaces a staircase by one straight and one slanted stretch wherever nothing is in the way. */
        fun tidy(near: Near<Bit>, rim: Near<Blob>) { var changed = false; var i = 0; while (i < pts.size - 2) { var k = pts.size - 1; while (k > i + 1) { val part = pts.subList(i, k + 1); val was = part.zipWithNext { a, b -> a.far(b) }.sum()
                val new = listOf(false, true).map { BoardEdit.bend(pts[i], pts[k], it) }.filter { q -> q.size < part.size && q.zipWithNext { a, b -> a.far(b) }.sum() <= was + 2000 && q.zipWithNext().all { (a, b) -> clear(a, b, near, rim) } }.minByOrNull { sharp(it, i, k) }
                if (new != null) { pts = BoardEdit.tidy(pts.subList(0, i) + new + pts.subList(k + 1, pts.size)); changed = true; break }; k-- }; i++ }; if (changed) lay(near) }
        /** Prefers the version that goes on in the direction the track had before and after. */
        private fun sharp(q: List<Nm>, i: Int, k: Int): Double { fun t(a: Nm, b: Nm, c: Nm): Double { val u = b - a; val z = c - b; return 1 - (u.x.toDouble() * z.x + u.y.toDouble() * z.y) / (hypot(u.x.toDouble(), u.y.toDouble()) * hypot(z.x.toDouble(), z.y.toDouble())).coerceAtLeast(1.0) }; return (if (i > 0) t(pts[i - 1], q[0], q[1]) else 0.0) + (if (k < pts.size - 1) t(q[q.size - 2], q.last(), pts[k + 1]) else 0.0) } }
}

/** Routes what is missing, or only [nets]. Pads of a net with a copper area are led into that area; where it falls into pieces, those are joined afterwards. */
fun autoroute(p: Project, lib: PartSource, nets: Set<NetId>? = null, seconds: Int = 120, stop: () -> Boolean = { false }, progress: (Float, String) -> Unit = { _, _ -> }): Pair<Project, Routed> {
    fun with(q: Project, r: Routed) = q.copy(pcb = q.pcb.copy(tracks = q.pcb.tracks + r.tracks, vias = q.pcb.vias + r.vias))
        fun left(q: Project) = BoardView(q, lib).filled().guides.filter { nets == null || it.net in nets }
    val a = Router(BoardView(p, lib), nets, seconds = seconds, stop = stop, progress = progress).run(); val q = with(p, a); val open = left(q); val areas = p.pcb.pours.mapNotNullTo(HashSet()) { it.net }
    if (stop() || open.none { it.net in areas }) return q to Routed(a.tracks, a.vias, open, a.narrow, a.rounds)
    val b = Router(BoardView(q, lib).filled(), open.mapTo(HashSet()) { it.net }, seconds = seconds / 4, stop = stop, progress = progress).run(); return with(q, b).let { it to Routed(a.tracks + b.tracks, a.vias + b.vias, left(it), a.narrow + b.narrow, a.rounds) } }
