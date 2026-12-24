// The functions of the Arduino world, written for BENCH.
#pragma once
#include <avr/io.h>
#include <avr/interrupt.h>
#include <avr/pgmspace.h>
#include <util/delay.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <math.h>
#include <ctype.h>
#define HIGH 1
#define LOW 0
#define INPUT 0
#define OUTPUT 1
#define INPUT_PULLUP 2
#define CHANGE 1
#define FALLING 2
#define RISING 3
#define LSBFIRST 0
#define MSBFIRST 1
#define DEC 10
#define HEX 16
#define OCT 8
#define BIN 2
#define PI 3.1415926535897932384626433832795
#define HALF_PI 1.5707963267948966192313216916398
#define TWO_PI 6.283185307179586476925286766559
#define DEG_TO_RAD 0.017453292519943295769236907684886
#define RAD_TO_DEG 57.295779513082320876798154814105
#define EULER 2.718281828459045235360287471352
#define NUM_DIGITAL_PINS __pin_count
#define NUM_ANALOG_INPUTS __analog_count
#define NOT_A_PIN 0
#define NOT_ON_TIMER 0
#define NOT_AN_INTERRUPT -1
typedef bool boolean; typedef uint8_t byte; typedef unsigned int word;
#define min(a, b) ((a) < (b) ? (a) : (b))
#define max(a, b) ((a) > (b) ? (a) : (b))
#define abs(x) ((x) > 0 ? (x) : -(x))
#define constrain(x, low, high) ((x) < (low) ? (low) : ((x) > (high) ? (high) : (x)))
#undef round
#define round(x) ((x) >= 0 ? (long)((x) + 0.5) : (long)((x) - 0.5))
#define radians(deg) ((deg) * DEG_TO_RAD)
#define degrees(rad) ((rad) * RAD_TO_DEG)
#define sq(x) ((x) * (x))
#define lowByte(w) ((uint8_t)((w) & 0xff))
#define highByte(w) ((uint8_t)((w) >> 8))
#define bit(b) (1UL << (b))
#define bitRead(v, b) (((v) >> (b)) & 0x01)
#define bitSet(v, b) ((v) |= (1UL << (b)))
#define bitClear(v, b) ((v) &= ~(1UL << (b)))
#define bitToggle(v, b) ((v) ^= (1UL << (b)))
#define bitWrite(v, b, x) ((x) ? bitSet(v, b) : bitClear(v, b))
#define interrupts() sei()
#define noInterrupts() cli()
#define clockCyclesPerMicrosecond() (F_CPU / 1000000L)
#define clockCyclesToMicroseconds(a) ((a) / clockCyclesPerMicrosecond())
#define microsecondsToClockCycles(a) ((a) * clockCyclesPerMicrosecond())
#define F(text) ((const __FlashStringHelper*)PSTR(text))
class __FlashStringHelper;
#define __LIBRARY_ISR2(v, tag, owner) void v##_##tag() __attribute__((signal, needs(owner))); void v##_##tag()
#define __LIBRARY_ISR(v, tag, owner) __LIBRARY_ISR2(v, tag, owner)

