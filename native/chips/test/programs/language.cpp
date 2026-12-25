// The language: classes, templates, structures, pointers, statements.
#include "speak.h"
#include <avr/pgmspace.h>
#include <stdlib.h>
#include <string.h>
#include <stdarg.h>
#define SQ(x) ((x) * (x))
#define JOIN(a, b) a##b
#define NAME(x) #x
#define LOG(f, ...) f(__VA_ARGS__)
#ifndef BENCH
void* operator new(size_t n) { return malloc(n); }
void* operator new[](size_t n) { return malloc(n); }
void operator delete(void* p) { free(p); }
void operator delete[](void* p) { free(p); }
extern "C" void __cxa_pure_virtual() {}
extern "C" int __cxa_guard_acquire(char* g) { return !*g; }
extern "C" void __cxa_guard_release(char* g) { *g = 1; }
#endif
static void d(long n) { char b[12]; text(ltoa(n, b, 10)); out(' '); }
static void part(const char* s) { nl(); text(s); text(": "); }

enum Colour { RED, GREEN = 5, BLUE }; enum class Mode : uint8_t { Off, On = 3, Auto }; enum { LIMIT = 1000 };
struct Point { int x, y; int sum() const { return x + y; } };
struct Big { char name[10]; long v[3]; Point p; };
union Word { uint16_t w; struct { uint8_t lo, hi; } b; uint8_t a[2]; };
struct Bits { uint8_t a : 3; uint8_t b : 2; uint8_t c : 1; int16_t s : 5; uint16_t w : 9; };
typedef struct Node { int v; struct Node* next; } Node;
static Point add(Point a, const Point& b) { a.x += b.x; a.y += b.y; return a; }
static Big makeBig(int k) { Big b; strcpy(b.name, "big"); b.name[3] = '0' + k; b.name[4] = 0; for (int i = 0; i < 3; i++) b.v[i] = 100000L * k + i; b.p.x = k; b.p.y = -k; return b; }

