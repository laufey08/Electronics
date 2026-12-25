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
std::string small_(std::string s) { for (char& c : s) c = static_cast<char>(tolower(c)); return s; }
}  // namespace

void World::clear(bool keep) {
    for (auto& m : all) if (auto* c = dynamic_cast<Chip*>(m.get())) eeproms[c->ref] = c->avr->eeprom;
    old.clear(); if (keep) old = std::move(all); all.clear(); wires.clear(); pulls.clear(); chips = 0; keeping = keep; running = false; due = NONE;
}
void World::Member::wire(const std::string& spec) {
    std::istringstream words(spec); std::string x; pins.clear(); index.fill(-1); for (Rail* r : rails()) *r = {};
    while (words >> x) {
        const auto e = x.find('='); if (e == std::string::npos) continue; const std::string k = x.substr(0, e), n = x.substr(e + 1);
        if (k == "on") least = atof(n.c_str()); else if (k == "bears") tolerates = atof(n.c_str()); else if (k == "vcc") vcc_.node = n; else if (k == "gnd") gnd_.node = n; else if (k == "plus") plus_.node = n;
        else rail(k, n);
    }
}
bool World::Member::rail(const std::string& k, const std::string& n) { const int id = chip && k.size() == 2 && k[1] >= '0' && k[1] <= '9' ? ChipInfo::pinId(k) : -1; if (id < 0 || id >= kPins) return false; index[static_cast<size_t>(id)] = static_cast<int>(pins.size()); Pin p{}; p.id = id; p.name = k; p.quiet = n[0] == '~'; p.node = p.quiet ? n.substr(1) : n; pins.push_back(p); return true; }
bool World::Chip::rail(const std::string& k, const std::string& n) { if (k == "avcc") avcc_.node = n; else if (k == "aref") aref_.node = n; else if (k == "reset") reset_.node = n; else return Member::rail(k, n); return true; }
void World::add(const std::string& ref, const std::string& info, double hz, const std::string& spec, const std::vector<uint8_t>& flash) {
    std::unique_ptr<Chip> c; const ChipInfo ci = ChipInfo::parse(info);
    if (keeping) for (auto& o : old) if (auto* x = dynamic_cast<Chip*>(o.get()); x && x->ref == ref && x->hz == hz && x->avr->chip.name == ci.name && x->image == flash) { o.release(); c.reset(x); break; }
    if (!c) { c = std::make_unique<Chip>(*this); c->ref = ref; c->hz = hz; c->image = flash; c->avr = std::make_unique<Avr>(ci, *c, hz); c->avr->load(flash); if (auto f = eeproms.find(ref); f != eeproms.end() && f->second.size() == c->avr->eeprom.size()) c->avr->eeprom = f->second; }
    c->wire(spec); chips++; all.push_back(std::move(c));
}
void World::add(const std::string& ref, const std::string& kind, const std::string& spec) {
    std::unique_ptr<Other> c;
    if (keeping) for (auto& o : old) if (auto* x = dynamic_cast<Other*>(o.get()); x && x->ref == ref && x->kind == kind) { o.release(); c.reset(x); break; }
    if (!c) { c = std::make_unique<Other>(*this); c->ref = ref; c->kind = kind; c->gadget = makeGadget(kind); if (!c->gadget) return; c->gadget->host = c.get(); c->gadget->ref = ref; }
    // Its pins have names of their own; inside they are numbers.
    Gadget& g = *c->gadget; c->low = g.low; c->high = g.high; c->least = g.least; c->most = g.most; c->tolerates = g.tolerates; c->wire(spec);
    std::istringstream words(spec); std::string x; while (words >> x) { const auto e = x.find('='); if (e == std::string::npos) continue; const std::string k = x.substr(0, e), n = x.substr(e + 1); const int id = g.pin(k); if (id < 0) continue; if (int& i = c->index[static_cast<size_t>(id)]; i < 0) { i = static_cast<int>(c->pins.size()); Pin p{}; p.id = id; p.name = k; p.quiet = n[0] == '~'; p.node = p.quiet ? n.substr(1) : n; c->pins.push_back(p); } }
    if (const auto at = spec.find("pull="); at != std::string::npos) { const auto colon = spec.find(':', at); const double ohms = colon == std::string::npos ? 10e3 : atof(spec.c_str() + colon + 1); std::istringstream l(spec.substr(at + 5, colon - at - 5)); std::string p; while (std::getline(l, p, ',')) for (Pin& q : c->pins) if (q.name == p) q.pulled = ohms; }
    c->seen.resize(kPins, 0); all.push_back(std::move(c));
}
void World::order(const std::string& ref, const std::string& what, const std::vector<uint8_t>& bytes) {
    for (auto& m : all) if (m->ref == ref) {
        if (auto* o = dynamic_cast<Other*>(m.get())) { if (what == "set") { const std::string s(bytes.begin(), bytes.end()); const auto g = s.find(' '); if (running) o->now = std::max(o->now, std::max(ran, t1)); o->gadget->set(s.substr(0, g), g == std::string::npos ? "" : s.substr(g + 1), o->now + o->ahead); } continue; }
        auto* c = static_cast<Chip*>(m.get()); Avr& a = *c->avr; auto go = [&] { if (a.atBreak) { a.goOn = true; a.restartClock(std::max(ran, t1)); } };
        if (what == "type") { for (uint8_t b : bytes) a.receive(0, b); c->typed += static_cast<int>(bytes.size()); }
        else if (what == "reset" || what == "flash") { if (what == "flash") { c->image = bytes; a.load(bytes); c->said.clear(); } c->remarks.clear(); if (c->on) { a.reset(2); a.restartClock(std::max(ran, t1)); } }
        else if (what == "go") go();
        else if (what == "breaks" || what == "step") { std::fill(a.breaks.begin(), a.breaks.end(), 0); a.anyBreak = !bytes.empty(); for (size_t i = 0; i + 2 < bytes.size(); i += 3) { const size_t p = bytes[i] | bytes[i + 1] << 8 | bytes[i + 2] << 16; if (p < a.breaks.size()) a.breaks[p] = 1; } if (what == "step") go(); }
    }
}