// Pins. The tables come from the description of the chip: the address of PINx (DDRx and PORTx follow it), and the bit.
const uint16_t __ports[] PROGMEM = {__pin_ports}; const uint8_t __masks[] PROGMEM = {__pin_masks}; const uint8_t __timers[] PROGMEM = {__pin_timers};
#define digitalPinToPort(p) (p)
#define portInputRegister(p) ((volatile uint8_t*)pgm_read_word(__ports + (p)))
#define portModeRegister(p) (portInputRegister(p) + 1)
#define portOutputRegister(p) (portInputRegister(p) + 2)
#define digitalPinToBitMask(p) pgm_read_byte(__masks + (p))
#define digitalPinToTimer(p) pgm_read_byte(__timers + (p))
#define digitalPinHasPWM(p) (digitalPinToTimer(p) != 0)
#define analogInputToDigitalPin(p) ((p) < __analog_count ? (p) + A0 : -1)
// For each timer output: the register that joins it to its pin, the bit there (with bit 0 set for a timer of 16 bits), and the register of the width.
struct __Pwm { uint16_t control; uint8_t bit; uint16_t width; };
#define __OUT(c, b, w) {(uint16_t)&c, 1 << b, (uint16_t)&w}
#define __OUT16(c, b, w) {(uint16_t)&c, 1 << b | 1, (uint16_t)&w}
const __Pwm __pwms[] PROGMEM = {
#if defined(OCR0)
    __OUT(TCCR0, COM01, OCR0), {0, 0, 0}, {0, 0, 0}, {0, 0, 0}, __OUT16(TCCR1A, COM1A1, OCR1A), __OUT16(TCCR1A, COM1B1, OCR1B), {0, 0, 0}, {0, 0, 0}, __OUT(TCCR2, COM21, OCR2)
#elif defined(TCCR1)
    __OUT(TCCR0A, COM0A1, OCR0A), __OUT(TCCR0A, COM0B1, OCR0B), {0, 0, 0}, {0, 0, 0}, __OUT(TCCR1, COM1A1, OCR1A), __OUT(GTCCR, COM1B1, OCR1B)
#else
    __OUT(TCCR0A, COM0A1, OCR0A), __OUT(TCCR0A, COM0B1, OCR0B), {0, 0, 0}, {0, 0, 0}, __OUT16(TCCR1A, COM1A1, OCR1A), __OUT16(TCCR1A, COM1B1, OCR1B), {0, 0, 0}, {0, 0, 0}, __OUT(TCCR2A, COM2A1, OCR2A), __OUT(TCCR2A, COM2B1, OCR2B)
#ifdef TCCR5A
    , {0, 0, 0}, {0, 0, 0}, __OUT16(TCCR3A, COM3A1, OCR3A), __OUT16(TCCR3A, COM3B1, OCR3B), __OUT16(TCCR3A, COM3C1, OCR3C), {0, 0, 0}, __OUT16(TCCR4A, COM4A1, OCR4A), __OUT16(TCCR4A, COM4B1, OCR4B), __OUT16(TCCR4A, COM4C1, OCR4C), {0, 0, 0}, __OUT16(TCCR5A, COM5A1, OCR5A), __OUT16(TCCR5A, COM5B1, OCR5B), __OUT16(TCCR5A, COM5C1, OCR5C)
#endif
#endif
};
void pinMode(uint8_t pin, uint8_t mode) {
    if (pin >= __pin_count) return; uint8_t m = digitalPinToBitMask(pin); volatile uint8_t* p = portInputRegister(pin); uint8_t s = SREG; cli();
    if (mode == OUTPUT) p[1] |= m; else { p[1] &= ~m; if (mode == INPUT_PULLUP) p[2] |= m; else p[2] &= ~m; }
    SREG = s;
}
void __pwm_off(uint8_t timer) { const __Pwm* t = __pwms + (timer - 1); volatile uint8_t* c = (volatile uint8_t*)pgm_read_word(&t->control); uint8_t b = pgm_read_byte(&t->bit) & 0xFE; uint8_t s = SREG; cli(); *c &= ~b; SREG = s; }
void digitalWrite(uint8_t pin, uint8_t value) {
    if (pin >= __pin_count) return; uint8_t t = digitalPinToTimer(pin); if (t) __pwm_off(t); uint8_t m = digitalPinToBitMask(pin); volatile uint8_t* p = portOutputRegister(pin); uint8_t s = SREG; cli();
    if (value) *p |= m; else *p &= ~m; SREG = s;
}
int digitalRead(uint8_t pin) { if (pin >= __pin_count) return LOW; uint8_t t = digitalPinToTimer(pin); if (t) __pwm_off(t); return *portInputRegister(pin) & digitalPinToBitMask(pin) ? HIGH : LOW; }
void analogWrite(uint8_t pin, int value) {
    pinMode(pin, OUTPUT); uint8_t t = pin < __pin_count ? digitalPinToTimer(pin) : 0; if (value <= 0) { digitalWrite(pin, LOW); return; } if (value >= 255) { digitalWrite(pin, HIGH); return; }
    if (!t) { digitalWrite(pin, value < 128 ? LOW : HIGH); return; }
    const __Pwm* p = __pwms + (t - 1); uint8_t b = pgm_read_byte(&p->bit); uint16_t w = pgm_read_word(&p->width); volatile uint8_t* c = (volatile uint8_t*)pgm_read_word(&p->control); uint8_t s = SREG; cli();
    if (b & 1) *(volatile uint16_t*)w = value; else *(volatile uint8_t*)w = value; *c |= b & 0xFE; SREG = s;
}
// The voltage a full reading stands for.
#if defined(__AVR_ATtiny85__)
#define DEFAULT 0
#define EXTERNAL 1
#define INTERNAL 2
#define INTERNAL1V1 2
#define INTERNAL2V56 6
#elif defined(__AVR_ATmega2560__)
#define EXTERNAL 0
#define DEFAULT 1
#define INTERNAL1V1 2
#define INTERNAL2V56 3
#else
#define EXTERNAL 0
#define DEFAULT 1
#define INTERNAL 3
#endif
const uint8_t __channels[] PROGMEM = {__analog_channels}; uint8_t __reference = DEFAULT;
void analogReference(uint8_t mode) { __reference = mode; }
int analogRead(uint8_t pin) {
    if (pin >= A0) pin -= A0; if (pin >= __analog_count) return 0; uint8_t c = pgm_read_byte(__channels + pin);
#ifdef __AVR_ATmega2560__
    ADCSRB = (ADCSRB & ~(1 << MUX5)) | (c & 8 ? 1 << MUX5 : 0);
#endif
    ADMUX = __reference << 6 | (__reference & 4 ? 1 << 4 : 0) | (c & 7); ADCSRA |= 1 << ADSC; while (ADCSRA & (1 << ADSC)) { } return ADC;
}

