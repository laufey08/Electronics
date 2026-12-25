package bench.app

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import bench.app.design.*
import bench.app.sim.SimClient
import bench.library.PartLibrary
import bench.model.*
import bench.schematic.*
import bench.sim.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*
import java.io.File

@Entity(tableName = "projects") data class ProjectRow(@PrimaryKey val id: String, val name: String, val changed: Long, val folder: String? = null, val parts: Int = 0)
@Dao interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY changed DESC") fun all(): Flow<List<ProjectRow>>
    @Query("SELECT * FROM projects WHERE id = :id") suspend fun get(id: String): ProjectRow?
    @Upsert suspend fun put(row: ProjectRow)
    @Query("DELETE FROM projects WHERE id = :id") suspend fun delete(id: String)
    @Query("SELECT id FROM projects") suspend fun ids(): List<String>
}
@Database(entities = [ProjectRow::class], version = 1, exportSchema = false) abstract class Index : RoomDatabase() { abstract fun projects(): ProjectDao }

private val Context.store by preferencesDataStore("settings")

enum class Dock { BOTTOM, LEFT, RIGHT, FLOAT }
/** Where the results stand on a wide screen. Everything is a fraction of the screen, so it still fits after turning the tablet: [x] and [y] of the free room around the window, the rest of its size. */
data class Place(val dock: Dock = Dock.BOTTOM, val x: Float = 0.02f, val y: Float = 0.8f, val w: Float = 0.45f, val h: Float = 0.5f, val bottom: Float = 0.46f, val side: Float = 0.4f) {
    fun save() = (listOf(dock.name) + listOf(x, y, w, h, bottom, side)).joinToString(";")
    companion object { fun load(t: String?): Place { val p = t?.split(";") ?: return Place(); val n = p.drop(1).mapNotNull { it.toFloatOrNull()?.takeIf { v -> v in 0f..1f } }; val d = Dock.entries.firstOrNull { it.name == p[0] }
        return if (d == null || n.size != 6) Place() else Place(d, n[0], n[1], n[2], n[3], n[4], n[5]) } }
}

/** What travels along the wires to show the current. */
enum class Marks { LIGHT, BALLS, DASHES }
/** How a running circuit is shown, on the schematic and on the breadboard alike. */
data class LiveLook(val flow: Boolean = true, /** Follow the electrons, from minus to plus, instead of the usual direction. */ val electrons: Boolean = false, val marks: Marks = Marks.LIGHT, val pace: Float = 1f, /** Colour the wires of the schematic by their voltage. */ val volts: Boolean = false, /** Light, turning and glowing parts. */ val parts: Boolean = true, val names: Boolean = false, /** Buzzers and speakers can be heard. */ val sound: Boolean = true, /** Colour of the current, 0 to 359, and how strong it is; 0 is white. */ val hue: Int = 42, val strength: Int = 100) {
    fun save() = listOf(flow, electrons, marks, pace, volts, parts, names, hue, strength, sound).joinToString(";")
    companion object { fun load(t: String?): LiveLook { val p = t?.split(";")?.takeIf { it.size in 9..10 } ?: return LiveLook(); return LiveLook(p[0] == "true", p[1] == "true", Marks.entries.firstOrNull { it.name == p[2] } ?: Marks.LIGHT, p[3].toFloatOrNull()?.takeIf { it in 0.1f..5.01f } ?: 1f, p[4] == "true", p[5] == "true", p[6] == "true", sound = p.getOrNull(9) != "false", hue = p[7].toIntOrNull()?.takeIf { it in 0..359 } ?: 42, strength = p[8].toIntOrNull()?.takeIf { it in 0..100 } ?: 100) } }
}

/** The room around the breadboard. It does not follow the light or dark theme, so that the bench can always be seen well. */
data class Studio(/** 0 to 100; 70 is a well-lit workshop. */ val light: Int = 70, /** 0 is cold, 50 is white, 100 is lamp light. */ val warmth: Int = 50, /** Where the light comes from, in degrees around the bench. */ val from: Int = 210, val shadows: Boolean = true, /** The table's colour. */ val hue: Int = 150, val strength: Int = 8, val tone: Int = 84) {
    fun save() = listOf(light, warmth, from, shadows, hue, strength, tone).joinToString(";")
    val table get() = androidx.compose.ui.graphics.Color.hsl(hue.toFloat(), strength / 100f, tone / 100f)
    /** The same room with another table. */ fun on(o: Studio) = copy(hue = o.hue, strength = o.strength, tone = o.tone)
    companion object { fun load(t: String?): Studio { val p = t?.split(";")?.takeIf { it.size == 7 } ?: return Studio(); val d = Studio(); fun n(i: Int, top: Int, or: Int) = p[i].toIntOrNull()?.takeIf { it in 0..top } ?: or
        return Studio(n(0, 100, d.light), n(1, 100, d.warmth), n(2, 359, d.from), p[3] == "true", n(4, 359, d.hue), n(5, 100, d.strength), n(6, 100, d.tone)) }
        val tables = listOf("Light" to Studio(), "White" to Studio(strength = 0, tone = 96), "Grey" to Studio(strength = 0, tone = 55), "Wood" to Studio(hue = 30, strength = 42, tone = 58), "Green mat" to Studio(hue = 165, strength = 45, tone = 32), "Blue mat" to Studio(hue = 212, strength = 45, tone = 40), "Black" to Studio(strength = 4, tone = 14)) }
}

