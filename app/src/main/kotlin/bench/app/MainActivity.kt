package bench.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.*
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.lifecycle.*
import bench.app.design.*
import bench.app.editor.*
import bench.app.home.*
import kotlinx.coroutines.*

/** Which page is open. Kept across rotation; the open project itself is saved to disk whenever the app leaves the screen. */
class Nav(app: android.app.Application) : AndroidViewModel(app) {
    val s = (app as BenchApp).services
    var page by mutableStateOf("home"); var editor by mutableStateOf<EditorModel?>(null); private set; var error by mutableStateOf<Pair<String, String>?>(null)
    fun open(id: String) { viewModelScope.launch { val r = withContext(Dispatchers.IO) { runCatching { s.store.load(id).also { s.library } } }; r.onSuccess { l -> editor?.close(); editor = EditorModel(s, l.project, l.recovered).also { if (l.recovered) it.message = "The last save was damaged, so an earlier version was opened." }; page = "editor" }.onFailure { error = "This project cannot be opened" to (it.message ?: "The file is damaged.") } } }
    fun receive(uri: Uri) { viewModelScope.launch { when (val r = importFile(s, getApplication(), uri)) { is Import.Ok -> try { s.save(r.project); open(r.project.id); r.note?.let { error = "Opened with some lines left out" to it } } catch (e: java.io.IOException) { error = "This file could not be saved" to (e.message ?: "The storage is full") }; is Import.Bad -> error = "This file cannot be opened" to r.why } } }
    fun home() { editor?.close(); editor = null; page = "home" }
    override fun onCleared() { editor?.close() }
}

class MainActivity : ComponentActivity() {
    private val nav by viewModels<Nav>()
    override fun onCreate(state: Bundle?) { super.onCreate(state); enableEdgeToEdge(); fastest(); if (state == null) intent?.data?.let(nav::receive)
        setContent { val look by nav.s.settings.look.collectAsState(null); look?.let { l -> BenchTheme(l) { Root(nav) } } } }
    /** Asks for the fastest refresh the screen has at its present size: 144 Hz on a Xiaomi Pad 7. Some tablets otherwise hold new apps at 60. */
    private fun fastest() { val d = if (android.os.Build.VERSION.SDK_INT >= 30) display else @Suppress("DEPRECATION") windowManager.defaultDisplay; val now = d?.mode ?: return
        d.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }.maxByOrNull { it.refreshRate }?.let { best -> window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId } } }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); intent.data?.let(nav::receive) }
    override fun onStop() { super.onStop(); nav.editor?.saveNow() }
}

@Composable fun Root(nav: Nav) = Box(Modifier.fillMaxSize().background(Bench.c.mat)) {
    val back = { nav.page = "settings" }
    when (nav.page) { "editor" -> nav.editor?.let { m -> key(m) { EditorScreen(m) { nav.home() } } }; "settings" -> SettingsScreen(nav.s, { nav.page = "home" }) { nav.page = it }; "theme" -> ThemeScreen(nav.s, back); "help" -> HelpScreen(back); "licences" -> LicencesScreen(back); "gallery" -> GalleryScreen(back); "diagnostics" -> DiagnosticsScreen(nav.s, back); else -> HomeScreen(nav.s, nav::open) { nav.page = "settings" } }
    nav.error?.let { (a, b) -> Ask(a, b, { nav.error = null }) { Button("OK", Modifier.fillMaxWidth()) { nav.error = null } } }
}
