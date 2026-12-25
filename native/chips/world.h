// The digital side of a circuit: microcontrollers and other digital parts, which live in exact time beside ngspice's steps.
//
// Every output is two resistors in the circuit, one to the supply and one to ground; a change of the pin changes their values.
// ngspice proposes a step and solves it. The parts then live through that time with the voltages in between. If one of them changes a pin on the way,
// ngspice is told to take the step again, up to exactly that moment, and goes on from there with the new resistors. So an edge is where the program made it, not at the next step.
//
// In a live run a wire that joins only such pins (a data line, say) need not be in the circuit. Its voltage follows from who drives it, and its edges go straight from part to part.
#pragma once
#include "avr.h"
#include "gadget.h"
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
/** The same for the other digital parts; PartView in Chips.kt. */
struct PartView { int32_t on, size; char ref[32]; char remarks[472]; uint8_t look[1536]; };
static_assert(sizeof(PartView) == 2048);
constexpr int kChipViews = 8, kPartViews = 32; constexpr size_t kViews = kChipViews * sizeof(ChipView) + kPartViews * sizeof(PartView);
enum { OFF, RUNNING, SLEEPING, HALTED, AT_BREAK, IN_RESET };

class World {
public:
    void clear(bool keep);                               // before a new circuit; keep: the programs go on where they were
    /** spec: name=node words: vcc, gnd, avcc, aref, reset, plus (where outputs get their high level, if not vcc), and the pins as B5=node or SDA=node. "on=2.7" is the lowest supply, "bears=5.5" the highest voltage on a pin, "pull=SDA,SCL:4700" are resistors on the part itself. */
    void add(const std::string& ref, const std::string& info, double hz, const std::string& spec, const std::vector<uint8_t>& flash);
    void add(const std::string& ref, const std::string& kind, const std::string& spec);
    void pull(const std::string& node, const std::string& rail, double ohms) { pulls[node] = {rail, ohms}; }   // a resistor from a wire that is not in the circuit to a supply
    void order(const std::string& ref, const std::string& what, const std::vector<uint8_t>& bytes);
    bool empty() const { return all.empty(); }
    void before(double t, double* delta);                // ngspice is about to take a step
    int after(double t, double* delta, bool redo);       // it has solved it; 1 asks for that step again, with *delta
    bool held() const { for (auto& m : all) if (m->held()) return true; return false; }
    /** Wires that are not in the circuit, by the name of their net. */
    template <class F> void loose(F&& f) const { for (auto& w : wires) f(w.node, w.volts); }
    void publish(char* memory, bool whole);
    std::string said(size_t i) { return i < all.size() ? all[i]->told() : ""; } std::string remarks(size_t i) const { return i < all.size() ? all[i]->notes() : ""; } std::string refOf(size_t i) const { return i < all.size() ? all[i]->ref : ""; }

private:
    struct Pin { int id; std::string name, node; bool quiet; int at = -1, wire = -1; void *up = nullptr, *down = nullptr; double v0 = 0, v1 = 0; Drive want = Drive::Float, set = Drive::Float; double cross = -1; double at_ = 0; double pulled = 0; double share = -1, ohms = 0; bool tune = false; };
    struct Rail { std::string node; int at = -1; double v0 = 0, v1 = 0; };
    /** Anything with pins that lives beside the circuit. */
    struct Member {
        World& w; std::string ref; std::vector<Pin> pins; std::array<int, kPins> index; std::vector<std::string> remarks; double least = 1.8, low = 0.43, high = 0.53, most = 6, tolerates = 6; bool on = false; const bool chip; void* supply = nullptr; double supplyOhms = 0;
        Rail vcc_, gnd_, plus_;
        Member(World& w, bool chip) : w(w), chip(chip) { index.fill(-1); } virtual ~Member() = default;
        double at(const Rail& r) const { return r.at < 0 ? 0 : r.v0 + (r.v1 - r.v0) * w.part(clock()); }
        const Rail& top() const { return plus_.at >= 0 ? plus_ : vcc_; }
        double voltsAt(int i) const { const Pin& p = pins[static_cast<size_t>(i)]; return p.wire >= 0 ? w.wires[static_cast<size_t>(p.wire)].volts : p.v0 + (p.v1 - p.v0) * w.part(clock()); }
        void push(int pin, Drive d, double t); void wire(const std::string& spec); void read(bool first); void apply(); void remark(const std::string& s) { for (auto& r : remarks) if (r == s) return; remarks.push_back(s); }
        void draw(double amps) { if (supply && supplyOhms != 5 / amps) bench_set(supply, supplyOhms = 5 / amps); }
        virtual std::vector<Rail*> rails() { return {&vcc_, &gnd_, &plus_}; } virtual bool rail(const std::string& k, const std::string& n);
        virtual void begin();
        virtual double clock() const = 0;                 // how far it has lived
        virtual bool listens(const Pin&) const { return on; } virtual bool levelOf(const Pin& p) const = 0;
        virtual void see(Pin& p, bool up, double t) = 0;  // the voltage crossed a threshold
        virtual double next() const { return NONE; }      // when it wants to do something by itself
        virtual bool run(double t) = 0;                   // false when it stopped before t
        virtual void accept(double t) = 0; virtual bool held() const { return false; } virtual std::string notes() const = 0; virtual std::string told() = 0;
    };
    struct Chip : Member, AvrHost {
        std::unique_ptr<Avr> avr; std::string said, fresh; double hz; int typed = 0; int64_t saidAll = 0; Rail avcc_, aref_, reset_; bool inReset = false, begun = false, kept = false; std::vector<uint8_t> image;
        explicit Chip(World& w) : Member(w, true) {}
        void drive(int pin, Drive d) override; double volts(int pin) override; double vcc() override { return at(avcc_.at >= 0 ? avcc_ : vcc_) - at(gnd_); } void sent(int usart, uint8_t b) override;
        std::vector<Rail*> rails() override { return {&vcc_, &gnd_, &plus_, &avcc_, &aref_, &reset_}; } bool rail(const std::string& k, const std::string& n) override;
        void begin() override; double clock() const override { return avr->time(avr->now); } bool listens(const Pin& p) const override { return on && p.id < 25 * 8; } bool levelOf(const Pin& p) const override { return avr->levelOf(p.id); }
        void see(Pin& p, bool up, double) override { avr->input(p.id, up); } bool run(double t) override; void accept(double t) override; bool held() const override { return avr->atBreak && !avr->goOn && on; } std::string notes() const override; std::string told() override { return said; }
    };
    struct Other : Member, GadgetHost {
        std::string kind; std::unique_ptr<Gadget> gadget; double now = 0; double ahead = 0; std::vector<char> seen; bool begun = false, kept = false;   // ahead: the time of a run begins at 0, that of the part goes on
        explicit Other(World& w) : Member(w, false) {}
        std::map<int, std::pair<double, double>> tuned; void tune(int pin, double t); void analog(int pin, double share, double ohms) override { tuned[pin] = {share, ohms}; tune(pin, now); }
        std::map<int, Drive> last; void drive(int pin, Drive d) override { last[pin] = d; push(pin, d, now); } double volts(int pin) override { const int i = index[static_cast<size_t>(pin)]; return i < 0 ? 0 : voltsAt(i) - at(gnd_); } bool level(int pin) override { return seen[static_cast<size_t>(pin)]; } double vcc() override { return vcc_.at < 0 ? 5 : at(vcc_) - at(gnd_); } void remark(const std::string& s) override { Member::remark(s); }
        void begin() override; double clock() const override { return now; } bool listens(const Pin& p) const override { return on && p.name[0] < 'Z'; } bool levelOf(const Pin& p) const override { return seen[static_cast<size_t>(p.id)]; }
        void see(Pin& p, bool up, double t) override; double next() const override { return on ? std::max(gadget->next() - ahead, now) : NONE; } bool run(double t) override; void accept(double t) override; std::string notes() const override; std::string told() override { const auto l = gadget->look(now + ahead); return std::string(l.begin(), l.end()); }
    };
    struct Wire { std::string node; std::vector<std::pair<Member*, int>> ends; Rail own; double pulled = 0; double volts = 0; };
    struct Crossing { double t; Member* member; Pin* pin; }; std::vector<Crossing> crossings; double nextEvent() const;
    void settle(int wire, double t); int wireOf(const std::string& node);
    double part(double t) const { return t2 <= t1 ? 1 : t <= t1 ? 0 : t >= t2 ? 1 : (t - t1) / (t2 - t1); }
    void begin(); void accept(double t); void apply(); void live(double t);
    std::vector<std::unique_ptr<Member>> all, old; std::vector<Wire> wires; std::map<std::string, std::pair<std::string, double>> pulls; int chips = 0; bool keeping = false, running = false, small = false, jumped = false; double t1 = 0, t2 = 0, edge = 0, first = 0, ran = 0, busy = -1, due = NONE, goal = 0; std::map<std::string, std::vector<uint8_t>> eeproms;
    static constexpr double NONE = kNever;
};
}  // namespace bench