// ---- What all of them have in common ----
void World::Member::push(int pin, Drive d, double t) {
    const int i = pin < 0 || pin >= kPins ? -1 : index[static_cast<size_t>(pin)]; if (i < 0) return; Pin& p = pins[static_cast<size_t>(i)]; if (p.want == d) return; p.want = d; p.at_ = t; w.busy = std::max(w.busy, t);
    if (p.wire >= 0) w.settle(p.wire, t); else if (p.want != p.set) w.due = std::min(w.due, t);
}
void World::Member::begin() {
    for (Rail* r : rails()) r->at = r->node.empty() ? -1 : bench_node(r->node.c_str());
    for (Pin& p : pins) { p.v0 = p.v1 = 0; p.wire = -1; if (p.quiet) { p.wire = w.wireOf(p.node); w.wires[static_cast<size_t>(p.wire)].ends.push_back({this, static_cast<int>(&p - pins.data())}); continue; } const std::string n = ref + "_" + small_(p.name); p.at = bench_node(p.node.c_str()); p.up = bench_resistor(("rh_" + n).c_str()); p.down = bench_resistor(("rl_" + n).c_str()); p.set = Drive::Float; }
    supply = bench_resistor(("rcc_" + ref).c_str()); supplyOhms = 0;
}
void World::Member::read(bool first) {
    for (Rail* r : rails()) { r->v1 = r->at < 0 ? 0 : bench_volts(r->at); if (first) r->v0 = r->v1; }
    // Two thresholds, so that a slow edge counts once. For an AVR they are typical values: high above about 0.53 of the supply, low below about 0.43.
    const double v = vcc_.at < 0 ? 5 : vcc_.v1 - gnd_.v1;
    for (Pin& p : pins) { if (p.quiet) continue; p.v1 = bench_volts(p.at); if (first) p.v0 = p.v1; const double was = p.cross; p.cross = -1; if (!listens(p)) continue;
        const bool up = levelOf(p); const double a = p.v0 - gnd_.v0, b = p.v1 - gnd_.v1, limit = (up ? low : high) * v; if (up ? b < limit : b > limit) p.cross = w.t1 + (w.t2 - w.t1) * ((up ? a < limit : a > limit) || a == b ? 0 : (limit - a) / (b - a)); if (w.jumped && p.cross > w.t1) p.cross = std::min(p.cross, w.t1 + 1e-9);   // right after an edge the voltage jumps at the beginning of the step, not on the way through it
        if (p.cross >= 0 && was >= 0 && was <= w.t1) p.cross = was;   // it came in a step in which nobody had time to look
        if (b > tolerates + 0.4) { char s[120]; snprintf(s, sizeof s, "%.1f V on %s is more than this part allows (%.1f V)", b, p.name.c_str(), tolerates); remark(s); } }
}
void World::Member::apply() {
    const double r = 125 / std::clamp(top().v1 - gnd_.v1, 1.8, 6.0);   // about 25 ohms at 5 V, more at a lower supply
    for (Pin& p : pins) if (p.tune) { p.tune = false; const double s = std::clamp(p.share, 1e-5, 1 - 1e-5); if (p.up) bench_set(p.up, p.ohms / s); if (p.down) bench_set(p.down, p.ohms / (1 - s)); } else if (!p.quiet && p.want != p.set && p.at_ <= w.t1 + tiny(w.t1)) { p.set = p.want; if (p.up) bench_set(p.up, p.want == Drive::High ? r : p.want == Drive::PullUp ? 35e3 : kOpen); if (p.down) bench_set(p.down, p.want == Drive::Low ? r : kOpen); }
}