// Time. Timer 0 counts clock cycles in steps of 64 and calls here each time it runs over.
#define __US_OVER (64 * 256 / (F_CPU / 1000000L))
volatile unsigned long __overs = 0; volatile unsigned long __ms = 0; uint8_t __parts = 0;
#ifdef TIMSK0
#define __TIFR0 TIFR0
#else
#define __TIFR0 TIFR
#endif
__LIBRARY_ISR(TIMER0_OVF_vect, time, init) { unsigned long m = __ms + __US_OVER / 1000; uint8_t p = __parts + (__US_OVER % 1000 >> 3); if (p >= 125) { p -= 125; m++; } __parts = p; __ms = m; __overs++; }
unsigned long millis() { uint8_t s = SREG; cli(); unsigned long m = __ms; SREG = s; return m; }
unsigned long micros() { uint8_t s = SREG; cli(); unsigned long m = __overs; uint8_t t = TCNT0; if ((__TIFR0 & (1 << TOV0)) && t < 255) m++; SREG = s; return ((m << 8) + t) * (64 / (F_CPU / 1000000L)); }
inline void yield() { }
void delay(unsigned long ms) { unsigned long start = micros(); while (ms > 0) { yield(); while (ms > 0 && micros() - start >= 1000) { ms--; start += 1000; } } }
void delayMicroseconds(unsigned int us) { if (us <= 48000000L / F_CPU) return; uint32_t c = us * (uint32_t)(F_CPU / 1000000L); if (c > 60) __delay32(c - 48); }
void init() {
#if defined(OCR0)
    TCCR0 = 1 << WGM01 | 1 << WGM00 | 1 << CS01 | 1 << CS00; TIMSK |= 1 << TOIE0; TCCR2 = 1 << CS22 | 1 << WGM20;
#else
    TCCR0A = 1 << WGM01 | 1 << WGM00; TCCR0B = 1 << CS01 | 1 << CS00;
#ifdef TIMSK0
    TIMSK0 |= 1 << TOIE0; TCCR2A = 1 << WGM20; TCCR2B = 1 << CS22;
#else
    TIMSK |= 1 << TOIE0; OCR1C = 255; GTCCR = 1 << PWM1B; TCCR1 = 1 << PWM1A | 1 << CS12 | 1 << CS11 | 1 << CS10;
#endif
#endif
#ifdef TCCR1A
    TCCR1B = 1 << CS11 | 1 << CS10; TCCR1A = 1 << WGM10;
#endif
#ifdef TCCR5A
    TCCR3B = 1 << CS31 | 1 << CS30; TCCR3A = 1 << WGM30; TCCR4B = 1 << CS41 | 1 << CS40; TCCR4A = 1 << WGM40; TCCR5B = 1 << CS51 | 1 << CS50; TCCR5A = 1 << WGM50;
#endif
    ADCSRA = 1 << ADEN | (F_CPU >= 16000000L ? 7 : F_CPU >= 8000000L ? 6 : F_CPU >= 4000000L ? 5 : F_CPU >= 2000000L ? 4 : 3); sei();
}

// Numbers.
inline long map(long x, long fromLow, long fromHigh, long toLow, long toHigh) { return (x - fromLow) * (toHigh - toLow) / (fromHigh - fromLow) + toLow; }
inline long random(long high) { return high == 0 ? 0 : random() % high; }
inline long random(long low, long high) { return low >= high ? low : random(high - low) + low; }
inline void randomSeed(unsigned long s) { if (s) srandom(s); }
inline uint16_t makeWord(uint16_t w) { return w; }
inline uint16_t makeWord(uint8_t h, uint8_t l) { return (uint16_t)h << 8 | l; }

