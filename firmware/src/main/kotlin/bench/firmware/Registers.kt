package bench.firmware

import java.util.BitSet

/**
 * Gives every value a place among the 32 registers.
 * r0, r26, r27, r30 and r31 are for the emitter's own use, r1 is always 0 and r28/r29 point at the frame. The rest is handed out here:
 * r18 to r25 are lost in a call, r2 to r17 are kept by whoever is called.
 */
internal object Registers {
    fun assign(r: Routine) { for (x in r.blocks) x.l.trimToSize(); prune(r); var round = 0; while (true) { val bad = colour(r) ; if (bad.isEmpty()) return; if (++round > 40) throw IllegalStateException("No registers for ${r.label}"); spill(r, bad) } }

    private fun prune(r: Routine) { val seen = HashSet<Blk>(); val q = ArrayDeque(listOf(r.order[0])); while (q.isNotEmpty()) { val b = q.removeLast(); if (!seen.add(b)) continue
            // Nothing after a jump is ever reached.
            val e = b.l.indexOfFirst { it.op == Op.JUMP || it.op == Op.RET }; if (e >= 0) while (b.l.size > e + 1) b.l.removeAt(b.l.size - 1); q += b.next }; r.order.retainAll(seen) }

    private fun colour(r: Routine): List<V> {
        val n = r.count; val all = arrayOfNulls<V>(n); for (b in r.order) for (i in b.l) { i.uses { all[it.id] = it }; i.defs { all[it.id] = it } }
        // What is still needed at the end of each block.
        val use = HashMap<Blk, BitSet>(); val def = HashMap<Blk, BitSet>(); for (b in r.order) { val u = BitSet(n); val d = BitSet(n); for (i in b.l) { i.uses { if (!d[it.id]) u.set(it.id) }; i.defs { d.set(it.id) } }; use[b] = u; def[b] = d; b.live = BitSet(n) }
        val into = HashMap<Blk, BitSet>(); for (b in r.order) into[b] = BitSet(n); var again = true; while (again) { again = false; for (b in r.order.asReversed()) { val o = b.live; for (s in b.next) into[s]?.let { o.or(it) }; val x = o.clone() as BitSet; x.andNot(def[b]!!); x.or(use[b]!!); if (x != into[b]) { into[b] = x; again = true } } }
        // Two values that are needed at the same time cannot share a register.
        val clash = Array(n) { BitSet(n) }; for (v in all) v?.let { it.weight = 0.0; it.crosses = false; it.reg = -1; it.same.clear(); it.hint = -1; it.high = false }
        fun pair(a: V, b: V) { if (a !== b) { clash[a.id].set(b.id); clash[b.id].set(a.id) } }
        for (b in r.order) { val live = b.live.clone() as BitSet; val w = Math.pow(8.0, minOf(b.depth, 6).toDouble()); var k = b.l.size - 1
            while (k >= 0) { val i = b.l[k]
                if (i.pure && i.d != null && !live[i.d!!.id]) { b.l.removeAt(k--); continue }   // nobody asks for it
                val m = if (i.op == Op.MOV && i.a is V && (i.a as V).size == i.d!!.size) i.a as V else null; i.defs { d -> var j = live.nextSetBit(0); while (j >= 0) { if (j != d.id && j != m?.id) pair(d, all[j]!!); j = live.nextSetBit(j + 1) }; d.weight += w }; if (i.op == Op.ENTRY) for (x in i.args) for (y in i.args) pair(x as V, y as V)
                i.defs { live.clear(it.id) }; if (i.op == Op.CALL) { var j = live.nextSetBit(0); while (j >= 0) { all[j]!!.crosses = true; j = live.nextSetBit(j + 1) } }
                i.uses { live.set(it.id); it.weight += w }; if (i.d != null && i.b is V) pair(i.d!!, i.b as V)
                if (m != null) { i.d!!.same += m; m.same += i.d!! } else if (i.d != null && i.a is V && i.op != Op.LD) { if (i.d!!.size == (i.a as V).size) { i.d!!.same += i.a as V; (i.a as V).same += i.d!! } }
                if (i.b is C || i.op == Op.MOV && i.a is C) { i.d?.high = true; (i.a as? V)?.high = true }
                if (i.op == Op.CALL || i.op == Op.ENTRY) { var room = 26; for ((j, x) in i.args.withIndex()) { val s = if (i.op == Op.ENTRY) (x as V).size else i.n shr (4 * j) and 15; room -= (s + 1) and 1.inv(); if (x is V) x.hint = room }; if (i.op == Op.CALL) i.d?.let { it.hint = if (it.size == 4) 22 else 24 } }; if (i.op == Op.RET) (i.a as? V)?.hint = if (i.n == 4) 22 else 24
                k-- } }
        val bad = ArrayList<V>(); val order = all.filterNotNull().sortedWith(compareByDescending<V> { it.fixed }.thenByDescending { it.weight / it.size }.thenByDescending { it.size }.thenBy { it.id })
        for (v in order) {
            var taken = 0L; val c = clash[v.id]; var j = c.nextSetBit(0); while (j >= 0) { val o = all[j]; if (o != null && o.reg >= 0) taken = taken or (((1L shl o.size) - 1) shl o.reg); j = c.nextSetBit(j + 1) }
            val m = (1L shl v.size) - 1; fun free(x: Int) = x >= 2 && x + v.size <= 26 && (v.size == 1 || x % 2 == 0) && taken and (m shl x) == 0L && (!v.crosses || x + v.size <= 18)
            var best = -1; for (s in v.same) if (s.reg >= 0 && free(s.reg) && (!v.high || s.reg >= 16 || v.crosses)) { best = s.reg; break }; if (best < 0 && v.hint >= 0 && free(v.hint)) best = v.hint
            if (best < 0) { val o = if (v.crosses) late else if (v.size == 1) singles else early; for (x in o) if (free(x)) { best = x; break } }; if (best >= 0) v.reg = best else if (v.fixed) { val w = all.filterNotNull().filter { c[it.id] && !it.fixed && it.reg >= 0 }.minByOrNull { it.weight } ?: throw IllegalStateException("${r.label}: too many values at once"); bad += w } else bad += v
        }
        return bad.distinct()
    }
    private val early = listOf(24, 22, 20, 18, 16, 14, 12, 10, 8, 6, 4, 2); private val late = (17 downTo 2).toList(); private val singles = listOf(25, 24, 23, 22, 21, 20, 19, 18) + (17 downTo 2)