class Trace { public: Trace(int i = 30) : id(i) { out('+'); d(id); } Trace(const Trace& o) : id(o.id + 100) { out('c'); d(id); } ~Trace() { out('-'); d(id); } Trace& operator=(const Trace& o) { out('='); d(id); d(o.id); id = o.id; return *this; } int id; };
class Shape { public: Shape(int n) : n(n) { count++; } virtual ~Shape() { count--; } virtual long area() const = 0; virtual const char* name() const { return "shape"; } int n; static int count; static int twice(int x) { return 2 * x; } };
int Shape::count = 0;
class Square : public Shape { public: Square(int a) : Shape(4), a(a) {} long area() const override { return (long)a * a; } const char* name() const { return "square"; } protected: int a; };
class Box : public Square { public: Box(int a, int h) : Square(a), h(h) {} long area() const { return 2 * Square::area() + 4L * a * h; } private: int h; };
class Vec { public: float x, y; Vec(float x = 0, float y = 0) : x(x), y(y) {} Vec operator+(const Vec& o) const { return Vec(x + o.x, y + o.y); } Vec operator*(float k) const { return Vec(x * k, y * k); } Vec operator-() const { return Vec(-x, -y); } Vec& operator+=(const Vec& o) { x += o.x; y += o.y; return *this; } bool operator==(const Vec& o) const { return x == o.x && y == o.y; } float operator[](int i) const { return i ? y : x; } Vec& operator++() { x++; return *this; } Vec operator++(int) { Vec o = *this; ++*this; return o; } explicit operator bool() const { return x || y; } float operator()(float k) { return k * x + y; } friend Vec operator*(float k, const Vec& v); };
Vec operator*(float k, const Vec& v) { return v * k; }
template <class T, int N> class Ring { public: Ring() : head(0), n(0) {} bool push(T v) { if (n == N) return false; b[(head + n++) % N] = v; return true; } T pop() { T v = b[head]; head = (head + 1) % N; n--; return v; } int size() const; private: T b[N]; uint8_t head, n; };
template <class T, int N> int Ring<T, N>::size() const { return n; }
template <class T> T biggest(T a, T b) { return a > b ? a : b; }
template <typename T, int N> int length(T (&)[N]) { return N; }
template <class T> struct Is { static const int size = sizeof(T); }; template <> struct Is<char> { static const int size = 77; };
namespace kit { int level = 3; int up(int x) { return x + level; } namespace deep { const int K = 9; } } using namespace kit;
static int over(int) { return 1; } static int over(long) { return 2; } static int over(float) { return 3; } static int over(const char*) { return 4; } static int over(char) { return 5; } static int over(uint8_t) { return 6; } static int over(Point) { return 7; } static int over(int, int) { return 8; }
static int def(int a, int b = 20, int c = 300) { return a + b + c; }
static int total(int n, ...) { va_list a; va_start(a, n); int s = 0; while (n--) s += va_arg(a, int); va_end(a); return s; }
static int twice(int x) { return 2 * x; } static int thrice(int x) { return 3 * x; } typedef int (*Op)(int); static Op ops[] = {twice, thrice};
static int apply(int (*f)(int), int x) { return f(x); }
const uint16_t table[] PROGMEM = {1, 10, 100, 1000, 10000}; const char hello[] PROGMEM = "from flash"; const char one[] PROGMEM = "one"; const char two[] PROGMEM = "two"; const char* const list[] PROGMEM = {one, two};
int grid[3][4] = {{1, 2, 3, 4}, {5, 6}, {9}}; int zeros[5]; const char* names[] = {"ann", "bob", "eve"}; Point points[] = {{1, 2}, {3, 4}, {5, 6}}; long big = 123456789L; float third = 1.0 / 3; char word[] = "word"; static Trace* never = 0; uint8_t mask = 1 << 3 | 1 << 1; Big ready = {"set", {1, 2, 3}, {4, 5}};
static uint8_t calls; static bool yes() { calls++; return true; } static bool no() { calls++; return false; }
static int counter() { static int n = 10; return n++; } static int& at(int i) { return zeros[i]; }
static void swap(int& a, int& b) { int t = a; a = b; b = t; }
static int kind(int x) { switch (x) { case 1: return 10; case 2: case 3: x += 5; break; case 4 ... 8: return 48; case -7: return -70; case 1000: return 1; default: return 0; } return x; }
static int steps(const char* s) { int n = 0; for (;;) { switch (*s++) { case 'a': n += 1; case 'b': n += 10; break; case 'c': continue; case 0: return n; default: goto odd; } n += 100; continue; odd: n += 1000; } }
Vec start(1.5, 2.5); Trace* made;
static Trace give(int i) { return Trace(i); } static int take(Trace t) { return t.id; }
// Objects whose copy is more than their bytes: with virtual functions, with a base class, with members that copy themselves.
struct Name { char* p; Name(const char* s = "") { p = new char[strlen(s) + 1]; strcpy(p, s); } Name(const Name& o) { p = new char[strlen(o.p) + 1]; strcpy(p, o.p); } ~Name() { delete[] p; } Name& operator=(const Name& o) { if (this != &o) { delete[] p; p = new char[strlen(o.p) + 1]; strcpy(p, o.p); } return *this; } };
struct Item { int x; Item() : x(0) { } Item(int a) : x(a) { } virtual int f() { return x; } virtual ~Item() { } };
struct Pair2 { int x, y; Pair2(int a = 1) : x(a), y(a + 1) { } };
struct Crate : public Item { Pair2 a[2]; Name n; uint8_t c; Crate() : c(1) { } Crate(int k, const char* s) : Item(k), n(s), c(k * 2) { a[1] = Pair2(k + 1); } int f() { return x + a[1].y; } };
struct Gone { int x; Gone(int a) : x(a) { } ~Gone() { x = 0; } };
static Item item(int a) { return Item(a); } static Crate crate(int a) { if (a == 7) return Crate(); return Crate(a, "made"); }
int main() {
    begin(); part("sizes"); d(sizeof(Point)); d(sizeof(Big)); d(sizeof(Bits)); d(sizeof(Square)); d(sizeof(int*)); d(sizeof(grid)); d(sizeof(grid) / sizeof(grid[0])); d(sizeof "abc"); d(sizeof(double));
    part("structures"); Point p = {3, 4}, q = p; q.x = 9; d(p.sum()); d(q.sum()); q = add(p, q); d(q.x); d(q.y); d(add(p, p).sum()); Big b = makeBig(7); text(b.name); d(b.v[2]); d(b.p.y); Big c; c = b; c.v[1]++; d(c.v[1]); d(b.v[1]); Big* pb = &c; pb->p.x += 5; d((*pb).p.x); d(ready.v[2]); d(ready.p.y); d(makeBig(3).v[1]); Point* pp = &points[1]; pp++; d(pp->x); d((pp - 1)->y); d(pp - points); d(Point{7, 8}.sum());
    part("bits"); Word w; w.w = 0x1234; h1(w.b.lo); h1(w.a[1]); w.b.hi = 0xAB; h2(w.w); Bits f; f.a = 9; f.b = 3; f.c = 1; f.s = -9; f.w = 400; d(f.a); d(f.b); d(f.c); d(f.s); d(f.w); f.a++; f.s += 3; f.w |= 15; f.b--; d(f.a); d(f.s); d(f.w); d(f.b);
    part("objects"); { Trace a(1); { Trace e(2); Trace g = a; d(g.id); } a = Trace(3); Trace arr[2] = {4, 5}; d(take(a)); d(give(6).id); const Trace& r = Trace(7); d(r.id); for (int i = 0; i < 3; i++) { Trace t(20 + i); if (i == 1) break; } } nl(); made = new Trace(8); delete made; Trace* m2 = new Trace[2]; d(m2[1].id); delete[] m2; int* n = new int[5]; for (int i = 0; i < 5; i++) n[i] = i * i; d(n[4]); delete[] n; int* z = new int(42); d(*z); delete z;
    part("copies"); { Item v, w(15); v = w; d(v.f()); Item* z = &w; w.x++; v = *z; d(v.x); v = item(9); d(v.x); (v = w).x++; d(v.x); v = v; d(v.x); Gone g(4), h(5); g = h; d(g.x); Crate a, b(3, "first"), c = b; a = b; d(a.f()); d(a.c); text(a.n.p); a = b = crate(20); d(a.f()); d(b.f()); text(b.n.p); text(c.n.p); c = crate(7); d(c.f()); d(c.c); text(c.n.p); Item* q = &c; *q = w; d(q->f()); Crate m[2]; m[1] = a; m[0] = m[1]; d(m[0].f()); text(m[0].n.p); }
    part("virtual"); Square s1(5); Box b1(2, 3); Shape* sh[] = {&s1, &b1}; for (Shape* s : sh) { text(s->name()); out(' '); d(s->area()); d(s->n); } d(Shape::count); { Box t(1, 1); d(Shape::count); } d(Shape::count); d(Shape::twice(21)); Shape* hp = new Box(3, 4); d(hp->area()); delete hp; d(Shape::count); d(b1.Square::area());
    part("operators"); Vec v(1, 2), u(3, 4); hf((v + u * 2).x); hf((2 * v).y); hf((-u)[1]); v += u; hf(v.x); d(v == Vec(4, 6)); d(v == u); hf((v++).x); hf(v.x); d(v ? 1 : 0); d(Vec() ? 1 : 0); hf(v(2)); hf(start.x + start.y);
    part("templates"); Ring<int, 4> r; for (int i = 0; i < 6; i++) d(r.push(i * 11)); d(r.size()); d(r.pop()); d(r.pop()); r.push(7); d(r.size()); while (r.size()) d(r.pop()); Ring<Point, 2> rp; rp.push(p); d(rp.pop().y); d(biggest(3, 9)); hf(biggest(2.5, 1.5)); d(biggest<long>(100000, 5)); d(length(points)); d(Is<long>::size); d(Is<char>::size);
    part("choice"); d(over(1)); d(over(1L)); d(over(1.5f)); d(over("x")); d(over('x')); d(over((uint8_t)1)); d(over(p)); d(over(1, 2)); d(over((int8_t)1)); d(over(true)); d(over(RED)); d(def(1)); d(def(1, 2)); d(def(1, 2, 3)); d(total(4, 1, 2, 3, 4)); d(up(4)); d(kit::deep::K); d(kit::up(1));
    part("pointers"); d(ops[1](5)); d(apply(twice, 8)); d(apply([](int x) { return x * x; }, 9)); Op op = &thrice; d((*op)(4)); int arr[] = {5, 4, 3, 2, 1}; int* a = arr; d(*a++); d(*a); d(*++a); d(a[-1]); d(*(a + 2)); d(a - arr); d(arr[4] + 2[arr]); a = arr + 4; while (a > arr) d(*a--); swap(arr[0], arr[4]); d(arr[0]); at(2) = 55; at(2)++; d(zeros[2]); Node n3 = {3, NULL}, n2 = {2, &n3}, n1 = {1, &n2}; for (Node* k = &n1; k; k = k->next) d(k->v); char* cp = word; cp[0] = 'W'; text(word); text(names[1]); void* vp = &big; d(*(long*)vp); int** app = &a; **app = 99; d(arr[0]);
    part("flash"); d(pgm_read_word(&table[3])); d(pgm_read_word(table + 1)); char buf[20]; strcpy_P(buf, hello); text(buf); d(strlen_P(hello)); strcpy_P(buf, (char*)pgm_read_word(&list[1])); text(buf); strcpy_P(buf, PSTR("in place")); text(buf);
    part("statements"); for (int i = -8; i < 5; i++) d(kind(i)); d(kind(1000)); d(kind(8)); d(steps("abcx")); d(steps("cccaab")); int i = 0; do { i += 3; if (i == 6) continue; } while (i < 10); d(i); while (true) { if (++i > 20) break; } d(i); for (int j = 0, k = 10; j < k; j++, k--) if (j == 4) d(k); i = 5; i = i++ + 1; d(i); int t = i > 3 ? i < 6 ? 1 : 2 : 3; d(t); (i > 3 ? i : t) = 50; d(i); d((i = 4, i + 1)); if (int e = i - 4) d(e); else d(-1); for (auto x : arr) d(x); for (auto& x : arr) x *= 2; d(arr[1]); d(counter()); d(counter()); d(counter());
    part("logic"); calls = 0; bool l = no() && yes(); d(l); d(calls); l = yes() || no(); d(l); d(calls); l = (no() || yes()) && !no(); d(l); d(calls); d(!!5); d(!0); uint8_t k = 250; k += 10; d(k); k = 200; d(k + k); d((uint8_t)(k + k)); d(k > 199 && k < 201); int8_t neg = 200; d(neg); d(neg < 0); d(-5 / 2); d(-5 % 3); d(-5 >> 1); d(1000 * 1000L); d(~5); d(5 ^ 3 | 8 & 12); d(mask); unsigned um = 5; d(um - 6 > 0); d('a' + 1); d(0x10 + 010 + 0b11); d(LIMIT); d(BLUE); d((int)Mode::Auto); Mode m = Mode::On; switch (m) { case Mode::Off: d(0); break; case Mode::On: d(1); break; default: d(2); } d(m == Mode::On);
    part("macros"); d(SQ(3 + 1)); int JOIN(va, lue) = 6; d(value); text(NAME(hello world)); LOG(d, 12); d(__LINE__ > 50);
#if defined(NOPE) || (LEVEL > 3)
    d(1);
#elif SQ(3) == 9 && !defined(__NOPE)
    d(2);
#else
    d(3);
#endif
    part("text"); char s[40] = "The quick"; strcat(s, " brown fox"); text(s); d(strlen(s)); d(strcmp(s, "The") > 0); text(strstr(s, "brown")); d(strchr(s, 'q') - s); d(atoi("-123xyz")); d(strtol("ff", NULL, 16)); hf(atof("3.25")); text(itoa(255, buf, 2)); out(' '); d(memcmp("abc", "abd", 3)); for (char* k = strtok(s, " "); k; k = strtok(NULL, " ")) { out('['); text(k); out(']'); } text("tab\tquote\"\x41\101 joined " "together"); text(R"(raw\n)");
    part("numbers"); d(grid[1][1]); d(grid[1][2]); d(grid[2][0]); int (*row)[4] = grid; d(row[0][3]); hf(third); d(big / 1000); static const int st[] = {7, 8, 9}; d(st[2]); constexpr int ce = 5 * 5; int sized[ce]; d(sizeof(sized)); float fl = 7; fl /= 2; hf(fl); d((int)(fl * 10)); d(fl > 3 && fl < 4); int in = 3.99; d(in); d((int)-3.99); long double ld = 1.5; hf(ld); hf(1e3); hf(.5f); d(1.0 / 4 * 100); d(7 / 2 * 2.0);
    nl(); text("end\n"); for (;;);
}