// Pulses and shifting.
unsigned long pulseIn(uint8_t pin, uint8_t state, unsigned long timeout = 1000000L) {
    if (pin >= __pin_count) return 0; uint8_t m = digitalPinToBitMask(pin); volatile uint8_t* p = portInputRegister(pin); uint8_t want = state ? m : 0; unsigned long from = micros();
    while ((*p & m) == want) if (micros() - from >= timeout) return 0; while ((*p & m) != want) if (micros() - from >= timeout) return 0;
    unsigned long start = micros(); while ((*p & m) == want) if (micros() - from >= timeout) return 0; return micros() - start;
}
inline unsigned long pulseInLong(uint8_t pin, uint8_t state, unsigned long timeout = 1000000L) { return pulseIn(pin, state, timeout); }
void shiftOut(uint8_t data, uint8_t clock, uint8_t order, uint8_t v) { for (uint8_t i = 0; i < 8; i++) { digitalWrite(data, order == LSBFIRST ? v & 1 : (v >> 7) & 1); if (order == LSBFIRST) v >>= 1; else v <<= 1; digitalWrite(clock, HIGH); digitalWrite(clock, LOW); } }
uint8_t shiftIn(uint8_t data, uint8_t clock, uint8_t order) { uint8_t v = 0; for (uint8_t i = 0; i < 8; i++) { digitalWrite(clock, HIGH); if (digitalRead(data)) v |= order == LSBFIRST ? 1 << i : 128 >> i; digitalWrite(clock, LOW); } return v; }

// Outside interrupts. The numbers are the ones the boards print: 0 and 1 are pins 2 and 3 of an Uno or a Mega.
#ifdef __AVR_ATmega2560__
#define __INT_COUNT 8
const uint8_t __lines[] PROGMEM = {4, 5, 0, 1, 2, 3, 6, 7};
#define digitalPinToInterrupt(p) ((p) == 2 ? 0 : (p) == 3 ? 1 : (p) >= 18 && (p) <= 21 ? 23 - (p) : -1)
#elif defined(__AVR_ATtiny85__)
#define __INT_COUNT 1
#define digitalPinToInterrupt(p) ((p) == 2 ? 0 : -1)
#elif defined(__int2_pin)
#define __INT_COUNT 3
#define digitalPinToInterrupt(p) ((p) == __int0_pin ? 0 : (p) == __int1_pin ? 1 : (p) == __int2_pin ? 2 : -1)
#else
#define __INT_COUNT 2
#define digitalPinToInterrupt(p) ((p) == __int0_pin ? 0 : (p) == __int1_pin ? 1 : -1)
#endif
typedef void (*voidFuncPtr)(void);
volatile voidFuncPtr __calls[__INT_COUNT];
void __int_mask(uint8_t line, bool on) {
#if defined(EIMSK)
    if (on) EIMSK |= 1 << line; else EIMSK &= ~(1 << line);
#elif defined(GIMSK)
    if (on) GIMSK |= 1 << INT0; else GIMSK &= ~(1 << INT0);
#else
    uint8_t b = line == 0 ? 1 << INT0 : line == 1 ? 1 << INT1 : 1 << INT2; if (on) GICR |= b; else GICR &= ~b;
#endif
}
void attachInterrupt(uint8_t n, voidFuncPtr f, int mode) {
    if (n >= __INT_COUNT) return; uint8_t s = SREG; cli(); __calls[n] = f;
#ifdef __AVR_ATmega2560__
    n = pgm_read_byte(__lines + n); if (n < 4) EICRA = (EICRA & ~(3 << (2 * n))) | mode << (2 * n); else EICRB = (EICRB & ~(3 << (2 * (n - 4)))) | mode << (2 * (n - 4));
#elif defined(EICRA)
    EICRA = (EICRA & ~(3 << (2 * n))) | mode << (2 * n);
#elif defined(GIMSK)
    MCUCR = (MCUCR & ~3) | mode;
#else
    if (n < 2) MCUCR = (MCUCR & ~(3 << (2 * n))) | mode << (2 * n); else if (mode == RISING) MCUCSR |= 1 << ISC2; else MCUCSR &= ~(1 << ISC2);
#endif
    __int_mask(n, true); SREG = s;
}
void detachInterrupt(uint8_t n) {
    if (n >= __INT_COUNT) return;
#ifdef __AVR_ATmega2560__
    __int_mask(pgm_read_byte(__lines + n), false);
#else
    __int_mask(n, false);
#endif
    __calls[n] = 0;
}
inline void __call(uint8_t n) { voidFuncPtr f = __calls[n]; if (f) f(); }
#ifdef __AVR_ATmega2560__
__LIBRARY_ISR(INT0_vect, line, attachInterrupt) { __call(2); }
__LIBRARY_ISR(INT1_vect, line, attachInterrupt) { __call(3); }
__LIBRARY_ISR(INT2_vect, line, attachInterrupt) { __call(4); }
__LIBRARY_ISR(INT3_vect, line, attachInterrupt) { __call(5); }
__LIBRARY_ISR(INT4_vect, line, attachInterrupt) { __call(0); }
__LIBRARY_ISR(INT5_vect, line, attachInterrupt) { __call(1); }
__LIBRARY_ISR(INT6_vect, line, attachInterrupt) { __call(6); }
__LIBRARY_ISR(INT7_vect, line, attachInterrupt) { __call(7); }
#else
__LIBRARY_ISR(INT0_vect, line, attachInterrupt) { __call(0); }
#ifdef INT1_vect
__LIBRARY_ISR(INT1_vect, line, attachInterrupt) { __call(1); }
#endif
#ifdef INT2_vect
__LIBRARY_ISR(INT2_vect, line, attachInterrupt) { __call(2); }
#endif
#endif

