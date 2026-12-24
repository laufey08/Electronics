volatile int hits = 0; void hit() { hits++; }
void setup() {
  Serial.begin(115200); pinMode(4, INPUT_PULLUP); attachInterrupt(digitalPinToInterrupt(2), hit, RISING);
  analogWrite(6, 64); analogWrite(9, 128); analogWrite(3, 200); pinMode(8, OUTPUT); tone(8, 440);
  Serial.println(analogRead(A0)); Serial.println(analogRead(A1)); Serial.println(digitalRead(4));
  unsigned long a = micros(); delay(10); Serial.println(micros() - a); a = micros(); delayMicroseconds(500); Serial.println(micros() - a);
  a = micros(); for (int i = 0; i < 100; i++) digitalWrite(13, i & 1); Serial.println(micros() - a);
}
void loop() {
  while (Serial.available()) { long v = Serial.parseInt(); Serial.print("got "); Serial.println(v * 2); }
  static unsigned long last; if (millis() - last >= 100) { last = millis(); Serial.println(hits); }
}
