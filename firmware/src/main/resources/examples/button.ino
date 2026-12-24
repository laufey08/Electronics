// Button between pin 2 and GND.
// The pull-up resistor inside the chip holds the pin high
// until the button pulls it down, so "pressed" reads LOW.

const int button = 2;

void setup() {
  pinMode(button, INPUT_PULLUP);
  pinMode(LED_BUILTIN, OUTPUT);
}

void loop() {
  bool pressed = digitalRead(button) == LOW;
  digitalWrite(LED_BUILTIN, pressed ? HIGH : LOW);
}
