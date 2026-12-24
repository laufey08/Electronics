package bench.firmware

/** Reads declarations and statements. Function bodies are read last, so a sketch may call a function that is written further down. */
internal class Front(chip: Chip, files: Files, problems: MutableList<Problem>) : Expressions(chip, files, problems) {
    private class Spec { var type: Type = Type.INT; var static = false; var extern = false; var typedef = false; var virtual = false; var explicit = false; var friend = false; var constexpr = false; var flash = false; var noinit = false; var kept = false; var interrupt = false; var needs: String? = null; var nested = false; var naked = false; var inline = false; var none = false; var pos = 0 }
    private class Decl(val name: Tok?, val type: Type, val names: List<String?>, val defaults: List<List<Tok>?>, val owner: Cls?, val space: Space?, val dtor: Boolean, val conv: Type?)

    // ---- The whole program ----
    fun program(words: List<Tok>) {
        t = words; p = 0; end = Tok(K.END, "the end of the file", words.lastOrNull()?.pos ?: 0)
        while (tok.k != K.END) guarded { outer() }
        // Everything the person wrote is checked; library functions only when something uses them.
        for (f in functions.toList()) if (f.body != null && !quietly(f.pos)) check(f)
    }
    /** Reads what is used, and what that uses, until nothing new turns up. */
    fun finish() { var i = 0; while (i < instantiated.size) check(instantiated[i++]) }

    private inline fun guarded(block: () -> Unit) {
        val s = p; try { block() } catch (e: Stop) {
            problem(e.pos, e.message!!); if (problems.count { !it.warning } > 20) throw e
            // Go on after the next ; or the block that belongs to this.
            if (p == s) p++; var d = 0; while (tok.k != K.END) { val x = next(); if (x.k != K.OP) continue; if (x.s == "{") d++ else if (x.s == "}") { if (--d <= 0) { if (d < 0 && scope.up != null) p--; op(";"); break } } else if (x.s == ";" && d == 0) break }
        }
    }

    private fun outer() {
        if (op(";")) return; val o = tok
        if (o.k == K.OP && o.s == "}") throw Stop(o.pos, "This } closes nothing: there is one too many, or a { is missing further up")
        when (o.s) {
            "extern" -> if (ahead(1).k == K.STR) { p += 2; if (isOp("{")) block() else outer(); return }
            "namespace" -> { next(); val n = if (isOp("{")) null else name("namespace").s; if (n == null) { block(); return }; val s = scope.names.getOrPut(n) { Space(n) } as? Space ?: throw Stop(o.pos, "$n already means something else"); val body = bracketed(); reading(body, Scope(scope, space = s, names = s.scope.names), null) { while (tok.k != K.END) guarded { outer() } }; return }
            "using" -> { using(); return }
            "template" -> { template(null, Access.PUBLIC); return }
            "static_assert", "_Static_assert" -> { staticAssert(); return }
            "asm", "__asm__" -> throw Stop(o.pos, "asm outside a function is not supported")
        }
        declaration(null, Access.PUBLIC)
    }
    private fun put(s: Scope, n: String, v: Any) { s.names[n] = v }

    private fun block() { need("{"); while (!isOp("}")) { if (tok.k == K.END) throw Stop(tok.pos, "A } is missing at the end"); guarded { outer() } }; next() }
    private fun staticAssert() { next(); val pos = tok.pos; need("("); val v = constant("This"); val m = if (op(",")) next().s else ""; need(")"); need(";"); if (v == 0L) throw Stop(pos, m.ifEmpty { "This is not true" }) }
    private fun using() { val pos = next().pos; if (word("namespace")) { val n = name("using namespace"); val s = find(n.s) as? Space ?: throw Stop(n.pos, "There is no namespace called ${n.s}"); scope.using += s; need(";"); return }; val n = name("using"); if (op("=")) { val ty = typeName(); need(";"); put(scope, n.s, TypeName(ty)); return }; var x = find(n.s); var last = n; while (op("::")) { last = name("::"); x = (x as? Space)?.scope?.names?.get(last.s) ?: (x as? TypeName)?.type?.cls?.find(last.s) }; if (x == null) throw Stop(pos, "${last.s} is not known"); put(scope, last.s, x); need(";") }

    // ---- Types ----
    private fun typeAt(at: Int): Boolean { val a = ahead(at); if (a.k != K.ID) return false; if (a.s in typeWords) return true; if (a.s in reserved && a.s != "typename") return false; var x = find(a.s); var i = at; while (x is Space || x is TypeName) { if (isOp("::", i + 1) && ahead(i + 2).k == K.ID) { val n = ahead(i + 2).s; val y = if (x is Space) x.scope.names[n] ?: x.scope.tags[n] else (x as TypeName).type.cls?.find(n) ?: return true; if (y !is TypeName && y !is Space && y !is Template) return x is TypeName; x = y; i += 2 } else break }; return x is TypeName || (x is Template && x.isClass && (isOp("<", i + 1))) }
    override fun typeStarts(at: Int): Boolean = typeAt(at) && !(ahead(at + 1).let { it.k == K.OP && it.s == "::" } && !typeThrough(at))
    /** Foo::bar where bar is no type is a value, not a type. */
    private fun typeThrough(at: Int): Boolean { var x = find(ahead(at).s); var i = at; while (isOp("::", i + 1)) { val n = ahead(i + 2).s; x = when (x) { is Space -> x.scope.names[n] ?: x.scope.tags[n]; is TypeName -> x.type.cls?.find(n); else -> null }; i += 2; if (x == null || (x !is TypeName && x !is Space && !(x is Template && x.isClass))) return false }; return true }

    private fun attributes(s: Spec) {
        while (isId("__attribute__") || isId("__attribute")) { next(); if (!isOp("(")) return; val l = bracketed(); for ((i, w) in l.withIndex()) when (w.s.trim('_')) { "needs" -> s.needs = l.getOrNull(i + 2)?.s; "progmem" -> s.flash = true; "signal" -> s.interrupt = true; "interrupt" -> { s.interrupt = true; s.nested = true }; "naked" -> s.naked = true; "noinit", ".noinit" -> s.noinit = true; "eeprom", ".eeprom" -> { s.kept = true; s.noinit = true } } }
        while (isOp("[") && isOp("[", 1)) bracketed()
    }
    private fun specs(inClass: Boolean = false): Spec {
        val s = Spec(); s.pos = tok.pos; var c = false; var v = false; var base: Type? = null; var signed = 0; var long = 0; var short = false; var kind: String? = null; var any = false
        while (true) {
            attributes(s); val o = tok; if (o.k != K.ID) break
            when (o.s) {
                "static" -> s.static = true; "extern" -> { s.extern = true; if (ahead(1).k == K.STR) p++ }; "typedef" -> s.typedef = true; "virtual" -> s.virtual = true; "explicit" -> s.explicit = true; "friend" -> s.friend = true; "constexpr" -> { s.constexpr = true; c = true }; "inline", "__inline__", "__inline", "register", "mutable", "__extension__", "thread_local" -> s.inline = true
                "const", "__const" -> c = true; "volatile", "__volatile__" -> v = true; "signed", "__signed__" -> { signed = 1; any = true }; "unsigned" -> { signed = -1; any = true }; "long" -> { long++; any = true }; "short" -> { short = true; any = true }
                "void", "bool", "char", "int", "float", "double", "auto" -> { if (kind != null || base != null) throw Stop(o.pos, "“${o.s}” after another type: is something missing between them?"); kind = o.s; any = true }
                "typename" -> {}
                "struct", "class", "union" -> { if (any || base != null) throw Stop(o.pos, "A ; is missing before “${o.s}”"); next(); base = classOf(o.s, inClass); continue }
                "enum" -> { next(); base = enumOf(); continue }
                "decltype", "typeof", "__typeof__" -> { next(); need("("); base = if (typeStarts()) typeName() else expression().type; need(")"); continue }
                else -> {
                    if (any || base != null) break; if (o.s in reserved) break; if (!typeAt(0)) break
                    var x = find(o.s); if (x is TypeName && inClass && x.type.cls === scope.cls && isOp("(", 1) && x.type.cls?.let { it.name.substringBefore('<') == o.s } == true) break   // a constructor
                    next(); while (isOp("::") && ahead(1).k == K.ID) { val n = ahead(1).s; val y = when (x) { is Space -> x.scope.names[n] ?: x.scope.tags[n]; is TypeName -> x.type.cls?.find(n); else -> null }; if (y is TypeName || y is Template || y is Space) { p += 2; x = y } else break }
                    if (x is Template) { val a = templateArgs(); x = instance(x, a, o.pos) }; while (isOp("::") && x is TypeName && x.type.cls?.find(ahead(1).s) is TypeName) { x = x.type.cls!!.find(ahead(1).s); p += 2 }
                    base = (x as TypeName).type; continue
                }
            }
            next()
        }
        s.none = !any && base == null
        val ty = base ?: when { kind == "void" -> Type.VOID; kind == "bool" -> Type.BOOL; kind == "auto" -> Type.AUTO; kind == "float" -> Type.FLOAT; kind == "double" -> Type.DOUBLE; kind == "char" -> if (signed > 0) Type.SCHAR else if (signed < 0) Type.UCHAR else Type.CHAR; short -> if (signed < 0) Type.USHORT else Type.SHORT; long == 1 -> if (signed < 0) Type.ULONG else Type.LONG; long > 1 -> if (signed < 0) Type.ULLONG else Type.LLONG; else -> if (signed < 0) Type.UINT else Type.INT }
        s.type = ty.q(c, v); return s
    }
    override fun typeName(): Type { val s = specs(); if (s.none) throw Stop(tok.pos, "A type is needed here, but there is “${tok.s}”"); val d = declarator(s.type, true); if (d.name != null) throw Stop(d.name.pos, "“${d.name.s}” is one word too many here"); return d.type }
    override fun newType(): Type { val s = specs(); if (s.none) throw Stop(tok.pos, "new needs a type, but there is “${tok.s}”"); var ty = s.type; while (isOp("*")) { next(); ty = Type.ptr(ty); while (word("const")) ty = ty.q(true, false) }; return ty }

