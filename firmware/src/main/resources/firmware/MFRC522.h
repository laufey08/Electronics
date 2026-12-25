// RC522: reads and writes MIFARE cards held near it.
#pragma once
#include <SPI.h>
class MFRC522 {
public:
    enum StatusCode { STATUS_OK, STATUS_ERROR, STATUS_COLLISION, STATUS_TIMEOUT, STATUS_NO_ROOM, STATUS_INTERNAL_ERROR, STATUS_INVALID, STATUS_CRC_WRONG, STATUS_MIFARE_NACK };
    enum PICC_Command { PICC_CMD_REQA = 0x26, PICC_CMD_WUPA = 0x52, PICC_CMD_SEL_CL1 = 0x93, PICC_CMD_HLTA = 0x50, PICC_CMD_MF_AUTH_KEY_A = 0x60, PICC_CMD_MF_AUTH_KEY_B = 0x61, PICC_CMD_MF_READ = 0x30, PICC_CMD_MF_WRITE = 0xA0 };
    enum PICC_Type { PICC_TYPE_UNKNOWN, PICC_TYPE_MIFARE_MINI, PICC_TYPE_MIFARE_1K, PICC_TYPE_MIFARE_4K };
    struct Uid { byte size; byte uidByte[10]; byte sak; };
    struct MIFARE_Key { byte keyByte[6]; };
    Uid uid;
private:
    uint8_t cs, rst;
    void on() { SPI.beginTransaction(SPISettings(4000000, MSBFIRST, SPI_MODE0)); digitalWrite(cs, LOW); }
    void off() { digitalWrite(cs, HIGH); SPI.endTransaction(); }
    void put(uint8_t r, uint8_t v) { on(); SPI.transfer(r << 1); SPI.transfer(v); off(); }
    uint8_t get(uint8_t r) { on(); SPI.transfer(0x80 | r << 1); uint8_t v = SPI.transfer(0); off(); return v; }
    void crc(const byte* p, byte n, byte* out) { put(1, 0); put(5, 4); put(0x0A, 0x80); while (n--) put(9, *p++); put(1, 3); for (uint8_t i = 0; i < 200; i++) if (get(5) & 4) break; put(1, 0); out[0] = get(0x22); out[1] = get(0x21); }
    // Sends bytes to the card and fetches the answer. bits: how many bits of the last byte count (0 is all).
    byte talk(byte command, const byte* p, byte n, byte* back, byte* room, byte bits = 0) {
        put(1, 0); put(4, 0x7F); put(0x0A, 0x80); while (n--) put(9, *p++); put(0x0D, bits); put(1, command); if (command == 12) put(0x0D, bits | 0x80); byte wait = command == 14 ? 0x10 : 0x30; unsigned long t = millis();
        for (;;) { byte i = get(4); if (i & wait) break; if (i & 1 || millis() - t > 40) return STATUS_TIMEOUT; } if (get(6) & 0x13) return STATUS_ERROR;
        if (back) { byte k = get(0x0A); if (k > *room) return STATUS_NO_ROOM; *room = k; while (k--) *back++ = get(9); if ((get(0x0C) & 7) == 4) return STATUS_MIFARE_NACK; } return STATUS_OK;
    }
    byte wake(byte c) { put(0x0E, 0); byte a[2]; byte n = 2; byte s = talk(12, &c, 1, a, &n, 7); return s == STATUS_OK && n != 2 ? (byte)STATUS_ERROR : s; }
    byte ask(byte* b, byte n) { crc(b, n, b + n); byte a[1]; byte k = 1; byte s = talk(12, b, n + 2, a, &k); return s == STATUS_MIFARE_NACK && k == 1 && (a[0] & 15) == 10 ? (byte)STATUS_OK : s == STATUS_OK ? (byte)STATUS_ERROR : s; }
public:
    MFRC522(byte select, byte reset) : cs(select), rst(reset) { }
    void PCD_Init() { pinMode(cs, OUTPUT); digitalWrite(cs, HIGH); pinMode(rst, OUTPUT); digitalWrite(rst, LOW); delayMicroseconds(2); digitalWrite(rst, HIGH); delay(50); put(0x12, 0); put(0x13, 0); put(0x24, 0x26); put(0x2A, 0x80); put(0x2B, 0xA9); put(0x2C, 3); put(0x2D, 0xE8); put(0x15, 0x40); put(0x11, 0x3D); PCD_AntennaOn(); }
    void PCD_AntennaOn() { put(0x14, get(0x14) | 3); }
    void PCD_AntennaOff() { put(0x14, get(0x14) & ~3); }
    byte PCD_ReadRegister(byte r) { return get(r >> 1); }
    void PCD_WriteRegister(byte r, byte v) { put(r >> 1, v); }
    static const byte VersionReg = 0x37 << 1;
    void PCD_DumpVersionToSerial() { byte v = get(0x37); Serial.print(F("Firmware Version: 0x")); Serial.println(v, HEX); }
    bool PICC_IsNewCardPresent() { return wake(PICC_CMD_REQA) == STATUS_OK; }
    bool PICC_ReadCardSerial() {
        byte b[9]; b[0] = PICC_CMD_SEL_CL1; b[1] = 0x20; byte n = 5; byte a[5]; if (talk(12, b, 2, a, &n) != STATUS_OK || n != 5 || (a[0] ^ a[1] ^ a[2] ^ a[3]) != a[4]) return false;
        b[1] = 0x70; memcpy(b + 2, a, 5); crc(b, 7, b + 7); byte s[3]; n = 3; if (talk(12, b, 9, s, &n) != STATUS_OK || n != 3) return false; uid.size = 4; memcpy(uid.uidByte, a, 4); uid.sak = s[0]; return true;
    }
    byte PICC_HaltA() { byte b[4] = {PICC_CMD_HLTA, 0, 0, 0}; crc(b, 2, b + 2); return talk(12, b, 4, 0, 0) == STATUS_TIMEOUT ? STATUS_OK : STATUS_ERROR; }
    byte PCD_Authenticate(byte command, byte block, MIFARE_Key* key, Uid* u) { byte b[12]; b[0] = command; b[1] = block; memcpy(b + 2, key->keyByte, 6); memcpy(b + 8, u->uidByte, 4); return talk(14, b, 12, 0, 0); }
    void PCD_StopCrypto1() { put(8, get(8) & ~8); }
    byte MIFARE_Read(byte block, byte* to, byte* size) { if (*size < 18) return STATUS_NO_ROOM; to[0] = PICC_CMD_MF_READ; to[1] = block; crc(to, 2, to + 2); byte s = talk(12, to, 4, to, size); if (s != STATUS_OK) return s; byte c[2]; crc(to, 16, c); return c[0] == to[16] && c[1] == to[17] ? STATUS_OK : STATUS_CRC_WRONG; }
    byte MIFARE_Write(byte block, byte* from, byte size) { byte b[18]; b[0] = PICC_CMD_MF_WRITE; b[1] = block; byte s = ask(b, 2); if (s != STATUS_OK) return s; memcpy(b, from, 16); return ask(b, 16); }
    byte PICC_GetType(byte sak) { return sak == 8 ? PICC_TYPE_MIFARE_1K : sak == 0x18 ? PICC_TYPE_MIFARE_4K : sak == 9 ? PICC_TYPE_MIFARE_MINI : PICC_TYPE_UNKNOWN; }
    const __FlashStringHelper* PICC_GetTypeName(byte t) { return t == PICC_TYPE_MIFARE_1K ? F("MIFARE 1KB") : t == PICC_TYPE_MIFARE_4K ? F("MIFARE 4KB") : F("Unknown type"); }
    const __FlashStringHelper* GetStatusCodeName(byte s) { return s == STATUS_OK ? F("Success.") : s == STATUS_TIMEOUT ? F("Timeout in communication.") : s == STATUS_CRC_WRONG ? F("The CRC_A does not match.") : s == STATUS_MIFARE_NACK ? F("A MIFARE PICC responded with NAK.") : F("Error in communication."); }
};
