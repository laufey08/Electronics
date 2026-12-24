// 74HC595: DS (14) to pin 11, SHCP (11) to pin 13, STCP (12) to pin 10,
// OE (13) and GND to GND, MR (10) and VCC to 5V.
// LEDs with resistors from Q0 to Q7 to GND.

const int data = 11, clock = 13, latch = 10;

void setup() {
  pinMode(data, OUTPUT);
  pinMode(clock, OUTPUT);
  pinMode(latch, OUTPUT);
}

void loop() {
  for (int n = 0; n < 256; n++) {
    digitalWrite(latch, LOW);
    shiftOut(data, clock, MSBFIRST, n);
    digitalWrite(latch, HIGH);          // all eight change together
    delay(200);
  }
}