    private fun declarator(base: Type, bare: Boolean = false): Decl {
        var ty = base
        while (true) { if (op("*")) ty = Type.ptr(ty) else if (isOp("&&")) throw Stop(tok.pos, "References with && are not supported; use const &") else if (op("&")) ty = Type.ref(ty) else if (word("const")) ty = ty.q(true, false) else if (word("volatile")) ty = ty.q(false, true) else if (word("__restrict") || word("restrict")) {} else if (isId("__attribute__")) attributes(Spec()) else break }
        if (isOp("(") && (isOp("*", 1) || isOp("&", 1) || (ahead(1).k == K.ID && isOp(")", 2) && isOp("(", 3) && !typeStarts(1) && !bare))) { val from = p; bracketed(); val (outer, n, d) = suffix(ty); val after = p; p = from + 1; val x = declarator(outer, bare); need(")"); p = after; return if (x.names.isEmpty()) Decl(x.name, x.type, n, d, x.owner, x.space, x.dtor, x.conv) else x }
        var nm: Tok? = null; var owner: Cls? = null; var space: Space? = null; var dtor = false; var conv: Type? = null
        if (op("~")) { nm = next(); dtor = true } else if (tok.k == K.ID && (tok.s !in reserved || tok.s == "operator")) {
            var w = next(); while (isOp("<") && find(w.s).let { it is Template && it.isClass } || isOp("::")) { val x = find(w.s); if (isOp("<")) { val a = templateArgs(); owner = (instance(x as Template, a, w.pos) as TypeName).type.cls; need("::") } else { next(); val y = if (space != null) space.scope.names[w.s] else x; if (y is Space) space = y else owner = (y as? TypeName)?.type?.cls ?: throw Stop(w.pos, "There is no class called ${w.s}") }; if (op("~")) { w = next(); dtor = true; break }; w = next() }
            if (w.s == "operator") { val s = scope; if (owner != null) scope = Scope(scope, cls = owner); convType = null; w = operatorName(); scope = s; conv = convType }; nm = w
        }
        val (r, n, d) = if (owner != null) inside(Scope(scope, cls = owner)) { suffix(conv ?: ty) } else suffix(conv ?: ty); return Decl(nm, r, n, d, owner, space, dtor, conv)
    }
    private fun suffix(ty: Type): Triple<Type, List<String?>, List<List<Tok>?>> {
        if (isOp("[")) { val pos = next().pos; val n = if (isOp("]")) -1 else constant("The size of an array").toInt(); need("]"); val r = suffix(ty).first; if (r.ref || r.void || r.fn) throw Stop(pos, "There is no array of $r"); if (n < -1 && n > -1000) throw Stop(pos, "An array cannot have $n elements"); return Triple(Type.arr(r, n), emptyList(), emptyList()) }
        if (isOp("(") && looksLikeParams()) {
            next(); val types = ArrayList<Type>(); val names = ArrayList<String?>(); val defaults = ArrayList<List<Tok>?>(); var va = false
            if (isId("void") && isOp(")", 1)) next()
            while (!isOp(")")) { if (op("...")) { va = true; break }; val s = specs(); if (s.none) throw Stop(tok.pos, "A type is needed for each value of this function, but there is “${tok.s}”"); val d = declarator(s.type); var x = d.type; if (x.arr) x = Type.ptr(x.of!!); if (x.fn) x = Type.ptr(x); if (x.void) throw Stop(tok.pos, "A value cannot be void"); types += x; names += d.name?.s
                defaults += if (op("=")) { val from = p; var k = 0; var angle = 0; while (tok.k != K.END) { val o = tok; if (o.k == K.OP) { if (o.s in "([{") k++ else if (o.s in ")]}") { if (k-- == 0) break } else if (o.s == "," && k == 0 && angle == 0) break }; next() }; t.subList(from, p) } else null; if (!op(",")) break }
            need(")", " in this list of values"); return Triple(Type(TK.FUN, of = ty, params = types, va = va), names, defaults)
        }
        return Triple(ty, emptyList(), emptyList())
    }
    /** int f(int) against Servo s(9). */
    private fun looksLikeParams(): Boolean = isOp(")", 1) || isOp("...", 1) || (typeStarts(1) && run { var i = 2; while (isOp("::", i)) i += 2; !(isOp("(", i) && !isOp("*", i + 1) && !isOp("&", i + 1)) && !isOp("{", i) && !isOp(".", i) })

    private fun enumOf(): Type {
        val strict = word("class") || word("struct"); val n = if (tok.k == K.ID && !isOp("{") && !isOp(":")) name("enum") else null; var base: Type? = null; if (isOp(":")) { next(); base = specs().type }
        if (!isOp("{")) { val x = n?.let { find(it.s) }; if (x is TypeName && x.type.k == TK.ENUM) return x.type; if (base != null || strict) { val ty = Type(TK.ENUM, en = EnumT(n!!.s, base ?: Type.INT, strict)); put(scope, n.s, TypeName(ty)); return ty }; throw Stop(tok.pos, "There is no enum called ${n?.s}") }
        next(); val l = ArrayList<Pair<Tok, Long>>(); var v = 0L; val temp = Scope(scope); while (!isOp("}")) { val c = name("enum"); if (op("=")) v = inside(temp) { constant("A value of an enum") }; l += c to v; temp.names[c.s] = EnumC(Type.INT, v); v++; if (!op(",")) break }; need("}", " in this enum (or a comma between two names)")
        val min = l.minOfOrNull { it.second } ?: 0; val max = l.maxOfOrNull { it.second } ?: 0; val b = base ?: if (strict || (min >= -32768 && max <= 32767)) Type.INT else if (min >= 0 && max <= 65535) Type.UINT else Type.LONG
        val old = n?.let { scope.names[it.s] as? TypeName }?.type?.takeIf { it.k == TK.ENUM }; val ty = old ?: Type(TK.ENUM, en = EnumT(n?.s ?: "enum", b, strict)); if (n != null) put(scope, n.s, TypeName(ty))
        if (n != null) { val c = Cls(n.s, false, n.pos); c.done = true; for ((k, w) in l) c.scope[k.s] = EnumC(ty, w); ty.en!!.names = c }
        if (!strict) for ((k, w) in l) { if (scope.names[k.s] != null && scope.fn == null) throw Stop(k.pos, "${k.s} already exists"); put2(k.s, EnumC(ty, w)) }
        return ty
    }
    private fun put2(n: String, v: Any) { val c = scope.cls; if (c != null) c.scope[n] = v else put(scope, n, v) }

    // ---- Classes ----
    private fun classOf(word: String, inClass: Boolean): Type {
        val dummy = Spec(); attributes(dummy); val n = if (tok.k == K.ID) name(word) else null; var special = n?.s; if (isOp("<") && n != null) { val x = find(n.s) as? Template ?: throw Stop(n.pos, "${n.s} is not a template"); return (instance(x, templateArgs(), n.pos) as TypeName).type }
        word("final"); if (!isOp("{") && !isOp(":")) { if (n == null) throw Stop(tok.pos, "$word needs a name or a { }"); (find(n.s) as? TypeName)?.let { return it.type }; tagged(n.s)?.let { return it }; val c = Cls(n.s, word == "union", n.pos); val ty = Type.cls(c); declareClass(n.s, ty); return ty }
        val name = n?.s ?: "$word on line ${lineOf(tok.pos)}"; val old = n?.let { (scope.names[it.s] ?: scope.cls?.scope?.get(it.s)) as? TypeName }?.type?.cls; if (old != null && old.done) throw Stop(n.pos, "${n.s} is described twice; the first is on line ${lineOf(old.pos)}")
        val full = scope.cls?.takeIf { inClass && n != null }?.let { it.name + "::" + name } ?: name; val c = old ?: Cls(full, word == "union", n?.pos ?: tok.pos); val ty = Type.cls(c); if (n != null && old == null) declareClass(n.s, ty); body(c, word == "class"); return ty
    }
    private fun tagged(n: String): Type? { var s: Scope? = scope; while (s != null) { (s.tags[n] as? TypeName)?.let { return it.type }; s = s.up }; return null }
    private fun declareClass(n: String, ty: Type) { val c = scope.cls; if (c != null) c.scope[n] = TypeName(ty) else put(scope, n, TypeName(ty)); scope.tags[n] = TypeName(ty) }

