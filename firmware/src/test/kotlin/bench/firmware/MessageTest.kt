package bench.firmware

import kotlin.test.Test
import kotlin.test.assertTrue

/** Mistakes that people make, and what they have to be told: at the right line, in words that help. */
class MessageTest {
    private fun problems(text: String) = Compiler.build(Target(Chip.of("atmega328p"), 16_000_000), listOf(Source("a.ino", text))).problems
    private fun says(text: String, line: Int, part: String) { val l = problems(text); assertTrue(l.any { it.line == line && part in it.text }, "“$part” at line $line is not in:\n${l.joinToString("\n")}\nfor\n$text") }

    @Test fun mistakes() {
        says("""int led = 13
void setup() { pinMode(led, OUTPUT); }
void loop() { }""", 1, """; is missing after “13”""")
        says("""void setup() { pinMode(13, OUTPUT) }
void loop() { }""", 1, """; is missing after “)”""")
        says("""void setup() { digitalwrite(13, HIGH); }
void loop() { }""", 1, """Did you mean digitalWrite?""")
        says("""void setup() { Serial.begin(9600); Serial.printn("x"); }
void loop() { }""", 1, """Did you mean print?""")
        says("""void setup() { int x = 5; if (x = 5) { x++; } }
void loop() { }""", 1, """To compare, write ==""")
        says("""void setup() {
  int x = 5;
void loop() { }""", 1, """is never closed""")
        says("""void setup() { }
}
void loop() { }""", 2, """closes nothing""")
        says("""void setup() { }""", 1, """has no loop()""")
        says("""void setup() { Servo s; s.attach(9); }
void loop() { }""", 1, """#include <Servo.h>""")
        says("""#include <Servos.h>
void setup() { }
void loop() { }""", 1, """no file or library called Servos.h""")
        says("""void setup() { int a[3] = {1, 2, 3, 4}; a[3] = 1; }
void loop() { }""", 1, """more values here than the 3""")
        says("""void setup() { char c = "a"; }
void loop() { }""", 1, """needs one character""")
        says("""void setup() { String s = 'abc'; }
void loop() { }""", 1, """needs double quotes""")
        says("""void setup() { delay("100"); }
void loop() { }""", 1, """Value 1 of delay""")
        says("""int f(int a) { }
void setup() { f(); f(1, 2); }
void loop() { }""", 2, """f needs 1 value (int a), but 0""")
        says("""void setup() { int x; int x; }
void loop() { }""", 1, """x already exists here""")
        says("""void setup() { x = 5; }
void loop() { }""", 1, """x is not known here""")
        says("""const int led = 5;
void setup() { led = 6; }
void loop() { }""", 2, """constant""")
        says("""void setup() { for (int i = 0; i < 5; i++); { Serial.println(i); } }
void loop() { }""", 1, """This ; ends the for""")
        says("""void setup() { while (1) ; else { } }
void loop() { }""", 1, """no if before it""")
        says("""void setup() { int big = 40000; long y = 1000 * 100; }
void loop() { }""", 1, """Write 1000L""")
        says("""void Setup() { }
void loop() { }""", 1, """capitals count""")
        says("""void setup() { Serial.println("hello); }
void loop() { }""", 1, """not closed""")
        says("""void setup() { digitalWrite(13; HIGH); }
void loop() { }""", 1, """comma between two values""")
        says("""void setup() { int v = analogRead(A9); }
void loop() { }""", 1, """A9 is not known""")
        says("""digitalWrite(13, HIGH);
void setup() { }
void loop() { }""", 1, """outside a function""")
        says("""void setup() { pinMode(13, OUTPUT); 
  digitalWrite(13, HIGH;
}
void loop() { }""", 2, """after “HIGH”""")
        says("""void setup() { return 5; }
void loop() { }""", 1, """gives nothing back""")
        says("""int get() { return; }
void setup() { int x = get; }
void loop() { }""", 2, """write get( ) to call it""")
        says("""void setup() { char t[] = "ab"; if (t == "ab") { } }
void loop() { }""", 1, """strcmp""")
        says("""void setup() { TCCR9A = 1; PORTX |= 1; }
void loop() { }""", 1, """no register called TCCR9A""")
        says("""ISR(TIMER9_vect) { }
void setup() { }
void loop() { }""", 1, """no interrupt called TIMER9_vect""")
        says("""void setup() { int x = 5 / 0; float f = 1 / 2; }
void loop() { }""", 1, """divides by zero""")
        says("""#include "mine.h"
void setup() { }
void loop() { }""", 1, """mine.h""")
        says("""void setup() { boolean on = true; if (on == True) { } }
void loop() { }""", 1, """Did you mean true?""")
        says("""void setup() { switch (3) { case 1: int k = 2; break; case 1: break; } }
void loop() { }""", 1, """case 1 is there twice""")
        says("""void setup() { int pins[] = {2, 3}; for (int i = 0; i <= 2; i++) pinMode(pins, OUTPUT); }
void loop() { }""", 1, """Value 1 of pinMode""")
        says("""int huge[2000];
void setup() { huge[0] = millis(); Serial.println(huge[0]); }
void loop() { }""", 0, """2048 bytes of memory""")
        says("""void setup() { struct P { int x; }; P p; p.y = 3; p->x = 4; }
void loop() { }""", 1, """write . instead of ->""")
        says("""void setup() { int 2x = 5; }
void loop() { }""", 1, """cannot begin with a digit""")
        says("""void setup() { Serial.println('hello'); Serial.println(“hi”); }
void loop() { }""", 1, """typographic quotes""")
        says("""void loop() { }
void loop() { }
void setup() { }""", 2, """written twice""")
        says("""void setup() { if (digitalRead(2) == HIGH { digitalWrite(13, HIGH); } }
void loop() { }""", 1, """after “HIGH” in this condition""")
        says("""void setup() { int i = 0; if (i > 3) Serial.println("a") else Serial.println("b"); }
void loop() { }""", 1, """before “else”""")
        says("""#define LED 13;
void setup() { digitalWrite(LED, HIGH); }
void loop() { }""", 1, """put wherever LED""")
        says("""void setup() { Serial.print("a" + 5); Serial.print("a" + "b"); }
void loop() { }""", 1, """String(""")
        says("""void setup() { unsigned int x = -5; byte b = 300; }
void loop() { }""", 1, """300 does not fit""")
    }
    /** One mistake gives one message, not a row of them. */
    @Test fun followUps() { for (t in listOf("void setup() { Servo s; s.attach(9); s.write(3); }\nvoid loop() { }", "void setup() { int x; int x; x = 3; }\nvoid loop() { }", "void setup() { digitalwrite(1, 2); }\nvoid loop() { }")) assertTrue(problems(t).size == 1, problems(t).toString()) }
    @Test fun noSerial() { assertTrue(Compiler.build(Target(Chip.of("attiny85"), 8_000_000), listOf(Source("a.ino", "void setup() { Serial.begin(9600); }\nvoid loop() { }"))).problems.single().text.startsWith("The ATtiny85 has no serial port")) }
    @Test fun clean() { for (n in listOf("text", "pins", "master", "slave", "servo", "libraries")) { val l = problems(Run.sketch(n)); assertTrue(l.isEmpty(), "$n: $l") } }
}
