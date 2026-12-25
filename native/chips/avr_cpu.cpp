// The instructions of the AVR, from the instruction set manual.
#include "avr.h"
#include <cstdio>
#include <sstream>

namespace bench {
namespace {
enum Op : uint8_t { BAD, NOP, MOVW, MULS, MULSU, FMUL, FMULS, FMULSU, CPC, SBC, ADD, CPSE, CP, SUB, ADC, AND, EOR, OR, MOV, CPI, SBCI, SUBI, ORI, ANDI, LDDZ, LDDY, STDZ, STDY, LDS, LDZP, LDMZ, LPMR, LPMP, ELPMR, ELPMP, LDYP, LDMY, LDX, LDXP, LDMX, POP,
    STS, STZP, STMZ, STYP, STMY, STX, STXP, STMX, PUSH, COM, NEG, SWAP, INC, ASR, LSR, ROR, DEC, BSET, BCLR, IJMP, EIJMP, ICALL, EICALL, RET, RETI, SLEEP, BREAK, WDR, LPM0, ELPM0, SPM, JMP, CALL, ADIW, SBIW, CBI, SBIC, SBI, SBIS, MUL, IN, OUT, RJMP, RCALL, LDI, BRBS, BRBC, BLD, BST, SBRC, SBRS };
struct Pattern { uint16_t mask, value; Op op; };
constexpr Pattern kPatterns[] = {
    {0xFFFF, 0x0000, NOP}, {0xFF00, 0x0100, MOVW}, {0xFF00, 0x0200, MULS}, {0xFF88, 0x0300, MULSU}, {0xFF88, 0x0308, FMUL}, {0xFF88, 0x0380, FMULS}, {0xFF88, 0x0388, FMULSU},
    {0xFC00, 0x0400, CPC}, {0xFC00, 0x0800, SBC}, {0xFC00, 0x0C00, ADD}, {0xFC00, 0x1000, CPSE}, {0xFC00, 0x1400, CP}, {0xFC00, 0x1800, SUB}, {0xFC00, 0x1C00, ADC}, {0xFC00, 0x2000, AND}, {0xFC00, 0x2400, EOR}, {0xFC00, 0x2800, OR}, {0xFC00, 0x2C00, MOV},
    {0xF000, 0x3000, CPI}, {0xF000, 0x4000, SBCI}, {0xF000, 0x5000, SUBI}, {0xF000, 0x6000, ORI}, {0xF000, 0x7000, ANDI}, {0xD208, 0x8000, LDDZ}, {0xD208, 0x8008, LDDY}, {0xD208, 0x8200, STDZ}, {0xD208, 0x8208, STDY},
    {0xFE0F, 0x9000, LDS}, {0xFE0F, 0x9001, LDZP}, {0xFE0F, 0x9002, LDMZ}, {0xFE0F, 0x9004, LPMR}, {0xFE0F, 0x9005, LPMP}, {0xFE0F, 0x9006, ELPMR}, {0xFE0F, 0x9007, ELPMP}, {0xFE0F, 0x9009, LDYP}, {0xFE0F, 0x900A, LDMY}, {0xFE0F, 0x900C, LDX}, {0xFE0F, 0x900D, LDXP}, {0xFE0F, 0x900E, LDMX}, {0xFE0F, 0x900F, POP},
    {0xFE0F, 0x9200, STS}, {0xFE0F, 0x9201, STZP}, {0xFE0F, 0x9202, STMZ}, {0xFE0F, 0x9209, STYP}, {0xFE0F, 0x920A, STMY}, {0xFE0F, 0x920C, STX}, {0xFE0F, 0x920D, STXP}, {0xFE0F, 0x920E, STMX}, {0xFE0F, 0x920F, PUSH},
    {0xFE0F, 0x9400, COM}, {0xFE0F, 0x9401, NEG}, {0xFE0F, 0x9402, SWAP}, {0xFE0F, 0x9403, INC}, {0xFE0F, 0x9405, ASR}, {0xFE0F, 0x9406, LSR}, {0xFE0F, 0x9407, ROR}, {0xFE0F, 0x940A, DEC}, {0xFF8F, 0x9408, BSET}, {0xFF8F, 0x9488, BCLR},
    {0xFFFF, 0x9409, IJMP}, {0xFFFF, 0x9419, EIJMP}, {0xFFFF, 0x9509, ICALL}, {0xFFFF, 0x9519, EICALL}, {0xFFFF, 0x9508, RET}, {0xFFFF, 0x9518, RETI}, {0xFFFF, 0x9588, SLEEP}, {0xFFFF, 0x9598, BREAK}, {0xFFFF, 0x95A8, WDR}, {0xFFFF, 0x95C8, LPM0}, {0xFFFF, 0x95D8, ELPM0}, {0xFFEF, 0x95E8, SPM},
    {0xFE0E, 0x940C, JMP}, {0xFE0E, 0x940E, CALL}, {0xFF00, 0x9600, ADIW}, {0xFF00, 0x9700, SBIW}, {0xFF00, 0x9800, CBI}, {0xFF00, 0x9900, SBIC}, {0xFF00, 0x9A00, SBI}, {0xFF00, 0x9B00, SBIS}, {0xFC00, 0x9C00, MUL},
    {0xF800, 0xB000, IN}, {0xF800, 0xB800, OUT}, {0xF000, 0xC000, RJMP}, {0xF000, 0xD000, RCALL}, {0xF000, 0xE000, LDI}, {0xFC00, 0xF000, BRBS}, {0xFC00, 0xF400, BRBC}, {0xFE08, 0xF800, BLD}, {0xFE08, 0xFA00, BST}, {0xFE08, 0xFC00, SBRC}, {0xFE08, 0xFE00, SBRS}};
const std::vector<uint8_t>& table() { static const std::vector<uint8_t> t = [] { std::vector<uint8_t> v(65536, BAD); for (uint32_t w = 0; w < 65536; w++) for (auto& p : kPatterns) if ((w & p.mask) == p.value) { v[w] = p.op; break; } return v; }(); return t; }
enum { C = 1, Z = 2, N = 4, V = 8, S = 16, H = 32, T = 64, I = 128 };
}  // namespace

ChipInfo ChipInfo::parse(const std::string& text) {
    ChipInfo c; std::istringstream all(text); std::string line, k, n;
    while (std::getline(all, line)) { std::istringstream l(line); l >> k;
        if (k == "chip") l >> c.name; else if (k == "flash") l >> c.flash; else if (k == "ram") l >> c.ramStart >> c.ramSize; else if (k == "eeprom") l >> c.eeprom; else if (k == "page") l >> c.page; else if (k == "vector") l >> c.vectorSize; else if (k == "vectors") l >> c.vectors; else if (k == "mul") l >> c.mul; else if (k == "pc") l >> c.pcBytes;
        else if (k == "reg") { int a = 0; l >> n >> a; c.reg[n] = a; } else if (k == "vec") { int a = 0; l >> n >> a; c.vec[n] = a; } else if (k == "bit") { int a = 0; l >> n >> a; c.bit[n] = a; } else if (k == "pin") { std::string p; l >> n >> p; if (p.size() == 2) c.pin[n] = pinId(p); } }
    return c;
}

void Avr::load(const std::vector<uint8_t>& image) {
    for (size_t i = 0; i < flash.size(); i++) flash[i] = static_cast<uint16_t>((2 * i < image.size() ? image[2 * i] : 0xFF) | (2 * i + 1 < image.size() ? image[2 * i + 1] : 0xFF) << 8);
}

void Avr::run(uint64_t until) {
    stop = false;
    // An instruction may run past until. What happens inside the chip meanwhile (a clock edge of SPI, say) still comes at its own time, one after the other, and may stop the run each time.
    while (!stop && !halted) {
        if (nextEvent <= cycles && nextEvent <= until) { service(); continue; } if (cycles >= until) return;
        if (irqCheck) { if (irqWait) irqWait = false; else if (interrupt()) continue; }
        if (sleeping) { const uint64_t c = nextEvent < until ? nextEvent : until; if (c > cycles) cycles = c; continue; }
        if (atBreak && !goOn) { stop = true; return; } if (anyBreak && breaks[pc] && !goOn) { atBreak = true; stop = true; return; }
        atBreak = goOn = false; step(); now = cycles;
    }
}

void Avr::step() {
    const uint16_t w = flash[pc]; pc = (pc + 1) & flashMask; uint8_t* const r = data.data();
    const int d5 = w >> 4 & 31, r5 = (w & 15) | (w >> 5 & 16), d4 = 16 + (w >> 4 & 15), k8 = (w & 15) | (w >> 4 & 0xF0);
    auto pair = [r](int i) { return static_cast<uint16_t>(r[i] | r[i + 1] << 8); };
    auto put = [r](int i, uint16_t v) { r[i] = static_cast<uint8_t>(v); r[i + 1] = static_cast<uint8_t>(v >> 8); };
    auto logic = [this](uint8_t v) { sreg = static_cast<uint8_t>((sreg & ~(Z | N | V | S)) | (v ? 0 : Z) | (v & 128 ? N | S : 0)); return v; };
    auto add = [this](uint8_t a, uint8_t b, int c) { const int s = a + b + c; const auto v = static_cast<uint8_t>(s); const int o = ~(a ^ b) & (a ^ v) & 128, n = v & 128;
        sreg = static_cast<uint8_t>((sreg & (T | I)) | (s > 255 ? C : 0) | (v ? 0 : Z) | (n ? N : 0) | (o ? V : 0) | (!n != !o ? S : 0) | ((a ^ b ^ v) & 16 ? H : 0)); return v; };
    auto sub = [this](uint8_t a, uint8_t b, int c, bool chain) { const int s = a - b - c; const auto v = static_cast<uint8_t>(s); const int o = (a ^ b) & (a ^ v) & 128, n = v & 128; const int z = v ? 0 : chain ? sreg & Z : Z;
        sreg = static_cast<uint8_t>((sreg & (T | I)) | (s < 0 ? C : 0) | z | (n ? N : 0) | (o ? V : 0) | (!n != !o ? S : 0) | ((a ^ b ^ v) & 16 ? H : 0)); return v; };
    auto shift = [this](uint8_t a, uint8_t v) { const int c = a & 1, n = v & 128; sreg = static_cast<uint8_t>((sreg & (T | I | H)) | (c ? C : 0) | (v ? 0 : Z) | (n ? N : 0) | (!n != !c ? V : 0) | (c ? S : 0)); return v; };   // V is N xor C, so S is C
    auto product = [&](int v, bool fraction) { const int c = v >> 15 & 1; if (fraction) v <<= 1; put(0, static_cast<uint16_t>(v)); sreg = static_cast<uint8_t>((sreg & ~(C | Z)) | (c ? C : 0) | (v & 0xFFFF ? 0 : Z)); cycles += 2; };
    auto skip = [&](bool yes) { cycles++; if (!yes) return; const uint8_t o = table()[flash[pc]]; const int n = o == LDS || o == STS || o == JMP || o == CALL ? 2 : 1; pc = (pc + n) & flashMask; cycles += n; };
    auto far = [&](int hi) { return static_cast<uint32_t>(rampz >= 0 && hi ? r[rampz] : 0) << 16 | pair(30); };
    auto code = [&](uint32_t a) { const uint16_t x = flash[(a >> 1) & flashMask]; return static_cast<uint8_t>(a & 1 ? x >> 8 : x); };
    auto illegal = [&] { halted = true; char b[96]; snprintf(b, sizeof b, "The program ran into something that is not an instruction, at address 0x%X", ((pc - 1) & flashMask) * 2); trouble = b; };
    const int q = (w & 7) | (w >> 7 & 0x18) | (w >> 8 & 0x20);
    switch (table()[w]) {
        case NOP: cycles++; break;
        case MOVW: put((w >> 4 & 15) * 2, pair((w & 15) * 2)); cycles++; break;
        case MULS: product(static_cast<int8_t>(r[d4]) * static_cast<int8_t>(r[16 + (w & 15)]), false); break;
        case MULSU: product(static_cast<int8_t>(r[16 + (w >> 4 & 7)]) * r[16 + (w & 7)], false); break;
        case FMUL: product(r[16 + (w >> 4 & 7)] * r[16 + (w & 7)], true); break;
        case FMULS: product(static_cast<int8_t>(r[16 + (w >> 4 & 7)]) * static_cast<int8_t>(r[16 + (w & 7)]), true); break;
        case FMULSU: product(static_cast<int8_t>(r[16 + (w >> 4 & 7)]) * r[16 + (w & 7)], true); break;
        case MUL: if (!chip.mul) { illegal(); break; } product(r[d5] * r[r5], false); break;
        case CPC: sub(r[d5], r[r5], sreg & C, true); cycles++; break;
        case SBC: r[d5] = sub(r[d5], r[r5], sreg & C, true); cycles++; break;
        case ADD: r[d5] = add(r[d5], r[r5], 0); cycles++; break;
        case ADC: r[d5] = add(r[d5], r[r5], sreg & C); cycles++; break;
        case CP: sub(r[d5], r[r5], 0, false); cycles++; break;
        case SUB: r[d5] = sub(r[d5], r[r5], 0, false); cycles++; break;
        case CPSE: skip(r[d5] == r[r5]); break;
        case AND: r[d5] = logic(r[d5] & r[r5]); cycles++; break;
        case EOR: r[d5] = logic(r[d5] ^ r[r5]); cycles++; break;
        case OR: r[d5] = logic(r[d5] | r[r5]); cycles++; break;
        case MOV: r[d5] = r[r5]; cycles++; break;
        case CPI: sub(r[d4], static_cast<uint8_t>(k8), 0, false); cycles++; break;
        case SBCI: r[d4] = sub(r[d4], static_cast<uint8_t>(k8), sreg & C, true); cycles++; break;
        case SUBI: r[d4] = sub(r[d4], static_cast<uint8_t>(k8), 0, false); cycles++; break;
        case ORI: r[d4] = logic(static_cast<uint8_t>(r[d4] | k8)); cycles++; break;
        case ANDI: r[d4] = logic(static_cast<uint8_t>(r[d4] & k8)); cycles++; break;
        case LDI: r[d4] = static_cast<uint8_t>(k8); cycles++; break;
        case LDDZ: cycles += 2; r[d5] = rd(static_cast<uint16_t>(pair(30) + q)); break;
        case LDDY: cycles += 2; r[d5] = rd(static_cast<uint16_t>(pair(28) + q)); break;
        case STDZ: cycles += 2; wr(static_cast<uint16_t>(pair(30) + q), r[d5]); break;
        case STDY: cycles += 2; wr(static_cast<uint16_t>(pair(28) + q), r[d5]); break;
        case LDS: cycles += 2; r[d5] = rd(flash[pc]); pc = (pc + 1) & flashMask; break;
        case STS: { cycles += 2; const uint16_t a = flash[pc]; pc = (pc + 1) & flashMask; wr(a, r[d5]); break; }
#define LOADS(name, reg) \
        case name##P: { cycles += 2; const uint16_t a = pair(reg); const uint8_t v = rd(a); put(reg, static_cast<uint16_t>(a + 1)); r[d5] = v; break; }
        LOADS(LDZ, 30) LOADS(LDY, 28) LOADS(LDX, 26)
        case LDMZ: { cycles += 2; const auto a = static_cast<uint16_t>(pair(30) - 1); put(30, a); r[d5] = rd(a); break; }
        case LDMY: { cycles += 2; const auto a = static_cast<uint16_t>(pair(28) - 1); put(28, a); r[d5] = rd(a); break; }
        case LDMX: { cycles += 2; const auto a = static_cast<uint16_t>(pair(26) - 1); put(26, a); r[d5] = rd(a); break; }
        case LDX: cycles += 2; r[d5] = rd(pair(26)); break;
        case STX: cycles += 2; wr(pair(26), r[d5]); break;
#define STORES(name, reg) \
        case name##P: { cycles += 2; const uint16_t a = pair(reg); const uint8_t v = r[d5]; put(reg, static_cast<uint16_t>(a + 1)); wr(a, v); break; }
        STORES(STZ, 30) STORES(STY, 28) STORES(STX, 26)
        case STMZ: { cycles += 2; const uint8_t v = r[d5]; const auto a = static_cast<uint16_t>(pair(30) - 1); put(30, a); wr(a, v); break; }
        case STMY: { cycles += 2; const uint8_t v = r[d5]; const auto a = static_cast<uint16_t>(pair(28) - 1); put(28, a); wr(a, v); break; }
        case STMX: { cycles += 2; const uint8_t v = r[d5]; const auto a = static_cast<uint16_t>(pair(26) - 1); put(26, a); wr(a, v); break; }
        case LPM0: cycles += 3; r[0] = code(pair(30)); break;
        case LPMR: cycles += 3; r[d5] = code(pair(30)); break;
        case LPMP: { cycles += 3; const uint16_t z = pair(30); put(30, static_cast<uint16_t>(z + 1)); r[d5] = code(z); break; }
        case ELPM0: cycles += 3; r[0] = code(far(1)); break;
        case ELPMR: cycles += 3; r[d5] = code(far(1)); break;
        case ELPMP: { cycles += 3; const uint32_t z = far(1); put(30, static_cast<uint16_t>(z + 1)); if (rampz >= 0) r[rampz] = static_cast<uint8_t>((z + 1) >> 16); r[d5] = code(z); break; }
        case SPM: { cycles += 1; const int op = spm >= 0 ? data[spm] & 0x1F : 0; const uint32_t a = far(1) >> 1 & flashMask; const uint32_t words = chip.page / 2;
            if (op == 1) pageBuffer[a % words] = pair(0); else if (op == 3) { for (uint32_t i = 0; i < words; i++) flash[a / words * words + i] = 0xFFFF; } else if (op == 5) for (uint32_t i = 0; i < words; i++) { flash[a / words * words + i] &= pageBuffer[i]; pageBuffer[i] = 0xFFFF; }
            if (spm >= 0) data[spm] &= 0xE0; if (w & 16) put(30, static_cast<uint16_t>(pair(30) + 2)); break; }
        case PUSH: cycles += 2; push(r[d5]); break;
        case POP: cycles += 2; r[d5] = pop(); break;
        case COM: { const auto v = static_cast<uint8_t>(~r[d5]); r[d5] = logic(v); sreg |= C; cycles++; break; }
        case NEG: r[d5] = sub(0, r[d5], 0, false); cycles++; break;
        case SWAP: r[d5] = static_cast<uint8_t>(r[d5] << 4 | r[d5] >> 4); cycles++; break;
        case INC: { const auto v = static_cast<uint8_t>(r[d5] + 1); logic(v); if (v == 128) sreg = static_cast<uint8_t>((sreg | V) & ~S); r[d5] = v; cycles++; break; }
        case DEC: { const auto v = static_cast<uint8_t>(r[d5] - 1); logic(v); if (v == 127) sreg |= V | S; r[d5] = v; cycles++; break; }
        case ASR: r[d5] = shift(r[d5], static_cast<uint8_t>(r[d5] >> 1 | (r[d5] & 128))); cycles++; break;
        case LSR: r[d5] = shift(r[d5], r[d5] >> 1); cycles++; break;
        case ROR: r[d5] = shift(r[d5], static_cast<uint8_t>(r[d5] >> 1 | (sreg & C) << 7)); cycles++; break;
        case BSET: { const int b = w >> 4 & 7; if (b == 7 && !(sreg & I)) { irqCheck = true; irqWait = true; } sreg |= static_cast<uint8_t>(1 << b); cycles++; break; }
        case BCLR: sreg &= static_cast<uint8_t>(~(1 << (w >> 4 & 7))); cycles++; break;
        case EIJMP: if (eind < 0) { illegal(); break; } [[fallthrough]];
        case IJMP: pc = (pair(30) | (w & 16 ? static_cast<uint32_t>(r[eind]) << 16 : 0)) & flashMask; cycles += 2; break;
        case EICALL: if (eind < 0) { illegal(); break; } [[fallthrough]];
        case ICALL: pushPc(); pc = (pair(30) | (w & 16 ? static_cast<uint32_t>(r[eind]) << 16 : 0)) & flashMask; cycles += 1 + chip.pcBytes; break;
        case RET: popPc(); pc &= flashMask; cycles += 2 + chip.pcBytes; break;
        case RETI: popPc(); pc &= flashMask; cycles += 2 + chip.pcBytes; sreg |= I; irqCheck = true; irqWait = true; break;
        case SLEEP: cycles++; if (data[smReg] >> seBit & 1) rest(); break;
        case BREAK: cycles++; halted = true; break;
        case WDR: cycles++; wdRestart(); break;
        case JMP: case CALL: { if (chip.vectorSize == 2) { illegal(); break; } const uint32_t a = (static_cast<uint32_t>((w >> 3 & 0x3E) | (w & 1)) << 16 | flash[pc]) & flashMask; pc = (pc + 1) & flashMask; if (w & 2) { pushPc(); cycles += 2 + chip.pcBytes; } else cycles += 3; pc = a; break; }
        case ADIW: case SBIW: { const int i = 24 + 2 * (w >> 4 & 3), k = (w & 15) | (w >> 2 & 0x30); const uint16_t a = pair(i); const auto v = static_cast<uint16_t>(w & 256 ? a - k : a + k); put(i, v); const bool n = v >> 15, o = w & 256 ? a >> 15 && !n : !(a >> 15) && n, c = w & 256 ? k > a : v < a;
            sreg = static_cast<uint8_t>((sreg & (T | I | H)) | (c ? C : 0) | (v ? 0 : Z) | (n ? N : 0) | (o ? V : 0) | (n != o ? S : 0)); cycles += 2; break; }
        case CBI: { const auto a = static_cast<uint16_t>(32 + (w >> 3 & 31)); cycles += 2; if (hookWrite[a] != W_PIN && hookWrite[a] != W_FLAGS && hookWrite[a] != W_TIFR && hookWrite[a] != W_EXTFLAG) wr(a, static_cast<uint8_t>(rd(a) & ~(1 << (w & 7)))); break; }
        case SBI: { const auto a = static_cast<uint16_t>(32 + (w >> 3 & 31)); cycles += 2; const int k = hookWrite[a]; const bool one = k == W_PIN || k == W_TIFR || k == W_EXTFLAG; const int flag = k == W_ADCSRA || k == W_ACSR ? 0x10 : 0; wr(a, static_cast<uint8_t>((one ? 0 : rd(a) & ~flag) | 1 << (w & 7))); break; }
        case SBIC: skip(!(rd(static_cast<uint16_t>(32 + (w >> 3 & 31))) >> (w & 7) & 1)); break;
        case SBIS: skip(rd(static_cast<uint16_t>(32 + (w >> 3 & 31))) >> (w & 7) & 1); break;
        case IN: cycles++; r[d5] = rd(static_cast<uint16_t>(32 + ((w & 15) | (w >> 5 & 0x30)))); break;
        case OUT: cycles++; wr(static_cast<uint16_t>(32 + ((w & 15) | (w >> 5 & 0x30))), r[d5]); break;
        case RCALL: pushPc(); cycles += chip.pcBytes - 1; [[fallthrough]];
        case RJMP: { const int k = static_cast<int16_t>(w << 4) >> 4; if (k == -1 && !(w & 0x1000) && !(sreg & I)) { bool wake = false; for (auto e : when) wake |= e != NEVER; if (!wake && !anyBreak) sleeping = true; }   // "stop here for ever": nothing can happen any more, so the processor may rest
            pc = (pc + k) & flashMask; cycles += 2; break; }
        case BRBS: case BRBC: { const bool set = sreg >> (w & 7) & 1; if (set == !(w & 0x400)) { pc = (pc + (static_cast<int8_t>(w >> 2 & 0xFE) >> 1)) & flashMask; cycles += 2; } else cycles++; break; }
        case BLD: r[d5] = static_cast<uint8_t>((r[d5] & ~(1 << (w & 7))) | (sreg >> 6 & 1) << (w & 7)); cycles++; break;
        case BST: sreg = static_cast<uint8_t>((sreg & ~T) | (r[d5] >> (w & 7) & 1) << 6); cycles++; break;
        case SBRC: skip(!(r[d5] >> (w & 7) & 1)); break;
        case SBRS: skip(r[d5] >> (w & 7) & 1); break;
        default: illegal();
    }
}

void Avr::source(std::initializer_list<const char*> vecs, int fr, int fb, int er, int eb, bool keep, int kind) {
    for (auto v : vecs) if (auto f = chip.vec.find(v); f != chip.vec.end() && fr >= 0 && er >= 0 && eb >= 0) { size_t i = 0; while (i < sources.size() && sources[i].vec < f->second) i++; sources.insert(sources.begin() + static_cast<long>(i), {f->second, fr, fb, er, eb, keep, kind}); return; }
}
bool Avr::interrupt() {
    irqCheck = false;
    for (auto& x : exts) if (x.shift >= 0 && !(data[x.ctl] >> x.shift & 3) && data[extMask] >> x.enBit & 1 && !eff[x.pin]) data[extFlag] |= static_cast<uint8_t>(1 << x.flagBit);   // an interrupt by level lasts as long as the level
    for (auto& s : sources) {
        if (!(data[s.enReg] >> s.enBit & 1)) continue;
        if (!(s.kind == 1 ? !(data[eecr] & 2) : s.kind == 2 ? spm >= 0 && !(data[spm] & 1) : data[s.flagReg] >> s.flagBit & 1)) continue;
        wake();
        if (!(sreg & I)) return false;
        if (!s.keep) data[s.flagReg] &= static_cast<uint8_t>(~(1 << s.flagBit));
        if (wdt >= 0 && s.enReg == wdt && data[wdt] & 8) data[wdt] &= 0xBF;   // interrupt and reset: the interrupt is given once
        pushPc(); sreg &= 0x7F; pc = static_cast<uint32_t>(s.vec * chip.vectorSize / 2); cycles += 2 + chip.pcBytes; irqCheck = true; now = cycles; return true;
    }
    return false;
}
void Avr::raise(int reg, int bit) {
    if (reg < 0 || bit < 0) return; const uint8_t was = data[reg]; data[reg] |= static_cast<uint8_t>(1 << bit); irqCheck = true;
    if (!(was >> bit & 1) && (data[adcsra] & 0xE0) == 0xA0 && adcPhase == 0) { const int m = adcsrb >= 0 ? data[adcsrb] & 7 : R("SFIOR") >= 0 ? data[R("SFIOR")] >> 5 : 0; if (m && trigger[m] == reg * 8 + bit) { data[adcsra] |= 0x40; adcStart(); } }
}
}  // namespace bench