    private fun body(c: Cls, private: Boolean) {
        if (op(":")) { do { while (isId("public") || isId("private") || isId("protected") || isId("virtual")) { if (isId("virtual")) throw Stop(tok.pos, "Virtual base classes are not supported"); next() }; val pos = tok.pos; val b = specs().type.cls ?: throw Stop(pos, "This is not a class, so nothing can be taken over from it"); if (!b.done) throw Stop(pos, "${b.name} is not described yet"); if (c.base != null) throw Stop(pos, "More than one base class is not supported"); c.base = b } while (op(",")) }
        val open = tok.pos; val words = bracketed(); val s = Scope(scope, cls = c); c.opened = s; val b = c.base; val own = run { var d = 0; words.any { if (it.k == K.OP && it.s == "{") d++ else if (it.k == K.OP && it.s == "}") d--; d == 0 && it.k == K.ID && it.s == "virtual" } }
        c.hasV = b?.hasV == true || own; if (b != null) { if (own && !b.hasV) c.baseOff = 2; c.size = c.baseOff + b.size; c.vtable += b.vtable } else if (own) c.size = 2
        val f = Fields(c, if (private) Access.PRIVATE else Access.PUBLIC)
        reading(words, s, null) { while (tok.k != K.END) guarded { member(f) } }; f.close(); c.done = true; complete(c, open)
    }
    private class Fields(val c: Cls, var access: Access) { var bit = 0; var start = 0; var unit = 0; fun close() { bit = 0; unit = 0 } }

    private fun member(f: Fields) {
        val c = f.c; if (op(";")) return; val o = tok
        if (o.k == K.ID) when (o.s) { "public", "private", "protected" -> if (isOp(":", 1)) { p += 2; f.access = Access.valueOf(o.s.uppercase()); return }; "using" -> { if (ahead(1).k == K.ID && isOp("::", 2)) { next(); while (isOp("::", 1)) p += 2; c.taken += name("using").s; need(";"); return }; next(); val n = name("using"); need("="); c.scope[n.s] = TypeName(typeName()); need(";"); return }; "template" -> { template(c, f.access); return }; "static_assert" -> { staticAssert(); return } }
        val s = specs(true)
        if (s.friend) { if (isOp(";")) { s.type.cls?.let { c.friends += it.name } ?: throw Stop(o.pos, "friend needs a class or a function"); next(); return }; if (s.none && tok.k == K.ID) { c.friends += next().s; need(";"); return }; val d = declarator(s.type); if (d.name == null) throw Stop(o.pos, "friend needs a function"); c.friends += d.name.s; if (isOp("{") || true) { val sc = scope; val outer = c.opened!!.up!!; scope = outer; try { val x = function(s, d, null, Access.PUBLIC); if (isOp("{")) x.scope = sc } finally { scope = sc } }; return }
        if (isOp(";") && s.type.isCls && !s.none) { // an unnamed struct or union: its parts belong to this class
            next(); val k = s.type.cls!!; if (k.name.contains(" on line ")) { val at = if (c.union) 0 else c.size; for (x in k.fields) c.fields += Field(x.name, x.type, at + x.off, f.access, x.bits, x.shift, null, x.pos); c.size = if (c.union) maxOf(c.size, k.size) else at + k.size }; return }
        if (isOp(";") && !s.none) { next(); return }
        do {
            val d = if (isOp(":")) Decl(null, s.type, emptyList(), emptyList(), null, null, false, null) else declarator(s.type); val simple = c.name.substringBefore('<').substringAfterLast("::")
            if (d.type.fn) { if (s.none && d.conv == null && !d.dtor && d.name?.s != simple) throw Stop(d.name?.pos ?: o.pos, "${d.name?.s} needs a type in front: what does it give back? (void for nothing)"); function(s, d, c, f.access); return }
            if (s.none) throw Stop(o.pos, "A type is needed here, but there is “${o.s}”"); if (s.typedef) { c.scope[d.name!!.s] = TypeName(d.type); continue }
            if (op(":")) { bits(f, d, s); continue }; val n = d.name ?: throw Stop(tok.pos, "A name is missing here"); if (c.fields.any { it.name == n.s } || c.methods.containsKey(n.s)) throw Stop(n.pos, "${n.s} is in ${c.name} already")
            if (s.static) { val v = Var(n.s, d.type, n.pos); v.global = true; v.extern = true; v.flash = s.flash; v.label = "${c.name}::${n.s}"; c.scope[n.s] = v; c.access[n.s] = f.access; if (isOp("=") || isOp("{")) { op("="); val e = initial(); v.type = fixed(d.type, e); if (e !is ListE) v.value = value(convert(e, v.type.plain)) as? Num; if (s.constexpr || s.inline || v.value == null) { v.extern = false; define(v, e, n.pos) } }; continue }
            val i = if (isOp("=") || isOp("{")) { if (isOp("=")) next(); val from = p; var k = 0; while (tok.k != K.END) { val x = tok; if (x.k == K.OP) { if (x.s in "([{") k++ else if (x.s in ")]}") k-- else if ((x.s == "," || x.s == ";") && k == 0) break }; next() }; t.subList(from, p) } else null
            if (d.type.isCls && !d.type.cls!!.done) throw Stop(n.pos, "${d.type.cls.name} is not complete yet; a pointer to it is possible here"); if (d.type.void || d.type.k == TK.AUTO) throw Stop(n.pos, "${n.s} cannot have the type ${d.type}"); if (d.type.arr && d.type.n < 0) throw Stop(n.pos, "Write how many elements ${n.s} has")
            f.close(); val off = if (c.union) 0 else c.size; c.fields += Field(n.s, d.type, off, f.access, init = i, pos = n.pos); c.size = if (c.union) maxOf(c.size, d.type.size) else off + d.type.size
        } while (op(","))
        need(";", " in ${c.name}")
    }
    private fun bits(f: Fields, d: Decl, s: Spec) {
        val c = f.c; val pos = tok.pos; val n = constant("The number of bits").toInt(); if (!d.type.int || n > d.type.size * 8 || n < 0) throw Stop(pos, "$n bits do not fit ${say(d.type)}"); if (n == 0) { f.close(); return }
        if (f.unit == 0 || f.bit + n > 32 || (f.bit % 8 != 0 && f.bit % 8 + n > 32)) { f.start = if (c.union) 0 else c.size; f.bit = 0; f.unit = 1 }
        val first = f.bit / 8; val shift = f.bit % 8; val bytes = (shift + n + 7) / 8; if (d.name != null) c.fields += Field(d.name.s, d.type, f.start + first, f.access, n, shift, null, d.name.pos); f.bit += n; c.size = maxOf(c.size, f.start + first + bytes); if (c.union) f.close()
    }
    /** The constructor, copy and destructor that nobody wrote but that have to exist. */
    private fun complete(c: Cls, pos: Int) {
        fun deep(t: Type): Cls? { var u = t; while (u.arr) u = u.of!!; return u.cls }; val b = c.base; val parts = c.fields.mapNotNull { deep(it.type) } + listOfNotNull(b); val me = Type.cls(c)
        for (n in c.taken) { val l = c.methods[n] ?: continue; for (f in b?.method(n) ?: emptyList()) if (l.none { it.pattern == null && sameParams(it.type, f.type) }) l += f }
        fun made(n: String, ty: Type, f: (Fn) -> S) = Fn(n, ty, pos).also { it.cls = c; it.made = true; it.synth = f; it.scope = c.opened; it.label = "${c.name}::$n(${ty.params.joinToString()})"; it.names = ty.params.map { "o" }; it.defaults = ty.params.map { null } }
        if (c.dtor == null && parts.any { it.dtor?.trivial == false }) c.dtor = made("~${c.name}", Type(TK.FUN, of = Type.VOID)) { Block(emptyList(), pos) }.also { it.isDtor = true; if (b?.dtor?.virtual == true) { it.virtual = true; it.slot = b.dtor!!.slot; c.vtable[it.slot] = it } }
        val rich = !c.flat; val bare = c.ctors.isEmpty(); val need = c.hasV || c.fields.any { it.init != null } || parts.any { it.ctors.any { k -> !(k.made && k.trivial) && !k.copies } }
        if (bare && need) c.ctors += made(c.name, Type(TK.FUN, of = Type.VOID)) { Block(emptyList(), pos) }.also { it.isCtor = true } else if (bare && rich) c.ctors += made(c.name, Type(TK.FUN, of = Type.VOID)) { Block(emptyList(), pos) }.also { it.isCtor = true; it.trivial = true }
        val r = Type.ref(me.q(true, false))
        if (rich && c.ctors.none { it.copies }) c.ctors += made(c.name, Type(TK.FUN, of = Type.VOID, params = listOf(r))) { Block(emptyList(), pos) }.also { it.isCtor = true }
        if (rich && c.methods["operator="].let { l -> l == null || l.none { it.type.params.singleOrNull()?.let { x -> x.ref && x.of!!.cls === c } == true } }) {
            val f = made("operator=", Type(TK.FUN, of = Type.ref(me), params = listOf(r))) { f -> val self = Deref(VarE(f.thisVar!!, f.thisVar!!.type, pos), me); val o = Deref(VarE(f.params[0], Type.ptr(r.of!!), pos), r.of!!); val l = ArrayList<S>(); if (b != null) l += ExprS(assign(base(self, b), "", base(o, b), pos)); for (x in c.fields) if (x.name.isNotEmpty()) each(MemberE(self, x, x.type), MemberE(o, x, x.type.q(true, false)), x.type.plain) { u, v -> l += ExprS(if (u.type.isCls) assign(u, "", v, pos) else Assign("", u, value(v), u.type.plain, pos)) }; Block(l + Return(listOf(Assign("", VarE(f.retVar!!, Type.ptr(me), pos), AddrOf(self, Type.ptr(me)), Type.ptr(me), pos)), pos), pos) }
            c.methods.getOrPut("operator=") { ArrayList() } += f
        }
    }
    private fun each(a: E, b: E, ty: Type, f: (E, E) -> Unit) { if (ty.arr) for (i in 0 until ty.n) each(index(a, ty.of!!, i), index(b, ty.of.q(true, false), i), ty.of, f) else f(a, b) }

