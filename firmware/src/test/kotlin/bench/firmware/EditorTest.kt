package bench.firmware

import kotlin.test.*

class EditorTest {
    private fun typed(before: String, key: Char): String { val i = before.indexOf('|'); val t = before.replace("|", ""); val new = t.take(i) + key + t.substring(i); val (s, at) = Typing.help(t, new, i + 1) ?: (new to i + 1); return s.take(at) + "|" + s.substring(at) }
    @Test fun `Enter and the closing bracket indent by themselves`() {
        assertEquals("if (a) {\n  |", typed("if (a) {|", '\n')); assertEquals("  if (a) { // why\n    |\n  }", typed("  if (a) { // why|}", '\n').replace("\n  }", "\n  }")); assertEquals("  x();\n  |", typed("  x();|", '\n')); assertEquals("a\n|", typed("a|", '\n'))
        assertEquals("void f() {\n  if (x) {\n    y();\n  }|", typed("void f() {\n  if (x) {\n    y();\n    |", '}')); assertEquals("x = {1}|", typed("x = {1|", '}'))
        assertNull(Typing.help("abc", "abXYc", 4)) }
    @Test fun `comments go on and off`() { val (t, a, b) = Typing.comment("a\n  b\nc", 0, 5); assertEquals("// a\n//   b\nc", t); assertEquals("a\n  b\nc", Typing.comment(t, a, b).first) }
    @Test fun `colours cover the text without overlapping, also when it is unfinished`() {
        val t = Sample.forChip("atmega328p").joinToString("\n") { it.text }
        for (n in listOf(t.length, 1000, 333, 77, 5, 1, 0)) { var at = 0; for (s in Typing.spans(t.take(n))) { assertTrue(s.from >= at && s.to > s.from && s.to <= n, "$n: ${s.from}..${s.to}"); at = s.to } }
        fun ink(s: String) = Typing.spans(s).map { s.substring(it.from, it.to) to it.ink }
        assertEquals(listOf("#include <Servo.h>" to Ink.HASH, "int" to Ink.TYPE, "0x1F" to Ink.NUMBER, "// x" to Ink.COMMENT, "print" to Ink.CALL, "\"a\\\"b\"" to Ink.TEXT, "if" to Ink.WORD), ink("#include <Servo.h>\nint a = 0x1F; // x\nprint(\"a\\\"b\"); if"))
        assertEquals("\"open", ink("x = \"open\ny").single().first); ink("/* never closed").single().let { assertEquals(Ink.COMMENT, it.second) }; ink("\"\\") }
    @Test fun `lines are found`() { val t = "a\nbc\n\nAbc"; assertEquals(listOf(1, 1, 2, 3, 4), listOf(0, 1, 2, 5, 6).map { Typing.line(t, it) }); assertEquals(listOf(0, 2, 5, 6, 9), (1..5).map { Typing.start(t, it) }); assertEquals(listOf(2, 7), Typing.find(t, "BC")) }

    @Test fun `the serial log makes lines and curves`() { val l = SerialLog(keep = 3)
        l.add("temp:21.5, light:300\r\nte".toByteArray(), 1.0); l.add("mp: 22 light: 310\n".toByteArray(), 2.0); assertEquals(listOf("temp:21.5, light:300", "temp: 22 light: 310"), l.lines.map { it.text }); assertEquals(1.0, l.lines[1].time)
        assertEquals(listOf("temp", "light"), l.names); assertEquals(listOf(listOf(21.5, 300.0), listOf(22.0, 310.0)), l.rows.map { it.toList() })
        l.add("Hello world\n1 2\n".toByteArray(), 3.0); assertEquals(3, l.rows.size); assertEquals(3, l.lines.size); assertEquals(4, l.names.size); val e = "é".toByteArray(); l.add(byteArrayOf(e[0]), 4.0); l.add(byteArrayOf(e[1]), 4.0); assertEquals("é", l.open); l.clear(); assertEquals("", l.all()) }

    @Test fun `every example works on every chip it is offered for`() { for (c in Chip.ids) for (s in Sample.forChip(c)) { val b = Compiler.build(Target(Chip.of(c), if (c == "attiny85") 8_000_000 else 16_000_000), listOf(Source("${s.id}.ino", s.text))); assertTrue(b.image != null && b.problems.isEmpty(), "$c ${s.id}: ${b.problems}") }
        assertNotNull(Compiler.build(Target(Chip.of("atmega328p"), 16_000_000), listOf(Source("a.ino", Sample.EMPTY))).image) }

    @Test fun `variables are read as they are meant`() {
        val i = Run.build("atmega328p", listOf(Source("a.ino", "volatile bool b = true; volatile int i = -300; char t[8] = \"Hey\"; long l = -70000; unsigned long u = 4000000000UL; float f = 1.5; byte y[3] = {1,2,255}; int m[2][2] = {{1,2},{3,4}}; char c = 'A'; int* p; enum E { X, Z }; E e = Z; struct S { int a; } s; void setup() { p = &m[0][0]; i--; s.a = 1; e = X; y[0] = 9; t[0] = 'h'; l--; u++; f += 1; c++; m[1][1] = 7; } void loop() {}")))
        val memory = HashMap<Int, Int>(); val want = mapOf("b" to intArrayOf(1) , "i" to intArrayOf(0xD4, 0xFE), "t" to intArrayOf(72, 101, 121, 0, 0, 0, 0, 0), "l" to intArrayOf(0x90, 0xEE, 0xFE, 0xFF), "u" to intArrayOf(0, 0x28, 0x6B, 0xEE), "f" to intArrayOf(0, 0, 0xC0, 0x3F), "y" to intArrayOf(1, 2, 255), "m" to intArrayOf(1, 0, 2, 0, 3, 0, 4, 0), "c" to intArrayOf(65), "p" to intArrayOf(0x34, 0x12))
        val g = i.globals.associateBy { it.name }; for ((n, b) in want) { val s = g[n] ?: fail("$n is missing: ${g.keys}"); assertEquals(b.size, s.size, n); b.forEachIndexed { k, v -> memory[s.address + k] = v } }
        fun v(n: String) = g.getValue(n).let { Watch.value(it.type, it.size, it.address) { a -> memory[a] ?: 0 } }
        assertEquals(listOf("true", "-300", "\"Hey\"", "-70000", "4000000000", "1.5", "{ 1, 2, 255 }", "{ { 1, 2 }, { 3, 4 } }", "65 'A'", "0x1234", null), listOf("b", "i", "t", "l", "u", "f", "y", "m", "c", "p", "s").map(::v), g.values.joinToString { "${it.name}: ${it.type}" }) }
}
