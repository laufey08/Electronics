#include <Wire.h>
#include <SoftwareSerial.h>
SoftwareSerial soft(10, 11);
void setup() { Serial.begin(115200); Wire.begin(); soft.begin(9600); delay(20);
  Wire.beginTransmission(8); Wire.write("hello "); Wire.write(42); Serial.println(Wire.endTransmission());
  Wire.beginTransmission(9); Serial.println(Wire.endTransmission());
  int n = Wire.requestFrom(8, 6); Serial.println(n); while (Wire.available()) Serial.print((char)Wire.read()); Serial.println();
  Wire.setClock(400000); Wire.beginTransmission(8); Wire.write('x'); Wire.endTransmission(false); n = Wire.requestFrom(8, 3); Serial.println(n); while (Wire.available()) Serial.print((char)Wire.read()); Serial.println();
  soft.println("over two pins"); soft.print(12.5); soft.println('!');
}
void loop() { while (soft.available()) Serial.write(soft.read()); }
