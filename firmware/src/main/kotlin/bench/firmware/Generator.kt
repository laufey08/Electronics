package bench.firmware

/** Turns the tree of a function into steps. */
internal class Generator(private val front: Front, private val chip: Chip) {
    private lateinit var r: Routine; private lateinit var b: Blk; private var pos = 0; private var depth = 0
    private val regs = HashMap<Var, V>(); private val slots = HashMap<Var, Slot>(); private val refs = HashMap<Var, V>(); private val places = java.util.IdentityHashMap<Any, Mem>(); private var top = 0
    private class Undo(val mem: Mem, val type: Type, val flag: V?)
    private var scopes = ArrayList<ArrayList<Undo>>(); private var temps = ArrayList<Undo>(); private var maybe = 0; private var startBlock: Blk? = null; private var startAt = 0
    private class Loop0(val out: Blk, val again: Blk?, val scopes: Int)
    private val loops = ArrayList<Loop0>(); private val labels = HashMap<String, Blk>(); private val cases = java.util.IdentityHashMap<Case, Blk>()
    val vtables = LinkedHashSet<Cls>(); val asked = LinkedHashSet<Fn>()

    // ---- Steps ----
    private fun v(size: Int) = V(r.count++, size)
    private fun blk() = Blk(r.blocks.size).also { it.depth = depth; r.blocks += it }
    private fun put(i: I) { b.l += i }
    private fun at(x: Blk) { b = x; r.order += x; x.depth = maxOf(x.depth, depth) }
    private fun jump(x: Blk) { if (b.l.lastOrNull()?.op.let { it != Op.JUMP && it != Op.RET }) put(I(Op.JUMP, to = x, pos = pos)) }
    private fun go(x: Blk) { jump(x); at(x) }
    private fun alloc(size: Int): Slot { val s = Slot(top, size); top += size; r.frame = maxOf(r.frame, top); return s }
    private fun reg(o: Opd, size: Int = (o as? V)?.size ?: 2): V = o as? V ?: v(size).also { put(I(Op.MOV, it, o, pos = pos)) }
    private fun bin(op: Op, a: Opd, x: Opd, size: Int, into: V? = null): V { var p = a; var q = x; if (p is C && op in commuting) { p = x; q = a }; val d = if (into != null && into.size == size && into !== q) into else v(size); put(I(op, d, if (p is C) reg(p, size) else p, q, pos = pos)); return d }
    private fun lea(m: Mem): Opd = if (m.base != null) { if (m.off == 0) m.base else bin(Op.ADD, m.base, C(m.off.toLong()), 2) } else if (m.slot != null) v(2).also { put(I(Op.LEA, it, mem = m, pos = pos)) } else C(m.off.toLong(), m.sym)
    private fun load(m: Mem, size: Int, into: V? = null): V { val d = if (into != null && into.size == size) into else v(size); put(I(Op.LD, d, mem = m, pos = pos)); return d }
    private fun store(m: Mem, x: Opd, size: Int) { put(I(Op.ST, a = if (x is V && x.size > size) low(x, size) else x, mem = m, n = size, pos = pos)) }
    private fun low(x: Opd, size: Int, into: V? = null): Opd = when { x is C -> if (x.sym != null) x else C(x.n and (if (size >= 8) -1L else (1L shl 8 * size) - 1)); (x as V).size == size -> x; else -> (into?.takeIf { it.size == size } ?: v(size)).also { put(I(Op.MOV, it, x, pos = pos)) } }
    private fun mask(n: Long, size: Int) = C(n and ((1L shl 8 * size) - 1))
    private fun helper(name: String, args: List<Opd>, size: Int): V? { val f = front.named(name); front.use(f); asked += f; r.calls = true; val d = if (size > 0) v(size) else null; val sizes = f.type.params.map { it.size }; put(I(Op.CALL, d, args = args.mapIndexed { i, x -> if (x is C && x.sym == null) x else sized(x, sizes[i]) }, text = f.label, n = argSizes(sizes, args.size), pos = pos)); return d }

    // ---- Functions ----
    fun routine(f: Fn): Routine {
        r = Routine(f, f.label); regs.clear(); slots.clear(); refs.clear(); places.clear(); top = 0; scopes = ArrayList(); temps = ArrayList(); loops.clear(); labels.clear(); cases.clear(); maybe = 0; depth = 0; pos = f.bodyPos; at(blk())
        r.interrupt = f.interrupt >= 0; r.nested = f.nested; r.naked = f.naked; r.endless = f.name == "main" && f.cls == null
        val all = listOfNotNull(f.retVar, f.thisVar) + f.params; val inRegs = ArrayList<V>(); var room = 26; var stack = 0; val late = ArrayList<() -> Unit>(); var full = f.type.va
        for (x in all) {
            val size = if (x.byRef) 2 else x.type.size; val need = (size + 1) and 1.inv(); val d = v(size); if (!full && room - need >= 18) { room -= need; inRegs += d } else { full = true; val s = Slot(stack, size, true); stack += size; if (!x.byRef && f.type.va) { slots[x] = s; continue }; late += { put(I(Op.LD, d, mem = Mem(slot = s), pos = pos)) } }
            if (x.byRef) refs[x] = d else if (x.taken || x.type.vol) { val s = alloc(size); slots[x] = s; late += { store(Mem(slot = s), d, size) } } else regs[x] = d
        }
        r.stackArgs = stack; if (inRegs.isNotEmpty()) put(I(Op.ENTRY, args = inRegs, pos = pos)); late.forEach { it() }; scope { (f.tree as Block).let { t -> t.l.forEach { s -> stmt(s) }; pos = t.end } }
        if (b.l.lastOrNull()?.op != Op.RET) put(if (f.retVar != null && f.ret.ref) I(Op.RET, a = C(0), n = 2, pos = pos) else I(Op.RET, pos = pos)); return r
    }
    /** What has to run before main: the variables that need more than bytes. */
    fun startup(steps: List<E>): Routine { r = Routine(null, "__init"); regs.clear(); slots.clear(); refs.clear(); places.clear(); top = 0; scopes = ArrayList(); temps = ArrayList(); depth = 0; at(blk()); scope { for (e in steps) { pos = e.pos; whole { effect(e) } } }; put(I(Op.RET, pos = pos)); return r }

    private inline fun scope(f: () -> Unit) { val t0 = top; val l = ArrayList<Undo>(); scopes.add(l); f(); undo(l); scopes.removeAt(scopes.size - 1); top = t0 }
    private fun ended() = b.l.lastOrNull()?.op.let { it == Op.JUMP || it == Op.RET }
    private fun undo(l: List<Undo>) { if (ended()) return; for (u in l.asReversed()) { val skip = u.flag?.let { f -> val go = blk(); val on = blk(); put(I(Op.BRANCH, a = f, b = C(0), cc = CC.EQ, to = go, n = 1, pos = pos)); put(I(Op.JUMP, to = on, pos = pos)); at(on); go }; val p = Place(Any(), u.type, pos); places[p.key] = u.mem; for (e in front.destroy(p, u.type)) effect(e); if (skip != null) go(skip) } }
    /** One statement: what it makes along the way is gone at its end. */
    private inline fun whole(f: () -> Unit) { val t0 = top; val old = temps; val sb = startBlock; val sa = startAt; temps = ArrayList(); startBlock = b; startAt = b.l.size; f(); undo(temps); temps = old; startBlock = sb; startAt = sa; top = t0 }

