package bench.firmware

/** Shared by the parts that read a program: the words, the names in scope, and how one type becomes another. */
internal abstract class Meaning(val chip: Chip, val files: Files, val problems: MutableList<Problem>) {
    var t: List<Tok> = emptyList(); var p = 0; var end = Tok(K.END, "the end of the file", 0)
    var scope = Scope(null); val root = scope; var fn: Fn? = null
    val globals = ArrayList<Var>(); val functions = ArrayList<Fn>(); val startup = ArrayList<Pair<Var?, E>>(); var serial = 0; val instantiated = ArrayList<Fn>()

    // ---- Words ----
    val tok: Tok get() = t.getOrNull(p) ?: end
    fun ahead(n: Int): Tok = t.getOrNull(p + n) ?: end
    fun next(): Tok = tok.also { p++ }
    fun isOp(s: String, at: Int = 0) = ahead(at).let { it.k == K.OP && it.s == s }
    fun isId(s: String, at: Int = 0) = ahead(at).let { it.k == K.ID && it.s == s }
    fun op(s: String): Boolean = isOp(s).also { if (it) p++ }
    fun word(s: String): Boolean = isId(s).also { if (it) p++ }
    fun need(s: String, after: String = "") {
        if (op(s)) return; if (s == ">" && isOp(">>")) { t = t.toMutableList().also { it[p] = Tok(K.OP, ">", tok.pos) }; return }   // a<b<c>>
        val prev = t.getOrNull(p - 1) ?: tok; throw Stop(prev.pos, "$s is missing after “${prev.said}”$after" + if (tok.k != K.END && s == ";") ", before “${tok.said}”" else "")
    }
    fun name(what: String): Tok = tok.let { if (it.k != K.ID || it.s in reserved) throw Stop(it.pos, "$what needs a name here, but there is “${it.said}”"); next() }
    /** The words from here to the bracket that closes; p is left after it. */
    fun bracketed(): List<Tok> { val o = next(); val close = when (o.s) { "(" -> ")"; "{" -> "}"; else -> "]" }; val s = p; var d = 1; while (true) { val x = next(); if (x.k == K.END) throw Stop(o.pos, "The ${o.s} here is never closed: $close is missing"); if (x.k == K.OP) { if (x.s == o.s) d++ else if (x.s == close && --d == 0) break } }; return t.subList(s, p - 1) }
    inline fun <T> reading(words: List<Tok>, sc: Scope, f: Fn?, from: Int = 0, block: () -> T): T {
        val a = t; val b = p; val c = scope; val d = fn; val e = end; t = words; p = from; scope = sc; fn = f; end = Tok(K.END, "the end", words.lastOrNull()?.pos ?: e.pos); try { return block() } finally { t = a; p = b; scope = c; fn = d; end = e }
    }
    inline fun <T> inside(s: Scope, block: () -> T): T { val a = scope; scope = s; try { return block() } finally { scope = a } }
    /** Names whose own line was wrong: that they are missing afterwards is no news. */
    val lost = HashSet<String>()
    fun problem(pos: Int, text: String, warning: Boolean = false) { if (text.isEmpty()) return; val x = Problem(files.names.getOrElse(fileOf(pos)) { "?" }, lineOf(pos), text, warning); if (x !in problems) problems += x }
    fun quietly(pos: Int): Boolean = files.names.getOrElse(fileOf(pos)) { "" }.startsWith("<")

