package bench.firmware

// ---- Types ----
internal enum class TK { VOID, BOOL, CHAR, SCHAR, UCHAR, SHORT, USHORT, INT, UINT, LONG, ULONG, LLONG, ULLONG, FLOAT, DOUBLE, NULL, PTR, REF, ARR, FUN, CLS, ENUM, AUTO }

internal data class Type(val k: TK, val of: Type? = null, val n: Int = 0, val cls: Cls? = null, val en: EnumT? = null, val params: List<Type> = emptyList(), val va: Boolean = false, val const: Boolean = false, val vol: Boolean = false) {
    val size: Int get() = when (k) { TK.VOID, TK.FUN, TK.AUTO -> 1; TK.BOOL, TK.CHAR, TK.SCHAR, TK.UCHAR -> 1; TK.SHORT, TK.USHORT, TK.INT, TK.UINT, TK.PTR, TK.REF, TK.NULL -> 2; TK.LONG, TK.ULONG, TK.FLOAT, TK.DOUBLE -> 4; TK.LLONG, TK.ULLONG -> 8; TK.ARR -> of!!.size * maxOf(n, 0); TK.CLS -> maxOf(cls!!.size, 1); TK.ENUM -> en!!.base.size }
    val int get() = k in TK.BOOL..TK.ULLONG || k == TK.ENUM
    val float get() = k == TK.FLOAT || k == TK.DOUBLE
    val num get() = int || float
    val ptr get() = k == TK.PTR; val arr get() = k == TK.ARR; val ref get() = k == TK.REF; val isCls get() = k == TK.CLS; val fn get() = k == TK.FUN; val void get() = k == TK.VOID
    val scalar get() = num || ptr || k == TK.NULL
    val signed: Boolean get() = when (k) { TK.CHAR, TK.SCHAR, TK.SHORT, TK.INT, TK.LONG, TK.LLONG, TK.FLOAT, TK.DOUBLE -> true; TK.ENUM -> en!!.base.signed; else -> false }
    /** Kept in memory rather than in registers, and handed over by address. */
    val big get() = k == TK.CLS || k == TK.LLONG || k == TK.ULLONG
    val plain get() = if (const || vol) copy(const = false, vol = false) else this
    fun q(c: Boolean, v: Boolean): Type = if ((!c || const) && (!v || vol)) this else if (k == TK.ARR) copy(of = of!!.q(c, v)) else if (k == TK.REF || k == TK.FUN) this else copy(const = const || c, vol = vol || v)
    val isConst: Boolean get() = if (k == TK.ARR) of!!.isConst else const
    val isVol: Boolean get() = if (k == TK.ARR) of!!.isVol else vol
    fun same(o: Type): Boolean = k == o.k && when (k) { TK.PTR, TK.REF -> of!!.isConst == o.of!!.isConst && of.same(o.of); TK.ARR -> n == o.n && of!!.same(o.of!!); TK.CLS -> cls === o.cls; TK.ENUM -> en === o.en; TK.FUN -> of!!.same(o.of!!) && params.size == o.params.size && va == o.va && params.indices.all { params[it].same(o.params[it]) }; else -> true }
    override fun toString(): String = (if (const) "const " else "") + (if (vol) "volatile " else "") + when (k) { TK.VOID -> "void"; TK.BOOL -> "bool"; TK.CHAR -> "char"; TK.SCHAR -> "signed char"; TK.UCHAR -> "unsigned char"; TK.SHORT -> "short"; TK.USHORT -> "unsigned short"; TK.INT -> "int"; TK.UINT -> "unsigned int"; TK.LONG -> "long"; TK.ULONG -> "unsigned long"; TK.LLONG -> "long long"; TK.ULLONG -> "unsigned long long"; TK.FLOAT -> "float"; TK.DOUBLE -> "double"; TK.NULL -> "nullptr"
        TK.PTR -> if (of!!.fn) "${of.of} (*)(${of.params.joinToString()})" else "$of*"; TK.REF -> "$of&"; TK.ARR -> "$of[${if (n < 0) "" else n}]"; TK.FUN -> "$of(${params.joinToString()})"; TK.CLS -> cls!!.name; TK.ENUM -> en!!.name; TK.AUTO -> "auto" }

    companion object {
        val VOID = Type(TK.VOID); val BOOL = Type(TK.BOOL); val CHAR = Type(TK.CHAR); val SCHAR = Type(TK.SCHAR); val UCHAR = Type(TK.UCHAR); val SHORT = Type(TK.SHORT); val USHORT = Type(TK.USHORT); val INT = Type(TK.INT); val UINT = Type(TK.UINT); val LONG = Type(TK.LONG); val ULONG = Type(TK.ULONG); val LLONG = Type(TK.LLONG); val ULLONG = Type(TK.ULLONG); val FLOAT = Type(TK.FLOAT); val DOUBLE = Type(TK.DOUBLE); val NULL = Type(TK.NULL); val AUTO = Type(TK.AUTO)
        fun ptr(t: Type) = Type(TK.PTR, t)
            fun ref(t: Type) = Type(TK.REF, t)
            fun arr(t: Type, n: Int) = Type(TK.ARR, t, n)
            fun cls(c: Cls) = Type(TK.CLS, cls = c)
    }
}
internal class EnumT(val name: String, val base: Type, val strict: Boolean) { var names: Cls? = null }

