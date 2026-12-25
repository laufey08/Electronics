#include "gadgets_bus.h"
#include <algorithm>
#include <cstdio>
#include <cstring>
#include <deque>

namespace bench {
namespace {

// ---- Displays ----

/** The controller of character displays. Used directly, and behind the eight outputs of an I2C chip. */
struct Hd44780 {
    int columns = 16, rows = 2; uint8_t ram[128], cg[64] = {}; uint8_t ac = 0; bool inCg = false, up = true, shift = false, on = false, cursor = false, blink = false, wide = true, two = false, second = false; uint8_t half = 0; int offset = 0; double ready = 0; bool e = false; std::string* trouble = nullptr;
    Hd44780() { memset(ram, ' ', sizeof ram); }
    void start(double t) { *this = [this] { Hd44780 n; n.columns = columns; n.rows = rows; return n; }(); ready = t + 15e-3; }
    void step(int by) { if (inCg) { ac = static_cast<uint8_t>((ac + by) & 63); return; } int a = ac + by; if (two) { if (a == 0x28) a = 0x40; else if (a == 0x68) a = 0; else if (a < 0) a = 0x67; else if (a == 0x3F) a = 0x27; } else a = a == 0x50 ? 0 : a < 0 ? 0x4F : a; ac = static_cast<uint8_t>(a); }
    /** E falls: the display takes what is on its lines. Returns something to remark. */
    const char* write(bool rs, uint8_t d, double t) {
        if (!wide) { if (!second) { half = d & 0xF0; second = true; return nullptr; } second = false; d = static_cast<uint8_t>(half | d >> 4); }
        if (t < ready) return "A command came while the display was still busy with the last one, so it was lost";
        ready = t + 37e-6;
        if (rs) { if (inCg) cg[ac & 63] = d & 31; else ram[ac & 127] = d; step(up ? 1 : -1); if (shift && !inCg) offset += up ? 1 : -1; ready = t + 41e-6; }
        else if (d & 0x80) { inCg = false; ac = d & 127; } else if (d & 0x40) { inCg = true; ac = d & 63; } else if (d & 0x20) { wide = d & 16; two = d & 8; second = false; } else if (d & 0x10) { const int by = d & 4 ? 1 : -1; if (d & 8) offset -= by; else { const bool c = inCg; inCg = false; step(by); inCg = c; } }
        else if (d & 8) { on = d & 4; cursor = d & 2; blink = d & 1; } else if (d & 4) { up = d & 2; shift = d & 1; } else if (d & 2) { ac = 0; inCg = false; offset = 0; ready = t + 1.52e-3; } else if (d & 1) { memset(ram, ' ', sizeof ram); ac = 0; inCg = false; up = true; offset = 0; ready = t + 1.52e-3; }
        return nullptr;
    }
    bool readSecond = false; uint8_t readOut = 0;
    /** E rises while reading. In 4-bit mode the halves come one after the other. */
    uint8_t read(bool rs, double t) { if (wide || !readSecond) { readOut = rs ? (inCg ? cg[ac & 63] : ram[ac & 127]) : static_cast<uint8_t>((t < ready) << 7 | ac); if (rs) step(up ? 1 : -1); readSecond = !wide; return readOut; } readSecond = false; return static_cast<uint8_t>(readOut << 4); }
    int home(int row) const { return row == 0 ? 0 : row == 1 ? 0x40 : row == 2 ? columns : 0x40 + columns; }
    /** flags, contrast, backlight, cursor column, cursor row, columns, rows, the characters, then the shapes of the eight own characters. */
    std::vector<uint8_t> look(double contrast, double light) const {
        std::vector<uint8_t> r = {static_cast<uint8_t>(1 | on << 1 | cursor << 2 | blink << 3 | two << 4), static_cast<uint8_t>(contrast * 255), static_cast<uint8_t>(light * 255), 255, 255, static_cast<uint8_t>(columns), static_cast<uint8_t>(rows)};
        for (int y = 0; y < rows; y++) for (int x = 0; x < columns; x++) { const int length = two ? 40 : 80, base = home(y), line = base & 0x40, a = ((base - line + x + offset) % length + length) % length + line; r.push_back(!on ? ' ' : ram[a & 127]); if (!inCg && a == ac) { r[3] = static_cast<uint8_t>(x); r[4] = static_cast<uint8_t>(y); } }
        r.insert(r.end(), cg, cg + 64); return r;
    }
};
/** What the contrast pin does: the darkest is near 0 V, and nothing shows when it is less than about 3.5 V below the supply. */
double contrastOf(double supply, double vo) { return std::clamp((supply - vo - 3.3) / 1.0, 0.0, 1.6) / 1.6; }

struct Lcd : Gadget { Hd44780 d; bool e = false; Lcd(int c, int r) { pins = {"RS", "RW", "E", "D0", "D1", "D2", "D3", "D4", "D5", "D6", "D7", "vo"}; d.columns = c; d.rows = r; least = 3.5; low = 0.16; high = 0.4; }
    void started(double t) override { d.start(t); e = host->level(2); drives = false; } double amps() const override { return 1.2e-3; } bool drives = false;
    void release(double t) { if (drives) for (int i = 0; i < 8; i++) later(t + 20e-9, 3 + i, Drive::Float); drives = false; }
    void edge(int p, bool up, double t) override { if (p == 1 && !up) release(t); if (p != 2 || up == e) return; e = up; const bool rs = host->level(0), read = host->level(1);
        if (read) { if (up) { const uint8_t b = d.read(rs, t); drives = true; for (int i = 0; i < 8; i++) if (d.wide || i >= 4) later(t + 160e-9, 3 + i, b >> i & 1 ? Drive::High : Drive::Low); } else release(t); return; }
        if (!up) { uint8_t b = 0; for (int i = 0; i < 8; i++) b = static_cast<uint8_t>(b | host->level(3 + i) << i); if (auto r = d.write(rs, b, t)) host->remark(r); } }
    std::vector<uint8_t> look(double) override { return d.look(contrastOf(host->vcc(), host->volts(11)), 0); } };

/** A character display with the usual I2C board on its back: a PCF8574 whose outputs work the display. */
struct LcdI2c : I2c { Hd44780 d; uint8_t port = 0xFF, back = 0xFF; LcdI2c(int c, int r) { d.columns = c; d.rows = r; address = 0x27; least = 3.5; }
    int own() override { return static_cast<int>(strtol(value.count("address") ? value["address"].c_str() : "0x27", nullptr, 16)); }
    void started(double t) override { I2c::started(t); d.start(t); port = back = 0xFF; } double amps() const override { return port & 8 ? 26e-3 : 1.5e-3; }
    bool written(uint8_t b, int, double t) override { const bool was = port & 4, now = b & 4; port = b; if (b & 2) { if (now && !was) back = static_cast<uint8_t>((d.read(b & 1, t) & 0xF0) | 0x0F); } else { back = 0xFF; if (was && !now) if (auto r = d.write(b & 1, static_cast<uint8_t>((b & 0xF0) | 0x0F), t)) host->remark(r); } return true; }
    uint8_t wanted(int, double) override { return port & back; }
    std::vector<uint8_t> look(double) override { return d.look(contrastOf(host->vcc(), host->vcc() * (1 - num("contrast", 0.9))), port & 8 ? 1 : 0); } };

struct Oled : I2c { uint8_t ram[1024]; int mode = 2, c0 = 0, c1 = 127, p0 = 0, p1 = 7, col = 0, page = 0, start = 0, offset = 0, mux = 63, contrast = 0x7F; bool flipX = false, flipY = false, all = false, inverse = false, on = false, pump = false; std::vector<uint8_t> cmd; int kind = 0;   // kind of the stream: 0 control byte next, 1 commands, 2 data, 3 one command, 4 one data byte
    Oled() { least = 2.8; most = 5.5; for (int i = 0; i < 1024; i++) ram[i] = static_cast<uint8_t>(i * 73 ^ i >> 3); }
    int own() override { return static_cast<int>(strtol(value.count("address") ? value["address"].c_str() : "0x3C", nullptr, 16)); }
    void started(double t) override { I2c::started(t); mode = 2; c0 = p0 = col = page = start = offset = 0; c1 = 127; p1 = 7; mux = 63; contrast = 0x7F; flipX = flipY = all = inverse = on = pump = false; cmd.clear(); }
    double amps() const override { if (!on || !pump) return 0.4e-3; int n = 0; for (uint8_t b : ram) n += __builtin_popcount(b); return 2e-3 + n / 8192.0 * 25e-3 * (contrast + 40) / 295; }
    void opened(bool, double) override { kind = 0; }
    uint8_t wanted(int, double) override { return on ? 0 : 0x40; }
    bool written(uint8_t b, int, double) override { if (kind == 0) { kind = b & 0x80 ? (b & 0x40 ? 4 : 3) : (b & 0x40 ? 2 : 1); return true; } const int k = kind; if (k > 2) kind = 0; if (k & 1) command(b); else data(b); return true; }
    void data(uint8_t b) { ram[page * 128 + (flipX ? 127 - col : col)] = b; if (mode == 1) { if (++page > p1) { page = p0; if (++col > c1) col = c0; } } else if (++col > (mode ? 127 : c1)) { col = mode ? 0 : c0; if (!mode && ++page > p1) page = p0; } page &= 7; col &= 127; }
    void command(uint8_t b) { cmd.push_back(b); const uint8_t c = cmd[0]; const size_t n = c == 0x20 || c == 0x81 || c == 0x8D || c == 0xA8 || c == 0xD3 || c == 0xD5 || c == 0xD9 || c == 0xDA || c == 0xDB ? 2 : c == 0x21 || c == 0x22 || c == 0xA3 ? 3 : c == 0x26 || c == 0x27 ? 7 : c == 0x29 || c == 0x2A ? 6 : 1; if (cmd.size() < n) return;
        const int a = n > 1 ? cmd[1] : 0, z = n > 2 ? cmd[2] : 0;
        if (c < 0x10) col = (col & 0x70) | c; else if (c < 0x20) col = (col & 15) | (c & 7) << 4; else if (c == 0x20) mode = a & 3; else if (c == 0x21) { col = c0 = a & 127; c1 = z & 127; } else if (c == 0x22) { page = p0 = a & 7; p1 = z & 7; } else if (c >= 0x40 && c < 0x80) start = c & 63; else if (c == 0x81) contrast = a; else if (c == 0x8D) pump = a & 4; else if (c == 0xA0 || c == 0xA1) flipX = c & 1; else if (c == 0xA4 || c == 0xA5) all = c & 1; else if (c == 0xA6 || c == 0xA7) inverse = c & 1; else if (c == 0xA8) mux = a & 63; else if (c == 0xAE || c == 0xAF) on = c & 1; else if (c >= 0xB0 && c < 0xB8) page = c & 7; else if (c == 0xC0 || c == 0xC8) flipY = c & 8; else if (c == 0xD3) offset = a & 63; else if (c == 0x2F) host->remark("The display scrolls by itself on command 2F. That is not shown here");
        cmd.clear(); }
    /** Lit or not, how bright, and the picture row by row as one sees it with the pins at the top. */
    std::vector<uint8_t> look(double) override { std::vector<uint8_t> r(1026, 0); const bool lit = on && pump; if (on && !pump) host->remark("The display is on, but its charge pump is not (command 8D 14), so it stays dark"); r[0] = lit; r[1] = static_cast<uint8_t>(contrast); if (!lit) return r;
        for (int y = 0; y < 64; y++) { const int line = ((flipY ? y : 63 - y) + offset) & 63; if (line > mux) continue; const int from = (line + start) & 63; for (int x = 0; x < 128; x++) { const bool v = all || ((ram[from / 8 * 128 + 127 - x] >> (from & 7) & 1) != inverse); if (v) r[static_cast<size_t>(2 + y * 16 + x / 8)] |= static_cast<uint8_t>(128 >> (x & 7)); } } return r; } };

/** One or more MAX7219, each with its eight digits or rows. */
struct Max7219 : Gadget { struct One { uint8_t d[8] = {}, decode = 0, bright = 0, scan = 0, on = 0, test = 0; }; std::vector<One> all; uint64_t reg = 0; bool din = false; explicit Max7219(size_t n) : all(n) { pins = {"DIN", "CS", "CLK", "DOUT"}; least = 4; }
    void started(double) override { for (auto& o : all) o = {}; reg = 0; din = host->level(0); host->drive(3, Drive::Low); }
    double amps() const override { double a = 0; for (auto& o : all) { int n = 0; if (o.on) for (int i = 0; i <= o.scan; i++) n += __builtin_popcount(segments(o, i)); a += o.on ? 8e-3 + n * 40e-3 / 8 * (2 * o.bright + 1) / 32 : 150e-6; } return a; }
    static uint8_t segments(const One& o, int i) { if (o.test) return 255; if (!(o.decode >> i & 1)) return o.d[i]; static const uint8_t font[16] = {0x7E, 0x30, 0x6D, 0x79, 0x33, 0x5B, 0x5F, 0x70, 0x7F, 0x7B, 0x01, 0x4F, 0x37, 0x0E, 0x67, 0x00}; return static_cast<uint8_t>(font[o.d[i] & 15] | (o.d[i] & 128)); }
    void edge(int p, bool up, double t) override { if (p == 0) din = up; else if (p == 2) { if (up) reg = reg << 1 | din; else later(t + 25e-9, 3, reg >> (16 * all.size() - 1) & 1 ? Drive::High : Drive::Low); }
        else if (p == 1 && up) for (size_t i = 0; i < all.size(); i++) { const uint16_t w = static_cast<uint16_t>(reg >> 16 * i); const int a = w >> 8 & 15; const uint8_t v = w & 255; One& o = all[i]; if (a >= 1 && a <= 8) o.d[a - 1] = v; else if (a == 9) o.decode = v; else if (a == 10) o.bright = v & 15; else if (a == 11) o.scan = v & 7; else if (a == 12) o.on = v & 1; else if (a == 15) o.test = v & 1; } }
    /** For each chip its brightness (0 is off, then 1 to 16) and the segments of its digits: bit 7 is the point, bits 6 to 0 are A to G. */
    std::vector<uint8_t> look(double) override { std::vector<uint8_t> r; for (auto& o : all) { r.push_back(o.test ? 16 : o.on ? static_cast<uint8_t>(o.bright + 1) : 0); for (int i = 0; i < 8; i++) r.push_back(o.test || (o.on && i <= o.scan) ? segments(o, i) : 0); } return r; } };

struct Tm1637 : Gadget { uint8_t mem[6] = {}, ctl = 0; bool dio = true, clk = true, active = false; int bit = 0, n = 0, at = 0; uint8_t in = 0; bool fixed = false, first = true, data = false; Tm1637() { pins = {"DIO", "CLK"}; least = 3.0; }
    void started(double) override { memset(mem, 0, 6); ctl = 0; active = false; dio = host->level(0); clk = host->level(1); host->drive(0, Drive::Float); }
    double amps() const override { static const int duty[8] = {1, 2, 4, 10, 11, 12, 13, 14}; int k = 0; for (int i = 0; i < 4; i++) k += __builtin_popcount(mem[i]); return ctl & 8 ? 1e-3 + k * 10e-3 / 6 * duty[ctl & 7] / 16 : 0.5e-3; }
    void edge(int p, bool up, double t) override { if (p == 0) { dio = up; if (clk) { if (!up) { active = true; bit = 0; first = true; data = false; } else active = false; } return; } clk = up; if (!active) return;
        if (up) { if (bit < 8) { in = static_cast<uint8_t>(in >> 1 | (dio ? 128 : 0)); } bit++; } else if (bit == 8) { take(in); later(t + 100e-9, 0, Drive::Low); } else if (bit == 9) { later(t + 100e-9, 0, Drive::Float); bit = 0; } }
    void take(uint8_t b) { if (first) { first = false; if ((b & 0xC0) == 0x40) fixed = b & 4; else if ((b & 0xC0) == 0x80) ctl = b & 15; else if ((b & 0xC0) == 0xC0) { at = b & 15; data = true; } } else if (data) { if (at < 6) mem[at] = b; if (!fixed) at++; } }
    std::vector<uint8_t> look(double) override { std::vector<uint8_t> r = {static_cast<uint8_t>(ctl & 8 ? (ctl & 7) + 1 : 0)}; r.insert(r.end(), mem, mem + 6); return r; } };

struct Ws2812 : Gadget { std::vector<uint8_t> shown, next_; size_t n = 0; double rose = 0, fell = 0; bool pass = false; explicit Ws2812(size_t leds) : shown(leds * 3, 0), next_(leds * 3, 0) { pins = {"DIN", "DOUT"}; least = 3.5; most = 5.5; high = 0.6; low = 0.3; }
    void started(double t) override { std::fill(shown.begin(), shown.end(), 0); n = 0; fell = t; host->drive(1, Drive::Low); }
    void latch() { if (n >= 24) shown = next_; n = 0; }
    double amps() const override { double a = 0.6e-3 * static_cast<double>(shown.size()) / 3; for (uint8_t b : shown) a += b / 255.0 * 12e-3; return a; }
    void edge(int p, bool up, double t) override { if (p != 0) return; if (up) { if (t - fell > 280e-6) latch(); rose = t; pass = n >= shown.size() * 8; if (pass) later(t + 150e-9, 1, Drive::High); return; } fell = t; when = t + 281e-6; if (pass) { later(t + 150e-9, 1, Drive::Low); return; }
        const double w = t - rose; if (w < 150e-9) return; if (w > 5e-6) host->remark("A pulse on DIN was far too long for a bit"); const bool one = w > 0.6e-6; uint8_t& b = next_[n / 8]; b = static_cast<uint8_t>((b << 1) | one); n++; }
    void act(double t) override { if (t - fell >= 280e-6 && fell >= rose) latch(); }
    /** Red, green, blue of every light. They come over the wire as green, red, blue. */
    std::vector<uint8_t> look(double) override { std::vector<uint8_t> r(shown); for (size_t i = 0; i + 2 < r.size(); i += 3) std::swap(r[i], r[i + 1]); return r; } };

// ---- Things that move ----

struct Servo : Gadget { double angle = 90, target = 90, since = 0, rose = -1, lastPulse = -1; Servo() { pins = {"SIG"}; least = 3.5; most = 7.2; tolerates = 7.2; low = 0.2; high = 0.45; } static constexpr double kSpeed = 600;   // degrees a second: 0.1 s for 60 degrees at 4.8 V
    double at(double t) const { const double go = kSpeed * host->vcc() / 4.8 * std::max(0.0, t - since); return target > angle ? std::min(target, angle + go) : std::max(target, angle - go); }
    void started(double t) override { target = angle; since = t; rose = lastPulse = -1; } void stopped() override { target = angle; }
    bool moving = false; double amps() const override { return moving ? 0.2 : 6e-3; }
    void edge(int p, bool up, double t) override { if (p != 0) return; if (up) { if (lastPulse >= 0 && t - lastPulse < 4e-3) host->remark("Pulses come faster than 250 a second. An analog servo gets hot from that"); rose = t; return; } if (rose < 0) return; const double w = (t - rose) * 1e6; lastPulse = rose; if (w < 300 || w > 2800) return;
        const double to = std::clamp((w - 544) / (2400 - 544) * 180, 0.0, 180.0); angle = at(t); since = t; if (std::fabs(to - target) > 0.25) target = to; moving = std::fabs(target - angle) > 0.3; if (moving) when = t + std::fabs(target - angle) / (kSpeed * host->vcc() / 4.8) + 1e-6; }
    void act(double t) override { angle = at(t); since = t; moving = std::fabs(target - angle) > 0.3; if (moving) when = t + 5e-3; }
    /** The angle in hundredths of a degree. */
    std::vector<uint8_t> look(double t) override { const int a = static_cast<int>(std::lround(at(t) * 100)); return {static_cast<uint8_t>(a), static_cast<uint8_t>(a >> 8)}; } };

/** The contacts of a turning switch. It goes click by click to where the knob is, two milliseconds for each quarter of a click. */
struct Encoder : Gadget { long at = 0, goal = 0; bool known = false; Encoder() { pins = {"A", "B"}; least = 0; }
    void show(double t) { static const uint8_t code[4] = {0, 1, 3, 2}; const uint8_t c = code[((at % 4) + 4) % 4]; later(t, 0, c & 1 ? Drive::Low : Drive::Float); later(t, 1, c & 2 ? Drive::Low : Drive::Float); }
    void set(const std::string& k, const std::string& v, double t) override { if (k != "position") return; goal = std::lround(atof(v.c_str())) * 4; if (!known) { known = true; at = goal; } if (at != goal && when >= kNever) when = t + 1e-3; }
    void started(double t) override { show(t); if (at != goal) when = t + 1e-3; } void act(double t) override { if (at == goal) return; at += goal > at ? 1 : -1; show(t); if (at != goal) when = t + 2e-3; } };

// ---- Sensors ----

struct Sonar : Gadget { double rose = -1; bool busy = false; int phase = 0; Sonar() { pins = {"TRIG", "ECHO"}; least = 4.5; low = 0.2; high = 0.4; }
    void started(double) override { busy = false; phase = 0; rose = -1; host->drive(1, Drive::Low); } double amps() const override { return busy ? 15e-3 : 2e-3; }
    void edge(int p, bool up, double t) override { if (p != 0) return; if (up) { rose = t; return; } if (rose < 0 || busy) return; if (t - rose < 9.5e-6) { host->remark("The trigger pulse was shorter than 10 microseconds, so nothing was sent"); return; } busy = true; phase = 1; when = t + 460e-6; }   // eight periods of 40 kHz and some thinking first
    void act(double t) override { if (phase == 1) { host->drive(1, Drive::High); const double cm = num("distance", 100); phase = 2; when = t + (cm > 400 ? 38e-3 : std::max(cm, 2.0) / 100 * 2 / (331.3 + 0.606 * num("air", 20))); } else { host->drive(1, Drive::Low); busy = false; phase = 0; } } };

/** DHT11 and DHT22: the processor holds the line low, then forty bits come, long or short. */
struct Dht : Gadget { bool fine; double fell = -1, ready = 0; std::vector<double> plan; double last = -1e9; uint8_t b[5] = {}; bool busy = false; explicit Dht(bool f) : fine(f) { pins = {"DATA"}; least = 3.0; }
    void started(double t) override { ready = t + 1; fell = -1; busy = false; last = -1e9; host->drive(0, Drive::Float); } double amps() const override { return busy ? 1.5e-3 : 50e-6; }
    void edge(int, bool up, double t) override { if (busy) return; if (!up) { fell = t; return; } if (fell < 0) return; const double held = t - fell; fell = -1; if (held < (fine ? 0.8e-3 : 17e-3)) { if (held > 100e-6) host->remark(fine ? "The start signal was shorter than 1 ms" : "The start signal was shorter than the 18 ms this sensor needs"); return; }
        if (t < ready) { host->remark("Asked in the first second after switching on: the sensor does not answer yet"); return; }
        if (t - last >= (fine ? 2 : 1)) { last = t; const double h = std::clamp(num("humidity", 50), fine ? 0.0 : 20.0, fine ? 100.0 : 90.0), c = std::clamp(num("temperature", 25), fine ? -40.0 : 0.0, fine ? 80.0 : 50.0); if (fine) { const int x = static_cast<int>(std::lround(h * 10)), y = static_cast<int>(std::lround(std::fabs(c) * 10)) | (c < 0 ? 0x8000 : 0); b[0] = static_cast<uint8_t>(x >> 8); b[1] = static_cast<uint8_t>(x); b[2] = static_cast<uint8_t>(y >> 8); b[3] = static_cast<uint8_t>(y); } else { b[0] = static_cast<uint8_t>(std::lround(h)); b[1] = 0; b[2] = static_cast<uint8_t>(std::lround(c)); b[3] = 0; } b[4] = static_cast<uint8_t>(b[0] + b[1] + b[2] + b[3]); }
        else host->remark(fine ? "Asked again within 2 seconds: the sensor repeats its last reading" : "Asked again within 1 second: the sensor repeats its last reading");
        busy = true; double x = t + 30e-6; later(x, 0, Drive::Low); later(x += 80e-6, 0, Drive::Float); later(x += 80e-6, 0, Drive::Low); for (int i = 0; i < 40; i++) { later(x += 50e-6, 0, Drive::Float); later(x += b[i / 8] >> (7 - i % 8) & 1 ? 70e-6 : 27e-6, 0, Drive::Low); } later(x += 50e-6, 0, Drive::Float); when = x + 5e-6; }
    void act(double) override { busy = false; fell = -1; } };

struct Ds18b20 : Gadget { uint8_t rom[8], pad[9]; double fell = 0, done = 0; bool mine = false, line = true, waiting = false; int phase = 0, bit = 0; uint8_t in = 0; std::vector<uint8_t> out; bool selected = false; int searchBit = 0, searchStep = 0; Ds18b20() { pins = {"DQ"}; least = 3.0; }
    static uint8_t crc(const uint8_t* p, int n) { uint8_t c = 0; for (int i = 0; i < n; i++) { uint8_t b = p[i]; for (int k = 0; k < 8; k++) { const bool x = (c ^ b) & 1; c >>= 1; if (x) c ^= 0x8C; b >>= 1; } } return c; }
    enum { IDLE, ROM, MATCH, SEARCH, FUNCTION, WRITE, SEND, STATUS };
    void started(double) override { uint32_t h = 2166136261u; for (char c : ref) h = (h ^ static_cast<uint8_t>(c)) * 16777619u; rom[0] = 0x28; for (int i = 0; i < 4; i++) rom[1 + i] = static_cast<uint8_t>(h >> 8 * i); rom[5] = rom[6] = 0; rom[7] = crc(rom, 7); const uint8_t p[8] = {0x50, 0x05, 0x4B, 0x46, 0x7F, 0xFF, 0x0C, 0x10}; memcpy(pad, p, 8); pad[8] = crc(pad, 8); phase = IDLE; mine = waiting = false; done = 0; line = host->level(0); host->drive(0, Drive::Float); fell = 1e300; }
    double amps() const override { return done > 0 ? 1e-3 : 1e-6; }
    void finish(double t) { if (done > 0 && t >= done) { done = 0; const int cut = 3 - (pad[4] >> 5 & 3); int v = static_cast<int>(std::lround(std::clamp(num("temperature", 25), -55.0, 125.0) * 16)); v &= ~((1 << cut) - 1); pad[0] = static_cast<uint8_t>(v); pad[1] = static_cast<uint8_t>(v >> 8); pad[8] = crc(pad, 8); } }
    int sendBit() { finish(fell); if (phase == SEND) { const size_t k = static_cast<size_t>(bit); return k < out.size() * 8 ? out[k / 8] >> k % 8 & 1 : 1; } if (phase == STATUS) return done > 0 ? 0 : 1; if (phase == SEARCH && searchStep < 2) { const int b = rom[searchBit / 8] >> searchBit % 8 & 1; return searchStep ? !b : b; } return -1; }
    void edge(int, bool up, double t) override { if (up) { if (!mine && t - fell > 430e-6) { phase = ROM; bit = 0; in = 0; mine = true; waiting = false; when = kNever; later(t + 30e-6, 0, Drive::Low); later(t + 150e-6, 0, Drive::Float); when = t + 155e-6; } return; }
        if (mine) return; fell = t; const int b = sendBit(); if (b >= 0) { if (b == 0) { later(t + 1e-6, 0, Drive::Low); later(t + 32e-6, 0, Drive::Float); } if (phase == SEND) bit++; else if (phase == SEARCH) searchStep++; } else if (phase != IDLE) { waiting = true; when = t + 30e-6; } }
    void act(double t) override { if (mine) { mine = false; return; } if (!waiting) return; waiting = false; take(host->level(0), t); }
    void take(bool b, double t) { if (phase == SEARCH) { searchStep = 0; if (b != (rom[searchBit / 8] >> searchBit % 8 & 1)) { phase = IDLE; return; } if (++searchBit == 64) { phase = FUNCTION; bit = 0; } return; } in = static_cast<uint8_t>(in >> 1 | b << 7); if (++bit % 8) return; const uint8_t v = in;
        if (phase == ROM) { bit = 0; if (v == 0xCC) phase = FUNCTION; else if (v == 0x55) phase = MATCH; else if (v == 0xF0) { phase = SEARCH; searchBit = searchStep = 0; } else if (v == 0x33) { out.assign(rom, rom + 8); phase = SEND; } else phase = IDLE; }
        else if (phase == MATCH) { if (v != rom[bit / 8 - 1]) phase = IDLE; else if (bit == 64) { phase = FUNCTION; bit = 0; } }
        else if (phase == FUNCTION) { bit = 0; if (v == 0x44) { finish(t); done = t + 750e-3 / (1 << (3 - (pad[4] >> 5 & 3))); phase = STATUS; } else if (v == 0xBE) { finish(t); out.assign(pad, pad + 9); phase = SEND; } else if (v == 0x4E) phase = WRITE; else if (v == 0xB4) { out = {0xFF}; phase = SEND; } else phase = IDLE; }
        else if (phase == WRITE) { const int n = bit / 8 - 1; if (n < 3) { pad[2 + n] = n == 2 ? static_cast<uint8_t>((v & 0x60) | 0x1F) : v; pad[8] = crc(pad, 8); } if (n == 2) phase = IDLE; } } };

struct Bmp280 : I2c { uint8_t reg[256] = {}; int at = 0; double done = -1; bool fresh = false; Bmp280() { pins.push_back("SDO"); least = 1.7; most = 3.6; tolerates = 3.6; address = 0x76; }
    int own() override { return host->level(2) ? 0x77 : 0x76; } double amps() const override { return done > 0 || (reg[0xF4] & 3) == 3 ? 0.5e-3 : 1e-6; }
    static constexpr double T1 = 27504, T2 = 26435, T3 = -1000, P1 = 36477, P2 = -10685, P3 = 3024, P4 = 2855, P5 = 140, P6 = -7, P7 = 15500, P8 = -14600, P9 = 6000;   // the numbers of the example in the datasheet
    static double fineOf(double raw) { const double a = (raw / 16384 - T1 / 1024) * T2, b = raw / 131072 - T1 / 8192; return a + b * b * T3; }
    static double pressureOf(double raw, double f) { double a = f / 2 - 64000, b = a * a * P6 / 32768; b += a * P5 * 2; b = b / 4 + P4 * 65536; a = (P3 * a * a / 524288 + P2 * a) / 524288; a = (1 + a / 32768) * P1; double p = 1048576 - raw; p = (p - b / 4096) * 6250 / a; a = P9 * p * p / 2147483648.0; b = p * P8 / 32768; return p + (a + b + P7) / 16; }
    void started(double t) override { I2c::started(t); memset(reg, 0, sizeof reg); reg[0xD0] = 0x58; const double c[12] = {T1, T2, T3, P1, P2, P3, P4, P5, P6, P7, P8, P9}; for (int i = 0; i < 12; i++) { const int v = static_cast<int>(c[i]); reg[0x88 + 2 * i] = static_cast<uint8_t>(v); reg[0x89 + 2 * i] = static_cast<uint8_t>(v >> 8); } reg[0xF7] = reg[0xFA] = 0x80; done = -1; }
    static int times(int os) { return os == 0 ? 0 : 1 << (std::min(os, 5) - 1); }
    void measure() { double lo = 0, hi = 1048575; const double c = std::clamp(num("temperature", 25), -40.0, 85.0), hpa = std::clamp(num("pressure", 1013.25), 300.0, 1100.0) * 100; for (int i = 0; i < 40; i++) { const double m = (lo + hi) / 2; (fineOf(m) / 5120 < c ? lo : hi) = m; } const int ot = reg[0xF4] >> 5, op = reg[0xF4] >> 2 & 7; const int rt = static_cast<int>(lo); const double f = fineOf(rt); lo = 0; hi = 1048575; for (int i = 0; i < 40; i++) { const double m = (lo + hi) / 2; (pressureOf(m, f) > hpa ? lo : hi) = m; }
        put(0xFA, ot ? rt : 0x80000, ot); put(0xF7, op ? static_cast<int>(lo + 0.5) : 0x80000, op); }
    void put(int r, int v, int os) { const int cut = std::max(0, 5 - std::max(1, os)); if (os) v &= ~((1 << cut) - 1); reg[r] = static_cast<uint8_t>(v >> 12); reg[r + 1] = static_cast<uint8_t>(v >> 4); reg[r + 2] = static_cast<uint8_t>(v << 4); }
    double takes() const { return (1.25 + 2.3 * times(reg[0xF4] >> 5) + 2.3 * times(reg[0xF4] >> 2 & 7) + 0.575) * 1e-3; }
    void keep(double t) { if (done < 0 || t < done) return; measure(); if ((reg[0xF4] & 3) == 3) { static const double wait[8] = {0.5e-3, 62.5e-3, 125e-3, 250e-3, 500e-3, 1, 2, 4}; const double period = takes() + wait[reg[0xF5] >> 5]; done += period * std::ceil((t - done) / period + 1e-9); } else { done = -1; reg[0xF4] &= 0xFC; } }
    bool written(uint8_t b, int n, double t) override { if (n % 2 == 0) { at = b; return true; } keep(t); if (at == 0xE0 && b == 0xB6) { started(t); return true; } if (at == 0xF4 || at == 0xF5) { reg[at] = b; if (at == 0xF4) done = b & 3 ? t + takes() : -1; } return true; }
    void opened(bool reading, double t) override { if (reading) keep(t); } uint8_t wanted(int, double t) override { const int a = at; at = (at + 1) & 255; if (a == 0xF3) return (reg[0xF4] & 3) != 0 && done > 0 && done - t < takes() ? 8 : 0; return reg[a]; } };

struct Mpu6050 : I2c { uint8_t reg[128] = {}; int at = 0; double roll = 0, pitch = 0, last = 0, gx = 0, gy = 0, ax = 0, ay = 0, az = 1; Mpu6050() { pins.push_back("AD0"); pins.push_back("INT"); least = 2.4; most = 3.46; tolerates = 5.5; }   // the usual board has a 3.3 V regulator; see the library
    int own() override { return host->level(2) ? 0x69 : 0x68; } double amps() const override { return reg[0x6B] & 0x40 ? 10e-6 : 3.9e-3; }
    void started(double t) override { I2c::started(t); memset(reg, 0, sizeof reg); reg[0x6B] = 0x40; reg[0x75] = 0x68; last = t; roll = num("roll"); pitch = num("pitch"); host->drive(3, Drive::Low); }
    /** The board follows the sliders at 180 degrees a second, and the gyroscope feels that. */
    void move(double t) { const double dt = t - last; last = t; auto go = [&](double& a, double to, double& rate) { const double most = 180 * dt, d = std::clamp(to - a, -most, most); a += d; rate = dt > 1e-6 ? d / dt : 0; }; if (dt > 1e-6) { go(roll, num("roll"), gx); go(pitch, num("pitch"), gy); } const double r = roll * M_PI / 180, p = pitch * M_PI / 180; ax = -std::sin(p); ay = std::cos(p) * std::sin(r); az = std::cos(p) * std::cos(r); }
    void sample(double t) { if (reg[0x6B] & 0x40) return; move(t); const double a = 16384 >> (reg[0x1C] >> 3 & 3), g = 131.0 / (1 << (reg[0x1B] >> 3 & 3)); const double v[7] = {ax * a, ay * a, az * a, (num("temperature", 25) - 36.53) * 340, gx * g, gy * g, num("spin") * g}; for (int i = 0; i < 7; i++) { const int x = static_cast<int>(std::lround(std::clamp(v[i], -32768.0, 32767.0))); reg[0x3B + 2 * i] = static_cast<uint8_t>(x >> 8); reg[0x3C + 2 * i] = static_cast<uint8_t>(x); } }
    double period() const { return (1 + reg[0x19]) * ((reg[0x1A] & 7) % 7 ? 1e-3 : 125e-6); } bool pulse = false;
    void act(double t) override { if (pulse) { pulse = false; host->drive(3, Drive::Low); when = t + period() - 50e-6; } else { pulse = true; host->drive(3, Drive::High); when = t + 50e-6; } }
    bool written(uint8_t b, int n, double t) override { if (n == 0) { at = b & 127; return true; } if (at == 0x6B && b & 0x80) { started(t); return true; } if (at != 0x75) reg[at] = b; if (at == 0x38) when = b & 1 ? t + period() : kNever; if (at == 0x6A && b & 0x40) host->remark("The queue and the motion processor of this sensor are not simulated"); if (at == 0x6B) last = t; at = (at + 1) & 127; return true; }
    void opened(bool reading, double t) override { if (reading) sample(t); } uint8_t wanted(int, double) override { const int a = at; at = (at + 1) & 127; return a == 0x3A ? 1 : reg[a]; } };

struct Hx711 : Gadget { int count = 0, gain = 0; uint32_t code = 0; bool ready = false, down = false; double watch = kNever, turn = kNever; Hx711() { pins = {"SCK", "DOUT", "a+", "a-", "e+"}; least = 2.6; }
    double amps() const override { return down ? 1e-6 : 1.5e-3; } double period() const { return num("rate", 0) > 0.5 ? 12.5e-3 : 100e-3; }
    void plan(double w, double c) { watch = w; turn = c; when = std::min(watch, turn); }
    void started(double t) override { count = gain = 0; down = ready = false; host->drive(1, Drive::High); plan(kNever, t + 4 * period()); }   // the first four readings are not settled
    void act(double t) override { if (watch <= t && host->level(0)) { down = true; ready = false; host->drive(1, Drive::High); plan(kNever, kNever); return; } if (turn > t) { plan(watch <= t ? kNever : watch, turn); return; }
        if (count > 24) gain = std::min(count, 27) - 25; count = 0; if (gain == 1) host->remark("Channel B is not brought out on this board");   // 25, 26 or 27 pulses choose what is measured next
        const double full = 0.5 * std::max(1.0, host->volts(4)) / (gain == 2 ? 64 : 128), x = gain == 1 ? 0 : (host->volts(2) - host->volts(3)) / full * 8388608; code = static_cast<uint32_t>(static_cast<int32_t>(std::lround(std::clamp(x, -8388608.0, 8388607.0)))) & 0xFFFFFF; ready = true; host->drive(1, Drive::Low); plan(watch <= t ? kNever : watch, t + period()); }
    void edge(int p, bool up, double t) override { if (p != 0) return; if (!up) { if (down) started(t); else plan(kNever, turn); return; } if (down) return; if (!ready && count == 0) { plan(t + 60e-6, turn); return; }
        if (++count <= 24) later(t + 100e-9, 1, code >> (24 - count) & 1 ? Drive::High : Drive::Low); else { later(t + 100e-9, 1, Drive::High); ready = false; } plan(t + 60e-6, count >= 25 ? t + period() : std::max(turn, t + 1e-3)); } };
}  // namespace

std::unique_ptr<Gadget> makeModule(const std::string& kind);   // gadgets_modules.cpp
std::unique_ptr<Gadget> makeGadget(const std::string& k) {
    if (k == "lcd16x2") return std::make_unique<Lcd>(16, 2); if (k == "lcd20x4") return std::make_unique<Lcd>(20, 4); if (k == "lcd16x2i2c") return std::make_unique<LcdI2c>(16, 2); if (k == "lcd20x4i2c") return std::make_unique<LcdI2c>(20, 4);
    if (k == "ssd1306") return std::make_unique<Oled>(); if (k == "max7219") return std::make_unique<Max7219>(1); if (k == "max7219x4") return std::make_unique<Max7219>(4); if (k == "tm1637") return std::make_unique<Tm1637>();
    if (k.rfind("ws2812x", 0) == 0) return std::make_unique<Ws2812>(static_cast<size_t>(std::clamp(atoi(k.c_str() + 7), 1, 256)));
    if (k == "servo") return std::make_unique<Servo>(); if (k == "encoder") return std::make_unique<Encoder>(); if (k == "hcsr04") return std::make_unique<Sonar>(); if (k == "dht22" || k == "dht11") return std::make_unique<Dht>(k == "dht22");
    if (k == "ds18b20") return std::make_unique<Ds18b20>(); if (k == "bmp280") return std::make_unique<Bmp280>(); if (k == "mpu6050") return std::make_unique<Mpu6050>(); if (k == "hx711") return std::make_unique<Hx711>();
    return makeModule(k);
}
}  // namespace bench