    // ---- Statements ----
    private fun stmt(s: S) {
        if (s !is Block && s !is Label && s !is Case) pos = s.pos
        when (s) {
            is Block -> if (s.end == -1) s.l.forEach { stmt(it) } else scope { s.l.forEach { stmt(it) }; if (s.end > 0) pos = s.end }
            is ExprS -> whole { effect(s.e) }
            is DeclS -> declare(s)
            is StaticS -> { val go = blk(); val on = blk(); val m = Mem(sym = s.guard.label); put(I(Op.BRANCH, a = load(m, 1), b = C(0), cc = CC.NE, to = go, n = 1, pos = pos)); put(I(Op.JUMP, to = on, pos = pos)); at(on); store(m, C(1), 1); whole { s.make.forEach { effect(it) } }; go(go) }
            is If -> scope { s.decl?.let { stmt(it) }; val c = s.c; if (c is Num) { if (c.v != 0L) stmt(s.a) else s.b?.let { stmt(it) }; return@scope }; val y = blk(); val out = blk(); val n = if (s.b != null) blk() else out; test(c, y, n); at(y); stmt(s.a); jump(out); if (s.b != null) { at(n); stmt(s.b); jump(out) }; at(out) }
            is While -> { val c = blk(); val out = blk(); jump(c); depth++; at(c); val body = blk(); if (s.c is Num && s.c.v != 0L) jump(body) else test(s.c, body, out); at(body); loop(out, c) { stmt(s.body) }; jump(c); depth--; at(out) }
            is DoWhile -> { val body = blk(); val c = blk(); val out = blk(); jump(body); depth++; at(body); loop(out, c) { stmt(s.body) }; go(c); if (s.c is Num) { if (s.c.v != 0L) jump(body) else jump(out) } else test(s.c, body, out); depth--; at(out) }
            is For -> scope { s.init?.let { stmt(it) }; val c = blk(); val body = blk(); val st = blk(); val out = blk(); jump(c); depth++; at(c); if (s.c == null || s.c is Num && s.c.v != 0L) jump(body) else test(s.c, body, out); at(body); loop(out, st) { stmt(s.body) }; go(st); s.step?.let { pos = s.pos; whole { effect(it) } }; jump(c); depth--; at(out) }
            is Switch -> switch(s)
            is Case -> cases[s]?.let { go(it) }
            is Break -> { val l = loops.last(); leave(l.scopes); jump(l.out); at(blk()) }
            is Continue -> { val l = loops.last { it.again != null }; leave(l.scopes); jump(l.again!!); at(blk()) }
            is Return -> { val f = r.fn!!; var x: Opd? = null; if (s.e.isNotEmpty()) whole { if (f.ret.big) s.e.forEach { effect(it) } else { s.e.dropLast(1).forEach { effect(it) }; x = value(s.e.last()); if (temps.isNotEmpty() || scopes.any { it.isNotEmpty() }) x = v(f.ret.size).also { d -> put(I(Op.MOV, d, x, pos = pos)) } } }; leave(0); put(I(Op.RET, a = x, n = if (x != null) f.ret.size else 0, pos = pos)); at(blk()) }
            is Goto -> { if (r.fn!!.gotos[s.name] != -1) throw Stop(s.pos, "There is no label called ${s.name} in ${r.fn!!.name}"); jump(labels.getOrPut(s.name) { blk() }); at(blk()) }
            is Label -> { val x = labels.getOrPut(s.name) { blk() }; go(x); x.depth = maxOf(x.depth, 1) }
            is AsmS -> put(I(Op.ASM, text = s.text, pos = pos))
        }
    }
    private inline fun loop(out: Blk, again: Blk?, f: () -> Unit) { loops.add(Loop0(out, again, scopes.size)); f(); loops.removeAt(loops.size - 1) }
    private fun leave(to: Int) { for (i in scopes.size - 1 downTo to) undo(scopes[i]) }
    private fun switch(s: Switch) {
        val out = blk(); if (s.c.type.big) { long(s, out); return }; val x: Opd; val size: Int; val n = s.cases.filter { !it.default }; val u8 = fitsU(s.c, 8) && n.all { it.from in 0..255 && it.to in 0..255 }; size = if (u8) 1 else s.c.type.size; var k: Opd? = null; whole { k = reg(value(s.c, size), size) }; x = k!!; for (c in s.cases) cases[c] = blk()
        for (c in n) { val on = blk(); val y = cases[c]!!; if (c.from == c.to) put(I(Op.BRANCH, a = x, b = mask(c.from, size), cc = CC.EQ, to = y, n = size, pos = pos)) else put(I(Op.BRANCH, a = bin(Op.SUB, x, mask(c.from, size), size), b = mask(c.to - c.from + 1, size), cc = CC.LTU, to = y, n = size, pos = pos)); put(I(Op.JUMP, to = on, pos = pos)); at(on) }
        jump(s.cases.firstOrNull { it.default }?.let { cases[it] } ?: out); at(blk()); loop(out, null) { stmt(s.body) }; go(out)
    }
    private fun long(s: Switch, out: Blk) {
        var lo: Opd? = null; var hi: Opd? = null; whole { val m = place(s.c); lo = load(m, 4); hi = load(m.plus(4), 4) }; for (c in s.cases) cases[c] = blk()
        for (c in s.cases) if (!c.default) { if (c.from != c.to) throw Stop(c.pos, "A range of cases does not work with ${s.c.type}"); val half = blk(); val on = blk(); put(I(Op.BRANCH, a = lo, b = mask(c.from, 4), cc = CC.EQ, to = half, n = 4, pos = pos)); put(I(Op.JUMP, to = on, pos = pos)); at(half); put(I(Op.BRANCH, a = hi, b = mask(c.from shr 32, 4), cc = CC.EQ, to = cases[c], n = 4, pos = pos)); put(I(Op.JUMP, to = on, pos = pos)); at(on) }
        jump(s.cases.firstOrNull { it.default }?.let { cases[it] } ?: out); at(blk()); loop(out, null) { stmt(s.body) }; go(out)
    }
    private fun declare(s: DeclS) {
        val x = s.v; val ty = x.type; if (ty.arr || ty.isCls || ty.big || x.taken || ty.vol) { val m = slots.getOrPut(x) { alloc(ty.size) }; whole { s.make.forEach { effect(it) } }; if (front.destroy(Place(Any(), ty, s.pos), ty).isNotEmpty()) scopes.last() += Undo(Mem(slot = m), ty, null) }
        else if (ty.ref && s.make.singleOrNull()?.let { a -> a is Assign && a.b.let { b -> b is AddrOf && (b.a is Temp || b.a is Call && b.a.type.isCls) } } == true) {
            // An object without a name that gets one lives as long as the name.
            val old = temps; temps = ArrayList(); val d = regs.getOrPut(x) { v(2) }; set(d, value((s.make[0] as Assign).b)); val kept = temps.removeLastOrNull(); undo(temps); temps = old; if (kept != null) scopes.last() += kept
        } else { val d = regs.getOrPut(x) { v(ty.size) }; val a = s.make.lastOrNull(); whole { s.make.dropLast(1).forEach { effect(it) }; if (a is Assign && a.a is VarE && a.a.v === x) set(d, value(a.b, d.size, d)) else a?.let { effect(it) } } }
    }
    private fun set(d: V, x: Opd) { if (x !== d) put(I(Op.MOV, d, x, pos = pos)) }

