package bench.pcb

import bench.board.*
import bench.model.*
import com.github.micycle1.clipper2.Clipper
import kotlin.math.*

/** Millimetres of a usual board. */ const val THICK = 1.6f

/**
 * The finished board as solid pieces, in millimetres. Its top side lies at height 0 and the parts stand on it.
 * What would stand on the breadboard in the same way looks the same here. Everything else gets a plain body of the right size.
 */
fun BoardView.scene(paint: Int): List<Pair<Any, Piece>> { val out = ArrayList<Pair<Any, Piece>>(); val o = outline ?: copper.map { it.blob.box }.reduceOrNull(Box::plus)?.grow(MM)?.let { BoardEdit.rounded(it, 0) } ?: return out
    // The key says what the mesh is made of, so an unchanged board is not built again.
    val key = "pcb${listOf(o, layout.holes, layout.tracks, layout.vias, layout.pours, layout.texts, layout.parts, placed.map { it.fp.id + it.part.refDes }, copper.map { it.net }, paint).hashCode()}"
    val board = area(listOf(polygon(o))).join().minus(area(copper.filter { it.hole != null && !it.plated }.map { it.hole!!.path() }).join())
    out += "board" to Piece("$key-slab") { paint(0xC8B98A, 0.7f); for (r in board) { val q = r.points().thin(); wall(q, -THICK, 0f) }; paint(paint, 0.35f); sheet(board, 0f, true); sheet(board, -THICK, false) }
    for (low in listOf(false, true)) { val l = if (low) Layer.BACK else Layer.FRONT; val y = if (low) -THICK else 0f; val s = if (low) -1 else 1
        out += "copper$low" to Piece("$key-$l") { if (l in layers) { paint(lighter(paint), 0.35f); sheet(solid(l).both(board), y + s * 0.02f, !low) }
            paint(0xC9CDD1, 0.28f, 1f); for (c in pads) if (c.plated && c.layers and l.bit != 0 && l in layers) convex(c.blob.path().points(), y + s * 0.045f, !low)
            paint(0x17191B, 0.8f); for (c in copper) if (c.plated && c.hole != null) convex(c.hole.path().points(), y + s * 0.055f, !low)
            paint(if (bright(paint)) 0x16181A else 0xF2F2EC, 0.6f); for (t in silk(low)) { val d = t.b - t.a; val len = t.a.far(t.b); val w = t.width / 2.0; val ux = if (len == 0.0) 1.0 else d.x / len; val uy = if (len == 0.0) 0.0 else d.y / len
                fun q(n: Nm, e: Double, f: Double) = Nm((n.x + (ux * e - uy * f) * w).roundToLong(), (n.y + (uy * e + ux * f) * w).roundToLong())
                    convex(listOf(q(t.a, -1.0, -1.0), q(t.b, 1.0, -1.0), q(t.b, 1.0, 1.0), q(t.a, -1.0, 1.0)), y + s * 0.05f, !low) } } }
    for (p in placed) { val at = p.pose(); body(p).forEachIndexed { i, b -> out += (p.part.id to i) to b.moved(at) } }
    return out }

/** From the part to the finished board. A part below is turned over left to right. */
private fun Placed.pose(): M4 { val a = at.rotMilliDeg / 1000f * PI.toFloat() / 180; val m = M4.move(at.at.x.mm().toFloat(), if (at.bottom) -THICK else 0f, at.at.y.mm().toFloat()) * M4.turnY(-a); return if (at.bottom) m * M4.turnZ(PI.toFloat()) else m }