    // ---- Functions ----
    private fun function(s: Spec, d: Decl, c0: Cls?, access: Access): Fn {
        val n = d.name!!; val c = c0 ?: d.owner; val inside = c0 != null; var const = false; var pure = false; var deleted = false; var default = false
        while (true) { if (word("const")) const = true else if (word("override") || word("final") || word("noexcept") || word("volatile")) {} else if (isId("__attribute__")) attributes(s) else break }
        val isCtor = c != null && !d.dtor && n.s == c.name.substringBefore('<').substringAfterLast("::") && s.none; if (s.none && !isCtor && !d.dtor && d.conv == null) throw Stop(n.pos, "${n.s} needs a type in front: what does it give back? (void for nothing)")
        if (isOp("->")) { next(); throw Stop(tok.pos, "Write the type in front of the function") }
        if (inside && isOp("=")) { next(); val w = next(); if (w.s == "0") pure = true else if (w.s == "delete") deleted = true else if (w.s == "default") default = true else throw Stop(w.pos, "= 0, = default or = delete is possible here") }
        val ty = if (isCtor || d.dtor) d.type.copy(of = Type.VOID) else d.type; if (ty.of!!.arr) throw Stop(n.pos, "A function cannot give back an array; give back a pointer, or fill an array that is handed over")
        val nm = if (d.dtor) "~" + n.s else n.s; val into = d.space?.scope ?: scope
        val list: MutableList<Fn> = when { isCtor -> c!!.ctors; d.dtor -> listOfNotNull(c!!.dtor).toMutableList(); c != null -> if (inside) c.methods.getOrPut(nm) { ArrayList() } else c.methods[nm] ?: throw Stop(n.pos, "${c.name} has no function called $nm. Add it to the class first"); else -> @Suppress("UNCHECKED_CAST") when (val x = into.names[nm]) { null -> ArrayList<Fn>().also { put(into, nm, it) }; is List<*> -> x as ArrayList<Fn>; else -> throw Stop(n.pos, "$nm already exists as something else" + ((x as? Var)?.let { " (line ${lineOf(it.pos)})" } ?: "")) } }
        var f = list.firstOrNull { it.pattern == null && sameParams(it.type, ty) && (c == null || it.const == const) }
        if (f == null) {
            if (c != null && !inside) throw Stop(n.pos, "${c.name}::$nm(${ty.params.joinToString()}) is not in the class. It has: ${list.joinToString { "$nm(${signature(it)})" + if (it.const) " const" else "" }}")
            f = Fn(nm, ty, n.pos); f.cls = c; f.static = c != null && s.static || nm == "operator new"; f.const = const; f.access = access; f.explicit = s.explicit; f.isCtor = isCtor; f.isDtor = d.dtor; f.names = d.names; f.defaults = d.defaults; f.scope = scope; f.pure = pure; f.deleted = deleted
            f.label = if (c == null && (nm == "main" || nm.startsWith("__"))) nm else "${f.full}(${ty.params.joinToString()})${if (const) " const" else ""}"; if (d.space != null || scope.space != null || s.static && c == null) f.label += "@${serial++}"
            if (d.dtor) c!!.dtor = f else list += f; functions += f; if (c != null) virtual(c, f, s.virtual, n.pos)
        } else { if (!f.ret.same(ty.of) && !isCtor && !d.dtor) throw Stop(n.pos, "$nm is announced on line ${lineOf(f.pos)} as giving back ${f.ret}, but here it is ${ty.of}"); if (f.defaults.all { it == null }) f.defaults = d.defaults; if (d.names.any { it != null }) f.names = d.names }
        if (s.interrupt) { val v = nm.removePrefix("__vector_").substringBefore('_').toIntOrNull() ?: throw Stop(n.pos, "The ${chip.title} has no interrupt called $nm"); f.interrupt = v; f.nested = s.nested; f.needs = s.needs; if (s.needs == null && !f.used) { f.used = true; instantiated += f } }; if (s.naked) f.naked = true
        if (default) { if (d.dtor) { f.trivial = c!!.fields.none { it.type.cls?.dtor?.trivial == false }; f.synth = { Block(emptyList(), n.pos) } } else if (f.copies) { list -= f; functions -= f } else { f.synth = { Block(emptyList(), n.pos) } } }
        if (isOp("{") || isOp(":") || isId("try")) {
            if (isId("try")) throw Stop(tok.pos, "Exceptions (try) are not supported on a microcontroller"); if (f.defined && !(quietly(f.bodyPos) && !quietly(n.pos))) throw Stop(n.pos, "$nm(${ty.params.joinToString()}) is written twice; the first is on line ${lineOf(f.bodyPos)}"); f.bodyPos = n.pos; f.names = d.names; f.scope = if (inside) scope else if (c != null) Scope(Scope(scope), cls = c) else if (d.space != null) Scope(scope).also { it.using += d.space } else scope
            if (op(":")) { if (!isCtor) throw Stop(n.pos, "Only a constructor can have a : list"); val from = p; while (!(isOp("{") && ahead(-1).let { it.k == K.OP && (it.s == ")" || it.s == "}") })) { if (tok.k == K.END) throw Stop(n.pos, "The { of this constructor is missing"); if (isOp("(") || isOp("{")) bracketed() else next() }; f.inits = t.subList(from, p) }
            f.body = bracketed(); if (functions.none { it === f }) functions += f; op(";"); return f
        }
        if (!inside && c != null) throw Stop(tok.pos, "The { of $nm is missing"); if (isOp(",") && !inside) { next(); return function(s, declarator(s.type), null, access) }; need(";"); return f
    }
    private fun sameParams(a: Type, b: Type) = a.params.size == b.params.size && a.va == b.va && a.params.indices.all { a.params[it].plain.same(b.params[it].plain) }
    private fun virtual(c: Cls, f: Fn, said: Boolean, pos: Int) {
        if (f.isCtor || f.static) return; val i = c.vtable.indexOfFirst { (it.isDtor && f.isDtor) || (it.name == f.name && !f.isDtor && sameParams(it.type, f.type) && it.const == f.const) }
        if (i >= 0) { f.virtual = true; f.slot = i; c.vtable[i] = f } else if (said) { f.virtual = true; f.slot = c.vtable.size; c.vtable += f }
    }