    // ---- Places ----
    fun place(e: E): Mem = when (e) {
        is VarE -> { val x = e.v; if (x.global) Mem(sym = x.label, vol = e.type.isVol, flash = x.flash) else refs[x]?.let { Mem(base = it) } ?: slots[x]?.let { Mem(slot = it, vol = e.type.isVol) } ?: throw Stop(e.pos, "(inside) ${x.name} has no place") }
        is Str -> Mem(sym = front.text(e.text).label)
        is Deref -> pointer(e.a).q(e.type.isVol)
        is MemberE -> place(e.a).plus(e.f.off).let { it.q(e.type.isVol) }
        is Place -> places[e.key]!!
        is Cond -> { val d = v(2); val y = blk(); val n = blk(); val out = blk(); branch(e.c, y, n); maybe++; at(y); set(d, lea(place(e.a))); jump(out); at(n); set(d, lea(place(e.b))); maybe--; go(out); Mem(base = d) }
        is Comma -> { effect(e.a); place(e.b) }
        is Seq -> { e.steps.forEach { effect(it) }; place(e.last) }
        is Assign -> { effect(e); place(e.a) }
        is Step -> if (e.post) { val s = Mem(slot = alloc(e.type.size)); copy(s, place(e.a), e.type.size); effect(e); s } else { effect(e); place(e.a) }
        is Temp -> { val s = Mem(slot = alloc(e.type.size)); val p = Place(Any(), e.type, e.pos); places[p.key] = s; e.make(p).forEach { effect(it) }; remember(s, e.type); s }
        is Call, is Bin, is Un, is Cast, is Num -> if (e.type.big) { val s = Mem(slot = alloc(e.type.size)); big(e, s); if (e.type.isCls) remember(s, e.type); s } else { val s = Mem(slot = alloc(e.type.size)); store(s, value(e), e.type.size); s }
        else -> throw Stop(e.pos, "(inside) no place for this")
    }
    private fun remember(m: Mem, ty: Type) { if (front.destroy(Place(Any(), ty, pos), ty).isEmpty()) return; val f = if (maybe > 0) { val x = v(1); startBlock!!.l.add(startAt, I(Op.MOV, x, C(0), pos = pos)); set(x, C(1)); x } else null; temps += Undo(m, ty, f) }
    private fun pointer(a: E): Mem = when { a is AddrOf && !a.a.type.fn -> place(a.a); a is Num -> Mem(off = a.v.toInt()); a is Cast && a.type.size == 2 && a.a.type.size == 2 && !a.a.type.big -> pointer(a.a); a is Bin && a.op == "+" && a.b is Num && a.type.size == 2 -> pointer(a.a).plus((a.b as Num).v.toShort().toInt()); a is Bin && a.op == "-" && a.b is Num && a.type.size == 2 -> pointer(a.a).plus(-(a.b as Num).v.toShort().toInt())
        else -> when (val x = value(a)) { is V -> Mem(base = x); is C -> Mem(sym = x.sym, off = x.n.toShort().toInt()) } }

    // ---- 64-bit numbers and objects: in memory ----
    private fun big(e: E, at: Mem) {
        if (e.type.isCls) { effect(Copy(Place(Any(), e.type, e.pos).also { places[it.key] = at }, e)); return }
        fun adr(x: E) = lea(place(x))
            val here by lazy(LazyThreadSafetyMode.NONE) { lea(at) }
        when {
            e is Num -> for (i in 0 until 4) store(at.plus(2 * i), C(e.v shr (16 * i) and 0xFFFF), 2)
            e is Cast && e.a.type.float -> { val x = value(e.a); helper(if (e.type.signed) "__fixll" else "__fixull", listOf(here, x), 0) }
            e is Cast && e.a.type.big -> copy(at, place(e.a), 8)
            e is Cast -> { val n = e.a.type.size; val x = reg(value(e.a), n); val w = if (n == 4) x else v(4).also { put(I(if (e.a.type.signed) Op.SEXT else Op.ZEXT, it, x, pos = pos)) }; store(at, w, 4); store(at.plus(4), if (e.a.type.signed) bin(Op.SAR, w, C(31), 4) else C(0), 4) }
            e is Un -> helper(if (e.op == '-') "__neg64" else "__com64", listOf(here, adr(e.a)), 0)
            e is Bin -> { val s = if (e.type.signed) "s" else "u"; if (e.op == "<<" || e.op == ">>") { val x = adr(e.a); helper(if (e.op == "<<") "__shl64" else "__shr64$s", listOf(here, x, value(e.b)), 0) } else { val x = adr(e.a); val y = adr(e.b); helper(when (e.op) { "+" -> "__add64"; "-" -> "__sub64"; "*" -> "__mul64"; "/" -> "__div64$s"; "%" -> "__mod64$s"; "&" -> "__and64"; "|" -> "__or64"; else -> "__xor64" }, listOf(here, x, y), 0) } }
            e is Call -> call(e, at)
            else -> copy(at, place(e), 8)
        }
    }
    private fun copy(to: Mem, from: Mem, n: Int) { if (n <= 8 && !(to.flash)) { var i = 0; val l = ArrayList<Triple<Int, Int, V>>(); while (i < n) { val k = if (n - i >= 4) 4 else if (n - i >= 2) 2 else 1; val x = load(from.plus(i), k); store(to.plus(i), x, k); i += k } } else { val d = lea(to); helper(if (from.flash) "__copyflash" else "__copy", listOf(d, lea(from), C(n.toLong())), 0) } }

