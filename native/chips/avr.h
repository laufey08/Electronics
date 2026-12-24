// A simulated AVR microcontroller. Written for BENCH from the AVR instruction set manual and the chips' datasheets.
// It knows nothing of the circuit around it: it tells a host which pins it drives, and is told what the pins see.
#pragma once
#include <array>
#include <cstdint>
#include <deque>
#include <string>
#include <unordered_map>
#include <vector>

namespace bench {

/** How a pin acts on its wire. */
enum class Drive : uint8_t { Float, PullUp, Low, High };

/** What the text files in firmware/src/main/resources/chips say about a chip. */
struct ChipInfo {
    std::string name; uint32_t flash = 0, ramStart = 0, ramSize = 0, eeprom = 0, page = 0; int vectorSize = 4, vectors = 1, pcBytes = 2; bool mul = true;
    std::unordered_map<std::string, int> reg, vec, bit, pin;
    static ChipInfo parse(const std::string& text);
    static int pinId(const std::string& s) { return (s[0] - 'A') * 8 + (s[1] - '0'); }   // B5 is 13; Z0 is AREF, Z6 and Z7 are inputs of the converter only
};
constexpr int kPins = 26 * 8, kAref = 25 * 8;

struct AvrHost {
    virtual ~AvrHost() = default;
    virtual void drive(int pin, Drive d) = 0;
    virtual double volts(int pin) = 0;
    virtual double vcc() = 0;
    virtual void sent(int /*usart*/, uint8_t /*byte*/) {}
};

class Avr {
public:
    Avr(ChipInfo info, AvrHost& host, double hz);
    void load(const std::vector<uint8_t>& image);        // the flash, from address 0
    void reset(uint8_t cause = 1);                        // bits of MCUSR: 1 power, 2 pin, 4 brown-out, 8 watchdog
    void run(uint64_t until);                             // until that cycle, or until stop
    void input(int pin, bool high);                       // the voltage of a pin crossed a threshold
    void analog();                                        // voltages have moved: look at the comparator
    void receive(int usart, uint8_t b) { if (usart < static_cast<int>(usarts.size())) { usarts[usart].typed.push_back(b); usartKick(usart); } }
    Drive driveOf(int pin) const { return drives[pin]; }
    bool levelOf(int pin) const { return level[pin]; }
    bool deepSleep() const { return deep; }
    double time(uint64_t c) const { return baseTime + static_cast<double>(static_cast<int64_t>(c - baseCycle)) / (hz / clockDiv); }
    uint64_t cycleAt(double t) const { const double c = (t - baseTime) * hz / clockDiv; return c <= 0 ? baseCycle : baseCycle + static_cast<uint64_t>(c + 1e-6); }
    void restartClock(double t) { baseTime = t; baseCycle = cycles; }
    uint8_t peek(uint32_t a) { return a < 0x200 && hookRead[a] == R_PIN ? pinRead(a) : a == 0x5F ? sreg : a == 0x5D ? sp & 255 : a == 0x5E ? sp >> 8 : data[a & 0xFFFF]; }

