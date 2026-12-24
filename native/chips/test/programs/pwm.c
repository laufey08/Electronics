// The host sets the mode by typing one letter; the program answers with a dot when the timer runs.
#include "say.h"
int main(void) {
    say(); DDRB = 0xFF; DDRD |= 0x68; for (;;) { while (!(UCSR0A & 0x80)); char m = UDR0; TCCR0A = TCCR0B = TCCR1A = TCCR1B = TCCR2A = TCCR2B = 0; TCNT0 = 0; TCNT1 = 0; TCNT2 = 0; TIMSK0 = TIMSK1 = 0;
        switch (m) {
            case 'a': OCR0A = 63; OCR0B = 127; TCCR0A = 0xA3; TCCR0B = 3; break;                 // fast PWM, clock/64: 976.56 Hz, 25 % and 50 %
            case 'b': OCR0A = 64; OCR0B = 191; TCCR0A = 0xE1; TCCR0B = 3; break;                 // up and down: 490.2 Hz, OC0A turned round
            case 'c': OCR1A = 249; TCCR1A = 0x40; TCCR1B = 0x0B; break;                            // CTC with toggling, clock/64: 500 Hz
            case 'd': ICR1 = 39999; OCR1A = 3000; OCR1B = 1000; TCCR1A = 0xA2; TCCR1B = 0x1A; break; // fast PWM to ICR1, clock/8: 50 Hz servo, 1.5 ms and 0.5 ms
            case 'e': ICR1 = 400; OCR1A = 100; TCCR1A = 0x82; TCCR1B = 0x11; break;               // up and down to ICR1: 20 kHz, 25 %
            case 'f': OCR2A = 141; TCCR2A = 0x42; TCCR2B = 4; break;                              // tone 880 Hz: CTC, clock/64
            case 'g': OCR2A = 99; OCR2B = 24; TCCR2A = 0x23; TCCR2B = 0x0A; break;                // fast PWM to OCR2A, clock/8: 20 kHz, 25 %
            case 'h': OCR1A = 512; TCCR1A = 0x83; TCCR1B = 0x03; break;                           // 10 bits up and down, clock/64: 122.19 Hz, 50.05 %
        } putchar('.'); }
}
