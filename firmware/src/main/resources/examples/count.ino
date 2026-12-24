// Button between pin 2 and GND.
// Its contact bounces for some milliseconds. A change only
// counts when it has lasted for 20 ms.

const int button = 2;
int steady = HIGH;
int before = HIGH;
unsigned long since = 0;
int presses = 0;

void setup() {
  pinMode(button, INPUT_PULLUP);
  Serial.begin(9600);
}

void loop() {
  int now = digitalRead(button);
  if (now != before) {
    before = now;
    since = millis();
  }
  if (now != steady && millis() - since > 20) {
    steady = now;
    if (steady == LOW) {
      presses++;
      Serial.print("Presses: ");
      Serial.println(presses);
    }
  }
}