    // ---- Names ----
    fun find(n: String): Any? { var s: Scope? = scope; while (s != null) { s.cls?.find(n)?.let { return it }; s.cls?.let { c -> member(c, n)?.let { return it } }; (s.names[n] ?: s.tags[n])?.let { return it }; for (u in s.using) (u.scope.names[n] ?: u.scope.tags[n])?.let { return it }; s = s.up }; return null }
    /** A field or a method, as a name that needs an object. */
    class OfObject(val cls: Cls, val name: String)
    fun member(c: Cls, n: String): Any? = if (c.field(n) != null || c.method(n) != null) OfObject(c, n) else null
    fun visible(): List<String> { val out = arrayListOf("true", "false", "while", "return", "for", "if", "else", "switch", "break"); var s: Scope? = scope; while (s != null) { out += s.names.keys; s.cls?.let { var c: Cls? = it; while (c != null) { out += c.methods.keys; out += c.fields.map { f -> f.name }; c = c.base } }; s = s.up }; return out }
    val self: Cls? get() { var s: Scope? = scope; while (s != null) { if (s.cls != null) return s.cls; s = s.up }; return fn?.cls }
    fun allowed(c: Cls, a: Access): Boolean { if (a == Access.PUBLIC) return true; var s: Scope? = scope; while (s != null) { s.cls?.let { if (it === c || (a == Access.PROTECTED && it.isA(c)) || it.name in c.friends) return true }; s = s.up }; fn?.let { f -> f.cls?.let { if (it === c || (a == Access.PROTECTED && it.isA(c)) || it.name in c.friends) return true }; if (f.name in c.friends) return true }; return false }

    // ---- Numbers ----
    fun fits(v: Long, t: Type): Boolean = v == wrap(v, t)
    fun wrap(v: Long, t: Type): Long = when (t.k) { TK.BOOL -> if (v != 0L) 1 else 0; TK.CHAR, TK.SCHAR -> v.toByte().toLong(); TK.UCHAR -> v and 255; TK.SHORT, TK.INT -> v.toShort().toLong(); TK.USHORT, TK.UINT, TK.PTR, TK.NULL -> v and 0xFFFF; TK.LONG -> v.toInt().toLong(); TK.ULONG -> v and 0xFFFFFFFFL; TK.ENUM -> wrap(v, t.en!!.base); else -> v }
    fun num(v: Long, t: Type, pos: Int) = Num(t, wrap(v, t), pos, v.toDouble())
    fun real(v: Double, t: Type, pos: Int) = Num(t, 0, pos, v.toFloat().toDouble())
    fun promote(t: Type): Type = when (t.k) { TK.BOOL, TK.CHAR, TK.SCHAR, TK.UCHAR, TK.SHORT -> Type.INT; TK.USHORT -> Type.UINT; TK.ENUM -> promote(t.en!!.base); TK.NULL -> Type.UINT; else -> t.plain }
    fun common(a: Type, b: Type): Type { if (a.float || b.float) return if (a.k == TK.DOUBLE || b.k == TK.DOUBLE) Type.DOUBLE else Type.FLOAT; val x = promote(a); val y = promote(b); return if (x.k >= y.k) x else y }
    /** Lets go of arrays, functions and constants: what an expression is worth. */
    fun value(e: E): E = when {
        e.type.arr -> if (e is Str) AddrOf(e, Type.ptr(e.type.of!!)) else AddrOf(e, Type.ptr(e.type.of!!))
        e.type.fn -> if (e is FnE) { if (e.self != null) throw Stop(e.pos, "${e.fns[0].name} is a function of an object: write brackets after it to call it"); if (e.fns.size > 1) throw Stop(e.pos, "There are several functions called ${e.fns[0].name}; which one is meant is not clear here"); use(e.fns[0]); e } else AddrOf(e, Type.ptr(e.type))
        e is VarE && e.v.value != null && !e.type.vol -> e.v.value!!.let { v -> if (v is Num) Num(e.type.plain, v.v, e.pos, v.f) else e }
        else -> e
    }
    fun use(f: Fn) { if (!f.used) { f.used = true; if (!f.checked) instantiated += f } }

