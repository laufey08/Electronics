// The memory that keeps its contents without power.
#pragma once
#include <avr/eeprom.h>
struct EERef {
    int at;
    EERef(int i) : at(i) { }
    operator uint8_t() const { return eeprom_read_byte((const uint8_t*)at); }
    EERef& operator=(uint8_t v) { eeprom_write_byte((uint8_t*)at, v); return *this; }
    EERef& operator=(const EERef& o) { return *this = (uint8_t)o; }
    EERef& operator+=(uint8_t v) { return *this = (uint8_t)*this + v; }
    EERef& operator-=(uint8_t v) { return *this = (uint8_t)*this - v; }
    EERef& operator|=(uint8_t v) { return *this = (uint8_t)*this | v; }
    EERef& operator&=(uint8_t v) { return *this = (uint8_t)*this & v; }
    EERef& operator++() { return *this += 1; }
    uint8_t operator++(int) { uint8_t v = *this; *this = v + 1; return v; }
};
struct EEPROMClass {
    uint8_t read(int i) { return eeprom_read_byte((const uint8_t*)i); }
    void write(int i, uint8_t v) { eeprom_write_byte((uint8_t*)i, v); }
    void update(int i, uint8_t v) { eeprom_update_byte((uint8_t*)i, v); }
    EERef operator[](int i) { return EERef(i); }
    uint16_t length() { return E2END + 1; }
    int begin() { return 0; }
    int end() { return length(); }
    template <typename T> T& get(int i, T& t) { eeprom_read_block(&t, (const void*)i, sizeof(T)); return t; }
    template <typename T> const T& put(int i, const T& t) { eeprom_update_block(&t, (void*)i, sizeof(T)); return t; }
};
EEPROMClass EEPROM;