    // ---- For their effect only ----
    fun effect(e: E) { when (e) {
        is Seq -> { e.steps.forEach { effect(it) }; effect(e.last) }; is Comma -> { effect(e.a); effect(e.b) }; is Zero -> { val m = place(e.to); val n = e.to.type.size; if (n <= 8) { var i = 0; while (i < n) { val k = minOf(if (n - i >= 2) 2 else 1, n - i); store(m.plus(i), C(0), k); i += k } } else helper("__zero", listOf(lea(m), C(n.toLong())), 0) }
        is Copy -> { val c = e.from; if (c is Call && c.type.isCls) call(c, place(e.to)) else if (c is Temp) { val p = Place(Any(), c.type, c.pos); places[p.key] = place(e.to); c.make(p).forEach { effect(it) } } else if (c is Cond && !c.lv) { val y = blk(); val n = blk(); val out = blk(); val m = place(e.to).let { if (it.base != null) it else it }; branch(c.c, y, n); maybe++; val p = Place(Any(), c.type, c.pos); places[p.key] = m; at(y); effect(Copy(p, c.a)); jump(out); at(n); effect(Copy(p, c.b)); maybe--; go(out) } else { val m = place(e.to); copy(m, place(c), if (c is Str) minOf(c.text.length + 1, e.to.type.size) else c.type.size) } }
        is Loop -> { val el = e.arr.type.of!!; val i = v(2); val m = place(e.arr); val all = e.arr.type.n * el.size; set(i, lea(if (e.back) m.plus(all) else m)); val end = v(2); set(end, if (e.back) lea(m) else bin(Op.ADD, i, C(all.toLong()), 2)); if (e.arr.type.n > 0) { val body = blk(); val out = blk(); jump(body); depth++; at(body); val p = Place(Any(), el, e.pos); places[p.key] = Mem(base = i); if (e.back) put(I(Op.ADD, i, i, C(-el.size.toLong() and 0xFFFF), pos = pos)); e.each(p).forEach { effect(it) }; if (!e.back) put(I(Op.ADD, i, i, C(el.size.toLong()), pos = pos)); put(I(Op.BRANCH, a = i, b = end, cc = CC.NE, to = body, n = 2, pos = pos)); put(I(Op.JUMP, to = out, pos = pos)); depth--; at(out) } }
        is Delete -> delete(e); is Call -> call(e, null); is Assign -> if (e.type.big) bigAssign(e) else assign(e, false); is Step -> if (e.type.big) bigStep(e) else step(e, false)
        is Cond -> { val y = blk(); val n = blk(); val out = blk(); branch(e.c, y, n); maybe++; at(y); effect(e.a); jump(out); at(n); effect(e.b); maybe--; go(out) }
        is Cast -> effect(e.a); is Bin -> if (e.op == "&&" || e.op == "||") { val y = blk(); val out = blk(); if (e.op == "&&") branch(e.a, y, out) else branch(e.a, out, y); maybe++; at(y); effect(e.b); maybe--; go(out) } else { effect(e.a); effect(e.b) }; is Un -> effect(e.a); is AddrOf -> if (!e.a.type.fn) effect(e.a); is FnE, is Num, is Str -> {}
        is Temp, is NewE -> if (e is Temp) place(e) else value(e); is MemberE -> if (e.type.isVol && !e.type.isCls) value(e) else effect(e.a); is Deref -> if (e.type.isVol && !e.type.isCls && !e.type.arr) value(e) else effect(e.a); is VarE -> if (e.type.isVol && e.type.scalar) value(e)
        else -> value(e) } }
    private fun bigAssign(e: Assign) { if (e.op.isEmpty()) { if (e.b is Num || e.b is Cast) big(e.b, place(e.a)) else { val t = place(e.b); copy(place(e.a), t, 8) } } else { val a = place(e.a); val p = Place(Any(), e.mid, e.pos); if (e.mid.big && e.a.type.big) { places[p.key] = a; val s = Mem(slot = alloc(8)); big(Bin(e.op, p, e.b, e.mid, e.pos), s); copy(a, s, 8) } else { val x = Bin(e.op, Cast(e.a, e.mid), e.b, e.mid, e.pos); val s = Mem(slot = alloc(8)); big(Cast(x, e.type.plain), s); copy(a, s, 8) } } }
    private fun bigStep(e: Step) { val m = place(e.a); val x = lea(m); helper("__add64", listOf(x, x, lea(place(Num(Type.LLONG, e.by.toLong(), e.pos)))), 0) }

    // ---- Values ----
    /** The lowest [want] bytes of [e]; in [into] if that is easy. */
    fun value(e: E, want: Int = e.type.size, into: V? = null): Opd {
        if (e.type.void) { effect(e); return C(0) }
        if (e.type.big) { val m = place(e); return load(m, minOf(want, 4), into) }
        return when (e) {
            is Num -> if (e.type.float) C(e.f.toFloat().toRawBits().toLong() and 0xFFFFFFFFL) else mask(e.v, want)
            is VarE -> { regs[e.v]?.let { return low(it, want, into) }; read(place(e), e, want, into) }
            is MemberE -> if (e.f.bits > 0) low(bits(e), want) else read(place(e), e, want, into)
            is Deref, is Place -> if (e is Place && e.key is Cls) { vtables += e.key; C(0, "vt.${e.key.name}") } else read(place(e), e, want, into)
            is FnE -> { front.use(e.fns[0]); asked += e.fns[0]; C(0, e.fns[0].label, true) }
            is AddrOf -> if (e.a is FnE) value(e.a) else if (e.a is Deref && e.a.a.type.fn) value(e.a.a) else low(lea(place(e.a)), want)
            is Un -> when (e.op) { '!' -> truth(e, into); '-' -> if (e.type.float) bin(Op.XOR, value(e.a), C(0x80000000L), 4, into) else one(Op.NEG, value(e.a, want), want, into); else -> one(Op.COM, value(e.a, want), want, into) }
            is Cast -> cast(e, want, into)
            is Bin -> binary(e, want, into)
            is Assign -> low(assign(e, true)!!, want)
            is Step -> low(step(e, true)!!, want)
            is Cond -> { val d = if (into?.size == want) into else v(want); val y = blk(); val n = blk(); val out = blk(); val t = v(want); branch(e.c, y, n); maybe++; at(y); set(t, value(e.a, want, t)); jump(out); at(n); set(t, value(e.b, want, t)); maybe--; go(out); set(d, t); d }
            is Comma -> { effect(e.a); value(e.b, want) }; is Seq -> { e.steps.forEach { effect(it) }; value(e.last, want, into) }
            is Call -> low(call(e, null)!!, want)
            is NewE -> make(e)
            is Str -> C(0, front.text(e.text).label)
            else -> throw Stop(e.pos, "(inside) no value for this")
        }
    }
    private fun one(op: Op, x: Opd, size: Int, into: V?): V { val d = if (into?.size == size) into else v(size); put(I(op, d, reg(x, size), pos = pos)); return d }
    private fun read(m: Mem, e: E, want: Int, into: V?): Opd = if (e.type.arr) low(lea(m), want) else if (e.type.isVol && want < e.type.size) low(load(m, e.type.size), want) else load(m, want, into)
    private fun bits(e: MemberE): Opd { val f = e.f; val n = (f.shift + f.bits + 7) / 8; val w = if (n > 2) 4 else n; var x: Opd = if (n == 3) { val t = v(4); put(I(Op.ZEXT, t, load(place(e), 2), pos = pos)); val h = v(4); put(I(Op.ZEXT, h, load(place(e).plus(2), 1), pos = pos)); bin(Op.OR, t, bin(Op.SHL, h, C(16), 4), 4) } else load(place(e), w); val size = e.type.size
        val top = w * 8 - f.shift - f.bits; if (e.type.signed) { x = bin(Op.SAR, bin(Op.SHL, x, C(top.toLong()), w), C((w * 8 - f.bits).toLong()), w) } else { if (f.shift > 0) x = bin(Op.SHR, x, C(f.shift.toLong()), w); if (top > 0) x = bin(Op.AND, x, C((1L shl f.bits) - 1), w) }; return if (w < size) v(size).also { put(I(if (e.type.signed) Op.SEXT else Op.ZEXT, it, x, pos = pos)) } else low(x, size) }
    private fun setBits(e: MemberE, x: Opd) { val f = e.f; val n = (f.shift + f.bits + 7) / 8; val w = if (n > 2) 4 else n; val m = place(e); val mk = ((1L shl f.bits) - 1) shl f.shift; var y: Opd = if (x is C) C(x.n and ((1L shl f.bits) - 1)) else if ((x as V).size < w) v(w).also { put(I(Op.ZEXT, it, x, pos = pos)) } else low(x, w); val old = if (n == 3) load(m, 4) else load(m, w); y = if (y is C) C(y.n shl f.shift) else bin(Op.AND, if (f.shift > 0) bin(Op.SHL, y, C(f.shift.toLong()), w) else y, C(mk), w); val z = bin(Op.OR, bin(Op.AND, old, mask(mk.inv(), w), w), y, w); if (n == 3) { store(m, low(z, 2), 2); store(m.plus(2), low(bin(Op.SHR, z, C(16), 4), 1), 1) } else store(m, z, w) }