    /** A number, pointer or truth value turned into another, without questions. */
    fun cast(e0: E, to0: Type): E {
        val e = value(e0); val to = to0.plain; val from = e.type.plain; if (from == to) return e; if (to.void) return Cast(e, to)
        if (e is Num) { return if (from.float) { if (to.float) real(e.f, to, e.pos) else if (to.k == TK.BOOL) num(if (e.f != 0.0) 1 else 0, to, e.pos) else num(e.f.toLong(), to, e.pos) } else if (to.float) real(if (from.k == TK.ULLONG) e.v.toULong().toDouble() else e.v.toDouble(), to, e.pos) else num(e.v, to, e.pos) }
        return Cast(e, to)
    }
    fun type(e: E): Type = if (e.type.ref) e.type.of!! else e.type
    fun say(t: Type): String = when { t.isCls -> "a ${t.cls!!.name}"; t.k == TK.CHAR -> "a char"; t.k == TK.NULL -> "nullptr"; t.ptr && t.of!!.k == TK.CHAR -> "a text (${t})"; t.ptr -> "a pointer ($t)"; t.arr -> "an array ($t)"; t.void -> "nothing (void)"; t.fn -> "a function"; t.k == TK.INT -> "an int"; t.k == TK.UINT || t.k == TK.UCHAR || t.k == TK.ULONG || t.k == TK.USHORT || t.k == TK.ULLONG -> "an $t"; else -> "a $t" }

    /** How well [e] fits [to]: 0 exactly, 1 a promotion, 2 a conversion, 3 through a function of a class, 9 anything; null not at all. */
    fun rank(e: E, to: Type, deep: Boolean = true): Int? {
        val from = e.type
        if (to.ref) { val o = to.of!!; if (e is ListE) return if (o.const) rank(e, o.plain, deep) else null; if (from.isCls && o.isCls && from.cls!!.isA(o.cls!!)) { if (from.isConst && !o.isConst) return null; if (!e.lv && !o.isConst) return null; return if (from.cls === o.cls) (if (o.isConst && !from.isConst) 0 else 0) else 2 }
            if (from.plain.same(o.plain) && !(from.isConst && !o.isConst)) { if (e.lv || o.isConst) return 0; return null }; if (o.arr && from.arr && o.of!!.plain.same(from.of!!.plain)) return 0
            return if (o.isConst) rank(e, o.plain, deep) else null }
        if (e is ListE) return if (to.isCls || to.arr) 3 else if (e.items.size == 1) rank(e.items[0].second, to, deep) else null
        if (e is FnE) { val f = if (to.ptr) to.of!! else return if (to.k == TK.BOOL) 2 else null; return if (e.fns.any { it.type.same(f) }) 0 else null }
        val f = if (from.arr) Type.ptr(from.of!!) else from.plain
        if (to.isCls) { if (f.isCls && f.cls!!.isA(to.cls!!)) return if (f.cls === to.cls) 0 else 2; if (!deep) return null; if (to.cls!!.ctors.any { !it.explicit && it.minArgs <= 1 && it.type.params.isNotEmpty() && !it.copies && rank(e, it.type.params[0], false) != null }) return 3; if (f.isCls && conversion(f.cls!!, to) != null) return 3; return null }
        if (f.isCls) return if (deep && conversion(f.cls!!, to) != null) 3 else null
        if (f.same(to)) return 0
        if (to.num && f.num) { if (to.k == TK.ENUM) return null; if (f.k == TK.ENUM && f.en!!.strict) return null; if (f.int && to.int && promote(f).k == to.k && f.k != to.k) return 1; if (f.k == TK.FLOAT && to.k == TK.DOUBLE) return 1; return 2 }
        if (to.k == TK.BOOL && f.ptr) return 2
        if (to.ptr) { if (f.k == TK.NULL || (e is Num && e.type.int && e.v == 0L && e.type.k != TK.BOOL && e.type.k != TK.CHAR)) return 2; if (!f.ptr) return null; val a = f.of!!; val b = to.of!!; if (a.isConst && !b.isConst || a.isVol && !b.isVol) return null; if (b.void) return if (a.fn) null else 2; if (a.plain.same(b.plain)) return 0; if (a.isCls && b.isCls && a.cls!!.isA(b.cls!!)) return 2; if (a.arr && b.arr && a.of!!.plain.same(b.of!!.plain) && a.n == b.n) return 0; if (a.ptr && b.ptr && a.of!!.plain.same(b.of!!.plain)) return 0; return null }
        return null
    }
    fun conversion(c: Cls, to: Type): Fn? { var best: Fn? = null; var r = 9; var k: Cls? = c; while (k != null) { for ((n, l) in k.methods) if (n.startsWith("operator ")) for (f in l) { val a = f.ret.let { if (it.ref) it.of!! else it }; val q = when { a.plain.same(to.plain) || (to.ptr && a.ptr && a.of!!.plain.same(to.of!!.plain) && (to.of.isConst || !a.of.isConst)) -> 0; a.num && to.num && !(f.explicit) -> 1; to.k == TK.BOOL && a.ptr -> 2; else -> 9 }; if (q < r) { r = q; best = f } }; k = k.base }; return best }

