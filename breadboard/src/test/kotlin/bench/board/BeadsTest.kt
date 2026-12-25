package bench.board

import kotlin.test.*

class BeadsTest {
    private fun Beads.at(i: Int) = V3(data[i * Beads.FLOATS], data[i * Beads.FLOATS + 1], data[i * Beads.FLOATS + 2])
    private fun Beads.way(i: Int) = V3(data[i * Beads.FLOATS + 3], data[i * Beads.FLOATS + 4], data[i * Beads.FLOATS + 5])
    @Test fun `a ribbon stays whole around a corner`() { val b = Beads(); b.line(listOf(V3(0f, 0f, 0f), V3(10f, 0f, 0f), V3(10f, 0f, 0f), V3(10f, 0f, 10f)), 1f, 0x80FF0000.toInt()); assertEquals(8, b.corners)
        assertEquals(b.at(2), b.at(4)); assertEquals(b.way(2), b.way(4)); assertEquals(1f, b.data[9]); assertEquals(128 / 255f, b.data[12]) }
    @Test fun `it grows, starts over, and leaves out what has no length`() { val b = Beads(); repeat(1000) { b.disc(V3(it.toFloat(), 0f, 0f), 1f, -1) }; assertEquals(4000, b.corners); assertEquals(999f, b.at(3999).x); b.clear(); b.line(listOf(V3(1f, 1f, 1f), V3(1f, 1f, 1f)), 1f, -1); assertEquals(0, b.corners) }
}
