package bench.app.sim

import android.app.Service
import android.content.*
import android.os.*
import bench.sim.*
import java.io.*
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicInteger

/**
 * Jobs and results travel as files: a waveform can be far larger than Android lets one message be. The simulator may not open any file
 * of the app, so the editor opens these two and hands them over.
 * Both ends are this app, so the format is plain and has no versions.
 */
object Wire {
    fun writeJob(f: OutputStream, lines: List<String>, commands: List<String>, lt: Boolean) = DataOutputStream(BufferedOutputStream(f)).use { o -> for (l in listOf(lines, commands)) { o.writeInt(l.size); l.forEach { s -> val b = s.toByteArray(); o.writeInt(b.size); o.write(b) } }; o.writeBoolean(lt) }
    fun readJob(f: InputStream): Triple<List<String>, List<String>, Boolean> = DataInputStream(BufferedInputStream(f)).use { i -> fun list() = List(i.readInt()) { str(i) }
        Triple(list(), list(), i.readBoolean()) }
    fun writeLive(f: OutputStream, j: LiveJob) = DataOutputStream(BufferedOutputStream(f)).use { o -> fun list(l: List<String>) { o.writeInt(l.size); l.forEach { str(o, it) } }; list(j.lines); list(j.wanted); o.writeInt(j.starts.size); for (s in j.starts) { str(o, s.command); list(s.extra); o.writeDouble(s.enough) }; o.writeBoolean(j.ltspice) }
    fun readLive(f: InputStream): LiveJob = DataInputStream(BufferedInputStream(f)).use { i -> fun list() = List(i.readInt()) { str(i) }
        LiveJob(list(), list(), List(i.readInt()) { LiveStart(str(i), list(), i.readDouble()) }, i.readBoolean()) }
    private fun str(i: DataInputStream) = ByteArray(i.readInt()).also(i::readFully).decodeToString()
    private fun str(o: DataOutputStream, s: String) { val b = s.toByteArray(); o.writeInt(b.size); o.write(b) }

    fun writeResult(f: OutputStream, r: RawRun) = DataOutputStream(BufferedOutputStream(f, 1 shl 16)).use { o ->
        o.writeBoolean(r.ok); str(o, r.log); o.writeInt(r.plots.size)
        for (p in r.plots) { str(o, p.kind); o.writeInt(p.vectors.size); for ((n, v) in p.vectors) { str(o, n); o.writeInt(v.size); o.writeBoolean(v.im != null); doubles(o, v.re); v.im?.let { doubles(o, it) } } }; o.writeInt(r.chips.size); for (c in r.chips) { str(o, c.ref); str(o, c.said); str(o, c.remarks.joinToString("\n")) } }
    fun readResult(f: InputStream): RawRun = DataInputStream(BufferedInputStream(f, 1 shl 16)).use { i ->
        val ok = i.readBoolean(); val log = str(i)
        RawRun(List(i.readInt()) { val kind = str(i); Plot(kind, LinkedHashMap<String, Vec>().apply { repeat(i.readInt()) { val n = str(i); val size = i.readInt(); val cx = i.readBoolean(); put(n, Vec(doubles(i, size), if (cx) doubles(i, size) else null)) } }) }, log, ok, List(i.readInt()) { ChipOutput(str(i), str(i), str(i).lines().filter { it.isNotEmpty() }) }) }
    private fun doubles(o: DataOutputStream, d: DoubleArray) { val b = java.nio.ByteBuffer.allocate(8 * 4096); var i = 0; while (i < d.size) { b.clear(); val n = minOf(4096, d.size - i); b.asDoubleBuffer().put(d, i, n); o.write(b.array(), 0, n * 8); i += n } }
    private fun doubles(s: DataInputStream, n: Int): DoubleArray { val d = DoubleArray(n); val b = ByteArray(8 * 4096); var i = 0; while (i < n) { val c = minOf(4096, n - i); s.readFully(b, 0, c * 8); java.nio.ByteBuffer.wrap(b).asDoubleBuffer().get(d, i, c); i += c }; return d }
}

/** Lives in the separate ":sim" process. If ngspice crashes, only this process goes; the editor carries on. */
class SimService : Service() {
    private lateinit var engine: SpiceEngine
    override fun onCreate() { super.onCreate(); System.loadLibrary("benchsim"); engine = SpiceEngine(File(applicationInfo.nativeLibraryDir).listFiles().orEmpty().filter { it.name.startsWith("libcm_") }.map { it.path }.sorted()) }
    private val binder = object : Binder() {
        private val lock = Any(); private var live: LiveRun? = null
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean = when (code) {
            PROGRESS -> { reply!!.writeInt(NativeSpice.progress()); true }
            STOP -> { Process.killProcess(Process.myPid()); true } // The editor may not end a sandboxed process, so it asks. ngspice is busy on another thread.
            CRASH -> { Process.sendSignal(Process.myPid(), 11); true } // Diagnostics uses this to prove the editor survives.
            RUN -> { val job = ParcelFileDescriptor.CREATOR.createFromParcel(data); val out = ParcelFileDescriptor.CREATOR.createFromParcel(data); fun say(s: String) = ParcelFileDescriptor.AutoCloseOutputStream(out).use { it.write(s.toByteArray()) }
                val state = synchronized(lock) { try { val (l, c, lt) = Wire.readJob(ParcelFileDescriptor.AutoCloseInputStream(job)); Wire.writeResult(ParcelFileDescriptor.AutoCloseOutputStream(out), engine.run(l, c, lt)); DONE } catch (e: EngineDiedException) { say(e.log); DEAD } catch (e: Throwable) { runCatching { say(e.toString()) }; FAILED } }
                reply!!.writeInt(state); if (state != DONE) Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 50); true }
            LIVE -> { val job = ParcelFileDescriptor.CREATOR.createFromParcel(data); val memory = SharedMemory.CREATOR.createFromParcel(data); live?.end(); val j = Wire.readLive(ParcelFileDescriptor.AutoCloseInputStream(job))
                live = LiveRun(engine, j, memory.mapReadWrite(), lock) { Process.killProcess(Process.myPid()) }; reply!!.writeInt(DONE); true }
            ORDER -> { data.readString()?.let { live?.order(it) }; true }
            else -> super.onTransact(code, data, reply, flags)
        }
    }
    override fun onBind(i: Intent?): IBinder = binder
    companion object { const val PROGRESS = 2; const val RUN = 3; const val CRASH = 4; const val STOP = 5; const val LIVE = 6; const val ORDER = 7; const val DONE = 0; const val DEAD = 1; const val FAILED = 2 }
}