    /** [e] as a value of type [to], as far as the language does that by itself. */
    fun convert(e0: E, to: Type, what: String = "This place needs", explicit: Boolean = false): E {
        if (to.ref) return bind(e0, to, what); var e = e0
        if (e is ListE) { if (to.isCls || to.arr) return temp(to, e); if (e.items.size == 1) e = e.items[0].second else if (e.items.isEmpty()) return cast(num(0, Type.INT, e.pos), to) else throw Stop(e.pos, "$what ${say(to)}, not a list in { }") }
        if (to.k == TK.AUTO) return value(e)
        if (e is FnE && to.ptr && to.of!!.fn) { val f = e.fns.firstOrNull { it.type.same(to.of) } ?: throw Stop(e.pos, "$what a function of the kind ${to.of}, but ${e.fns[0].name} is ${e.fns[0].type}"); use(f); if (f.cls != null && !f.static) throw Stop(e.pos, "${f.name} belongs to an object, so it cannot be used here"); return FnE(listOf(f), null, e.pos) }
        if (to.isCls) { if (e.type.isCls && e.type.cls === to.cls) return e; return temp(to, e) }
        if (e.type.isCls) { val f = conversion(e.type.cls!!, to) ?: throw Stop(e.pos, "$what ${say(to)}, but this is ${say(e.type)}"); return cast(method(f, e, emptyList(), e.pos), to) }
        val r = rank(e, to); if (r == null && !(explicit && e.type.scalar)) throw Stop(e.pos, mismatch(e, to, what))
        if (to.ptr && e.type.ptr && to.of!!.isCls && e.type.of!!.isCls && e.type.of.cls !== to.of.cls) return up(e, to)
        e = value(e); if (e is Num && !explicit && e.type.int && to.int && to.k != TK.BOOL && !fits(e.v, to) && !(e.v in 0..255 && to.size == 1) && !(e.v < 0 && !to.signed) && !quietly(e.pos)) problem(e.pos, "${e.v} does not fit ${say(to)}; it becomes ${wrap(e.v, to)}", true)
        return cast(e, to)
    }
    private fun mismatch(e: E, to: Type, what: String): String {
        val f = value(e).type; if (f.ptr && to.ptr && f.of!!.isConst && !to.of!!.isConst && f.of.plain.same(to.of.plain)) return "$what $to, but this is $f: it may not be changed through that pointer. Add const to the other side"
        if (e is FnE) return "$what ${say(to)}. ${e.fns[0].name} is a function: write ${e.fns[0].name}( ) to call it"
        if (e.type.void) return "$what ${say(to)}, but this gives nothing back (void)"
        if (to.k == TK.CHAR && f.ptr && f.of!!.k == TK.CHAR) return "$what one character, but this is a text. A single character is written '${(e as? Str)?.text?.take(1) ?: "a"}', a text needs char name[] or String"
        return "$what ${say(to)}, but this is ${say(e.type)}"
    }
    private fun up(e: E, to: Type): E { val o = e.type.of!!.cls!!.offTo(to.of!!.cls!!); return if (o == 0) Cast(value(e), to) else AddrOf(base(Deref(value(e), e.type.of), to.of.cls!!), to) }
    fun base(e: E, c: Cls): E = if (e.type.cls === c) e else { val o = e.type.cls!!.offTo(c); MemberE(e, Field("", Type.cls(c), o, Access.PUBLIC), Type.cls(c).q(e.type.const, e.type.vol)) }
    fun bind(e: E, to: Type, what: String = "This place needs"): E {
        val o = to.of!!; val direct = rank(e, to, false)
        if (e.lv && direct != null && !(e.type.num && !e.type.plain.same(o.plain))) return AddrOf(if (o.isCls && e.type.isCls) base(e, o.cls!!) else e, Type.ptr(o))
        if (!o.isConst) { if (e.lv && e.type.isConst && e.type.plain.same(o.plain)) throw Stop(e.pos, "This is a constant, so it cannot be given to something that may change it ($to)"); if (!e.lv && e.type.plain.same(o.plain)) throw Stop(e.pos, "$what a variable (it is a $to), not a value"); throw Stop(e.pos, "$what a variable of the type $o, but this is ${say(e.type)}") }
        if (e.type.isCls && o.isCls && e.type.cls!!.isA(o.cls!!)) return AddrOf(base(e, o.cls), Type.ptr(o))
        val v = convert(e, o.plain, what); return AddrOf(if (v is Temp) v else temp(o.plain, v), Type.ptr(o))
    }
    fun temp(c: Type, from: E?): Temp = Temp(c.plain, { at -> construct(at, c.plain, from, at.pos) }, from?.pos ?: tok.pos)
    fun truth(e: E): E { val v = value(e); if (v.type.isCls) return convert(v, Type.BOOL, "A condition needs"); if (!v.type.scalar) throw Stop(e.pos, "A condition needs a value that is true or false, but this is ${say(e.type)}"); return if (v.type.k == TK.BOOL) v else cast(v, Type.BOOL) }

