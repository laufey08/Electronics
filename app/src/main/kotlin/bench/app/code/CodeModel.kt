package bench.app.code

import androidx.compose.runtime.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import bench.app.board.LiveBench
import bench.app.editor.EditorModel
import bench.firmware.*
import bench.firmware.Target
import bench.model.*
import bench.sim.Chips
import bench.sim.Names
import kotlinx.coroutines.*

enum class CodeTab(val label: String) { CODE("Code"), SERIAL("Serial"), CHIP("Inside") }

/** The programs of a project's microcontrollers: writing, checking, uploading, stopping at a line. */
@Stable class CodeModel(private val m: EditorModel) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    /** Whether the panel shows code; otherwise it shows results or instruments. */ var open by mutableStateOf(false)
    var tab by mutableStateOf(CodeTab.CODE)
    private var chosen by mutableStateOf<PartId?>(null)
    /** Every part on the main sheet that runs programs. */
    val parts by derivedStateOf { m.project.circuit.parts.values.filter { p -> p.sheet == Sheet.ROOT && target(p) != null }.sortedBy { it.refDes } }
    val part by derivedStateOf { parts.firstOrNull { it.id == chosen } ?: parts.firstOrNull() }
    fun definition(p: Part) = m.lib.of(m.project.circuit, p)
    fun target(p: Part): Target? = definition(p)?.let { Chips.target(it, p) }
    fun firmware(id: PartId) = m.project.firmware.firstOrNull { it.part == id }
    /** The files of a chip. A new one starts with an empty sketch, and one that came as a HEX file has none. */
    fun files(id: PartId) = firmware(id)?.files ?: listOf(CodeFile("sketch.ino", Sample.EMPTY))

    // ---- Writing ----
    var file by mutableStateOf(""); private set
    var value by mutableStateOf(TextFieldValue()); private set
    /** What the project holds of the open file. */ private var kept: Triple<PartId, String, String>? = null; private var later: Job? = null
    var find by mutableStateOf<String?>(null)
    /** A line to bring into view; the number makes each wish a new one. */ var look by mutableStateOf<Pair<Int, Int>?>(null)

    fun show(id: PartId? = null, t: CodeTab? = null) { keep(); if (id != null) chosen = id else m.selectedParts.firstOrNull { s -> parts.any { it.id == s.id } }?.let { chosen = it.id }; if (t != null) tab = t; open = true; refresh() }
    fun open(name: String) { if (name != file) { keep(); file = name; refresh() } }
    /** Takes over what the project holds, for instance after Undo. What is being typed stays. */
    fun refresh() { val p = part?.id ?: return; val all = files(p); val f = all.firstOrNull { it.name == file } ?: all.firstOrNull(); if (f == null) { kept = null; value = TextFieldValue(); return }; file = f.name
        val now = Triple(p, f.name, f.text); if (now == kept) return; val other = kept?.first != p; val same = !other && kept?.second == f.name; kept = now; if (value.text != f.text) value = TextFieldValue(f.text, TextRange(if (same) value.selection.start.coerceAtMost(f.text.length) else 0)); if (other) { problems = emptyList(); says = null } }
    fun type(v: TextFieldValue) { val old = value.text; if (v.text.length > Firmware.LONGEST) return
        val h = if (v.selection.collapsed && v.text != old) Typing.help(old, v.text, v.selection.start) else null; value = if (h != null) TextFieldValue(h.first, TextRange(h.second)) else v
        if (value.text != old) { shift(old, value.text); if (later == null) since = System.nanoTime(); later?.cancel(); /* At a pause, or after two seconds of typing without one. */ later = scope.launch { delay((2000 - (System.nanoTime() - since) / 1_000_000).coerceIn(0, 800)); keep() } } }
    private var since = 0L
    /** Puts text in at the cursor. */
    fun insert(s: String) { val v = value; type(TextFieldValue(v.text.replaceRange(v.selection.min, v.selection.max, s), TextRange(v.selection.min + s.length))) }
    fun comment() { val v = value; val (t, a, b) = Typing.comment(v.text, v.selection.min, v.selection.max); type(TextFieldValue(t, if (v.selection.collapsed) TextRange((v.selection.start + t.length - v.text.length).coerceIn(a, b)) else TextRange(a, b))) }
    /** Writes what was typed into the project. */
    fun keep() { later?.cancel(); later = null; val (p, n, was) = kept ?: return; val now = value.text; if (now == was || p !in m.project.circuit.parts) return; kept = Triple(p, n, now); m.edit("Edit code") { q -> q.program(p) { f -> f.with(n, now) } } }
    private fun Project.program(id: PartId, f: (Firmware) -> Firmware): Project { val was = firmware.firstOrNull { it.part == id } ?: Firmware(id, "sketch.ino", "", Sample.EMPTY); return copy(firmware = firmware.filter { it.part != id } + f(was)) }
    private fun Firmware.with(n: String, t: String) = if (n == name && source != null) copy(source = t) else copy(more = more.map { if (it.name == n) it.copy(text = t) else it })

    // ---- Files ----
    /** What is wrong with a name for a file, or null. */
    fun wrong(n: String, id: PartId) = when { !n.matches(Firmware.NAME) || n.substringAfterLast('.') == "ino" -> "Use letters and digits, and end with .h or .cpp"; files(id).any { it.name.equals(n, true) } -> "There is already a file with this name"; files(id).size >= Firmware.MOST -> "That is the most files a program can have"; else -> null }
    fun add(n: String, text: String = "") { val p = part?.id ?: return; keep(); m.edit("New file") { q -> q.program(p) { it.copy(more = it.more + CodeFile(n, text)) } }; file = n; refresh() }
    fun rename(n: String) { val p = part?.id ?: return; keep(); val old = file; m.edit("Rename file") { q -> q.program(p) { f -> f.copy(more = f.more.map { if (it.name == old) it.copy(name = n) else it }) } }; file = n; refresh() }
    fun remove() { val p = part?.id ?: return; keep(); val old = file; m.edit("Delete file") { q -> q.program(p) { f -> f.copy(more = f.more.filter { it.name != old }) } }; file = ""; refresh() }
    val main get() = part?.let { p -> firmware(p.id)?.let { it.source != null && it.name == file } ?: true } ?: true
    /** Begins again with this text, which Undo takes back. */
    fun start(name: String, text: String) { val p = part?.id ?: return; keep(); m.edit("Open $name") { q -> q.program(p) { it.copy(name = "$name.ino", source = text, more = emptyList()) } }; lines.remove(p); file = ""; kept = null; refresh(); tab = CodeTab.CODE }
    /** A file from elsewhere: a sketch, a file for one, or a finished program. */
    fun import(name: String, bytes: ByteArray) { val p = part ?: return; val t = target(p) ?: return; val text = bytes.decodeToString().removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n'); val n = name.substringAfterLast('/')
        try { if (n.endsWith(".hex", true) || text.startsWith(":")) { val hex = IntelHex.write(IntelHex.read(text, t.chip.flash)); keep(); m.edit("Upload $n") { q -> q.copy(firmware = q.firmware.filter { it.part != p.id } + Firmware(p.id, n.take(100), hex)) }; images.remove(p.id); lines.remove(p.id); kept = null; problems = emptyList(); refresh(); says = "$n is on the chip now." }
            else if (text.length > Firmware.LONGEST || '\u0000' in text) m.message = "This is not a program that can be read here"
            else if (n.substringAfterLast('.', "ino") in setOf("ino", "pde", "txt")) start(n.substringBeforeLast('.').filter { it.isLetterOrDigit() || it in "_-" }.take(40).ifEmpty { "sketch" }, text)
            else wrong(n, p.id)?.let { m.message = it } ?: add(n, text)
        } catch (e: IllegalArgumentException) { m.message = e.message } }

    // ---- Checking and uploading ----
    var problems by mutableStateOf<List<Problem>>(emptyList()); private set
    /** How the last check or upload went. */ var says by mutableStateOf<String?>(null); private set
    var busy by mutableStateOf(false); private set
    /** The finished program of each chip, with what is known about its lines and variables, and the text it belongs to. */
    private val images = mutableStateMapOf<PartId, Pair<Int, Image>>()
    fun image(id: PartId): Image? { val f = firmware(id) ?: return null; return images[id]?.takeIf { it.first == f.made }?.second }
    private suspend fun build(p: Part): Build? { val t = target(p) ?: return null; val all = files(p.id).map { Source(it.name, it.text) }; if (all.isEmpty()) return null; busy = true
        try { return withContext(Dispatchers.Default) { Compiler.build(t, all) } } catch (e: StackOverflowError) { return Build(null, listOf(Problem(all[0].name, 1, "The program is nested too deeply"))) } finally { busy = false } }
    fun check() { val p = part ?: return; if (busy) return; keep(); says = null; scope.launch { val b = build(p) ?: return@launch; report(b, p, "No mistakes. ") } }
    /** Compiles, puts the program on the chip and switches the circuit on. */
    fun upload(live: LiveBench) { val p = part ?: return; if (busy) return; keep(); says = null; scope.launch { val made = files(p.id).hashCode(); val b = build(p) ?: return@launch; report(b, p, "Uploaded. "); val i = b.image ?: return@launch
        images[p.id] = made to i; lines[p.id]?.let { l -> lines[p.id] = l.mapNotNullTo(HashSet()) { (f, n) -> i.stop(f, n)?.let { f to it.third } } }; m.edit("Upload") { q -> q.program(p.id) { it.copy(hex = i.hex, made = made) } }; if (live.stopped.isNotEmpty()) live.tell(Chips.go(p.refDes)); if (!live.on) live.power() else if (live.paused) live.pause() } }
    private fun report(b: Build, p: Part, good: String) { problems = b.problems; val i = b.image; val c = target(p)!!.chip
        says = if (i != null) good + "${i.flash.size} of ${c.flash} bytes flash (${share(i.flash.size, c.flash)}), ${i.ram} of ${c.ram} bytes memory (${share(i.ram, c.ram)})." else null
        b.problems.firstOrNull { !it.warning }?.let { go(it.file, it.line) } }
    private fun share(a: Int, b: Int) = if (a * 100 < b && a > 0) "under 1%" else "${a * 100 / b}%"
    /** After a project was opened again: finds out about lines and variables of what is on the chip. */
    suspend fun learn(id: PartId) { val f = firmware(id) ?: return; if (f.stale || f.source == null || f.hex.isBlank() || image(id) != null) return; val p = m.project.circuit.parts[id] ?: return; build(p)?.image?.takeIf { it.hex == f.hex }?.let { images[id] = f.made!! to it } }
    fun go(f: String, line: Int) { if (files(part?.id ?: return).any { it.name == f }) { tab = CodeTab.CODE; open(f); value = value.copy(selection = TextRange(Typing.start(value.text, line))); look = line to (look?.second ?: 0) + 1 } }

    // ---- Stopping at a line ----
    private val lines = mutableStateMapOf<PartId, Set<Pair<String, Int>>>()
    fun marks(id: PartId, f: String) = lines[id].orEmpty().filter { it.first == f }.mapTo(HashSet()) { it.second }
    /** Sets or removes a breakpoint, on the next line that does something. */
    fun mark(line: Int) { val p = part?.id ?: return; val l = lines[p].orEmpty(); val at = file to line; lines[p] = if (at in l) l - at else { val i = image(p); val to = if (i != null && firmware(p)?.stale == false) i.stop(file, line)?.third else line; if (to == null) { m.message = "After this line nothing happens any more"; return }; l + (file to to) } }
    /** Breakpoints stay with their lines while text above them changes. */
    private fun shift(old: String, new: String) { val p = part?.id ?: return; val l = lines[p] ?: return; val by = new.count { it == '\n' } - old.count { it == '\n' }; if (by == 0) return; var i = 0; while (i < minOf(old.length, new.length) && old[i] == new[i]) i++
        val from = Typing.line(old, i); lines[p] = l.mapTo(HashSet()) { (f, n) -> if (f == file && (n > from || n == from && i == Typing.start(old, n))) f to maxOf(from, n + by) else f to n } }
    private fun stops(id: PartId): List<Int> { val i = image(id) ?: return emptyList(); return lines[id].orEmpty().mapNotNull { (f, n) -> i.stop(f, n)?.first }.distinct().sorted() }
    /** The breakpoints of all chips, as orders. */
    val breaks: List<String> by derivedStateOf { parts.filter { it.id in lines }.map { Chips.breaks(it.refDes, stops(it.id)) } }
    /** The line at which the chip stands still. */
    fun standing(p: Part, live: LiveBench): Pair<String, Int>? = live.stopped[Names.element(p.refDes)]?.let { image(p.id)?.where(it) }
    fun goOn(p: Part, live: LiveBench) = live.tell(Chips.breaks(p.refDes, stops(p.id)), Chips.go(p.refDes))
    /** Runs until the next line begins. */
    fun step(p: Part, live: LiveBench) { val i = image(p.id) ?: return; live.tell(Chips.breaks(p.refDes, i.stops.map { it.first }, step = true)) }
}
