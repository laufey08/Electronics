package bench.board

import bench.model.*
import kotlin.math.*

/** The course of a wire between two points: along its bends if it has any, otherwise in an arc. */
fun run(a: V3, b: V3, j: Jumper): List<V3> = if (j.bends.isEmpty()) hang(a, b, j.id) else route(a, b, j.bends, j.height.toFloat())

/** Up out of the hole, level along the bends with rounded corners as fingers make them, and down. */
fun route(a: V3, b: V3, bends: List<Pt>, height: Float): List<V3> { val y = max(max(a.y, b.y) + 2.2f, TOP + height); val lip = 1.6f
    val corners = (listOf(a + V3(0f, lip, 0f), V3(a.x, y, a.z)) + bends.map { V3(it.x * PITCH, y, it.y * PITCH) } + listOf(V3(b.x, y, b.z), b + V3(0f, lip, 0f))).fold(ArrayList<V3>()) { l, p -> if (l.isEmpty() || (p - l.last()).length > 0.05f) l += p; l }
    val out = arrayListOf(a, corners.first())
    for (i in 1 until corners.size - 1) { val p = corners[i]; val u = corners[i - 1] - p; val v = corners[i + 1] - p; val r = min(2f, min(u.length, v.length) * 0.48f); val s = p + u.unit() * r; val e = p + v.unit() * r
        for (k in 0..5) { val t = k / 5f; val w = 1 - t; out += s * (w * w) + p * (2 * w * t) + e * (t * t) } }
    out += corners.last(); out += b; return out }

/** Where along a wire a finger took hold: the bend that is there, or the place in the list for a new one. */
class Hold(val at: Int, val fresh: Boolean)
fun grip(a: V3, b: V3, bends: List<Pt>, p: V3): Hold { val q = listOf(a) + bends.map { V3(it.x * PITCH, 0f, it.y * PITCH) } + b; fun flat(x: V3, y: V3) = hypot(x.x - y.x, x.z - y.z)
    bends.indices.minByOrNull { flat(q[it + 1], p) }?.takeIf { flat(q[it + 1], p) < PITCH * 1.3f }?.let { return Hold(it, false) }
    fun off(i: Int): Float { val s = q[i]; val d = q[i + 1] - s; val n = d.x * d.x + d.z * d.z; val t = if (n < 1e-6f) 0f else (((p.x - s.x) * d.x + (p.z - s.z) * d.z) / n).coerceIn(0f, 1f); return flat(s + d * t, p) }
    return Hold((0 until q.size - 1).minBy(::off), true) }

/** The bends after pulling one to [to]. Pulled back into line with its neighbours, a bend disappears. */
fun pull(a: Cell?, b: Cell?, bends: List<Pt>, h: Hold, to: Pt): List<Pt> { val l = bends.toMutableList(); if (h.fresh) l.add(h.at, to) else l[h.at] = to
    val from = if (h.at > 0) l[h.at - 1] else a?.let { Pt(it.x, it.z) }; val next = if (h.at < l.size - 1) l[h.at + 1] else b?.let { Pt(it.x, it.z) }
    if (to == from || to == next || from != null && next != null && (to.x - from.x) * (next.y - from.y) == (to.y - from.y) * (next.x - from.x) && to.x in min(from.x, next.x)..max(from.x, next.x) && to.y in min(from.y, next.y)..max(from.y, next.y)) l.removeAt(h.at)
    return l }

/** Pins plugged into the same strip as a hole, before any wire: "U1 3". */
fun Project.beside(h: Hole, lib: PartSource): List<PinRef> { val b = Bench(breadboard); val s = b.strip(h); return breadboard.parts.flatMap { p -> val part = circuit.parts[p.part] ?: return@flatMap emptyList(); val map = lib.of(circuit, part)?.physical(part)?.pads ?: return@flatMap emptyList(); p.leads.filter { (_, x) -> x == h || s != null && b.strip(x) == s }.keys.mapNotNull { map[it] }.distinct().map { PinRef(p.part, it) } } }
/** "U1 pin 3 (OUT)": what is printed in the data sheet, and what it is for. */
fun Project.said(p: PinRef, lib: PartSource): String { val part = circuit.parts[p.part] ?: return "?"; val pads = lib.of(circuit, part)?.physical(part)?.pads.orEmpty().filterValues { it == p.terminal }.keys; val pad = pads.singleOrNull() ?: p.terminal.v; return "${part.refDes} pin $pad" + if (pad == p.terminal.v) "" else " (${p.terminal.v})" }
/** "e12 at U1 pin 3": a place on the bench together with what is plugged in there. */
fun Project.named(h: Hole, lib: PartSource): String { val pins = beside(h, lib); return if (h.board.startsWith(ON_TABLE)) pins.firstOrNull()?.let { said(it, lib) } ?: said(h) else said(h) + if (pins.isEmpty() || h.row.length > 1) "" else " at " + pins.take(2).joinToString(" and ") { said(it, lib) } }
