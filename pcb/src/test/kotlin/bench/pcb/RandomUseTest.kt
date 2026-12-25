package bench.pcb

import bench.board.*
import bench.library.PartLibrary
import bench.model.*
import bench.schematic.*
import java.io.*
import kotlin.random.Random
import kotlin.test.*

/** Somebody who presses everything, in all three views, for a long time. Nothing may crash, no project may become unreadable, and undo must bring back what was. BENCH_USE=2000 makes it longer. */
class RandomUseTest {
    private val lib = PartLibrary.bundled(); private val ed = Editor(lib); private val bb = BoardEditor(lib); private val pcb = BoardEdit(lib); private val alike = Similar(lib)
    private fun <T> Random.of(l: Collection<T>): T? = if (l.isEmpty()) null else l.elementAt(nextInt(l.size))

    private inner class User(seed: Int, var p: Project) { val r = Random(seed); var clip: Project? = null; var did = ""
        fun pt() = Pt(r.nextInt(-40, 60), r.nextInt(-30, 40))
            fun nm() = Nm(mm(r.nextInt(-60, 60) + r.nextInt(10) / 10.0), mm(r.nextInt(-50, 50) + r.nextInt(10) / 10.0))
            val sheet get() = r.of(p.circuit.sheets.keys)!!
        fun items(): Set<Item> { val s = p.schematic; val all = s.symbols.map { Item.Sym(it.part, it.unit) } + s.wires.map { Item.W(it.id) } + s.labels.map { Item.L(it.id) } + s.directives.map { Item.D(it.id) } + s.buses.map { Item.B(it.id) }; return if (all.isEmpty()) emptySet() else List(1 + r.nextInt(if (r.nextInt(6) == 0) 40 else 3)) { r.of(all)!! }.toSet() }
        fun part() = r.of(p.circuit.parts.keys)
            fun parts() = List(1 + r.nextInt(4)) { part() }.filterNotNull().toSet()
            fun track() = r.of(p.pcb.tracks)
        fun hole(): Hole? { val b = r.of(p.breadboard.boards) ?: return null; return Hole(b.id, r.of(listOf("a", "c", "e", "f", "h", "j", "T+", "T-", "B+", "B-"))!!, 1 + r.nextInt(b.type.columns)) }
        fun jumper() = r.of(p.breadboard.jumpers)
            fun things() = p.breadboard.parts.map { it.part }
        val acts: List<Pair<String, () -> Project?>> = listOf(
            "place" to { ed.place(p, r.of(lib.parts.values)!!.id, Placement(pt(), r.nextInt(4), r.nextBoolean()), sheet).first }, "place" to { ed.place(p, PartDefId(r.of(listOf("resistor", "capacitor", "1N4148", "vsource", "switch", "potentiometer"))!!), Placement(pt(), r.nextInt(4)), sheet).first },
            "wire" to { val s = sheet; val pins = pinPositions(p.circuit, p.schematic, lib, s).map { it.second }; val a = r.of(pins) ?: pt(); val b = r.of(pins) ?: pt(); ed.tidy(ed.wire(p, ed.around(p, ed.route(a, b, r.nextBoolean()), s), s), s) }, "bus" to { val a = pt(); ed.bus(p, listOf(a, Pt(a.x + 9, a.y)), sheet) },
            "label" to { ed.label(p, pt(), r.of(listOf("out", "in", "A[0..3]", "é", "0", "V+", "x y"))!!, r.of(LabelKind.entries)!!, sheet) }, "rename label" to { r.of(p.schematic.labels)?.let { ed.renameLabel(p, it.id, "n${r.nextInt(5)}") } }, "directive" to { ed.directive(p, pt(), r.of(listOf(".tran 1m", ".param a=2", "note", ".model X D(IS=1f)"))!!, sheet) },
            "sheet" to { if (p.circuit.sheets.size < 4) ed.addSheet(p, "Part ${r.nextInt(9)}").first else null }, "value" to { part()?.let { id -> lib.of(p.circuit, p.circuit.parts.getValue(id))?.fields?.let { r.of(it) }?.let { f -> ed.setValue(p, id, f.key, r.of(listOf("1k", "", "4.7u", "-3", "1e30", "{a}", "abc", "0", "100"))!!) } } },
            "move" to { val s = sheet; ed.drop(p, items(), Pt(r.nextInt(-9, 9), r.nextInt(-9, 9)), s) }, "rotate" to { ed.rotate(p, items(), sheet) }, "mirror" to { ed.mirror(p, items(), sheet) }, "align" to { ed.align(p, items(), r.of(Editor.Align.entries)!!, sheet) }, "delete" to { ed.delete(p, items()) }, "lock" to { ed.lock(p, items(), r.nextInt(3) == 0) },
            "group" to { ed.group(p, items()) }, "copy" to { clip = ed.copy(p, items()); null }, "paste" to { if (p.circuit.parts.size > 90) null else clip?.let { ed.paste(p, it, Pt(r.nextInt(30), r.nextInt(30)), sheet).first } },
            "like" to { part()?.let { id -> val d = lib.of(p.circuit, p.circuit.parts.getValue(id)); d?.let { alike.of(it) }?.let { r.of(it) }?.let { alike.swap(p, id, it.def) } } },
            "board" to { if (p.breadboard.boards.size < 4) bb.addBoard(p, r.of(BoardType.entries)!!) else null }, "move board" to { r.of(p.breadboard.boards)?.let { bb.moveBoard(p, it.id, r.nextInt(-90, 90), r.nextInt(-90, 90)) } }, "split" to { r.of(p.breadboard.boards)?.let { bb.split(p, it.id) } }, "remove board" to { if (r.nextInt(4) == 0) r.of(p.breadboard.boards)?.let { bb.removeBoard(p, it.id) } else null },
            "build" to { Builder(lib).all(p) }, "lift" to { bb.liftAll(p, parts()) }, "jumper" to { val a = hole(); val b = hole(); if (a == null || b == null || a == b) null else bb.wire(p, a, b, r.nextInt(6)) }, "end" to { val j = jumper(); val h = hole(); if (j == null || h == null) null else bb.moveEnd(p, j.id, r.nextBoolean(), h) }, "bend" to { jumper()?.let { bb.bend(p, it.id, List(r.nextInt(4)) { pt() }) } }, "raise" to { jumper()?.let { bb.raise(p, it.id, r.nextInt(0, 60)) } }, "unwire" to { jumper()?.let { bb.unwire(p, it.id) } },
            "carry" to { Mover.move(p, lib, List(1 + r.nextInt(3)) { r.of(things()) }.filterNotNull().toSet())?.let { m -> val b = m.at(r.nextInt(-40, 40).toFloat(), r.nextInt(-20, 20).toFloat(), r.nextInt(4)); if (b.why == null) m.with(b) else null } }, "note" to { bb.note(p, "Look", r.nextInt(-50, 50), r.nextInt(-50, 50), r.of(things())).first }, "package" to { part()?.let { id -> lib.of(p.circuit, p.circuit.parts.getValue(id))?.packages?.let { r.of(it) }?.let { bb.repack(p, id, it.id) } } },
            "new on the bench" to { val d = r.of(listOf("arduino_uno", "resistor", "NE555", "LM317", "dht22"))!!; if (lib.find(PartDefId(d)) == null || p.breadboard.parts.size > 25) null else { val (q, id) = bb.newPart(p, PartDefId(d)); val pl = Placer(q, lib); (pl.find(q.circuit.parts.getValue(id), r.nextInt(-20, 40).toFloat(), 0f, 0, 9)?.takeIf { it.ok } ?: pl.table(q.circuit.parts.getValue(id)))?.takeIf { it.ok }?.let { bb.place(q, it) } } },
            "program" to { r.of(p.circuit.parts.keys - p.firmware.map { it.part }.toSet())?.let { p.copy(firmware = p.firmware + Firmware(it, "a.ino", "", "void setup(){}")) } }, "probe" to { (hole() ?: r.of(p.breadboard.parts.flatMap { it.leads.values }))?.let { p.probe("CH${1 + r.nextInt(4)}", it) } }, "probe a leg" to { r.of(p.breadboard.parts.flatMap { it.leads.values })?.let { p.probe("RED", it) } }, "sheet probe" to { p.sheetProbe("CH1", pt()) },
            "put" to { part()?.let { pcb.put(p, PcbPart(it, nm(), r.nextInt(8) * 45_000, r.nextInt(4) == 0)) } }, "shift" to { pcb.move(p, parts(), nm()) }, "turn" to { pcb.turn(p, parts(), r.of(listOf(45, 90, 180))!!) }, "flip" to { pcb.flip(p, parts()) }, "track" to { val a = nm(); val b = nm(); pcb.track(p, r.of(p.circuit.nets.keys), r.of(p.pcb.layers)!!, mm(0.3), listOf(a, Nm(b.x, a.y), b)) },
            "via" to { pcb.via(p, r.of(p.circuit.nets.keys), nm()) }, "corner" to { track()?.let { pcb.bend(p, it.id, r.of(it.points)!!, nm()) } }, "slide" to { track()?.let { pcb.shift(p, setOf(it.id), nm()) } }, "drop" to { track()?.let { pcb.drop(p, setOf(it.id)) } }, "layers" to { if (r.nextInt(4) == 0) pcb.layers(p, r.of(listOf(1, 2, 4))!!) else null }, "frame" to { pcb.corners(pcb.frame(p)) },
            "pour" to { if (p.pcb.pours.size < 3) p.pcb.outline.takeIf { it.size > 2 }?.let { pcb.pour(p, r.of(p.circuit.nets.keys), r.of(p.pcb.layers)!!, it) } else null }, "text" to { pcb.text(p, r.of(listOf("Hi", "Ω µ", ""))!!, nm()) }, "arrange" to { if (r.nextInt(5) == 0) Arrange(p, lib).place() else null }, "unroute" to { pcb.unroute(p) })
    }

