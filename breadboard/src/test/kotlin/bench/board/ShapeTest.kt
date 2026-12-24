package bench.board

import bench.library.PartLibrary
import bench.model.*
import kotlin.math.abs
import kotlin.test.*

class ShapeTest {
    private val lib = PartLibrary.bundled()
    private fun all() = lib.parts.values.flatMap { d -> (d.packages.map { it.id }.ifEmpty { listOf(null) }).map { d to Part(PartId("x"), "X1", d.id, pkg = it) } }

    @Test fun `every part of the library has a body with one leg for every pad`() {
        for ((d, p) in all()) { val pads = d.physical(p).pads.size
            when (val l = shapeOf(d, p).legs) { is Fixed -> { assertEquals(pads, l.pins.size, "${d.id.v} ${p.pkg}"); assertEquals(pads, l.pins.toSet().size, "${d.id.v}: two pins in one hole"); assertEquals(Cell(0, 0), l.pins[0].takeIf { p.pkg !in setOf("RELAY-SRD") } ?: Cell(0, 0)) }; is Bent -> assertEquals(2, pads, d.id.v); is Free -> assertEquals(pads, l.posts.size, d.id.v) } }
    }

    @Test fun `every surface faces outwards and every mesh is of a sane size`() {
        val seen = HashSet<String>(); var corners = 0; val wrong = ArrayList<String>()
        for ((d, p) in all()) { val s = shapeOf(d, p); val spans = (s.legs as? Bent)?.let { listOf(1, it.span, it.max) } ?: listOf(0)
            for (span in spans) for (piece in s.draw(Look(p, d, span * PITCH))) if (seen.add(piece.key)) { val m = Mesher().apply(piece.build).build(); corners = maxOf(corners, m.corners)
                assertTrue(m.indices.isNotEmpty() && m.positions.all { it.isFinite() } && m.normals.all { it.isFinite() }, piece.key); assertTrue(m.corners < 60_000, "${piece.key} has ${m.corners} corners")
                fun v(a: FloatArray, i: Int) = V3(a[i * 3], a[i * 3 + 1], a[i * 3 + 2])
                var bad = 0
                for (t in m.indices.indices step 3) { val (a, b, c) = List(3) { m.indices[t + it] }; val n = (v(m.positions, b) - v(m.positions, a)) cross (v(m.positions, c) - v(m.positions, a)); if (n.length > 1e-5f && (n.unit() dot v(m.normals, a).let { it + v(m.normals, b) + v(m.normals, c) }.unit()) < 0.2f) bad++ }
                if (bad > 0) wrong += "${piece.key} $bad" } }
        assertEquals(emptyList(), wrong, "faces inside out")
        println("${seen.size} meshes, the largest has $corners corners")
    }

    @Test fun `normals survive the trip through the renderer's form`() {
        val m = Mesher().apply { cylinder(3f, 0f, 5f, 0.5f) }.build(); val q = m.tangents()
        for (i in 0 until m.corners) { val (x, y, z, w) = List(4) { q[i * 4 + it] }; val n = V3(2 * (x * z + w * y), 2 * (y * z - w * x), 1 - 2 * (x * x + y * y)); assertTrue((n - V3(m.normals[i * 3], m.normals[i * 3 + 1], m.normals[i * 3 + 2])).length < 0.01f, "corner $i") }
    }

    @Test fun `resistor rings and capacitor codes`() {
        fun c(vararg i: Int) = i.map { codes[it] }
        assertEquals(c(4, 7, 2) + GOLD, rings(4700.0, null)); assertEquals(c(1, 0, 0, 2, 1), rings(10_000.0, 0.01)); assertEquals(c(2, 2) + GOLD + GOLD, rings(2.2, 0.05)); assertEquals(c(1, 0, 5) + GOLD, rings(999_999.0, null))
        assertEquals("104", capCode(100e-9)); assertEquals("22", capCode(22e-12)); assertEquals("103", capCode(9.99e-9 + 0.01e-9)); assertEquals("471", capCode(470e-12))
    }

    @Test fun `a move and a turn can be undone`() { val m = M4.move(3f, 4f, 5f) * M4.turnY(1f) * M4.turnX(0.4f); val p = V3(1f, 2f, 3f); assertTrue((m.back().point(m.point(p)) - p).length < 1e-4f); assertTrue(abs(M4.turnY(PI_F / 2).point(V3(1f, 0f, 0f)).z - 1) < 1e-5f, "clockwise from above") }
}