    const ChipInfo chip; AvrHost& host; const double hz;
    uint64_t cycles = 0, now = 0;                         // now: when the pin change that is being reported happened
    bool goOn = false;                                    // leave the place where a breakpoint stopped it
    bool stop = false;                                    // the host wants run() to come back at once
    bool halted = false; std::string trouble;             // an illegal instruction, or BREAK
    bool sleeping = false; uint32_t pc = 0; uint16_t sp = 0; uint8_t sreg = 0;
    std::vector<uint8_t> data, eeprom; std::vector<uint16_t> flash; std::vector<uint8_t> breaks; bool anyBreak = false, atBreak = false;
    std::vector<std::string> remarks;                     // things the program uses that are not simulated
    uint16_t lowestSp = 0xFFFF; int resets = 0;

private:
    enum { R_NONE, R_PIN, R_SREG, R_SPL, R_SPH, R_TIFR, R_TLOW, R_THIGH, R_TCNT8, R_OCR8, R_UDR, R_UCSRA, R_SPSR, R_SPDR, R_TWCR, R_ACSR, R_EECR, R_TWSR };
    enum { W_NONE, W_PORT, W_DDR, W_PIN, W_SREG, W_SPL, W_SPH, W_TIFR, W_TIMSK, W_TCCR, W_TLOW, W_THIGH, W_TCNT8, W_OCR8, W_GTCCR, W_ADCSRA, W_ADC, W_UDR, W_UCSRA, W_UCSRB, W_UCSRC, W_UBRR, W_SPCR, W_SPSR, W_SPDR,
        W_TWCR, W_TWSR, W_TWDR, W_EECR, W_WDT, W_EXTFLAG, W_EXT, W_ACSR, W_SPM, W_CLKPR, W_RO, W_USI, W_FLAGS };
    enum { E_T0 = 0, E_ADC = 6, E_TX = 7, E_RX = 11, E_SPI = 15, E_TWI = 16, E_EE = 17, E_WDT = 18, E_COUNT = 19 };
    static constexpr uint64_t NEVER = ~0ull;
    std::array<uint8_t, 0x200> hookRead{}, hookWrite{}, unit{};   // unit: which port, timer or usart a register belongs to
    std::array<uint64_t, E_COUNT> when; uint64_t nextEvent = NEVER;
    void at(int e, uint64_t c) { when[e] = c; nextEvent = NEVER; for (auto w : when) if (w < nextEvent) nextEvent = w; }
    int R(const std::string& n) const { auto f = chip.reg.find(n); return f == chip.reg.end() ? -1 : f->second; }
    int R(std::initializer_list<const char*> l) const { for (auto n : l) if (int r = R(n); r >= 0) return r; return -1; }
    int B(const std::string& n) const { auto f = chip.bit.find(n); return f == chip.bit.end() ? -1 : f->second; }
    int B(std::initializer_list<const char*> l) const { for (auto n : l) if (int r = B(n); r >= 0) return r; return -1; }
    int P(const std::string& n) const { auto f = chip.pin.find(n); return f == chip.pin.end() ? -1 : f->second; }
    void hook(int r, int rd, int wr, int u = 0) { if (r < 0) return; if (rd) hookRead[r] = rd; if (wr) hookWrite[r] = wr; unit[r] = u; }
    uint8_t ioRead(uint16_t a); void ioWrite(uint16_t a, uint8_t v);
    uint8_t rd(uint16_t a) { return a < 0x200 && hookRead[a] ? ioRead(a) : data[a]; }
    void wr(uint16_t a, uint8_t v) { if (a < 0x200 && hookWrite[a]) ioWrite(a, v); else data[a] = v; }
    void push(uint8_t v) { data[sp--] = v; if (sp < lowestSp) lowestSp = sp; }
    uint8_t pop() { return data[++sp]; }
    void pushPc() { push(pc & 255); push(pc >> 8 & 255); if (chip.pcBytes == 3) push(pc >> 16); }
    void popPc() { pc = 0; if (chip.pcBytes == 3) pc = static_cast<uint32_t>(pop()) << 16; pc |= static_cast<uint32_t>(pop()) << 8; pc |= pop(); }
    void step(); void service(); void rest(); void wake(); uint64_t restSince = 0; bool deep = false; std::array<uint64_t, 24> kept{}; void remark(const std::string& s) { for (auto& r : remarks) if (r == s) return; remarks.push_back(s); }

    // Interrupts, in order of priority.
    struct Source { int vec, flagReg, flagBit, enReg, enBit; bool keep; int kind; };   // keep: the flag stays until its cause is gone
    std::vector<Source> sources; bool irqCheck = true, irqWait = false;
    void source(std::initializer_list<const char*> vecs, int fr, int fb, int er, int eb, bool keep = false, int kind = 0);
    bool interrupt(); void raise(int reg, int bit);
    int trigger[8]{};                                      // sources of the converter: register * 8 + bit

    // Ports. A peripheral may take over a pin.
    struct Port { int pin = -1, ddr = -1, port = -1; }; std::array<Port, 26> ports{};
    std::array<bool, kPins> level{}, eff{}; std::array<Drive, kPins> drives{}; std::array<int8_t, kPins> taken{};   // taken: -1 no; 0, 1 driven low or high; 2 let go; 3 let go with pull-up as set; 4, 5 low or high if the pin is an output
    std::array<int8_t, kPins> compare{};                   // output of a timer: -1 not connected
    uint8_t pinRead(uint16_t a); void refresh(int pin); void take(int pin, int how) { if (pin >= 0 && taken[pin] != how) { taken[pin] = static_cast<int8_t>(how); refresh(pin); } }
    bool seen(int pin) const { return pin >= 0 && eff[pin]; } void settle(int pin); void react(int pin, bool high);