    /** Reads the body of a function. */
    fun check(f: Fn) {
        if (f.checked) return; f.checked = true; if (!f.defined) return; val s = Scope(f.scope ?: root, fn = f); val c = f.cls; if (c != null && !f.static) f.thisVar = Var("this", Type.ptr(Type.cls(c).q(f.const, false)), f.pos)
        val r = f.ret; if (r.big) f.retVar = Var("(result)", Type.ptr(r), f.pos) else if (f.synth != null && r.ref) f.retVar = Var("(result)", Type.ptr(r.of!!), f.pos)
        if (r.isCls && !r.cls!!.done) throw Stop(f.pos, "${r.cls.name} is not described yet")
        f.params = f.type.params.mapIndexed { i, x -> Var(f.names.getOrNull(i) ?: "", x, f.pos).also { v -> v.byRef = x.big; if (v.name.isNotEmpty()) { if (s.names.put(v.name, v) != null) problem(f.pos, "Two values of ${f.name} are called ${v.name}") } } }
        try { reading(f.body ?: emptyList(), s, f) { val l = ArrayList<S>(); if (f.isCtor) l += construction(f, c!!); if (f.synth != null) l += f.synth!!(f) else statements(l); if (f.isDtor) l += destruction(f, c!!); val e = f.body?.let { t.lastOrNull()?.pos } ?: f.pos; if (problems.none { !it.warning } && f.synth == null && !r.void && f.name != "main" && !f.naked && !leaves(l)) problem(e, "${f.name} must give back ${say(r)}, but it can reach its end without a return", true); f.tree = Block(l, f.pos, e).also { Walk.each(it) { x -> Walk.mark(x) } } } } catch (e: Stop) { problem(e.pos, e.message!!) }
        if (f.isDtor || (c?.hasV == true && f.isCtor)) c!!.vtable.forEach { use(it) }
    }
    private fun leaves(l: List<S>): Boolean = l.any { leaves(it) }
    private fun leaves(s: S): Boolean = when (s) { is Return, is Goto -> true; is Block -> leaves(s.l); is If -> s.b != null && leaves(s.a) && leaves(s.b); is While -> s.c is Num && s.c.v != 0L; is For -> s.c == null || s.c is Num && s.c.v != 0L; is DoWhile -> leaves(s.body) || s.c is Num && s.c.v != 0L; is Switch -> s.cases.any { it.default } && (s.body as? Block)?.l?.lastOrNull()?.let { leaves(it) } == true; is Label -> false; is AsmS -> s.text.contains("jmp"); else -> false }
    private fun me(f: Fn): E { val v = f.thisVar!!; return Deref(VarE(v, v.type, f.pos), v.type.of!!) }
    private fun construction(f: Fn, c: Cls): List<S> {
        val self = me(f); val l = ArrayList<S>(); val given = HashMap<String, Pair<Int, List<E>>>(); var delegated = false; val copy = f.made && f.type.params.isNotEmpty(); val from = if (copy) Deref(VarE(f.params[0], Type.ptr(f.type.params[0].of!!), f.pos), f.type.params[0].of!!) else null
        f.inits?.let { w -> reading(w, scope, f) { do { val n = name("The : list"); var k = n.s; if (isOp("<")) templateArgs(); val a = if (isOp("{")) list().items.map { it.second } else args(); (find(k) as? TypeName)?.type?.cls?.let { x -> if (x === c) { delegated = true; l += ExprS(sequence(construct(self, Type.cls(c), null, n.pos, a), n.pos)) } else if (x === c.base) k = "(base)" }; if (!delegated && k != "(base)" && c.fields.none { it.name == k }) throw Stop(n.pos, "${c.name} has no field called $k" + (Suggest.near(k, c.fields.map { it.name })?.let { ". Did you mean $it?" } ?: "")); given[k] = n.pos to a } while (op(",")) } }
        if (delegated) return l
        fun add(s: List<E>) { for (e in s) l += ExprS(e) }
        c.base?.let { b -> val g = given["(base)"]; add(if (from != null) construct(base(self, b), Type.cls(b), base(from, b), f.pos, part = true) else construct(base(self, b), Type.cls(b), null, g?.first ?: f.pos, g?.second, true)) }
        if (c.hasV) l += ExprS(Assign("", Deref(Cast(AddrOf(self, Type.ptr(self.type)), Type.ptr(Type.UINT)), Type.UINT), Place(c, Type.UINT, f.pos), Type.UINT, f.pos))
        for (x in c.fields) { if (x.name.isEmpty()) continue; val at = MemberE(self, x, if (x.type.ref) x.type else x.type.plain); val g = given[x.name]
            if (from != null) { each(at, MemberE(from, x, x.type.q(true, false)), x.type.plain) { u, v -> add(if (u.type.isCls) construct(u, u.type, v, f.pos) else listOf(Assign("", u, if (u.type.ref) Cast(value(v), u.type) else value(v), u.type, f.pos))) }; if (c.union) break; continue }
            if (g != null) { val (pos, a) = g; add(if (x.type.isCls) construct(at, x.type.plain, null, pos, a) else if (x.type.arr) construct(at, x.type, ListE(a.map { null to it }, pos), pos) else if (a.isEmpty()) construct(at, x.type.plain, num(0, Type.INT, pos), pos) else construct(at, x.type.plain, a[0], pos)); continue }
            val i = x.init?.let { w -> reading(w, scope, f) { initial() } }; if (x.type.ref && i == null) throw Stop(f.pos, "${x.name} is a reference: it has to be set in the : list of the constructor"); add(construct(at, x.type.plain, i, f.pos)) }
        return l
    }
    private fun destruction(f: Fn, c: Cls): List<S> { val self = me(f); val l = ArrayList<S>(); for (x in c.fields.asReversed()) for (e in destroy(MemberE(self, x, x.type.plain), x.type.plain)) l += ExprS(e); c.base?.let { b -> for (e in destroy(base(self, b), Type.cls(b))) l += ExprS(e) }; return l }
    private fun sequence(l: List<E>, pos: Int): E = if (l.isEmpty()) num(0, Type.INT, pos) else if (l.size == 1) l[0] else Seq(l.dropLast(1), l.last())

    override fun lambda(): E {
        val pos = tok.pos; val cap = bracketed(); if (cap.isNotEmpty() && !(cap.size == 1 && (cap[0].s == "&" || cap[0].s == "="))) throw Stop(pos, "A function in place [ ] that takes variables along is not supported; use global variables")
        val f0 = if (isOp("(")) suffix(Type.VOID) else Triple(Type(TK.FUN, of = Type.VOID), emptyList(), emptyList()); while (word("mutable") || word("noexcept")) {}; var ret: Type? = null; if (op("->")) ret = typeName(); if (!isOp("{")) throw Stop(tok.pos, "The { } of this function is missing"); val body = bracketed()
        if (ret == null) ret = if (body.none { it.k == K.ID && it.s == "return" } || body.indices.none { body[it].s == "return" && body.getOrNull(it + 1)?.s != ";" }) Type.VOID else reading(body, Scope(scope).also { s -> f0.first.params.forEachIndexed { i, x -> f0.second[i]?.let { n -> s.names[n] = Var(n, x, pos) } } }, fn) { while (!isId("return") && tok.k != K.END) next(); next(); val n = problems.size; try { value(expression()).type.plain } catch (e: Stop) { Type.INT } finally { while (problems.size > n) problems.removeAt(n) } }
        val f = Fn("function on line ${lineOf(pos)}", f0.first.copy(of = ret), pos); f.names = f0.second; f.defaults = f0.third; f.body = body; f.scope = Scope(rootOf(scope)); f.label = f.name + "@" + serial++; functions += f; use(f); return FnE(listOf(f), null, pos)
    }
    private fun rootOf(s: Scope): Scope { var x = s; while (x.up != null) x = x.up!!; return x }