    private fun cast(e: Cast, want: Int, into: V?): Opd {
        val from = e.a.type; val to = e.type; if (to.k == TK.BOOL && from.k != TK.BOOL) return truth(e, into)
        if (from.float && to.float) return value(e.a, want, into); if (to.float) { if (from.big) return helper(if (from.signed) "__floatll" else "__floatull", listOf(lea(place(e.a))), 4)!!; val x = value(e.a); val n = from.size; val y = if (n < 4) v(4).also { put(I(if (from.signed) Op.SEXT else Op.ZEXT, it, reg(x, n), pos = pos)) } else x; return helper(if (from.signed || n < 4) "__float" else "__floatu", listOf(y), 4)!! }
        if (from.float) return low(helper(if (to.signed || to.size < 4) "__fix" else "__fixu", listOf(value(e.a)), 4)!!, want)
        if (from.big) return load(place(e.a), want, into); if (want <= from.size) return value(e.a, want, into); val x = value(e.a); if (x is C && x.sym == null) return C(front.wrap(front.wrap(x.n, from), to) and ((1L shl 8 * want) - 1)); val d = if (into?.size == want) into else v(want); put(I(if (from.signed) Op.SEXT else Op.ZEXT, d, reg(x, from.size), pos = pos)); return d
    }
    /** 0 or 1 out of a condition. */
    private fun truth(e: E, into: V?): Opd {
        if (e is Bin && e.op in Expressions.compares || e is Cast) comparison(e)?.let { (cc, a, x, n) -> val d = if (into?.size == 1) into else v(1); put(I(Op.SET, d, a, x, cc = cc, n = n, pos = pos)); return d }
        val d = v(1); val y = blk(); val out = blk(); set(d, C(0)); branch(e, y, out); at(y); set(d, C(1)); go(out); return d
    }

    // How large a value can be, so that small numbers are handled as small numbers.
    private fun fitsU(e: E, n: Int): Boolean = when (e) { is Num -> e.type.int && e.v >= 0 && e.v < (1L shl n); is Cast -> e.a.type.int && !e.a.type.big && !(e.type.k == TK.BOOL && e.a.type.k != TK.BOOL) && (e.type.size * 8 > n || !e.type.signed) && (fitsU(e.a, n) || (!e.type.signed && e.type.size * 8 <= n)) || e.type.k == TK.BOOL; is Bin -> e.type.k == TK.BOOL || (e.op == "&" && (fitsU(e.a, n) || fitsU(e.b, n))) || (e.op == "|" || e.op == "^") && fitsU(e.a, n) && fitsU(e.b, n) || e.op == "+" && n > 8 && !e.type.big && e.type.size * 8 >= n && fitsU(e.a, n - 1) && fitsU(e.b, n - 1) && n <= e.type.size * 8 - (if (e.type.signed) 1 else 0) || (e.op == ">>" && e.b is Num && e.b.v < 32 && fitsU(e.a, n + e.b.v.toInt())) || (e.op == "%" && e.b is Num && e.b.v > 0 && e.b.v <= (1L shl n) && fitsU(e.a, 32)) || (e.op == "/" && fitsU(e.a, n) && fitsU(e.b, 31)); else -> !e.type.float && !e.type.big && !e.type.signed && e.type.scalar && e.type.size * 8 <= n && (e !is MemberE || e.f.bits == 0) || (e is MemberE && e.f.bits in 1..n && !e.type.signed) }
    private fun fitsS(e: E, n: Int): Boolean = when (e) { is Num -> e.type.int && e.v >= -(1L shl n - 1) && e.v < (1L shl n - 1); is Cast -> e.a.type.int && !e.a.type.big && e.type.k != TK.BOOL && e.type.signed && fitsS(e.a, n); is Bin, is Un -> false; else -> e.type.int && !e.type.big && (e.type.signed && e.type.size * 8 <= n) || fitsU(e, n - 1) }

    private data class Cmp(val cc: CC, val a: Opd, val b: Opd, val n: Int)
    private fun comparison(e: E): Cmp? {
        if (e is Cast && e.type.k == TK.BOOL) { val a = e.a; if (a.type.big) return null; if (a.type.float) return Cmp(CC.NE, bin(Op.AND, value(a), C(0x7FFFFFFF), 4), C(0), 4); val n = if (fitsU(a, 8)) 1 else if (fitsU(a, 16)) minOf(2, a.type.size) else a.type.size; return Cmp(CC.NE, value(a, n), C(0), n) }
        if (e !is Bin || e.op !in Expressions.compares) return null; val ty = e.a.type; var o = e.op
        if (ty.big) { val x = helper(if (ty.signed) "__cmp64s" else "__cmp64u", listOf(lea(place(e.a)), lea(place(e.b))), 1)!!; return zero(o, x) }
        if (ty.float) { val a = value(e.a); val x = value(e.b); if (o == "==" || o == "!=") return Cmp(if (o == "==") CC.NE else CC.EQ, helper("__eqsf", listOf(a, x), 1)!!, C(0), 1); val l = o[0] == '<'; return Cmp(CC.NE, helper(if (o.length == 2) "__lesf" else "__ltsf", if (l) listOf(a, x) else listOf(x, a), 1)!!, C(0), 1) }
        var n = ty.size; var s = ty.signed; for (k in listOf(1, 2)) if (k < ty.size || (k == ty.size && s)) { if (fitsU(e.a, 8 * k) && fitsU(e.b, 8 * k)) { n = k; s = false; break }; if (s && k < ty.size && fitsS(e.a, 8 * k) && fitsS(e.b, 8 * k)) { n = k; break } }
        var a = value(e.a, n); var x = value(e.b, n); if (a is C && a.sym == null) { val t = a; a = x; x = t; o = when (o) { "<" -> ">"; ">" -> "<"; "<=" -> ">="; ">=" -> "<="; else -> o } }
        if (o == ">" || o == "<=") { val c = x; val top = if (s) (1L shl 8 * n - 1) - 1 else (1L shl 8 * n) - 1; if (c is C && c.sym == null && c.n != top) { x = C(c.n + 1 and ((1L shl 8 * n) - 1)); o = if (o == ">") ">=" else "<" } else { val t = a; a = x; x = t; o = if (o == ">") "<" else ">=" } }
        return Cmp(when (o) { "==" -> CC.EQ; "!=" -> CC.NE; "<" -> if (s) CC.LT else CC.LTU; else -> if (s) CC.GE else CC.GEU }, reg(a, n), x, n)
    }
    private fun zero(o: String, x: V) = when (o) { "==" -> Cmp(CC.EQ, x, C(0), 1); "!=" -> Cmp(CC.NE, x, C(0), 1); "<" -> Cmp(CC.LT, x, C(0), 1); ">=" -> Cmp(CC.GE, x, C(0), 1); ">" -> Cmp(CC.GE, x, C(1), 1); else -> Cmp(CC.LT, x, C(1), 1) }
    /** A whole condition; objects that were made for it are gone before the jump. */
    private fun test(c: E, y: Blk, n: Blk) { if (Walk.objects(front, c)) { val d = v(1); whole { set(d, value(c, 1)) }; put(I(Op.BRANCH, a = d, b = C(0), cc = CC.NE, to = y, n = 1, pos = pos)); put(I(Op.JUMP, to = n, pos = pos)) } else { val t0 = top; branch(c, y, n); top = t0 } }
    private fun branch(e: E, y: Blk, n: Blk) {
        if (e is Un && e.op == '!') return branch(e.a, n, y); if (e is Num) return jump(if (e.v != 0L) y else n)
        if (e is Bin && (e.op == "&&" || e.op == "||")) { val m = blk(); if (e.op == "&&") branch(e.a, m, n) else branch(e.a, y, m); maybe++; at(m); branch(e.b, y, n); maybe--; return }
        // x & 8: one instruction tests one bit.
        val t = if (e is Cast && e.type.k == TK.BOOL) e.a to true else if (e is Bin && (e.op == "==" || e.op == "!=") && e.b is Num && e.b.type.int && e.b.v == 0L) e.a to (e.op == "!=") else null
        if (t != null) { val (a, on) = t; var x = a; while (x is Cast && x.type.int && x.a.type.int && !x.a.type.big && !x.type.big && x.type.k != TK.BOOL && x.type.size >= x.a.type.size) x = x.a; if (x is Bin && x.op == "&" && !x.type.big) { val k = x.b as? Num; if (k != null && java.lang.Long.bitCount(k.v and 0xFFFFFFFFL) == 1) { val bit = java.lang.Long.numberOfTrailingZeros(k.v); val n0 = if (bit < 8) 1 else if (bit < 16) 2 else 4; val w = reg(value(x.a, minOf(n0, x.type.size)), n0); put(I(Op.TEST, a = w, n = bit, to = y, cc = if (on) CC.NE else CC.EQ, pos = pos)); put(I(Op.JUMP, to = n, pos = pos)); return } } }
        val c = comparison(e); if (c != null) { put(I(Op.BRANCH, a = c.a as? V ?: reg(c.a, c.n), b = c.b, cc = c.cc, to = y, n = c.n, pos = pos)); put(I(Op.JUMP, to = n, pos = pos)); return }
        if (e is Cast && e.a.type.big) { val m = place(e.a); var x: Opd = load(m, 4); x = bin(Op.OR, x, load(m.plus(4), 4), 4); put(I(Op.BRANCH, a = x, b = C(0), cc = CC.NE, to = y, n = 4, pos = pos)); put(I(Op.JUMP, to = n, pos = pos)); return }
        val x = value(e); put(I(Op.BRANCH, a = reg(x, e.type.size), b = C(0), cc = CC.NE, to = y, n = e.type.size, pos = pos)); put(I(Op.JUMP, to = n, pos = pos))
    }

