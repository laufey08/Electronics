// Servo motors: every 20 ms each one gets a pulse of 1 to 2 ms, and the length of the pulse is the angle.
#pragma once
#include <Arduino.h>
#define MIN_PULSE_WIDTH 544
#define MAX_PULSE_WIDTH 2400
#define DEFAULT_PULSE_WIDTH 1500
#define REFRESH_INTERVAL 20000
#define INVALID_SERVO 255
#ifdef TCNT3
#define MAX_SERVOS 24
#else
#define MAX_SERVOS 12
#endif
struct __ServoPin { uint8_t pin; bool on; volatile unsigned int us; };
__ServoPin __servos[MAX_SERVOS]; uint8_t __servo_count = 0; volatile int8_t __servo_now = -1; volatile unsigned int __servo_used = 0;
// The end of one pulse is the start of the next; what is left of the 20 ms is waiting.
unsigned int __servo_next() {
    if (__servo_now >= 0 && __servos[__servo_now].on) digitalWrite(__servos[__servo_now].pin, LOW); else if (__servo_now < 0) __servo_used = 0;
    while (++__servo_now < __servo_count) if (__servos[__servo_now].on) { unsigned int us = __servos[__servo_now].us; __servo_used += us; digitalWrite(__servos[__servo_now].pin, HIGH); return us; }
    __servo_now = -1; return __servo_used + 100 < REFRESH_INTERVAL ? REFRESH_INTERVAL - __servo_used : 100;
}
#ifdef TCCR1A
void __servo_start() { TCCR1A = 0; TCCR1B = 1 << CS11; TCNT1 = 0; OCR1A = 100; 
#ifdef TIMSK1
    TIFR1 = 1 << OCF1A; TIMSK1 |= 1 << OCIE1A; }
#else
    TIFR = 1 << OCF1A; TIMSK |= 1 << OCIE1A; }
#endif
void __servo_stop() {
#ifdef TIMSK1
    TIMSK1 &= ~(1 << OCIE1A);
#else
    TIMSK &= ~(1 << OCIE1A);
#endif
    TCCR1B = 1 << CS11 | 1 << CS10; TCCR1A = 1 << WGM10; }
__LIBRARY_ISR(TIMER1_COMPA_vect, servo, __servo_start) { OCR1A += __servo_next() * (F_CPU / 1000000L) / 8; }
#else
// A timer of 8 bits: a long wait is made of several short ones.
volatile unsigned int __servo_left = 0;
void __servo_start() { TCCR1 = F_CPU >= 16000000L ? 5 : F_CPU >= 8000000L ? 4 : 1; GTCCR = 0; OCR1C = 255; TCNT1 = 0; OCR1A = 100; __servo_left = 0; TIFR = 1 << OCF1A; TIMSK |= 1 << OCIE1A; }
void __servo_stop() { TIMSK &= ~(1 << OCIE1A); GTCCR = 1 << PWM1B; TCCR1 = 1 << PWM1A | 7; }
__LIBRARY_ISR(TIMER1_COMPA_vect, servo, __servo_start) { if (!__servo_left) __servo_left = __servo_next(); unsigned int n = __servo_left > 400 ? 200 : __servo_left > 200 ? __servo_left / 2 : __servo_left; __servo_left -= n; OCR1A += n; }
#endif
class Servo {
    uint8_t index; int low, high;
public:
    Servo() : low(MIN_PULSE_WIDTH), high(MAX_PULSE_WIDTH) { if (__servo_count < MAX_SERVOS) { index = __servo_count++; __servos[index].us = DEFAULT_PULSE_WIDTH; } else index = INVALID_SERVO; }
    uint8_t attach(int pin) { return attach(pin, MIN_PULSE_WIDTH, MAX_PULSE_WIDTH); }
    uint8_t attach(int pin, int least, int most) { if (index == INVALID_SERVO) return index; low = least; high = most; pinMode(pin, OUTPUT); __servos[index].pin = pin; bool first = true; for (uint8_t i = 0; i < __servo_count; i++) if (__servos[i].on) first = false; __servos[index].on = true; if (first) { uint8_t s = SREG; cli(); __servo_now = -1; __servo_start(); SREG = s; } return index; }
    void detach() { if (index == INVALID_SERVO) return; __servos[index].on = false; digitalWrite(__servos[index].pin, LOW); for (uint8_t i = 0; i < __servo_count; i++) if (__servos[i].on) return; __servo_stop(); }
    void write(int v) { if (v < MIN_PULSE_WIDTH) v = map(constrain(v, 0, 180), 0, 180, low, high); writeMicroseconds(v); }
    void writeMicroseconds(int us) { if (index == INVALID_SERVO) return; us = constrain(us, low, high); uint8_t s = SREG; cli(); __servos[index].us = us; SREG = s; }
    int read() { return map(readMicroseconds() + 1, low, high, 0, 180); }
    int readMicroseconds() { return index == INVALID_SERVO ? 0 : __servos[index].us; }
    bool attached() { return index != INVALID_SERVO && __servos[index].on; }
};
