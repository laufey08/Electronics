package bench.app.board

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import bench.app.Studio
import bench.app.design.*
import bench.app.home.*
import kotlin.math.roundToInt

/** Light and table of the 3D view. [set] hears every movement, and whether the finger has let go. */
@Composable fun RoomPanel(r: Studio, set: (Studio, Boolean) -> Unit) { val c = Bench.c
    // Letting go can come before the next picture, so the newest choice is kept here and not read back from [r].
    val last = remember { arrayOf(r) }; SideEffect { last[0] = r }; fun move(x: Studio) { last[0] = x; set(x, false) }; val done = { set(last[0], true) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp)) {
        Group("Light") { Column(Modifier.padding(Space.m), Arrangement.spacedBy(4.dp)) {
            Knob("Brightness", r.light / 100f, listOf(Color.Black, Color.White), done) { move(r.copy(light = (it * 100).roundToInt())) }
            Knob("Warmth", r.warmth / 100f, listOf(Color(0xFF9CC4FF), Color.White, Color(0xFFFFB766)), done) { move(r.copy(warmth = (it * 100).roundToInt())) }
            Knob("Comes from", r.from / 359f, null, done) { move(r.copy(from = (it * 359).roundToInt())) } }
            Divider(); Item("Shadows", trailing = { Toggle(r.shadows, "Shadows") { set(r.copy(shadows = it), true) } }) }
        Group("Table") { Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(Space.s), Arrangement.spacedBy(4.dp)) { for ((n, t) in Studio.tables) { val on = r.on(t) == r
                Column(Modifier.clip(RoundedCornerShape(Round.group)).selectable(on, role = Role.RadioButton) { set(r.on(t), true) }.padding(6.dp), Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) { Box(Modifier.size(64.dp, 40.dp).clip(RoundedCornerShape(12.dp)).background(t.table).border(if (on) 2.5.dp else 1.dp, if (on) c.accent else c.line, RoundedCornerShape(12.dp))); Txt(n, if (on) Bench.t.smallStrong else Bench.t.small) } } }
            Column(Modifier.padding(horizontal = Space.m).padding(bottom = Space.m), Arrangement.spacedBy(4.dp)) {
                Knob("Colour", r.hue / 359f, rainbow, done) { move(r.copy(hue = (it * 359).roundToInt())) }
                Knob("Strength", r.strength / 100f, listOf(Color.hsl(0f, 0f, r.tone / 100f), Color.hsl(r.hue.toFloat(), 1f, r.tone / 100f)), done) { move(r.copy(strength = (it * 100).roundToInt())) }
                Knob("Shade", r.tone / 100f, listOf(Color.Black, Color.hsl(r.hue.toFloat(), r.strength / 100f, 0.5f), Color.White), done) { move(r.copy(tone = (it * 100).roundToInt())) } } }
        if (r != Studio()) Button("Back to the usual light and table", Modifier.fillMaxWidth(), kind = Btn.PLAIN) { set(Studio(), true) } } }
