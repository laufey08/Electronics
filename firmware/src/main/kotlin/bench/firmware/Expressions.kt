package bench.firmware

/** Reads expressions and works out what they mean. */
internal abstract class Expressions(chip: Chip, files: Files, problems: MutableList<Problem>) : Meaning(chip, files, problems) {
    abstract fun typeStarts(at: Int = 0): Boolean
    /** A type without a name, as in a cast. */
    abstract fun typeName(): Type
    abstract fun lambda(): E
    abstract fun templateArgs(): List<Any>
    abstract fun instance(x: Template, args: List<Any>, pos: Int): Any

    fun expression(): E { var a = assignment(); while (isOp(",")) { next(); a = Comma(a, assignment()) }; return a }
    override fun initial(): E = if (isOp("{")) list() else assignment()
    fun list(): ListE { val pos = tok.pos; need("{"); val l = ArrayList<Pair<String?, E>>(); while (!isOp("}")) { val n = if (isOp(".") && ahead(1).k == K.ID) { next(); next().s.also { if (!isOp("{")) need("=") } } else null; l += n to initial(); if (!op(",")) break }; need("}", " in this list (or a comma between two values)"); return ListE(l, pos) }

    override fun assignment(): E {
        if (isId("throw")) throw Stop(tok.pos, "Exceptions (throw) are not supported on a microcontroller")
        val a = conditional(); val o = tok; if (o.k != K.OP || o.s !in assigns) return a
        next(); val b = if (o.s == "=") initial() else assignment(); return assign(a, o.s.dropLast(1), b, o.pos)
    }
    fun assign(a: E, o: String, b: E, pos: Int): E {
        if (a.type.isCls) { operator(a, "$o=", listOf(b), pos)?.let { return it }; if (o.isEmpty()) { val f = convert(b, a.type.plain, "This ${a.type.cls!!.name} needs"); changeable(a, pos); if (f is Temp && a.type.cls.flat) return Seq(listOf(Copy(a, f)), a); return Seq(listOf(Copy(a, f)), a) }; throw Stop(pos, "$o= cannot be used with ${say(a.type)}") }
        changeable(a, pos); if (a.type.arr) throw Stop(pos, "An array cannot be set as a whole with =. Copy it element by element" + if (a.type.of!!.k == TK.CHAR) ", or use strcpy" else "")
        val ty = a.type.plain
        if (o.isEmpty()) return Assign("", a, convert(b, ty, "This ${if (ty.ptr) "pointer" else ty.toString()} needs"), ty, pos)
        val v = value(if (b.type.isCls) convert(b, if (ty.ptr) Type.INT else ty) else b); if (!v.type.scalar) throw Stop(pos, "$o= needs a value, but this is ${say(b.type)}")
        if (ty.ptr) { if (o != "+" && o != "-" || !v.type.int) throw Stop(pos, "Only + and - with a whole number work on a pointer"); return Assign(o, a, scaled(v, ty), ty, pos) }
        val shift = o == "<<" || o == ">>"; if ((shift || o in bitOps || o == "%") && (ty.float || v.type.float)) throw Stop(pos, "$o works on whole numbers only" + if (o == "%") "; use fmod(a, b)" else "")
        if (v is Num && v.type.int && v.v == 0L && (o == "/" || o == "%")) problem(pos, "This divides by zero", true)
        val mid = if (shift) promote(ty) else common(ty, v.type); return Assign(o, a, if (shift) cast(v, Type.UCHAR) else cast(v, mid), mid, pos)
    }
    fun changeable(a: E, pos: Int) { if (!a.lv) throw Stop(pos, "The left side is not something that can be changed"); if (a.type.isConst) throw Stop(pos, "${(a as? VarE)?.v?.name ?: (a as? MemberE)?.f?.name ?: "This"} is a constant (const), so it cannot be changed"); if (a is VarE && a.v.flash) throw Stop(pos, "${a.v.name} is in the flash, so the program cannot change it") }

    fun conditional(): E {
        val c = binary(0); if (!isOp("?")) return c; val pos = next().pos; val a = expression(); need(":", ", in a choice with ?"); val b = if (isOp("{")) list() else assignment(); val k = truth(c)
        if (a.type.void || b.type.void) return Cond(k, a, b, Type.VOID, false)
        if (a.type.isCls || b.type.isCls) { if (a.type.isCls && b.type.isCls && a.type.cls === b.type.cls) { if (a.lv && b.lv) return Cond(k, a, b, a.type, true); return temp(a.type.plain, null).let { Cond(k, asTemp(a), asTemp(b), a.type.plain, false) } }; val to = if (a.type.isCls && rank(b, a.type) != null) a.type.plain else if (b.type.isCls && rank(a, b.type) != null) b.type.plain else throw Stop(pos, "The two sides of : are ${say(a.type)} and ${say(b.type)}; they must be the same kind"); return Cond(k, asTemp(convert(a, to)), asTemp(convert(b, to)), to, false) }
        if (a.lv && b.lv && a.type.same(b.type) && !a.type.arr) return if (k is Num) (if (k.v != 0L) a else b) else Cond(k, a, b, a.type, true)
        val x = value(a); val y = value(b); val ty = when { x.type.num && y.type.num -> if (x.type.plain == y.type.plain) x.type.plain else common(x.type, y.type); x.type.ptr && (y.type.k == TK.NULL || y is Num && y.v == 0L) -> x.type; y.type.ptr && (x.type.k == TK.NULL || x is Num && x.v == 0L) -> y.type; x.type.ptr && y.type.ptr -> if (rank(x, y.type) != null) y.type else if (rank(y, x.type) != null) x.type else throw Stop(pos, "The two sides of : are ${x.type} and ${y.type}; they must be the same kind"); else -> throw Stop(pos, "The two sides of : are ${say(a.type)} and ${say(b.type)}; they must be the same kind") }
        val u = cast(x, ty); val v = cast(y, ty); return if (k is Num) (if (k.v != 0L) u else v) else Cond(k, u, v, ty, false)
    }
    private fun asTemp(e: E) = if (e is Temp || e is Call) e else temp(e.type.plain, e)

