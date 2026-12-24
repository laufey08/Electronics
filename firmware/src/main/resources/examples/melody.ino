// Speaker or piezo between pin 8 and GND.
// A speaker of 8 ohms needs a resistor of 100 ohms in front.

const int speaker = 8;
const int notes[] = { 262, 294, 330, 349, 392, 392, 440, 440, 440, 440, 392 };
const int beats[] = { 1, 1, 1, 1, 2, 2, 1, 1, 1, 1, 4 };
const int count = sizeof(notes) / sizeof(notes[0]);

void setup() {
}

void loop() {
  for (int i = 0; i < count; i++) {
    int ms = beats[i] * 200;
    tone(speaker, notes[i], ms * 9 / 10);
    delay(ms);
  }
  delay(1000);
}
