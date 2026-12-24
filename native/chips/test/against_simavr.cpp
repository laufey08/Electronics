// Runs the same machine code on our processor and on simavr and compares everything after every instruction.
// simavr is GPL: it is used here as a referee only and is never part of the app. Build and run with native/chips/test/run.sh.
#include "../avr.h"
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <map>
#include <random>
#include <sstream>
extern "C" {
#include <simavr/sim_avr.h>
}
using namespace bench;
struct Quiet : AvrHost { std::string text; void drive(int, Drive) override {} double volts(int) override { return 0; } double vcc() override { return 5; } void sent(int, uint8_t b) override { text += static_cast<char>(b); } };
static void hush(struct avr_t*, const int, const char*, va_list) {}
static std::string file(const std::string& p) { std::ifstream f(p); std::stringstream s; s << f.rdbuf(); return s.str(); }

int main(int argc, char** argv) {
    const std::string chips = argv[1]; const long rounds = argc > 2 ? atol(argv[2]) : 2000; avr_global_logger_set(hush); int bad = 0; long steps = 0; std::map<std::string, int> kinds; std::mt19937 r(7);
    for (const char* name : {"atmega328p", "attiny85", "atmega2560", "atmega32a"}) {
        const ChipInfo info = ChipInfo::parse(file(chips + "/" + name + ".txt")); Quiet host; Avr a(info, host, 16e6);
        for (long round = 0; round < rounds; round++) {
            avr_t* s = avr_make_mcu_by_name(std::string(name) == "atmega32a" ? "atmega32" : name); avr_init(s); s->frequency = 16000000;
            // A program of random words. Peripherals are kept out of it: this is about the processor.
            std::vector<uint8_t> code(info.flash, 0); std::vector<uint16_t> w; const uint32_t n = 200;
            while (w.size() < n) { uint16_t x = static_cast<uint16_t>(r()); if ((x & 0xF000) == 0xB000) x = static_cast<uint16_t>((x & 0xF9F0) | (x & 1 ? 0x060D : 0x060F)); if ((x & 0xFC00) == 0x9800) x = static_cast<uint16_t>((x & 0xFF07) | 30 << 3);
                { const int d = x >> 4 & 31, m = x & 15; if ((x & 0xFC00) == 0x9000 && (((m == 1 || m == 2 || m == 5 || m == 7) && d >= 30) || ((m == 9 || m == 10) && d >> 1 == 14) || ((m == 13 || m == 14) && d >> 1 == 13))) continue; }   // results the manual leaves undefined
                if ((x & 0xFE0C) == 0x960C) continue;   // simavr takes these for instructions of two words when it skips them; the manual does not
                if (x == 0x9588 || x == 0x9598 || (x & 0xFFEF) == 0x95E8 || x == 0x95A8 || x == 0x9478 || (!info.reg.count("RAMPZ") && ((x & 0xFE0E) == 0x9006 || x == 0x95D8 || x == 0x9419 || x == 0x9519))) continue; w.push_back(x);
                if ((x & 0xFC0F) == 0x9000) w.push_back(static_cast<uint16_t>(info.ramStart + r() % info.ramSize)); else if ((x & 0xFE0C) == 0x940C) { w.back() &= 0xFE0E; w.push_back(static_cast<uint16_t>(r() % n)); } }
            for (size_t i = 0; i < w.size(); i++) { code[2 * i] = static_cast<uint8_t>(w[i]); code[2 * i + 1] = static_cast<uint8_t>(w[i] >> 8); }
            avr_loadcode(s, code.data(), code.size(), 0); a.load(code); a.reset(1); s->codeend = info.flash - 1; std::fill(a.data.begin(), a.data.end(), static_cast<uint8_t>(0)); a.data[0x20] = 0;
            for (uint32_t i = info.ramStart; i < info.ramStart + info.ramSize; i++) s->data[i] = a.data[i] = static_cast<uint8_t>(r()); for (int i = 0; i < 32; i++) s->data[i] = a.data[i] = static_cast<uint8_t>(r());
            const uint16_t sp = static_cast<uint16_t>(info.ramStart + info.ramSize / 2); a.sp = sp; s->data[0x5D] = sp & 255; s->data[0x5E] = sp >> 8; const uint64_t c0 = s->cycle, k0 = a.cycles;
            for (int step = 0; step < 300; step++) {
                const uint16_t op = a.flash[a.pc]; const uint32_t at = a.pc; const uint8_t before = a.sreg;
                // Addresses outside the memory, and inside the peripherals, are not compared.
                auto pair = [&](int i) { return static_cast<uint16_t>(a.data[i] | a.data[i + 1] << 8); }; const int q = (op & 7) | (op >> 7 & 0x18) | (op >> 8 & 0x20); int mem = -1;
                if ((op & 0xD000) == 0x8000) mem = pair(op & 8 ? 28 : 30) + q; else if ((op & 0xFC00) == 0x9000) { const int m = op & 15; if (m == 1 || m == 2) mem = pair(30); else if (m == 9 || m == 10) mem = pair(28); else if (m > 11 && m < 15) mem = pair(26); if (m == 2 || m == 10 || m == 14) mem--; }
                if (mem >= 0) { if (mem < static_cast<int>(info.ramStart) + 2 || mem >= static_cast<int>(info.ramStart + info.ramSize) - 2) { const int i = (op & 0xD000) == 0x8000 ? (op & 8 ? 28 : 30) : (op & 15) < 3 ? 30 : (op & 15) < 11 ? 28 : 26; const uint16_t v = static_cast<uint16_t>(info.ramStart + 70 + r() % (info.ramSize - 150)); a.data[i] = s->data[i] = v & 255; a.data[i + 1] = s->data[i + 1] = static_cast<uint8_t>(v >> 8); } }
                if ((op & 0xFC0F) == 0x9000) { const uint16_t m = a.flash[(a.pc + 1) & (info.flash / 2 - 1)]; if (m < info.ramStart || m >= info.ramStart + info.ramSize) break; }   // jumped into the middle of an instruction
                if ((op & 0xFE0C) == 0x9004 || op == 0x95C8 || op == 0x95D8) a.data[31] = s->data[31] = static_cast<uint8_t>(a.data[31] & ((info.flash - 1) >> 8 & 255));   // simavr does not check the end of the flash
                if (op == 0x9409 || op == 0x9509 || op == 0x9419 || op == 0x9519) { a.data[30] = s->data[30] = static_cast<uint8_t>(r() % 200); a.data[31] = s->data[31] = 0; if (info.reg.count("EIND")) a.data[info.reg.at("EIND")] = s->data[info.reg.at("EIND")] = 0; }
                if (op == 0x9508 || op == 0x9518) { for (int i = 1; i <= info.pcBytes; i++) a.data[a.sp + i] = s->data[a.sp + i] = i == info.pcBytes ? static_cast<uint8_t>(r() % 200) : 0; }
                if (info.reg.count("RAMPZ")) a.data[info.reg.at("RAMPZ")] = s->data[info.reg.at("RAMPZ")] = static_cast<uint8_t>(a.data[info.reg.at("RAMPZ")] & 3);
                a.sreg &= 0x7F; s->sreg[7] = 0; s->interrupt_state = 0; a.run(a.cycles + 1); if (a.halted) break; const int st = avr_run(s); if (st == cpu_Crashed || st == cpu_Done) break; steps++;
                uint8_t f = 0; for (int i = 0; i < 8; i++) f |= static_cast<uint8_t>(s->sreg[i] << i); std::string why; char b[128];
                if (s->pc >= info.flash) break;   // round the end of the flash: simavr does not wrap
                if (a.pc * 2 != s->pc) { snprintf(b, sizeof b, " pc %X %X", a.pc * 2, s->pc); why += b; } if (f != a.sreg) { snprintf(b, sizeof b, " flags %02X %02X from %02X", a.sreg, f, before); why += b; }
                if (a.cycles - k0 != s->cycle - c0) { snprintf(b, sizeof b, " cycles %lld %lld", static_cast<long long>(a.cycles - k0), static_cast<long long>(s->cycle - c0)); why += b; } if (a.sp != (s->data[0x5D] | s->data[0x5E] << 8)) why += " sp";
                for (int i = 0; i < 32; i++) if (a.data[i] != s->data[i]) { snprintf(b, sizeof b, " r%d %02X %02X", i, a.data[i], s->data[i]); why += b; } if (step % 50 == 0 && memcmp(&a.data[info.ramStart], s->data + info.ramStart, info.ramSize)) why += " memory";
                if (!why.empty()) { snprintf(b, sizeof b, "%s %04X at %X:", name, op, at * 2); if (kinds[why.substr(0, 6) + std::to_string(op >> 9)]++ == 0 && bad++ < 40) printf("%s%s\n", b, why.c_str()); break; }
                if (a.sp < info.ramStart + 40 || a.sp > info.ramStart + info.ramSize - 40) break;
            }
            avr_terminate(s); free(s);
        }
    }
    printf("%ld instructions compared, %d kinds of difference\n", steps, bad); return bad != 0;
}
