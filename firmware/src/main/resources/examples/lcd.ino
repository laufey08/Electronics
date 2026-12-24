// LCD with a parallel port: RS to 12, E to 11, D4 to D7 to 5, 4, 3, 2,
// RW to GND, and a potentiometer on V0 for the contrast.

#include <LiquidCrystal.h>

LiquidCrystal lcd(12, 11, 5, 4, 3, 2);

void setup() {
  lcd.begin(16, 2);
  lcd.print("Hello, circuit!");
}

void loop() {
  lcd.setCursor(0, 1);
  lcd.print(millis() / 1000);
  lcd.print(" s");
  delay(200);
}