    // ---- Templates ----
    private fun template(c: Cls?, access: Access) {
        val pos = next().pos; if (!isOp("<")) throw Stop(pos, "template needs < >"); next(); val l = ArrayList<TParam>()
        while (!isOp(">")) { if (word("typename") || word("class")) { if (isOp("...")) throw Stop(tok.pos, "Templates with … are not supported"); val n = if (tok.k == K.ID) next().s else ""; l += TParam(n, null, if (op("=")) until(",", ">") else null) } else { val s = specs(); val d = declarator(s.type); l += TParam(d.name?.s ?: "", d.type, if (op("=")) until(",", ">") else null) }; if (!op(",")) break }; need(">")
        if (l.isEmpty()) { special(); return }; val from = p; val isClass = (isId("class") || isId("struct") || isId("union")) && run { var i = 1; while (ahead(i).k == K.ID) i++; isOp("{", i) || isOp(":", i) || isOp(";", i) || isOp("<", i) }; val nameAt = if (isClass) ahead(1) else null
        var fnName: Tok? = null; while (tok.k != K.END) { if (isId("operator") && fnName == null && !isClass) { next(); val o = StringBuilder("operator"); val at = tok.pos; if (isOp("(")) { p += 2; o.append("()") } else while (!isOp("(") && tok.k != K.END) o.append(next().s); fnName = Tok(K.ID, o.toString(), at) }; if (isOp("(") && fnName == null && !isClass) fnName = ahead(-1); if (isOp("{")) { bracketed(); break }; if (isOp(";")) { next(); break }; if (isOp("(")) bracketed() else next() }; if (isClass) op(";"); val body = t.subList(from, p)
        // template<class T> void Ring<T>::push(T x) { … } belongs to the class Ring.
        val owner = body.indices.firstOrNull { body[it].k == K.ID && find(body[it].s).let { x -> x is Template && x.isClass } && body.getOrNull(it + 1)?.s == "<" && run { var i = it + 1; while (i < body.size && body[i].s != ">" && body[i].s != "(") i++; body.getOrNull(i + 1)?.s == "::" } }
        if (owner != null && !isClass) { (find(body[owner].s) as Template).outside += l to body; return }
        val n = (nameAt ?: fnName ?: throw Stop(pos, "This template has no name")).s; if (body.lastOrNull()?.s == ";" && isClass && body.none { it.s == "{" }) return; val x = Template(n, l, body, scope, isClass, pos)
        if (isClass) { if (c != null) { c.scope[n] = x; c.access[n] = access } else put(scope, n, x); return }
        val f = Fn(n, Type(TK.FUN, of = Type.VOID), pos); f.pattern = x; x.fn = f; f.cls = c; f.access = access; if (c != null) c.methods.getOrPut(n) { ArrayList() } += f else @Suppress("UNCHECKED_CAST") ((scope.names[n] as? ArrayList<Fn>) ?: ArrayList<Fn>().also { put(scope, n, it) }).add(f)
    }
    /** template <> class Name<char> { … }: a version of its own for one type. */
    private fun special() {
        val w = next(); val n = if (tok.k == K.ID) next() else w; val x = find(n.s) as? Template; if (x == null || !x.isClass || !isOp("<")) throw Stop(w.pos, "template <> works for classes only; for a function, write an overload")
        val (_, key) = bound(x, templateArgs(), n.pos); if (key in x.made) throw Stop(n.pos, "${n.s}<$key> is in use before this line"); val c = Cls("${n.s}<$key>", w.s == "union", n.pos); x.made[key] = TypeName(Type.cls(c)); body(c, w.s == "class"); need(";")
    }
    private fun until(vararg stop: String): List<Tok> { val from = p; var d = 0; while (tok.k != K.END) { val o = tok; if (o.k == K.OP) { if (o.s in "([{") d++ else if (o.s in ")]}") d-- else if (d == 0 && o.s in stop) break }; next() }; return t.subList(from, p) }
    override fun templateArgs(): List<Any> { need("<"); val l = ArrayList<Any>(); val keep = noGreater; noGreater = true; try { while (!isOp(">") && !isOp(">>")) { l += if (typeStarts()) typeName() else value(conditional()).let { it as? Num ?: throw Stop(it.pos, "A number that is known beforehand is needed in < >") }; if (!op(",")) break } } finally { noGreater = keep }; need(">"); return l }
    private fun bound(x: Template, a: List<Any>, pos: Int): Pair<Scope, String> {
        val s = Scope(x.scope); val names = ArrayList<String>(); x.params.forEachIndexed { i, q -> val v = a.getOrNull(i) ?: q.default?.let { d -> reading(d, s, null) { if (q.type == null) typeName() else value(conditional()) } } ?: throw Stop(pos, "${x.name} needs ${x.params.size} types or numbers in < >: ${q.name} is missing"); if (q.type == null) { val ty = v as? Type ?: throw Stop(pos, "${q.name} of ${x.name} must be a type"); s.names[q.name] = TypeName(ty); names += ty.toString() } else { val n = v as? Num ?: throw Stop(pos, "${q.name} of ${x.name} must be a number"); val ty = if (q.type.k == TK.AUTO) n.type else q.type; s.names[q.name] = EnumC(ty, wrap(n.v, ty)); names += n.v.toString() } }
        return s to names.joinToString(",")
    }
    override fun instance(x: Template, args: List<Any>, pos: Int): Any {
        val (s, key) = bound(x, args, pos); return x.made.getOrPut(key) {
            val c = Cls("${x.name}<$key>", x.body[0].s == "union", pos); val ty = TypeName(Type.cls(c)); x.made[key] = ty; s.names[x.name] = ty
            reading(x.body, s, null) { val w = next().s; next(); word("final"); body(c, w == "class") }
            for ((ps, b) in x.outside) { val o = Scope(x.scope); ps.forEachIndexed { i, q -> o.names[q.name] = s.names[x.params[i].name]!! }; reading(b, o, null) { declaration(null, Access.PUBLIC) } }; ty
        }
    }
    override fun deduce(x: Template, given: List<Any>, args: List<E>, pos: Int): Fn {
        // First with stand-ins for what is not known yet, to see where the types come from.
        val hole = x.params.map { Cls("(${it.name})", false, 0).also { c -> c.done = true } }; val s = Scope(x.scope); val found = arrayOfNulls<Any>(x.params.size); given.forEachIndexed { i, a -> if (i < found.size) found[i] = a }
        x.params.forEachIndexed { i, q -> s.names[q.name] = if (q.type == null) TypeName(found[i] as? Type ?: Type.cls(hole[i])) else EnumC(q.type, (found[i] as? Num)?.v ?: (-1000L - i)) }
        val head = reading(x.body, s, null) { val sp = specs(); declarator(sp.type).type }
        fun match(want: Type, got: Type) { val k = if (want.isCls) hole.indexOfFirst { it === want.cls } else -1; if (k >= 0) { if (found[k] == null) found[k] = (if (want.const) got.plain else got.copy(vol = false)) ; return }; if (want.of != null && got.of != null) { if (want.arr && want.n <= -1000) { val j = -1000 - want.n; if (found[j] == null) found[j] = num(got.n.toLong(), Type.INT, pos) }; match(want.of, got.of) } }
        args.forEachIndexed { i, a -> head.params.getOrNull(i)?.let { w -> if (a is ListE) return@let; if (w.ref) match(w.of!!, a.type) else match(w, value(a).type.plain) } }
        x.params.forEachIndexed { i, q -> if (found[i] == null && q.default == null) throw Stop(pos, "The type ${q.name} of ${x.name} does not follow from this call: write ${x.name}<…>(…)") }
        val (sc, key) = bound(x, found.toList().let { l -> l.dropLastWhile { it == null } }.map { it!! }, pos)
        return x.made.getOrPut(key) { val o = x.scope.cls; val f = reading(x.body, sc, null) { val sp = specs(); val d = declarator(sp.type); val cst = word("const"); Fn(d.name!!.s, d.type, d.name.pos).also { f -> f.names = d.names; f.defaults = d.defaults; f.cls = o; f.static = sp.static; f.const = cst; f.scope = sc; f.recipe = x; f.access = x.fn?.access ?: Access.PUBLIC; f.label = "${o?.let { it.name + "::" } ?: ""}${x.name}<$key>(${d.type.params.joinToString()})"; if (isOp("{")) f.body = bracketed(); f.bodyPos = f.pos; functions += f } }; f } as Fn
    }

    // ---- Variables ----
    private fun declaration(c: Cls?, access: Access) {
        val o = tok; val s = specs(); if (isOp(";") && !s.none) { next(); return }; if (s.none && (o.k != K.ID || !(isOp("(", 1) || isOp("::", 1) || isOp("<", 1)))) throw Stop(o.pos, if (o.k == K.ID && o.s !in reserved && ahead(1).k == K.ID) "${o.s} is not a known type." + ((Library.owner[o.s]?.let { " Write #include <$it> at the top" }) ?: Suggest.near(o.s, visible() + typeWords)?.let { " Did you mean $it?" } ?: "") else if (o.s in setOf("if", "for", "while", "return", "switch")) "“${o.s}” stands outside a function. Is there a } too many further up?" else if (o.k == K.ID && isOp("=", 1)) "${o.s} is set outside a function. Write its type in front (int ${o.s} = …), or move this into setup()" else "A declaration is needed here, but there is “${o.s}”")
        do {
            val d = declarator(s.type); val n = d.name ?: throw noName(); attributes(s)
            if (s.typedef) { put(scope, n.s, TypeName(d.type)); scope.tags.getOrPut(n.s) { TypeName(d.type) }; continue }
            if (d.type.fn) { if (s.none && isOp(";")) throw Stop(n.pos, "“${n.s}(…)” is called outside a function. Move it into setup() or loop()"); if (s.none && d.owner == null) throw Stop(n.pos, "${n.s} needs a type in front: what does it give back? (void for nothing)"); function(s, d, null, access); return }
            if (s.none) throw Stop(n.pos, "“${n.s}” stands outside a function. Move it into setup() or loop(), or write a type in front to make something new")
            global(s, d, n)
        } while (op(","))
        need(";")
    }
    private fun global(s: Spec, d: Decl, n: Tok) {
        val sc = d.space?.scope ?: scope; val own = d.owner; val old = if (own != null) own.scope[n.s] ?: throw Stop(n.pos, "${own.name} has no static variable called ${n.s}") else sc.names[n.s]
        if (old != null && old !is Var) throw Stop(n.pos, "${n.s} already exists as something else"); if (old is Var && !old.extern && !(s.extern)) throw Stop(n.pos, "${n.s} is made twice; the first is on line ${lineOf(old.pos)}"); if (d.type.void) throw Stop(n.pos, "A variable cannot be void")
        val v = old as? Var ?: Var(n.s, d.type, n.pos).also { it.label = n.s + if (scope.space != null || s.static) "@${serial++}" else ""; if (sc === root) it.file = 0; put(sc, n.s, it) }; v.global = true; v.flash = v.flash || s.flash; v.noinit = s.noinit; v.kept = s.kept; if (d.type.k != TK.ARR || d.type.n >= 0) v.type = d.type
        val args = if (isOp("(")) args() else null; val from = if (args != null) null else if (op("=")) { own?.let { scope = Scope(scope, cls = it) }; try { initial() } finally { if (own != null) scope = scope.up!! } } else if (isOp("{")) list() else null
        if (s.extern && args == null && from == null) { if (old == null) v.extern = true; return }; v.extern = false; define(v, from, n.pos, args)
    }
    private fun noName() = Stop(tok.pos, if (tok.k == K.NUM) "A name cannot begin with a digit: ${tok.s}" else "A name is missing here, but there is “${tok.said}”")
    private fun auto(v: Var, from: E?) { if (v.type.k != TK.AUTO && !(v.type.of?.k == TK.AUTO)) return; if (from == null || from is ListE) throw Stop(v.pos, "auto needs a value to take its type from: write = …"); val x = value(from).type.plain; v.type = when { v.type.ref -> Type.ref(from.type.q(v.type.of!!.const, false)); v.type.ptr -> x; else -> x.q(v.type.const, v.type.vol) } }
    private fun define(v: Var, from: E?, pos: Int, args: List<E>? = null) {
        auto(v, from); v.type = fixed(v.type, from); if (v.type.const && from == null && args == null && !v.type.isCls && !quietly(pos)) problem(pos, "${v.name} is a constant, so it needs a value: = …"); if (from != null && from !is ListE && v.type.isConst && v.type.num) v.value = value(convert(from, v.type.plain)) as? Num
        if (v.type.size > 32767) throw Stop(pos, "${v.name} would take ${v.type.size} bytes, more than any memory of this chip"); globals += v; val at = VarE(v, if (v.type.ref) v.type else v.type.let { if (it.arr) it else it.plain }, pos); val steps = construct(at, v.type, from, pos, args); val data = Data(v.label, ByteArray(v.type.size), v.flash); if (steps.any { !fill(data, v, it) }) { if (v.flash) throw Stop(pos, "${v.name} is in the flash (PROGMEM), so its values must be known beforehand"); data.bytes.fill(0); data.refs.clear(); for (x in steps) startup += v to x }; v.data = data
    }
    val texts = HashMap<String, Data>()
    fun text(s: String): Data = texts.getOrPut(s) { Data("text.${texts.size}", s.toBytes() + 0, false) }
    /** Where something is, if that is known before the program runs. */
    fun address(e: E): Pair<String, Int>? = when (e) { is VarE -> if (e.v.global) e.v.label to 0 else null; is Str -> text(e.text).label to 0; is MemberE -> address(e.a)?.let { it.first to it.second + e.f.off }; is Deref -> pointer(e.a); else -> null }
    fun pointer(e: E): Pair<String, Int>? = when (e) { is AddrOf -> address(e.a); is Cast -> if (e.type.size == 2 && e.a.type.size == 2) pointer(e.a) else null; is Num -> "" to e.v.toInt(); is Bin -> if ((e.op == "+" || e.op == "-") && e.b is Num) pointer(e.a)?.let { it.first to if (e.op == "+") it.second + e.b.v.toInt() else it.second - e.b.v.toInt() } else null; is FnE -> "()" + e.fns[0].label to 0; else -> null }
    private fun fill(d: Data, v: Var, e: E): Boolean {
        val at = when (e) { is Zero -> return address(e.to)?.first == v.label; is Assign -> if (e.op.isEmpty()) address(e.a) else null; is Copy -> address(e.to); else -> null } ?: return false; if (at.first != v.label) return false; val o = at.second
        if (e is Copy) { val s = e.from as? Str ?: return false; s.text.toBytes().copyInto(d.bytes, o, 0, minOf(s.text.length, d.bytes.size - o)); return true }
        e as Assign; val f = (e.a as? MemberE)?.f; val x = e.b; if (x is Num) { if (f != null && f.bits > 0) { val m = ((1L shl f.bits) - 1); val w = (x.v and m) shl f.shift; for (i in 0 until (f.shift + f.bits + 7) / 8) d.bytes[o + i] = (d.bytes[o + i].toInt() or (w shr (8 * i)).toInt()).toByte(); return true }; val b = if (x.type.float) x.f.toFloat().toRawBits().toLong() else x.v; for (i in 0 until e.a.type.size) d.bytes[o + i] = (b shr (8 * i)).toByte(); return true }
        val q = if (e.a.type.size == 2) pointer(x) else null; if (q == null) return false; if (q.first.isEmpty()) { d.bytes[o] = q.second.toByte(); d.bytes[o + 1] = (q.second shr 8).toByte(); return true }; d.refs += Triple(o, q.first, q.second); return true
    }

