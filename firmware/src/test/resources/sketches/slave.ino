#include <Wire.h>
#include <SoftwareSerial.h>
SoftwareSerial soft(10, 11); char got[20]; volatile int n = 0; String line;
void receive(int k) { n = 0; while (Wire.available()) got[n++] = Wire.read(); }
void request() { Wire.write("answer"); }
void setup() { Serial.begin(115200); Wire.begin(8); Wire.onReceive(receive); Wire.onRequest(request); soft.begin(9600); }
void loop() { if (n) { Serial.print(n); Serial.print(" bytes, last "); Serial.println((int)got[n - 1]); n = 0; }
  while (soft.available()) { char c = soft.read(); if (c == '\n') { line.trim(); Serial.println("[" + line + "]"); soft.println("ok " + String(line.length())); line = ""; } else line += c; } }
