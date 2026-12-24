#include "say.h"
#include <avr/eeprom.h>
#include <avr/sleep.h>
#include <avr/wdt.h>
#include <util/delay.h>
static volatile uint32_t ms; static volatile uint8_t ext, pc, ac; static volatile uint16_t cap[2]; static volatile uint8_t ncap; static uint8_t why __attribute__((section(".noinit")));
ISR(TIMER0_COMPA_vect) { ms++; } ISR(INT0_vect) { ext++; } ISR(PCINT1_vect) { pc++; } ISR(ANALOG_COMP_vect) { ac++; } ISR(TIMER1_CAPT_vect) { if (ncap < 2) cap[ncap++] = ICR1; } ISR(WDT_vect) {} EMPTY_INTERRUPT(ADC_vect)
void early(void) __attribute__((naked, used, section(".init3"))); void early(void) { why = MCUSR; MCUSR = 0; wdt_disable(); }
static uint16_t adc(uint8_t c) { ADMUX = 0x40 | c; ADCSRA |= 0x40; while (ADCSRA & 0x40); return ADC; }
int main(void) {
    say(); printf("reset %d\n", why); if (why & 8) { printf("woken by the watchdog\n"); for (;;); }
    TCCR0A = 2; OCR0A = 249; TCCR0B = 3; TIMSK0 = 2; sei(); uint32_t a = ms; _delay_ms(20); printf("20 ms: %lu\n", ms - a);
    ADCSRA = 0x87; uint16_t v0 = adc(0), v1 = adc(1), bg = adc(14), z = adc(15); printf("adc %u %u %u %u\n", v0, v1, bg, z);
    eeprom_write_byte((uint8_t*)5, 0x5A); eeprom_write_word((uint16_t*)100, 12345); printf("eeprom %d %u %d\n", eeprom_read_byte((uint8_t*)5), eeprom_read_word((uint16_t*)100), eeprom_read_byte((uint8_t*)6));
    PORTD |= 4; EICRA = 2; EIMSK = 1; PCICR = 2; PCMSK1 = 8; TCCR1B = 0x42; TIMSK1 = 0x20; ACSR = 0x08 | 3; DDRC |= 4;   // INT0 falling, PCINT11 = C3, capture rising at clock/8
    PORTC |= 4; _delay_ms(5); printf("int0 %d pcint %d comparator %d capture %u\n", ext, pc, ac, cap[1] - cap[0]);          // C2 tells the host to begin
    DDRB |= 1 << 5 | 1 << 3 | 1 << 2; SPCR = 0x50; SPDR = 0xA7; while (!(SPSR & 0x80)); printf("spi %02x", SPDR); SPCR = 0x5C; SPSR = 1; SPDR = 0x31; while (!(SPSR & 0x80)); printf(" %02x\n", SPDR); SPCR = 0;
    set_sleep_mode(SLEEP_MODE_PWR_DOWN); cli(); WDTCSR = 0x18; WDTCSR = 0x40 | 1; sei(); uint16_t t = TCNT1; TIMSK0 = 0; sleep_mode(); t = TCNT1 - t; WDTCSR = 0x18; WDTCSR = 0; printf("timer during sleep %s\n", t < 100 ? "stood still" : "ran");
    set_sleep_mode(SLEEP_MODE_ADC); ADCSRA |= 0x08; ADMUX = 0x40; sleep_mode(); printf("quiet adc %u\n", ADC); while (!(UCSR0A & 0x40));
    wdt_enable(WDTO_15MS); for (;;);
}
