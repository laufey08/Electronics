// Runs one program on the simulated chip and prints what it says on its serial port. run_one chipfile program.bin milliseconds [typed text]
#include "../avr.h"
#include <cstdio>
#include <cstdlib>
#include <fstream>
#include <memory>
#include <sstream>
using namespace bench;
static std::string file(const std::string& p) { std::ifstream f(p, std::ios::binary); std::stringstream s; s << f.rdbuf(); return s.str(); }
struct Host : AvrHost { bool done = false; std::string tail; Avr* tiny = nullptr; void drive(int p, Drive) override { if (tiny && p == 12) sent(0, tiny->peek(0x31)); } double volts(int) override { return 2.5; } double vcc() override { return 5; } void sent(int, uint8_t b) override { putchar(b); tail += static_cast<char>(b); if (tail.size() > 4) tail.erase(0, 1); if (tail == "end\n") done = true; } };
int main(int, char** a) {
    Host h; Avr c(ChipInfo::parse(file(a[1])), h, 16e6); if (c.chip.name == "attiny85") h.tiny = &c; const std::string b = file(a[2]); c.load(std::vector<uint8_t>(b.begin(), b.end())); const double ms = atof(a[3]);
    for (double t = 1; t <= ms && !h.done && !c.halted; t++) { c.run(static_cast<uint64_t>(t * 16000)); if (a[4]) while (*a[4] && t > 20) c.receive(0, static_cast<uint8_t>(*a[4]++)); }
    if (c.halted) printf("\nhalted at %x: %s\n", c.pc * 2, c.trouble.c_str()); if (!h.done) printf("\nno end\n"); fprintf(stderr, "%llu cycles, stack down to %x\n", static_cast<unsigned long long>(c.cycles), c.lowestSp); return h.done ? 0 : 1;
}