    // ---- Calls ----
    abstract fun deduce(x: Template, given: List<Any>, args: List<E>, pos: Int): Fn
    /** Templates among [l] replaced by the functions they become for these values. */
    fun expand(l: List<Fn>, args: List<E>, pos: Int): List<Fn> = if (l.none { it.pattern != null }) l else l.mapNotNull { f -> f.pattern?.let { try { deduce(it, emptyList(), args, pos) } catch (e: Stop) { null } } ?: f.takeIf { it.pattern == null } }
    fun choose(l0: List<Fn>, args: List<E>, pos: Int, name: String, constSelf: Boolean = false): Fn {
        val l = expand(l0, args, pos); val all = l.distinctBy { it.label + it.type }; val ok = all.filter { args.size >= it.minArgs && (args.size <= it.type.params.size || it.type.va) && !it.deleted && !(constSelf && it.cls != null && !it.static && !it.const && !it.isCtor && !it.isDtor) }
        val ranks = ok.mapNotNull { f -> args.mapIndexed { i, a -> if (i < f.type.params.size) rank(a, f.type.params[i]) ?: return@mapNotNull null else 9 }.let { f to it } }
        if (ranks.isEmpty()) {
            if (constSelf && all.any { !it.const && it.cls != null }) throw Stop(pos, "$name may change its object, and this object is a constant")
            val given = args.joinToString { it.type.toString() }
            if (all.size == 1) { val f = all[0]; val n = f.type.params.size; if (args.size < f.minArgs || args.size > n) throw Stop(pos, "$name needs ${if (f.minArgs == n) "$n" else "${f.minArgs} to $n"} value${if (n == 1) "" else "s"} (${signature(f)}), but ${args.size} ${if (args.size == 1) "is" else "are"} given")
                args.forEachIndexed { i, a -> if (i < n && rank(a, f.type.params[i]) == null) convert(a, f.type.params[i], "Value ${i + 1} of $name${f.names.getOrNull(i)?.let { " ($it)" } ?: ""} must be") }; throw Stop(pos, "$name(${signature(f)}) cannot be called with ($given)") }
            throw Stop(pos, "$name cannot be called with ($given). It takes " + all.take(6).joinToString(" or ") { "(${signature(it)})" })
        }
        val best = ranks.filter { (_, r) -> ranks.all { (_, q) -> r.indices.all { r[it] <= q[it] } } }.let { b -> if (b.size > 1) b.filter { !it.first.type.va }.ifEmpty { b } else b }.let { b -> if (b.size > 1) b.filter { (f, _) -> !f.const || constSelf }.ifEmpty { b } else b }.let { b -> if (b.size > 1) b.filter { it.first.type.params.size == args.size }.ifEmpty { b } else b }
        if (best.size == 1) return best[0].first; best.filter { it.first.recipe == null }.let { if (it.size == 1) return it[0].first }; val byRef = best.sortedByDescending { b -> args.indices.count { i -> b.first.type.params.getOrNull(i)?.let { x -> x.ref && !x.of!!.isConst || x.ptr && !x.of!!.isConst } == true } }; if (byRef.isNotEmpty()) return byRef[0].first
        val sums = ranks.sortedBy { it.second.sum() }; if (sums.size > 1 && sums[0].second.sum() == sums[1].second.sum()) throw Stop(pos, "It is not clear which $name is meant for (${args.joinToString { it.type.toString() }}): " + sums.takeWhile { it.second.sum() == sums[0].second.sum() }.joinToString(" or ") { "(${signature(it.first)})" } + ". Say so with a cast, for example (int)")
        return sums[0].first
    }
    fun signature(f: Fn) = f.type.params.mapIndexed { i, x -> "$x" + (f.names.getOrNull(i)?.let { " $it" } ?: "") }.joinToString() + if (f.type.va) ", ..." else ""
    /** The call itself: values turned into what the function wants, defaults filled in. */
    fun invoke(f: Fn, self: E?, args: List<E>, pos: Int, virtual: Boolean = true): E {
        if (f.deleted) throw Stop(pos, "${f.name} may not be used here (it is marked = delete)"); if (!f.trivial) use(f); val out = ArrayList<E>(); val pt = f.type.params
        args.forEachIndexed { i, a -> out += if (i < pt.size) argument(a, pt[i], "Value ${i + 1} of ${f.name} must be") else { val v = value(a); if (v.type.isCls) throw Stop(a.pos, "${say(v.type).replaceFirstChar { it.uppercase() }} cannot be printed this way" + if (v.type.cls!!.method("c_str") != null) ": add .c_str()" else ""); if (v.type.float) cast(v, Type.DOUBLE) else if (v.type.int) cast(v, promote(v.type)) else v } }
        for (i in args.size until pt.size) out += reading(f.defaults[i]!!, f.scope ?: root, null) { argument(assignment(), pt[i], "") }
        val r = f.ret; val c = Call(f, null, self, out, virtual && f.virtual, if (r.ref) Type.ptr(r.of!!) else r, pos); return if (r.ref) Deref(c, r.of!!) else c
    }
    fun argument(a: E, to: Type, what: String): E = convert(a, to, what).let { v -> if (to.isCls && v !is Temp && !(v is Call)) temp(to, v) else v }
    fun method(f: Fn, obj: E, args: List<E>, pos: Int, virtual: Boolean = true): E { if (!allowed(f.cls!!, f.access)) throw Stop(pos, "${f.name} is ${f.access.name.lowercase()} in ${f.cls!!.name}, so it cannot be used from here"); if (f.static) return invoke(f, null, args, pos); val o = base(obj, f.cls!!); return invoke(f, AddrOf(o, Type.ptr(o.type)), args, pos, virtual) }

