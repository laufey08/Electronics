#include <SPI.h>
#include <SD.h>
#include <LiquidCrystal_I2C.h>
#include <Adafruit_GFX.h>
#include <Adafruit_SSD1306.h>
#include <LedControl.h>
#include <TM1637Display.h>
#include <Adafruit_NeoPixel.h>
#include <OneWire.h>
#include <DallasTemperature.h>
#include <DHT.h>
#include <Adafruit_BMP280.h>
#include <MPU6050.h>
#include <HX711.h>
#include <RTClib.h>
#include <Keypad.h>
#include <RF24.h>
#include <MFRC522.h>
#include <NewPing.h>
LiquidCrystal_I2C lcd(0x27, 16, 2); LedControl matrix(5, 6, 7, 1); TM1637Display clockFace(8, 9); Adafruit_NeoPixel lights(8, 4);
OneWire bus(3); DallasTemperature warm(&bus); DHT dht(2, DHT11); Adafruit_BMP280 bmp; MPU6050 mpu; HX711 scale; RTC_DS3231 rtc; RTC_DS1307 rtc2;
char keys[2][2] = {{'1', '2'}, {'3', 'A'}}; byte rows[2] = {2, 3}, cols[2] = {4, 5}; Keypad pad(makeKeymap(keys), rows, cols, 2, 2); RF24 radio(9, 10); MFRC522 card(10, 9); NewPing ping(6, 7, 200);
void setup() {
  lcd.init(); lcd.print("a"); matrix.setRow(0, 0, 1); clockFace.showNumberDec(12); lights.begin(); lights.show(); warm.begin(); dht.begin(); bmp.begin(0x76); mpu.initialize(); scale.begin(2, 3); rtc.begin(); rtc2.begin(); radio.begin(); card.PCD_Init();
  if (SD.begin(4)) { File f = SD.open("a.txt", FILE_WRITE); f.println(ping.ping_cm()); f.close(); }
}
void loop() {
  int16_t x, y, z; mpu.getAcceleration(&x, &y, &z); DateTime t = rtc.now(); lcd.print(t.hour()); lcd.print(warm.getTempCByIndex(0)); lcd.print(dht.readHumidity()); lcd.print(bmp.readPressure()); lcd.print(scale.read()); lcd.print(pad.getKey()); lcd.print(rtc2.now().second());
}
