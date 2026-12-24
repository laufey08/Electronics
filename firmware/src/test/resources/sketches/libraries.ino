#include <Wire.h>
#include <SPI.h>
#include <EEPROM.h>
#include <Servo.h>
#include <LiquidCrystal.h>
#include <SoftwareSerial.h>
#include <Stepper.h>
#if NUM_DIGITAL_PINS > 10
Servo s; LiquidCrystal lcd(12, 11, 5, 4, 3, 2); SoftwareSerial soft(8, 7); Stepper m(200, 8, 9, 10, 11);
#else
Servo s; SoftwareSerial soft(3, 4);
#endif
struct Cfg { int a; float b; } cfg = {5, 1.5};
void setup() {
  EEPROM.put(0, cfg); cfg.a = 0; EEPROM.get(0, cfg); EEPROM[10] = 7; EEPROM[10] += 3;
  soft.begin(9600); soft.println("soft"); soft.print(cfg.a); soft.print(' '); soft.println(EEPROM[10]);
  s.attach(6); s.write(90);
  Wire.begin(); Wire.beginTransmission(0x27); Wire.write(1); int e = Wire.endTransmission(); soft.println(e); soft.println(Wire.requestFrom(0x27, 2));
  SPI.begin(); SPI.beginTransaction(SPISettings(1000000, MSBFIRST, SPI_MODE0)); SPI.transfer(0x55); SPI.endTransaction();
#if NUM_DIGITAL_PINS > 10
  lcd.begin(16, 2); lcd.print("Hi"); lcd.setCursor(0, 1); lcd.print(3.5); m.setSpeed(60); m.step(5);
#endif
  soft.println("end");
}
void loop() { }