private fun body(p: Placed): List<Piece> { val f = p.fp; val n = p.pins.size; val s = if (f.id == "BLOCK" && n in 2..4) shapeOf(p.def.copy(packages = listOf(PackageMap("SCREW-$n", p.pins))), p.part.copy(pkg = null)) else shapeOf(p.def, p.part); val k = f.pads.filter { it.plated && it.through }; fun at(d: Pad) = V3(d.x.mm().toFloat(), 0f, d.y.mm().toFloat())
    val legs = s.legs
    if (f.id == p.def.physical(p.part).id && !f.smd && !f.open) { val names = p.pins.keys.toList()
        if (legs is Fixed && legs.pins.size == names.size) { val pads = names.map { n -> k.firstOrNull { it.number == n }?.let(::at) }; val a = pads[0]; if (a != null) { val o = V3(a.x - legs.pins[0].x * PITCH, 0f, a.z - legs.pins[0].z * PITCH); if (pads.indices.all { i -> pads[i]?.let { (it - o - V3(legs.pins[i].x * PITCH, 0f, legs.pins[i].z * PITCH)).length < 0.7f } == true }) return s.draw(Look(p.part, p.def, 0f)).map { it.moved(M4.move(o)) } } }
        if (legs is Bent && k.size == 2) { val a = at(k.first { it.number == names[0] }); val b = at(k.first { it.number != names[0] }); val m = (a + b) * 0.5f; if (abs(a.z - b.z) < 0.01f) return s.draw(Look(p.part, p.def, (b - a).length)).map { it.moved(M4.move(m) * if (a.x > b.x) M4.turnY(PI.toFloat()) else M4.ONE) } } }
    val b = f.body; val w = b.w.mm().toFloat(); val d = b.h.mm().toFloat(); val h = f.tall.toFloat(); val name = Look(p.part, p.def, 0f).label; val id = "${f.id}-${f.pads.size}-$w-$d-$h"
    // Things beside the board are joined by a row of pins, and a board that this one is plugged onto by pins that go down into it.
    if (f.trust == Trust.LEADS || f.open) return listOf(Piece("header-$id") { for (q in k) { val c = at(q); paint(0x26282B, 0.6f); box(2.5f, 0f, 2.5f, 2.5f, x = c.x, z = c.z); paint(0xD4A94A, 0.3f, 1f); box(0.64f, if (f.open) -10f else -3f, if (f.open) 3f else 8.5f, 0.64f, x = c.x, z = c.z) } })
    if (f.smd && f.pads.size == 2 && w < 7f && p.def.prefix in setOf("R", "C", "L")) { val c = when (p.def.prefix) { "R" -> 0x232427; "L" -> 0x3A3D42; else -> 0xB89468 }; return listOf(Piece("chip-$id-$c") { paint(c, 0.5f); box(w * 0.62f, 0f, h, d, 0.04f); paint(0xC9CDD1, 0.35f, 1f); for (x in listOf(-1, 1)) box(w * 0.2f, 0f, h + 0.02f, d + 0.02f, 0.03f, x = x * w * 0.4f) }) }
    return listOf(Piece("body-$id-$name") { val lift = if (f.smd && h > 1f) 0.12f else 0f; paint(0xC9CDD1, 0.32f, 1f)
        for (q in f.pads) if (q.plated) { val c = at(q); val pw = q.w.mm().toFloat(); val pd = q.h.mm().toFloat(); if (q.through) box(0.6f, -3f, 0.6f, 0.5f, x = c.x, z = c.z)
            else if (abs(c.x) + pw / 2 > w / 2 + 0.1f || abs(c.z) + pd / 2 > d / 2 + 0.1f) { // A lead that comes out of the side and bends down to its pad.
                val side = abs(c.x) - w / 2 > abs(c.z) - d / 2; val t = 0.18f; if (side) { val x = sign(c.x); val e = abs(c.x) + pw * 0.2f; box(e - w / 2 + 0.2f, h * 0.45f, h * 0.45f + t, pd * 0.7f, x = x * (w / 2 + e - 0.2f) / 2, z = c.z); box(t, 0.04f, h * 0.45f + t, pd * 0.7f, x = x * e, z = c.z); box(pw * 0.45f, 0.04f, 0.04f + t, pd * 0.7f, x = x * (e + pw * 0.1f), z = c.z) }
                else { val z = sign(c.z); val e = abs(c.z) + pd * 0.2f; box(pw * 0.7f, h * 0.45f, h * 0.45f + t, e - d / 2 + 0.2f, x = c.x, z = z * (d / 2 + e - 0.2f) / 2); box(pw * 0.7f, 0.04f, h * 0.45f + t, t, x = c.x, z = z * e); box(pw * 0.7f, 0.04f, 0.04f + t, pd * 0.45f, x = c.x, z = z * (e + pd * 0.1f)) } } }
        paint(0x26282B, 0.6f); if (f.round) at(0f, 0f, 0f) { cylinder(max(w, d) / 2, lift, h, 0.15f, 32) } else box(w, lift, h, d, min(0.15f, h * 0.1f))
        paint(0xC4C6C9, 0.6f); text(name, min(1.6f, d * 0.3f), y = h + 0.01f, fit = w * 0.8f); if (f.pads.size > 3 && !f.round) f.pads.firstOrNull { it.number == "1" }?.let { q -> val c = at(q); at(c.x.coerceIn(-w / 2 + 0.7f, w / 2 - 0.7f), h + 0.005f, c.z.coerceIn(-d / 2 + 0.7f, d / 2 - 0.7f)) { cylinder(0.25f, 0f, 0.01f, steps = 12) } } }) }