// Sounds: a timer turns the pin over, twice for each period.
volatile uint8_t* __tone_port; volatile uint8_t __tone_bit; volatile long __tone_left; uint8_t __tone_pin = 255;
void noTone(uint8_t pin) {
    if (pin != __tone_pin) return; __tone_pin = 255;
#if defined(TIMSK2)
    TIMSK2 &= ~(1 << OCIE2A); TCCR2A = 1 << WGM20; TCCR2B = 1 << CS22;
#elif defined(TCCR2)
    TIMSK &= ~(1 << OCIE2); TCCR2 = 1 << CS22 | 1 << WGM20;
#else
    TIMSK &= ~(1 << OCIE1A); OCR1C = 255; TCCR1 = 1 << PWM1A | 1 << CS12 | 1 << CS11 | 1 << CS10;
#endif
    digitalWrite(pin, LOW);
}
#if defined(TIMSK2)
__LIBRARY_ISR(TIMER2_COMPA_vect, tone, tone)
#elif defined(TCCR2)
__LIBRARY_ISR(TIMER2_COMP_vect, tone, tone)
#else
__LIBRARY_ISR(TIMER1_COMPA_vect, tone, tone)
#endif
{ long n = __tone_left; if (n) { *__tone_port ^= __tone_bit; if (n > 0) __tone_left = n - 1; } else noTone(__tone_pin); }
void tone(uint8_t pin, unsigned int frequency, unsigned long duration = 0) {
    if (pin >= __pin_count || (__tone_pin != 255 && __tone_pin != pin)) return; if (frequency == 0) { noTone(pin); return; } if (__tone_pin != pin) { pinMode(pin, OUTPUT); digitalWrite(pin, LOW); }
    // The finest step with which the count still fits in 8 bits.
    unsigned long count = F_CPU / frequency / 2; uint8_t k = 1;
#ifdef TCCR1
    while (count > 256 && k < 15) { count >>= 1; k++; }
#else
    static const uint8_t steps[] PROGMEM = {0, 3, 2, 1, 1, 1, 2}; while (count > 256 && k < 7) { count >>= pgm_read_byte(steps + k); k++; }
#endif
    uint8_t top = (count > 256 ? 256 : count < 1 ? 1 : count) - 1; uint8_t s = SREG; cli(); __tone_pin = pin; __tone_port = portOutputRegister(pin); __tone_bit = digitalPinToBitMask(pin); __tone_left = duration ? 2 * (long)(frequency * duration / 1000) : -1;
#if defined(TIMSK2)
    TCCR2A = 1 << WGM21; TCCR2B = k; OCR2A = top; if (TCNT2 > top) TCNT2 = 0; TIMSK2 |= 1 << OCIE2A;
#elif defined(TCCR2)
    TCCR2 = 1 << WGM21 | k; OCR2 = top; if (TCNT2 > top) TCNT2 = 0; TIMSK |= 1 << OCIE2;
#else
    TCCR1 = 1 << CTC1 | k; OCR1C = top; OCR1A = top; if (TCNT1 > top) TCNT1 = 0; TIMSK |= 1 << OCIE1A;
#endif
    SREG = s;
}
#define word(...) makeWord(__VA_ARGS__)
#include <WString.h>
#include <Print.h>
#include <Stream.h>
#include <HardwareSerial.h>
