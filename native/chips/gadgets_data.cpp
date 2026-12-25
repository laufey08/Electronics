// Converters between voltages and numbers, serial memories and the SD card.
#include "gadgets_bus.h"
#include <algorithm>
#include <cstdio>
#include <cstring>
#include <deque>

namespace bench {
namespace {
using Bytes = std::vector<uint8_t>;
Bytes hexBytes(const std::string& s) { Bytes r; int half = -1; for (char c : s) { const int v = c >= '0' && c <= '9' ? c - '0' : (c | 32) >= 'a' && (c | 32) <= 'f' ? (c | 32) - 'a' + 10 : -1; if (v < 0) continue; if (half < 0) half = v; else { r.push_back(static_cast<uint8_t>(half << 4 | v)); half = -1; } } return r; }
Bytes head(const Bytes& m) { return Bytes(m.begin(), m.begin() + static_cast<long>(std::min<size_t>(m.size(), 1024))); }

/** MCP3008: a start bit, four bits that choose the input, then the ten bits of the answer, highest first and once more the other way round. */
struct Mcp3008 : Gadget {
    int n = -1, choice = 0, code = 0; double rose = -1;
    Mcp3008() { pins = {"CS", "CLK", "DIN", "DOUT", "c0", "c1", "c2", "c3", "c4", "c5", "c6", "c7", "ref"}; low = 0.3; high = 0.7; } double amps() const override { return host->level(0) ? 5e-9 : 425e-6; }
    void started(double) override { n = -1; host->drive(3, Drive::Float); }
    void convert() { const int ch = choice & 7; const bool single = choice & 8; const double ref = std::max(0.01, host->volts(12)); const double v = single ? host->volts(4 + ch) : host->volts(4 + ch) - host->volts(4 + (ch ^ 1)); code = std::clamp(static_cast<int>(std::floor(v / ref * 1024)), 0, 1023); }
    void edge(int p, bool up, double t) override {
        if (p == 0) { n = up ? -1 : 0; if (up) later(t + 100e-9, 3, Drive::Float); return; } if (p != 1 || n < 0) return;
        if (up) { const double fastest = 1.35e6 + (host->vcc() - 2.7) * (3.6e6 - 1.35e6) / 2.3; if (rose > 0 && n > 1 && t - rose < 0.9 / fastest) host->remark("Its clock is faster than allowed at this supply, so real readings would be wrong"); rose = t;
            if (n == 0) { if (host->level(2)) { n = 1; choice = 0; } return; } if (n <= 4) choice = choice << 1 | host->level(2); n++; return; }
        // n counts the rising edges with the start bit as the first; the answer begins after the sixth.
        if (n == 6) { convert(); out(false, t); } else if (n >= 7 && n <= 16) out(code >> (16 - n) & 1, t); else if (n >= 17 && n <= 25) out(code >> (n - 16) & 1, t); else if (n > 25) out(false, t);
    }
    void out(bool b, double t) { later(t + 125e-9, 3, b ? Drive::High : Drive::Low); } };

/** ADS1115: 16 bits, four inputs, an amplifier in front. */
struct Ads1115 : I2c {
    uint16_t reg[4] = {0, 0x8583, 0x8000, 0x7FFF}; int at = 0; double done = kNever; int hits = 0; bool alarm = false; bool scl_ = true, sda_ = true, high_ = false, likeSda = true, lowAtData = false; uint8_t top = 0;
    Ads1115() { pins.insert(pins.end(), {"ALERT", "c0", "c1", "c2", "c3", "addr"}); least = 2.0; low = 0.3; high = 0.7; } double amps() const override { return done < kNever ? 150e-6 : 0.5e-6; }
    // The address comes from the wire that ADDR hangs on: ground, the supply, SDA or SCL. That shows in how it moves while the address is sent.
    int own() override { return 0x48 + (likeSda ? 2 : !high_ ? 0 : lowAtData ? 3 : 1); }
    void edge(int p, bool up, double t) override { const bool a = host->volts(7) > host->vcc() / 2; if (p == 1) { if (up && a != sda_) likeSda = false; scl_ = up; } else if (p == 0) { if (scl_ && !up) { high_ = a; likeSda = true; lowAtData = false; } else if (!scl_ && !a) lowAtData = true; sda_ = up; } I2c::edge(p, up, t); }
    double rate() const { static const double hz[8] = {8, 16, 32, 64, 128, 250, 475, 860}; return hz[reg[1] >> 5 & 7]; }
    void started(double t) override { I2c::started(t); reg[0] = 0; reg[1] = 0x8583; reg[2] = 0x8000; reg[3] = 0x7FFF; at = 0; done = kNever; alarm = false; host->drive(2, Drive::Float); }
    bool written(uint8_t b, int n, double t) override { if (n == 0) at = b & 3; else if (n == 1) top = b; else if (n == 2 && at) { const uint16_t v = static_cast<uint16_t>(top << 8 | b); const bool begin = at == 1 && (!(v & 0x100) || v & 0x8000); reg[at] = v; if (begin) { done = when = t + 1 / rate() + 25e-6; hits = 0; } else if (at == 1) done = kNever; signal(t); } return true; }
    uint8_t wanted(int n, double) override { uint16_t v = reg[at]; if (at == 1) v = static_cast<uint16_t>((v & 0x7FFF) | (done < kNever && v & 0x100 ? 0 : 0x8000)); return static_cast<uint8_t>(n & 1 ? v : v >> 8); }
    void act(double t) override { if (done > t + 1e-12) return; static const double range[8] = {6.144, 4.096, 2.048, 1.024, 0.512, 0.256, 0.256, 0.256}; const int m = reg[1] >> 12 & 7; auto c = [&](int i) { const double v = host->volts(3 + i); if (v > host->vcc() + 0.3 || v < -0.3) host->remark("A voltage on its inputs is above its supply or below ground"); return v; };
        const double v = m >= 4 ? c(m - 4) : m == 0 ? c(0) - c(1) : c(m - 1) - c(3); reg[0] = static_cast<uint16_t>(static_cast<int16_t>(std::clamp(std::lround(v / range[reg[1] >> 9 & 7] * 32768), -32768L, 32767L)));
        if (reg[1] & 0x100) done = kNever; else done = when = t + 1 / rate(); const bool ready = reg[3] & 0x8000 && !(reg[2] & 0x8000); const int q = reg[1] & 3; const int16_t x = static_cast<int16_t>(reg[0]), lo = static_cast<int16_t>(reg[2]), hi = static_cast<int16_t>(reg[3]);
        if (ready) { alarm = true; signal(t); if (!(reg[1] & 0x100)) { later(t + 8e-6, 2, reg[1] & 8 ? Drive::Low : Drive::Float); } return; }
        const bool window = reg[1] & 16; const bool out = window ? x > hi || x < lo : x > hi; hits = out ? hits + 1 : 0; if (q < 3 && hits >= (q == 2 ? 4 : q + 1)) alarm = true; else if (window ? !out : x < lo) alarm = false; signal(t); }
    void signal(double t) { const bool on = (reg[1] & 3) != 3 && alarm; later(t, 2, on != ((reg[1] & 8) != 0) && (reg[1] & 3) != 3 ? Drive::Low : Drive::Float); } };

/** MCP4725: a number of 12 bits becomes a share of the supply. ZOUT is a point inside the part; its output stage follows it. */
struct Mcp4725 : I2c {
    int code = 0, off = 0, kept = 0x800, keptOff = 0; Bytes in; double busy = -1; Mcp4725() { pins.insert(pins.end(), {"A0", "ZOUT"}); low = 0.3; high = 0.7; } int own() override { return 0x60 | host->level(2); } double amps() const override { return off ? 60e-9 : 210e-6; }
    void show() { host->analog(3, off ? 0 : code / 4096.0, 10e3); } void started(double t) override { I2c::started(t); code = kept; off = keptOff; show(); }
    void opened(bool, double) override { in.clear(); } bool written(uint8_t b, int, double t) override { in.push_back(b); if (!(in[0] >> 6)) { if (in.size() == 2) { off = in[0] >> 4 & 3; code = (in[0] & 15) << 8 | b; in.clear(); show(); } } else if (in.size() == 3) { off = in[0] >> 1 & 3; code = in[1] << 4 | in[2] >> 4; if (in[0] >> 5 == 3) { kept = code; keptOff = off; busy = t + 25e-3; } in.clear(); show(); } return true; }
    uint8_t wanted(int n, double t) override { switch (n % 5) { case 0: return static_cast<uint8_t>((t < busy ? 0 : 0x80) | 0x40 | off << 1); case 1: return static_cast<uint8_t>(code >> 4); case 2: return static_cast<uint8_t>(code << 4); case 3: return static_cast<uint8_t>(keptOff << 5 | kept >> 8); default: return static_cast<uint8_t>(kept); } }
    Bytes look(double) override { return {static_cast<uint8_t>(code >> 8), static_cast<uint8_t>(code)}; } };

/** PCF8591: four inputs and one output of 8 bits. What it sends is the reading before the last one, as in the real part. */
struct Pcf8591 : I2c {
    uint8_t control = 0, dac = 0, last = 0x80; int channel = 0; Pcf8591() { pins.insert(pins.end(), {"A0", "A1", "A2", "ZOUT", "c0", "c1", "c2", "c3", "ref", "agnd"}); least = 2.5; most = 6; low = 0.3; high = 0.7; } int own() override { return 0x48 | host->level(2) | host->level(3) << 1 | host->level(4) << 2; }
    void show() { const double v = host->volts(11) + (host->volts(10) - host->volts(11)) * dac / 256; host->analog(5, control & 0x40 ? v / std::max(1.0, host->vcc()) : 0, 10e3); } void started(double t) override { I2c::started(t); control = dac = 0; last = 0x80; show(); }
    bool written(uint8_t b, int n, double) override { if (n == 0) { control = b; channel = b & 3; } else dac = b; show(); return true; }
    uint8_t convert() { auto c = [&](int i) { return host->volts(6 + i); }; const int m = control >> 4 & 3; const double g = host->volts(11), lsb = std::max(0.01, host->volts(10) - g) / 256; auto one = [&](int i) { return static_cast<uint8_t>(std::clamp(std::floor((c(i) - g) / lsb), 0.0, 255.0)); }; auto two = [&](int i, int k) { return static_cast<uint8_t>(static_cast<int8_t>(std::clamp(std::floor((c(i) - c(k)) / lsb), -128.0, 127.0))); };
        return m == 0 ? one(channel) : m == 1 ? two(std::min(channel, 2), 3) : m == 2 ? (channel < 2 ? one(channel) : two(2, 3)) : channel & 1 ? two(2, 3) : two(0, 1); }
    uint8_t wanted(int, double) override { const uint8_t r = last; last = convert(); if (control & 4) { const int count = (control >> 4 & 3) == 0 ? 4 : (control >> 4 & 3) == 3 ? 2 : 3; channel = (channel + 1) % count; } return r; } };

/** 24C02 and 24C256. Writes wrap round inside a page, and while the memory writes it does not answer. */
struct Eeprom24 : I2c {
    Bytes mem; size_t page, at = 0; int wide; double busy = -1; bool dirty = false, first = true; Eeprom24(size_t size, size_t page) : mem(size, 0xFF), page(page), wide(size > 2048 ? 2 : 1) { pins.insert(pins.end(), {"A0", "A1", "A2", "WP"}); least = 1.8; low = 0.3; high = 0.7; }
    double amps() const override { return 0.1e-3; } double now = 0; int own() override { return now < busy ? -1 : 0x50 | host->level(2) | host->level(3) << 1 | host->level(4) << 2; } void edge(int p, bool up, double t) override { now = t; I2c::edge(p, up, t); }
    void set(const std::string& k, const std::string& v, double) override { if (k != "data" || (v == value[k] && !first)) return; first = false; value[k] = v; std::fill(mem.begin(), mem.end(), 0xFF); const Bytes b = hexBytes(v); std::copy_n(b.begin(), std::min(b.size(), mem.size()), mem.begin()); }
    bool written(uint8_t b, int n, double) override { if (n < wide) { at = n == 0 ? b : at << 8 | b; at %= mem.size(); return true; } if (host->level(5)) { host->remark("Something was written while WP is high: the memory ignored it"); return false; } mem[at] = b; at = at / page * page + (at + 1) % page; dirty = true; return true; }
    void closed(double t) override { if (dirty) { dirty = false; busy = t + 5e-3; } } uint8_t wanted(int, double) override { const uint8_t b = mem[at]; at = (at + 1) % mem.size(); return b; } Bytes look(double) override { return head(mem); } };

/** 93C46: 128 bytes or 64 words behind three wires and an answer. */
struct Eeprom93 : Gadget {
    Bytes mem; bool open = false, first = true; int n = -1; uint32_t in = 0; bool reading = false; int left = 0; size_t at = 0; double busy = -1; bool waiting = false; Eeprom93() : mem(128, 0xFF) { pins = {"CS", "SK", "DI", "DO", "ORG"}; least = 2.0; low = 0.3; high = 0.7; }
    void set(const std::string& k, const std::string& v, double) override { if (k != "data" || (v == value[k] && !first)) return; first = false; value[k] = v; std::fill(mem.begin(), mem.end(), 0xFF); const Bytes b = hexBytes(v); std::copy_n(b.begin(), std::min(b.size(), mem.size()), mem.begin()); }
    double amps() const override { return host->level(0) ? 1e-3 : 2e-6; } bool words() { return host->level(4); } int addressBits() { return words() ? 6 : 7; } int size() { return words() ? 16 : 8; } void started(double) override { open = false; n = -1; busy = -1; host->drive(3, Drive::Float); }
    void store(size_t a, uint32_t v) { if (words()) { mem[a * 2 % 128] = static_cast<uint8_t>(v >> 8); mem[a * 2 % 128 + 1] = static_cast<uint8_t>(v); } else mem[a % 128] = static_cast<uint8_t>(v); }
    void edge(int p, bool up, double t) override {
        if (p == 0) { if (up) { n = -1; reading = false; if (waiting) { host->drive(3, t < busy ? Drive::Low : Drive::High); if (t < busy) when = busy; } } else { finish(t); n = -1; later(t + 100e-9, 3, Drive::Float); } return; }
        if (p != 1 || !up || !host->level(0) || t < busy) return; const bool d = host->level(2); if (n < 0) { if (d) { n = 0; in = 0; waiting = false; later(t, 3, Drive::Float); } return; }
        if (reading) { if (left == 0) { at++; left = size(); } left--; const uint32_t v = words() ? static_cast<uint32_t>(mem[at * 2 % 128] << 8 | mem[at * 2 % 128 + 1]) : mem[at % 128]; later(t + 200e-9, 3, v >> left & 1 ? Drive::High : Drive::Low); return; }
        in = in << 1 | d; n++; if (n == 2 + addressBits() && in >> addressBits() == 2) { reading = true; at = in & ((1u << addressBits()) - 1); left = size(); later(t + 200e-9, 3, Drive::Low); } }
    void finish(double t) { if (n < 2 + addressBits() || reading) return; const int a = addressBits(), extra = n - 2 - a; const uint32_t c = in >> extra; const int op = static_cast<int>(c >> a), sub = static_cast<int>(c >> (a - 2) & 3); const size_t where = c & ((1u << a) - 1); const uint32_t data = in & ((1u << extra) - 1); bool wrote = false;
        if (op == 0 && sub == 3 && !extra) open = true; else if (op == 0 && sub == 0 && !extra) open = false; else if (!open) { host->remark("It was told to write, but not to allow writing first (EWEN)"); return; }
        else if (op == 1 && extra == size()) { store(where, data); wrote = true; } else if (op == 3 && !extra) { store(where, 0xFFFF); wrote = true; } else if (op == 0 && (sub == 2 || (sub == 1 && extra == size()))) { for (size_t i = 0; i < 128; i++) store(i, sub == 2 ? 0xFFFF : data); wrote = true; } if (wrote) { busy = t + 3e-3; waiting = true; } }
    void act(double) override { if (host->level(0) && n < 0) host->drive(3, Drive::High); } Bytes look(double) override { return mem; } };

/** An SD card of 32 MB, formatted with FAT16, talking SPI. What the program writes stays until the project is closed. */
struct SdCard : Spi {
    static constexpr uint32_t kBlocks = 65536, kFat = 128, kRoot = 32, kStart = 1, kPerCluster = 2;   // one boot sector, two tables, the root directory with 512 entries, then the files
    std::map<uint32_t, Bytes> disk; Bytes cmd; std::deque<uint8_t> answer; bool ready = false, app = false, idle = true, first = true; int taking = 0; bool many = false; uint32_t block = 0; Bytes data; int streaming = -1; int asked = 0; std::string seen;
    SdCard() { least = 2.7; most = 3.6; tolerates = 3.9; format(); } double amps() const override { return chosen ? 30e-3 : 0.3e-3; }
    static void two(Bytes& b, size_t at, uint32_t v) { b[at] = static_cast<uint8_t>(v); b[at + 1] = static_cast<uint8_t>(v >> 8); } static void four(Bytes& b, size_t at, uint32_t v) { two(b, at, v); two(b, at + 2, v >> 16); }
    Bytes& at(uint32_t n) { Bytes& b = disk[n]; if (b.empty()) b.assign(512, 0); return b; }
    void format() { disk.clear(); Bytes& b = at(0); static const uint8_t jump[11] = {0xEB, 0x3C, 0x90, 'B', 'E', 'N', 'C', 'H', ' ', ' ', ' '}; memcpy(b.data(), jump, 11); two(b, 11, 512); b[13] = kPerCluster; two(b, 14, kStart); b[16] = 2; two(b, 17, 512); two(b, 19, 65535); b[21] = 0xF8; two(b, 22, kFat); two(b, 24, 63); two(b, 26, 255); b[36] = 0x80; b[38] = 0x29; four(b, 39, 0x20261224); memcpy(b.data() + 43, "BENCH      FAT16   ", 19); b[510] = 0x55; b[511] = 0xAA; for (uint32_t f = 0; f < 2; f++) four(at(kStart + f * kFat), 0, 0xFFFFFFF8); }
    uint16_t link(uint32_t c) { const Bytes& b = at(kStart + c / 256); return static_cast<uint16_t>(b[c % 256 * 2] | b[c % 256 * 2 + 1] << 8); } static uint32_t sector(uint32_t c) { return kStart + 2 * kFat + kRoot + (c - 2) * kPerCluster; }
    /** Puts a file on the empty card. */
    void put(const std::string& name, const std::string& text) { char n[12] = "           "; size_t dot = name.rfind('.'); for (size_t i = 0, k = 0; i < name.size() && k < 11; i++) { if (i == dot) { k = 8; continue; } if (k < 8 || (dot != std::string::npos && i > dot)) n[k++] = static_cast<char>(toupper(name[i])); }
        Bytes& root = at(kStart + 2 * kFat); memcpy(root.data(), n, 11); root[11] = 0x20; two(root, 24, (2026 - 1980) << 9 | 1 << 5 | 1); two(root, 26, text.empty() ? 0 : 2); four(root, 28, static_cast<uint32_t>(text.size())); const uint32_t each = kPerCluster * 512, clusters = static_cast<uint32_t>((text.size() + each - 1) / each);
        for (uint32_t c = 0; c < clusters; c++) { for (uint32_t f = 0; f < 2; f++) two(at(kStart + f * kFat + (c + 2) / 256), (c + 2) % 256 * 2, c + 1 < clusters ? c + 3 : 0xFFFF); for (uint32_t s = 0; s < kPerCluster; s++) { const size_t from = (c * kPerCluster + s) * size_t{512}; if (from < text.size()) memcpy(at(sector(c + 2) + s).data(), text.data() + from, std::min<size_t>(512, text.size() - from)); } } }
    void set(const std::string& k, const std::string& v, double) override { if (v == value[k] && !first) return; value[k] = v; if (value.count("file") && value.count("text")) { first = false; format(); std::string t; for (size_t i = 0; i < value["text"].size(); i++) if (value["text"][i] == '\\' && value["text"][i + 1] == 'n') { t += "\r\n"; i++; } else t += value["text"][i]; if (!value["file"].empty()) put(value["file"], t); } }
    /** The files in the root directory with what is in them: name, a line break, up to 700 bytes, a zero byte. */
    Bytes look(double) override { std::string r; for (uint32_t s = 0; s < kRoot && r.size() < 1500; s++) { if (!disk.count(kStart + 2 * kFat + s)) continue; const Bytes d = at(kStart + 2 * kFat + s); for (size_t e = 0; e < 512; e += 32) { if (!d[e] || d[e] == 0xE5 || d[e + 11] & 0x18) continue; for (size_t i = 0; i < 11; i++) { if (i == 8 && d[e + 8] != ' ') r += '.'; if (d[e + i] != ' ') r += static_cast<char>(d[e + i]); } r += '\n';
            size_t left = std::min<size_t>(700, d[e + 28] | d[e + 29] << 8 | d[e + 30] << 16); uint32_t c = d[e + 26] | d[e + 27] << 8; while (left && c >= 2 && c < 0xFFF0) { for (uint32_t k = 0; k < kPerCluster && left; k++) { const Bytes& x = at(sector(c) + k); const size_t m = std::min<size_t>(512, left); r.append(x.begin(), x.begin() + static_cast<long>(m)); left -= m; } c = link(c); } r += '\0'; } }
        return Bytes(r.begin(), r.begin() + static_cast<long>(std::min<size_t>(r.size(), 1500))); }
    void started(double t) override { ready = app = false; idle = true; cmd.clear(); answer.clear(); taking = 0; streaming = -1; Spi::started(t); } uint8_t opened(double) override { cmd.clear(); return 0xFF; }
    static uint16_t crc(const Bytes& b) { uint16_t c = 0; for (uint8_t x : b) { c = static_cast<uint16_t>(c ^ x << 8); for (int i = 0; i < 8; i++) c = static_cast<uint16_t>(c & 0x8000 ? c << 1 ^ 0x1021 : c << 1); } return c; }
    void send(const Bytes& b) { answer.push_back(0xFF); answer.push_back(0xFE); answer.insert(answer.end(), b.begin(), b.end()); const uint16_t c = crc(b); answer.push_back(static_cast<uint8_t>(c >> 8)); answer.push_back(static_cast<uint8_t>(c)); }
    void sendBlock(uint32_t n) { send(disk.count(n) ? disk[n] : Bytes(512, 0)); }
    uint8_t swapped(uint8_t b, double) override {
        if (taking) { take(b); } else if (cmd.empty() ? (b & 0xC0) == 0x40 : true) { cmd.push_back(b); if (cmd.size() == 6) { obey(); cmd.clear(); } }
        if (answer.empty() && streaming >= 0) { sendBlock(static_cast<uint32_t>(streaming)); streaming++; } if (answer.empty()) return 0xFF; const uint8_t r = answer.front(); answer.pop_front(); return r; }
    void take(uint8_t b) { if (taking == 1) { if (b == (many ? 0xFC : 0xFE)) { taking = 2; data.clear(); } else if (many && b == 0xFD) { taking = 0; many = false; for (int i = 0; i < 4; i++) answer.push_back(0); } return; } data.push_back(b); if (data.size() == 514) { data.resize(512); if (block < kBlocks) at(block) = data; answer.push_back(0xE5); for (int i = 0; i < 8; i++) answer.push_back(0); block++; taking = many ? 1 : 0; } }
    void obey() { const int c = cmd[0] & 63; const uint32_t a = static_cast<uint32_t>(cmd[1]) << 24 | static_cast<uint32_t>(cmd[2] << 16 | cmd[3] << 8 | cmd[4]); const bool special = app; app = false; answer.clear(); answer.push_back(0xFF); const uint8_t state = idle ? 1 : 0; auto r1 = [&](int v) { answer.push_back(static_cast<uint8_t>(v)); };
        if (c == 12) { streaming = -1; r1(state); return; } if (c == 0) { idle = true; asked = 0; r1(1); return; } if (c == 8) { r1(state); answer.insert(answer.end(), {0, 0, cmd[3], cmd[4]}); answer[answer.size() - 2] &= 15; return; } if (c == 55) { app = true; r1(state); return; }
        if (c == 41 && special) { if (++asked > 2) idle = false; r1(idle ? 1 : 0); return; } if (c == 1) { idle = false; r1(0); return; } if (c == 58) { r1(state); answer.insert(answer.end(), {static_cast<uint8_t>(idle ? 0 : 0x80), 0xFF, 0x80, 0}); return; } if (idle) { r1(5); return; }
        const uint32_t n = a / 512; const bool good = a % 512 == 0 && n < kBlocks; if (c == 13) { r1(0); r1(0); } else if (c == 16) r1(a == 512 ? 0 : 0x40); else if (c == 17 || c == 18 || c == 24 || c == 25) { if (!good) { r1(0x40); return; } r1(0); if (c == 17) sendBlock(n); else if (c == 18) streaming = static_cast<int>(n); else { block = n; taking = 1; many = c == 25; } }
        else if (c == 9) { const uint32_t size = kBlocks / 512 - 1; r1(0); Bytes d = {0, 0x26, 0, 0x32, 0x5F, 0x59, static_cast<uint8_t>(0x80 | size >> 10), static_cast<uint8_t>(size >> 2), static_cast<uint8_t>(size << 6 | 0x2D), 0xB7, 0xFF, 0xBF, 0x16, 0x80, 0, 1}; send(d); } else if (c == 10) { r1(0); send({0, 'B', 'E', 'B', 'E', 'N', 'C', 'H', 16, 0, 0, 0, 1, 1, 0xAC, 1}); } else if (c == 23 && special) r1(0); else r1(4); } };

}  // namespace
std::unique_ptr<Gadget> makeData(const std::string& k) {
    if (k == "mcp3008") return std::make_unique<Mcp3008>(); if (k == "ads1115") return std::make_unique<Ads1115>(); if (k == "mcp4725") return std::make_unique<Mcp4725>(); if (k == "pcf8591") return std::make_unique<Pcf8591>(); if (k == "24c02") return std::make_unique<Eeprom24>(256, 8); if (k == "24c256") return std::make_unique<Eeprom24>(32768, 64);
    if (k == "93c46") return std::make_unique<Eeprom93>(); if (k == "sdcard") return std::make_unique<SdCard>(); return nullptr;
}
}  // namespace bench
