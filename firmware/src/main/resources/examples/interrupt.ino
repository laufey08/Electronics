// Button between pin 2 and GND. The program is busy waiting,
// and still no press is missed: the pin interrupts it.

volatile int events = 0;

void pressed() {
  events++;
}

void setup() {
  pinMode(2, INPUT_PULLUP);
  attachInterrupt(digitalPinToInterrupt(2), pressed, FALLING);
  Serial.begin(9600);
}

void loop() {
  delay(1000);
  noInterrupts();
  int seen = events;
  events = 0;
  interrupts();
  Serial.print("In the last second: ");
  Serial.println(seen);
}