    private fun binary(e: Bin, want: Int, into: V?): Opd {
        if (e.type.k == TK.BOOL) return truth(e, into); val ty = e.type; val n = ty.size
        if (ty.float) { val a = value(e.a); val x = value(e.b); return helper(when (e.op) { "+" -> "__addsf"; "-" -> "__subsf"; "*" -> "__mulsf"; else -> "__divsf" }, listOf(a, x), 4)!! }
        if (ty.ptr) { val a = value(e.a); val x = value(e.b, 2); if (a is C && x is C && (a.sym == null || x.sym == null)) return C(if (e.op == "+") a.n + x.n else a.n - x.n, a.sym ?: x.sym, a.fn); return if (e.op == "+") bin(Op.ADD, a, x, 2, into) else bin(Op.SUB, a, x, 2, into) }
        return arith(e.op, ty, e.a, e.b, { w -> value(e.a, w) }, want, into, n)
    }
    private fun arith(op: String, ty: Type, a: E, x: E, first: (Int) -> Opd, want: Int, into: V?, n: Int): Opd {
        when (op) {
            "+", "-", "&", "|", "^" -> { val p = first(want); val q = value(x, want); return bin(when (op) { "+" -> Op.ADD; "-" -> Op.SUB; "&" -> Op.AND; "|" -> Op.OR; else -> Op.XOR }, p, q, want, into) }
            "*" -> { if (x is Num && x.v > 0 && java.lang.Long.bitCount(x.v) == 1) return bin(Op.SHL, first(want), C(java.lang.Long.numberOfTrailingZeros(x.v).toLong()), want, into)
                if (want == 2 && fitsU(a, 8) && fitsU(x, 8) && chip.mul) { val p = reg(first(1), 1); return bin(Op.MULU8, p, reg(value(x, 1), 1), 2, into) }; val p = first(want); val q = value(x, want); return if (want <= 2 && chip.mul) bin(Op.MUL, reg(p, want), if (q is C && want == 2) q else reg(q, want), want, into) else helper(when (want) { 1 -> "__mul8"; 2 -> "__mul16"; else -> "__mul32" }, listOf(p, q), want)!! }
            "<<" -> { val p = first(want); val q = value(x, 1); return bin(Op.SHL, reg(p, want), q, want, into) }
            ">>" -> { val w = if (fitsU(a, 8)) 1 else if (fitsU(a, 16) && n > 2) 2 else n; val p = reg(first(w), w); val q = value(x, 1); if (w < n) { val t = bin(Op.SHR, p, q, w, if (want == w) into else null); return if (want <= w) low(t, want) else (if (into?.size == want) into else v(want)).also { d -> put(I(Op.ZEXT, d, t, pos = pos)) } }; return low(bin(if (ty.signed) Op.SAR else Op.SHR, p, q, n, if (want == n) into else null), want) }
        }
        val mod = op == "%"; var w = n; var s = ty.signed; for (k in listOf(1, 2)) if (k < n || (k == n && s)) if (fitsU(a, 8 * k) && fitsU(x, 8 * k)) { w = k; s = false; break }
        val p = first(w); val z: Opd = if (!s && x is Num && x.v > 0 && java.lang.Long.bitCount(x.v) == 1) { if (mod) bin(Op.AND, p, C(x.v - 1), w) else bin(Op.SHR, p, C(java.lang.Long.numberOfTrailingZeros(x.v).toLong()), w) } else { val q = value(x, w); helper("__${if (mod) "mod" else "div"}${8 * w}${if (s) "s" else "u"}", listOf(p, q), w)!! }
        return if (w < want) (if (into?.size == want) into else v(want)).also { d -> put(I(if (s) Op.SEXT else Op.ZEXT, d, reg(z, w), pos = pos)) } else low(z, want)
    }