    // ---- Statements ----
    private var loops = 0; private var switches = ArrayDeque<ArrayList<Case>>()
    private fun statements(l: MutableList<S>) { while (tok.k != K.END) { val s = p; val sc = scope; try { statement(l) } catch (e: Stop) { scope = sc; p = maxOf(p, s); problem(e.pos, e.message!!); for (i in s until minOf(s + 6, t.size - 1)) if (t[i].k == K.ID && t[i].s !in reserved && t[i + 1].let { it.k == K.OP && it.s in ";=[,(" } && t.getOrNull(i - 1)?.k == K.ID && i > s) lost += t[i].s; if (problems.count { !it.warning } > 20) throw e; var d = 0; if (p == s) p++ else if (isOp(";", -1) || isOp("}", -1)) continue; while (tok.k != K.END) { val x = tok; if (x.k == K.OP) { if (x.s == "{" || x.s == "(") d++ else if (x.s == "}" || x.s == ")") { d--; if (x.s == "}" && d <= 0) { p++; break } } else if (x.s == ";" && d <= 0) { p++; break } }; p++ } } } }
    private fun nested(sc: Scope = Scope(scope)): S = if (isOp("{")) { val pos = tok.pos; val b = bracketed(); val e = ahead(-1).pos; val l = ArrayList<S>(); reading(b, sc, fn) { statements(l) }; Block(l, pos, e) } else { val l = ArrayList<S>(); val pos = tok.pos; if (tok.k == K.END) throw Stop(ahead(-1).pos, "Something has to follow here: a statement or { }"); inside(sc) { statement(l) }; l.singleOrNull() ?: Block(l, pos) }