private fun lighter(c: Int): Int { fun m(s: Int) = (c shr s and 255).let { it + (255 - it) / 6 } shl s
    return m(16) or m(8) or m(0) }
/** Whether white writing would be hard to read on it. */ fun bright(c: Int) = (c shr 16 and 255) * 0.3 + (c shr 8 and 255) * 0.59 + (c and 255) * 0.11 > 150

private fun v(n: Nm, y: Float) = V3(n.x.mm().toFloat(), y, n.y.mm().toFloat())
/** Curves are drawn with fewer corners than the files have. */ private fun List<Nm>.thin(): List<Nm> = if (size < 8) this else Clipper.ramerDouglasPeucker(area(listOf(com.github.micycle1.clipper2.core.Path64(map { com.github.micycle1.clipper2.core.Point64(it.x, it.y) }))), 15_000.0).first().points().let { if (it.size < 3) this else it }
private fun turn(p: List<Nm>): Double { var s = 0.0; for (i in p.indices) { val a = p[i]; val b = p[(i + 1) % p.size]; s += a.x.toDouble() * b.y - b.x.toDouble() * a.y }; return s }
/** A flat convex shape. */ private fun Mesher.convex(p: List<Nm>, y: Float, up: Boolean) { if (p.size < 3) return; val q = if ((turn(p) < 0) == up) p else p.reversed(); face(*q.map { v(it, y) }.toTypedArray()) }
/** The outside of an outline between two heights. Holes run the other way round and get their wall inside. */
private fun Mesher.wall(p: List<Nm>, y0: Float, y1: Float) { for (i in p.indices) { val a = p[i]; val b = p[(i + 1) % p.size]; face(v(a, y0), v(a, y1), v(b, y1), v(b, y0)) } }
private fun Mesher.sheet(a: Area, y: Float, up: Boolean) { for (p in a.pieces()) for ((i, j, k) in triangles(p.outline.points().thin(), p.holes.map { it.points().thin() })) if (up) face(v(i, y), v(k, y), v(j, y)) else face(v(i, y), v(j, y), v(k, y)) }

