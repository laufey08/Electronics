package bench.app.home

import android.os.Build
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import bench.app.*
import bench.app.design.*
import kotlinx.coroutines.launch

@Composable fun Page(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) { androidx.activity.compose.BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(Bench.c.surface).verticalScroll(rememberScrollState()).windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 16.dp, vertical = 16.dp), Arrangement.spacedBy(Space.xl), Alignment.CenterHorizontally) { Row(Modifier.widthIn(max = 680.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { IconBtn(Glyph.CHEVRON_LEFT, "Back", onClick = onBack); Txt(title, Bench.t.large, modifier = Modifier.semantics { heading() }) }; Column(Modifier.widthIn(max = 680.dp).fillMaxWidth(), Arrangement.spacedBy(Space.xl), content = content) } }

@Composable fun SettingsScreen(s: Services, onBack: () -> Unit, go: (String) -> Unit) { val look by s.settings.look.collectAsState(Look()); val scope = rememberCoroutineScope(); fun set(l: Look) = scope.launch { s.settings.setLook(l) }
    Page("Settings", onBack) {
        Group("Appearance") { Column(Modifier.padding(Space.m), Arrangement.spacedBy(Space.s)) { Segmented(ThemeChoice.entries.map { it to it.label }, look.theme, Modifier.fillMaxWidth()) { set(look.copy(theme = it)) }; Row(verticalAlignment = Alignment.CenterVertically) { Txt("Text size", modifier = Modifier.weight(0.3f)); Slide((look.textScale - 0.85f) / 0.65f, { set(look.copy(textScale = 0.85f + it * 0.65f)) }, "Text size", Modifier.weight(0.7f), 13) } }; Divider(); Item("Colours", value = Colours.presets.firstOrNull { it.second == look.colours }?.first ?: "Your own", glyph = Glyph.PALETTE, chevron = true, onClick = { go("theme") }); Divider()
            Item("Reduce motion", about = "Panels and sheets appear without sliding", trailing = { Toggle(look.reduceMotion, "Reduce motion") { set(look.copy(reduceMotion = it)) } }); Divider(); Item("Vibration feedback", trailing = { Toggle(look.haptics, "Vibration feedback") { set(look.copy(haptics = it)) } }) }
        Group("Help") { Item("Gestures and shortcuts", glyph = Glyph.KEYBOARD, chevron = true, onClick = { go("help") }); Divider(); Item("Check this device", about = "Tests the simulator and measures drawing speed", glyph = Glyph.GAUGE, chevron = true, onClick = { go("diagnostics") }); Divider(); Item("Interface parts", about = "Every button and control on one page", glyph = Glyph.GRID_3X3, chevron = true, onClick = { go("gallery") }) }
        Group("About", "BENCH works entirely on this device. It has no account, no ads and no internet permission.") { Item("Version", value = BuildConfig.VERSION_NAME); Divider(); Item("Licences", glyph = Glyph.FILE_TEXT, chevron = true, onClick = { go("licences") }) } } }

@Composable fun HelpScreen(onBack: () -> Unit) = Page("Gestures and shortcuts", onBack) { fun l(vararg s: Pair<String, String>) = s.toList()
    for ((t, r) in listOf("Touch" to l("Move around" to "Drag with two fingers", "Zoom" to "Pinch", "Undo" to "Tap with two fingers", "Redo" to "Tap with three fingers", "Options" to "Hold", "Select an area" to "Drag from an empty spot"),
        "On the breadboard" to l("Turn the view" to "Drag beside the parts", "Two-legged part" to "Tap its two holes", "Other parts" to "Drag, then Set it in", "Turn a knob" to "Drag the knob", "Bend a wire" to "Drag its middle"), "Pen" to l("Draw a wire" to "Start on a pin or wire and drag", "See where it will connect" to "Hover above the pin", "Move around" to "Drag with a finger"), "Mouse" to l("Zoom" to "Wheel", "Move around" to "Hold the wheel and drag", "Options" to "Right click"),
        "Keyboard" to l("Wire, ground, supply" to "W, G, P", "Net name, text, bus" to "N, T, B", "Select, probe" to "V, O", "Rotate, mirror" to "R, M", "Fit to screen" to "Space", "Run, analysis setup" to "F5, F6", "Undo, redo" to "Ctrl+Z, Ctrl+Y", "Copy, cut, paste" to "Ctrl+C, X, V", "Duplicate, select all" to "Ctrl+D, Ctrl+A", "Move by one step" to "Arrow keys"))) Group(t) { r.forEachIndexed { i, (a, b) -> if (i > 0) Divider(); Item(a, value = b) } } }

private val LICENCES = listOf("Overview" to "THIRD_PARTY.md", "ngspice" to "ngspice.txt", "Inter" to "Inter.txt", "Lucide" to "Lucide.txt", "Apache 2.0" to "Apache-2.0.txt")
@Composable fun LicencesScreen(onBack: () -> Unit) { val c = LocalContext.current; var which by remember { mutableStateOf(LICENCES[0].second) }; val text = remember(which) { c.assets.open("licences/$which").bufferedReader().use { it.readText() }.replace(Regex("[*`#|]+"), " ").split(Regex("\\n\\s*\\n")) }
    Page("Licences", onBack) { Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { LICENCES.forEach { (n, f) -> Chip(n, f == which) { which = f } } }; SelectionContainer { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { text.forEach { Txt(it.trim(), Bench.t.small) } } } } }

/** Every control in every state, to check the design and to compare light with dark. */
@Composable fun GalleryScreen(onBack: () -> Unit) { var seg by remember { mutableIntStateOf(0) }; var on by remember { mutableStateOf(true) }; var t by remember { mutableStateOf("4k7") }; var x by remember { mutableFloatStateOf(0.4f) }; var sheet by remember { mutableStateOf(false) }; var menu by remember { mutableStateOf<androidx.compose.ui.unit.IntOffset?>(null) }; var pad by remember { mutableStateOf("4.7k") }; val c = Bench.c
    Box { Page("Interface parts", onBack) {
        Group("Colour") { Column(Modifier.padding(Space.m), Arrangement.spacedBy(8.dp)) { listOf(listOf("Mat" to c.mat, "Accent" to c.accent, "Selected" to c.select, "Danger" to c.danger, "Warning" to c.warn), listOf("Wire" to c.wire, "Symbol" to c.symbol, "Pin" to c.pin, "Net" to c.net, "Quiet" to c.ink2)).forEach { r -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { r.forEach { (n, k) -> Column(Modifier.weight(1f)) { Box(Modifier.fillMaxWidth().height(40.dp).background(k, androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).border(0.5.dp, c.line, androidx.compose.foundation.shape.RoundedCornerShape(10.dp))); Txt(n, Bench.t.small) } } } }; Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) { c.traces.forEach { Box(Modifier.weight(1f).height(8.dp).background(it, CircleShapeAll)) } } } }
        Group("Type") { Column(Modifier.padding(Space.l), Arrangement.spacedBy(6.dp)) { Txt("Large title", Bench.t.large); Txt("Title", Bench.t.title); Txt("Heading", Bench.t.head); Txt("Body text for explanations", Bench.t.body); Txt("Small text for detail", Bench.t.small, c.ink2); Txt("4.700 kΩ  0123456789", Bench.t.number) } }
        Group("Buttons") { Column(Modifier.padding(Space.m), Arrangement.spacedBy(8.dp)) { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Button("Run", glyph = Glyph.PLAY) {}; Button("Edit", kind = Btn.TINTED) {}; Button("Cancel", kind = Btn.PLAIN) {} }; Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Button("Delete", kind = Btn.DANGER) {}; Button("Off", enabled = false) {} }; FloatBar { IconBtn(Glyph.MOUSE_POINTER_2, "Select", on = true) {}; IconBtn(Glyph.WIRE, "Wire") {}; IconBtn(Glyph.GROUND, "Ground") {}; BarGap(); IconBtn(Glyph.UNDO_2, "Undo", enabled = false) {} } } }
        Group("Choices") { Column(Modifier.padding(Space.m), Arrangement.spacedBy(8.dp)) { Segmented(listOf(0 to "Schematic", 1 to "Breadboard", 2 to "PCB"), seg) { seg = it }; Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Chip("5%", seg == 0) { seg = 0 }; Chip("10%", seg == 1) { seg = 1 }; Chip("Typical values") }; Slide(x, { x = it }, "Example slider") }; Item("Switch", trailing = { Toggle(on, "Example switch") { on = it } }) }
        Group("Text entry") { Column(Modifier.padding(Space.m), Arrangement.spacedBy(8.dp)) { Field(t, { t = it }, "Value", Modifier.fillMaxWidth()); Field("abc", {}, "Wrong value", Modifier.fillMaxWidth(), error = true); Txt(pad.ifEmpty { "0" }, Bench.t.display); Keypad(pad, { pad = it }, "Ω", {}) } }
        Group("Layers") { Box { Item("Context menu", chevron = true, onClick = { menu = androidx.compose.ui.unit.IntOffset(60, 60) }); ContextMenu(menu, listOf(MenuItem("Rotate", Glyph.ROTATE_CW) {}, MenuItem("Delete", Glyph.TRASH, true) {})) { menu = null } }; Divider(); Item("Bottom sheet", chevron = true, onClick = { sheet = true }) }
        Group("Icons") { @OptIn(ExperimentalLayoutApi::class) FlowRow(Modifier.padding(Space.m), Arrangement.spacedBy(14.dp), Arrangement.spacedBy(14.dp)) { Glyph.entries.forEach { GlyphIcon(it) } } } }
        Sheet(sheet, "Bottom sheet", { sheet = false }) { Txt("Drag it down, flick it away, or catch it while it moves.", modifier = Modifier.padding(20.dp)) } } }
private val CircleShapeAll = androidx.compose.foundation.shape.CircleShape
