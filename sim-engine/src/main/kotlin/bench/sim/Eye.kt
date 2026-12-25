package bench.sim

import kotlin.math.*

/**
 * All bits of a signal laid over each other. Where the lines leave a gap in the middle, a receiver can tell high from low; that gap is the eye.
 * [period] is the time of one bit. [pieces] hold time and value in turn, two bits long, with the middle of the eye at one bit.
 */
class Eye private constructor(val period: Double, val pieces: List<DoubleArray>, val bits: Int, /** What tells high from low. */ val middle: Double,
    /** The gap between the lowest high and the highest low, at the moment when it is largest. Below zero the eye is closed. */ val height: Double, val low: Double, val high: Double, /** That moment, as a part of the bit from 0 to 1. */ val best: Double,
    /** How far apart the earliest and latest edges are. */ val jitter: Double, val jitterRms: Double) {
    /** How long it is open at the middle. */ val width get() = max(0.0, period - jitter)

    companion object {
        /** [period] is measured when it is not given. Null when the signal has too few edges to be bits. */
        fun of(x: DoubleArray, y: DoubleArray, period: Double? = null): Eye? { if (x.size < 8) return null
            // The first tenth is left out, while the circuit is still settling.
            val from = x.first() + (x.last() - x.first()) * 0.1; val i0 = x.indexOfFirst { it >= from }; val part = y.copyOfRange(i0, y.size); val mid = (part.max() + part.min()) / 2; if (part.max() - part.min() < 1e-12) return null
            val edges = Span.crossings(x, DoubleArray(y.size) { y[it] - mid }).filter { it >= from }; if (edges.size < 6) return null
            var t = period ?: edges.zipWithNext { a, b -> b - a }.sorted().let { it[it.size / 10] }; if (t <= 0 || !t.isFinite()) return null
            if (period == null) repeat(4) { var time = 0.0; var n = 0L; edges.zipWithNext { a, b -> val k = ((b - a) / t).roundToLong(); if (k in 1..20) { time += b - a; n += k } }; if (n > 0) t = time / n }
            // Times go round with the bit, so their average is taken on a circle.
            val turn = 2 * PI / t; val at = atan2(edges.sumOf { sin(it * turn) }, edges.sumOf { cos(it * turn) }) / turn; val off = edges.map { e -> (e - at) - ((e - at) / t).roundToLong() * t }; val jitter = off.max() - off.min(); val rms = sqrt(off.sumOf { it * it } / off.size)
            val first = ceil((from - at) / t).toLong(); val last = floor((x.last() - at) / t).toLong() - 1; if (last - first < 5) return null; val n = min(last - first + 1, 4000L).toInt(); val start = DoubleArray(n) { at + (first + it) * t }
            var best = 0.5; var height = -1e300; var low = mid; var high = mid; val steps = 100; val seen = Array(n) { i -> DoubleArray(steps - 1) { k -> Span.at(x, y, start[i] + t * (k + 1) / steps) } }
            // What a bit is, is decided in its middle and then followed to the other moments.
            val up = BooleanArray(n) { seen[it][steps / 2 - 1] > mid }; if (up.all { it } || up.none { it }) return null
            for (k in 0 until steps - 1) { var a = Double.MAX_VALUE; var b = -Double.MAX_VALUE; for (i in 0 until n) if (up[i]) a = min(a, seen[i][k]) else b = max(b, seen[i][k]); if (a - b > height + 1e-9 * abs(height)) { height = a - b; best = (k + 1.0) / steps; low = b; high = a } }
            val shown = start.take(600).map { s -> val a = s - t / 2; val b = s + 1.5 * t; var i = x.binarySearch(a).let { if (it < 0) -it - 1 else it }; val o = ArrayList<Double>(); o += 0.0; o += Span.at(x, y, a); while (i < x.size && x[i] < b) { if (x[i] > a) { o += x[i] - a; o += y[i] }; i++ }; if (b <= x.last()) { o += 2 * t; o += Span.at(x, y, b) }; o.toDoubleArray() }
            return Eye(t, shown, n, mid, height, low, high, best, jitter, rms) }
    }
}
