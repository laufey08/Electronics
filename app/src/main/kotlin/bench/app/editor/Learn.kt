package bench.app.editor

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import bench.app.design.*
import bench.model.*
import bench.schematic.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs

/** What the learning sheet shows: the calculators, words about some parts (none means the whole circuit), or parts to make, to replace or to pick from a file. */
sealed interface Learn { data object Calculate : Learn; data class About(val parts: Set<PartId>) : Learn; data object Make : Learn; data class Alike(val part: PartId) : Learn; data class Found(val parts: List<SavedPart>) : Learn }

@Composable fun LearnSheet(m: EditorModel) { val now = m.learn; var last by remember { mutableStateOf(now) }; if (now != null) last = now
    Sheet(now != null, when (last) { is Learn.Calculate -> "Calculators"; Learn.Make -> "Make a part"; is Learn.Alike -> "Similar parts"; is Learn.Found -> "Parts in this file"; else -> "Explain this" }, { m.learn = null }, 0.9f) { when (val l = last) { is Learn.About -> Explained(m, l.parts); Learn.Make -> MakePart(m); is Learn.Alike -> Alike(m, l.part); is Learn.Found -> Found(m, l.parts); else -> CalculatorList() } } }

/** All calculators, one open at a time. */
@Composable fun ColumnScope.CalculatorList() { var open by rememberSaveable { mutableStateOf<String?>(null) }; var q by remember { mutableStateOf("") }; val k = q.trim().lowercase()
    Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()).padding(horizontal = Space.l, vertical = Space.s), Arrangement.spacedBy(Space.m)) { val one = Calculators.all.firstOrNull { it.id == open }
        if (one != null) { Row(verticalAlignment = Alignment.CenterVertically) { IconBtn(Glyph.CHEVRON_LEFT, "All calculators") { open = null }; Txt(one.title, Bench.t.title, modifier = Modifier.semantics { heading() }) }; key(one.id) { Work(one) } }
        else { Field(q, { q = it }, "Search calculators", Modifier.fillMaxWidth(), "Search", glyph = Glyph.SEARCH); val found = Calculators.groups.mapValues { (_, l) -> l.filter { k in it.title.lowercase() || k in it.about.lowercase() } }.filterValues { it.isNotEmpty() }
            if (found.isEmpty()) Txt("There is no calculator for \"$q\".", Bench.t.body, Bench.c.ink2); found.forEach { (g, l) -> Group(g) { l.forEachIndexed { i, c -> if (i > 0) Divider(); Item(c.title, about = c.about, chevron = true, onClick = { open = c.id }) } } } } } }

@Composable private fun Work(c: Calculator) { var typed by rememberSaveable { mutableStateOf(emptyMap<String, String>()) }; val r = remember(typed) { c.solve(typed) }
    Txt(c.about, Bench.t.body, Bench.c.ink2)
    Column(verticalArrangement = Arrangement.spacedBy(Space.s)) { c.inputs.forEach { i -> val v = typed[i.key] ?: i.start; if (i.choices.isNotEmpty()) { Txt(i.label, Bench.t.small, Bench.c.ink2); Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { i.choices.forEach { x -> Chip(x, v == x) { typed = typed + (i.key to x) } } } }
        else { val p = Units.parse(v); Txt(i.label, Bench.t.small, Bench.c.ink2); Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m)) { Field(v, { typed = typed + (i.key to it) }, i.label, Modifier.weight(1f), error = p == null); Txt(p?.let { Units.format(it.value, i.unit) } ?: "not a number", Bench.t.numberSmall, if (p == null) Bench.c.danger else Bench.c.ink2, Modifier.width(92.dp), 1) } } } }
    r.fold({ l -> Group("Result", modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { l.forEachIndexed { i, o -> if (i > 0) Divider(); if (o.colours.isNotEmpty()) Rings(o.colours); Item(o.label, about = o.sum.ifEmpty { null }, value = o.shown) } } }, { e -> Txt(e.message ?: "These values have no answer", Bench.t.body, Bench.c.danger) })
    Group("How it is worked out") { Column(Modifier.padding(Space.l), Arrangement.spacedBy(Space.s)) { Txt(c.formula, Bench.t.number.copy(fontSize = 16.sp)); Txt("When it holds: " + c.limits, Bench.t.small, Bench.c.ink2) } } }