    // ---- Making things ----
    /** The steps that make a [ty] at the place [at] out of [from] (nothing, one value, or a list in brackets). */
    fun construct(at: E, ty: Type, from: E?, pos: Int, args: List<E>? = null, part: Boolean = false): List<E> {
        if (ty.ref) { if (from == null) throw Stop(pos, "A reference needs something to refer to: write = and a variable"); return listOf(Assign("", at, bind(from, ty), at.type, pos)) }
        if (ty.isCls) {
            val c = ty.cls!!; if (!c.done) throw Stop(pos, "${c.name} is announced but not described yet"); if (!part) c.abstract?.let { throw Stop(pos, "There can be no object of ${c.name}: ${it.cls!!.name}::${it.name} is not filled in") }
            var a = args; var f = from; val real = c.ctors.filter { !it.made || it.synth != null }
            if (a == null && f is ListE) { val l = f.items; if (real.any { !it.made } || (l.isEmpty() && real.isNotEmpty())) { a = l.map { it.second }; f = null; if (a.size == 1 && a[0].type.isCls && a[0].type.cls === c) { f = a[0]; a = null } } else return aggregate(at, ty, f, pos) }
            if (a != null && a.size == 1 && a[0].type.isCls && a[0].type.cls!!.isA(c) && c.flat) { f = a[0]; a = null }
            if (f != null && f.type.isCls && f.type.cls === c) { if (f is Temp) return f.make(at); if (f is Call || (f is Cond && !f.lv)) return listOf(Copy(at, f)); if (c.flat) return listOf(Copy(at, f)); a = listOf(f) }
            if (f != null && a == null) { if (f.type.isCls) { conversion(f.type.cls!!, ty)?.let { return construct(at, ty, method(it, f, emptyList(), pos), pos) }; if (f.type.cls!!.isA(c) && c.flat) return listOf(Copy(at, base(f, c))) }; a = listOf(f) }
            if (c.ctors.isEmpty()) { if (a.isNullOrEmpty()) return emptyList(); throw Stop(pos, "${c.name} has no constructor that takes ${a.joinToString { say(it.type) }}") }
            val k = choose(c.ctors, a ?: emptyList(), pos, c.name); if (!allowed(c, k.access)) throw Stop(pos, "This constructor of ${c.name} is ${k.access.name.lowercase()}"); if (k.trivial) return emptyList()
            return listOf(invoke(k, AddrOf(at, Type.ptr(Type.cls(c))), a ?: emptyList(), pos, false))
        }
        if (ty.arr) {
            val el = ty.of!!; if (from == null || (from is ListE && from.items.isEmpty())) { val z = if (from != null) listOf(Zero(at)) else emptyList(); val s = construct(Place(at, el, pos), el, null, pos); return if (s.isEmpty()) z else z + Loop({ x -> construct(x, el, null, pos) }, at) }
            if (from is Str || (from is ListE && from.items.size == 1 && from.items[0].second is Str && el.size == 1)) { val s = from as? Str ?: (from as ListE).items[0].second as Str; if (el.size != 1) throw Stop(pos, "A text fits a char array only"); if (s.text.length > ty.n) throw Stop(pos, "This text has ${s.text.length} characters and needs ${s.text.length + 1} places (one for the end), but there are ${ty.n}"); return listOf(Zero(at), Copy(at, s)) }
            if (from is ListE) return aggregate(at, ty, from, pos); throw Stop(pos, "An array is filled with a list: = { …, … }")
        }
        if (args != null) { if (args.size > 1) throw Stop(pos, "One value is needed here, not ${args.size}"); return if (args.isEmpty()) listOf(init(at, cast(num(0, Type.INT, pos), ty), pos)) else construct(at, ty, args[0], pos) }
        if (from == null) return emptyList(); return listOf(init(at, convert(from, ty.plain, "This ${if (ty.ptr) "pointer" else ty.plain.toString()} needs"), pos))
    }
    private fun init(at: E, v: E, pos: Int): E = Assign("", at, v, at.type.plain, pos)

