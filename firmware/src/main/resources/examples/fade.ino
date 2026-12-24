// LED with a resistor of 330 ohms from the pin to GND.
// The pin only knows on and off. It switches so fast that
// the eye sees the average: that is PWM.

#if defined(__AVR_ATtiny85__)
const int led = 0;
#else
const int led = 9;
#endif

int level = 0;
int change = 5;

void setup() {
  pinMode(led, OUTPUT);
}

void loop() {
  analogWrite(led, level);
  level += change;
  if (level <= 0 || level >= 255) change = -change;
  delay(20);
}
