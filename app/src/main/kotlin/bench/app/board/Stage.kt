package bench.app.board

import android.view.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import bench.board.*
import com.google.android.filament.*
import com.google.android.filament.android.*
import com.google.android.filament.View as Pane
import java.nio.*
import kotlin.math.*

/** One piece to draw. [id] stays the same while the thing it belongs to exists, so moving it costs nothing. [tint] is red, green, blue and strength. */
class Shown(val id: Any, val piece: Piece, val tint: Int = 0)

/** The only place that talks to Filament. Everything is told in full each time; the stage works out what changed. */
class Stage(private val view: SurfaceView) : Choreographer.FrameCallback {
    private val engine = run { Filament.init(); Engine.create() }; private val renderer = engine.createRenderer(); private val scene = engine.createScene(); private val ui = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK); private val display = DisplayHelper(view.context)
    private var chain: SwapChain? = null; private val main = engine.createView(); private val loupe = engine.createView(); private val eye = engine.createCamera(engine.entityManager.create()); private val glass = engine.createCamera(engine.entityManager.create()); private val sun = engine.entityManager.create()
    private val materials = listOf("solid", "clear", "light").map { n -> val b = asset(n + ".filamat"); Material.Builder().payload(b, b.remaining()).build(engine) }
    private class Shape(val vertices: VertexBuffer, val indices: IndexBuffer, val box: Box) { var users = 0 }
    private class Actor(val key: String, val entity: Int, val look: MaterialInstance) { var at: M4? = null; var tint = -1; var glow: V3? = null }
    private val shapes = HashMap<String, Shape>(); private val actors = HashMap<Any, Actor>()
    private var wanted = 0; private var dead = false; private var room: IndirectLight; private val roomTexture: Texture
    /** How long the last frames took to prepare, in milliseconds, for the device check. */ val costs = ArrayDeque<Float>()
    var orbit: Orbit = Orbit(); set(v) { if (v != field) { field = v; ask() } }
    /** Where the camera was for the newest picture. What is drawn over the scene uses this too, so that both move together. */ var seen by mutableStateOf<Orbit?>(null); private set
    /** Shows this point enlarged in the square of [loupeSize] pixels at [loupeAt], measured from the top left. */
    var zoomOn: V3? = null; set(v) { if (v != field) { field = v; ask() } }
    var loupeAt = 0 to 0; var loupeSize = 1
    var place = bench.app.Studio(); set(v) { if (v != field) { field = v; light() } }
    private var grade: ColorGrading? = null

    init {
        val k = asset("studio.ktx"); val size = k.getInt(36); val levels = k.getInt(56); roomTexture = Texture.Builder().width(size).height(size).levels(levels).sampler(Texture.Sampler.SAMPLER_CUBEMAP).format(Texture.InternalFormat.R11F_G11F_B10F).build(engine); var at = 64 + k.getInt(60)
        for (l in 0 until levels) { val n = size shr l; val bytes = k.getInt(at) * 6; at += 4; val b = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder()); val from = k.duplicate(); from.position(at); from.limit(at + bytes); b.put(from).flip(); at += bytes; roomTexture.setImage(engine, l, 0, 0, 0, n, n, 6, Texture.PixelBufferDescriptor(b, Texture.Format.RGB, Texture.Type.UINT_10F_11F_11F_REV)) }
        room = IndirectLight.Builder().reflections(roomTexture).irradiance(3, SH).intensity(14_000f).build(engine); scene.indirectLight = room
        LightManager.Builder(LightManager.Type.DIRECTIONAL).color(1f, 0.985f, 0.965f).intensity(95_000f).direction(0.55f, -1f, -0.32f).castShadows(true).shadowOptions(LightManager.ShadowOptions().apply { mapSize = 2048 }).build(engine, sun); scene.addEntity(sun)
        for ((v, c) in listOf(main to eye, loupe to glass)) { v.scene = scene; v.camera = c; c.setExposure(16f, 1 / 125f, 100f); v.bloomOptions = Pane.BloomOptions().apply { enabled = true; strength = 0.12f }
            // Lettering and pins are thinner than a pixel from far away. Without several samples for each pixel they fall apart.
            v.multiSampleAntiAliasingOptions = Pane.MultiSampleAntiAliasingOptions().apply { enabled = true; sampleCount = 4 } }
        main.ambientOcclusionOptions = Pane.AmbientOcclusionOptions().apply { enabled = true; radius = 3f; power = 1.2f; lowPassFilter = Pane.QualityLevel.MEDIUM; upsampling = Pane.QualityLevel.HIGH }
        renderer.clearOptions = Renderer.ClearOptions().apply { clear = true; clearColor = doubleArrayOf(0.6, 0.62, 0.62, 1.0) }
        ui.renderCallback = object : UiHelper.RendererCallback {
            override fun onNativeWindowChanged(surface: Surface) { chain?.let(engine::destroySwapChain); chain = engine.createSwapChain(surface, ui.swapChainFlags); display.attach(renderer, view.display); pace(view.display.refreshRate); ask() }
            override fun onDetachedFromSurface() { display.detach(); chain?.let { engine.destroySwapChain(it); engine.flushAndWait() }; chain = null }
            override fun onResized(width: Int, height: Int) { main.viewport = Viewport(0, 0, width, height); ask() } }
        ui.attachTo(view)
    }
    private fun asset(n: String): ByteBuffer { val b = view.context.assets.open("scene/$n").use { it.readBytes() }; return ByteBuffer.allocateDirect(b.size).order(ByteOrder.nativeOrder()).put(b).also { it.flip() } }
    /** Every 25 points of brightness double the light, because eyes count that way too. */
    private fun light() { val k = 2f.pow((place.light - 70) / 25f); room.intensity = 14_000f * k; val m = engine.lightManager; val s = m.getInstance(sun); m.setIntensity(s, 95_000f * k); m.setShadowCaster(s, place.shadows); val a = Math.toRadians(place.from.toDouble()); m.setDirection(s, -cos(a).toFloat() * 0.63f, -1f, sin(a).toFloat() * 0.63f)
        // Everything gets warmer or colder together, as with a camera that is set for white light.
        val old = grade; grade = if (place.warmth == 50) null else ColorGrading.Builder().whiteBalance((place.warmth - 50) / 50f * 0.7f, 0f).build(engine); main.colorGrading = grade; loupe.colorGrading = grade; old?.let(engine::destroyColorGrading); ask() }

    /** A bench that moves is drawn as sharply as the graphics chip manages at about 60 pictures a second. The last picture before it stands still has every pixel. */
    private var swift = false; set(v) { if (v != field) { field = v; main.dynamicResolutionOptions = Pane.DynamicResolutionOptions().apply { enabled = v; minScale = 0.5f; maxScale = 1f; quality = Pane.QualityLevel.MEDIUM } } }
    private fun pace(hertz: Float) { renderer.setFrameRateOptions(Renderer.FrameRateOptions().apply { interval = (hertz / 60f).roundToInt().coerceAtLeast(1) }) }
    /** Draws a few frames, because a new surface or shadow needs more than one to settle. */
    fun ask() { if (dead) return; if (wanted == 0) Choreographer.getInstance().postFrameCallback(this); wanted = 3 }
    override fun doFrame(time: Long) {
        if (dead) return; val c = chain; if (c == null || !ui.isReadyToRender) { wanted = 0; return }; wanted--; if (wanted > 0) Choreographer.getInstance().postFrameCallback(this)
        val t = System.nanoTime(); swift = wanted > 0; if (!renderer.beginFrame(c, time)) { if (wanted == 0) ask(); return }
        // The drawing over the scene comes later in this same turn of the screen, but only if it hears of the change now.
        if (seen != orbit) { seen = orbit; Snapshot.sendApplyNotifications() }; aim(eye, orbit); veins.forEach { it.thin(orbit) }; renderer.render(main)
        zoomOn?.let { p -> val s = loupeSize; loupe.viewport = Viewport(loupeAt.first, main.viewport.height - loupeAt.second - s, s, s); aim(glass, orbit.copy(at = p, far = 52f, w = 1f, h = 1f, pitch = orbit.pitch.coerceAtLeast(0.9f))); renderer.render(loupe) }
        renderer.endFrame(); costs += (System.nanoTime() - t) / 1e6f; if (costs.size > 600) costs.removeFirst()
    }
    private fun aim(c: Camera, o: Orbit) { val e = o.eye; val u = o.up; c.setProjection(Math.toDegrees(o.fov.toDouble()), (o.w / o.h).toDouble(), (o.far * 0.05).coerceAtLeast(2.0), o.far * 12.0 + 1500, Camera.Fov.VERTICAL); c.lookAt(e.x.toDouble(), e.y.toDouble(), e.z.toDouble(), o.at.x.toDouble(), o.at.y.toDouble(), o.at.z.toDouble(), u.x.toDouble(), u.y.toDouble(), u.z.toDouble()) }

    fun show(all: List<Shown>) { val seen = HashSet<Any>(all.size * 2)
        for (s in all) { seen += s.id; val p = s.piece; var a = actors[s.id]; if (a != null && a.key != p.key) { drop(a); a = null }
            if (a == null) { a = enter(p); actors[s.id] = a }
            if (a.at != p.at) { a.at = p.at; val t = engine.transformManager; t.setTransform(t.getInstance(a.entity), p.at.m) }
            if (a.tint != s.tint) { a.tint = s.tint; val c = Colors.toLinear(Colors.RgbType.SRGB, (s.tint shr 16 and 255) / 255f, (s.tint shr 8 and 255) / 255f, (s.tint and 255) / 255f, null); a.look.setParameter("tint", c[0], c[1], c[2], (s.tint ushr 24) / 255f) }
            if (p.clear && (a.glow != p.glow || a.glow == null)) { val g = p.glow ?: V3(0f, 0f, 0f); a.glow = g; a.look.setParameter("glow", g.x, g.y, g.z) } }
        actors.entries.removeAll { (k, a) -> (k !in seen).also { if (it) drop(a) } }; ask() }
    private fun enter(p: Piece): Actor { val s = shapes.getOrPut(p.key) { upload(Mesher().apply(p.build).build()) }; s.users++; val e = engine.entityManager.create(); val m = materials[if (p.clear) 1 else 0].createInstance()
        RenderableManager.Builder(1).boundingBox(s.box).material(0, m).geometry(0, RenderableManager.PrimitiveType.TRIANGLES, s.vertices, s.indices).castShadows(!p.clear && !p.key.startsWith("table")).receiveShadows(true).build(engine, e); engine.transformManager.create(e); scene.addEntity(e); return Actor(p.key, e, m) }
    private fun drop(a: Actor) { scene.remove(a.entity); engine.destroyEntity(a.entity); engine.entityManager.destroy(a.entity); engine.destroyMaterialInstance(a.look)
        // Wires and pictures on displays all differ, so theirs go at once. shortcut: other shapes stay until the view closes; limit them when projects hold thousands of kinds.
        val s = shapes.getValue(a.key); if (--s.users == 0 && (a.key.startsWith("wire") || a.key.startsWith("screen"))) { engine.destroyVertexBuffer(s.vertices); engine.destroyIndexBuffer(s.indices); shapes.remove(a.key) } }
    private fun upload(m: Mesh): Shape { val n = m.corners; fun f(a: FloatArray) = ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(a).also { it.flip() }
        val v = VertexBuffer.Builder().vertexCount(n).bufferCount(4).attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 12).attribute(VertexBuffer.VertexAttribute.TANGENTS, 1, VertexBuffer.AttributeType.FLOAT4, 0, 16)
            .attribute(VertexBuffer.VertexAttribute.COLOR, 2, VertexBuffer.AttributeType.UBYTE4, 0, 4).normalized(VertexBuffer.VertexAttribute.COLOR).attribute(VertexBuffer.VertexAttribute.UV0, 3, VertexBuffer.AttributeType.FLOAT2, 0, 8).build(engine)
        v.setBufferAt(engine, 0, f(m.positions)); v.setBufferAt(engine, 1, f(m.tangents())); v.setBufferAt(engine, 2, ByteBuffer.allocateDirect(m.colours.size).put(m.colours).also { it.flip() }); v.setBufferAt(engine, 3, f(m.finish))
        val i = IndexBuffer.Builder().indexCount(m.indices.size).bufferType(IndexBuffer.Builder.IndexType.UINT).build(engine); i.setBuffer(engine, ByteBuffer.allocateDirect(m.indices.size * 4).order(ByteOrder.nativeOrder()).asIntBuffer().put(m.indices).also { it.flip() })
        val c = (m.low + m.high) * 0.5f; val h = (m.high - m.low) * 0.5f; return Shape(v, i, Box(c.x, c.y, c.z, h.x, h.y, h.z)) }

    /** The moving current: [open] in wires that can be seen, [hidden] in metal under the board and inside parts, which shines through. Both are in the scene itself, so they cannot lag behind it. */
    fun flow(open: Beads?, hidden: Beads?) { if (dead) return; veins[0].show(open); veins[1].show(hidden); ask() }
    /** One set of ribbons. [mm] is the width in the scene, [dp] the least width on the screen. */
    private inner class Veins(private val mm: Float, private val dp: Float, lift: Float, through: Boolean) { private val look = materials[2].createInstance().apply { setParameter("lift", lift); if (through) setDepthCulling(false) }
        private val entity = engine.entityManager.create(); private val order = if (through) 6 else 7; private var room = 0; private var corners: VertexBuffer? = null; private var triangles: IndexBuffer? = null; private var on = false; /* Memory that the graphics chip has finished reading. */ private val spare = ArrayDeque<ByteBuffer>()
        fun thin(o: Orbit) { look.setParameter("width", mm / 2, dp * view.resources.displayMetrics.density / 2 / o.scale(1f)) }
        fun show(b: Beads?) { val n = b?.corners ?: 0; if (n == 0) { if (on) scene.remove(entity); on = false; return }
            if (n > room) { free(); room = maxOf(n + n / 2, 1024) / 4 * 4; corners = VertexBuffer.Builder().vertexCount(room).bufferCount(1).attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, STRIDE).attribute(VertexBuffer.VertexAttribute.CUSTOM0, 0, VertexBuffer.AttributeType.FLOAT4, 12, STRIDE)
                    .attribute(VertexBuffer.VertexAttribute.UV0, 0, VertexBuffer.AttributeType.FLOAT2, 28, STRIDE).attribute(VertexBuffer.VertexAttribute.COLOR, 0, VertexBuffer.AttributeType.FLOAT4, 36, STRIDE).build(engine)
                val i = ByteBuffer.allocateDirect(room * 6).order(ByteOrder.nativeOrder()); for (q in 0 until room / 4) for (k in ORDER) i.putInt(q * 4 + k); i.flip(); triangles = IndexBuffer.Builder().indexCount(room / 4 * 6).bufferType(IndexBuffer.Builder.IndexType.UINT).build(engine).also { it.setBuffer(engine, i) }
                RenderableManager.Builder(1).culling(false).boundingBox(Box(0f, 0f, 0f, 1f, 1f, 1f)).priority(order).castShadows(false).receiveShadows(false).material(0, look).geometry(0, RenderableManager.PrimitiveType.TRIANGLES, corners!!, triangles!!).build(engine, entity) }
            val d = spare.removeFirstOrNull()?.takeIf { it.capacity() >= n * STRIDE } ?: ByteBuffer.allocateDirect(room * STRIDE).order(ByteOrder.nativeOrder()); d.clear(); d.asFloatBuffer().put(b!!.data, 0, n * Beads.FLOATS); d.limit(n * STRIDE)
            corners!!.setBufferAt(engine, 0, d, 0, n * STRIDE, hand) { spare += d }; val m = engine.renderableManager; m.setGeometryAt(m.getInstance(entity), 0, RenderableManager.PrimitiveType.TRIANGLES, corners!!, triangles!!, 0, n / 4 * 6); if (!on) scene.addEntity(entity); on = true }
        private fun free() { if (on) scene.remove(entity); on = false; engine.renderableManager.destroy(entity); corners?.let(engine::destroyVertexBuffer); triangles?.let(engine::destroyIndexBuffer); corners = null; triangles = null; spare.clear() }
        fun close() { free(); engine.entityManager.destroy(entity); engine.destroyMaterialInstance(look) } }
    private val hand = android.os.Handler(android.os.Looper.getMainLooper())
    private val veins = listOf(Veins(1.05f, 2f, 1.2f, false), Veins(0.7f, 1.5f, 0f, true))

    fun close() { if (dead) return; dead = true; Choreographer.getInstance().removeFrameCallback(this); ui.detach()
        // The engine refuses to let go of a material while a piece still wears it, and ends the whole app.
        actors.values.forEach(::drop); actors.clear(); veins.forEach { it.close() }; engine.destroy() }

    private companion object {
        private const val STRIDE = Beads.FLOATS * 4; private val ORDER = intArrayOf(0, 1, 2, 2, 1, 3)
        // The soft part of the room's light, as cmgen worked it out from tools/studio.py: nine terms of red, green and blue.
        private val SH = floatArrayOf(1.25902f, 1.24858f, 1.24418f, 0.903801f, 0.903801f, 0.899552f, 0.0846341f, 0.0856489f, 0.0878529f, 0.00413888f, -0.00593005f, -0.0175992f, 0.0924557f, 0.0856696f, 0.0760788f, -0.0815866f, -0.0791458f, -0.0733465f, -0.0435838f, -0.0440065f, -0.0435831f, -0.195473f, -0.193585f, -0.18903f, -0.0897859f, -0.0867566f, -0.0820407f) }
}
