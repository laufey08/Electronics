package bench.board

import bench.model.PartDefinition

/** Ready-made boards. The outlines and pin places are the usual ones; the look is our own. */
private const val BOARD_BLUE = 0x0C5C78; private const val STEEL = 0xC6CACE

private fun Mesher.steel() = paint(STEEL, 0.28f, 1f)
private fun Mesher.ink() = plastic(0xEDF1F2, 0.6f)
/** A flat square chip with legs all around, turned by [a]. */
private fun Mesher.quad(x: Float, y: Float, z: Float, s: Float, name: String, a: Float = 0f) = at(M4.move(x, y, z) * M4.turnY(a)) { tin(); for (k in -3..3) for (e in listOf(-1, 1)) { box(0.3f, 0.05f, 0.35f, 1f, x = k * s / 8, z = e * (s / 2 + 0.4f)); box(1f, 0.05f, 0.35f, 0.3f, x = e * (s / 2 + 0.4f), z = k * s / 8) }; plastic(); box(s, 0.15f, 1.15f, s, 0.12f); plastic(0xBFC1C4); text(name, s * 0.16f, 0f, 1.16f, fit = s * 0.85f) }
private fun Mesher.lamp(x: Float, y: Float, z: Float, c: Int, name: String) { plastic(c, 0.3f); box(1.6f, y, y + 0.6f, 0.8f, 0.1f, x = x, z = z); ink(); text(name, 1.1f, x + 2.4f, y + 0.02f, z) }
private fun Mesher.push(x: Float, y: Float, z: Float, s: Float) { steel(); box(s, y, y + s * 0.4f, s, 0.15f, x = x, z = z); plastic(0xC7402F, 0.4f); at(x, y + s * 0.4f, z) { cylinder(s * 0.28f, 0f, s * 0.2f, 0.1f) } }
/** A metal USB socket that opens towards [way] along x. */
private fun Mesher.socket(x: Float, y: Float, z: Float, l: Float, h: Float, d: Float, way: Int) { steel(); box(l, y, y + h, d, 0.25f, x = x, z = z); plastic(0x15161A); box(0.05f, y + h * 0.16f, y + h * 0.84f, d * 0.78f, x = x + way * (l / 2 + 0.01f), z = z); plastic(0xE9EBE6); box(0.06f, y + h * 0.4f, y + h * 0.6f, d * 0.5f, x = x + way * (l / 2 + 0.03f), z = z) }