    private fun binary(level: Int): E {
        if (level == levels.size) return unary(); var a = binary(level + 1)
        while (tok.k == K.OP && tok.s in levels[level] && !(noGreater && tok.s in ">>")) { val o = next(); val b = binary(level + 1); a = combine(o.s, a, b, o.pos) }
        return a
    }
    var noGreater = false

    fun combine(o: String, a: E, b: E, pos: Int): E {
        if (a.type.isCls || b.type.isCls) { operator(a, o, listOf(b), pos)?.let { return it }; val x = if (a.type.isCls) plainOf(a) else a; val y = if (b.type.isCls) plainOf(b) else b; if (x == null || y == null) throw Stop(pos, "$o does not work between ${say(a.type)} and ${say(b.type)}"); return combine(o, x, y, pos) }
        if (o == "&&" || o == "||") { val x = truth(a); val y = truth(b); if (x is Num) return if ((x.v != 0L) == (o == "&&")) y else x; return Bin(o, x, y, Type.BOOL, pos) }
        val x = value(a); val y = value(b); if (!x.type.scalar || !y.type.scalar) throw Stop(pos, "$o does not work between ${say(a.type)} and ${say(b.type)}")
        if (o in compares) {
            if (x.type.ptr || y.type.ptr || x.type.k == TK.NULL || y.type.k == TK.NULL) { if (x.type.num && !(x is Num && x.v == 0L) || y.type.num && !(y is Num && y.v == 0L)) throw Stop(pos, "This compares ${say(x.type)} with ${say(y.type)}"); fun text(e: E) = e is Str || e.type.arr && e.type.of!!.k == TK.CHAR
                fun said(e: E) = text(e) || e.type.ptr && e.type.of!!.k == TK.CHAR
                if (!quietly(pos) && said(a) && said(b) && (text(a) || text(b)) && (o == "==" || o == "!=")) problem(pos, "This compares where two texts are kept, not what they say. Use strcmp(a, b) == 0, or String", true); return Bin(o, cast(x, Type.UINT), cast(y, Type.UINT), Type.BOOL, pos) }
            val ty = common(x.type, y.type); if (x.type.signed && !x.type.float && !ty.signed && x !is Num && promote(x.type).size == ty.size && !quietly(pos)) problem(pos, "This compares a signed number with an unsigned one: a negative value counts as a very large one", true)
            val u = cast(x, ty); val v = cast(y, ty); if (u is Num && v is Num) return num(if (test(o, u, v, ty)) 1 else 0, Type.BOOL, pos); return Bin(o, u, v, Type.BOOL, pos)
        }
        if (x.type.ptr || y.type.ptr) {
            if (o == "+" && x.type.int) return combine(o, y, x, pos); if (!x.type.ptr) throw Stop(pos, "$o does not work between ${say(x.type)} and ${say(y.type)}")
            if (o == "-" && y.type.ptr) { val s = x.type.of!!.size; val d = Bin("-", Cast(x, Type.INT), Cast(y, Type.INT), Type.INT, pos); return if (s == 1) d else Bin("/", d, num(s.toLong(), Type.INT, pos), Type.INT, pos) }
            if ((o != "+" && o != "-") || !y.type.int) throw Stop(pos, "$o does not work between ${say(x.type)} and ${say(y.type)}" + if (x.type.of!!.k == TK.CHAR && o == "+") ". To join texts, make one of them a String: String(\"…\") + …" else "")
            if (a is Str && o == "+" && y.type.k != TK.INT && !quietly(pos)) problem(pos, "This does not join a text and a value: it moves on in the text. Use String(\"…\") + …", true)
            return Bin(o, x, scaled(y, x.type), x.type, pos)
        }
        val shift = o == "<<" || o == ">>"; if ((shift || o in bitOps || o == "%") && (x.type.float || y.type.float)) throw Stop(pos, "$o works on whole numbers only" + if (o == "%") "; use fmod(a, b)" else "")
        val ty = if (shift) promote(x.type) else common(x.type, y.type); val u = cast(x, ty); val v = if (shift) cast(y, Type.UCHAR) else cast(y, ty)
        if (v is Num && ty.int && v.v == 0L && (o == "/" || o == "%")) { problem(pos, "This divides by zero", true); return Bin(o, u, v, ty, pos) }
        if (u is Num && v is Num) return fold(o, u, v, ty, pos)
        if (shift && y is Num && (y.v < 0 || y.v >= ty.size * 8)) problem(pos, "Shifting ${say(ty)} by ${y.v} places pushes everything out" + if (ty.size == 2) "; make it long first: (long)x or 1L" else "", true)
        // x + 0 and x * 1 are the value itself; library code has many of them.
        if (v is Num && ty.int && ((v.v == 0L && (o == "+" || o == "-" || o == "|" || o == "^" || shift)) || (v.v == 1L && (o == "*" || o == "/")))) return u
        return Bin(o, u, v, ty, pos)
    }
    private fun test(o: String, u: Num, v: Num, ty: Type): Boolean { val c = if (ty.float) u.f.compareTo(v.f) else if (ty.signed) u.v.compareTo(v.v) else u.v.toULong().compareTo(v.v.toULong()); return when (o) { "==" -> c == 0; "!=" -> c != 0; "<" -> c < 0; ">" -> c > 0; "<=" -> c <= 0; else -> c >= 0 } }
    private fun fold(o: String, u: Num, v: Num, ty: Type, pos: Int): E {
        if (ty.float) return real(when (o) { "+" -> u.f + v.f; "-" -> u.f - v.f; "*" -> u.f * v.f; else -> u.f / v.f }, ty, pos)
        val r = when (o) { "+" -> u.v + v.v; "-" -> u.v - v.v; "*" -> u.v * v.v; "/" -> if (ty.signed) u.v / v.v else (u.v.toULong() / v.v.toULong()).toLong(); "%" -> if (ty.signed) u.v % v.v else (u.v.toULong() % v.v.toULong()).toLong(); "&" -> u.v and v.v; "|" -> u.v or v.v; "^" -> u.v xor v.v; "<<" -> if (v.v >= 64) 0 else u.v shl v.v.toInt(); else -> if (ty.signed) u.v shr minOf(v.v, 63).toInt() else if (v.v >= 64) 0 else u.v ushr v.v.toInt() }
        if (o in "+-*" && ty.signed && ty.size < 8 && !fits(r, ty)) problem(pos, "${u.v} $o ${v.v} is $r, which does not fit ${say(ty)} (${if (ty.size == 2) "-32768 to 32767" else "about ±2 billion"}); it becomes ${wrap(r, ty)}. Write ${u.v}${if (ty.size == 2) "L" else "LL"} to calculate with larger numbers", true)
        return num(r, ty, pos)
    }
    fun scaled(i: E, ptr: Type): E { val o = ptr.of!!; if (o.isCls && !o.cls!!.done) throw Stop(i.pos, "${o.cls.name} is not described yet"); val n = cast(i, if (i.type.signed) Type.INT else Type.UINT); return if (o.size == 1) n else if (n is Num) num(n.v * o.size, n.type, i.pos) else Bin("*", n, num(o.size.toLong(), n.type, i.pos), n.type, i.pos) }
    private fun plainOf(e: E): E? { val c = e.type.cls!!; for (t in listOf(Type.INT, Type.DOUBLE, Type.BOOL)) conversion(c, t)?.let { return method(it, e, emptyList(), e.pos) }; return null }

