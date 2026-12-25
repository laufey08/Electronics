package bench.app

import android.app.Application
import android.os.Looper
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import bench.app.design.*
import bench.app.editor.*
import bench.app.home.*
import bench.app.wave.View
import bench.model.*
import bench.schematic.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*

/** What a screen reader and a thumb need: a name on everything that can be pressed, and 48 dp to press it. */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [36], application = Application::class, qualifiers = TABLET)
class AccessTest {
    @get:Rule val rule = createComposeRule()
    private val bad = LinkedHashSet<String>()
    private fun look(where: String) { org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle(); rule.waitForIdle(); val all = rule.onAllNodes(SemanticsMatcher("can be used") { q -> SemanticsActions.OnClick in q.config || SemanticsActions.SetText in q.config || SemanticsActions.SetProgress in q.config }).fetchSemanticsNodes()
        for (q in all) { val c = q.config; val name = (c.getOrNull(SemanticsProperties.ContentDescription)?.joinToString() ?: "") + (c.getOrNull(SemanticsProperties.Text)?.joinToString { it.text } ?: ""); val t = q.touchBoundsInRoot; val d = q.layoutInfo.density.density; val b = q.boundsInRoot; if (b.width < 2 || b.height < 2) continue
            if (name.isBlank()) bad += "$where: no name, ${c.toList().map { it.key.name }} at ${b.left.toInt() / d}, ${b.top.toInt() / d}"; val root = generateSequence(q) { it.parent }.last().size; if (t.left <= 1 || t.top <= 1 || t.right >= root.width - 1 || t.bottom >= root.height - 1) continue; if (q.size.width / d < 47.4f && t.width / d < 47.4f || q.size.height / d < 47.4f && t.height / d < 47.4f) bad += "$where: \"$name\" is ${(t.width / d).toInt()} by ${(t.height / d).toInt()} dp" } }

    @Test fun everything() { val s = Services(ApplicationProvider.getApplicationContext(), engine); val m = EditorModel(s, Examples.all.first { it.id == "blink" }.build(s.library).copy(id = "a")); var page by mutableStateOf("home")
        rule.setContent { BenchTheme(Look(haptics = false)) { when (page) { "home" -> HomeScreen(s, {}, {}); "settings" -> SettingsScreen(s, {}) {}; "theme" -> ThemeScreen(s) {}; "help" -> HelpScreen {}; "licences" -> LicencesScreen {}; "gallery" -> GalleryScreen {}; "editor" -> EditorScreen(m) {} } } }
        for (p in listOf("home", "settings", "theme", "help", "licences", "gallery", "editor")) { rule.runOnIdle { page = p }; look(p) }
        for (f in Face.entries) { rule.runOnIdle { m.face = f; m.selection = emptySet() }; look("$f"); for (q in m.project.circuit.parts.values) { rule.runOnIdle { m.showPart(q.refDes) }; look("$f with ${q.refDes}") } }
        rule.runOnIdle { m.face = Face.SCHEMATIC; m.run() }; rule.waitUntil(60_000) { org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle(); m.running == null && m.done.isNotEmpty() }; for (v in View.entries) { rule.runOnIdle { m.wave.view = v }; look("results $v") }
        for (l in listOf(Learn.Make, Learn.Calculate, Learn.About(emptySet()))) { rule.runOnIdle { m.learn = l }; look("$l") }
        java.io.File("build/access.txt").writeText(bad.joinToString("\n")); kotlin.test.assertEquals(emptyList(), bad.toList()) }
    companion object { private val engine by lazy { HostEngine() } }
}
