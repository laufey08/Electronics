#include "world.h"
#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <sstream>

namespace bench {
namespace {
constexpr double kOpen = 1e8;    // a pin that does not drive
double tiny(double t) { return std::max(1e-12, t * 4e-15); }
}  // namespace

void World::clear(bool keep) {
    for (auto& c : chips) eeproms[c->ref] = c->avr->eeprom;
    old.clear(); if (keep) old = std::move(chips); chips.clear(); keeping = keep; running = false; due = NONE;
}
void World::add(const std::string& ref, const std::string& info, double hz, const std::string& spec, const std::vector<uint8_t>& flash) {
    std::unique_ptr<Chip> c; const ChipInfo ci = ChipInfo::parse(info);
    if (keeping) for (auto& o : old) if (o && o->ref == ref && o->hz == hz && o->avr->chip.name == ci.name && o->image == flash) { c = std::move(o); c->pins.clear(); c->index.fill(-1); for (auto* x : {&c->vcc_, &c->gnd_, &c->avcc_, &c->aref_, &c->reset_}) *x = {}; break; }
    if (!c) { c = std::make_unique<Chip>(*this); c->ref = ref; c->hz = hz; c->image = flash; c->avr = std::make_unique<Avr>(ci, *c, hz); c->avr->load(flash); if (auto f = eeproms.find(ref); f != eeproms.end() && f->second.size() == c->avr->eeprom.size()) c->avr->eeprom = f->second; }
    std::istringstream words(spec); std::string w;
    while (words >> w) {
        const auto e = w.find('='); if (e == std::string::npos) continue; const std::string k = w.substr(0, e), n = w.substr(e + 1);
        if (k == "on") c->least = atof(n.c_str()); else if (k == "vcc") c->vcc_.node = n; else if (k == "gnd") c->gnd_.node = n; else if (k == "avcc") c->avcc_.node = n; else if (k == "aref") c->aref_.node = n; else if (k == "reset") c->reset_.node = n;
        else if (k.size() == 2) { c->index[ChipInfo::pinId(k)] = static_cast<int>(c->pins.size()); c->pins.push_back({ChipInfo::pinId(k), k, n[0] == '~' ? n.substr(1) : n, n[0] == '~'}); }
    }
    chips.push_back(std::move(c));
}
void World::order(const std::string& ref, const std::string& what, const std::vector<uint8_t>& bytes) {
    for (auto& c : chips) if (c->ref == ref) {
        Avr& a = *c->avr; auto go = [&] { if (a.atBreak) { a.goOn = true; a.restartClock(std::max(ran, t1)); } };
        if (what == "type") { for (uint8_t b : bytes) a.receive(0, b); c->typed += static_cast<int>(bytes.size()); }
        else if (what == "reset" || what == "flash") { if (what == "flash") { c->image = bytes; a.load(bytes); c->said.clear(); } c->remarks.clear(); if (c->on) { a.reset(2); a.restartClock(std::max(ran, t1)); } }
        else if (what == "go") go();
        else if (what == "breaks" || what == "step") { std::fill(a.breaks.begin(), a.breaks.end(), 0); a.anyBreak = !bytes.empty(); for (size_t i = 0; i + 2 < bytes.size(); i += 3) { const size_t p = bytes[i] | bytes[i + 1] << 8 | bytes[i + 2] << 16; if (p < a.breaks.size()) a.breaks[p] = 1; } if (what == "step") go(); }
    }
}

// ---- One chip ----
void World::Chip::remark(const std::string& s) { for (auto& r : remarks) if (r == s) return; remarks.push_back(s); }
std::string World::Chip::notes() const { std::string s; if (image.empty()) return "No program yet: upload one"; for (const std::vector<std::string>* l : {&remarks, const_cast<const std::vector<std::string>*>(&avr->remarks)}) for (auto& r : *l) s += (s.empty() ? "" : "\n") + r; if (avr->halted && !avr->trouble.empty()) s += (s.empty() ? "" : "\n") + avr->trouble; return s; }
double World::Chip::volts(int pin) { if (pin == kAref) return aref_.at < 0 ? 0 : at(aref_) - at(gnd_); const int i = pin < 0 || pin >= kPins ? -1 : index[pin]; if (i < 0) return 0; const Pin& p = pins[i]; return p.v0 + (p.v1 - p.v0) * w.part(avr->time(avr->now)) - at(gnd_); }
double World::Chip::vcc() { return at(avcc_.at >= 0 ? avcc_ : vcc_) - at(gnd_); }
void World::Chip::sent(int usart, uint8_t b) { if (usart != 0) return; saidAll++; if (fresh.size() > 65536) fresh.clear(); fresh += static_cast<char>(b); if (said.size() < 1 << 20) said += static_cast<char>(b); }
void World::Chip::drive(int pin, Drive d) {
    const int i = pin < 0 || pin >= kPins ? -1 : index[pin]; if (i < 0 || !on || inReset) return; Pin& p = pins[i]; if (p.want == d) return; p.want = d; if (p.quiet || p.want == p.set) return;
    w.due = std::min(w.due, std::max(w.t1, avr->time(avr->now))); avr->stop = true;
}
void World::Chip::begin() {
    for (Rail* r : {&vcc_, &gnd_, &avcc_, &aref_, &reset_}) r->at = r->node.empty() ? -1 : bench_node(r->node.c_str());
    for (Pin& p : pins) { const std::string n = ref + "_" + static_cast<char>(p.name[0] + 32) + p.name[1]; if (p.quiet) continue; p.at = bench_node(p.node.c_str()); p.up = bench_resistor(("rh_" + n).c_str()); p.down = bench_resistor(("rl_" + n).c_str()); p.set = Drive::Float; }
    for (Pin& p : pins) p.v0 = p.v1 = 0; supply = bench_resistor(("rcc_" + ref).c_str()); supplyOhms = 0; read(true); saidAll = static_cast<int64_t>(fresh.size()); kept = begun && on;
    if (begun) { avr->restartClock(0); for (Pin& p : pins) p.want = on && !inReset ? avr->driveOf(p.id) : Drive::Float; }
}
void World::Chip::read(bool first) {
    for (Rail* r : {&vcc_, &gnd_, &avcc_, &aref_, &reset_}) { r->v1 = r->at < 0 ? 0 : bench_volts(r->at); if (first) r->v0 = r->v1; }
    const double plus = vcc_.v1, minus = gnd_.v1;
    // A pin that is connected to nothing is not part of the circuit: it has the voltage that the chip itself gives it, or keeps the last one.
    for (Pin& p : pins) { p.v1 = !p.quiet ? bench_volts(p.at) : p.want == Drive::Low ? minus : p.want == Drive::Float ? p.v0 : plus; if (first) p.v0 = p.v1; }
    // A Schmitt trigger: high above about 0.53 of the supply, low below about 0.43 (typical curves in the datasheet).
    const double v = vcc_.v1 - gnd_.v1; for (Pin& p : pins) { p.cross = -1; if (!on || p.id >= 25 * 8) continue; const bool high = avr->levelOf(p.id); const double a = p.v0 - gnd_.v0, b = p.v1 - gnd_.v1, limit = (high ? 0.43 : 0.53) * v; if (high ? b < limit : b > limit) p.cross = w.t1 + (w.t2 - w.t1) * ((high ? a < limit : a > limit) || a == b ? 0 : (limit - a) / (b - a)); }
}
void World::Chip::advance(double t) {
    if (!on || inReset || (avr->atBreak && !avr->goOn)) return; avr->stop = false;
    while (true) {
        Pin* next = nullptr; for (Pin& p : pins) if (p.cross >= 0 && p.cross <= t && (!next || p.cross < next->cross)) next = &p;
        avr->run(avr->cycleAt(next ? next->cross : t)); if (avr->atBreak && avr->stop) { w.due = std::min(w.due, std::max(w.t1, avr->time(avr->cycles))); return; } if (avr->stop || !next) return;
        next->cross = -1; avr->input(next->id, !avr->levelOf(next->id)); if (w.due < NONE) return;
    }
}
void World::Chip::accept(double t) {
    const double v = vcc_.v1 - gnd_.v1; char s[160]; for (Rail* r : {&vcc_, &gnd_, &avcc_, &aref_, &reset_}) r->v0 = r->v1; for (Pin& p : pins) p.v0 = p.v1;
    const bool held = reset_.at >= 0 && reset_.v1 - gnd_.v1 < 0.2 * v; const bool power = image.empty() ? false : on ? v > least * 0.96 : v > least;
    if (kept && v > least) kept = false; if (kept && t < 5e-3) { for (Pin& p : pins) p.cross = -1; return; }   // a new run of a circuit whose program goes on: its supply is only just coming back
    if (power != on || (on && held != inReset)) {
        const bool was = on; on = power; inReset = held; begun = true;
        if (on && !held) { for (Pin& p : pins) avr->input(p.id, p.v1 - gnd_.v1 > 0.5 * v); avr->reset(was ? 2 : 1); avr->restartClock(t); avr->cycles = std::max(avr->cycles, avr->cycleAt(t)); }
        for (Pin& p : pins) p.want = on && !held ? avr->driveOf(p.id) : Drive::Float; w.due = std::min(w.due, t);
    }
    if (on && !inReset) avr->analog();
    if (v > 6.0) { snprintf(s, sizeof s, "%.1f V is more than this chip survives (6 V)", std::floor(v * 10) / 10); remark(s); }
    if (on) { const double need = hz <= 10e6 ? (hz <= 4e6 ? 1.8 : 1.8 + (hz - 4e6) / 6e6 * 0.9) : 2.7 + (hz - 10e6) / 10e6 * 1.8; if (v < need * 0.97 && v > least) { snprintf(s, sizeof s, "At %.0f MHz this chip needs at least %.1f V. A real one may fail below that", hz / 1e6, need); remark(s); } }
    const double mhz = hz / 1e6, amps = !on ? 1e-7 : avr->sleeping && avr->deepSleep() ? 1e-6 : avr->sleeping ? 0.12e-3 * mhz : 0.4e-3 + 0.55e-3 * mhz; if (supply && supplyOhms != 5 / amps) bench_set(supply, supplyOhms = 5 / amps);
}
void World::Chip::apply() {
    const double r = 125 / std::clamp(vcc_.v1 - gnd_.v1, 1.8, 6.0);   // about 25 ohms at 5 V, more at a lower supply
    for (Pin& p : pins) if (p.want != p.set) { p.set = p.want; if (p.up) bench_set(p.up, p.want == Drive::High ? r : p.want == Drive::PullUp ? 35e3 : kOpen); if (p.down) bench_set(p.down, p.want == Drive::Low ? r : kOpen); }
}

// ---- All of them, in step with ngspice ----
void World::begin() { running = true; small = false; due = NONE; t1 = t2 = ran = edge = 0; for (auto& c : chips) c->begin(); accept(0); apply(); due = NONE; }
void World::apply() { for (auto& c : chips) c->apply(); due = NONE; small = true;
    // The first step after an edge: fine where edges follow each other quickly, coarser where there is time. ngspice shortens it by itself where a capacitor needs that.
    first = std::clamp((t1 - edge) * 1e-3, 20e-9, 500e-9); edge = t1; }
void World::accept(double t) { t1 = t; for (auto& c : chips) c->accept(t); }
void World::before(double t, double* delta) {
    if (chips.empty() || t != bench_time()) return; if (t == 0) begin(); if (!running) return;
    if (due < NONE && t + *delta > due) *delta = std::max(due - t, tiny(t)); if (small) { small = false; bench_first_order(); *delta = std::min(*delta, first); }
}
int World::after(double t, double* delta, bool redo) {
    if (!running || redo || t != bench_time()) return 0; t2 = t; for (auto& c : chips) c->read(false);
    if (due == NONE) {
        const double slice = chips.size() > 1 ? 1e-6 : NONE;   // several chips stay within a microsecond of each other
        while (ran < t && due == NONE) { const double to = std::min(t, ran + slice); for (auto& c : chips) c->advance(std::min(to, due)); ran = due < NONE ? due : to; }
        if (due < t - tiny(t)) { if (due > t1 + 1e-10) { *delta = due - t1; return 1; } apply(); small = false; *delta = first; return 1; }
    }
    const bool now = due <= t + tiny(t); accept(t); if (now || due <= t) apply(); return 0;
}
void World::publish(char* memory, int slots, bool all) {
    for (int i = 0; i < slots && i < static_cast<int>(chips.size()); i++) {
        Chip& c = *chips[i]; Avr& a = *c.avr; auto* v = reinterpret_cast<ChipView*>(memory) + i; strncpy(v->ref, c.ref.c_str(), sizeof v->ref - 1);
        if (!c.fresh.empty()) { int64_t at = c.saidAll - static_cast<int64_t>(c.fresh.size()); for (char x : c.fresh) v->serial[at++ % sizeof v->serial] = static_cast<uint8_t>(x); c.fresh.clear(); __atomic_store_n(&v->said, static_cast<int32_t>(c.saidAll), __ATOMIC_RELEASE); }
        if (!all) continue;
        v->state = !c.on ? OFF : c.inReset ? IN_RESET : a.halted ? HALTED : a.atBreak ? AT_BREAK : a.sleeping ? SLEEPING : RUNNING; v->pc = static_cast<int32_t>(a.pc); v->sp = a.sp; v->lowestSp = a.lowestSp; v->resets = a.resets; v->sreg = a.sreg; v->typed = c.typed; v->cycles = static_cast<int64_t>(a.cycles); v->time = t1;
        for (Pin& p : c.pins) v->pins[p.id] = static_cast<uint8_t>((a.levelOf(p.id) || p.set == Drive::High ? 1 : 0) | static_cast<int>(p.set) << 1 | 8);
        const std::string n = c.notes().substr(0, sizeof v->remarks - 1); memcpy(v->remarks, n.c_str(), n.size() + 1);
        v->dataSize = static_cast<int32_t>(std::min(sizeof v->data, static_cast<size_t>(a.chip.ramStart + a.chip.ramSize))); for (int k = 0; k < v->dataSize; k++) v->data[k] = a.peek(static_cast<uint32_t>(k)); v->eepromSize = static_cast<int32_t>(a.eeprom.size()); memcpy(v->eeprom, a.eeprom.data(), a.eeprom.size());
    }
}
}  // namespace bench