    /** a [o] b where a class says what that means; null if none does. */
    fun operator(a: E, o: String, args: List<E>, pos: Int): E? {
        val n = "operator$o"; val own = a.type.cls?.method(n) ?: emptyList(); val free = if (o == "=" || o == "[]" || o == "()" || o == "->") emptyList() else ((find(n) as? List<*>)?.filterIsInstance<Fn>()?.filter { it.cls == null } ?: emptyList())
        val all = listOf(a) + args; val okOwn = expand(own, args, pos).filter { f -> args.size >= f.minArgs && args.size <= f.type.params.size && args.indices.all { rank(args[it], f.type.params[it]) != null } && (f.const || !a.type.isConst) }; val okFree = expand(free, all, pos).filter { f -> f.type.params.size == all.size && all.indices.all { rank(all[it], f.type.params[it]) != null } }
        if (okFree.isNotEmpty()) { val best = choose(okFree, all, pos, n); val sum = all.indices.sumOf { rank(all[it], best.type.params[it])!! }; if (okOwn.isEmpty() || sum < okOwn.minOf { f -> args.indices.sumOf { rank(args[it], f.type.params[it])!! } }) return invoke(best, null, all, pos) }
        if (okOwn.isNotEmpty()) return method(choose(okOwn, args, pos, n), a, args, pos)
        if (own.isNotEmpty() && (o != "=" || !a.type.cls!!.flat || args[0].type.cls !== a.type.cls)) { if (o == "=" && a.type.cls!!.ctors.any { it.type.params.size == 1 && !it.explicit && rank(args[0], it.type.params[0], false) != null }) { return method(choose(own, listOf(convert(args[0], a.type.plain)), pos, n), a, listOf(convert(args[0], a.type.plain)), pos) }; if (plainOf(a) == null || o == "=") throw Stop(pos, "$o does not work between ${say(a.type)} and ${args.joinToString { say(it.type) }}") }
        return null
    }