// ---- A microcontroller ----
std::string World::Chip::notes() const { std::string s; if (image.empty()) return "No program yet: upload one"; for (const std::vector<std::string>* l : {&remarks, const_cast<const std::vector<std::string>*>(&avr->remarks)}) for (auto& r : *l) s += (s.empty() ? "" : "\n") + r; if (avr->halted && !avr->trouble.empty()) s += (s.empty() ? "" : "\n") + avr->trouble; return s; }
double World::Chip::volts(int pin) { if (pin == kAref) return aref_.at < 0 ? 0 : at(aref_) - at(gnd_); const int i = pin < 0 || pin >= kPins ? -1 : index[static_cast<size_t>(pin)]; return i < 0 ? 0 : voltsAt(i) - at(gnd_); }
void World::Chip::sent(int usart, uint8_t b) { if (usart != 0) return; saidAll++; if (fresh.size() > 65536) fresh.clear(); fresh += static_cast<char>(b); if (said.size() < 1 << 20) said += static_cast<char>(b); }
void World::Chip::begin() {
    Member::begin(); saidAll = static_cast<int64_t>(fresh.size()); kept = begun && on;
    if (begun) { avr->restartClock(0); for (Pin& p : pins) p.want = on && !inReset ? avr->driveOf(p.id) : Drive::Float; }
}
bool World::Chip::run(double t) {
    if (!on || inReset || (avr->atBreak && !avr->goOn)) return true; avr->stop = false; avr->run(avr->cycleAt(t));
    if (avr->atBreak && avr->stop) w.due = std::min(w.due, std::max(w.t1, avr->time(avr->cycles))); return !avr->stop;
}
void World::Chip::accept(double t) {
    const double v = vcc_.v1 - gnd_.v1; char s[160]; for (Rail* r : rails()) r->v0 = r->v1; for (Pin& p : pins) p.v0 = p.v1;
    const bool held = reset_.at >= 0 && reset_.v1 - gnd_.v1 < 0.2 * v; const bool power = image.empty() ? false : on ? v > least * 0.96 : v > least;
    if (kept && v > least) kept = false; if (kept && t < 5e-3) { for (Pin& p : pins) p.cross = -1; return; }   // a new run of a circuit whose program goes on: its supply is only just coming back
    if (power != on || (on && held != inReset)) {
        const bool was = on; on = power; inReset = held; begun = true;
        if (on && !held) { for (Pin& p : pins) avr->input(p.id, (p.wire >= 0 ? w.wires[static_cast<size_t>(p.wire)].volts : p.v1) - gnd_.v1 > 0.5 * v); avr->reset(was ? 2 : 1); avr->restartClock(t); avr->cycles = std::max(avr->cycles, avr->cycleAt(t)); }
        for (Pin& p : pins) { p.want = on && !held ? avr->driveOf(p.id) : Drive::Float; if (p.wire >= 0) w.settle(p.wire, t); } w.due = std::min(w.due, t);
    }
    if (on && !inReset) avr->analog();
    if (v > 6.0) { snprintf(s, sizeof s, "%.1f V is more than this chip survives (6 V)", std::floor(v * 10) / 10); remark(s); }
    if (on) { const double need = hz <= 10e6 ? (hz <= 4e6 ? 1.8 : 1.8 + (hz - 4e6) / 6e6 * 0.9) : 2.7 + (hz - 10e6) / 10e6 * 1.8; if (v < need * 0.97 && v > least) { snprintf(s, sizeof s, "At %.0f MHz this chip needs at least %.1f V. A real one may fail below that", hz / 1e6, need); remark(s); } }
    const double mhz = hz / 1e6; draw(!on ? 1e-7 : avr->sleeping && avr->deepSleep() ? 1e-6 : avr->sleeping ? 0.12e-3 * mhz : 0.4e-3 + 0.55e-3 * mhz);
}

