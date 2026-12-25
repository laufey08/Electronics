// Files on an SD card. Names have up to 8 letters, a dot, and up to 3 more, as in the first Arduino library for it.
// shortcut: only FAT16 cards, and only files in the root directory. The card of this app is one; cards above 2 GB usually are FAT32 and would need that added.
#pragma once
#include <SPI.h>
#include <Stream.h>
#define FILE_READ 0
#define FILE_WRITE 1
#define O_READ 0
#define O_WRITE 1
/** The card as numbered blocks of 512 bytes, of which one is kept in memory, and the chains of the file table. */
struct __Disk {
    uint8_t cs, each; bool dirty, blocks; uint16_t table, entries, clusters; uint32_t now, first, root, data; uint8_t b[512];
    uint8_t command(uint8_t c, uint32_t a) {
        digitalWrite(cs, HIGH); SPI.transfer(0xFF); digitalWrite(cs, LOW); SPI.transfer(0xFF); SPI.transfer(0x40 | c); SPI.transfer(a >> 24); SPI.transfer(a >> 16); SPI.transfer(a >> 8); SPI.transfer(a); SPI.transfer(c == 0 ? 0x95 : 0x87);
        uint8_t r; for (uint8_t i = 0; i < 10; i++) { r = SPI.transfer(0xFF); if (!(r & 0x80)) break; } return r;
    }
    void done() { digitalWrite(cs, HIGH); SPI.transfer(0xFF); SPI.endTransaction(); }
    void on() { SPI.beginTransaction(SPISettings(4000000, MSBFIRST, SPI_MODE0)); }
    bool begin(uint8_t pin) {
        cs = pin; dirty = false; now = 0xFFFFFFFF; clusters = 0; digitalWrite(cs, HIGH); pinMode(cs, OUTPUT); SPI.begin(); SPI.beginTransaction(SPISettings(250000, MSBFIRST, SPI_MODE0)); for (uint8_t i = 0; i < 10; i++) SPI.transfer(0xFF);
        uint8_t tries = 0; while (command(0, 0) != 1) if (++tries > 10) { done(); return false; }
        command(8, 0x1AA); for (uint8_t i = 0; i < 4; i++) SPI.transfer(0xFF);
        unsigned long t = millis(); do { command(55, 0); if (millis() - t > 1000) { done(); return false; } } while (command(41, 0x40000000) != 0);
        command(58, 0); blocks = SPI.transfer(0xFF) & 0x40; done();
        // A card may start with a list of partitions; the first one then says where the file system begins.
        if (!load(0)) return false; uint32_t at = 0; if (b[0] != 0xEB && b[0] != 0xE9) { at = b[454] | b[455] << 8 | (uint32_t)b[456] << 16 | (uint32_t)b[457] << 24; if (!load(at)) return false; }
        if (b[510] != 0x55 || b[511] != 0xAA || word(11) != 512 || !word(22) || !b[13]) return false;
        each = b[13]; table = word(22); entries = word(17); first = at + word(14); root = first + (uint32_t)b[16] * table; data = root + entries / 16; uint32_t all = word(19); if (!all) all = word(32) | (uint32_t)word(34) << 16; clusters = (all - (data - at)) / each; return true;
    }
    uint16_t word(uint16_t i) { return b[i] | (uint16_t)b[i + 1] << 8; }
    void word(uint16_t i, uint16_t v) { b[i] = v; b[i + 1] = v >> 8; dirty = true; }
    bool load(uint32_t n) {
        if (n == now) return true; if (!store()) return false; now = 0xFFFFFFFF; on(); bool ok = command(17, blocks ? n : n << 9) == 0; if (ok) { uint16_t i = 0; uint8_t r; while ((r = SPI.transfer(0xFF)) == 0xFF && ++i < 20000) { } ok = r == 0xFE; }
        if (ok) { for (uint16_t i = 0; i < 512; i++) b[i] = SPI.transfer(0xFF); SPI.transfer(0xFF); SPI.transfer(0xFF); now = n; } done(); return ok;
    }
    bool write(uint32_t n) {
        on(); bool ok = command(24, blocks ? n : n << 9) == 0; if (ok) { SPI.transfer(0xFF); SPI.transfer(0xFE); for (uint16_t i = 0; i < 512; i++) SPI.transfer(b[i]); SPI.transfer(0xFF); SPI.transfer(0xFF); ok = (SPI.transfer(0xFF) & 0x1F) == 5; unsigned long t = millis(); while (ok && SPI.transfer(0xFF) != 0xFF) if (millis() - t > 500) ok = false; } done(); return ok;
    }
    // The file table is there twice, so its blocks are written twice.
    bool store() { if (!dirty) return true; dirty = false; return write(now) && (now < first || now >= first + table || write(now + table)); }
    void blank(uint32_t n) { store(); memset(b, 0, 512); now = n; dirty = true; }
    uint16_t next(uint16_t c) { return load(first + (c >> 8)) ? word((c & 255) << 1) : 0xFFFF; }
    void link(uint16_t c, uint16_t v) { if (load(first + (c >> 8))) word((c & 255) << 1, v); }
    uint16_t take() { for (uint16_t c = 2; c < clusters + 2; c++) if (!next(c)) { link(c, 0xFFFF); return c; } return 0; }
    // NOTES.TXT becomes "NOTES   TXT". False if the name does not fit.
    bool pack(const char* s, char* n) { if (*s == '/') s++; if (!*s) return false; memset(n, ' ', 11); uint8_t i = 0, end = 8; for (; *s; s++) { if (*s == '.' && end == 8) { i = 8; end = 11; continue; } if (i >= end || *s == '/') return false; n[i++] = toupper(*s); } return true; }
    // Looks for the name in the root directory, and otherwise for a free place. The answer is the number of the entry, or -1.
    int find(const char* n, bool place) {
        for (uint16_t i = 0; i < entries; i++) { if (!load(root + (i >> 4))) return -1; uint8_t* e = b + ((i & 15) << 5); if (place ? !e[0] || e[0] == 0xE5 : e[0] && !(e[11] & 0x18) && !memcmp(e, n, 11)) return i; if (!place && !e[0]) return -1; } return -1;
    }
};
__Disk __disk;
class File : public Stream {
    int16_t entry; bool writes, folder; uint16_t start, cluster, index; uint32_t at, length; char title[13];
    // Loads the block that the position lies in; when writing, the file grows if needed.
    bool reach(bool grow) {
        uint16_t want = (at >> 9) / __disk.each; bool fresh = false; if (!start) { if (!grow || !(start = __disk.take())) return false; cluster = 0; }
        if (!cluster || index > want) { cluster = start; index = 0; } while (index < want) { uint16_t n = __disk.next(cluster); if (n < 2 || n >= 0xFFF8) { if (!grow || !(n = __disk.take())) return false; __disk.link(cluster, n); } cluster = n; index++; }
        uint32_t s = __disk.data + (uint32_t)(cluster - 2) * __disk.each + (at >> 9) % __disk.each; if (grow && !((uint16_t)at & 511) && at == length) { __disk.blank(s); return true; } return __disk.load(s);
    }
public:
    File() : entry(-1), writes(false), folder(false), start(0), cluster(0), index(0), at(0), length(0) { title[0] = 0; }
    File(int e, bool w) : entry(e), writes(w), folder(false), cluster(0), index(0), at(0) {
        uint8_t* p = __disk.b + ((e & 15) << 5); start = p[26] | (uint16_t)p[27] << 8; length = p[28] | (uint16_t)p[29] << 8 | (uint32_t)p[30] << 16 | (uint32_t)p[31] << 24; uint8_t k = 0; for (uint8_t i = 0; i < 11; i++) { if (i == 8 && p[8] != ' ') title[k++] = '.'; if (p[i] != ' ') title[k++] = p[i]; } title[k] = 0; if (w) at = length;
    }
    static File directory() { File f; f.folder = true; f.entry = 0; f.title[0] = '/'; f.title[1] = 0; return f; }
    operator bool() { return entry >= 0; }
    const char* name() { return title; }
    bool isDirectory() { return folder; }
    uint32_t size() { return length; }
    uint32_t position() { return at; }
    bool seek(uint32_t p) { if (entry < 0 || p > length) return false; at = p; return true; }
    int available() { if (entry < 0 || folder) return 0; uint32_t n = length - at; return n > 0x7FFF ? 0x7FFF : (int)n; }
    int peek() { if (entry < 0 || folder || at >= length || !reach(false)) return -1; return __disk.b[(uint16_t)at & 511]; }
    int read() { int c = peek(); if (c >= 0) at++; return c; }
    int read(void* to, uint16_t n) { uint8_t* p = (uint8_t*)to; uint16_t k = 0; while (k < n) { int c = read(); if (c < 0) break; p[k++] = c; } return k; }
    size_t write(uint8_t c) { if (entry < 0 || !writes || !reach(true)) { setWriteError(); return 0; } __disk.b[(uint16_t)at & 511] = c; __disk.dirty = true; if (++at > length) length = at; return 1; }
    size_t write(const uint8_t* p, size_t n) { size_t k = 0; while (n--) { if (!write(*p++)) break; k++; } return k; }
    void flush() { if (entry < 0 || !writes) return; if (__disk.load(__disk.root + (entry >> 4))) { uint8_t* e = __disk.b + ((entry & 15) << 5); e[26] = start; e[27] = start >> 8; e[28] = length; e[29] = length >> 8; e[30] = length >> 16; e[31] = length >> 24; __disk.dirty = true; __disk.store(); } }
    void close() { flush(); entry = -1; }
    // On the directory itself: one file after the other.
    File openNextFile(uint8_t mode = FILE_READ) { while (folder && entry < (int)__disk.entries && __disk.load(__disk.root + (entry >> 4))) { uint8_t* e = __disk.b + ((entry & 15) << 5); if (!e[0]) break; entry++; if (e[0] != 0xE5 && !(e[11] & 0x18)) return File(entry - 1, mode == FILE_WRITE); } return File(); }
    void rewindDirectory() { if (folder) entry = 0; }
};
class SDClass {
public:
    bool begin(uint8_t cs = SS) { return __disk.begin(cs); }
    bool exists(const char* path) { char n[11]; return __disk.clusters && __disk.pack(path, n) && __disk.find(n, false) >= 0; }
    bool exists(const String& path) { return exists(path.c_str()); }
    File open(const char* path, uint8_t mode = FILE_READ) {
        char n[11]; if (!__disk.clusters) return File(); if (path[0] == '/' && !path[1]) return File::directory(); if (!__disk.pack(path, n)) return File(); int e = __disk.find(n, false);
        if (e < 0) { if (mode != FILE_WRITE || (e = __disk.find(n, true)) < 0) return File(); uint8_t* p = __disk.b + ((e & 15) << 5); memset(p, 0, 32); memcpy(p, n, 11); p[11] = 0x20; p[24] = 0x21; p[25] = 0x5C; __disk.dirty = true; }
        return File(e, mode == FILE_WRITE);
    }
    File open(const String& path, uint8_t mode = FILE_READ) { return open(path.c_str(), mode); }
    bool remove(const char* path) {
        char n[11]; int e; if (!__disk.clusters || !__disk.pack(path, n) || (e = __disk.find(n, false)) < 0) return false; uint8_t* p = __disk.b + ((e & 15) << 5); uint16_t c = p[26] | (uint16_t)p[27] << 8; p[0] = 0xE5; __disk.dirty = true;
        while (c >= 2 && c < 0xFFF8) { uint16_t k = __disk.next(c); __disk.link(c, 0); c = k; } return __disk.store();
    }
    bool remove(const String& path) { return remove(path.c_str()); }
};
SDClass SD;
