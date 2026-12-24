// Potentiometer: outer pins to 5V and GND, middle pin to A0.
// Open Serial to read the numbers, or switch it to Curves.

void setup() {
  Serial.begin(9600);
}

void loop() {
  int reading = analogRead(A0);          // 0 to 1023
  float volts = reading * 5.0 / 1024;
  Serial.print("reading:");
  Serial.print(reading);
  Serial.print(" volts:");
  Serial.println(volts);
  delay(100);
}
