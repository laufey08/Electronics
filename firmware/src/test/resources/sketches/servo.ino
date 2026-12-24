#include <Servo.h>
Servo a, b; void setup() { a.attach(3); b.attach(4); a.write(90); b.writeMicroseconds(1000); } void loop() { }
