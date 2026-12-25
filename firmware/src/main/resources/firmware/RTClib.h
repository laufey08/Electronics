// Clocks with a battery: DS3231 and DS1307 on I2C.
#pragma once
#include <Wire.h>
class TimeSpan {
    int32_t s;
public:
    TimeSpan(int32_t seconds = 0) : s(seconds) { }
    TimeSpan(int16_t d, int8_t h, int8_t m, int8_t sec) : s((int32_t)d * 86400L + (int32_t)h * 3600 + (int32_t)m * 60 + sec) { }
    int16_t days() const { return s / 86400L; }
    int8_t hours() const { return s / 3600 % 24; }
    int8_t minutes() const { return s / 60 % 60; }
    int8_t seconds() const { return s % 60; }
    int32_t totalseconds() const { return s; }
};
class DateTime {
    uint8_t y, mo, d, h, mi, s;
    static uint8_t length(uint8_t y, uint8_t m) { return m == 2 ? (y & 3 ? 28 : 29) : m == 4 || m == 6 || m == 9 || m == 11 ? 30 : 31; }
    static uint8_t two(const char* p) { return (p[0] >= '0' && p[0] <= '9' ? p[0] - '0' : 0) * 10 + p[1] - '0'; }
public:
    uint16_t daysSince2000() const { uint16_t n = d; for (uint8_t i = 1; i < mo; i++) n += length(y, i); return n + 365 * y + (y + 3) / 4 - 1; }
    DateTime(uint32_t t = 946684800UL) {
        t -= 946684800UL; s = t % 60; t /= 60; mi = t % 60; t /= 60; h = t % 24; uint16_t n = t / 24; y = 0; while (n >= (y & 3 ? 365 : 366)) { n -= y & 3 ? 365 : 366; y++; } mo = 1; while (n >= length(y, mo)) { n -= length(y, mo); mo++; } d = n + 1;
    }
    DateTime(uint16_t year, uint8_t month, uint8_t day, uint8_t hour = 0, uint8_t minute = 0, uint8_t second = 0) : y(year >= 2000 ? year - 2000 : year), mo(month), d(day), h(hour), mi(minute), s(second) { }
    // "Dec 24 2026" and "12:34:56", as __DATE__ and __TIME__ give them.
    DateTime(const __FlashStringHelper* date, const __FlashStringHelper* time) { char a[12], b[9]; memcpy_P(a, date, 12); memcpy_P(b, time, 9); y = two(a + 9); d = two(a + 4); mo = a[0] == 'J' ? (a[1] == 'a' ? 1 : a[2] == 'n' ? 6 : 7) : a[0] == 'F' ? 2 : a[0] == 'M' ? (a[2] == 'r' ? 3 : 5) : a[0] == 'A' ? (a[2] == 'r' ? 4 : 8) : a[0] == 'S' ? 9 : a[0] == 'O' ? 10 : a[0] == 'N' ? 11 : 12; h = two(b); mi = two(b + 3); s = two(b + 6); }
    uint16_t year() const { return 2000U + y; }
    uint8_t month() const { return mo; }
    uint8_t day() const { return d; }
    uint8_t hour() const { return h; }
    uint8_t twelveHour() const { return h % 12 ? h % 12 : 12; }
    uint8_t isPM() const { return h >= 12; }
    uint8_t minute() const { return mi; }
    uint8_t second() const { return s; }
    uint8_t dayOfTheWeek() const { return (daysSince2000() + 6) % 7; }
    uint32_t secondstime() const { return ((daysSince2000() * 24UL + h) * 60 + mi) * 60 + s; }
    uint32_t unixtime() const { return secondstime() + 946684800UL; }
    DateTime operator+(const TimeSpan& t) const { return DateTime(unixtime() + t.totalseconds()); }
    DateTime operator-(const TimeSpan& t) const { return DateTime(unixtime() - t.totalseconds()); }
    TimeSpan operator-(const DateTime& o) const { return TimeSpan((int32_t)(unixtime() - o.unixtime())); }
    bool operator<(const DateTime& o) const { return unixtime() < o.unixtime(); }
    bool operator>(const DateTime& o) const { return unixtime() > o.unixtime(); }
    bool operator==(const DateTime& o) const { return unixtime() == o.unixtime(); }
};
inline uint8_t __bcd(uint8_t v) { return v + 6 * (v / 10); }
inline uint8_t __plain(uint8_t v) { return v - 6 * (v >> 4); }
class __RTC {
protected:
    uint8_t get(uint8_t r) { Wire.beginTransmission(0x68); Wire.write(r); Wire.endTransmission(); Wire.requestFrom(0x68, 1); return Wire.read(); }
    void put(uint8_t r, uint8_t v) { Wire.beginTransmission(0x68); Wire.write(r); Wire.write(v); Wire.endTransmission(); }
public:
    bool begin(TwoWire* w = &Wire) { Wire.begin(); Wire.beginTransmission(0x68); return Wire.endTransmission() == 0; }
    void adjust(const DateTime& t) { Wire.beginTransmission(0x68); Wire.write((uint8_t)0); Wire.write(__bcd(t.second())); Wire.write(__bcd(t.minute())); Wire.write(__bcd(t.hour())); Wire.write((uint8_t)(t.dayOfTheWeek() + 1)); Wire.write(__bcd(t.day())); Wire.write(__bcd(t.month())); Wire.write(__bcd(t.year() - 2000U)); Wire.endTransmission(); }
    DateTime now() { Wire.beginTransmission(0x68); Wire.write((uint8_t)0); Wire.endTransmission(); Wire.requestFrom(0x68, 7); uint8_t s = __plain(Wire.read() & 0x7F), m = __plain(Wire.read()), h = __plain(Wire.read()); Wire.read(); uint8_t d = __plain(Wire.read()), mo = __plain(Wire.read() & 0x7F), y = __plain(Wire.read()); return DateTime(2000U + y, mo, d, h, m, s); }
};
enum Ds3231SqwPinMode { DS3231_OFF = 0x1C, DS3231_SquareWave1Hz = 0x00, DS3231_SquareWave1kHz = 0x08, DS3231_SquareWave4kHz = 0x10, DS3231_SquareWave8kHz = 0x18 };
enum Ds3231Alarm1Mode { DS3231_A1_PerSecond = 0x0F, DS3231_A1_Second = 0x0E, DS3231_A1_Minute = 0x0C, DS3231_A1_Hour = 0x08, DS3231_A1_Date = 0x00 };
class RTC_DS3231 : public __RTC {
public:
    bool lostPower() { return get(0x0F) >> 7; }
    void adjust(const DateTime& t) { __RTC::adjust(t); put(0x0F, get(0x0F) & 0x7F); }
    float getTemperature() { int8_t h = get(0x11); return h + (get(0x12) >> 6) * 0.25; }
    void writeSqwPinMode(Ds3231SqwPinMode m) { put(0x0E, (get(0x0E) & ~0x1C) | m); }
    bool setAlarm1(const DateTime& t, Ds3231Alarm1Mode m) { put(0x07, __bcd(t.second()) | (m & 1) << 7); put(0x08, __bcd(t.minute()) | (m & 2) << 6); put(0x09, __bcd(t.hour()) | (m & 4) << 5); put(0x0A, __bcd(t.day()) | (m & 8) << 4); put(0x0E, get(0x0E) | 5); return true; }
    void clearAlarm(uint8_t n) { put(0x0F, get(0x0F) & ~(1 << (n - 1))); }
    void disableAlarm(uint8_t n) { put(0x0E, get(0x0E) & ~(1 << (n - 1))); }
    bool alarmFired(uint8_t n) { return get(0x0F) >> (n - 1) & 1; }
};
enum Ds1307SqwPinMode { DS1307_OFF = 0x00, DS1307_ON = 0x80, DS1307_SquareWave1HZ = 0x10, DS1307_SquareWave4kHz = 0x11, DS1307_SquareWave8kHz = 0x12, DS1307_SquareWave32kHz = 0x13 };
class RTC_DS1307 : public __RTC {
public:
    bool isrunning() { return !(get(0) >> 7); }
    void writeSqwPinMode(Ds1307SqwPinMode m) { put(7, m); }
    uint8_t readnvram(uint8_t a) { return get(a + 8); }
    void writenvram(uint8_t a, uint8_t v) { put(a + 8, v); }
};