// ---- Any other digital part ----
std::string World::Other::notes() const { std::string s; for (auto& r : remarks) s += (s.empty() ? "" : "\n") + r; return s; }
void World::Other::begin() { Member::begin(); if (begun) ahead += now; now = 0; kept = begun && on; for (Pin& p : pins) if (auto f = last.find(p.id); f != last.end()) p.want = f->second; for (auto& [id, x] : tuned) tune(id, 0); }
void World::Other::tune(int pin, double t) { const int i = index[static_cast<size_t>(pin)]; if (i < 0) return; Pin& p = pins[static_cast<size_t>(i)]; const auto [s, o] = tuned[pin]; if (p.share == s && p.ohms == o) return; p.share = s; p.ohms = o; p.tune = true; w.due = std::min(w.due, t); }
void World::Other::see(Pin& p, bool up, double t) { now = std::max(now, t); seen[static_cast<size_t>(p.id)] = up; if (on) gadget->change(p.id, up, now + ahead); }
bool World::Other::run(double t) { now = std::max(now, t); if (on && gadget->next() <= now + ahead + 1e-13) gadget->run(now + ahead + 1e-13); return true; }
void World::Other::accept(double t) {
    for (Rail* r : rails()) r->v0 = r->v1; for (Pin& p : pins) p.v0 = p.v1; now = std::max(now, t);
    const double v = vcc_.at < 0 ? 5 : vcc_.v1 - gnd_.v1; const bool power = on ? v > least * 0.94 : v > least; char s[160];
    if (kept && power) kept = false; if (kept && t < 5e-3) { for (Pin& p : pins) p.cross = -1; return; }
    if (power != on) { on = power; begun = true; for (Pin& p : pins) seen[static_cast<size_t>(p.id)] = (p.wire >= 0 ? w.wires[static_cast<size_t>(p.wire)].volts : p.v1) - gnd_.v1 > 0.5 * v; if (!on) { last.clear(); for (auto& [id, x] : tuned) analog(id, 0, 1e6); for (Pin& p : pins) push(p.id, Drive::Float, t); } gadget->power(on, now + ahead); }
    if (v > most + 0.3) { snprintf(s, sizeof s, "%.1f V is more than this part survives (%.1f V)", std::floor(v * 10) / 10, most); remark(s); } if (vcc_.at >= 0) draw(on ? std::max(1e-9, gadget->amps()) : 1e-7);
}