/** A resistor with its rings, seen from the side. */
@Composable private fun Rings(l: List<Int>) = Box(Modifier.fillMaxWidth().padding(top = Space.l), Alignment.Center) { Canvas(Modifier.size(220.dp, 52.dp).semantics { contentDescription = "Resistor with rings " + l.joinToString { Calculators.RING_NAMES[it] } }) { val h = size.height; val w = size.width; fun d(x: Float) = x * w / 220
    drawRect(Color(0xFF9AA3A1), androidx.compose.ui.geometry.Offset(0f, h * 0.45f), androidx.compose.ui.geometry.Size(w, h * 0.1f)); drawRoundRect(if (l.size == 5) Color(0xFF7FB0C9) else Color(0xFFD9BC8C), androidx.compose.ui.geometry.Offset(d(30f), h * 0.08f), androidx.compose.ui.geometry.Size(d(160f), h * 0.84f), androidx.compose.ui.geometry.CornerRadius(h * 0.35f))
    l.forEachIndexed { i, c -> val x = if (i == l.lastIndex) 164f else 52f + i * 22; drawRect(Color(0xFF000000 or Calculators.RINGS[c].toLong()), androidx.compose.ui.geometry.Offset(d(x), h * 0.08f), androidx.compose.ui.geometry.Size(d(11f), h * 0.84f)) } } }

/** Words, the equation, and the hand sum beside what the simulation measures. */
@Composable private fun ColumnScope.Explained(m: EditorModel, chosen: Set<PartId>) { val p = m.project; val explain = remember { Explain(m.lib) }; val ideas by produceState<List<Idea>?>(null, p.circuit, p.schematic, chosen) { value = withContext(Dispatchers.Default) { explain.about(p, chosen) } }; val got = remember(ideas) { mutableStateMapOf<Sum, Result<Compared>>() }; var busy by remember(ideas) { mutableStateOf(false) }; val scope = rememberCoroutineScope()
    val l = ideas ?: return; val sums = l.flatMap { it.sums }.filter { it.check != null }
    Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()).padding(horizontal = Space.l, vertical = Space.s), Arrangement.spacedBy(Space.l)) {
        if (l.isEmpty()) Txt(if (p.circuit.parts.isEmpty()) "Place some parts first." else "BENCH does not recognise a well-known building block here. Tap a part and choose Explain to read about that part alone.", Bench.t.body, Bench.c.ink2)
        if (sums.isNotEmpty()) Button(if (busy) "Simulating ${got.size + 1} of ${sums.size}…" else if (got.isEmpty()) "Compare with the simulation" else "Compare again", Modifier.fillMaxWidth(), Btn.TINTED, Glyph.PLAY, enabled = !busy) { got.clear(); busy = true; scope.launch { try { for (s in sums) got[s] = m.s.queue.withLock { withContext(Dispatchers.IO) { explain.check(s, m.s.simulator) } } } finally { busy = false } } }
        l.forEach { i -> Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Round.group)).background(Bench.c.group).padding(Space.l), Arrangement.spacedBy(Space.s)) {
            Txt(i.title, Bench.t.head, modifier = Modifier.semantics { heading() }); Txt(i.why); if (i.equation.isNotEmpty()) Txt(i.equation, Bench.t.numberSmall.copy(fontSize = 15.sp), Bench.c.accent)
            i.sums.forEach { s -> val c = got[s]?.getOrNull(); Column(Modifier.fillMaxWidth().padding(top = 4.dp)) { Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Space.s)) { Txt(s.label, Bench.t.smallStrong, modifier = Modifier.weight(1f)); Txt(Units.format(s.value, s.unit), Bench.t.number.copy(fontSize = 16.sp)) }
                if (s.sum.isNotEmpty()) Txt(s.sum, Bench.t.numberSmall, Bench.c.ink2)
                if (c != null) { val e = c.error; Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) { Txt("Simulated", Bench.t.small, Bench.c.ink2, Modifier.weight(1f)); Txt(Units.format(c.simulated, s.unit) + if (e == null) "" else if (abs(e) < 0.05) ", the same" else ", ${"%.1f".format(abs(e))} % ${if (c.simulated > c.hand) "more" else "less"}", Bench.t.numberSmall, if (e != null && abs(e) > 10) Bench.c.warn else Bench.c.accent) } }
                got[s]?.exceptionOrNull()?.let { Txt("Not compared: ${it.message}", Bench.t.small, Bench.c.warn) } } }
            if (i.leavesOut.isNotEmpty()) Txt(i.leavesOut, Bench.t.small, Bench.c.ink2) } } } }