    fun unary(): E {
        val o = tok
        if (o.k == K.OP) when (o.s) {
            "-", "+", "~", "!" -> { next(); val a = unary(); if (a.type.isCls) { operator(a, o.s, emptyList(), o.pos)?.let { return it }; if (o.s != "!") return negate(o, plainOf(a) ?: throw Stop(o.pos, "${o.s} does not work on ${say(a.type)}")) }; return negate(o, a) }
            "++", "--" -> { next(); val a = unary(); return step(a, if (o.s == "++") 1 else -1, false, o.pos) }
            "*" -> { next(); val a = unary(); if (a.type.isCls) operator(a, "*", emptyList(), o.pos)?.let { return it }; val v = value(a); if (v is FnE) return v; if (!v.type.ptr) throw Stop(o.pos, "* needs a pointer, but this is ${say(a.type)}"); if (v.type.of!!.void) throw Stop(o.pos, "What a void* points at has no type; cast it first"); return Deref(v, v.type.of) }
            "&" -> { next(); if (isId("this")) throw Stop(o.pos, "this has no address"); val a = unary(); if (a is FnE) { if (a.fns.size == 1) use(a.fns[0]); return a }; if (!a.lv) throw Stop(o.pos, "& needs a variable; this is a value without a place"); if (a is MemberE && a.f.bits > 0) throw Stop(o.pos, "${a.f.name} is part of a byte, so it has no address of its own"); return AddrOf(a, Type.ptr(a.type)) }
            "(" -> if (typeStarts(1)) { val save = p; next(); val ty = typeName(); if (isOp(")")) { next(); if (isOp("{")) { val l = list(); return temp(fixed(ty, l), l) }; if (!(tok.k == K.OP && tok.s in afterCast || tok.k == K.END) || isOp("(") || isOp("-") || isOp("+") || isOp("&") || isOp("*")) return castTo(ty, unary(), o.pos) }; p = save }
            "&&" -> throw Stop(o.pos, "The address of a label (&&) is not supported")
        } else if (o.k == K.ID) when (o.s) {
            "sizeof" -> { next(); if (isOp("(") && typeStarts(1)) { next(); val ty = typeName(); need(")"); return size(ty, o.pos) }; val n = problems.size; val e = unary(); while (problems.size > n) problems.removeAt(n); return size(e.type, o.pos) }
            "new" -> return new()
            "delete" -> { next(); val a = op("["); if (a) need("]"); val e = value(unary()); if (!e.type.ptr) throw Stop(o.pos, "delete needs a pointer"); val c = e.type.of!!; if (c.isCls) destroy(Place(e, c, o.pos), c); use(named("free")); return Delete(e, a) }
            "alignof" -> { next(); bracketed(); return num(1, Type.UINT, o.pos) }
        }
        return postfix(primary())
    }
    private fun size(ty: Type, pos: Int): E { if (ty.void || ty.fn) throw Stop(pos, "$ty has no size"); if (ty.isCls && !ty.cls!!.done) throw Stop(pos, "${ty.cls.name} is not described yet"); return num(ty.size.toLong(), Type.UINT, pos) }
    fun named(n: String): Fn = (root.names[n] as? List<*>)?.firstOrNull() as? Fn ?: throw Stop(tok.pos, "$n is missing: include <Arduino.h>")
    private fun negate(o: Tok, a: E): E {
        if (o.s == "!") { val v = truth(a); return if (v is Num) num(if (v.v == 0L) 1 else 0, Type.BOOL, o.pos) else Un('!', v, Type.BOOL) }
        val v = value(a); if (!v.type.num) throw Stop(o.pos, "${o.s} does not work on ${say(a.type)}"); if (o.s == "~" && v.type.float) throw Stop(o.pos, "~ works on whole numbers only"); val c = cast(v, promote(v.type)); if (o.s == "+") return c
        if (c is Num) return if (c.type.float) real(-c.f, c.type, o.pos) else if (o.s == "-") { val n = if (c.type.k == TK.LONG && c.v == 32768L) Type.LONG else c.type; num(-c.v, n, o.pos) } else num(c.v.inv(), c.type, o.pos); return Un(o.s[0], c, c.type)
    }
    private fun step(a: E, by: Int, post: Boolean, pos: Int): E { if (a.type.isCls) return operator(a, if (by > 0) "++" else "--", if (post) listOf(num(0, Type.INT, pos)) else emptyList(), pos) ?: throw Stop(pos, "${if (by > 0) "++" else "--"} does not work on ${say(a.type)}"); changeable(a, pos); if (!a.type.scalar) throw Stop(pos, "${if (by > 0) "++" else "--"} does not work on ${say(a.type)}"); if (a.type.k == TK.BOOL) return assign(a, "", num(if (by > 0) 1 else 0, Type.BOOL, pos), pos); return Step(a, if (a.type.ptr) by * a.type.of!!.size else by, post) }

    fun castTo(ty: Type, e: E, pos: Int): E {
        if (ty.void) return Cast(e, Type.VOID); if (ty.ref) { if (!e.lv) return bind(e, ty); return Deref(Cast(AddrOf(e, Type.ptr(e.type)), Type.ptr(ty.of!!)), ty.of) }
        if (ty.isCls || e.type.isCls || e is ListE) return convertExplicit(e, ty, pos); if (e is FnE) { val f = ty.of; if (ty.ptr && f!!.fn) { val m = e.fns.firstOrNull { it.type.same(f) } ?: e.fns[0]; use(m); return Cast(FnE(listOf(m), null, pos), ty) }; if (e.fns.size == 1) return Cast(value(e), ty) }
        val v = value(e); if (!v.type.scalar || !ty.scalar) throw Stop(pos, "${say(e.type).replaceFirstChar { it.uppercase() }} cannot be turned into ${say(ty)}"); if (v.type.float && ty.ptr || v.type.ptr && ty.float) throw Stop(pos, "A pointer and a number with a decimal point cannot be turned into each other")
        if (ty.ptr && v.type.ptr && ty.of!!.isCls && v.type.of!!.isCls && ty.of.cls !== v.type.of.cls) { val a = v.type.of.cls!!; val b = ty.of.cls!!; if (a.isA(b)) return convert(v, Type.ptr(b.let { Type.cls(it) }.q(v.type.of.isConst, false)), explicit = true).let { Cast(it, ty) }; if (b.isA(a) && b.offTo(a) != 0) return Cast(Bin("-", v, num(b.offTo(a).toLong(), Type.UINT, pos), v.type, pos), ty) }
        return cast(v, ty)
    }
    private fun convertExplicit(e: E, ty: Type, pos: Int): E { if (ty.isCls) { if (e.type.isCls && e.type.cls === ty.cls && e !is ListE) return e; return Temp(ty.plain, { at -> if (e is ListE) construct(at, ty.plain, e, pos) else construct(at, ty.plain, null, pos, listOf(e)) }, pos) }; return convert(e, ty, "This cast needs", true) }
    fun fixed(ty: Type, e: E?): Type = if (ty.arr && ty.n < 0) Type.arr(ty.of!!, when (e) { is Str -> e.text.length + 1; is ListE -> if (e.items.size == 1 && e.items[0].second is Str && ty.of.size == 1) (e.items[0].second as Str).text.length + 1 else if ((ty.of.arr || ty.of.isCls) && e.items.isNotEmpty() && e.items.none { it.second is ListE || it.second.type.isCls || it.second is Str && ty.of.arr }) (e.items.size + leaves(ty.of) - 1) / leaves(ty.of) else e.items.size; else -> throw Stop(e?.pos ?: tok.pos, "How long is this array? Write a number in [ ] or fill it with = { … }") }) else ty
    private fun leaves(t: Type): Int = if (t.arr) t.n * leaves(t.of!!) else if (t.isCls) maxOf(1, t.cls!!.fields.sumOf { leaves(it.type) }) else 1

