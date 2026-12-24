package bench.app.sim

import android.app.Service
import android.content.*
import android.os.*
import bench.sim.*
import java.io.*
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicInteger

/**
 * Jobs and results travel as files in the app's private cache: a waveform can be far larger than Android lets one message be.
 * Both ends are this app, so the format is plain and has no versions.
 */
object Wire {
    fun writeJob(f: File, lines: List<String>, commands: List<String>, lt: Boolean) = DataOutputStream(BufferedOutputStream(FileOutputStream(f))).use { o -> for (l in listOf(lines, commands)) { o.writeInt(l.size); l.forEach { s -> val b = s.toByteArray(); o.writeInt(b.size); o.write(b) } }; o.writeBoolean(lt) }
    fun readJob(f: File): Triple<List<String>, List<String>, Boolean> = DataInputStream(BufferedInputStream(FileInputStream(f))).use { i -> fun list() = List(i.readInt()) { str(i) }
        Triple(list(), list(), i.readBoolean()) }
    private fun str(i: DataInputStream) = ByteArray(i.readInt()).also(i::readFully).decodeToString()
    private fun str(o: DataOutputStream, s: String) { val b = s.toByteArray(); o.writeInt(b.size); o.write(b) }

    fun writeResult(f: File, r: RawRun) = DataOutputStream(BufferedOutputStream(FileOutputStream(f), 1 shl 16)).use { o ->
        o.writeBoolean(r.ok); str(o, r.log); o.writeInt(r.plots.size)
        for (p in r.plots) { str(o, p.kind); o.writeInt(p.vectors.size); for ((n, v) in p.vectors) { str(o, n); o.writeInt(v.size); o.writeBoolean(v.im != null); doubles(o, v.re); v.im?.let { doubles(o, it) } } } }
    fun readResult(f: File): RawRun = DataInputStream(BufferedInputStream(FileInputStream(f), 1 shl 16)).use { i ->
        val ok = i.readBoolean(); val log = str(i)
        RawRun(List(i.readInt()) { val kind = str(i); Plot(kind, LinkedHashMap<String, Vec>().apply { repeat(i.readInt()) { val n = str(i); val size = i.readInt(); val cx = i.readBoolean(); put(n, Vec(doubles(i, size), if (cx) doubles(i, size) else null)) } }) }, log, ok) }
    private fun doubles(o: DataOutputStream, d: DoubleArray) { val b = java.nio.ByteBuffer.allocate(8 * 4096); var i = 0; while (i < d.size) { b.clear(); val n = minOf(4096, d.size - i); b.asDoubleBuffer().put(d, i, n); o.write(b.array(), 0, n * 8); i += n } }
    private fun doubles(s: DataInputStream, n: Int): DoubleArray { val d = DoubleArray(n); val b = ByteArray(8 * 4096); var i = 0; while (i < n) { val c = minOf(4096, n - i); s.readFully(b, 0, c * 8); java.nio.ByteBuffer.wrap(b).asDoubleBuffer().get(d, i, c); i += c }; return d }
}

/** Lives in the separate ":sim" process. If ngspice crashes, only this process goes; the editor carries on. */
class SimService : Service() {
    private lateinit var engine: SpiceEngine
    override fun onCreate() { super.onCreate(); System.loadLibrary("benchsim"); engine = SpiceEngine(File(applicationInfo.nativeLibraryDir).listFiles().orEmpty().filter { it.name.startsWith("libcm_") }.map { it.path }.sorted()) }
    private val binder = object : Binder() {
        private val lock = Any()
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean = when (code) {
            PID -> { reply!!.writeInt(Process.myPid()); true }
            PROGRESS -> { reply!!.writeInt(NativeSpice.progress()); true }
            CRASH -> { Process.sendSignal(Process.myPid(), 11); true } // Diagnostics uses this to prove the editor survives.
            RUN -> { val job = File(data.readString()!!); val out = File(data.readString()!!)
                val state = synchronized(lock) { try { val (l, c, lt) = Wire.readJob(job); Wire.writeResult(out, engine.run(l, c, lt)); DONE } catch (e: EngineDiedException) { out.writeText(e.log); DEAD } catch (e: Throwable) { out.writeText(e.toString()); FAILED } }
                reply!!.writeInt(state); if (state != DONE) Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 50); true }
            else -> super.onTransact(code, data, reply, flags)
        }
    }
    override fun onBind(i: Intent?): IBinder = binder
    companion object { const val PID = 1; const val PROGRESS = 2; const val RUN = 3; const val CRASH = 4; const val DONE = 0; const val DEAD = 1; const val FAILED = 2 }
}

/** The editor's side: one job at a time, the rest wait their turn. Stopping a run ends the process, the only way to interrupt ngspice safely. */
class SimClient(private val context: Context) : DeckRunner {
    private var binder: IBinder? = null; private var pid = 0; private var bound: ServiceConnection? = null
    private val dir = File(context.cacheDir, "sim").apply { deleteRecursively(); mkdirs() }; private val n = AtomicInteger()

    @Synchronized private fun connect(): IBinder {
        binder?.takeIf { it.isBinderAlive }?.let { return it }
        bound?.let { runCatching { context.unbindService(it) } }
        val got = LinkedBlockingQueue<IBinder>()
        val c = object : ServiceConnection { override fun onServiceConnected(n: ComponentName?, b: IBinder) { got.offer(b) }; override fun onServiceDisconnected(n: ComponentName?) { } }
        if (!context.bindService(Intent(context, SimService::class.java), c, Context.BIND_AUTO_CREATE)) throw EngineDiedException("Android refused to start the simulator")
        bound = c; val b = got.poll(20, TimeUnit.SECONDS) ?: throw EngineDiedException("The simulator did not start within 20 seconds")
        binder = b; pid = call(b, SimService.PID); return b
    }
    private fun call(b: IBinder, code: Int, vararg s: String): Int { val d = Parcel.obtain(); val r = Parcel.obtain(); try { s.forEach(d::writeString); b.transact(code, d, r, 0); return r.readInt() } finally { d.recycle(); r.recycle() } }

    /** Blocks until the run is finished, so call it away from the main thread. */
    override fun run(lines: List<String>, commands: List<String>, ltspice: Boolean): RawRun {
        val k = n.incrementAndGet(); val job = File(dir, "$k.job"); val out = File(dir, "$k.out")
        try {
            Wire.writeJob(job, lines, commands, ltspice)
            val state = try { call(connect(), SimService.RUN, job.path, out.path) } catch (e: DeadObjectException) { binder = null; throw EngineDiedException("The simulator process ended during the run.") }
            if (state != SimService.DONE) { binder = null; throw EngineDiedException(out.takeIf { it.exists() }?.readText().orEmpty()) }
            return Wire.readResult(out)
        } finally { job.delete(); out.delete() }
    }
    /** 0 to 1000, or null when nothing can be said. */
    fun progress(): Int? = runCatching { binder?.takeIf { it.isBinderAlive }?.let { call(it, SimService.PROGRESS) } }.getOrNull()?.takeIf { it in 0..1000 }
    fun stop() { if (pid != 0) Process.killProcess(pid); binder = null; pid = 0 }
    fun crash() { runCatching { binder?.transact(SimService.CRASH, Parcel.obtain(), null, IBinder.FLAG_ONEWAY) } }
}