    /** Moves values out of the registers into the frame, with short-lived stand-ins where they are used. */
    private fun spill(r: Routine, bad: List<V>) {
        for (v in bad) { v.home = Slot(r.frame, v.size); r.frame += v.size }
        for (b in r.order) { val l = ArrayList<I>(b.l.size + 8)
            for (i in b.l) { val stand = HashMap<V, V>(); fun of(x: V, load: Boolean): V { val h = x.home ?: return x; return stand.getOrPut(x) { V(r.count++, x.size).also { it.fixed = true; if (load) l += I(Op.LD, it, mem = Mem(slot = h), pos = i.pos) } } }
                if (i.op == Op.MOV && i.a is V && (i.a as V).home != null && i.d!!.home == null && (i.a as V).size >= i.d!!.size) { l += I(Op.LD, i.d, mem = Mem(slot = (i.a as V).home), pos = i.pos); continue }
                (i.a as? V)?.let { i.a = of(it, true) }; (i.b as? V)?.let { i.b = of(it, true) }; i.mem?.let { m -> m.base?.let { x -> if (x.home != null) i.mem = Mem(of(x, true), null, null, m.off, m.flash, m.vol) } }; if (i.op != Op.ENTRY) i.args = i.args.map { if (it is V) of(it, true) else it }
                l += i; val after = ArrayList<I>(); i.d?.let { d -> d.home?.let { h -> val t = V(r.count++, d.size); t.fixed = true; i.d = t; after += I(Op.ST, a = t, mem = Mem(slot = h), n = d.size, pos = i.pos) } }
                if (i.op == Op.ENTRY) i.args = i.args.map { x -> x as V; x.home?.let { h -> V(r.count++, x.size).also { t -> t.fixed = true; after += I(Op.ST, a = t, mem = Mem(slot = h), n = x.size, pos = i.pos) } } ?: x }; l += after }
            b.l.clear(); b.l += l }
    }
}
