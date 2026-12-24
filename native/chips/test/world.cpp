// Chips joined by plain wires, for trying whole sketches without the circuit simulator.
// world milliseconds chipfile program.bin [chipfile program.bin …] -- [wire 0.B1 1.D2] [volt 0.C0 2.5] [watch 0.D6] [type 0 text] [high 0.D2 from-ms to-ms] …
#include "../avr.h"
#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <map>
#include <memory>
#include <sstream>
using namespace bench;
static std::string file(const std::string& p) { std::ifstream f(p, std::ios::binary); std::stringstream s; s << f.rdbuf(); return s.str(); }
struct World; struct Chip : AvrHost { World& w; int index; std::unique_ptr<Avr> avr; std::string said; std::map<int, double> volt; Chip(World& w, int i) : w(w), index(i) {}
    void drive(int pin, Drive d) override; double volts(int pin) override; double vcc() override { return 5; } void sent(int u, uint8_t b) override { if (u == 0) said += static_cast<char>(b); } };
struct Net { std::vector<std::pair<int, int>> pins; bool level = false; bool watched = false; std::string name; int force = -1; std::vector<std::pair<double, bool>> edges; };
struct World {
    std::vector<std::unique_ptr<Chip>> chips; std::vector<Net> nets; std::map<std::pair<int, int>, int> of; double now = 0;
    int net(int c, int p) { auto k = std::make_pair(c, p); auto f = of.find(k); if (f != of.end()) return f->second; nets.push_back({}); nets.back().pins.push_back(k); return of[k] = static_cast<int>(nets.size()) - 1; }
    void settle(int n, double t) { Net& x = nets[n]; bool low = x.force == 0, high = x.force == 1, pull = false; for (auto& [c, p] : x.pins) { if (!chips[c]->avr) continue; const Drive d = chips[c]->avr->driveOf(p); low |= d == Drive::Low; high |= d == Drive::High; pull |= d == Drive::PullUp; }
        const bool v = low ? false : high || pull ? true : x.level && x.pins.size() == 1 ? false : x.level; if (v == x.level) { return; } x.level = v; if (x.watched) x.edges.push_back({t, v}); for (auto& [c, p] : x.pins) if (chips[c]->avr) chips[c]->avr->input(p, v); }
};
void Chip::drive(int pin, Drive) { if (avr) w.settle(w.net(index, pin), avr->time(avr->now)); }
double Chip::volts(int pin) { auto f = volt.find(pin); return f != volt.end() ? f->second : w.nets[w.net(index, pin)].level ? 5 : 0; }
static std::pair<int, int> pin(const std::string& s) { const auto d = s.find('.'); return {atoi(s.substr(0, d).c_str()), ChipInfo::pinId(s.substr(d + 1))}; }
int main(int n, char** a) {
    World w; const double ms = atof(a[1]); double hz = 16e6; int i = 2; std::vector<std::string> bins; if (const char* e = getenv("HZ")) hz = atof(e);
    for (; i + 1 < n && strcmp(a[i], "--"); i += 2) { w.chips.push_back(std::make_unique<Chip>(w, static_cast<int>(w.chips.size()))); auto& c = *w.chips.back(); c.avr = std::make_unique<Avr>(ChipInfo::parse(file(a[i])), c, hz); const std::string b = file(a[i + 1]); c.avr->load(std::vector<uint8_t>(b.begin(), b.end())); }
    struct Type { int c; std::string s; size_t at = 0; }; std::vector<Type> typed; struct Force { int net; double from, to; }; std::vector<Force> forces;
    for (i++; i < n; i++) { const std::string s = a[i]; if (s == "wire") { const auto x = pin(a[++i]), y = pin(a[++i]); const int p = w.net(x.first, x.second), q = w.net(y.first, y.second); if (p != q) { for (auto& k : w.nets[q].pins) { w.nets[p].pins.push_back(k); w.of[k] = p; } w.nets[q].pins.clear(); } }
        else if (s == "volt") { const auto x = pin(a[++i]); w.chips[x.first]->volt[x.second] = atof(a[++i]); } else if (s == "watch") { const auto x = pin(a[++i]); auto& k = w.nets[w.net(x.first, x.second)]; k.watched = true; k.name = a[i]; }
        else if (s == "type") { const int c = atoi(a[++i]); typed.push_back({c, a[++i]}); } else if (s == "high") { const auto x = pin(a[++i]); const double f = atof(a[++i]); forces.push_back({w.net(x.first, x.second), f, atof(a[++i])}); } }
    for (auto& f : forces) w.nets[f.net].force = 0;
    for (double t = 1; t <= ms * 1000; t++) { w.now = t * 1e-6; for (auto& c : w.chips) c->avr->run(c->avr->cycleAt(w.now)); for (auto& f : forces) { const double m = t / 1000; const int v = m >= f.from && m < f.to; if (w.nets[f.net].force != v) { w.nets[f.net].force = v; w.settle(f.net, w.now); } } if (t > 20000 && fmod(t, 200) == 0) for (auto& y : typed) if (y.at < y.s.size()) w.chips[y.c]->avr->receive(0, static_cast<uint8_t>(y.s[y.at++])); }
    for (auto& c : w.chips) { if (c->said.size()) printf("[%d] %s\n", c->index, c->said.c_str()); if (c->avr->halted) printf("[%d] halted at %x: %s\n", c->index, c->avr->pc * 2, c->avr->trouble.c_str()); if (c->avr->resets > 1) printf("[%d] resets %d\n", c->index, c->avr->resets); for (auto& r : c->avr->remarks) printf("[%d] remark: %s\n", c->index, r.c_str()); }
    for (auto& x : w.nets) if (x.watched) { printf("%s: %zu edges, now %s", x.name.c_str(), x.edges.size(), x.level ? "high" : "low"); auto& e = x.edges; if (e.size() >= 5) { const size_t k = e.size() - (e.back().second ? 1 : 2); const double period = e[k].first - e[k - 2].first, on = e[k - 1].first - e[k - 2].first; printf(", %.3f Hz, high for %.3f us (%.2f %%)", 1 / period, on * 1e6, 100 * on / period); } printf("; first"); for (size_t k = 0; k < std::min<size_t>(e.size(), 24); k++) printf(" %.2f%c", e[k].first * 1e6, e[k].second ? '^' : 'v'); printf("\n"); }
}