    private fun assign(e: Assign, need: Boolean): Opd? {
        val a = e.a; val ty = a.type; val n = ty.size
        val r0 = (a as? VarE)?.v?.let { regs[it] }
        if (r0 != null) { if (e.op.isEmpty()) set(r0, value(e.b, n, r0)) else set(r0, combined(e, { w -> low(r0, w) }, r0)); return r0 }
        val f = (a as? MemberE)?.f; if (f != null && f.bits > 0) { val x = if (e.op.isEmpty()) value(e.b) else combined(e, { w -> value(a, w) }, null); setBits(a, x); return if (need) x else null }
        if (e.op.isEmpty()) { val simple = a is VarE || e.b is Num || e.b is VarE; if (simple) { val x = value(e.b, n); val m = place(a); store(m, x, n); return if (need) x else null }; val m = keep(place(a), e.b); val x = value(e.b, n); store(m, x, n); return if (need) x else null }
        val m = place(a)
        // PORTB |= 1 << 5 is one instruction, so an interrupt cannot come in between.
        if (m.fixed && n == 1 && m.off in 0x20..0x3F && e.b is Num && !need) { val k = e.b.v.toInt() and 255; if (e.op == "|" && Integer.bitCount(k) == 1) { put(I(Op.SBI, n = Integer.numberOfTrailingZeros(k), mem = m, pos = pos)); return null }; if (e.op == "&" && Integer.bitCount(k) == 7) { put(I(Op.CBI, n = Integer.numberOfTrailingZeros(k.inv()), mem = m, pos = pos)); return null } }
        val x = combined(e, { w -> if (m.vol && w < n) low(load(m, n), w) else load(m, w) }, null); store(m, x, n); return if (need) x else null
    }
    /** A place that is still right after [then] has been worked out. */
    private fun keep(m: Mem, then: E): Mem = if (m.base != null && regs.containsValue(m.base) && Walk.changes(then)) { val t = v(2); set(t, m.base); Mem(t, null, null, m.off, m.flash, m.vol) } else m
    private fun combined(e: Assign, old: (Int) -> Opd, into: V?): Opd {
        val ty = e.a.type; val mid = e.mid; val n = ty.size; if (ty.ptr) return bin(if (e.op == "+") Op.ADD else Op.SUB, old(2), value(e.b, 2), 2, into)
        if (mid.float) { val o = if (ty.float) old(4) else asFloat(old(n), ty); val y = value(e.b); val z = helper(when (e.op) { "+" -> "__addsf"; "-" -> "__subsf"; "*" -> "__mulsf"; else -> "__divsf" }, listOf(o, y), 4)!!; return if (ty.float) z else low(helper(if (ty.signed || n < 4) "__fix" else "__fixu", listOf(z), 4)!!, n) }
        if (mid.big) { val p = Place(Any(), ty.plain, e.pos); val s = Mem(slot = alloc(n)); store(s, old(n), n); places[p.key] = s; val t = Mem(slot = alloc(8)); big(Bin(e.op, Cast(p, mid), e.b, mid, e.pos), t); return load(t, n) }
        val hold = Stand(ty.plain, e.pos); val a = if (mid == ty.plain) hold.e else Cast(hold.e, mid); return arith(e.op, mid, a, e.b, { w -> if (w <= n) old(w) else v(w).also { d -> put(I(if (ty.signed) Op.SEXT else Op.ZEXT, d, reg(old(n), n), pos = pos)) } }, n, into, mid.size)
    }
    private class Stand(ty: Type, pos: Int) { val e = Place(this, ty, pos) }
    private fun asFloat(x: Opd, from: Type): Opd { val n = from.size; val y = if (n < 4) v(4).also { put(I(if (from.signed) Op.SEXT else Op.ZEXT, it, reg(x, n), pos = pos)) } else x; return helper(if (from.signed || n < 4) "__float" else "__floatu", listOf(y), 4)!! }
    private fun step(e: Step, need: Boolean): Opd? {
        val a = e.a; val n = a.type.size; val by = mask(e.by.toLong(), if (n > 4) 4 else n); fun next(x: Opd, into: V?): V = if (a.type.float) helper("__addsf", listOf(x, C(e.by.toFloat().toRawBits().toLong() and 0xFFFFFFFFL)), 4)!! else bin(Op.ADD, x, by, n, into)
        val r0 = (a as? VarE)?.v?.let { regs[it] }; if (r0 != null) { val old = if (need && e.post) v(n).also { set(it, r0) } else null; set(r0, next(r0, r0)); return old ?: r0 }
        if (a is MemberE && a.f.bits > 0) { val x = value(a); val y = next(x, null); setBits(a, y); return if (e.post) x else y }; val m = place(a); val x = load(m, n); val y = next(x, null); store(m, y, n); return if (e.post) x else y
    }

    // ---- Calls ----
    private fun call(e: Call, into: Mem?): Opd? {
        val f = e.fn; if (f != null) builtin(f, e)?.let { return it.takeIf { x -> x !== nothing } }; val args = ArrayList<Opd>(); val ty = e.type; if (f != null) { if (f.trivial) return C(0); front.use(f); if (!(e.virtual)) asked += f }
        var back: Mem? = null; if (ty.big) { back = into ?: Mem(slot = alloc(ty.size)); args += lea(back) }
        val fp = e.via?.let { reg(value(it), 2).let { x -> if (Walk.calls(e.args)) v(2).also { y -> set(y, x) } else x } }; e.self?.let { args += value(it) }; val pt = f?.type?.params
        for ((i, a) in e.args.withIndex()) { val x = if (a.type.big) lea(if (a.type.isCls || a is Num || a is Bin || a is Un || a is Call) place(a) else Mem(slot = alloc(8)).also { m -> copy(m, place(a), 8) }) else value(a, pt?.getOrNull(i)?.let { if (it.big || it.ref) 2 else it.size } ?: a.type.size); args += if (x is V && regs.containsValue(x) && e.args.drop(i + 1).any { Walk.changes(it) }) v(x.size).also { set(it, x) } else x }
        val sizes = (if (ty.big) listOf(2) else emptyList()) + (if (e.self != null) listOf(2) else emptyList()) + e.args.mapIndexed { i, a -> if (a.type.big) 2 else pt?.getOrNull(i)?.let { if (it.big || it.ref) 2 else it.size } ?: a.type.size }
        val target: V? = if (f == null) fp else if (e.virtual) { val vt = load(Mem(base = args[if (ty.big) 1 else 0].let { reg(it, 2) }), 2); load(Mem(base = vt, off = f.slot * 2, flash = true), 2) } else null
        // As many as fit go in registers; the rest, and everything for a function with "...", on the stack.
        var room = 26; val inRegs = ArrayList<Opd>(); val onStack = ArrayList<Pair<Opd, Int>>(); val va = (f?.type ?: e.via!!.type.let { it.of?.takeIf { x -> x.fn } ?: it }).va; args.forEachIndexed { i, x -> val need = (sizes[i] + 1) and 1.inv(); if (!va && onStack.isEmpty() && room - need >= 18) { room -= need; inRegs += sized(x, sizes[i]) } else onStack += x to sizes[i] }
        for ((x, s) in onStack.asReversed()) put(I(Op.PUSH, a = sized(x, s), n = s, pos = pos)); r.calls = true
        val d = if (ty.void || ty.big) null else v(ty.size); put(I(Op.CALL, d, a = target, args = inRegs, text = if (target == null) f!!.label else "", n = argSizes(sizes, inRegs.size), pos = pos)); val total = onStack.sumOf { it.second }; if (total > 0) put(I(Op.POP, n = total, pos = pos)); if (into == null && ty.isCls) remember(back!!, ty); return d
    }
    private fun argSizes(s: List<Int>, n: Int): Int { var x = 0; for (i in 0 until n) x = x or (s[i] shl (4 * i)); return x }
    private fun sized(x: Opd, n: Int): Opd = if (x is V && x.size > n) low(x, n) else x
    private val nothing = C(0)
    private fun builtin(f: Fn, e: Call): Opd? {
        if (!f.name.startsWith("__")) return null
        return when (f.name) {
            "__lpm1", "__lpm2", "__lpm4", "__lpmf" -> { val m = pointer(e.args[0]); load(Mem(m.base, m.slot, m.sym, m.off, true), e.type.size) }
            "__sei" -> { put(I(Op.ASM, text = "sei", pos = pos)); nothing }; "__cli" -> { put(I(Op.ASM, text = "cli", pos = pos)); nothing }; "__nop" -> { put(I(Op.ASM, text = "nop", pos = pos)); nothing }; "__sleep" -> { put(I(Op.ASM, text = "sleep", pos = pos)); nothing }; "__wdr" -> { put(I(Op.ASM, text = "wdr", pos = pos)); nothing }
            "__varargs" -> v(2).also { put(I(Op.LEA, it, mem = Mem(slot = Slot(r.fn!!.let { g -> (if (g.thisVar != null) 2 else 0) + (if (g.retVar != null) 2 else 0) + g.type.params.sumOf { p -> if (p.big) 2 else p.size } }, 0, true)), pos = pos)) }
            else -> null
        }
    }
    private fun make(e: NewE): Opd {
        val c = e.c; if (c.arr) { val el = c.of!!; val n = reg(value(e.count!!), 2).let { x -> v(2).also { set(it, x) } }; val head = front.destroy(Place(Any(), el, e.pos), el).isNotEmpty(); val bytes = arith("*", Type.UINT, Place(Any(), Type.UINT, e.pos), front.num(el.size.toLong(), Type.UINT, e.pos), { n }, 2, null, 2); val p = helper("malloc", listOf(if (head) bin(Op.ADD, bytes, C(2), 2) else bytes), 2)!!; val d = v(2); set(d, p); val out = blk(); val ok = blk(); put(I(Op.BRANCH, a = d, b = C(0), cc = CC.EQ, to = out, n = 2, pos = pos)); put(I(Op.JUMP, to = ok, pos = pos)); at(ok); if (head) { store(Mem(base = d), n, 2); put(I(Op.ADD, d, d, C(2), pos = pos)) }
            val i = v(2); set(i, d); val q = Place(Any(), el, e.pos); places[q.key] = Mem(base = i); val steps = e.make(q); if (steps.isNotEmpty()) { val body = blk(); val top = blk(); go(top); depth++; put(I(Op.BRANCH, a = n, b = C(0), cc = CC.EQ, to = out, n = 2, pos = pos)); put(I(Op.JUMP, to = body, pos = pos)); at(body); steps.forEach { effect(it) }; put(I(Op.ADD, i, i, C(el.size.toLong()), pos = pos)); put(I(Op.SUB, n, n, C(1), pos = pos)); jump(top); depth-- }; go(out); return d }
        val p = helper("malloc", listOf(C(c.size.toLong())), 2)!!; val d = v(2); set(d, p); val q = Place(Any(), c, e.pos); places[q.key] = Mem(base = d); val steps = e.make(q); if (steps.isNotEmpty()) { val ok = blk(); val out = blk(); put(I(Op.BRANCH, a = d, b = C(0), cc = CC.EQ, to = out, n = 2, pos = pos)); put(I(Op.JUMP, to = ok, pos = pos)); at(ok); steps.forEach { effect(it) }; go(out) }; return d
    }
    private fun delete(e: Delete) {
        val c = e.a.type.of!!; val d = v(2); set(d, value(e.a)); val q = Place(Any(), c, e.pos); places[q.key] = Mem(base = d); val steps = front.destroy(q, c.plain); if (steps.isEmpty()) { helper("free", listOf(d), 0); return }; val out = blk(); val ok = blk(); put(I(Op.BRANCH, a = d, b = C(0), cc = CC.EQ, to = out, n = 2, pos = pos)); put(I(Op.JUMP, to = ok, pos = pos)); at(ok)
        if (e.array) { val n = load(Mem(base = d, off = -2), 2); val i = v(2); set(i, bin(Op.ADD, arith("*", Type.UINT, Place(Any(), Type.UINT, e.pos), front.num(c.size.toLong(), Type.UINT, e.pos), { n }, 2, null, 2), d, 2)); places[q.key] = Mem(base = i); val top = blk(); val body = blk(); val end = blk(); go(top); put(I(Op.BRANCH, a = n, b = C(0), cc = CC.EQ, to = end, n = 2, pos = pos)); put(I(Op.JUMP, to = body, pos = pos)); at(body); put(I(Op.ADD, i, i, C(-c.size.toLong() and 0xFFFF), pos = pos)); steps.forEach { effect(it) }; put(I(Op.SUB, n, n, C(1), pos = pos)); jump(top); at(end); helper("free", listOf(bin(Op.SUB, d, C(2), 2)), 0) }
        else { val k = c.cls!!.dtor!!; if (k.virtual) { val s = steps[0] as Call; effect(Call(k, null, s.self, emptyList(), true, Type.VOID, e.pos)) } else steps.forEach { effect(it) }; helper("free", listOf(d), 0) }; go(out)
    }
    private companion object { val commuting = setOf(Op.ADD, Op.AND, Op.OR, Op.XOR, Op.MUL, Op.MULU8) }
}