    struct Timer {
        int kind = 0, index = 0, base = 0; bool wide = false; int a = -1, b = -1, tcnt = -1, ocr[3] = {-1, -1, -1}, icr = -1, tifr = -1, timsk = -1, tov = -1, ocf[3] = {-1, -1, -1}, icf = -1, toie = -1, ocie[3] = {-1, -1, -1}, icie = -1, oc[3] = {-1, -1, -1}, clk = -1, icp = -1, units = 0;
        uint32_t div = 0; int ext = 0; uint32_t top = 255, max = 255; int shape = 0; int topFrom = -1; bool loadAtBottom = true, buffered = false; int com[3] = {0, 0, 0};   // shape: 0 counts up, 1 fast PWM, 2 up and down
        uint32_t count = 0; bool down = false; bool out[3] = {false, false, false}; uint32_t live[3] = {0, 0, 0}, want[3] = {0, 0, 0}, icrv = 0; uint8_t temp = 0; uint64_t last = 0;
    };
    std::vector<Timer> timers; uint64_t prescale0 = 0;
    void timerSync(Timer& t, uint64_t c); void timerAdvance(Timer& t, uint64_t ticks, uint64_t base); void timerLeave(Timer& t); void timerMode(Timer& t); void timerPlan(Timer& t); uint32_t timerAhead(const Timer& t) const; void timerOut(Timer& t, int i, int how); void timerPins();
    void timerLoad(Timer& t) { for (int i = 0; i < 3; i++) t.live[i] = t.want[i]; if (t.topFrom == 3) t.top = t.live[0]; }

    // Converter and comparator.
    int adcsra, adcsrb, admux, adcl, acsr; int adcPhase = 0; bool adcFirst = true; uint8_t adcMux = 0; double adcVolts = 0; bool compOut = false;
    void adcStart(); void adcEvent(); double channel(int mux); double reference();

    struct Usart { int a = -1, b = -1, c = -1, ubrrl = -1, ubrrh = -1, udr = -1, tx = -1, rx = -1; std::deque<uint8_t> typed; std::deque<uint16_t> got; bool shifting = false, waiting = false; uint16_t next = 0, shift = 0; int bits = 0, rxBit = -1; uint16_t rxShift = 0; bool fromHost = false; uint8_t hostByte = 0; };
    std::vector<Usart> usarts; uint8_t sending[4]{};
    uint64_t bitTime(const Usart& u) const; int dataBits(const Usart& u) const; bool enabled(const Usart& u, int bit) const { return data[u.b] >> bit & 1; }
    void usartKick(int i); void usartLoad(int i); void txEvent(int i); void rxEvent(int i); void rxDone(int i, uint16_t v, bool frame);

    int spcr, spsr, spdr, mosi, miso, sck, ss; int spiBit = -1; uint8_t spiShift = 0, spiIn = 0, spiBuffer = 0; bool spiRead = false;
    void spiStart(uint8_t v); void spiEvent(); void spiSlave(int pin, bool high); void spiPins(); uint64_t spiHalf() const;

    int twbr, twsr, twar, twdr, twcr, twamr, sda, scl; int tw = 0, twBit = 0; uint8_t twStatus = 0xF8; bool twAddress = false, twGeneral = false, twRose = false, twWait = false; bool twSend = false, twAck = false, twMaster = false, twBusy = false, twRestart = false, twSlave = false, twStop = false; uint8_t twShift = 0; int twPhase = 0;   // tw: 0 idle, 1 start, 2 byte, 3 stop, 4 waiting for the program, 5 slave listening, 6 slave byte
    uint64_t twHalf() const { return 8 + static_cast<uint64_t>(data[twbr]) * (1 << 2 * (data[twsr] & 3)); }
    void twGo(int state, int phase, uint64_t wait); void twEvent(); void twInt(uint8_t status); void twWrite(uint8_t v); void twInput(int pin, bool high); void twSda(bool high) { take(sda, high ? 3 : 0); } void twScl(bool high) { take(scl, high ? 3 : 0); }

    int eecr, eedr, eearl, eearh; uint64_t eeArmed = 0; int wdt, mcusr; uint64_t wdArmed = 0; void wdRestart(); void wdEvent();
    int extMask, extFlag, extCtl, extCtl2, pcCtl, pcFlag; std::array<int, 3> pcMask{}; struct Ext { int pin, ctl, shift, flagBit, enBit; }; std::vector<Ext> exts; std::array<int16_t, kPins> pcint{};
    int smReg, seBit, smBit, spm, clkpr, rampz, eind; uint64_t clkArmed = 0; std::vector<uint16_t> pageBuffer; uint8_t clockShift = 0; double clockDiv = 1, baseTime = 0; uint64_t baseCycle = 0; uint32_t flashMask;
};
}  // namespace bench