/** How a circuit runs when nothing in particular is being analysed. The same for both views, and remembered. */
data class RunSetup(/** Simulated seconds per second. */ val speed: Double = 1.0, /** Begin as if the power had been on for long, instead of from 0 V. */ val settled: Boolean = false, /** Pause by itself after this much simulated time; 0 never does. */ val until: Double = 0.0, /** Step length against the usual one. */ val steps: Double = 1.0, val burn: Boolean = true) {
    fun save() = listOf(speed, settled, until, steps, burn).joinToString(";")
    companion object { const val SLOWEST = 1e-7; const val FASTEST = 100.0
        fun load(t: String?): RunSetup { val p = t?.split(";")?.takeIf { it.size == 5 } ?: return RunSetup(); fun n(i: Int, r: ClosedFloatingPointRange<Double>, or: Double) = p[i].toDoubleOrNull()?.takeIf { it in r } ?: or
            return RunSetup(n(0, SLOWEST..FASTEST, 1.0), p[1] == "true", n(2, 0.0..1e6, 0.0), n(3, 0.01..10.0, 1.0), p[4] == "true") } }
}

class Settings(private val context: Context) {
    private val rooms = stringPreferencesKey("room"); val room = context.store.data.map { Studio.load(it[rooms]) }
    suspend fun setRoom(r: Studio) { context.store.edit { it[rooms] = r.save() } }
    private val runs = stringPreferencesKey("run"); val run = context.store.data.map { RunSetup.load(it[runs]) }
    suspend fun setRun(r: RunSetup) { context.store.edit { it[runs] = r.save() } }
    private val moves = stringPreferencesKey("motion"); val motion = context.store.data.map { LiveLook.load(it[moves]) }
    suspend fun setMotion(m: LiveLook) { context.store.edit { it[moves] = m.save() } }
    private val theme = stringPreferencesKey("theme"); private val scale = floatPreferencesKey("textScale"); private val still = booleanPreferencesKey("reduceMotion"); private val haptics = booleanPreferencesKey("haptics"); private val colours = stringPreferencesKey("colours")
    private val fav = stringSetPreferencesKey("favourites"); private val recent = stringPreferencesKey("recent"); private val folders = stringSetPreferencesKey("folders")
    val look = context.store.data.map { Look(ThemeChoice.entries.firstOrNull { t -> t.name == it[theme] } ?: ThemeChoice.SYSTEM, it[scale] ?: 1f, it[still] ?: false, it[haptics] ?: true, Colours.load(it[colours])) }
    val favourites = context.store.data.map { it[fav].orEmpty() }; val recents = context.store.data.map { it[recent].orEmpty().split("\n").filter { s -> s.isNotEmpty() } }; val folderNames = context.store.data.map { it[folders].orEmpty() }
    suspend fun setLook(l: Look) { context.store.edit { it[theme] = l.theme.name; it[scale] = l.textScale; it[still] = l.reduceMotion; it[haptics] = l.haptics; val c = l.colours; if (c == null) it.remove(colours) else it[colours] = c.save() } }
    suspend fun toggleFavourite(id: String) { context.store.edit { it[fav] = it[fav].orEmpty().let { s -> if (id in s) s - id else s + id } } }
    suspend fun used(id: String) { context.store.edit { it[recent] = (listOf(id) + it[recent].orEmpty().split("\n").filter { s -> s.isNotEmpty() && s != id }).take(16).joinToString("\n") } }
    private val place = stringPreferencesKey("results"); val resultsPlace = context.store.data.map { Place.load(it[place]) }
    suspend fun setResultsPlace(p: Place) { context.store.edit { it[place] = p.save() } }
    /** A program is tall, so its panel has a place of its own: beside the circuit. */
    private fun pages(slim: Boolean) = stringPreferencesKey(if (slim) "code-upright" else "code")
    /** Held upright the tablet has more height than width, so the panel starts below there and is remembered separately. */
    fun codePlace(slim: Boolean) = context.store.data.map { p -> p[pages(slim)]?.let { Place.load(it) } ?: Place(if (slim) Dock.BOTTOM else Dock.RIGHT, bottom = 0.55f, side = 0.42f, h = 0.8f, y = 0.4f, x = 0.98f) }
    suspend fun setCodePlace(p: Place, slim: Boolean) { context.store.edit { it[pages(slim)] = p.save() } }
    suspend fun folder(name: String, add: Boolean) { context.store.edit { it[folders] = if (add) it[folders].orEmpty() + name else it[folders].orEmpty() - name } }
}