/** Cuts an outline with holes into triangles that all turn the same way as the outline of an [Area]. Every hole is first joined to the outline by a cut, then ears are taken off one by one. */
fun triangles(outer: List<Nm>, holes: List<List<Nm>>): List<Triple<Nm, Nm, Nm>> {
    fun cross(a: Nm, b: Nm, c: Nm) = (b.x - a.x).toDouble() * (c.y - a.y) - (b.y - a.y).toDouble() * (c.x - a.x)
    fun inside(p: Nm, a: Nm, b: Nm, c: Nm) = cross(a, b, p) >= 0 && cross(b, c, p) >= 0 && cross(c, a, p) >= 0
    var ring: List<Nm> = if (turn(outer) < 0) outer.reversed() else outer
    for (h0 in holes.sortedByDescending { h -> h.maxOf { it.x } }) { val h = if (turn(h0) > 0) h0.reversed() else h0; val m = h.indices.maxBy { h[it].x }; val p = h[m]
        // Look to the right for the first edge, then take the corner that can really be seen from here.
        var x = Double.MAX_VALUE; var e = -1; for (i in ring.indices) { val a = ring[i]; val b = ring[(i + 1) % ring.size]; if (a.y <= p.y && b.y >= p.y && a.y != b.y) { val t = a.x + (p.y - a.y).toDouble() / (b.y - a.y) * (b.x - a.x); if (t >= p.x && t < x) { x = t; e = i } } }
        if (e < 0) continue; val a = ring[e]; val b = ring[(e + 1) % ring.size]; var best = if (a.x > b.x) e else (e + 1) % ring.size; val hit = Nm(x.roundToLong(), p.y); val far = ring[best]; val (t1, t2, t3) = if (cross(p, hit, far) >= 0) Triple(p, hit, far) else Triple(p, far, hit); var slope = Double.MAX_VALUE
        if (hit != far) for (i in ring.indices) { val q = ring[i]; if (q.x < p.x || q == far || !inside(q, t1, t2, t3)) continue; val before = ring[(i + ring.size - 1) % ring.size]; val after = ring[(i + 1) % ring.size]; if (cross(before, q, after) >= 0) continue; val s = abs(q.y - p.y).toDouble() / max(1L, q.x - p.x); if (s < slope || s == slope && q.x < ring[best].x) { slope = s; best = i } }
        // The same corner can be there twice after an earlier cut; the right one has the hole in its open angle.
        val twins = ring.indices.filter { ring[it] == ring[best] }; if (twins.size > 1) best = twins.firstOrNull { i -> val q = ring[i]; val u = ring[(i + ring.size - 1) % ring.size]; val w = ring[(i + 1) % ring.size]; if (cross(u, q, w) >= 0) cross(u, q, p) >= 0 && cross(q, w, p) >= 0 else !(cross(u, q, p) < 0 && cross(q, w, p) < 0) } ?: best
        ring = ring.subList(0, best + 1) + h.subList(m, h.size) + h.subList(0, m + 1) + ring.subList(best, ring.size) }
    val n = ring.size; val out = ArrayList<Triple<Nm, Nm, Nm>>(n); val next = IntArray(n) { (it + 1) % n }; val prev = IntArray(n) { (it + n - 1) % n }; var left = n; var i = 0; var idle = 0; var loose = false
    while (left > 3) { val a = prev[i]; val c = next[i]; val s = cross(ring[a], ring[i], ring[c]); var ear = s > 0 || loose || s == 0.0
        if (ear && s > 0 && !loose) { val A = ring[a]; val B = ring[i]; val C = ring[c]; val lx = min(A.x, min(B.x, C.x)); val hx = max(A.x, max(B.x, C.x)); val ly = min(A.y, min(B.y, C.y)); val hy = max(A.y, max(B.y, C.y)); var q = next[c]; while (q != a) { val p = ring[q]; if (p.x in lx..hx && p.y in ly..hy && p != A && p != B && p != C && cross(ring[prev[q]], p, ring[next[q]]) <= 0 && inside(p, A, B, C)) { ear = false; break }; q = next[q] } }
        if (ear) { if (s > 0) out += Triple(ring[a], ring[i], ring[c]); next[a] = c; prev[c] = a; left--; idle = 0; loose = false; i = next[c] } else { i = c; if (++idle > left) loose = true } }
    if (cross(ring[prev[i]], ring[i], ring[next[i]]) > 0) out += Triple(ring[prev[i]], ring[i], ring[next[i]]); return out }