    private fun aggregate(at: E, ty: Type, from: ListE, pos: Int): List<E> {
        val steps = ArrayList<E>(); steps += Zero(at); val q = Flat(from); fill(at, ty, q, steps, true); if (!q.done()) throw Stop(q.pos(), "There are more values here than ${if (ty.arr) "the ${ty.n} places of the array" else "${ty.cls!!.name} has fields"}"); return steps
    }
    class Flat(val l: ListE) { var i = 0; fun done() = i >= l.items.size
        fun peek() = l.items[i].second
        fun pos() = l.items.getOrNull(i)?.second?.pos ?: l.pos }
    private fun fill(at: E, ty: Type, q: Flat, out: MutableList<E>, own: Boolean) {
        if (ty.arr) { val el = ty.of!!; var i = 0; while (i < ty.n && !q.done()) { item(index(at, el, i), el, q, out); i++ }; if (el.isCls) while (i < ty.n) { out += construct(index(at, el, i), el, null, q.pos()); i++ } }
        else { val c = ty.cls!!; var i = 0; while (i < c.fields.size && !(q.done())) { q.l.items[q.i].first?.takeIf { own }?.let { n -> i = c.fields.indexOfFirst { it.name == n }; if (i < 0) throw Stop(q.pos(), "${c.name} has no field $n") }; val f = c.fields[i++]; item(MemberE(at, f, f.type), f.type, q, out); if (c.union) break }
            if (own && !c.union) while (i < c.fields.size) { val f = c.fields[i++]; val s = f.init?.let { x -> reading(x, c.opened ?: root, null) { initial() } }; out += construct(MemberE(at, f, f.type), f.type, s, q.pos()) } }
    }
    private fun item(at: E, ty: Type, q: Flat, out: MutableList<E>) {
        val e = q.peek(); val whole = e is ListE || e is Str && ty.arr && ty.of!!.size == 1 || !(ty.arr || ty.isCls) || (ty.isCls && (e.type.isCls && e.type.cls === ty.cls || ty.cls!!.ctors.any { !it.made }))
        if (whole) { q.i++; out += construct(at, ty, e, e.pos) } else fill(at, ty, q, out, false)
    }
    fun index(at: E, el: Type, i: Int): E = Deref(Bin("+", AddrOf(at, Type.ptr(el)), num((i * el.size).toLong(), Type.UINT, at.pos), Type.ptr(el), at.pos), el)
    /** The steps that take the thing at [at] away again. */
    fun destroy(at: E, ty: Type): List<E> { if (ty.arr) { return if (destroy(Place(at, ty.of!!, at.pos), ty.of).isEmpty()) emptyList() else listOf(Loop({ x -> destroy(x, ty.of) }, at, true)) }; val d = ty.cls?.dtor ?: return emptyList(); if (d.trivial) return emptyList(); return listOf(invoke(d, AddrOf(at, Type.ptr(Type.cls(ty.cls))), emptyList(), at.pos, false)) }

    abstract fun assignment(): E
    abstract fun initial(): E

    companion object { val reserved = setOf("if", "else", "for", "while", "do", "switch", "case", "default", "break", "continue", "return", "goto", "struct", "class", "union", "enum", "const", "volatile", "static", "extern", "void", "int", "char", "float", "double", "long", "short", "unsigned", "signed", "bool", "true", "false", "new", "delete", "this", "template", "typename", "namespace", "using", "public", "private", "protected", "virtual", "friend", "operator", "sizeof", "typedef", "inline", "auto", "nullptr", "try", "catch", "throw") }
}
