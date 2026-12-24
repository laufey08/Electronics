package bench.app.code

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import bench.app.board.LiveBench
import bench.app.design.*
import bench.firmware.*
import bench.firmware.Target
import bench.model.Part
import bench.model.Units
import bench.sim.Chips
import bench.sim.ChipView

private val sorts = listOf("Ports" to Regex("(PIN|DDR|PORT)[A-L]"), "Timers" to Regex("(TCCR|TCNT|OCR|ICR|TIMSK|TIFR|GTCCR|ASSR|TCNT).*"), "Converter" to Regex("AD.*|DIDR.*|ACSR"), "Serial" to Regex("U(CSR|BRR|DR).*|SP[CSD]R|TW.*|USI.*"), "Interrupts" to Regex("(PCI|EI|GI|PCMSK|MCUC|EICR|SREG).*"), "Everything" to Regex(".*"))

/** Looks into a running chip: its variables, pins and registers. */
@Composable fun Inside(k: CodeModel, live: LiveBench, part: Part, modifier: Modifier) { val v = live.chip(part.refDes); val t = k.target(part) ?: return; val c = t.chip; var sort by remember { mutableIntStateOf(0) }
    if (v == null) { Txt(if (live.on) "Starting…" else "Run the circuit to look inside ${part.refDes}: its variables, pins and registers.", Bench.t.body, Bench.c.ink2, modifier.padding(Space.l)); return }
    val image = k.image(part.id); val stuck = v.state == ChipView.State.STOPPED
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(Space.m), verticalArrangement = Arrangement.spacedBy(Space.l)) {
        item { Group { Item(when (v.state) { ChipView.State.OFF -> "Off"; ChipView.State.RUNNING -> "Running"; ChipView.State.SLEEPING -> "Sleeping"; ChipView.State.HALTED -> "The program has ended"; ChipView.State.STOPPED -> "Stands still" + (k.standing(part, live)?.let { " before line ${it.second} of ${it.first}" } ?: ""); ChipView.State.RESET -> "Held in reset" },
                about = when (v.state) { ChipView.State.OFF -> "The supply voltage is too low."; ChipView.State.RESET -> "The RESET pin is low."; else -> "${Units.format(t.hz.toDouble(), "Hz")}, ${"%,d".format(v.cycles)} cycles since the start" }, trailing = { if (stuck) { IconBtn(Glyph.STEP_FORWARD, "Run to the next line", enabled = image != null) { k.step(part, live) }; IconBtn(Glyph.PLAY, "Go on", tint = Bench.c.accent, fill = true) { k.goOn(part, live) } } else Button("Reset", kind = Btn.TINTED) { live.tell(Chips.reset(part.refDes)) } })
            for (r in v.remarks) { Divider(); Item(r, glyph = Glyph.INFO, tint = Bench.c.warn) }
            val stack = (c.ramStart + c.ram - 1 - v.lowestSp).coerceIn(0, c.ram); val fixed = image?.ram ?: 0; Divider(); Item("Memory", about = "$fixed bytes variables, up to $stack bytes stack, of ${c.ram}", value = "${(fixed + stack) * 100 / c.ram}%") } }
        val g = image?.globals.orEmpty(); item { Group("Variables", if (image == null) "Known after an upload from here." else if (g.isEmpty()) "This program has no variables outside its functions." else null) { g.forEachIndexed { i, s -> if (i > 0) Divider(); val a = Watch.value(s.type, s.size, s.address) { x -> v.data(x) }; Item(s.name, about = s.type, value = a ?: "${s.size} bytes") } } }
        item { val bare = Chips.inside(part.let { p -> k.definition(p)!! })!!; Group("Pins") { c.digital.withIndex().filter { it.value in bare.pins }.forEach { (n, p) -> if (n > 0) Divider(); val (high, drive) = v.pin(p); val name = bare.pins.getValue(p); Item(name, about = (if (name.contains(p)) "Number $n" else "P$p") + ", " + when (drive) { 0 -> "input"; 1 -> "input with pull-up"; else -> "output" }, trailing = { Row(Modifier.semantics(true) { contentDescription = if (high) "high" else "low" }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Txt(if (high) "HIGH" else "LOW", Bench.t.numberSmall, Bench.c.ink2); Box(Modifier.size(12.dp).clip(CircleShape).background(if (high) Bench.c.select else Bench.c.line)) } }) } } }
        item { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { Txt("Registers", Bench.t.smallStrong, Bench.c.ink2, Modifier.padding(start = Space.l).semantics { heading() }); Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { sorts.forEachIndexed { i, s -> Chip(s.first, i == sort) { sort = i } } }
            val list = c.regs.entries.filter { sorts[sort].second.matches(it.key) && !it.key.startsWith("AVR_") }.sortedBy { it.value.first }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Round.group)).background(Bench.c.group).padding(Space.m)) { list.forEach { (n, a) -> val x = v.data(a.first) or if (a.second > 1) v.data(a.first + 1) shl 8 else 0; Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), Arrangement.spacedBy(10.dp)) { Txt(n, MONO, modifier = Modifier.width(84.dp), max = 1); Txt("%0${a.second * 2}X".format(x), MONO, Bench.c.accent, Modifier.width(44.dp)); Txt(Watch.bits(x, 8 * a.second), MONO, Bench.c.ink2, max = 1) } } } } }
        item { Group("Working registers") { Column(Modifier.padding(Space.m)) { (0..31).chunked(8).forEach { r -> Row(Modifier.fillMaxWidth()) { r.forEach { n -> Column(Modifier.weight(1f).padding(vertical = 3.dp), horizontalAlignment = Alignment.CenterHorizontally) { Txt("r$n", Bench.t.small.copy(fontSize = 10.sp), Bench.c.ink2); Txt("%02X".format(v.data(n)), MONO) } } } } } } }
    } }
