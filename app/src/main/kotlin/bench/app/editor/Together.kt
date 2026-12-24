package bench.app.editor

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.unit.*
import bench.app.design.*
import bench.model.*
import bench.schematic.*
import bench.schematic.Box as Area

/** What can be done with several parts, or with a group, in either view. */
fun together(m: EditorModel): List<MenuItem> = buildList { if (m.selectedParts.isEmpty()) return@buildList
    if (m.selectedParts.size > 1 && m.group == null) add(MenuItem("Group", Glyph.GROUP) { m.join() }); if (m.group != null) add(MenuItem("Name the group", Glyph.PENCIL) { m.nameGroup() }); if (m.grouped) add(MenuItem("Ungroup", Glyph.UNGROUP) { m.part() })
    add(MenuItem("Highlight", Glyph.HIGHLIGHTER) { m.prompt = Prompt.Highlight }) }
@Composable fun Together(m: EditorModel) = together(m).forEach { IconBtn(it.glyph!!, it.label, onClick = it.act) }

/** The highlight colours, and none. It does not scroll by itself, because it also stands in bars that do. */
@Composable fun Swatches(now: Int, modifier: Modifier = Modifier, onPick: (Int) -> Unit) = Row(modifier, Arrangement.Start, Alignment.CenterVertically) { for ((n, rgb) in HIGHLIGHTS) { val on = now == rgb; Box(Modifier.size(48.dp).clip(CircleShape).clickable { onPick(rgb) }.semantics { contentDescription = n; selected = on }, Alignment.Center) { Box(Modifier.size(30.dp).clip(CircleShape).background(Color(0xFF000000.toInt() or rgb))); if (on) GlyphIcon(Glyph.CHECK, Color.White, 18.dp) } }; IconBtn(Glyph.X, "No colour", on = now == 0) { onPick(0) } }

/** Highlights and groups lie under the drawing, like marker on paper. What is being dragged takes its own along. */
internal fun DrawScope.sheetGroups(m: EditorModel, v: Viewport, c: Palette, words: TextMeasurer, type: TextStyle, drag: Pt?) { val p = m.project; if (p.circuit.groups.isEmpty() && p.circuit.marks.isEmpty()) return; val syms = p.schematic.symbols.filter { it.sheet == m.sheet }.groupBy { it.part }; val going = if (drag != null) m.loose else emptySet()
    fun area(s: SchSymbol): Area { val b = m.draw.box(p, s); val d = if (Item.Sym(s.part, s.unit) in going) drag!! else Pt(0, 0); return Area(b.x0 + d.x, b.y0 + d.y, b.x1 + d.x, b.y1 + d.y) }
    fun lay(b: Area, rgb: Int, grow: Double, dashed: Boolean) { val o = Offset(v.px(b.x0 - grow), v.py(b.y0 - grow)); val s = Size(v.px(b.x1 + grow) - o.x, v.py(b.y1 + grow) - o.y); val r = CornerRadius(v.scale * 0.8f); val col = if (rgb == 0) c.ink2 else Color(0xFF000000.toInt() or rgb); if (rgb != 0) drawRoundRect(col.copy(alpha = 0.22f), o, s, r); drawRoundRect(col.copy(alpha = 0.8f), o, s, r, Stroke(1.5.dp.toPx(), pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx())) else null)) }
    for (g in p.circuit.groups) { val here = m.group == g; if (g.color == 0 && !g.named && !here) continue; val l = g.parts.flatMap { syms[it].orEmpty() }.map(::area).ifEmpty { continue }; val b = Area(l.minOf { it.x0 }, l.minOf { it.y0 }, l.maxOf { it.x1 }, l.maxOf { it.y1 }); lay(b, g.color, 0.9, true)
        if (g.named || here) plate(words, type, g.name, Offset(v.px(b.cx), v.py(b.y0 - 0.9)), if (g.color == 0) c.ink2 else Color(0xFF000000.toInt() or g.color), if (g.color != 0 && Color(g.color or 0xFF000000.toInt()).luminance() > 0.4f) Color.Black else Color.White, 12.dp) }
    for ((id, rgb) in p.circuit.marks) for (s in syms[id].orEmpty()) lay(area(s), rgb, 0.3, false) }