// ---- All of them, in step with ngspice ----
int World::wireOf(const std::string& node) { for (size_t i = 0; i < wires.size(); i++) if (wires[i].node == node) return static_cast<int>(i); Wire x; x.node = node; if (auto f = pulls.find(node); f != pulls.end()) { x.own.node = f->second.first; x.own.at = bench_node(x.own.node.c_str()); x.pulled = f->second.second; } wires.push_back(std::move(x)); return static_cast<int>(wires.size()) - 1; }
void World::settle(int n, double t) {
    Wire& x = wires[static_cast<size_t>(n)]; Member *low = nullptr, *high = nullptr; double up = 0, by = 0, top = -1e9; auto pull = [&](double v, double ohms) { up += v / ohms; by += 1 / ohms; }; if (x.pulled > 0) pull(x.own.v1, x.pulled);
    for (auto& [m, i] : x.ends) { const Pin& p = m->pins[static_cast<size_t>(i)]; if (p.want == Drive::Low) low = m; else if (p.want == Drive::High) { high = m; top = std::max(top, m->top().v1); } if (p.want == Drive::PullUp) pull(m->top().v1, 35e3); if (p.pulled > 0) pull(m->top().v1, p.pulled); }
    if (low && high && low != high && x.ends.size() > 1) for (Member* m : {low, high}) m->remark("Two outputs work against each other on one wire");
    const double v = low ? low->gnd_.v1 : high ? top : by > 0 ? up / by : x.volts; if (v == x.volts) return; x.volts = v;
    for (auto& [m, i] : x.ends) { Pin& p = m->pins[static_cast<size_t>(i)]; if (!m->listens(p)) continue; const double s = m->vcc_.at < 0 ? 5 : m->vcc_.v1 - m->gnd_.v1, u = x.volts - m->gnd_.v1; const bool up = m->levelOf(p); if (up ? u < m->low * s : u > m->high * s) m->see(p, !up, t);
        if (u > m->tolerates + 0.4) { char c[120]; snprintf(c, sizeof c, "%.1f V on %s is more than this part allows (%.1f V)", u, p.name.c_str(), m->tolerates); m->remark(c); } }
}
double World::nextEvent() const { double n = crossings.empty() ? NONE : crossings.front().t; for (auto& m : all) n = std::min(n, m->next()); return n; }
void World::Chip::drive(int pin, Drive d) { if (!avr || !on || inReset) return; push(pin, d, std::max(w.t1, avr->time(avr->now))); if (w.due < w.goal || w.nextEvent() < w.goal) avr->stop = true; }
void World::begin() { running = true; small = false; due = NONE; t1 = t2 = ran = edge = 0; busy = -1; old.clear(); wires.clear(); for (auto& m : all) m->begin(); for (auto& m : all) m->read(true); accept(0); apply(); due = NONE; }
void World::apply() { jumped = true; for (auto& m : all) m->apply(); due = NONE; small = true; for (auto& m : all) for (Pin& p : m->pins) if (!p.quiet && p.want != p.set) due = std::min(due, p.at_);   // of two chips one may have run a little ahead
    // The first step after an edge: fine where edges follow each other quickly, coarser where there is time. ngspice shortens it by itself where a capacitor needs that.
    first = std::clamp((t1 - edge) * 1e-3, 20e-9, 500e-9); edge = t1; }
