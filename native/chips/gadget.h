// Digital parts that are not processors: displays, sensors, clocks, memories. Each one is a small machine that sees the edges on its pins,
// answers with the timing of its datasheet, and can be asked what it shows. Written for BENCH from the datasheets.
#pragma once
#include "avr.h"
#include <cmath>
#include <cstdlib>
#include <functional>
#include <map>
#include <memory>

namespace bench {
constexpr double kNever = 1e300;
struct GadgetHost { virtual ~GadgetHost() = default; virtual void drive(int pin, Drive d) = 0; /** A voltage: this share of the supply, behind so many ohms. Only for pins whose name begins with Z. */ virtual void analog(int pin, double share, double ohms) = 0; virtual double volts(int pin) = 0; virtual bool level(int pin) = 0; virtual double vcc() = 0; virtual void remark(const std::string& s) = 0; };

class Gadget {
public:
    virtual ~Gadget() = default;
    GadgetHost* host = nullptr; std::string ref; std::vector<std::string> pins;   // digital pins in capitals, analog inputs in small letters
    double least = 2.7, most = 5.5, tolerates = 5.5, low = 0.4, high = 0.6;       // supply it works with, highest voltage on a pin, thresholds as parts of the supply
    int pin(const std::string& n) const { for (size_t i = 0; i < pins.size(); i++) if (pins[i] == n) return static_cast<int>(i); return -1; }
    void power(bool on, double t) { queue.clear(); when = kNever; if (on) started(t); else stopped(); }
    void change(int p, bool up, double t) { edge(p, up, t); }
    double next() const { double n = when; for (auto& q : queue) n = std::min(n, q.t); return n; }
    void run(double t) { for (size_t i = 0; i < queue.size();) if (queue[i].t <= t) { const Later q = queue[i]; queue.erase(queue.begin() + static_cast<long>(i)); host->drive(q.pin, q.d); } else i++; if (when <= t) { const double w = when; when = kNever; act(w); } }
    virtual void set(const std::string& key, const std::string& text, double t) { (void) t; value[key] = text; }
    virtual double amps() const { return 1e-3; }
    virtual std::vector<uint8_t> look(double t) { (void) t; return {}; }          // what there is to see; the app knows the layout of each kind
protected:
    virtual void started(double t) { (void) t; } virtual void stopped() {}
    virtual void edge(int p, bool up, double t) { (void) p; (void) up; (void) t; }
    virtual void act(double t) { (void) t; }
    struct Later { double t; int pin; Drive d; }; std::vector<Later> queue; double when = kNever; std::map<std::string, std::string> value;
    void later(double t, int p, Drive d) { queue.push_back({t, p, d}); }
    double num(const char* k, double other = 0) const { auto f = value.find(k); return f == value.end() || f->second.empty() ? other : atof(f->second.c_str()); }
};
std::unique_ptr<Gadget> makeGadget(const std::string& kind);
}  // namespace bench