/** Looks through a tree without generating anything. */
internal object Walk {
    fun each(e: E, f: (E) -> Unit) { f(e); fun g(x: E?) { if (x != null) each(x, f) }; when (e) { is Un -> g(e.a); is Deref -> g(e.a); is AddrOf -> g(e.a); is Step -> g(e.a); is Bin -> { g(e.a); g(e.b) }; is Assign -> { g(e.a); g(e.b) }; is Cond -> { g(e.c); g(e.a); g(e.b) }; is Cast -> g(e.a); is Call -> { g(e.via); g(e.self); e.args.forEach { g(it) } }; is MemberE -> g(e.a); is Comma -> { g(e.a); g(e.b) }; is Seq -> { e.steps.forEach { g(it) }; g(e.last) }; is ListE -> e.items.forEach { g(it.second) }; is Copy -> { g(e.to); g(e.from) }; is Zero -> g(e.to); is Temp -> e.make(Place(e, e.type, e.pos)).forEach { g(it) }; is NewE -> { g(e.count); e.make(Place(e, if (e.c.arr) e.c.of!! else e.c, e.pos)).forEach { g(it) } }; is Delete -> g(e.a); is Loop -> { g(e.arr); e.each(Place(e, e.arr.type.of!!, e.pos)).forEach { g(it) } }; is Num, is Str, is VarE, is FnE, is Place, is LambdaE -> {} } }
    fun each(s: S, f: (E) -> Unit) { fun g(x: S?) { if (x != null) each(x, f) }; fun h(x: E?) { if (x != null) each(x, f) }; when (s) { is Block -> s.l.forEach { g(it) }; is ExprS -> h(s.e); is DeclS -> s.make.forEach { h(it) }; is StaticS -> s.make.forEach { h(it) }; is If -> { g(s.decl); h(s.c); g(s.a); g(s.b) }; is While -> { h(s.c); g(s.body) }; is DoWhile -> { g(s.body); h(s.c) }; is For -> { g(s.init); h(s.c); h(s.step); g(s.body) }; is Switch -> { h(s.c); g(s.body) }; is Return -> s.e.forEach { h(it) }; is Case, is Break, is Continue, is Goto, is Label, is AsmS -> {} } }
    /** A variable whose address is needed cannot live in a register. */
    fun mark(e: E) { val to = when (e) { is AddrOf -> e.a; is Assign -> e.a.takeIf { it !is VarE }; is Step -> e.a.takeIf { it !is VarE }; else -> null }; if (to != null) { var x: E = to; while (x is MemberE || x is Comma || x is Cond || x is Seq || x is Assign || x is Step) { if (x is Cond) { base(x.b); x = x.a } else x = when (x) { is MemberE -> x.a; is Comma -> x.b; is Seq -> x.last; is Assign -> x.a; is Step -> x.a; else -> x } }; base(x) } }
    private fun base(e: E) { var x = e; while (x is MemberE) x = x.a; if (x is VarE) x.v.taken = true }
    fun changes(e: E): Boolean { var y = false; each(e) { if (it is Assign || it is Step || it is Call) y = true }; return y }
    fun calls(l: List<E>): Boolean = l.any { changes(it) }
    fun objects(front: Front, e: E): Boolean { var y = false; each(e) { if ((it is Temp || it is Call) && it.type.isCls && it.type.cls!!.dtor?.trivial == false) y = true }; return y }
}
