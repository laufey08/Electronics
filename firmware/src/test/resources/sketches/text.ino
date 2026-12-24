class Point : public Printable { public: int x, y; Point(int a, int b) : x(a), y(b) {} size_t printTo(Print& p) const { return p.print(x) + p.print('/') + p.print(y); } };
class Up : public Print { public: size_t write(uint8_t c) { Serial.write(toupper(c)); return 1; } };
template <typename T> T biggest(T a, T b) { return a > b ? a : b; }
enum State { IDLE, RUN = 5, STOP }; State st = RUN;
void show(const String& s) { Serial.println("<" + s + ">"); }
String make(int n) { String r = "n="; r += n; return r; }
void setup() {
  Serial.begin(115200);
  String a = "Hello", b = String("World"), c; c = a + ", " + b + '!'; show(c); show(String(c.length())); show(c.substring(7)); show(c.substring(0, 5)); show(make(-7));
  Serial.println(c.indexOf("World")); Serial.println(c.indexOf('o', 5)); Serial.println(c.lastIndexOf('o')); Serial.println(c.charAt(1)); c[0] = 'J'; show(c); c.replace("World", "there you"); show(c); c.toUpperCase(); show(c); c.remove(5); show(c); c.remove(0, 2); show(c);
  Serial.println(a == "Hello"); Serial.println(a != b); Serial.println(a < b); Serial.println(a.equalsIgnoreCase("hELLO")); Serial.println(a.startsWith("He")); Serial.println(a.endsWith("lo")); String t = "  trim me \n"; t.trim(); show(t);
  Serial.println(String("42").toInt() + 1); Serial.println(String("2.5").toFloat() * 2); show(String(255, HEX)); show(String(5, BIN)); show(String(3.14159, 4)); show(String(1234567L)); show(F("flash")); String e; show(e); e += 'x'; e += 5; e += 2.5; e += F("f"); show(e); e.concat("!"); show(e); a += a; show(a);
  Serial.println(78, BIN); Serial.println(78, OCT); Serial.println(78, HEX); Serial.println(1.23456, 0); Serial.println(1.23456, 4); Serial.println(-1.005); Serial.println(1.0 / 0); Serial.println(sqrt(-1)); Serial.println(5000000000.0); Serial.println('N'); Serial.println(-78); Serial.println(4000000000UL); Serial.println((byte)200); Serial.println(true); Serial.println(st);
  Point p(3, 4); Serial.println(p); Up u; u.println("shout"); u.print(12); Serial.println(); Serial.println(biggest(3, 9)); Serial.println(biggest(2.5, 1.5)); Serial.println(map(512, 0, 1023, 0, 255)); Serial.println(constrain(300, 0, 255)); Serial.println(max(3, 7) + min(3, 7)); Serial.println(abs(-5)); Serial.println(bitRead(5, 2)); byte q = 0; bitSet(q, 3); bitWrite(q, 0, 1); Serial.println(q); Serial.println(word(1, 2)); Serial.println(highByte(0x1234)); Serial.println(sq(5)); Serial.println(round(2.6)); Serial.println(pow(2, 10));
  randomSeed(1); long r = random(10, 20); Serial.println(r >= 10 && r < 20); char buf[20]; sprintf(buf, "%02d:%02d", 5, 7); Serial.println(buf); c.toCharArray(buf, 3); Serial.println(buf); int n = 0; for (auto x : {1, 2, 3}) n += x; Serial.println(n); Serial.print("a\tb"); Serial.println(); Serial.println("end"); Serial.flush();
}
void loop() {}
