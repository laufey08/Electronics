// 2.4 GHz modules with an nRF24L01.
#pragma once
#include <SPI.h>
#include <nRF24L01.h>
typedef enum { RF24_PA_MIN = 0, RF24_PA_LOW, RF24_PA_HIGH, RF24_PA_MAX } rf24_pa_dbm_e;
typedef enum { RF24_1MBPS = 0, RF24_2MBPS, RF24_250KBPS } rf24_datarate_e;
class RF24 {
    uint8_t ce, cs, size; uint8_t first[5]; bool keep;
    void on() { SPI.beginTransaction(SPISettings(8000000, MSBFIRST, SPI_MODE0)); digitalWrite(cs, LOW); }
    void off() { digitalWrite(cs, HIGH); SPI.endTransaction(); }
    uint8_t get(uint8_t r) { on(); SPI.transfer(r); uint8_t v = SPI.transfer(0xFF); off(); return v; }
    void put(uint8_t r, uint8_t v) { on(); SPI.transfer(0x20 | r); SPI.transfer(v); off(); }
    void put(uint8_t r, const uint8_t* p, uint8_t n) { on(); SPI.transfer(0x20 | r); while (n--) SPI.transfer(*p++); off(); }
    uint8_t say(uint8_t c) { on(); uint8_t s = SPI.transfer(c); off(); return s; }
    static void bytes(uint64_t a, uint8_t* b) { for (uint8_t i = 0; i < 5; i++) { b[i] = (uint8_t)a; a >>= 8; } }
public:
    RF24(uint16_t cePin, uint16_t csPin, uint32_t speed = 10000000UL) : ce(cePin), cs(csPin), size(32), keep(false) { }
    bool begin() {
        pinMode(ce, OUTPUT); pinMode(cs, OUTPUT); digitalWrite(ce, LOW); digitalWrite(cs, HIGH); SPI.begin(); delay(5); put(SETUP_RETR, 0x5F); put(RF_SETUP, 0x07); put(DYNPD, 0); put(FEATURE, 0); put(EN_AA, 0x3F); put(EN_RXADDR, 3); setPayloadSize(32); put(RF_CH, 76); put(NRF_STATUS, 0x70); say(0xE1); say(0xE2); put(NRF_CONFIG, 0x0E); delay(5); return get(NRF_CONFIG) == 0x0E;
    }
    bool isChipConnected() { return get(SETUP_AW) == 3; }
    void setPayloadSize(uint8_t n) { size = n < 1 ? 1 : n > 32 ? 32 : n; for (uint8_t i = 0; i < 6; i++) put(RX_PW_P0 + i, size); }
    uint8_t getPayloadSize() { return size; }
    void setChannel(uint8_t c) { put(RF_CH, c > 125 ? 125 : c); }
    uint8_t getChannel() { return get(RF_CH); }
    void setPALevel(uint8_t level, bool lna = 1) { put(RF_SETUP, (get(RF_SETUP) & 0xF8) | (level > 3 ? 3 : level) << 1 | 1); }
    bool setDataRate(rf24_datarate_e r) { uint8_t v = get(RF_SETUP) & ~0x28; if (r == RF24_250KBPS) v |= 0x20; else if (r == RF24_2MBPS) v |= 8; put(RF_SETUP, v); return get(RF_SETUP) == v; }
    void setAutoAck(bool on) { put(EN_AA, on ? 0x3F : 0); }
    void setRetries(uint8_t wait, uint8_t count) { put(SETUP_RETR, (wait > 15 ? 15 : wait) << 4 | (count > 15 ? 15 : count)); }
    void powerDown() { digitalWrite(ce, LOW); put(NRF_CONFIG, get(NRF_CONFIG) & ~2); }
    void powerUp() { put(NRF_CONFIG, get(NRF_CONFIG) | 2); delay(5); }
    void openWritingPipe(const uint8_t* a) { put(RX_ADDR_P0, a, 5); put(TX_ADDR, a, 5); }
    void openWritingPipe(uint64_t a) { uint8_t b[5]; bytes(a, b); openWritingPipe(b); }
    void openReadingPipe(uint8_t n, const uint8_t* a) { if (n == 0) { memcpy(first, a, 5); keep = true; } if (n < 2) put(RX_ADDR_P0 + n, a, 5); else if (n < 6) put(RX_ADDR_P0 + n, a[0]); put(EN_RXADDR, get(EN_RXADDR) | 1 << n); }
    void openReadingPipe(uint8_t n, uint64_t a) { uint8_t b[5]; bytes(a, b); openReadingPipe(n, b); }
    void closeReadingPipe(uint8_t n) { put(EN_RXADDR, get(EN_RXADDR) & ~(1 << n)); }
    void startListening() { put(NRF_CONFIG, get(NRF_CONFIG) | 1); put(NRF_STATUS, 0x70); digitalWrite(ce, HIGH); if (keep) put(RX_ADDR_P0, first, 5); delayMicroseconds(130); }
    void stopListening() { digitalWrite(ce, LOW); delayMicroseconds(130); put(NRF_CONFIG, get(NRF_CONFIG) & ~1); put(EN_RXADDR, get(EN_RXADDR) | 1); }
    bool available() { return available(0); }
    bool available(uint8_t* pipe) { uint8_t s = say(0xFF); if ((s >> 1 & 7) > 5) return false; if (pipe) *pipe = s >> 1 & 7; return true; }
    void read(void* to, uint8_t n) { uint8_t* p = (uint8_t*)to; on(); SPI.transfer(0x61); for (uint8_t i = 0; i < size; i++) { uint8_t v = SPI.transfer(0xFF); if (i < n) p[i] = v; } off(); put(NRF_STATUS, 0x40); }
    // Sends and waits: true when it was heard and answered (or when no answer was asked for).
    bool write(const void* from, uint8_t n, const bool quiet = false) {
        const uint8_t* p = (const uint8_t*)from; put(NRF_STATUS, 0x70); on(); SPI.transfer(0xA0); for (uint8_t i = 0; i < size; i++) SPI.transfer(i < n ? p[i] : 0); off(); digitalWrite(ce, HIGH); unsigned long t = millis(); uint8_t s; do { delayMicroseconds(50); s = say(0xFF); } while (!(s & 0x30) && millis() - t < 95); digitalWrite(ce, LOW); put(NRF_STATUS, 0x70); if (s & 0x10) say(0xE1); return s & 0x20;
    }
    void flush_tx() { say(0xE1); }
    void flush_rx() { say(0xE2); }
};