/** Everything that outlives a screen. */
class Services(val context: Context, runner: DeckRunner? = null) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val library by lazy { PartLibrary.bundled() }
    val editor by lazy { Editor(library) }; val drawing by lazy { SchematicDrawing(library) }
    val dir = File(context.filesDir, "projects"); val store = ProjectStore(dir)
    val index = Room.databaseBuilder(context, Index::class.java, "index").fallbackToDestructiveMigration(true).build().projects()
    val settings = Settings(context)
    /** The user's own parts, read once and kept up to date here. */
    private val mine = SavedParts(File(context.filesDir, "parts")); val myParts = MutableStateFlow(emptyList<SavedPart>())
    init { scope.launch(Dispatchers.IO) { myParts.value = mine.all() } }
    suspend fun keep(p: SavedPart) = withContext(Dispatchers.IO) { mine.save(p); myParts.value = mine.all() }
    suspend fun forget(p: SavedPart) = withContext(Dispatchers.IO) { mine.remove(p.id); myParts.value = mine.all() }
    /** An example as a project of one's own. Some come finished as a file. */
    suspend fun example(e: Example) = withContext(Dispatchers.IO) { (if (e.id in Examples.ready) context.assets.open("examples/${e.id}.bench").use(ProjectFile::read) else e.build(library)).copy(id = newId()) }
    /** Takes in parts of a file. One that is there already is left out, and one with the same name gets a number. */
    suspend fun adopt(l: List<SavedPart>) = withContext(Dispatchers.IO) { val have = mine.all().toMutableList(); for (p in l) { if (have.any { it.copy(id = p.id) == p }) continue; val n = generateSequence(1) { it + 1 }.map { if (it == 1) p.name else "${p.name} $it" }.first { x -> have.none { it.name.equals(x, true) } }; val q = p.copy(id = newId(), name = n); mine.save(q); have += q }; myParts.value = mine.all() }
    val client = runner as? SimClient ?: if (runner == null) SimClient(context) else null
    val live: LiveRunner? = runner as? LiveRunner ?: client
    val simulator by lazy { Simulator(library, runner ?: client!!) }; val maker by lazy { PartMaker(library, runner ?: client!!) }
    /** One simulation at a time; others wait here in order. */
    val queue = Mutex(); private val writing = Mutex()

    fun thumb(id: String) = File(dir, "$id.png")

    suspend fun save(p: Project, folder: String? = null) = withContext(Dispatchers.IO) { writing.withLock {
        val png = runCatching { Export.png(drawing, p, 480, 320) }.getOrNull()
        store.save(p, png); png?.let { File(dir, "${p.id}.png.tmp").run { writeBytes(it); renameTo(thumb(p.id)) } }
        // A full disk shows up here as a database error; callers handle one kind of failure.
        try { index.put(ProjectRow(p.id, p.name, System.currentTimeMillis(), folder ?: index.get(p.id)?.folder, p.circuit.parts.size)) } catch (e: android.database.SQLException) { throw java.io.IOException("the storage is full", e) } } }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) { writing.withLock { store.delete(id); thumb(id).delete(); index.delete(id) } }

    /** The files are the truth. If the index was lost or a file was restored from a backup, rebuild the missing rows. */
    suspend fun reindex() = withContext(Dispatchers.IO) { val files = store.ids().toSet(); val rows = index.ids().toSet(); (rows - files).forEach { index.delete(it) }
        (files - rows).forEach { id -> runCatching { store.load(id).project }.getOrNull()?.let { p -> index.put(ProjectRow(p.id, p.name, store.file(id).lastModified(), null, p.circuit.parts.size)) } } }

    fun newId() = "p" + java.util.UUID.randomUUID().toString().replace("-", "").take(16)
}

class BenchApp : Application() {
    lateinit var services: Services; private set
    override fun onCreate() { super.onCreate(); if (android.os.Process.isIsolated()) return; services = Services(this); services.scope.launch { services.reindex(); services.library } }
}
