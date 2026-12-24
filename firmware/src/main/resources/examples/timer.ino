// Timer 1 counts the clock divided by 256 up to OCR1A and
// calls the function below, whatever loop() is doing.

volatile bool on = false;

ISR(TIMER1_COMPA_vect) {
  on = !on;
  digitalWrite(LED_BUILTIN, on);
}

void setup() {
  pinMode(LED_BUILTIN, OUTPUT);
  noInterrupts();
  TCCR1A = 0;
  TCCR1B = (1 << WGM12) | (1 << CS12);  // compare mode, clock / 256
  TCNT1 = 0;
  OCR1A = F_CPU / 256 / 2 - 1;          // twice a second
  TIMSK1 = 1 << OCIE1A;
  interrupts();
}

void loop() {
}
