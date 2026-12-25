package bench.pcb

import bench.model.*
import kotlin.math.*

/** Two pads that a pair of tracks starts or ends at. */
class PairEnd(val a: Copper, val b: Copper) { val at = Nm((a.blob.middle().x + b.blob.middle().x) / 2, (a.blob.middle().y + b.blob.middle().y) / 2); val apart = a.blob.middle().far(b.blob.middle()) }
/** Both tracks of a pair. [why] says what is in the way. */
class Pair2(val a: List<Nm>, val b: List<Nm>, val why: String?) { /** How much longer the first track is. */ val more = a.zipWithNext { x, y -> x.far(y) }.sum() - b.zipWithNext { x, y -> x.far(y) }.sum() }

private val ENDS = listOf("+" to "-", "P" to "N", "p" to "n", "H" to "L", "A" to "B", "Y" to "Z")
/** The name of the other half: D+ and D-, TX_P and TX_N, CANH and CANL, RS-485's A and B. */
fun twin(name: String): String? { for ((x, y) in ENDS) { if (name.endsWith(x)) return name.dropLast(1) + y; if (name.endsWith(y)) return name.dropLast(1) + x }; return null }

/** The pad beside [c] that belongs to the other half of its pair: by name, or else the nearest signal of the same part. [other] is known when the pair has begun. */
fun BoardView.pairAt(c: Copper, other: NetId? = null): PairEnd? { val part = c.placed ?: return null; if (c.kind != Copper.Kind.PAD || c.net == null) return null; val l = pads.filter { it.placed === part && it.net != null && it.net != c.net && it.layers and c.layers != 0 }
    val named = other ?: twin(name(c.net))?.let { t -> nets.values.firstOrNull { name(it.id).equals(t, true) }?.id }
    val best = l.filter { if (named != null) it.net == named else nets[it.net]?.name != GROUND }.minByOrNull { it.blob.middle().far(c.blob.middle()) } ?: return null; return PairEnd(c, best) }

/**
 * Two tracks along the middle line [line], each [width] wide with [gap] between them. They leave the pads at 45 degrees, run side by side
 * and join the pads at the [end], if there is one. Side by side they pick up the same disturbance, and the receiver subtracts it.
 */
fun BoardView.pair(line: List<Nm>, start: PairEnd, end: PairEnd?, width: Long, gap: Long, on: Layer): Pair2? {
    val half = (width + gap) / 2.0; val mid = BoardEdit.tidy(line).toMutableList(); if (mid.size < 2) return null
    fun trim(e: PairEnd?, i: Int, k: Int) { if (e == null) return; val long = mid[i].far(mid[k]); val s = max(0.0, e.apart / 2 - half).coerceAtMost(long * 0.45); mid[i] = Nm(mid[i].x + ((mid[k].x - mid[i].x) * s / long).roundToLong(), mid[i].y + ((mid[k].y - mid[i].y) * s / long).roundToLong()) }
    trim(start, 0, 1); trim(end, mid.lastIndex, mid.lastIndex - 1)
    fun side(sign: Int) = mid.indices.map { i -> fun normal(p: Nm, q: Nm): Pair<Double, Double> { val l = p.far(q); return -(q.y - p.y) / l to (q.x - p.x) / l }
        val n = if (i > 0) normal(mid[i - 1], mid[i]) else normal(mid[0], mid[1]); val m = if (i < mid.lastIndex) normal(mid[i], mid[i + 1]) else n
        // Where two offset lines meet. Very sharp corners would run far out, so they are held back.
        val k = sign * half / max(0.3, 1 + n.first * m.first + n.second * m.second); Nm(mid[i].x + ((n.first + m.first) * k).roundToLong(), mid[i].y + ((n.second + m.second) * k).roundToLong()) }
    val l = side(1); val r = side(-1); val pa = start.a.blob.middle(); val pb = start.b.blob.middle(); val left = pa.far(l[0]) + pb.far(r[0]) <= pa.far(r[0]) + pb.far(l[0]); val sa = if (left) l else r; val sb = if (left) r else l
    val ea = end?.let { if (it.a.net == start.a.net) it.a else it.b }?.blob?.middle(); val eb = end?.let { if (it.a.net == start.a.net) it.b else it.a }?.blob?.middle()
    val a = listOf(pa) + sa + listOfNotNull(ea); val b = listOf(pb) + sb + listOfNotNull(eb)
    val touch = a.zipWithNext().any { (p, q) -> b.zipWithNext().any { (s, t) -> Blob.line(p, q, width).gap(Blob.line(s, t, width)) < min(gap, rules.gap) - 1000 } }
    return Pair2(BoardEdit.tidy(a), BoardEdit.tidy(b), if (touch) "where the two tracks of the pair would cross or touch. Turn a part around, or leave more room at its pins" else clash(a, width, on, start.a.net) ?: clash(b, width, on, start.b.net)) }