/** The editor's side: one job at a time, the rest wait their turn. Stopping a run ends the process, the only way to interrupt ngspice safely. */
class SimClient(private val context: Context) : DeckRunner, LiveRunner {
    private var binder: IBinder? = null; private var bound: ServiceConnection? = null
    private val dir = File(context.cacheDir, "sim").apply { deleteRecursively(); mkdirs() }; private val n = AtomicInteger()

    @Synchronized private fun connect(): IBinder {
        binder?.takeIf { it.isBinderAlive }?.let { return it }
        bound?.let { runCatching { context.unbindService(it) } }
        val got = LinkedBlockingQueue<IBinder>()
        val c = object : ServiceConnection { override fun onServiceConnected(n: ComponentName?, b: IBinder) { got.offer(b) }; override fun onServiceDisconnected(n: ComponentName?) { } }
        if (!context.bindService(Intent(context, SimService::class.java), c, Context.BIND_AUTO_CREATE)) throw EngineDiedException("Android refused to start the simulator")
        bound = c; val b = got.poll(20, TimeUnit.SECONDS) ?: throw EngineDiedException("The simulator did not start within 20 seconds")
        binder = b; return b
    }
    private fun call(b: IBinder, code: Int, vararg f: ParcelFileDescriptor): Int { val d = Parcel.obtain(); val r = Parcel.obtain(); try { f.forEach { it.writeToParcel(d, 0) }; b.transact(code, d, r, 0); return r.readInt() } finally { d.recycle(); r.recycle() } }

    private class Remote(private val binder: IBinder, private val shared: SharedMemory, override val memory: java.nio.ByteBuffer) : LiveLink { private var ended = false
        override val alive get() = !ended && binder.isBinderAlive && LiveMemory(memory).state < LiveMemory.ENDED
        override fun order(o: String) { val d = Parcel.obtain(); try { d.writeString(o); binder.transact(SimService.ORDER, d, null, IBinder.FLAG_ONEWAY) } catch (e: RemoteException) { } finally { d.recycle() } }
        // The memory stays mapped until it is garbage: somebody may still be reading the last picture.
        override fun end() { if (ended) return; ended = true; order(SpiceEngine.END); shared.close() } }
    @Volatile private var running: LiveLink? = null
    override fun live(job: LiveJob): LiveLink { running?.end(); val f = File(dir, "${n.incrementAndGet()}.live"); val m = SharedMemory.create("bench-live", 16 shl 20)
        try { Wire.writeLive(FileOutputStream(f), job); val b = connect(); val d = Parcel.obtain(); val r = Parcel.obtain()
            try { ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { i -> i.writeToParcel(d, 0); m.writeToParcel(d, 0); b.transact(SimService.LIVE, d, r, 0) } } catch (e: DeadObjectException) { binder = null; throw EngineDiedException("The simulator process ended.") } finally { d.recycle(); r.recycle() }
            return Remote(b, m, m.mapReadWrite()).also { running = it } } catch (e: Exception) { m.close(); throw e } finally { f.delete() } }

    /** Blocks until the run is finished, so call it away from the main thread. */
    override fun run(lines: List<String>, commands: List<String>, ltspice: Boolean): RawRun {
        running?.end(); val k = n.incrementAndGet(); val job = File(dir, "$k.job"); val out = File(dir, "$k.out")
        try {
            Wire.writeJob(FileOutputStream(job), lines, commands, ltspice)
            val state = try { val b = connect(); ParcelFileDescriptor.open(job, ParcelFileDescriptor.MODE_READ_ONLY).use { i -> ParcelFileDescriptor.open(out, ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_CREATE).use { o -> call(b, SimService.RUN, i, o) } } } catch (e: DeadObjectException) { binder = null; throw EngineDiedException("The simulator process ended during the run.") }
            if (state != SimService.DONE) { binder = null; throw EngineDiedException(out.takeIf { it.exists() }?.readText().orEmpty()) }
            return Wire.readResult(FileInputStream(out))
        } finally { job.delete(); out.delete() }
    }
    /** 0 to 1000, or null when nothing can be said. */
    fun progress(): Int? = runCatching { binder?.takeIf { it.isBinderAlive }?.let { call(it, SimService.PROGRESS) } }.getOrNull()?.takeIf { it in 0..1000 }
    fun stop() { runCatching { binder?.transact(SimService.STOP, Parcel.obtain(), null, IBinder.FLAG_ONEWAY) }; binder = null }
    fun crash() { runCatching { binder?.transact(SimService.CRASH, Parcel.obtain(), null, IBinder.FLAG_ONEWAY) } }
}