    private fun new(): E {
        val pos = next().pos; if (isOp("(") && !typeStarts(1)) { val at = bracketed().let { b -> reading(b, scope, fn) { expression() } }; val ty = newType(); val a = args(); val c = ty; return Cast(Seq(construct(Deref(Cast(value(at), Type.ptr(c)), c), c, null, pos, a), value(at)), Type.ptr(c)) }
        var ty = newType(); var n: E? = null; if (op("[")) { n = cast(expression(), Type.UINT); need("]"); while (op("[")) { val k = constant("The size of an array"); need("]"); ty = Type.arr(ty, k.toInt()) } }; use(named("malloc"))
        val a = if (isOp("(")) args() else if (isOp("{")) list().items.map { it.second } else null; if (n != null) { if (!a.isNullOrEmpty()) throw Stop(pos, "new …[ ] cannot fill the elements: set them afterwards"); val c = ty; return NewE(Type.arr(c, 0), n, { x -> construct(x, c, if (a != null && !c.isCls) num(0, Type.INT, pos) else null, pos) }, pos).let { Cast(it, Type.ptr(c)) } }
        val c = ty; return NewE(c, null, { x -> construct(x, c, null, pos, a) }, pos)
    }
    abstract fun newType(): Type
    fun constant(what: String): Long { val pos = tok.pos; val e = value(conditional()); return (e as? Num)?.takeIf { e.type.int }?.v ?: throw Stop(pos, "$what must be a number that is known beforehand" + if (e is VarE) ": make ${e.v.name} a const" else "") }
    fun args(): List<E> { need("("); val l = ArrayList<E>(); val keep = noGreater; noGreater = false; if (!isOp(")")) do { l += initial() } while (op(",")); noGreater = keep; need(")", " (or a comma between two values)"); return l }

    private fun postfix(e0: E): E {
        var e = e0
        while (true) {
            val o = tok; if (o.k != K.OP) { return e }
            e = when (o.s) {
                "(" -> { val a = args(); call(e, a, o.pos) }
                "[" -> { next(); val keep = noGreater; noGreater = false; val i = if (isOp("{")) list() else expression(); noGreater = keep; need("]"); if (e.type.isCls) operator(e, "[]", listOf(i), o.pos) ?: throw Stop(o.pos, "${say(e.type).replaceFirstChar { it.uppercase() }} has no elements: [ ] does not work on it") else element(e, i, o.pos) }
                "." -> { next(); if (!e.type.isCls) throw Stop(o.pos, if (e.type.ptr && e.type.of!!.isCls) "This is a pointer to a ${e.type.of.cls!!.name}: write -> instead of ." else "${say(e.type).replaceFirstChar { it.uppercase() }} has no parts: . does not work on it"); memberOf(e) }
                "->" -> { next(); var x = e; while (x.type.isCls) x = operator(x, "->", emptyList(), o.pos) ?: throw Stop(o.pos, "This is ${say(x.type)}, not a pointer: write . instead of ->"); x = value(x); if (!x.type.ptr || !x.type.of!!.isCls) throw Stop(o.pos, "-> needs a pointer to an object, but this is ${say(x.type)}"); memberOf(Deref(x, x.type.of)) }
                "++", "--" -> { next(); step(e, if (o.s == "++") 1 else -1, true, o.pos) }
                else -> return e
            }
        }
    }
    private fun element(e: E, i: E, pos: Int): E {
        val a = value(e); val b = value(i); if (a.type.int && b.type.ptr) return element(i, e, pos); if (!a.type.ptr) throw Stop(pos, "[ ] needs an array, but this is ${say(e.type)}"); if (!b.type.int) throw Stop(pos, "The number in [ ] must be whole, but this is ${say(i.type)}")
        val el = a.type.of!!; if (el.void) throw Stop(pos, "What a void* points at has no type; cast it first"); if (e.type.arr && b is Num && e.type.n >= 0 && (b.v < 0 || b.v > e.type.n || (b.v == e.type.n.toLong() && t.getOrNull(p)?.s != ")"))) problem(pos, "This array has ${e.type.n} elements, numbered 0 to ${e.type.n - 1}; there is no element ${b.v}", true)
        return Deref(if (b is Num && b.v == 0L) a else Bin("+", a, scaled(b, a.type), a.type, pos), el)
    }
    private fun memberOf(e: E): E {
        val c = e.type.cls!!; if (!c.done && c !== self) throw Stop(tok.pos, "${c.name} is announced but not described yet"); if (op("~")) { val n = next(); args(); return Seq(destroy(e, e.type.plain).ifEmpty { listOf(num(0, Type.INT, n.pos)) }, Cast(num(0, Type.INT, n.pos), Type.VOID)) }
        var n = if (word("operator")) operatorName() else name("A . or ->"); var k = c; if (isOp("::")) { next(); (find(n.s) as? TypeName)?.type?.cls?.let { k = it }; n = name("::"); return field(base(e, k), k, n, false) }; if (n.s == "template") n = name("template"); return field(e, k, n, true)
    }
    fun field(e: E, c: Cls, n: Tok, virtual: Boolean): E {
        c.field(n.s)?.let { (f, k) -> if (!allowed(k, f.access)) throw Stop(n.pos, "${f.name} is ${f.access.name.lowercase()} in ${k.name}, so it cannot be used from here"); val b = base(e, k); val ty = f.type.let { if (it.ref) it else it.q(e.type.const, e.type.vol) }; return MemberE(b, f, if (ty.ref) Type.ptr(ty.of!!) else ty).let { if (ty.ref) Deref(it, ty.of!!) else it } }
        c.method(n.s)?.let { return fns(it, e, n.pos, virtual) }
        when (val s = c.find(n.s)) { is Var -> return variable(s, n.pos); is EnumC -> return num(s.value, s.type, n.pos) }
        val all = ArrayList<String>(); var k: Cls? = c; while (k != null) { all += k.fields.filter { allowed(k!!, it.access) }.map { it.name }; all += k.methods.filter { (n, l) -> !n.startsWith("operator") && n != k!!.name && l.any { allowed(k!!, it.access) } }.keys; k = k.base }
        throw Stop(n.pos, "${c.name} has nothing called ${n.s}." + (Suggest.near(n.s, all)?.let { " Did you mean $it?" } ?: if (all.isNotEmpty()) " It has: ${all.distinct().filter { !it.startsWith("_") }.take(14).joinToString(", ")}" else ""))
    }
    class TemplateRef(val x: List<Template>, val given: List<Any>, val self: E?)
    val templates = java.util.IdentityHashMap<E, TemplateRef>()
    /** Functions of one name; name<int> picks the templates among them. */
    private fun fns(l: List<Fn>, self: E?, pos: Int, virtual: Boolean = true): E {
        val x = l.mapNotNull { it.pattern }; if (x.isEmpty()) return FnE(l, self, pos, virtual); if (isOp("<") && explicitArgs()) return TemplateE(x, templateArgs(), self, pos)
        return if (l.size == 1) TemplateE(x, emptyList(), self, pos) else FnE(l, self, pos, virtual)
    }
    private fun TemplateE(x: List<Template>, given: List<Any>, self: E?, pos: Int): E = Place(x[0], Type.VOID, pos).also { templates[it] = TemplateRef(x, given, self) }