/** Pin places on the big board in millimetres from its lower left corner, in the order of the pads. */
private val unoPins = List(14) { 27.94f + it * 2.54f + (if (it >= 8) 2.54f else 0f) to 2.54f } + List(8) { 63.5f - it * 2.54f to 50.8f } + List(10) { 41.656f - it * 2.54f to 50.8f }
private val unoNames = "- IOREF RESET 3V3 5V GND GND VIN A0 A1 A2 A3 A4 A5 0 1 2 3 4 5 6 7 8 9 10 11 12 13 GND AREF SDA SCL".split(" ")
private val megaPins = unoPins.take(8) + List(16) { 50.8f + it * 2.54f + (if (it >= 8) 2.54f else 0f) to 2.54f } + unoPins.drop(14) + List(8) { 68.58f + it * 2.54f to 50.8f } + List(36) { 93.98f + it % 2 * 2.54f to 45.72f - it / 2 * 2.54f }
private val megaNames = unoNames.take(8) + List(16) { "A$it" } + unoNames.drop(14).map { if (it == "SDA") "20" else if (it == "SCL") "21" else it } + (14..21).map { "$it" } + listOf("5V", "5V") + (22..53).map { "$it" } + listOf("GND", "GND")
/** The Uno and the Mega: the same on the left, the Mega goes on to the right. */
private fun big(mega: Boolean): Shape { val top = 13f; val holes = if (mega) megaPins else unoPins; val names = if (mega) megaNames else unoNames; val long = if (mega) 101.6f else 68.58f; val mid = long / 2; val posts = holes.map { (x, y) -> V3(x - mid, top, 26.67f - y) }
    return Shape(Free(posts), V3(long + 7.4f, 15f, 53.4f)) { listOf(Piece(if (mega) "mega" else "uno") { val y = 4.6f; fun x(v: Float) = v - mid
        fun z(v: Float) = 26.67f - v
        plastic(0x2C2D31); for (sx in listOf(5.3f - mid, mid - 5.3f)) for (sz in listOf(-21f, 21f)) at(sx, 0f, sz) { cylinder(2.4f, 0f, 3f, 0.3f, 16) }
        // One corner of the outline steps back, as on the real board.
        plastic(BOARD_BLUE, 0.35f); prism(listOf(0f to 0f, long - 2.54f to 0f, long - 2.54f to 1.27f, long to 3.81f, long to 38.1f, long - 2.54f to 40.64f, long - 2.54f to 51.8f, long - 4.08f to 53.34f, 0f to 53.34f).map { (a, b) -> x(a) to z(b) }.reversed(), 3f, y, 0.05f)
        socket(x(1.2f), y, z(38.1f), 16f, 10.8f, 12f, -1); plastic(0x18191C); box(13.5f, y, y + 10.9f, 9f, 0.4f, x = x(4.7f), z = z(7.6f)); at(M4.move(x(-2.06f), y + 6.4f, z(7.6f)) * M4.turnZ(PI_F / 2)) { plastic(0x050506); cylinder(3.2f, 0f, 0.03f); steel(); cylinder(1f, 0f, 0.06f) }
        // The sockets for wires, one opening for each pin.
        var from = 0; for (n in if (mega) listOf(8, 8, 8, 8, 10, 8, 36) else listOf(8, 6, 8, 10)) { val own = holes.subList(from, from + n); from += n; val xs = own.map { it.first }; val zs = own.map { it.second }; plastic(0x1D1E22, 0.5f); box(xs.max() - xs.min() + 2.54f, y, top, zs.max() - zs.min() + 2.5f, 0.1f, x = x((xs.min() + xs.max()) / 2), z = z((zs.min() + zs.max()) / 2)); for ((q, v) in own) { paint(GOLD, 0.4f, 1f); box(1.1f, top, top + 0.02f, 1.1f, x = x(q), z = z(v)); plastic(0x060607); box(0.75f, top + 0.02f, top + 0.03f, 0.75f, x = x(q), z = z(v)) } }
        ink(); for ((i, p) in holes.withIndex()) if (p.first > 93f) text(names[i], 1.05f, x(p.first) + (if (p.first < 95f) -2.4f else 2.4f), y + 0.02f, z(p.second), fit = 1.9f) else at(M4.move(x(p.first), y + 0.02f, z(p.second) + if (p.second > 20) 3.6f else -3.8f) * M4.turnY(-PI_F / 2)) { text(names[i], 1.15f, fit = 3.6f) }
        text(if (mega) "MEGA" else "UNO", 4f, x(50f), y + 0.02f, z(38f)); text("DIGITAL", 1.3f, x(45f), y + 0.02f, z(43f)); text("POWER", 1.3f, x(37f), y + 0.02f, z(8.7f)); text("ANALOG IN", 1.3f, x(57f), y + 0.02f, z(8.7f))
        // The microcontroller in its own socket.
        if (mega) quad(x(58f), y, z(25f), 14f, "ATmega2560", PI_F / 4) else at(x(44.5f), y, z(21f)) { plastic(0x26272B); box(36f, 0f, 3.6f, 9.4f, 0.15f); tin(); for (k in 0..13) for (e in listOf(-1, 1)) { box(1.2f, 3.6f, 5f, 0.5f, x = (k - 6.5f) * 2.54f, z = e * 3.9f); box(1.2f, 4.7f, 5f, 0.9f, x = (k - 6.5f) * 2.54f, z = e * 3.7f) }; plastic(BLACK, 0.55f); box(35f, 4f, 7.4f, 6.9f, 0.3f); plastic(0x0C0C0E); at(-16.6f, 7.41f, 0f) { cylinder(1.1f, 0f, 0.01f) }; plastic(0xBFC1C4); text("ATmega328P", 2.1f, 0f, 7.42f) }
        steel(); rounded(11f, y, y + 3.6f, 4.6f, 2.2f, 0.3f, x(22f), z(27f)); quad(x(21f), y, z(38f), 7f, "USB"); push(x(6f), y, z(48.6f), 6f); lamp(x(27f), y, z(44f), 0xF2C230, "L"); lamp(x(27f), y, z(33.5f), 0xF2C230, "TX"); lamp(x(27f), y, z(30.6f), 0xF2C230, "RX"); lamp(x(if (mega) 78f else 61f), y, z(32f), 0x3FBF5A, "ON")
        for (cx in listOf(17f, 24f)) { steel(); at(x(cx), y, z(9.5f)) { cylinder(3.1f, 0f, 5.4f, 0.4f); plastic(0x1C1D20); box(6f, 5.4f, 5.42f, 2f, z = -1.9f) } }
        plastic(); box(6.6f, y + 0.1f, y + 1.7f, 3.6f, 0.15f, x = x(24f), z = z(18f)); tin(); for (i in 0..5) box(0.6f, y, y + 8f, 0.6f, x = x((if (mega) 76f else 63.6f) + i / 3 * 2.54f), z = z((if (mega) 26f else 30.4f) - i % 3 * 2.54f)) }) } }