    private fun statement(out: MutableList<S>) {
        val o = tok; val pos = o.pos
        if (o.k == K.OP) { if (o.s == "{") { out += nested(); return }; if (o.s == ";") { next(); return }; if (o.s == "#") throw Stop(pos, "A line with # must start with it") }
        if (o.k == K.ID) when (o.s) {
            "if" -> { next(); if (word("constexpr")) {}; val sc = Scope(scope); val (d, c) = condition(sc, "if"); if (isOp(";")) problem(tok.pos, "This ; ends the if: what follows happens always. Remove it", true); val a = nested(Scope(sc)); val b = if (word("else")) nested(Scope(sc)) else null; out += If(d, c, a, b, pos); return }
            "while" -> { next(); val sc = Scope(scope); val (d, c) = condition(sc, "while"); if (d != null) throw Stop(pos, "Make the variable before the while"); loops++; val b = nested(sc); loops--; out += While(c, b, pos); return }
            "do" -> { next(); loops++; val b = nested(); loops--; if (!word("while")) throw Stop(tok.pos, "do { } needs while (…); after it"); need("("); val c = truth(expression()); need(")"); need(";"); out += DoWhile(b, c, pos); return }
            "for" -> { forLoop(out); return }
            "switch" -> { next(); need("("); val e = value(expression()); need(")"); val c = if (e.type.isCls) convert(e, Type.INT) else e; if (!c.type.int) throw Stop(pos, "switch needs a whole number, but this is ${say(e.type)}"); val l = ArrayList<Case>(); switches.addLast(l); val b = nested(); switches.removeLast(); out += Switch(cast(c, promote(c.type)), b, l, pos); return }
            "case" -> { next(); val l = switches.lastOrNull() ?: throw Stop(pos, "case belongs in a switch"); val a = constant("The value after case"); val b = if (op("...")) constant("The value after …") else a; need(":"); if (l.any { !it.default && it.from <= b && it.to >= a }) throw Stop(pos, "case $a is there twice"); val c = Case(a, b, false, pos); l += c; out += c; if (tok.k != K.END && !isId("case") && !isId("default")) statement(out); return }
            "default" -> { next(); need(":"); val l = switches.lastOrNull() ?: throw Stop(pos, "default belongs in a switch"); if (l.any { it.default }) throw Stop(pos, "default is there twice"); val c = Case(0, 0, true, pos); l += c; out += c; return }
            "break" -> { next(); if (loops == 0 && switches.isEmpty()) throw Stop(pos, "break belongs in a loop or a switch"); need(";"); out += Break(pos); return }
            "continue" -> { next(); if (loops == 0) throw Stop(pos, "continue belongs in a loop"); need(";"); out += Continue(pos); return }
            "return" -> { next(); returning(out, pos); return }
            "goto" -> { next(); val n = name("goto"); need(";"); fn!!.gotos.putIfAbsent(n.s, n.pos); out += Goto(n.s, pos); return }
            "asm", "__asm__", "__asm" -> { next(); while (word("volatile") || word("__volatile__")) {}; if (!isOp("(")) throw Stop(pos, "asm needs ( )"); val w = bracketed(); need(";"); if (w.any { it.k == K.OP && it.s == ":" } && w.dropWhile { it.s != ":" }.any { it.k == K.OP && it.s == "(" }) throw Stop(pos, "asm that uses variables is not supported"); out += AsmS(w.takeWhile { it.k == K.STR }.joinToString("") { it.s }, pos); return }
            "try" -> throw Stop(pos, "Exceptions (try) are not supported on a microcontroller"); "using" -> { using(); return }; "static_assert" -> { staticAssert(); return }
            "else" -> throw Stop(pos, "This else has no if before it. Is there a ; or } too many?"); "template" -> throw Stop(pos, "A template cannot be made inside a function")
            "public", "private", "protected" -> throw Stop(pos, "“${o.s}” belongs in a class")
        }
        if (o.k == K.ID && isOp(":", 1) && !isOp("::", 1) && o.s !in reserved) { p += 2; fn!!.gotos[o.s] = -1; out += Label(o.s, pos); return }
        if (o.k == K.ID && (o.s in declWords || isDeclaration())) { local(out); return }
        val e = expression(); if (!isOp(";") && o.k == K.ID && e.pos == o.pos && tok.k == K.ID && (e is VarE || e is FnE)) throw Stop(pos, "${o.s} is not a type, so “${o.s} ${tok.s}” makes no sense"); need(";"); if (e is FnE) throw Stop(pos, "${e.fns[0].name} is a function: write ( ) after it to call it"); if (templates.containsKey(e)) throw Stop(pos, "( ) is missing here")
        if (e is Bin && !quietly(pos) && !(e.a is Assign)) problem(pos, if (e.op == "==") "This compares and forgets the answer. To set a value, write = once" else "This calculates something and forgets it", true) else if ((e is VarE || e is Num) && !quietly(pos)) problem(pos, "This line does nothing", true)
        out += ExprS(e)
    }
    private fun isDeclaration(): Boolean { if (!typeStarts()) return false; val s = p; try { val x = find(tok.s); if (x is TypeName && isOp("(", 1) || isOp("{", 1)) return false; val q = specs(); return !q.none && (tok.k == K.ID || isOp("*") || isOp("&") || isOp("(") || isOp(";")) } catch (e: Stop) { return true } finally { p = s } }
    private fun condition(sc: Scope, what: String): Pair<S?, E> {
        if (!isOp("(")) throw Stop(tok.pos, "$what needs a condition in ( )"); next(); val pos = tok.pos; return inside(sc) { if (isDeclaration()) { val l = ArrayList<S>(); val s = specs(); val d = declarator(s.type); need("="); val v = make(s, d, l, assignment(), null); need(")"); l.single() to truth(variable(v, pos)) } else { val e = expression(); if (e is Assign && e.op.isEmpty() && !isOp(")", -1) && !quietly(pos)) problem(pos, "This sets ${(e.a as? VarE)?.v?.name ?: "the left side"} instead of comparing. To compare, write ==", true); if (e is Bin && e.a is Assign) {}; need(")", " in this condition"); null to truth(e) } }
    }
    private fun forLoop(out: MutableList<S>) {
        val pos = next().pos; need("("); val sc = Scope(scope); val init = ArrayList<S>()
        inside(sc) {
            if (isDeclaration()) { val from = p; val s = specs(); val d = declarator(s.type); if (op(":")) { val a = initial(); need(")"); each(s, d, a, sc, pos, out); return }; p = from; local(init) } else if (!op(";")) { val e = expression(); need(";"); init += ExprS(e) }
            val c = if (isOp(";")) null else truth(expression()); need(";", " in for ( ; ; )"); val st = if (isOp(")")) null else expression(); need(")", " in for ( ; ; )"); if (isOp(";") && ahead(1).k == K.OP && ahead(1).s == "{") problem(tok.pos, "This ; ends the for: what follows happens only once. Remove it", true); loops++; val b = nested(Scope(sc)); loops--; out += For(if (init.isEmpty()) null else if (init.size == 1) init[0] else Decls(init, pos), c, st, b, pos)
        }
    }
    private fun Decls(l: List<S>, pos: Int): S = Block(l, pos, -1)
    /** for (int x : list) */
    private fun each(s: Spec, d: Decl, a0: E, sc: Scope, pos: Int, out: MutableList<S>) {
        var a = a0; val before = ArrayList<S>()
        if (a is ListE && a.items.isNotEmpty()) { val ty = Type.arr(value(a.items[0].second).type.plain, a.items.size); val v = Var("(list)", ty, pos); val at = VarE(v, ty, pos); before += DeclS(v, construct(at, ty, a, pos), pos); a = at }
        val c = a.type.cls; val el: Type; val first: E; val last: (E) -> E
        if (c != null && c.method("begin") != null && c.method("end") != null) { val x = a; fun ask(n: String) = method(choose(c.method(n)!!, emptyList(), pos, n, x.type.isConst), x, emptyList(), pos)
            first = ask("begin"); if (!first.type.ptr) throw Stop(pos, "begin() of ${c.name} must give a pointer"); el = first.type.of!!; last = { ask("end") } }
        else { if (!a.type.arr) throw Stop(pos, "for (… : …) needs an array, but this is ${say(a.type)}"); el = a.type.of!!; first = AddrOf(a, Type.ptr(el)); val n = a.type.n * el.size; last = { Bin("+", it, num(n.toLong(), Type.UINT, pos), Type.ptr(el), pos) } }
        val q = Type.ptr(el); val i = Var("(place)", q, pos); val e = Var("(end)", q, pos); val iE = VarE(i, q, pos)
        val head = before + listOf(DeclS(i, construct(iE, q, first, pos), pos), DeclS(e, construct(VarE(e, q, pos), q, last(iE), pos), pos)); val l = ArrayList<S>(); make(s, d, l, Deref(iE, el), null); loops++; val b = nested(Scope(sc)); loops--; out += For(Decls(head, pos), Bin("!=", Cast(iE, Type.UINT), Cast(VarE(e, q, pos), Type.UINT), Type.BOOL, pos), Step(iE, el.size, false), Block(l + b, pos), pos)
    }
    private fun returning(out: MutableList<S>, pos: Int) {
        val f = fn!!; val r = f.ret; if (op(";")) { if (!r.void && f.synth == null) throw Stop(pos, "return needs a value here: ${f.name} gives back ${say(r)}"); out += Return(emptyList(), pos); return }
        val e = initial(); need(";"); if (r.void) { if (e.type.void) { out += ExprS(e); out += Return(emptyList(), pos); return }; throw Stop(pos, "${f.name} gives nothing back (void), so return cannot have a value. Change void to a type, or remove the value") }
        if (r.ref) { if (e is VarE && !e.v.global && !e.v.static && !e.v.type.ref) problem(pos, "${e.v.name} is gone when ${f.name} ends, so it cannot be given back as a reference", true); out += Return(listOf(bind(e, r, "${f.name} must give back")), pos); return }
        if (r.big) { val at = Deref(VarE(f.retVar!!, Type.ptr(r), pos), r); out += Return(construct(at, r.plain, e, pos), pos); return }
        val v = value(e); if (v is AddrOf && v.a is VarE && !v.a.v.global && !v.a.v.static && v.a.v !in f.params) problem(pos, "${v.a.v.name} is gone when ${f.name} ends, so a pointer to it is of no use. Make it static, or fill an array that is handed over", true); out += Return(listOf(convert(e, r.plain, "${f.name} must give back")), pos)
    }
    private fun local(out: MutableList<S>) {
        val s = specs(); if (isOp(";")) { next(); return }
        do { val d = declarator(s.type); val n = d.name ?: throw noName(); attributes(s)
            if (s.typedef) { scope.names[n.s] = TypeName(d.type); continue }; if (d.type.fn) { if (isOp("{")) throw Stop(n.pos, "The function ${n.s} starts inside ${fn!!.name}. A } is missing before it"); val l = root.names[n.s]; if (l == null) { val keep = scope; scope = root; try { function(s, d, null, Access.PUBLIC) } finally { scope = keep } } else need(";"); return }
            val a = if (isOp("(")) args() else null; val from = if (a != null) null else if (op("=")) initial() else if (isOp("{")) list() else null; make(s, d, out, from, a)
        } while (op(",")); need(";")
    }
    private fun make(s: Spec, d: Decl, out: MutableList<S>, from: E?, args: List<E>?): Var {
        val n = d.name!!; val old = scope.names[n.s] ?: scope.up?.takeIf { it.fn != null && it.up?.fn == null && scope.fn == null && false }?.names?.get(n.s); if (old != null) throw Stop(n.pos, "${n.s} already exists here" + ((old as? Var)?.let { " (line ${lineOf(it.pos)})" } ?: "")); val v = Var(n.s, d.type, n.pos); if (d.type.void) throw Stop(n.pos, "A variable cannot be void"); if (d.type.isCls && !d.type.cls!!.done) throw Stop(n.pos, "${d.type.cls.name} is announced but not described yet"); auto(v, from); v.type = fixed(v.type, from)
        if (s.extern) { val g = root.names[n.s] as? Var ?: throw Stop(n.pos, "There is no global variable called ${n.s}"); scope.names[n.s] = g; return g }
        if (s.static || s.flash) { v.static = true; v.label = "${fn!!.name}.${n.s}@${serial++}"; v.global = true; v.flash = s.flash; scope.names[n.s] = v; val k = startup.size; define(v, from, n.pos, args); if (startup.size > k) { val l = startup.subList(k, startup.size).toList(); while (startup.size > k) startup.removeAt(k); val g = Var("(made)", Type.BOOL, n.pos).also { it.global = true; it.used = true; it.label = v.label + ".made"; it.data = Data(it.label, ByteArray(1), false) }; globals += g; out += StaticS(v, g, l.map { it.second }, n.pos) }; return v }
        if (from != null && from !is ListE && v.type.isConst && v.type.num && !v.type.vol) v.value = value(convert(from, v.type.plain)) as? Num; val at = VarE(v, if (v.type.ref) v.type else if (v.type.arr) v.type else v.type.plain, n.pos); val make = construct(at, v.type, from, n.pos, args); scope.names[n.s] = v; out += DeclS(v, make, n.pos); if (v.type.isCls) destroy(at, v.type); return v
    }

    fun undefined(f: Fn): Stop = Stop(f.pos, "${f.full} is announced but never written")
    private companion object { val typeWords = setOf("void", "bool", "char", "int", "float", "double", "auto", "long", "short", "signed", "unsigned", "const", "volatile", "struct", "class", "union", "enum", "decltype", "typeof", "__typeof__", "typename", "constexpr"); val declWords = setOf("static", "extern", "const", "constexpr", "typedef", "struct", "class", "union", "enum", "volatile", "register", "auto", "typename") }
}