    fun call(f: E, a: List<E>, pos: Int): E {
        templates[f]?.let { r -> val k = if (r.x.size == 1) deduce(r.x[0], r.given, a, pos) else choose(r.x.mapNotNull { try { deduce(it, r.given, a, pos) } catch (e: Stop) { null } }.ifEmpty { listOf(deduce(r.x[0], r.given, a, pos)) }, a, pos, r.x[0].name); return if (r.self != null) method(k, r.self, a, pos) else invoke(k, null, a, pos) }
        if (f is FnE) {
            if (f.self != null) return f.self.let { s -> method(choose(f.fns, a, pos, f.fns[0].name, s.type.isConst), s, a, pos, f.virtual) }
            val k = choose(f.fns, a, pos, f.fns[0].name); if (k.cls != null && !k.static && !k.isCtor) throw Stop(pos, "${k.name} belongs to an object of ${k.cls!!.name}: write object.${k.name}(…)"); if (k.cls != null && !allowed(k.cls!!, k.access)) throw Stop(pos, "${k.name} is ${k.access.name.lowercase()} in ${k.cls!!.name}, so it cannot be used from here"); builtin(k, a, pos)?.let { return it }; return invoke(k, null, a, pos)
        }
        if (f.type.isCls) return operator(f, "()", a, pos) ?: throw Stop(pos, "${(f as? VarE)?.v?.name ?: say(f.type)} is an object, not a function")
        val v = value(f); val ft = if (v.type.ptr) v.type.of!! else v.type; if (!ft.fn) throw Stop(pos, "${(f as? VarE)?.v?.name?.let { "$it is ${say(f.type)}" } ?: "This is ${say(f.type)}"}, not a function, so it cannot be called with ( )")
        if (a.size < ft.params.size || a.size > ft.params.size && !ft.va) throw Stop(pos, "This function needs ${ft.params.size} values, but ${a.size} are given"); val r = ft.of!!; val c = Call(null, v, null, a.mapIndexed { i, x -> if (i < ft.params.size) argument(x, ft.params[i], "Value ${i + 1} must be") else value(x).let { y -> if (y.type.int) cast(y, promote(y.type)) else y } }, false, if (r.ref) Type.ptr(r.of!!) else r, pos); return if (r.ref) Deref(c, r.of!!) else c
    }
    /** What only the compiler can do; the names are declared in the library's own headers. */
    private fun builtin(f: Fn, a: List<E>, pos: Int): E? = when (f.name) {
        "__builtin_constant_p" -> num(if (value(a[0]) is Num) 1 else 0, Type.INT, pos)
        "__pstr" -> { val s = a.firstOrNull() as? Str ?: throw Stop(pos, "F( ) and PSTR( ) need a text between quotes"); val v = Var("text", s.type, pos).also { it.label = "flash.text.${serial++}"; it.global = true; it.flash = true; it.used = true; it.data = Data(it.label, s.text.toBytes() + 0, true) }; globals += v; AddrOf(VarE(v, s.type, pos), Type.ptr(s.type.of!!)) }
        else -> null
    }
    fun String.toBytes() = ByteArray(length) { this[it].code.toByte() }