    @Test fun `pressing everything for a long time`() { val rounds = System.getenv("BENCH_USE")?.toInt() ?: 160; val starts = listOf("rc", "ce", "counter", "blink", "psu", "relay", "motor", "mic"); val bad = java.util.Collections.synchronizedList(ArrayList<String>()); val done = java.util.concurrent.ConcurrentHashMap<String, Int>()
        starts.withIndex().toList().parallelStream().forEach { (i, id) -> val u = User(100 * rounds + i, Examples.all.first { it.id == id }.build(lib).withNets(lib)); val h = History(u.p); val shape = SchematicDrawing(lib)
            repeat(rounds) { n -> val (name, act) = u.r.of(u.acts)!!; val at = "$id step $n, $name"
                try { val q = act(); if (q != null && q != u.p) { h.apply(name, q.withNets(lib).pruned()); u.p = h.now; done.merge(name, 1, Int::plus)
                    if (u.r.nextInt(8) == 0) { val now = h.now; var k = 0; repeat(3) { if (h.undo()) k++ }; repeat(k) { h.redo() }; if (h.now != now) bad += "$at: undo and redo give something else" }
                    ProjectFile.check(u.p); if (n % 10 == 0) { val o = ByteArrayOutputStream(); ProjectFile.write(u.p, o); if (ProjectFile.read(ByteArrayInputStream(o.toByteArray())) != u.p) bad += "$at: does not come back from the file as it was" }
                    if (n % 5 == 0) { u.p.circuit.sheets.keys.forEach { s -> shape.extents(u.p, s); shape.junctions(u.p, s) }; Erc(lib).check(u.p); u.p.built(lib); compareNetlists(u.p.circuit.intent(), u.p.breadboard.physicalNets(u.p.circuit, lib), u.things().toSet()) }
                    if (n % 20 == 0) { val v = BoardView(u.p, lib).filled(); v.faults(); if (v.layout.outline.isNotEmpty()) { val f = v.files(); val c = v.compare(f); if (c.isNotEmpty() && v.faults().isEmpty()) bad += "$at: $c" }; KiCadProject(u.p, lib).files() } } }
                catch (e: Throwable) { bad += "$at: $e\n      " + e.stackTrace.take(6).joinToString("\n      "); u.p = h.now } } }
        println("steps that changed something: " + done.toSortedMap()); assertEquals(emptyList(), bad.distinctBy { it.substringAfter(": ").substringBefore("\n") + it.lines().getOrElse(1) { "" } }.take(12), "${bad.size} faults") }

