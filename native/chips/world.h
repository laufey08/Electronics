// The digital side of a circuit: microcontrollers, which live in exact time beside ngspice's steps.
//
// Every output is two resistors in the circuit, one to the supply and one to ground; a change of the pin changes their values.
// ngspice proposes a step and solves it. The chips then live through that time with the voltages in between. If one of them changes a pin on the way,
// ngspice is told to take the step again, up to exactly that moment, and goes on from there with the new resistors. So an edge is where the program made it, not at the next step.
#pragma once
#include "avr.h"
#include <map>
#include <memory>

extern "C" {   // native/bench_live.c
int bench_node(const char* name); double bench_volts(int node); void* bench_resistor(const char* name); void bench_set(void* r, double ohms); void bench_first_order(void); double bench_time(void);
}
namespace bench {

/** What the app sees of a chip while it runs. ChipView in Live.kt has the same layout. */
struct ChipView {
    int32_t said, state, pc, sp, lowestSp, resets, sreg, typed; int64_t cycles; double time; int32_t dataSize, eepromSize; char pad[8];
    uint8_t pins[kPins]; char ref[32]; char remarks[720]; uint8_t serial[8192]; uint8_t data[8704]; uint8_t eeprom[4096]; uint8_t rest[10752];
};
static_assert(sizeof(ChipView) == 32768 && offsetof(ChipView, pins) == 64 && offsetof(ChipView, serial) == 1024);
enum { OFF, RUNNING, SLEEPING, HALTED, AT_BREAK, IN_RESET };

class World {
public:
    void clear(bool keep);                               // before a new circuit; keep: the programs go on where they were
    /** spec: name=node words: vcc, gnd, avcc, aref, reset, and the pins as B5=node. "on=2.7" is the lowest supply. */
    void add(const std::string& ref, const std::string& info, double hz, const std::string& spec, const std::vector<uint8_t>& flash);
    void order(const std::string& ref, const std::string& what, const std::vector<uint8_t>& bytes);
    bool empty() const { return chips.empty(); }
    void before(double t, double* delta);                // ngspice is about to take a step
    int after(double t, double* delta, bool redo);       // it has solved it; 1 asks for that step again, with *delta
    bool held() const { for (auto& c : chips) if (c->avr->atBreak && !c->avr->goOn && c->on) return true; return false; }
    /** Pins that are not in the circuit, by the name of their net. */
    template <class F> void loose(F&& f) const { for (auto& c : chips) for (auto& p : c->pins) if (p.quiet) f(p.node, p.v0 - c->gnd_.v0); }
    void publish(char* memory, int slots, bool all);
    std::string said(size_t i) const { return i < chips.size() ? chips[i]->said : ""; } std::string remarks(size_t i) const { return i < chips.size() ? chips[i]->notes() : ""; } std::string refOf(size_t i) const { return i < chips.size() ? chips[i]->ref : ""; }

private:
    struct Pin { int id; std::string name, node; bool quiet; int at = -1; void *up = nullptr, *down = nullptr; double v0 = 0, v1 = 0; Drive want = Drive::Float, set = Drive::Float; double cross = -1; };
    struct Chip : AvrHost {
        World& w; std::string ref; std::unique_ptr<Avr> avr; std::vector<Pin> pins; std::array<int, kPins> index; std::string said; std::vector<std::string> remarks; double hz, least = 1.8; int typed = 0; int64_t saidAll = 0; std::string fresh;
        struct Rail { std::string node; int at = -1; double v0 = 0, v1 = 0; } vcc_, gnd_, avcc_, aref_, reset_; void* supply = nullptr; double supplyOhms = 0;
        bool on = false, inReset = false, begun = false, kept = false; std::vector<uint8_t> image;
        explicit Chip(World& w) : w(w) { index.fill(-1); }
        void drive(int pin, Drive d) override; double volts(int pin) override; double vcc() override; void sent(int usart, uint8_t b) override;
        double at(const Rail& r) const { return r.at < 0 ? 0 : r.v0 + (r.v1 - r.v0) * w.part(avr->time(avr->now)); }
        void begin(); void read(bool first); void accept(double t); void advance(double t); void apply(); void remark(const std::string& s); std::string notes() const;
    };
    friend struct Chip;
    double part(double t) const { return t2 <= t1 ? 1 : t <= t1 ? 0 : t >= t2 ? 1 : (t - t1) / (t2 - t1); }
    void begin(); void accept(double t); void apply();
    std::vector<std::unique_ptr<Chip>> chips, old; bool keeping = false, running = false, small = false; double t1 = 0, t2 = 0, edge = 0, first = 0, ran = 0, due = NONE; std::map<std::string, std::vector<uint8_t>> eeproms;
    static constexpr double NONE = 1e300;
};
}  // namespace bench