    fun variable(v: Var, pos: Int): E { v.used = true; val ty = v.type; return if (ty.ref) Deref(VarE(v, Type.ptr(ty.of!!), pos), ty.of) else VarE(v, ty, pos) }
    fun thisE(pos: Int): E { val f = fn; val c = f?.thisVar ?: throw Stop(pos, "this can only be used in a function of a class"); return VarE(c, c.type, pos) }

    private fun primary(): E {
        val o = next()
        when (o.k) {
            K.NUM -> return number(o)
            K.CHAR -> { if (o.s.isEmpty()) throw Stop(o.pos, "There is no character between the quotes"); if (o.s.length > 1) problem(o.pos, "'${o.s}' has more than one character. A text needs double quotes: \"${o.s}\"", true); return if (o.s.length == 1) num(o.s[0].code.toLong(), Type.CHAR, o.pos) else num(o.s.fold(0L) { a, c -> a * 256 + c.code }, Type.INT, o.pos) }
            K.STR -> { var s = o.s; while (tok.k == K.STR) s += next().s; return Str(s, o.pos) }
            K.END -> throw Stop(t.getOrNull(p - 2)?.pos ?: o.pos, "Something is missing at the end here")
            K.OP -> when (o.s) {
                "(" -> { if (isOp("{")) throw Stop(o.pos, "A block inside an expression ({ … }) is not supported"); val keep = noGreater; noGreater = false; val e = expression(); noGreater = keep; need(")"); return e }
                "[" -> { p--; return lambda() }
                "::" -> { val n = name("::"); return known(root.names[n.s] ?: throw unknown(n), n) }
                "{" -> { p--; return list() }
                else -> throw Stop(o.pos, "A value is missing before “${o.said}”")
            }
            K.ID -> {}
        }
        when (o.s) {
            "true" -> return num(1, Type.BOOL, o.pos); "false" -> return num(0, Type.BOOL, o.pos); "nullptr" -> return Num(Type.NULL, 0, o.pos)
            "this" -> return thisE(o.pos)
            "static_cast", "reinterpret_cast", "const_cast" -> { need("<"); val ty = typeName(); need(">"); need("("); val e = expression(); need(")"); return castTo(ty, e, o.pos) }
            "dynamic_cast", "typeid" -> throw Stop(o.pos, "${o.s} is not supported")
            "__func__", "__PRETTY_FUNCTION__", "__FUNCTION__" -> return Str(fn?.name ?: "", o.pos)
            "__builtin_offsetof" -> { need("("); val ty = typeName(); need(","); var off = 0; var c = ty; do { val n = name("offsetof"); val (f, k) = c.cls?.field(n.s) ?: throw Stop(n.pos, "$c has no field ${n.s}"); off += c.cls!!.offTo(k) + f.off; c = f.type } while (op(".")); need(")"); return num(off.toLong(), Type.UINT, o.pos) }
            "__extension__" -> return unary()
            "operator" -> { p--; val n = run { next(); operatorName() }; return known(find(n.s) ?: throw unknown(n), n) }
        }
        p--; if (typeStarts()) {
            val save = p; val ty = newType()
            if (isOp("::")) return inType(ty, o)
            if (isOp("(")) { val a = args(); if (ty.isCls) return Temp(ty.plain, { at -> (if (a.isEmpty() && ty.cls!!.ctors.none { !it.made }) listOf(Zero(at)) else emptyList()) + construct(at, ty.plain, null, o.pos, a) }, o.pos).also { if (a.size == 1 && a[0].type.isCls && a[0].type.cls === ty.cls) return a[0] }; if (a.isEmpty()) return cast(num(0, Type.INT, o.pos), ty); if (a.size > 1) throw Stop(o.pos, "$ty( ) takes one value"); return castTo(ty, a[0], o.pos) }
            if (isOp("{")) { val l = list(); if (!ty.isCls && !ty.arr) return if (l.items.isEmpty()) cast(num(0, Type.INT, o.pos), ty) else castTo(ty, l.items[0].second, o.pos); return temp(fixed(ty, l), l) }
            p = save; if (tok.s in reserved || find(tok.s) !is List<*>) throw Stop(o.pos, if (ahead(1).k == K.NUM) "A name cannot begin with a digit: ${ahead(1).s}" else "${o.s} is a type; a value is needed here")
        }
        next(); if (o.s in reserved) throw Stop(o.pos, "“${o.s}” cannot stand here. Is something missing just before it?")
        if (o.s == "asm" || o.s == "__asm__") throw Stop(o.pos, "asm can only stand on its own line")
        // Names with :: in front: a namespace, a class or a list of constants.
        var found = find(o.s) ?: throw unknown(o); var n = o
        while (isOp("::")) { (found as? TypeName)?.let { return inType(it.type, n) }; next(); n = name("::"); if (n.s == "operator") n = operatorName(); found = when (val f = found) { is Space -> f.scope.names[n.s] ?: throw Stop(n.pos, "${f.name} has nothing called ${n.s}"); else -> throw Stop(n.pos, "${o.s} has no names of its own") } }
        return known(found, n)
    }

