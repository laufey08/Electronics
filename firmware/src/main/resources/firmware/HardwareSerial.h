// The serial ports of the chip. What comes in waits in a ring of 64 bytes, and so does what goes out.
#pragma once
#include <Stream.h>
#if defined(UBRRL) || defined(UBRR0L)
#ifdef UBRRL
#define __U(name) name
#define __UCSRA UCSRA
#define __UCSRB UCSRB
#define __UCSRC UCSRC
#define __UBRRH UBRRH
#define __UBRRL UBRRL
#define __UDR UDR
#define USART_RX_vect USART_RXC_vect
#else
#define __UCSRA UCSR0A
#define __UCSRB UCSR0B
#define __UCSRC UCSR0C
#define __UBRRH UBRR0H
#define __UBRRL UBRR0L
#define __UDR UDR0
#endif
#define SERIAL_RX_BUFFER_SIZE 64
#define SERIAL_TX_BUFFER_SIZE 64
#define SERIAL_5N1 0x00
#define SERIAL_6N1 0x02
#define SERIAL_7N1 0x04
#define SERIAL_8N1 0x06
#define SERIAL_5N2 0x08
#define SERIAL_6N2 0x0A
#define SERIAL_7N2 0x0C
#define SERIAL_8N2 0x0E
#define SERIAL_5E1 0x20
#define SERIAL_6E1 0x22
#define SERIAL_7E1 0x24
#define SERIAL_8E1 0x26
#define SERIAL_5E2 0x28
#define SERIAL_6E2 0x2A
#define SERIAL_7E2 0x2C
#define SERIAL_8E2 0x2E
#define SERIAL_5O1 0x30
#define SERIAL_6O1 0x32
#define SERIAL_7O1 0x34
#define SERIAL_8O1 0x36
#define SERIAL_5O2 0x38
#define SERIAL_6O2 0x3A
#define SERIAL_7O2 0x3C
#define SERIAL_8O2 0x3E
class HardwareSerial : public Stream {
    volatile uint8_t* a; volatile uint8_t* b; volatile uint8_t* c; volatile uint8_t* high; volatile uint8_t* low; volatile uint8_t* data;
    bool written; volatile uint8_t rxIn, rxOut, txIn, txOut; uint8_t rx[64]; uint8_t tx[64];
public:
    HardwareSerial(volatile uint8_t* a, volatile uint8_t* b, volatile uint8_t* c, volatile uint8_t* high, volatile uint8_t* low, volatile uint8_t* data) : a(a), b(b), c(c), high(high), low(low), data(data), written(false), rxIn(0), rxOut(0), txIn(0), txOut(0) { }
    void begin(unsigned long baud, uint8_t frame = SERIAL_8N1) {
        uint16_t n = (F_CPU / 4 / baud - 1) / 2; *a = 2; if (n > 4095) { *a = 0; n = (F_CPU / 8 / baud - 1) / 2; } *high = n >> 8; *low = n; written = false;
#ifdef UBRRL
        frame |= 0x80;
#endif
        *c = frame; *b = 0x98;
    }
    void end() { flush(); *b = 0; rxIn = rxOut; }
    virtual int available() { return (uint8_t)(rxIn - rxOut) & 63; }
    virtual int peek() { return rxIn == rxOut ? -1 : rx[rxOut]; }
    virtual int read() { if (rxIn == rxOut) return -1; uint8_t x = rx[rxOut]; rxOut = (rxOut + 1) & 63; return x; }
    virtual int availableForWrite() { return (uint8_t)(txOut - txIn - 1) & 63; }
    virtual void flush() { if (!written) return; while ((*b & 0x20) || !(*a & 0x40)) if (!(SREG & 0x80) && (*b & 0x20) && (*a & 0x20)) ready(); }
    virtual size_t write(uint8_t x) {
        written = true; uint8_t s = SREG;
        if (txIn == txOut && (*a & 0x20)) { cli(); *data = x; *a = (*a & 3) | 0x40; SREG = s; return 1; }
        uint8_t next = (txIn + 1) & 63; while (next == txOut) if (!(SREG & 0x80) && (*a & 0x20)) ready(); tx[txIn] = x; cli(); txIn = next; *b |= 0x20; SREG = s; return 1;
    }
    using Print::write;
    operator bool() { return true; }
    void got() { uint8_t bad = *a & 4; uint8_t x = *data; if (bad) return; uint8_t next = (rxIn + 1) & 63; if (next != rxOut) { rx[rxIn] = x; rxIn = next; } }
    void ready() { if (txIn == txOut) { *b &= ~0x20; return; } uint8_t x = tx[txOut]; txOut = (txOut + 1) & 63; *data = x; *a = (*a & 3) | 0x40; if (txIn == txOut) *b &= ~0x20; }
};
HardwareSerial Serial(&__UCSRA, &__UCSRB, &__UCSRC, &__UBRRH, &__UBRRL, &__UDR);
#ifdef USART0_RX_vect
#define USART_RX_vect USART0_RX_vect
#define USART_UDRE_vect USART0_UDRE_vect
#endif
__LIBRARY_ISR(USART_RX_vect, serial, Serial) { Serial.got(); }
__LIBRARY_ISR(USART_UDRE_vect, serial, Serial) { Serial.ready(); }
#ifdef UBRR3L
HardwareSerial Serial1(&UCSR1A, &UCSR1B, &UCSR1C, &UBRR1H, &UBRR1L, &UDR1);
HardwareSerial Serial2(&UCSR2A, &UCSR2B, &UCSR2C, &UBRR2H, &UBRR2L, &UDR2);
HardwareSerial Serial3(&UCSR3A, &UCSR3B, &UCSR3C, &UBRR3H, &UBRR3L, &UDR3);
__LIBRARY_ISR(USART1_RX_vect, serial, Serial1) { Serial1.got(); }
__LIBRARY_ISR(USART1_UDRE_vect, serial, Serial1) { Serial1.ready(); }
__LIBRARY_ISR(USART2_RX_vect, serial, Serial2) { Serial2.got(); }
__LIBRARY_ISR(USART2_UDRE_vect, serial, Serial2) { Serial2.ready(); }
__LIBRARY_ISR(USART3_RX_vect, serial, Serial3) { Serial3.got(); }
__LIBRARY_ISR(USART3_UDRE_vect, serial, Serial3) { Serial3.ready(); }
#endif
#endif
