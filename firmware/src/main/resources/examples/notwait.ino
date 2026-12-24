// While delay() waits, the chip does nothing else.
// Looking at the clock instead lets it do two things at once.
// Button between pin 2 and GND: it changes the speed.

const int button = 2;
unsigned long last = 0;
unsigned long pause = 500;
bool on = false;

void setup() {
  pinMode(LED_BUILTIN, OUTPUT);
  pinMode(button, INPUT_PULLUP);
}

void loop() {
  pause = digitalRead(button) == LOW ? 100 : 500;
  if (millis() - last >= pause) {
    last = millis();
    on = !on;
    digitalWrite(LED_BUILTIN, on);
  }
}