void World::accept(double t) { t1 = t; jumped = false; for (Wire& x : wires) if (x.pulled > 0) x.own.v1 = bench_volts(x.own.at); for (auto& m : all) m->accept(t); for (size_t i = 0; i < wires.size(); i++) settle(static_cast<int>(i), t); }
void World::before(double t, double* delta) {
    if (all.empty() || t != bench_time()) return; if (t == 0) begin(); if (!running) return;
    if (due < NONE && t + *delta > due) *delta = std::max(due - t, tiny(t)); if (small) { small = false; bench_first_order(); *delta = std::min(*delta, first); }
}
/** Lives on until t, or until a pin that is in the circuit has to change. All chips get that far, also when the change of one of them is already waiting. */
void World::live(double t) {
    while (ran < t && ran < due) {
        goal = std::max(ran, std::min({t, due, nextEvent()})); if (chips > 1) goal = std::min(goal, ran + (ran - busy < 20e-6 ? 125e-9 : 1e-6));   // several chips stay close to each other, closer still while there is traffic
        for (auto& m : all) if (m->chip) { while (!m->run(goal) && due >= goal) goal = std::max(ran, std::min(goal, nextEvent())); goal = std::min(goal, due); }
        ran = goal; if (due <= ran) return;
        while (!crossings.empty() && crossings.front().t <= ran && due > ran) { const Crossing c = crossings.front(); crossings.erase(crossings.begin()); c.pin->cross = -1; c.member->see(*c.pin, !c.member->levelOf(*c.pin), c.t); }
        for (auto& m : all) if (!m->chip && due > ran) m->run(ran);
    }
}
int World::after(double t, double* delta, bool redo) {
    if (!running || redo || t != bench_time()) return 0; t2 = t; crossings.clear();
    for (auto& m : all) { m->read(false); for (Pin& p : m->pins) if (p.cross >= 0) crossings.push_back({p.cross, m.get(), &p}); } std::stable_sort(crossings.begin(), crossings.end(), [](const Crossing& a, const Crossing& b) { return a.t < b.t; });
    live(t);
    if (due < t - tiny(t)) { if (due > t1 + 1e-10) { *delta = due - t1; return 1; } apply(); small = false; *delta = due < NONE ? std::clamp(due - t1, tiny(t1), first) : first; return 1; }
    const bool now = due <= t + tiny(t); accept(t); if (now || due <= t) apply(); return 0;
}
void World::publish(char* memory, bool whole) {
    int chipAt = 0, partAt = 0;
    for (auto& m : all) if (m->chip) {
        if (chipAt >= kChipViews) continue; Chip& c = static_cast<Chip&>(*m); Avr& a = *c.avr; auto* v = reinterpret_cast<ChipView*>(memory + kPartViews * sizeof(PartView)) + chipAt++; strncpy(v->ref, c.ref.c_str(), sizeof v->ref - 1);
        if (!c.fresh.empty()) { int64_t at = c.saidAll - static_cast<int64_t>(c.fresh.size()); for (char x : c.fresh) v->serial[at++ % static_cast<int64_t>(sizeof v->serial)] = static_cast<uint8_t>(x); c.fresh.clear(); __atomic_store_n(&v->said, static_cast<int32_t>(c.saidAll), __ATOMIC_RELEASE); }
        if (!whole) continue;
        v->state = !c.on ? OFF : c.inReset ? IN_RESET : a.halted ? HALTED : a.atBreak ? AT_BREAK : a.sleeping ? SLEEPING : RUNNING; v->pc = static_cast<int32_t>(a.pc); v->sp = a.sp; v->lowestSp = a.lowestSp; v->resets = a.resets; v->sreg = a.sreg; v->typed = c.typed; v->cycles = static_cast<int64_t>(a.cycles); v->time = t1;
        for (Pin& p : c.pins) { const Drive d = p.quiet ? p.want : p.set; v->pins[p.id] = static_cast<uint8_t>((a.levelOf(p.id) || d == Drive::High ? 1 : 0) | static_cast<int>(d) << 1 | 8); }
        const std::string n = c.notes().substr(0, sizeof v->remarks - 1); memcpy(v->remarks, n.c_str(), n.size() + 1);
        v->dataSize = static_cast<int32_t>(std::min(sizeof v->data, static_cast<size_t>(a.chip.ramStart + a.chip.ramSize))); for (int k = 0; k < v->dataSize; k++) v->data[k] = a.peek(static_cast<uint32_t>(k)); v->eepromSize = static_cast<int32_t>(a.eeprom.size()); memcpy(v->eeprom, a.eeprom.data(), a.eeprom.size());
    } else if (whole && partAt < kPartViews) {
        Other& o = static_cast<Other&>(*m); auto* v = reinterpret_cast<PartView*>(memory) + partAt++; strncpy(v->ref, o.ref.c_str(), sizeof v->ref - 1); const auto l = o.gadget->look(o.now + o.ahead); const std::string n = o.notes().substr(0, sizeof v->remarks - 1); memcpy(v->remarks, n.c_str(), n.size() + 1);
        const size_t size = std::min(l.size(), sizeof v->look); if (size) memcpy(v->look, l.data(), size); v->size = static_cast<int32_t>(size); v->on = o.on;
    }
}
}  // namespace bench