internal enum class Access { PUBLIC, PROTECTED, PRIVATE }
internal class Field(val name: String, val type: Type, val off: Int, val access: Access, val bits: Int = 0, val shift: Int = 0, val init: List<Tok>? = null, val pos: Int = 0)
internal class Cls(val name: String, val union: Boolean, val pos: Int) {
    var base: Cls? = null; var baseOff = 0; var done = false; var size = 0; var opened: Scope? = null
    val fields = ArrayList<Field>(); val methods = LinkedHashMap<String, ArrayList<Fn>>(); val scope = HashMap<String, Any>(); val friends = HashSet<String>(); val access = HashMap<String, Access>(); val taken = ArrayList<String>()
    val vtable = ArrayList<Fn>(); var hasV = false; var dtor: Fn? = null; val ctors = ArrayList<Fn>(); var asm = "" 
    fun isA(o: Cls): Boolean = this === o || base?.isA(o) == true
    fun offTo(o: Cls): Int { var c: Cls = this; var n = 0; while (c !== o) { n += c.baseOff; c = c.base!! }; return n }
    fun field(n: String): Pair<Field, Cls>? = fields.firstOrNull { it.name == n }?.let { it to this } ?: base?.field(n)
    fun method(n: String): List<Fn>? = methods[n] ?: base?.method(n)
    fun find(n: String): Any? = scope[n] ?: base?.find(n)
    val abstract get() = vtable.firstOrNull { it.pure }
    /** Copying the bytes is a correct copy. */
    val flat: Boolean get() = !hasV && dtor?.trivial != false && ctors.none { it.copies && !it.made } && methods["operator="]?.none { !it.made } != false && (base?.flat != false) && fields.all { f -> f.type.let { t -> var u = t; while (u.arr) u = u.of!!; !u.isCls || u.cls!!.flat } }
}

/** A function or method. Its body stays a list of words until it is needed. */
internal class Fn(val name: String, var type: Type, val pos: Int) {
    var cls: Cls? = null; var static = false; var virtual = false; var pure = false; var const = false; var access = Access.PUBLIC; var made = false; var trivial = false; var deleted = false; var explicit = false; var isCtor = false; var isDtor = false; var interrupt = -1; var needs: String? = null; var nested = false; var naked = false; var internal = false
    var names = listOf<String?>(); var defaults = listOf<List<Tok>?>(); var body: List<Tok>? = null; var inits: List<Tok>? = null; var scope: Scope? = null; var used = false; var label = name; var slot = -1; var asmText: String? = null; var noReturn = false
    var tree: S? = null; var params = listOf<Var>(); var thisVar: Var? = null; var retVar: Var? = null; var checked = false; var synth: ((Fn) -> S)? = null; var bodyPos = pos; val gotos = HashMap<String, Int>()
    /** Not a function yet but the recipe for some: template <class T> … */
    var pattern: Template? = null; var recipe: Template? = null
    val ret get() = type.of!!
    val defined get() = body != null || asmText != null || synth != null
    val copies get() = isCtor && type.params.isNotEmpty() && type.params[0].let { it.ref && it.of!!.isCls && it.of.cls === cls } && defaults.drop(1).all { it != null }
    val full get() = (cls?.let { it.name + "::" } ?: "") + name
    val minArgs get() = defaults.indexOfFirst { it != null }.let { if (it < 0) type.params.size else it }
}
internal class Template(val name: String, val params: List<TParam>, val body: List<Tok>, val scope: Scope, val isClass: Boolean, val pos: Int) { var fn: Fn? = null; val made = HashMap<String, Any>(); val outside = ArrayList<Pair<List<TParam>, List<Tok>>>() }
internal class TParam(val name: String, val type: Type?, val default: List<Tok>?)
internal class EnumC(val type: Type, val value: Long)
internal class TypeName(val type: Type)
internal class Space(val name: String) { val scope = Scope(null, space = this) }

internal class Var(val name: String, var type: Type, val pos: Int) {
    var label = ""; var global = false; var flash = false; var init: E? = null; var taken = false; var value: E? = null; var used = false; var extern = false; var data: Data? = null; var reg = false; var static = false; var file = -1; var byRef = false; var read = false; var noinit = false; var kept = false
}
/** The bytes of a variable that is there from the start; addresses are filled in by the assembler. */
internal class Data(val label: String, val bytes: ByteArray, val flash: Boolean) { val refs = ArrayList<Triple<Int, String, Int>>(); var zero = false }

