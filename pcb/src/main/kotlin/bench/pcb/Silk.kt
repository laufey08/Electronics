package bench.pcb

import bench.board.Letters
import bench.model.*
import kotlin.math.*

/** A line of paint, or a line in a drawing. */ class Stroke(val a: Nm, val b: Nm, val width: Long)

/** Writes with straight strokes, [size] nanometres high, around [at]. Turned against the clock. [mirror] is for the underside. */
fun write(text: String, at: Nm, size: Long, milliDeg: Int = 0, mirror: Boolean = false, pen: Long = max(size / 8, mm(0.12))): List<Stroke> { val k = size / 6.0; val a = milliDeg / 1000.0 * PI / 180; val out = ArrayList<Stroke>(); var x = -wide(text, size) / 2.0
    fun p(u: Double, v: Double): Nm { val m = if (mirror) -u else u; return Nm(at.x + (m * cos(a) + v * sin(a)).roundToLong(), at.y + (v * cos(a) - m * sin(a)).roundToLong()) }
    for (c in text) { for (s in Letters.strokes(c)) { val pts = s.map { (u, v) -> p(x + u * k, (3 - v) * k) }; pts.zipWithNext { q, r -> out += Stroke(q, r, pen) } }; x += Letters.step(c) * k }
    return out }
fun wide(text: String, size: Long): Long = ((Letters.width(text) - 1.6f).coerceAtLeast(1f) * size / 6.0).roundToLong()

