// The peripherals of the AVR, from the datasheets of the ATmega328P, ATmega2560, ATmega32A and ATtiny85.
#include "avr.h"
#include <algorithm>
#include <cmath>

namespace bench {
using std::to_string;

Avr::Avr(ChipInfo info, AvrHost& h, double f) : chip(std::move(info)), host(h), hz(f) {
    data.assign(65537, 0); eeprom.assign(chip.eeprom, 0xFF); flash.assign(chip.flash / 2, 0xFFFF); breaks.assign(chip.flash / 2, 0); flashMask = chip.flash / 2 - 1; pageBuffer.assign(chip.page / 2, 0xFFFF); when.fill(NEVER); taken.fill(-1); compare.fill(-1); pcint.fill(-1);
    hook(0x5F, R_SREG, W_SREG); hook(0x5D, R_SPL, W_SPL); hook(0x5E, R_SPH, W_SPH);
    for (int l = 0; l < 25; l++) { const std::string n(1, static_cast<char>('A' + l)); Port& p = ports[l]; p.pin = R("PIN" + n); p.ddr = R("DDR" + n); p.port = R("PORT" + n); hook(p.pin, R_PIN, W_PIN, l); hook(p.ddr, 0, W_DDR, l); hook(p.port, 0, W_PORT, l); }

    for (int i = 0; i < 6; i++) {
        const std::string n = to_string(i); Timer t; t.index = i; t.a = R({("TCCR" + n + "A").c_str(), ("TCCR" + n).c_str()}); if (t.a < 0) continue; t.b = R("TCCR" + n + "B"); t.wide = R("TCNT" + n + "L") >= 0; t.kind = t.b < 0 ? (chip.name == "attiny85" ? 3 : 2) : t.wide ? 1 : 0;
        t.tcnt = R("TCNT" + n); t.ocr[0] = R({("OCR" + n + "A").c_str(), ("OCR" + n).c_str()}); t.ocr[1] = R("OCR" + n + "B"); t.ocr[2] = t.kind == 3 ? -1 : R("OCR" + n + "C"); t.icr = t.kind == 3 ? R("OCR1C") : R("ICR" + n);
        t.tifr = R({("TIFR" + n).c_str(), "TIFR"}); t.timsk = R({("TIMSK" + n).c_str(), "TIMSK"}); t.tov = B("TOV" + n); t.toie = B("TOIE" + n); t.icf = t.kind == 3 ? -1 : B("ICF" + n); t.icie = B({("ICIE" + n).c_str(), ("TICIE" + n).c_str()});
        for (int k = 0; k < 3; k++) { const std::string x(1, static_cast<char>('A' + k)); if (t.ocr[k] < 0) continue; t.ocf[k] = B("OCF" + n + x); t.ocie[k] = B("OCIE" + n + x); t.oc[k] = P("OC" + n + x); if (k == 0) { if (t.ocf[0] < 0) t.ocf[0] = B("OCF" + n); if (t.ocie[0] < 0) t.ocie[0] = B("OCIE" + n); if (t.oc[0] < 0) t.oc[0] = P("OC" + n); } }
        t.clk = P("T" + n); t.icp = P("ICP" + n); t.max = t.wide ? 0xFFFF : 0xFF; const int u = static_cast<int>(timers.size());
        hook(t.a, 0, W_TCCR, u); hook(t.b, 0, W_TCCR, u); hook(t.tifr, R_TIFR, W_TIFR, u); hook(t.timsk, 0, W_TIMSK, u);
        if (t.wide) for (int r : {t.tcnt, t.ocr[0], t.ocr[1], t.ocr[2], t.icr}) { hook(r, R_TLOW, W_TLOW, u); if (r >= 0) hook(r + 1, R_THIGH, W_THIGH, u); }
        else { hook(t.tcnt, R_TCNT8, W_TCNT8, u); for (int r : t.ocr) hook(r, 0, W_OCR8, u); hook(t.icr, 0, W_OCR8, u); }
        const std::string v = "TIMER" + n + "_"; source({(v + "OVF").c_str()}, t.tifr, t.tov, t.timsk, t.toie); source({(v + "CAPT").c_str()}, t.tifr, t.icf, t.timsk, t.icie);
        source({(v + "COMPA").c_str(), (v + "COMP").c_str()}, t.tifr, t.ocf[0], t.timsk, t.ocie[0]); source({(v + "COMPB").c_str()}, t.tifr, t.ocf[1], t.timsk, t.ocie[1]); source({(v + "COMPC").c_str()}, t.tifr, t.ocf[2], t.timsk, t.ocie[2]);
        timers.push_back(t);
    }
    hook(R("GTCCR"), 0, W_GTCCR);
    for (auto n : {"USICR", "USISR", "USIDR"}) hook(R(n), 0, W_USI);

    adcsra = R("ADCSRA"); adcsrb = R("ADCSRB"); admux = R("ADMUX"); adcl = R("ADCL"); acsr = R("ACSR"); hook(adcsra, 0, W_ADCSRA); hook(acsr, R_ACSR, W_ACSR); hook(adcl, 0, W_RO); hook(adcl + 1, 0, W_RO); source({"ADC"}, adcsra, 4, adcsra, 3); source({"ANALOG_COMP", "ANA_COMP"}, acsr, 4, acsr, 3);
    for (int i = 0; i < 4; i++) { const std::string n = R("UDR0") >= 0 ? to_string(i) : ""; if (n.empty() && i) break; Usart u; u.udr = R("UDR" + n); if (u.udr < 0) continue; u.a = R("UCSR" + n + "A"); u.b = R("UCSR" + n + "B"); u.c = R("UCSR" + n + "C"); u.ubrrl = R("UBRR" + n + "L"); u.ubrrh = R("UBRR" + n + "H"); u.tx = P("TXD" + to_string(i)); u.rx = P("RXD" + to_string(i));
        // The ATmega32A keeps the high half of its rate behind the same address as its frame format; the top bit says which is meant.
        // Here the program sees one address for both; the baud half is kept where no program can reach.
        if (u.ubrrh == u.c) { u.ubrrh = 65536; hook(u.c, 0, W_UCSRC, i); } hook(u.udr, R_UDR, W_UDR, i); hook(u.a, 0, W_UCSRA, i); hook(u.b, 0, W_UCSRB, i);
        const std::string v = "USART" + n; source({(v + "_RX").c_str(), "USART_RX", "USART_RXC"}, u.a, 7, u.b, 7, true); source({(v + "_UDRE").c_str(), "USART_UDRE"}, u.a, 5, u.b, 5, true); source({(v + "_TX").c_str(), "USART_TX", "USART_TXC"}, u.a, 6, u.b, 6); usarts.push_back(u); }
    spcr = R("SPCR"); spsr = R("SPSR"); spdr = R("SPDR"); mosi = P("MOSI"); miso = P("MISO"); sck = P("SCK"); ss = P("SS"); hook(spcr, 0, W_SPCR); hook(spsr, R_SPSR, W_SPSR); hook(spdr, R_SPDR, W_SPDR); source({"SPI_STC"}, spsr, 7, spcr, 7);
    twbr = R("TWBR"); twsr = R("TWSR"); twar = R("TWAR"); twdr = R("TWDR"); twcr = R("TWCR"); twamr = R("TWAMR"); sda = P("SDA"); scl = P("SCL"); hook(twcr, 0, W_TWCR); hook(twsr, 0, W_TWSR); source({"TWI"}, twcr, 7, twcr, 0, true);
    eecr = R("EECR"); eedr = R("EEDR"); eearl = R("EEARL"); eearh = R("EEARH"); hook(eecr, 0, W_EECR); source({"EE_READY", "EE_RDY"}, eecr, 1, eecr, 3, true, 1);
    wdt = R({"WDTCSR", "WDTCR"}); mcusr = R({"MCUSR", "MCUCSR"}); hook(wdt, 0, W_WDT); if (chip.vec.count("WDT")) source({"WDT"}, wdt, 7, wdt, 6);
    extMask = R({"EIMSK", "GICR", "GIMSK"}); extFlag = R({"EIFR", "GIFR"}); extCtl = R({"EICRA", "MCUCR"}); extCtl2 = R("EICRB"); pcFlag = R({"PCIFR", "GIFR"}); pcCtl = R({"PCICR", "GIMSK"}); pcMask = {R({"PCMSK0", "PCMSK"}), R("PCMSK1"), R("PCMSK2")};
    hook(extFlag, 0, W_EXTFLAG); hook(pcFlag, 0, W_EXTFLAG); for (int r : {extMask, extCtl, extCtl2, pcCtl, pcMask[0], pcMask[1], pcMask[2]}) hook(r, 0, W_EXT);
    for (int i = 0; i < 8; i++) { const std::string n = to_string(i); if (P("INT" + n) < 0) continue; const bool single = chip.name == "atmega32a" && i == 2; exts.push_back({P("INT" + n), single ? mcusr : i > 3 ? extCtl2 : extCtl, single ? -1 : i % 4 * 2, B("INTF" + n), B("INT" + n)}); source({("INT" + n).c_str()}, extFlag, B("INTF" + n), extMask, B("INT" + n)); }
    for (int i = 0; i < 24; i++) if (int p = P("PCINT" + to_string(i)); p >= 0) pcint[p] = static_cast<int16_t>(i);
    for (int i = 0; i < 3; i++) source({("PCINT" + to_string(i)).c_str()}, pcFlag, B({("PCIF" + to_string(i)).c_str(), "PCIF"}), pcCtl, B({("PCIE" + to_string(i)).c_str(), "PCIE"}));
    smReg = R({"SMCR", "MCUCR"}); seBit = B("SE"); smBit = B("SM0"); spm = R({"SPMCSR", "SPMCR"}); source({"SPM_READY", "SPM_RDY"}, spm, 0, spm, 7, true, 2); clkpr = R("CLKPR"); hook(clkpr, 0, W_CLKPR); rampz = R("RAMPZ"); eind = R("EIND");
    if (R({"SFIOR", "MCUCR"}) == R("MCUCR")) hook(R("MCUCR"), 0, W_EXT);
    auto trig = [&](int i, const char* reg, const char* reg2, const char* b, const char* b2) { const int r = R({reg, reg2}), k = B({b, b2}); trigger[i] = r >= 0 && k >= 0 ? r * 8 + k : -1; };
    trigger[1] = acsr * 8 + 4; trig(2, "EIFR", "GIFR", "INTF0", "INTF0"); trig(3, "TIFR0", "TIFR", "OCF0A", "OCF0"); trig(4, "TIFR0", "TIFR", "TOV0", "TOV0"); trig(5, "TIFR1", "TIFR", "OCF1B", "OCF1B"); trig(6, "TIFR1", "TIFR", "TOV1", "TOV1"); trig(7, "TIFR1", "TIFR", "ICF1", "ICF1");
    if (chip.name == "attiny85") { trig(5, "TIFR", "TIFR", "OCF0B", "OCF0B"); trig(6, "GIFR", "GIFR", "PCIF", "PCIF"); trigger[7] = -1; }
    reset(1);
}

void Avr::reset(uint8_t cause) {
    const uint8_t was = mcusr >= 0 ? data[mcusr] & 0x0F : 0; std::fill(data.begin() + 32, data.begin() + chip.ramStart, static_cast<uint8_t>(0)); when.fill(NEVER); nextEvent = NEVER; resets++;
    pc = 0; sreg = 0; sp = static_cast<uint16_t>(chip.name == "atmega32a" ? 0 : chip.ramStart + chip.ramSize - 1); sleeping = deep = halted = false; irqCheck = true; irqWait = false; atBreak = false; trouble.clear();
    data[mcusr] = static_cast<uint8_t>(was | cause); if (twsr >= 0) { data[twsr] = 0xF8; data[twdr] = 0xFF; data[twar] = 0xFE; } tw = 0; twStatus = 0xF8; twMaster = twSlave = twWait = twRestart = false; adcPhase = 0; adcFirst = true; spiBit = -1; spiRead = false; eeArmed = wdArmed = clkArmed = 0;
    if (clockDiv != 1) { baseTime = time(cycles); baseCycle = cycles; clockDiv = 1; }
    for (auto& u : usarts) { data[u.a] = 0x20; if (u.c >= 0) data[u.c] = 0x06; data[u.ubrrh] = 0; u.got.clear(); u.typed.clear(); u.shifting = u.waiting = u.fromHost = false; u.rxBit = -1; }
    for (auto& t : timers) { t.count = 0; t.down = false; t.last = cycles; for (int i = 0; i < 3; i++) t.live[i] = t.want[i] = 0, t.out[i] = false; t.icrv = 0; if (t.kind == 3) { data[t.icr] = 0xFF; t.icrv = 0xFF; } timerMode(t); }
    if (cause & 8) data[wdt] |= 8;   // after a reset by the watchdog it stays on until the program has cleared WDRF
    taken.fill(-1); for (int p = 0; p < 25 * 8; p++) if (ports[p / 8].pin >= 0) refresh(p); wdRestart();
}

void Avr::rest() {
    sleeping = true; irqCheck = true; const int m = data[smReg] >> smBit & (smReg == R("SMCR") || chip.name == "atmega32a" ? 7 : 3); if (m == 1 && data[adcsra] & 0x80 && adcPhase == 0) adcStart(); if (m < 2 || m == 7 || deep) return;   // idle, and noise reduction while converting, keep the clocks
    for (auto& t : timers) timerSync(t, cycles); deep = true; restSince = cycles; for (int e = 0; e < E_COUNT; e++) { kept[e] = NEVER; if (e == E_WDT || e == E_EE || e == E_TWI) continue; kept[e] = when[e] == NEVER ? NEVER : when[e] - std::min(cycles, when[e]); when[e] = NEVER; } at(E_WDT, when[E_WDT]);
}
void Avr::wake() {
    sleeping = false; if (!deep) return; deep = false; const uint64_t gone = cycles - restSince; prescale0 += gone; for (auto& t : timers) t.last += gone;
    for (int e = 0; e < E_COUNT; e++) if (kept[e] != NEVER) when[e] = cycles + kept[e]; at(E_WDT, when[E_WDT]);
}

void Avr::service() {
    const uint64_t c = cycles; const int e = static_cast<int>(std::min_element(when.begin(), when.end()) - when.begin()); now = when[static_cast<size_t>(e)]; when[static_cast<size_t>(e)] = NEVER; {
        if (e < 6) { for (auto& t : timers) if (t.index == e) { timerSync(t, c); timerPlan(t); } }
        else if (e == E_ADC) adcEvent(); else if (e < E_RX) txEvent(e - E_TX); else if (e < E_SPI) rxEvent(e - E_RX); else if (e == E_SPI) spiEvent(); else if (e == E_TWI) twEvent(); else if (e == E_EE) { data[eecr] &= ~2; irqCheck = true; } else wdEvent(); }
    at(E_WDT, when[E_WDT]); now = c;
}

// ---- Pins ----
void Avr::refresh(int pin) {
    if (pin < 0) return; const Port& p = ports[pin / 8]; if (p.pin < 0) return; const int b = pin % 8; const bool out = data[p.ddr] >> b & 1, set = data[p.port] >> b & 1; Drive d; const int t = taken[pin];
    if (t == 0 || t == 1) d = t ? Drive::High : Drive::Low; else if (t == 2) d = Drive::Float; else if (t == 3 || !out) d = set ? Drive::PullUp : Drive::Float; else if (t > 3) d = t == 5 ? Drive::High : Drive::Low; else d = (compare[pin] >= 0 ? compare[pin] == 1 : set) ? Drive::High : Drive::Low;
    if (d != drives[pin]) { drives[pin] = d; host.drive(pin, d); settle(pin); }
}
void Avr::settle(int pin) { const bool v = drives[pin] == Drive::High || (drives[pin] != Drive::Low && level[pin]); if (v != eff[pin]) { eff[pin] = v; react(pin, v); } }
void Avr::input(int pin, bool high) { level[pin] = high; settle(pin); }
uint8_t Avr::pinRead(uint16_t a) { const int p = unit[a] * 8; uint8_t v = 0; for (int b = 0; b < 8; b++) v |= static_cast<uint8_t>(eff[p + b] << b); return v; }
void Avr::react(int pin, bool high) {
    for (auto& x : exts) if (x.pin == pin) { const int m = x.shift < 0 ? 2 + (data[x.ctl] >> 6 & 1) : data[x.ctl] >> x.shift & 3; if (m == 1 || (m == 2 && !high) || (m == 3 && high)) raise(extFlag, x.flagBit); else if (m == 0) irqCheck = true; }
    if (const int i = pcint[pin]; i >= 0 && pcMask[i / 8] >= 0 && data[pcMask[i / 8]] >> (i % 8) & 1) raise(pcFlag, B({("PCIF" + to_string(i / 8)).c_str(), "PCIF"}));
    for (auto& t : timers) {
        if (t.clk == pin && t.ext && high == (t.ext == 2)) { timerAdvance(t, 1, cycles); }
        if (t.icp == pin && t.icf >= 0 && t.topFrom != 1 && high == static_cast<bool>(data[t.b] & 0x40)) { timerSync(t, cycles); t.icrv = t.count; raise(t.tifr, t.icf); }
    }
    for (size_t i = 0; i < usarts.size(); i++) if (auto& u = usarts[i]; u.rx == pin && !high && u.rxBit < 0 && enabled(u, 4)) { u.rxBit = 0; u.rxShift = 0; at(E_RX + static_cast<int>(i), now + bitTime(u) / 2); }
    if (spcr >= 0 && (pin == sck || pin == ss)) spiSlave(pin, high);
    if (twcr >= 0 && (pin == sda || pin == scl) && data[twcr] & 4) twInput(pin, high);
}

// ---- Registers ----
uint8_t Avr::ioRead(uint16_t a) {
    const int u = unit[a];
    switch (hookRead[a]) {
        case R_PIN: return pinRead(a);
        case R_SREG: return sreg; case R_SPL: return sp & 255; case R_SPH: return sp >> 8;
        case R_TIFR: for (auto& t : timers) if (t.tifr == a) timerSync(t, cycles); return data[a];
        case R_TCNT8: timerSync(timers[u], cycles); return static_cast<uint8_t>(timers[u].count);
        case R_TLOW: { Timer& t = timers[u]; uint32_t v = 0; if (a == t.tcnt) { timerSync(t, cycles); v = t.count; } else if (a == t.icr) v = t.icrv; else { for (int i = 0; i < 3; i++) if (a == t.ocr[i]) v = t.want[i]; return static_cast<uint8_t>(v); } t.temp = static_cast<uint8_t>(v >> 8); return static_cast<uint8_t>(v); }
        case R_THIGH: { Timer& t = timers[u]; for (int i = 0; i < 3; i++) if (a == t.ocr[i] + 1) return static_cast<uint8_t>(t.want[i] >> 8); return t.temp; }
        case R_UDR: { Usart& s = usarts[u]; uint8_t v = 0; if (!s.got.empty()) { v = static_cast<uint8_t>(s.got.front()); s.got.pop_front(); } data[s.a] = static_cast<uint8_t>((data[s.a] & ~0x98) | (s.got.empty() ? 0 : 0x80 | (s.got.front() >> 9 & 1) << 4)); data[s.b] = static_cast<uint8_t>((data[s.b] & ~2) | (s.got.empty() ? 0 : (s.got.front() >> 8 & 1) << 1)); usartKick(u); return v; }
        case R_SPSR: spiRead = data[a] >> 7; return data[a];
        case R_SPDR: if (spiRead) data[spsr] &= 0x3F; return spiBuffer;
        case R_ACSR: { analog(); return static_cast<uint8_t>((data[a] & ~0x20) | compOut << 5); }
        default: return data[a];
    }
}
void Avr::ioWrite(uint16_t a, uint8_t v) {
    now = cycles; const int u = unit[a]; const uint8_t was = data[a];
    switch (hookWrite[a]) {
        case W_PIN: ioWrite(static_cast<uint16_t>(ports[u].port), data[ports[u].port] ^ v); return;
        case W_PORT: case W_DDR: data[a] = v; for (int b = 0, c = was ^ v; c; b++, c >>= 1) if (c & 1) refresh(u * 8 + b); return;
        case W_SREG: if (v & 0x80 && !(sreg & 0x80)) irqCheck = irqWait = true; sreg = v; return;
        case W_SPL: sp = static_cast<uint16_t>((sp & 0xFF00) | v); return; case W_SPH: sp = static_cast<uint16_t>((sp & 255) | v << 8); lowestSp = 0xFFFF; return;
        case W_TIFR: for (auto& t : timers) if (t.tifr == a) timerSync(t, cycles); data[a] &= ~v; return;
        case W_TIMSK: for (auto& t : timers) if (t.timsk == a) timerSync(t, cycles); data[a] = v; irqCheck = true; for (auto& t : timers) if (t.timsk == a) timerPlan(t); return;
        case W_TCCR: { Timer& t = timers[u]; timerSync(t, cycles); data[a] = v;
            // "Force compare" acts at once, as if the counter had matched.
            if (t.shape == 0 && ((t.kind == 0 && a == t.b) || (t.kind == 2))) { if (v & 0x80) timerOut(t, 0, -1); if (t.kind == 0 && v & 0x40) timerOut(t, 1, -1); data[a] &= t.kind == 2 ? 0x7F : 0x3F; } timerMode(t); return; }
        case W_GTCCR: { data[a] = v & 0x80 ? v : v & 0xFC & ~0x80; if (v & 3) { for (auto& t : timers) timerSync(t, cycles); prescale0 = cycles; for (auto& t : timers) t.last = cycles, timerPlan(t); } for (auto& t : timers) if (t.kind == 3) { timerSync(t, cycles); timerMode(t); } return; }
        case W_TCNT8: { Timer& t = timers[u]; timerSync(t, cycles); t.count = v; timerPlan(t); return; }
        case W_OCR8: { Timer& t = timers[u]; timerSync(t, cycles); data[a] = v; if (a == t.icr) t.icrv = v; for (int i = 0; i < 3; i++) if (a == t.ocr[i]) { t.want[i] = v; if (!t.buffered) t.live[i] = v; } if (!t.buffered || t.kind == 3) timerMode(t); else timerPlan(t); return; }
        case W_THIGH: timers[u].temp = v; return;
        case W_TLOW: { Timer& t = timers[u]; timerSync(t, cycles); const uint32_t w = static_cast<uint32_t>(t.temp) << 8 | v; if (a == t.tcnt) t.count = w; else if (a == t.icr) t.icrv = w; else for (int i = 0; i < 3; i++) if (a == t.ocr[i]) { t.want[i] = w; if (!t.buffered) t.live[i] = w; } if (t.topFrom == 1) t.top = t.icrv; else if (t.topFrom == 3 && !t.buffered) t.top = t.live[0]; timerPlan(t); return; }
        case W_ADCSRA: { data[a] = static_cast<uint8_t>((v & 0xEF) | (was & ~v & 0x10)); irqCheck = true; if (!(v & 0x80)) { adcPhase = 0; adcFirst = true; data[a] &= 0xBF; at(E_ADC, NEVER); } else if (v & 0x40) { if (adcPhase == 0) adcStart(); } else if (adcPhase) data[a] |= 0x40; return; }
        case W_ACSR: data[a] = static_cast<uint8_t>((v & 0xCF) | (was & ~v & 0x10)); irqCheck = true; analog(); return;
        case W_UDR: { Usart& s = usarts[u]; if (!enabled(s, 3)) return; const auto w = static_cast<uint16_t>(v | (data[s.b] & 1) << 8); if (!s.shifting) { s.next = w; usartLoad(u); } else if (!s.waiting) { s.next = w; s.waiting = true; data[s.a] &= ~0x20; } return; }
        case W_UCSRA: data[a] = static_cast<uint8_t>((v & 0x03) | (was & 0xBC) | (was & ~v & 0x40)); return;
        case W_UCSRB: { data[a] = static_cast<uint8_t>((v & ~2) | (was & 2)); Usart& s = usarts[u]; irqCheck = true; if (v & 8) { if (!s.shifting) take(s.tx, 1); } else if (!s.shifting) take(s.tx, -1); if (v & 16) { if (!(was & 16) && s.rx >= 0) take(s.rx, 3); usartKick(u); } else { take(s.rx, -1); s.got.clear(); s.typed.clear(); s.rxBit = -1; s.fromHost = false; data[s.a] &= 0x63; at(E_RX + u, NEVER); } return; }
        case W_UCSRC: if (v & 0x80) data[a] = v & 0x7F; else data[usarts[u].ubrrh] = v; return;
        case W_SPCR: data[a] = v; irqCheck = true; spiPins(); return;
        case W_SPSR: data[a] = static_cast<uint8_t>((was & 0xC0) | (v & 1)); return;
        case W_SPDR: if (spiRead) data[spsr] &= 0x3F; spiStart(v); return;
        case W_TWCR: twWrite(v); return;
        case W_TWSR: data[a] = static_cast<uint8_t>((was & 0xF8) | (v & 3)); return;
        case W_EECR: { uint8_t n = static_cast<uint8_t>((v & 0x38) | (was & 2)); const auto ad = static_cast<uint32_t>(data[eearl] | (eearh >= 0 ? data[eearh] : 0) << 8) & (chip.eeprom - 1); if (v & 4) { n |= 4; eeArmed = cycles + 4; }
            if (v & 2 && !(was & 2) && was & 4 && cycles <= eeArmed + 2) { n = static_cast<uint8_t>((n | 2) & ~4); const int m = v >> 4 & 3; eeprom[ad] = m == 1 ? 0xFF : m == 2 ? eeprom[ad] & data[eedr] : data[eedr]; at(E_EE, cycles + static_cast<uint64_t>(hz / clockDiv * (m ? 0.0018 : 0.0034))); cycles += 2; }
            if (v & 1 && !(was & 2)) { data[eedr] = eeprom[ad]; cycles += 4; } data[a] = n; irqCheck = true; return; }
        case W_WDT: { const bool open = cycles <= wdArmed; if ((v & 0x18) == 0x18) wdArmed = cycles + 4; uint8_t n = was; if (chip.vec.count("WDT")) n = static_cast<uint8_t>((n & 0xBF) | (v & 0x40)); if (v & 0x80 && chip.vec.count("WDT")) n &= 0x7F; if (open) n = static_cast<uint8_t>((n & 0xD0) | (v & 0x2F)); else n |= v & 8; if (data[mcusr] & 8) n |= 8; const bool same = n == data[a]; data[a] = n; irqCheck = true; if (!same) wdRestart(); return; }
        case W_EXTFLAG: data[a] &= ~v; return;
        case W_EXT: data[a] = v; irqCheck = true; return;
        case W_CLKPR: if (v == 0x80) { clkArmed = cycles + 4; return; } if (cycles <= clkArmed && !(v & 0x80)) { data[a] = v & 15; for (auto& t : timers) timerSync(t, cycles); baseTime = time(cycles); baseCycle = cycles; clockDiv = 1 << std::min(v & 15, 8); wdRestart(); } return;
        case W_RO: return;
        case W_USI: data[a] = v; remark("The serial interface of this chip (USI) is not simulated"); return;
        default: data[a] = v;
    }
}

// ---- Timers ----
void Avr::timerMode(Timer& t) {
    const uint8_t a = data[t.a], b = t.b >= 0 ? data[t.b] : 0; static const uint16_t std5[] = {0, 1, 8, 64, 256, 1024, 0, 0}, fine[] = {0, 1, 8, 32, 64, 128, 256, 1024}; int cs = 0; const int shape = t.shape; t.topFrom = -1; t.loadAtBottom = true; t.top = t.max; t.com[0] = a >> 6; t.com[1] = a >> 4 & 3; t.com[2] = t.ocr[2] >= 0 ? a >> 2 & 3 : 0; bool toggles = false;
    if (t.kind == 0) { cs = b & 7; const int m = (a & 3) | (b >> 1 & 4); t.shape = m & 1 ? (m & 2 ? 1 : 2) : 0; if (m == 2 || m == 5 || m == 7) t.topFrom = 3; toggles = m > 4; t.loadAtBottom = t.shape == 1; }
    else if (t.kind == 1) { cs = b & 7; const int m = (a & 3) | (b >> 1 & 12); static const uint8_t shapes[] = {0, 2, 2, 2, 0, 1, 1, 1, 2, 2, 2, 2, 0, 0, 1, 1}; t.shape = shapes[m]; t.topFrom = m == 4 || m == 9 || m == 11 || m == 15 ? 3 : m == 8 || m == 10 || m == 12 || m == 14 ? 1 : -1; if (t.topFrom < 0 && t.shape) t.top = m % 4 == 1 ? 0xFF : m % 4 == 2 ? 0x1FF : 0x3FF; toggles = m == 9 || m == 11 || m > 13; t.loadAtBottom = t.shape == 1 || m == 8 || m == 9; }
    else if (t.kind == 2) { cs = a & 7; const int m = (a >> 6 & 1) | (a >> 2 & 2); t.shape = m == 1 ? 2 : m == 3 ? 1 : 0; t.loadAtBottom = m == 3; if (m == 2) t.topFrom = 3; t.com[0] = a >> 4 & 3; t.com[1] = 0; }
    else { const uint8_t g = data[R("GTCCR")]; t.div = a & 15 ? 1u << ((a & 15) - 1) : 0; const bool pwm = a & 0x40 || g & 0x40; t.shape = pwm ? 1 : 0; if (pwm || a & 0x80) t.topFrom = 1; t.com[0] = a >> 4 & 3; t.com[1] = g >> 4 & 3; if (pwm) for (int i = 0; i < 2; i++) if (t.com[i] == 1) t.com[i] = 2; }
    if (t.kind != 3) { const bool two = t.index == 2 && t.kind != 1; t.div = two ? fine[cs] : std5[cs]; t.ext = !two && cs > 5 ? cs - 5 : 0; }
    if (t.shape && t.kind != 3) for (int i = 0; i < 3; i++) if (t.com[i] == 1 && !(toggles && i == 0)) t.com[i] = 0;
    t.buffered = t.shape != 0; if (!t.buffered || shape != t.shape) for (int i = 0; i < 3; i++) t.live[i] = t.want[i];
    if (t.shape != 2) t.down = false; if (t.topFrom == 3) t.top = t.live[0]; else if (t.topFrom == 1) t.top = t.icrv; t.last = cycles; timerPins(); timerPlan(t);
}
void Avr::timerPins() {
    std::array<int8_t, kPins> to; to.fill(-1); for (auto& t : timers) for (int i = 0; i < 3; i++) if (t.com[i] && t.oc[i] >= 0) to[t.oc[i]] = t.out[i]; for (auto& t : timers) for (int p : t.oc) if (p >= 0 && compare[p] != to[p]) { compare[p] = to[p]; refresh(p); }
}
/** 0 clears, 1 sets, 2 turns over; -1 does what a match does in the plain modes. */
void Avr::timerOut(Timer& t, int i, int how) {
    if (how < 0) how = t.com[i] == 1 ? 2 : t.com[i] == 2 ? 0 : t.com[i] == 3 ? 1 : -1; if (how < 0) return; const bool v = how == 2 ? !t.out[i] : how == 1; t.out[i] = v; if (t.com[i] && t.oc[i] >= 0 && compare[t.oc[i]] != v) { compare[t.oc[i]] = v; refresh(t.oc[i]); }
}
/** Steps until the counter has left the next count where something happens. */
uint32_t Avr::timerAhead(const Timer& t) const {
    uint32_t best = t.down ? t.count : t.count <= t.top ? t.top - t.count : t.max - t.count; if (t.shape == 2 && !t.down && t.count >= t.top) best = 0;
    for (int i = 0; i < 3; i++) if (t.ocr[i] >= 0) { const uint32_t d = t.down ? t.count - t.live[i] : t.live[i] - t.count; if (d < best) best = d; }
    return best + 1;
}
void Avr::timerLeave(Timer& t) {
    const uint32_t c = t.count; auto flag = [&](int b) { if (b >= 0) raise(t.tifr, b); };
    if (t.shape == 2) {
        if (!t.down && c >= t.top) { t.down = true; if (t.topFrom == 1) flag(t.icf); if (!t.loadAtBottom) timerLoad(t); } else if (t.down && c == 0) { t.down = false; flag(t.tov); if (t.loadAtBottom) timerLoad(t); }
        for (int i = 0; i < 3; i++) if (t.ocr[i] >= 0 && t.live[i] == c) { flag(t.ocf[i]); if (t.com[i]) timerOut(t, i, t.com[i] == 1 ? 2 : (t.com[i] == 2) == t.down); }
        if (t.top == 0) t.count = 0; else t.count = t.down ? (c ? c - 1 : 0) : c + 1; return;
    }
    for (int i = 0; i < 3; i++) if (t.ocr[i] >= 0 && t.live[i] == c) { flag(t.ocf[i]); timerOut(t, i, -1); }
    if (c == t.top || c == t.max) {
        t.count = 0; if (c == t.top && t.topFrom == 1) flag(t.icf); if (t.shape == 1 || c == t.max) flag(t.tov);
        if (t.shape == 1) { timerLoad(t); for (int i = 0; i < 3; i++) if (t.com[i] > 1) timerOut(t, i, t.com[i] == 2); }
    } else t.count = c + 1;
}
void Avr::timerAdvance(Timer& t, uint64_t ticks, uint64_t base) {
    const uint64_t keep = now;
    for (uint64_t done = 0; done < ticks;) { const uint64_t n = timerAhead(t); if (done + n > ticks) { const auto k = static_cast<uint32_t>(ticks - done); t.count = t.down ? t.count - k : t.count + k; break; }
        const auto k = static_cast<uint32_t>(n - 1); t.count = t.down ? t.count - k : t.count + k; done += n; if (t.div) now = base + done * t.div; timerLeave(t); }
    now = keep;
}
void Avr::timerSync(Timer& t, uint64_t c) {
    if (!t.div || c <= t.last || deep) { if (!deep && c > t.last) t.last = c; return; }
    const uint64_t a = (t.last - std::min(prescale0, t.last)) / t.div, b = (c - std::min(prescale0, c)) / t.div; const uint64_t base = prescale0 + a * t.div; t.last = c; if (b > a) timerAdvance(t, b - a, base);
}
void Avr::timerPlan(Timer& t) {
    bool need = t.div != 0; if (need) { need = data[t.timsk] >> t.toie & 1; for (int i = 0; i < 3; i++) need |= t.com[i] != 0 || (t.ocie[i] >= 0 && data[t.timsk] >> t.ocie[i] & 1); need |= (t.icie >= 0 && data[t.timsk] >> t.icie & 1) || (data[adcsra] & 0xA0) == 0xA0; }
    if (!need) { at(t.index, NEVER); return; }
    at(t.index, prescale0 + ((cycles - std::min(prescale0, cycles)) / t.div + timerAhead(t)) * t.div);
}

// ---- Converter and comparator ----
double Avr::reference() {
    const int m = data[admux]; if (chip.name == "attiny85") { const int r = (m >> 6) | (m >> 2 & 4); return r == 1 ? host.volts(P("AIN0")) : r == 2 ? 1.1 : r > 5 ? 2.56 : host.vcc(); }
    const int r = m >> 6; return r == 0 ? host.volts(kAref) : r == 1 ? host.vcc() : r == 2 ? 1.1 : chip.name == "atmega328p" ? 1.1 : 2.56;
}
double Avr::channel(int m) {
    const bool big = chip.name == "atmega2560", tiny = chip.name == "attiny85"; int n = -1;
    if (chip.name == "atmega328p") { if (m == 14) return 1.1; if (m == 15) return 0; if (m == 8) return 0.314; if (m < 8) n = m; } else if (tiny) { if (m == 12) return 1.1; if (m == 13) return 0; if (m == 15) return 0.3; if (m < 4) n = m; } else { if ((m & 31) == 30) return big ? 1.1 : 1.22; if ((m & 31) == 31) return 0; if (m < 8) n = m; else if (big && m >= 32 && m < 40) n = m - 24; }
    if (n < 0) { remark("The converter is used with two inputs (differential). That is not simulated and reads 0"); return 0; }
    const int p = P("ADC" + to_string(n)); return p < 0 ? 0 : host.volts(p);
}
void Avr::adcStart() {
    const int d = std::max(2, 1 << (data[adcsra] & 7)); adcPhase = 1; data[adcsra] |= 0x40; adcMux = static_cast<uint8_t>(data[admux] & (chip.name == "atmega328p" || chip.name == "attiny85" ? 15 : 31)); if (chip.name == "atmega2560" && data[adcsrb] & 8) adcMux |= 32; at(E_ADC, now + static_cast<uint64_t>(d) * (adcFirst ? 27 : 3) / 2);
}
void Avr::adcEvent() {
    const int d = std::max(2, 1 << (data[adcsra] & 7)); if (adcPhase == 1) { adcVolts = channel(adcMux); adcPhase = 2; at(E_ADC, now + static_cast<uint64_t>(d) * 23 / 2); return; }
    const double ref = reference(); int v = ref > 0.01 ? static_cast<int>(std::floor(adcVolts / ref * 1024)) : 1023; v = std::clamp(v, 0, 1023); if (data[admux] & 0x20) v <<= 6; data[adcl] = static_cast<uint8_t>(v); data[adcl + 1] = static_cast<uint8_t>(v >> 8); adcPhase = 0; adcFirst = false; data[adcsra] &= 0xBF; data[adcsra] |= 0x10; irqCheck = true;
    const int src = adcsrb >= 0 ? data[adcsrb] & 7 : data[R("SFIOR")] >> 5; if (data[adcsra] & 0x20 && src == 0) adcStart();
}
void Avr::analog() {
    if (acsr < 0 || data[acsr] & 0x80) return; const double p = data[acsr] & 0x40 ? 1.1 : host.volts(P("AIN0")), n = (adcsrb >= 0 && data[adcsrb] & 0x40 && !(data[adcsra] & 0x80)) ? channel(data[admux] & 7) : host.volts(P("AIN1")); const bool o = p > n; if (o == compOut) return; compOut = o; const int m = data[acsr] & 3; if (m == 0 || (m == 2 && !o) || (m == 3 && o)) raise(acsr, 4);
}

// ---- Serial port ----
uint64_t Avr::bitTime(const Usart& u) const { return (static_cast<uint64_t>(data[u.ubrrl] | (data[u.ubrrh] & 15) << 8) + 1) * (data[u.a] & 2 ? 8 : 16); }
int Avr::dataBits(const Usart& u) const { return data[u.b] & 4 ? 9 : 5 + (data[u.c] >> 1 & 3); }
void Avr::usartLoad(int i) {
    Usart& u = usarts[i]; const int n = dataBits(u); uint16_t v = static_cast<uint16_t>(u.next & ((1 << n) - 1)); int bits = n; if (const int p = data[u.c] >> 4 & 3; p > 1) { int o = p & 1; for (int k = 0; k < n; k++) o ^= v >> k & 1; v |= static_cast<uint16_t>(o << n); bits++; }
    u.shift = static_cast<uint16_t>(v | 3 << bits); u.bits = bits + (data[u.c] & 8 ? 2 : 1); u.shifting = true; u.waiting = false; data[u.a] = static_cast<uint8_t>((data[u.a] | 0x20) & ~0x40); irqCheck = true; take(u.tx, 0); at(E_TX + i, now + bitTime(u)); sending[i] = static_cast<uint8_t>(u.next);
}
void Avr::txEvent(int i) {
    Usart& u = usarts[i]; if (u.bits > 0) { u.bits--; take(u.tx, u.shift & 1); u.shift >>= 1; at(E_TX + i, now + bitTime(u)); return; }
    host.sent(i, sending[i]); if (u.waiting) { usartLoad(i); return; } u.shifting = false; if (!enabled(u, 3)) take(u.tx, -1); raise(u.a, 6);
}
void Avr::rxDone(int i, uint16_t v, bool frame) {
    Usart& u = usarts[i]; if (u.got.size() >= 2) data[u.a] |= 8; else u.got.push_back(static_cast<uint16_t>(v | frame << 9)); data[u.a] = static_cast<uint8_t>((data[u.a] & ~0x10) | 0x80 | (u.got.front() >> 9 & 1) << 4); data[u.b] = static_cast<uint8_t>((data[u.b] & ~2) | (u.got.front() >> 8 & 1) << 1); irqCheck = true;
}
void Avr::rxEvent(int i) {
    Usart& u = usarts[i]; if (u.fromHost) { u.fromHost = false; rxDone(i, u.hostByte, false); usartKick(i); return; } if (u.rxBit < 0) return;
    const bool v = seen(u.rx); const int n = dataBits(u), p = data[u.c] >> 5 & 1; if (u.rxBit == 0 && v) { u.rxBit = -1; return; }   // a disturbance, not a start bit
    if (u.rxBit > 0 && u.rxBit <= n) u.rxShift |= static_cast<uint16_t>(v << (u.rxBit - 1)); if (u.rxBit == n + p + 1) { u.rxBit = -1; rxDone(i, u.rxShift, !v); usartKick(i); return; }
    u.rxBit++; at(E_RX + i, now + bitTime(u));
}
/** Text typed in the serial monitor comes in at the speed that the program has set. */
void Avr::usartKick(int i) { Usart& u = usarts[i]; if (!enabled(u, 4)) { u.typed.clear(); return; } if (u.typed.empty() || u.fromHost || u.rxBit >= 0 || u.got.size() > 1) return; u.hostByte = u.typed.front(); u.typed.pop_front(); u.fromHost = true; at(E_RX + i, now + bitTime(u) * 10); }

// ---- SPI ----
uint64_t Avr::spiHalf() const { static const uint8_t h[] = {2, 8, 32, 64}; return h[data[spcr] & 3] >> (data[spsr] & 1); }
void Avr::spiPins() {
    const uint8_t c = data[spcr]; if (!(c & 0x40)) { spiBit = -1; for (int p : {sck, mosi, miso}) take(p, -1); return; }
    if (c & 0x10) { if (spiBit < 0) { take(sck, c & 8 ? 5 : 4); take(mosi, 5); } take(miso, 3); if (!(data[ports[ss / 8].ddr] >> (ss % 8) & 1) && !seen(ss)) { data[spcr] &= ~0x10; data[spsr] |= 0x80; irqCheck = true; spiPins(); } } else { take(sck, 3); take(mosi, 3); take(miso, seen(ss) ? 3 : 4 + (spiShift >> (c & 0x20 ? 0 : 7) & 1)); }
}
void Avr::spiStart(uint8_t v) {
    const uint8_t c = data[spcr]; if (!(c & 0x40)) { return; } if (!(c & 0x10)) { spiShift = v; spiBit = 0; spiPins(); return; } spiPins(); if (!(data[spcr] & 0x10)) return;
    if (spiBit >= 0) { data[spsr] |= 0x40; return; } spiShift = v; spiIn = 0; spiBit = 0; if (!(c & 4)) take(mosi, 4 + (v >> (c & 0x20 ? 0 : 7) & 1)); at(E_SPI, now + spiHalf());
}
void Avr::spiEvent() {
    // Edge 0 is the first change of the clock. With CPHA 0 the receiver looks at even edges, with CPHA 1 at odd ones.
    const uint8_t c = data[spcr]; const bool low = c & 0x20, idle = c & 8, late = c & 4; const int e = spiBit++; if (e == 16) { spiBit = -1; spiBuffer = spiIn; data[spsr] |= 0x80; irqCheck = true; return; }
    take(sck, 4 + ((e & 1) == 0 ? !idle : idle)); const int k = e / 2; if ((e & 1) == late) spiIn |= static_cast<uint8_t>(seen(miso) << (low ? k : 7 - k)); else { const int n = late ? k : k + 1; if (n < 8) take(mosi, 4 + (spiShift >> (low ? n : 7 - n) & 1)); }
    if (e == 15) spiBit = 16; at(E_SPI, now + (e == 15 ? 1 : spiHalf()));
}
void Avr::spiSlave(int pin, bool high) {
    const uint8_t c = data[spcr]; if (!(c & 0x40)) return; if (c & 0x10) { if (pin == ss) spiPins(); return; } if (pin == ss) { spiBit = 0; spiIn = 0; spiPins(); return; } if (seen(ss)) return;
    const bool low = c & 0x20, lead = high != static_cast<bool>(c & 8), late = c & 4; if (spiBit < 0) spiBit = 0; const int k = spiBit;
    if (lead != late) { spiIn |= static_cast<uint8_t>(seen(mosi) << (low ? k : 7 - k)); if (++spiBit == 8) { spiBuffer = spiIn; spiIn = 0; spiShift = spiBuffer; spiBit = 0; data[spsr] |= 0x80; irqCheck = true; } }
    else take(miso, 4 + (spiShift >> (low ? k : 7 - k) & 1));
}

// ---- I2C (TWI) ----
void Avr::twInt(uint8_t s) { twStatus = s; data[twsr] = static_cast<uint8_t>((data[twsr] & 3) | s); data[twcr] |= 0x80; irqCheck = true; }
void Avr::twGo(int s, int p, uint64_t wait) { tw = s; twPhase = p; at(E_TWI, now + wait); }
void Avr::twWrite(uint8_t v) {
    const uint8_t was = data[twcr]; data[twcr] = static_cast<uint8_t>((v & 0x75) | (v & 0x80 ? 0 : was & 0x80)); irqCheck = true; if (!(v & 4)) { take(sda, -1); take(scl, -1); tw = 0; twMaster = twSlave = false; at(E_TWI, NEVER); return; }
    if (!(was & 4)) { twSda(true); twScl(true); tw = 0; twStatus = 0xF8; } if (!(v & 0x80)) return;
    const uint8_t s = twStatus; if (v & 0x10) { if (twMaster) { twStop = v & 0x20; twGo(3, 0, 1); return; } data[twcr] &= ~0x10; twSlave = false; twSda(true); twScl(true); if (tw != 1) tw = 0; twStatus = 0xF8; if (!(v & 0x20)) return; }
    if (v & 0x20) { if (twMaster) { twRestart = true; twGo(1, 2, 1); } else if (tw != 1) { twSda(true); twScl(true); twRestart = false; twGo(1, 0, 2); } return; }
    if (twMaster) { twBit = 0; if (s == 0x40 || s == 0x50) { twSend = false; twAck = v & 0x40; twShift = 0; twGo(2, 0, 1); } else if (s == 0x08 || s == 0x10 || s == 0x18 || s == 0x28 || s == 0x20 || s == 0x30) { twSend = true; twAddress = s < 0x18; twShift = data[twdr]; twGo(2, 0, 1); } return; }
    if (s == 0xA8 || s == 0xB0 || s == 0xB8) { twSend = true; twBit = 0; twRose = false; twShift = data[twdr]; tw = 6; twSda(twShift >> 7); twScl(true); }
    else if (s == 0x60 || s == 0x70 || s == 0x80 || s == 0x90) { twSend = false; twBit = 0; twRose = false; twShift = 0; twAddress = false; tw = 6; twSda(true); twScl(true); }
    else { if (tw == 6 && !twAddress) tw = 0; twSda(true); twScl(true); }
}
void Avr::twEvent() {
    const uint64_t half = twHalf(), hold = half / 4;
    if (tw == 1) switch (twPhase) {
        case 0: if (!seen(sda) || !seen(scl) || (twBusy && !twRestart)) { at(E_TWI, now + half); return; } twMaster = true; twSda(false); twGo(1, 1, half); return;
        case 1: twScl(false); tw = 4; twInt(twRestart ? 0x10 : 0x08); twRestart = false; return;
        case 2: twSda(true); twGo(1, 3, half); return;
        default: twScl(true); if (seen(scl)) twGo(1, 0, half); else { twWait = true; twPhase = 0; } return; }
    if (tw == 2) switch (twPhase) {
        case 0: twSda(twSend ? twBit == 8 || twShift >> (7 - twBit) & 1 : twBit < 8 || !twAck); twGo(2, 1, half - hold); return;
        case 1: twScl(true); if (seen(scl)) twGo(2, 2, half); else { twWait = true; twPhase = 2; } return;
        default: { const bool in = seen(sda); if (twSend && twBit < 8 && !in && twShift >> (7 - twBit) & 1) { twMaster = false; twSda(true); twScl(true); tw = 0; twInt(0x38); return; }
            if (!twSend && twBit < 8) twShift = static_cast<uint8_t>(twShift << 1 | in); twScl(false); if (++twBit < 9) { twGo(2, 0, hold); return; } tw = 4;
            if (twSend) twInt(twAddress ? (data[twdr] & 1 ? (in ? 0x48 : 0x40) : (in ? 0x20 : 0x18)) : in ? 0x30 : 0x28); else { data[twdr] = twShift; twInt(twAck ? 0x50 : 0x58); } return; } }
    if (tw == 3) switch (twPhase) {
        case 0: twSda(false); twGo(3, 1, half); return;
        case 1: twScl(true); if (seen(scl)) twGo(3, 2, half); else { twWait = true; twPhase = 2; } return;
        default: twMaster = false; tw = 0; twSda(true); data[twcr] &= ~0x10; twStatus = 0xF8; if (twStop) { twRestart = false; twGo(1, 0, half); } return; }
}
void Avr::twInput(int pin, bool high) {
    if (pin == scl && high && twWait) { twWait = false; at(E_TWI, now + twHalf()); }
    const bool ours = twMaster || tw == 1; const uint8_t c = data[twcr];
    if (pin == sda && seen(scl)) { if (!high) { twBusy = true; if (ours) return; if (twSlave && !(c & 0x80)) { twSlave = false; twInt(0xA0); } if (c & 0x40) { tw = 6; twAddress = true; twSend = false; twBit = 0; twShift = 0; twRose = false; } }
        else { twBusy = false; if (ours) return; if (twSlave && tw == 6 && !twAddress && !(c & 0x80)) { twSlave = false; tw = 0; twInt(0xA0); } else if (tw == 6) tw = 0; } return; }
    if (pin != scl || ours) return; if (tw != 6) return;
    if (high) { twRose = true; if (twBit < 8) { if (!twSend) twShift = static_cast<uint8_t>(twShift << 1 | seen(sda)); } else if (twSend) twAck = !seen(sda); return; }
    if (c & 0x80 && !twRose) { twScl(false); return; } if (!twRose) return; twRose = false; twBit++;
    if (twBit < 8) { if (twSend) twSda(twShift >> (7 - twBit) & 1); return; }
    if (twBit == 8) { if (twSend) { twSda(true); return; }
        if (twAddress) { const uint8_t mask = twamr >= 0 ? data[twamr] | 1 : 1; const bool mine = ((twShift ^ data[twar]) & ~mask & 0xFF) == 0; twGeneral = !mine && twShift == 0 && data[twar] & 1; if (!mine && !twGeneral) { tw = 0; twSda(true); return; } twAck = true; } else twAck = c & 0x40;
        twSda(!twAck); return; }
    twSda(true); twScl(false); twBit = 0;
    if (twSend) { tw = 4; if (twAck) twInt(c & 0x40 ? 0xB8 : 0xC8); else { twSlave = false; twInt(0xC0); } return; }
    data[twdr] = twShift; if (twAddress) { twAddress = false; twSlave = !(twShift & 1); tw = 4; twInt(twShift & 1 ? 0xA8 : twGeneral ? 0x70 : 0x60); } else { tw = 4; if (!twAck) twSlave = false; twInt(static_cast<uint8_t>((twAck ? 0x80 : 0x88) + (twGeneral ? 0x10 : 0))); }
}

// ---- Watchdog ----
void Avr::wdRestart() {
    const uint8_t v = data[wdt]; const bool on = v & 8 || (chip.vec.count("WDT") && v & 0x40); const int n = (v & 7) | (chip.vec.count("WDT") ? v >> 2 & 8 : 0);
    at(E_WDT, on ? cycles + static_cast<uint64_t>(hz / clockDiv * 0.016 * (1 << std::min(n, 9))) : NEVER);
}
void Avr::wdEvent() { const uint8_t v = data[wdt]; if (chip.vec.count("WDT") && v & 0x40) { data[wdt] |= 0x80; irqCheck = true; wdRestart(); } else { reset(8); } }
}  // namespace bench
