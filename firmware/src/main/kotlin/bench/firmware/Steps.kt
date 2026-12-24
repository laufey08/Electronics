package bench.firmware

/** The program as simple steps on values without a home; [Registers] gives them one. */
internal sealed class Opd
internal class V(val id: Int, val size: Int) : Opd() { var reg = -1; var weight = 0.0; var crosses = false; var high = false; var fixed = false; var hint = -1; val same = ArrayList<V>(); var home: Slot? = null; override fun toString() = "v$id:$size" }
/** A number, or the address of something plus [n]; [fn] marks the address of a function. */
internal class C(val n: Long, val sym: String? = null, val fn: Boolean = false) : Opd() { override fun toString() = (sym ?: "") + n
    fun byte(i: Int): Int = (n shr (8 * i)).toInt() and 255 }
/** Room in the frame of a function; [incoming] counts from the values that the caller left on the stack. */
internal class Slot(val off: Int, val size: Int, val incoming: Boolean = false)
internal class Mem(val base: V? = null, val slot: Slot? = null, val sym: String? = null, val off: Int = 0, val flash: Boolean = false, val vol: Boolean = false) { fun plus(n: Int) = Mem(base, slot, sym, off + n, flash, vol)
    fun q(v: Boolean) = if (v == vol) this else Mem(base, slot, sym, off, flash, v)
    val fixed get() = base == null && slot == null && sym == null }
internal enum class Op { MOV, SEXT, ZEXT, ADD, SUB, AND, OR, XOR, MUL, MULU8, SHL, SHR, SAR, NEG, COM, LD, ST, LEA, SET, BRANCH, TEST, JUMP, CALL, PUSH, POP, RET, ENTRY, ASM, SBI, CBI }
internal enum class CC { EQ, NE, LT, GE, LTU, GEU; val not get() = when (this) { EQ -> NE; NE -> EQ; LT -> GE; GE -> LT; LTU -> GEU; GEU -> LTU } }
internal class I(val op: Op, var d: V? = null, var a: Opd? = null, var b: Opd? = null, var mem: Mem? = null, val cc: CC? = null, val to: Blk? = null, var args: List<Opd> = emptyList(), val text: String = "", val n: Int = 0, val pos: Int = 0) {
    inline fun uses(f: (V) -> Unit) { (a as? V)?.let(f); (b as? V)?.let(f); mem?.base?.let(f); if (op != Op.ENTRY) for (x in args) (x as? V)?.let(f) }
    inline fun defs(f: (V) -> Unit) { d?.let(f); if (op == Op.ENTRY) for (x in args) (x as? V)?.let(f) }
    val pure get() = op in Op.MOV..Op.COM || (op == Op.LD && !mem!!.vol) || op == Op.LEA || op == Op.SET
    override fun toString() = "$op ${d ?: ""} ${a ?: ""} ${b ?: ""} ${mem?.let { "[${it.base ?: ""}${it.slot?.off ?: ""}${it.sym ?: ""}+${it.off}]" } ?: ""} ${cc ?: ""} ${to?.let { "B${it.id}" } ?: ""} $args $text"
}
internal class Blk(val id: Int) { val l = ArrayList<I>(); var depth = 0; var live = java.util.BitSet(); val next: List<Blk> get() = l.takeLast(2).mapNotNull { if (it.op == Op.JUMP || it.op == Op.BRANCH || it.op == Op.TEST) it.to else null } }
internal class Routine(val fn: Fn?, val label: String) { val blocks = ArrayList<Blk>(); var frame = 0; var count = 0; var calls = false; val order = ArrayList<Blk>(); var interrupt = false; var nested = false; var naked = false; var endless = false; var stackArgs = 0 }