/** The paint on one side: outlines, a mark at pin 1, names, and what a person wrote. It never runs over a pad. */
fun BoardView.silk(bottom: Boolean): List<Stroke> { val pen = mm(0.15); val out = ArrayList<Stroke>(); val open = Near<Blob>(); pads.filter { it.pad!!.through || (it.placed!!.at.bottom != it.pad!!.far) == bottom }.forEach { val b = it.blob.grow(rules.mask + mm(0.1)); open.add(b.box, b) }; layout.holes.forEach { val b = Blob.disc(it.at, it.drill + mm(0.4)); open.add(b.box, b) }
    val taken = Near<Box>(); fun lines(l: List<Stroke>) { for (s in l) { // Leaves out what would lie on a pad, in steps of a tenth of a millimetre.
        val n = ceil(s.a.far(s.b) / mm(0.1)).toInt().coerceIn(1, 4000); val near = open.at(Blob.line(s.a, s.b, s.width).box); if (near.isEmpty()) { out += s; continue }; fun at(i: Int) = Nm(s.a.x + (s.b.x - s.a.x) * i / n, s.a.y + (s.b.y - s.a.y) * i / n)
            var from = -1
        for (i in 0..n) { val ok = i < n && near.none { it.gap(Blob.line(at(i), at(i + 1), s.width)) < 0 }; if (ok && from < 0) from = i; if (!ok && from >= 0) { if (i - from > 2) out += Stroke(at(from), at(i), s.width); from = -1 } } } }
    fun boxOf(t: String, at: Nm, size: Long, turned: Boolean) = (wide(t, size) / 2 + pen to size / 2 + pen).let { (a, b) -> if (turned) Box(at.x - b, at.y - a, at.x + b, at.y + a) else Box(at.x - a, at.y - b, at.x + a, at.y + b) }
    fun free(b: Box) = open.at(b).none { it.gap(Blob(listOf(Nm(b.l, b.t), Nm(b.r, b.t), Nm(b.r, b.b), Nm(b.l, b.b)), 0)) <= 0 } && taken.at(b).isEmpty() && outline.let { o -> o == null || o.minOf { it.x } < b.l && o.maxOf { it.x } > b.r && o.minOf { it.y } < b.t && o.maxOf { it.y } > b.b }
    val mine = placed.filter { it.at.bottom == bottom }
    for (p in mine) { val b = p.fp.body
        if (p.fp.round) { val n = 40; val r = max(b.w, b.h) / 2; lines(List(n) { i -> fun q(k: Int) = p.on((r * cos(2 * PI * k / n)).roundToLong(), (r * sin(2 * PI * k / n)).roundToLong())
            Stroke(q(i), q(i + 1), pen) }) } else p.on(b).let { c -> lines(c.indices.map { Stroke(c[it], c[(it + 1) % 4], pen) }) }
        // A dot just outside pin 1, on the side away from the middle. A part with two legs gets the name of its leg, if it matters which is which.
        val two = p.fp.pads.count { it.plated } == 2; val odd = if (!two || p.fp.trust == Trust.LEADS) null else p.pins.entries.firstOrNull { it.value?.v in setOf("+", "K") }; p.fp.pads.firstOrNull { it.number == (if (two) odd?.key else "1") }?.takeIf { p.fp.pads.count { d -> d.plated } > 1 }?.let { d ->
            val reach = if (two) mm(0.95) else mm(0.55); val s = if (abs(d.x) - b.w / 2 > abs(d.y) - b.h / 2 || two) Nm(d.x + (d.w / 2 + reach) * (if (d.x > 0) 1 else -1), d.y) else Nm(d.x, d.y + (d.h / 2 + reach) * (if (d.y >= 0) 1 else -1)); val at = p.on(s.x, s.y); if (free(Box(at.x, at.y, at.x, at.y).grow(if (two) mm(0.5) else mm(0.2)))) { if (two) lines(write(odd!!.value!!.v, at, mm(1.0), 0, bottom)) else out += Stroke(at, at, mm(0.35)); taken.add(Box(at.x, at.y, at.x, at.y).grow(if (two) mm(0.6) else mm(0.25)), Box(0, 0, 0, 0)) } } }
    for (p in mine) { val t = p.part.refDes; val y = p.yard.box; val m = p.on(p.fp.body.cx, p.fp.body.cy); val tall = y.h > y.w * 1.3
        for ((size, turned) in listOf(mm(1.2) to false, mm(1.2) to tall, mm(1.0) to false, mm(1.0) to tall).distinct()) { val h = size / 2 + pen + mm(0.1); val l = wide(t, size) / 2 + pen + mm(0.1); val (dx, dy) = if (turned) h to l else l to h
            val spots = listOf(m, Nm(y.cx, y.t - dy), Nm(y.cx, y.b + dy), Nm(y.l - dx, y.cy), Nm(y.r + dx, y.cy)); val at = spots.firstOrNull { free(boxOf(t, it, size, turned)) && (it != m || boxOf(t, it, size, turned).let { b -> b.w < y.w && b.h < y.h }) } ?: continue
            lines(write(t, at, size, if (turned) 90_000 else 0, bottom)); boxOf(t, at, size, turned).let { taken.add(it, it) }; break }
        // Where wires are soldered on, each pad says what it is.
        if (p.fp.trust == Trust.LEADS && p.fp.pads.size <= 20) for (d in p.fp.pads) { val name = p.pins[d.number]?.v ?: continue; val q = p.on(d.x, d.y); val o = p.on(d.x, d.y + d.h / 2 + mm(1.2)) - p.on(d.x, d.y); val size = mm(0.9); val l = wide(name, size) / 2; val far = p.fp.pads.size > 2 && l * 2 > mm(2.2)
            for (s in listOf(1, -1)) { val up = abs(o.y) > abs(o.x); val turned = up && far; val reach = d.h / 2 + mm(0.35) + (if (turned || !up) l else size / 2); val at = if (up) Nm(q.x, q.y + s * o.y.sign * reach) else Nm(q.x + s * o.x.sign * reach, q.y); val b = boxOf(name, at, size, turned); if (free(b)) { lines(write(name, at, size, if (turned) 90_000 else 0, bottom)); taken.add(b, b); break } } } }
    for (t in layout.texts) if (t.bottom == bottom) lines(write(t.text, t.at, t.size, t.rotMilliDeg, bottom))
    return out }
