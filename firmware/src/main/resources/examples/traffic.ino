// Three LEDs, each with a resistor of 330 ohms to GND.

const int red = 10, yellow = 9, green = 8;

void show(bool r, bool y, bool g, int ms) {
  digitalWrite(red, r);
  digitalWrite(yellow, y);
  digitalWrite(green, g);
  delay(ms);
}

void setup() {
  pinMode(red, OUTPUT);
  pinMode(yellow, OUTPUT);
  pinMode(green, OUTPUT);
}

void loop() {
  show(1, 0, 0, 3000);
  show(1, 1, 0, 1000);
  show(0, 0, 1, 3000);
  show(0, 1, 0, 1000);
}
