// The peripherals, against the numbers that the datasheets promise. Programs come from avr-gcc (see run.sh).
#include "../avr.h"
#include <chrono>
#include <cmath>
#include <cstdio>
#include <fstream>
#include <functional>
#include <map>
#include <memory>
#include <sstream>
#include <string>
using namespace bench;
static std::string dir, chipDir; static int bad = 0;
static std::string file(const std::string& p) { std::ifstream f(p, std::ios::binary); std::stringstream s; s << f.rdbuf(); return s.str(); }
static void same(const std::string& what, const std::string& got, const std::string& want) { const bool ok = got == want; printf("%s %s\n", ok ? "ok  " : "BAD ", what.c_str()); if (!ok) { bad++; printf("--- got\n%s\n--- want\n%s\n---\n", got.c_str(), want.c_str()); } }
static void near(const std::string& what, double got, double want, double tol) { const bool ok = std::fabs(got - want) <= tol; printf("%s %s: %.6g (%.6g)\n", ok ? "ok  " : "BAD ", what.c_str(), got, want); if (!ok) bad++; }
struct Bench : AvrHost {
    std::unique_ptr<Avr> chip; std::string text; std::map<int, double> v; std::map<int, std::vector<std::pair<uint64_t, Drive>>> log; std::function<void(int, Drive)> on;
    Bench(const std::string& c, const std::string& prog, double hz = 16e6) { chip = std::make_unique<Avr>(ChipInfo::parse(file(chipDir + "/" + c + ".txt")), *this, hz); const std::string b = file(dir + "/" + prog + ".bin"); if (b.empty()) printf("no program %s\n", prog.c_str()), bad++; chip->load(std::vector<uint8_t>(b.begin(), b.end())); log.clear(); }
    void drive(int p, Drive d) override { log[p].push_back({chip ? chip->now : 0, d}); if (on) on(p, d); }
    double volts(int p) override { return v[p]; } double vcc() override { return 5; } void sent(int, uint8_t b) override { text += static_cast<char>(b); }
    void ms(double t) { chip->run(chip->cycles + static_cast<uint64_t>(t * chip->hz / 1000)); if (chip->halted) { printf("halted: %s\n", chip->trouble.c_str()); bad++; } }
    void wave(const std::string& what, const char* pin, double f, double duty) { auto& l = log[ChipInfo::pinId(pin)]; std::vector<uint64_t> up; uint64_t high = 0; for (size_t i = 0; i < l.size(); i++) if (l[i].second == Drive::High) { up.push_back(l[i].first); if (i + 1 < l.size()) high = l[i + 1].first - l[i].first; }
        if (up.size() < 4) { printf("BAD  %s: no wave\n", what.c_str()); bad++; return; } const auto n = up.size(); const double period = static_cast<double>(up[n - 1] - up[n - 3]) / 2; near(what + " frequency", chip->hz / period, f, f * 1e-4); near(what + " high", static_cast<double>(high) / period, duty, 5e-5); }
};
int main(int, char** a) {
    chipDir = a[1]; dir = a[2]; const std::string want = file(dir + "/calc.txt");
    for (std::string c : {"atmega328p", "atmega2560", "atmega32a"}) { Bench b(c, "calc-" + c); const auto t = std::chrono::steady_clock::now(); b.ms(400); same("calculations on " + c, b.text, want); printf("     %.0f million cycles a second\n", static_cast<double>(b.chip->cycles) / std::chrono::duration<double>(std::chrono::steady_clock::now() - t).count() / 1e6); }
    { Bench b("atmega328p", "pwm"); b.ms(2); auto go = [&](char m, double t) { b.chip->receive(0, static_cast<uint8_t>(m)); b.ms(2); b.log.clear(); b.ms(t); };
      go('a', 10); b.wave("fast PWM A", "D6", 976.5625, 0.25); b.wave("fast PWM B", "D5", 976.5625, 0.5); go('b', 20); b.wave("up and down, turned round", "D6", 16e6 / 64 / 510, 1 - 64.0 / 255); b.wave("up and down B", "D5", 16e6 / 64 / 510, 191.0 / 255); go('c', 20); b.wave("CTC", "B1", 500, 0.5);
      go('d', 120); b.wave("servo A", "B1", 50, 3001.0 / 40000); b.wave("servo B", "B2", 50, 1001.0 / 40000); go('e', 2); b.wave("20 kHz", "B1", 20000, 0.25); go('f', 10); b.wave("tone", "B3", 16e6 / 64 / 142 / 2, 0.5); go('g', 1); b.wave("fast PWM to OCR2A", "D3", 20000, 0.25); go('h', 60); b.wave("10 bits", "B1", 16e6 / 64 / 2046, 512.0 / 1023); }
    { Bench b("atmega328p", "parts"); b.v[ChipInfo::pinId("C0")] = 2.5; b.v[ChipInfo::pinId("C1")] = 1.0; b.v[ChipInfo::pinId("D7")] = 2; const int c2 = ChipInfo::pinId("C2"), mosi = ChipInfo::pinId("B3"), miso = ChipInfo::pinId("B4"); bool begin = false;
      b.on = [&](int p, Drive d) { if (p == c2 && d == Drive::High) begin = true; if (p == mosi) b.chip->input(miso, d == Drive::High); }; for (int i = 0; i < 400 && !begin; i++) b.ms(0.1);
      auto pin = [&](const char* n, bool h) { b.chip->input(ChipInfo::pinId(n), h); }; pin("D2", true); for (int i = 0; i < 3; i++) { pin("D2", false); b.ms(0.05); pin("D2", true); pin("C3", i % 2 == 0); b.ms(0.05); } pin("B0", true); b.ms(0.3); pin("B0", false); b.ms(0.2); pin("B0", true);
      b.v[ChipInfo::pinId("D6")] = 3; b.chip->analog(); b.ms(0.1); b.v[ChipInfo::pinId("D6")] = 1; b.chip->analog(); b.ms(200);
      same("parts of the chip", b.text, "reset 1\n20 ms: 20\nadc 512 204 225 0\neeprom 90 12345 255\nint0 3 pcint 3 comparator 1 capture 1000\nspi a7 31\ntimer during sleep stood still\nquiet adc 512\nreset 8\nwoken by the watchdog\n"); }
    { Bench m("atmega328p", "i2c_master"), s("atmega328p", "i2c_slave"); const int sda = ChipInfo::pinId("C4"), scl = ChipInfo::pinId("C5"); auto wire = [&](int p) { const bool h = m.chip->driveOf(p) != Drive::Low && s.chip->driveOf(p) != Drive::Low; m.chip->input(p, h); s.chip->input(p, h); };
      for (int p : {sda, scl}) wire(p); m.on = s.on = [&](int p, Drive) { if (p == sda || p == scl) wire(p); }; for (int i = 0; i < 60000; i++) { m.chip->run(m.chip->cycles + 5); s.chip->run(s.chip->cycles + 5); } s.chip->receive(0, 'x'); s.ms(5);
      same("I2C master", m.text, "08 18 28 28 28 10 40 50 50 58 got 20 22 24\nnobody 08 20\n"); same("I2C slave", s.text, "60 80 80 80 a0 a8 b8 b8 c0 \n"); auto& l = m.log[scl]; std::vector<uint64_t> up; for (auto& e : l) if (e.second != Drive::Low) up.push_back(e.first); if (up.size() > 10) near("I2C clock", 16e6 / static_cast<double>(up[6] - up[5]), 100000, 6000); }
    printf(bad ? "%d checks failed\n" : "all good\n", bad); return bad != 0;
}