    /** Figures and words of a good project swapped for others. Either the file is refused with a reason, or everything the app does with it afterwards works, in a sensible time. */
    @Test fun `damaged projects are refused or harmless`() { val rounds = System.getenv("BENCH_USE")?.toInt() ?: 400; val bad = java.util.Collections.synchronizedList(ArrayList<String>()); val refused = java.util.concurrent.atomic.AtomicInteger(); val shape = SchematicDrawing(lib)
        val good = listOf("mic", "blink", "relay").map { id -> val p = File("../app/src/main/assets/examples/$id.bench").takeIf { it.exists() }?.inputStream()?.use(ProjectFile::read) ?: Arrange(Builder(lib).all(Examples.all.first { it.id == id }.build(lib).withNets(lib)), lib).place()
            val out = LinkedHashMap<String, String>(); val z = java.util.zip.ZipInputStream(ByteArrayOutputStream().also { ProjectFile.write(p, it) }.toByteArray().inputStream()); while (true) { val e = z.nextEntry ?: break; out[e.name] = z.readBytes().decodeToString() }; out }
        val worker = java.util.concurrent.Executors.newFixedThreadPool(4) { r -> Thread(r).apply { isDaemon = true } }
        val jobs = (0 until rounds).map { n -> val said = StringBuilder(); said to worker.submit { val r = Random(n); val src = good[n % 3]; val name = r.of(src.keys.filter { it != "manifest.json" && src.getValue(it).length > 40 })!!; val t = src.getValue(name); val spots = Regex("-?\\d+|\"[^\"\\n]*\"(?!:)").findAll(t).toList(); val text = StringBuilder(t); val m = r.of(spots)!!
            val new = if (m.value[0] == '"') r.of(listOf("\"\"", "\"0\"", "\"x\"", "\"${"a".repeat(3000)}\"", "\"{b}\"", "\"1e400\"", r.of(spots.filter { it.value[0] == '"' })!!.value))!! else r.of(listOf("0", "-1", "2147483647", "-2147483648", "99", "1000000", "9000000000000000000"))!!
            text.replace(m.range.first, m.range.last + 1, new); said.append("$name: ${t.substring(maxOf(0, m.range.first - 40), m.range.first).replace(Regex("\\s+"), " ")}${m.value.take(30)} -> ${new.take(30)}")
            val o = ByteArrayOutputStream(); val z = java.util.zip.ZipOutputStream(o); for ((k, v) in src) { z.putNextEntry(java.util.zip.ZipEntry(k)); z.write((if (k == name) text.toString() else v).toByteArray()); z.closeEntry() }; z.finish()
            val p = try { ProjectFile.read(o.toByteArray().inputStream()) } catch (e: BadProjectException) { refused.incrementAndGet(); return@submit }
            val q = p.withNets(lib); q.circuit.sheets.keys.forEach { s -> shape.extents(q, s); shape.junctions(q, s); shape.draw(q, s, SvgPen(Ink.entries.associateWith { "#000" })) }; Erc(lib).check(q); q.built(lib); q.waiting(); compareNetlists(q.circuit.intent(), q.breadboard.physicalNets(q.circuit, lib), q.breadboard.parts.map { it.part }.toSet()); bench.sim.NetlistWriter(q, lib).write(bench.sim.DirectiveParser.parse(q.schematic.directives.map { it.text })); Scene(q, lib).all()
            val v = BoardView(q, lib).filled(); v.faults(); if (v.layout.outline.isNotEmpty()) v.compare(v.files()); KiCadProject(q, lib).files() } }
        for ((said, j) in jobs) try { j.get(20, java.util.concurrent.TimeUnit.SECONDS) } catch (e: java.util.concurrent.TimeoutException) { bad += "$said: takes for ever"; j.cancel(true) } catch (e: java.util.concurrent.ExecutionException) { bad += "$said: ${e.cause}\n      " + e.cause!!.stackTrace.take(5).joinToString("\n      ") }
        println("$rounds damaged, ${refused.get()} refused"); assertEquals(emptyList(), bad.take(12), "${bad.size} faults") }
}