/** A narrow board that is plugged in like a wide chip, with its USB socket at the right end. */
private val nanoNames = "TX RX RST GND D2 D3 D4 D5 D6 D7 D8 D9 D10 D11 D12 D13 3V3 REF A0 A1 A2 A3 A4 A5 A6 A7 5V RST GND VIN".split(" ")
private fun nano(): Shape { val pins = dipPins(30, 6); val m = 7 * PITCH; val z = -3 * PITCH
    return Shape(Fixed(pins), V3(45f, 9f, 18.2f), V3(m, 0f, z), under(30, 6)) { listOf(Piece("nano") { val y = 4.1f; carrier(pins, 43.4f, 17.8f, m, z, BOARD_BLUE, 2.5f); socket(m + 19.4f, y, z, 8.6f, 3.9f, 7.7f, 1); quad(m + 1f, y, z, 7f, "ATmega328P", PI_F / 4); push(m + 9.6f, y, z, 3.4f)
        ink(); for ((i, p) in pins.withIndex()) text(nanoNames[i], 1.1f, p.x * PITCH, y + 0.02f, p.z * PITCH + if (p.z == 0) -1.75f else 1.75f, fit = 2.3f); text("NANO", 1.8f, m - 8.6f, y + 0.02f, z); tin(); for (i in 0..5) box(0.6f, y, y + 6f, 0.6f, x = i / 3 * PITCH - 0.6f, z = z + (i % 3 - 1) * PITCH); lamp(m + 13f, y, z - 3.4f, 0x3FBF5A, ""); lamp(m + 13f, y, z + 3.4f, 0xF2C230, "") }) } }

/** A stepper driver: the chip under a finned cooler, and the trimmer that sets the current. */
private val stepperNames = "EN MS1 MS2 MS3 RST SLP STEP DIR GND VDD 1B 1A 2A 2B GND VMOT".split(" ")
private fun stepper(): Shape { val pins = dipPins(16, 5); val m = 3.5f * PITCH; val z = -2.5f * PITCH
    return Shape(Fixed(pins), V3(20.4f, 13f, 15.3f), V3(m, 0f, z), under(16, 5)) { listOf(Piece("a4988") { val y = 4.1f; carrier(pins, 20.3f, 15.3f, m, z, 0xA8283A, 2.5f); plastic(); box(5f, y, y + 1f, 5f, 0.1f, x = m, z = z); paint(0x3A3F47, 0.4f, 0.8f); box(9f, y + 1f, y + 2.4f, 8.6f, 0.1f, x = m, z = z); for (k in -2..2) box(9f, y + 2.4f, y + 8f, 0.7f, x = m, z = z + k * 1.95f); steel(); at(m + 7.4f, y, z) { cylinder(1.5f, 0f, 1.2f, 0.1f); plastic(0x3A3B40); box(1.9f, 1.2f, 1.22f, 0.4f) }
        ink(); for ((i, p) in pins.withIndex()) text(stepperNames[i], 0.95f, p.x * PITCH, y + 0.02f, p.z * PITCH + if (p.z == 0) -1.6f else 1.6f, fit = 2.3f) }) } }

/** Bodies for modules, displays, motors and the like. */
internal fun module(id: String): Shape? = when (id) { "MODULE-UNO" -> big(false); "MODULE-MEGA" -> big(true); "MODULE-NANO" -> nano(); "MODULE-A4988" -> stepper(); else -> null }
