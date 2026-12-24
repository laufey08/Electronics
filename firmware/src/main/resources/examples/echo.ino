// Type on, off or a number in the serial monitor.

void setup() {
  pinMode(LED_BUILTIN, OUTPUT);
  Serial.begin(9600);
  Serial.println("Type on, off, or how often to blink");
}

void loop() {
  if (Serial.available() == 0) return;
  String word = Serial.readStringUntil('\n');
  word.trim();
  if (word == "on") {
    digitalWrite(LED_BUILTIN, HIGH);
  } else if (word == "off") {
    digitalWrite(LED_BUILTIN, LOW);
  } else {
    int times = word.toInt();
    for (int i = 0; i < times; i++) {
      digitalWrite(LED_BUILTIN, HIGH);
      delay(150);
      digitalWrite(LED_BUILTIN, LOW);
      delay(150);
    }
  }
  Serial.print("Done: ");
  Serial.println(word);
}
