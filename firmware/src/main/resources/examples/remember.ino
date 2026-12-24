// The EEPROM keeps its bytes without power.
// Press Reset and watch the number.

#include <EEPROM.h>

void setup() {
  Serial.begin(9600);
  byte starts = EEPROM.read(0);
  if (starts == 255) starts = 0;        // never written
  starts++;
  EEPROM.write(0, starts);
  Serial.print("Started ");
  Serial.print(starts);
  Serial.println(" times");
}

void loop() {
}