    /** Type::name: a constant, a variable or a function that belongs to a class. */
    private fun inType(ty: Type, o: Tok): E { next(); val c = ty.cls ?: ty.en?.names ?: throw Stop(o.pos, "$ty has no :: names"); var n = name("::"); if (n.s == "operator") n = operatorName(); val s = c.scope[n.s]; if (s is EnumC || s is Var) return known(s, n); if (c.field(n.s) != null || c.method(n.s) != null) { if (fn?.thisVar != null && self?.isA(c) == true) return field(base(Deref(thisE(n.pos), thisE(n.pos).type.of!!), c), c, n, false); c.method(n.s)?.let { return fns(it, null, n.pos) } }; c.find(n.s)?.let { return known(it, n) }; throw Stop(n.pos, "${c.name} has nothing called ${n.s}") }
    fun known(s: Any, n: Tok): E = when (s) {
        is Var -> { if (s.global && s.pos > n.pos && fileOf(s.pos) == fileOf(n.pos) && s.file >= 0) throw Stop(n.pos, "${n.s} is only made on line ${lineOf(s.pos)}. Move that line above this one"); variable(s, n.pos) }
        is List<*> -> { @Suppress("UNCHECKED_CAST") val l = s as List<Fn>; fns(l, if (l[0].cls != null && fn?.thisVar != null) Deref(thisE(n.pos), thisE(n.pos).type.of!!) else null, n.pos) }
        is EnumC -> Num(s.type, s.value, n.pos)
        is OfObject -> { val c = s.cls; if (fn?.thisVar == null) { c.method(n.s)?.let { l -> if (l.any { it.static }) return FnE(l.filter { it.static }, null, n.pos) }; throw Stop(n.pos, "${n.s} belongs to an object of ${c.name}, and there is none here") }; val o = thisE(n.pos); field(Deref(o, o.type.of!!), o.type.of.cls!!, n, true) }
        is Template -> throw Stop(n.pos, "${n.s} needs types in < >")
        is TypeName -> throw Stop(n.pos, "${n.s} is a type; a value is needed here"); is Space -> throw Stop(n.pos, "${n.s} is a group of names: write ${n.s}::name"); else -> throw unknown(n)
    }
    private fun explicitArgs(): Boolean { val s = p; return try { templateArgs(); isOp("(") } catch (e: Stop) { false } finally { p = s } }
    fun unknown(n: Tok): Stop {
        if (n.s in lost) return Stop(n.pos, "")
        val hint = Suggest.near(n.s, visible()) ?: Suggest.near(n.s, chip.regs.keys + chip.bits.keys); Library.owner[n.s]?.let { return Stop(n.pos, "${n.s} needs its library: write #include <$it> at the top") }
        if (n.s.endsWith("_vect")) return Stop(n.pos, "The ${chip.title} has no interrupt called ${n.s}"); val reg = Regex("(PORT|PIN|DDR|TCCR|TCNT|OCR|TIMSK|TIFR|UBRR|UCSR|ADCSR)[A-Z0-9]*").matches(n.s)
        return Stop(n.pos, if (reg) "The ${chip.title} has no register called ${n.s}" + (hint?.let { ". Did you mean $it?" } ?: "") else if (n.s.matches(Regex("Serial\\d?"))) "The ${chip.title} has no serial port called ${n.s}" else "${n.s} is not known here." + (hint?.let { " Did you mean $it?" } ?: if (isOp("(")) " A function with this name has to be written, or its library included" else " It has to be made first, for example: int ${n.s};"))
    }
    /** After the word "operator": gives the whole name. */
    fun operatorName(): Tok { val pos = tok.pos; if (tok.k == K.OP) { var s = next().s; if (s == "(") { need(")"); s = "()" } else if (s == "[") { need("]"); s = "[]" }; return Tok(K.ID, "operator$s", pos) }; if (isId("new") || isId("delete")) throw Stop(pos, "An own ${tok.s} is not supported"); val ty = typeName(); return Tok(K.ID, "operator $ty", pos).also { convType = ty } }
    var convType: Type? = null

    private fun number(o: Tok): E {
        val s = o.s; val hex = s.startsWith("0x", true); if (!hex && s.any { it == '.' || it == 'e' || it == 'E' } && !s.startsWith("0b", true)) { val f = s.last() in "fF"; return real(s.trimEnd('f', 'F', 'l', 'L').toDoubleOrNull() ?: throw Stop(o.pos, "“$s” is not a number"), if (f) Type.FLOAT else Type.DOUBLE, o.pos) }
        val v = Numbers.integer(s) ?: throw Stop(o.pos, "“$s” is not a number"); val tail = s.lowercase().takeLastWhile { it == 'u' || it == 'l' }; val u = 'u' in tail; val l = tail.count { it == 'l' }; val any = hex || s.startsWith("0")
        val order = listOf(Type.INT, Type.UINT, Type.LONG, Type.ULONG, Type.LLONG, Type.ULLONG).drop(l * 2).filter { if (u) !it.signed else it.signed || any }; return num(v, order.firstOrNull { wrap(v, it) == v && (v >= 0 || !it.signed) } ?: Type.ULLONG, o.pos)
    }

    companion object {
        val assigns = setOf("=", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "<<=", ">>="); val compares = setOf("==", "!=", "<", ">", "<=", ">="); val bitOps = setOf("&", "|", "^"); val afterCast = setOf(")", ";", ",", "]", "}", ".", "->", "?", ":", "=", "==", "!=", "<", ">", "<=", ">=", "&&", "||", "|", "^", "%", "/", "+", "-", "*", "&", "(")
        val levels = listOf(setOf("||"), setOf("&&"), setOf("|"), setOf("^"), setOf("&"), setOf("==", "!="), setOf("<", ">", "<=", ">="), setOf("<<", ">>"), setOf("+", "-"), setOf("*", "/", "%"))
    }
}