internal class Scope(val up: Scope?, val cls: Cls? = null, val fn: Fn? = null, val space: Space? = null, val names: HashMap<String, Any> = HashMap()) { val tags = HashMap<String, Any>(); val using = ArrayList<Space>() }

// ---- Expressions ----
internal sealed class E(val type: Type, val lv: Boolean, val pos: Int)
internal class Num(type: Type, val v: Long, pos: Int, val f: Double = 0.0) : E(type, false, pos)
internal class Str(val text: String, pos: Int) : E(Type.arr(Type(TK.CHAR, const = true), text.length + 1), true, pos)
internal class VarE(val v: Var, type: Type, pos: Int) : E(type, true, pos)
internal class FnE(val fns: List<Fn>, val self: E?, pos: Int, val virtual: Boolean = true) : E(fns[0].type, false, pos)
internal class Un(val op: Char, val a: E, type: Type) : E(type, false, a.pos)                  // - ~ !
internal class Deref(val a: E, type: Type) : E(type, true, a.pos)
internal class AddrOf(val a: E, type: Type) : E(type, false, a.pos)
internal class Step(val a: E, val by: Int, val post: Boolean) : E(a.type.plain, !post, a.pos)
internal class Bin(val op: String, val a: E, val b: E, type: Type, pos: Int) : E(type, false, pos)
/** [op] is empty for a plain assignment; otherwise the sum is done in [mid]. */
internal class Assign(val op: String, val a: E, val b: E, val mid: Type, pos: Int) : E(a.type, true, pos)
internal class Cond(val c: E, val a: E, val b: E, type: Type, lv: Boolean) : E(type, lv, c.pos)
internal class Cast(val a: E, type: Type) : E(type, false, a.pos)
internal class Call(val fn: Fn?, val via: E?, val self: E?, val args: List<E>, val virtual: Boolean, type: Type, pos: Int) : E(type, false, pos)
internal class MemberE(val a: E, val f: Field, type: Type) : E(type, a.lv, a.pos)
internal class Comma(val a: E, val b: E) : E(b.type, b.lv, a.pos)
/** An object without a name: made in the frame, taken away at the end of the statement. */
internal class Temp(val c: Type, val make: (E) -> List<E>, pos: Int) : E(c, true, pos)
/** The place where something is being made; used in the steps of an initialisation. */
internal class Place(val key: Any, type: Type, pos: Int) : E(type, true, pos)
internal class Seq(val steps: List<E>, val last: E) : E(last.type, last.lv, last.pos)
internal class ListE(val items: List<Pair<String?, E>>, pos: Int) : E(Type.VOID, false, pos)
internal class Copy(val to: E, val from: E) : E(Type.VOID, false, to.pos)
internal class Zero(val to: E) : E(Type.VOID, false, to.pos)
internal class NewE(val c: Type, val count: E?, val make: (E) -> List<E>, pos: Int) : E(Type.ptr(c), false, pos)
internal class Delete(val a: E, val array: Boolean) : E(Type.VOID, false, a.pos)
internal class LambdaE(val fn: Fn, pos: Int) : E(Type.ptr(fn.type), false, pos)
internal class Loop(val each: (E) -> List<E>, val arr: E, val back: Boolean = false) : E(Type.VOID, false, arr.pos)       // the same steps for every element of an array

// ---- Statements ----
internal sealed class S(val pos: Int)
internal class Block(val l: List<S>, pos: Int, val end: Int = pos) : S(pos)
internal class ExprS(val e: E) : S(e.pos)
internal class DeclS(val v: Var, val make: List<E>, pos: Int) : S(pos)
internal class StaticS(val v: Var, val guard: Var, val make: List<E>, pos: Int) : S(pos)
internal class If(val decl: S?, val c: E, val a: S, val b: S?, pos: Int) : S(pos)
internal class While(val c: E, val body: S, pos: Int) : S(pos)
internal class DoWhile(val body: S, val c: E, pos: Int) : S(pos)
internal class For(val init: S?, val c: E?, val step: E?, val body: S, pos: Int) : S(pos)
internal class Switch(val c: E, val body: S, val cases: List<Case>, pos: Int) : S(pos)
internal class Case(val from: Long, val to: Long, val default: Boolean, pos: Int) : S(pos)
internal class Break(pos: Int) : S(pos)
internal class Continue(pos: Int) : S(pos)
internal class Return(val e: List<E>, pos: Int) : S(pos)
internal class Goto(val name: String, pos: Int) : S(pos)
internal class Label(val name: String, pos: Int) : S(pos)
internal class AsmS(val text: String, pos: Int) : S(pos)
