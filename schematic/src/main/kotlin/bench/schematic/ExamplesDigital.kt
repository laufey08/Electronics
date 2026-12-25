package bench.schematic

private const val H = 3
private fun code(text: String) = text.trimIndent().trim() + "\n"

internal val LOGIC = listOf(
    ex("Logic", "xor", "XOR from four NAND gates", "The output is high when the inputs differ. Any logic at all can be built from NAND gates.", listOf("V(a)", "V(b)", "V(y)")) {
        part("V1", "vsource", -6, 6, v = arrayOf("value" to "PULSE(0 5 2u 10n 10n 2u 4u)")); part("V2", "vsource", 7, 17, v = arrayOf("value" to "PULSE(0 5 4u 10n 10n 4u 8u)")); part("U1", "74HC00", 16, 8); unit("U1", 1, 29, 1); unit("U1", 2, 29, 15); unit("U1", 3, 41, 8); unit("U1", 4, 52, 2); part("V3", "vsource", 60, 2, v = arrayOf("value" to "5"))
        tie("a", "V1.+ U1.1A U1.2A"); tie("b", "V2.+ U1.1B U1.3B"); wire("U1.1Y U1.2B U1.3A"); wire("U1.2Y U1.4A"); wire("U1.3Y U1.4B"); tie("y", "U1.4Y"); vcc("5V", "U1.VCC V3.+"); gnd("V1.- V2.- U1.GND V3.-"); run(".tran 16u") },
    ex("Logic", "dlatch", "One bit of memory", "While enable is high the output follows the data. When it goes low, the last two gates hold each other in place and keep the bit.", listOf("V(data)", "V(enable)", "V(q)")) {
        part("V1", "vsource", 0, 6, v = arrayOf("value" to "PULSE(0 5 2.5u 10n 10n 4u 7u)")); part("V2", "vsource", 7, 17, v = arrayOf("value" to "PULSE(5 0 1u 10n 10n 3u 4u)")); part("U1", "74HC00", 18, 1); unit("U1", 1, 18, 15); unit("U1", 2, 33, 2); unit("U1", 3, 33, 14); unit("U1", 4, 46, 2); part("V3", "vsource", 54, 2, v = arrayOf("value" to "5"))
        tie("data", "V1.+ U1.1A"); tie("enable", "V2.+ U1.1B U1.2B"); wire("U1.1Y U1.3A U1.2A"); wire("U1.2Y U1.4B"); tie("q", "U1.3Y U1.4A"); wire("U1.4Y U1.3B"); vcc("5V", "U1.VCC V3.+"); gnd("V1.- V2.- U1.GND V3.-"); run(".tran 16u") },
    ex("Logic", "divide", "Divide by two and by four", "A flip-flop whose inverted output goes back to its input changes at every second edge only. Two of them divide by four.", listOf("V(clk)", "V(half)", "V(quarter)")) {
        part("V1", "vsource", -8, 12, v = arrayOf("value" to "PULSE(0 5 1u 10n 10n 1u 2u)")); part("U1", "74HC74", 16, 5); part("V2", "vsource", 34, 6, v = arrayOf("value" to "5"))
        tie("clk", "V1.+ U1.1CLK"); wire("U1.1nQ U1.1D"); tie("half", "U1.1Q"); wire("U1.1nQ U1.2CLK"); wire("U1.2nQ U1.2D"); tie("quarter", "U1.2Q"); vcc("5V", "U1.1nPRE U1.1nCLR U1.2nPRE U1.2nCLR U1.VCC V2.+"); gnd("V1.- U1.GND V2.-"); run(".tran 20u uic") },
    ex("Logic", "adder", "Four-bit adder", "Switches 1 to 4 set one number, 5 to 8 the other, the first switch counting 1, the next 2, 4 and 8. The lights show the sum.", listOf("V(s1)", "V(s2)", "V(s4)", "V(s8)", "V(s16)")) {
        part("SW1", "dip_8", 0, 8, v = arrayOf("s1" to "on", "s2" to "on", "s6" to "on", "s7" to "on")); part("RN1", "resistor_network", 15, 27, mirror = true); part("U1", "74HC283", 28, 8); part("DS1", "bargraph", 52, 11); part("RN2", "resistor_network", 68, 9, mirror = true, v = arrayOf("value" to "470")); part("V1", "vsource", 84, 8, v = arrayOf("value" to "5"))
        val from = listOf("16", "15", "14", "13", "12", "11", "10", "9"); val to = listOf("A1", "A2", "A3", "A4", "B1", "B2", "B3", "B4"); for (i in 0..7) wire("SW1.${from[i]} U1.${to[i]} RN1.R${i + 1}")
        listOf("S1" to "s1", "S2" to "s2", "S3" to "s4", "S4" to "s8", "C4" to "s16").forEachIndexed { i, (pin, n) -> tie(n, "U1.$pin DS1.A${i + 1}") }; for (i in 1..5) wire("DS1.K$i RN2.R$i")
        vcc("5V", (1..8).joinToString(" ") { "SW1.$it" } + " U1.VCC V1.+"); gnd("U1.C0 U1.GND RN1.COM RN2.COM V1.-"); run(".dc V1 4.5 5.5 0.1", ".op") },
    ex("Logic", "chaser", "Running light", "The 555 gives the beat and the 4017 passes one light on at each beat. The LEDs can share one resistor, because only one is on at a time.", listOf("V(clk)", "V(q0)", "V(q9)")) {
        part("U1", "NE555", 14, 6); part("R1", "resistor", 2, -2, v = arrayOf("value" to "1k")); part("R2", "resistor", 2, 8, v = arrayOf("value" to "68k")); part("C1", "capacitor_electrolytic", 2, 17, v = arrayOf("value" to "1u")); part("C2", "capacitor", 24, 13, v = arrayOf("value" to "10n")); part("U2", "CD4017", 36, 12); part("DS1", "bargraph", 54, 9); part("R3", "resistor", 64, 24, v = arrayOf("value" to "330")); part("V1", "vsource", 72, 5, v = arrayOf("value" to "5"))
        wire("R1.2 R2.1 U1.DIS"); wire("R2.2 C1.+ U1.THR U1.TRIG"); wire("U1.CTRL C2.1"); tie("clk", "U1.OUT U2.CLK"); for (i in 0..9) if (i % 9 == 0) tie("q$i", "U2.Q$i DS1.A${i + 1}") else wire("U2.Q$i DS1.A${i + 1}"); wire((1..10).joinToString(" ") { "DS1.K$it" } + " R3.1")
        vcc("5V", "R1.1 U1.RST U1.VCC U2.VDD V1.+"); gnd("C1.- U1.GND C2.2 U2.INH U2.RST U2.VSS R3.2 V1.-"); run(".tran 0 1 0 0.5m uic") },
    ex("Logic", "digit", "Counting display", "The 4026 counts the beats of the 555 and lights the right bars of the digit by itself.", listOf("V(clk)", "V(sa)", "V(sb)")) {
        part("U1", "NE555", 14, 6); part("R1", "resistor", 2, -2, v = arrayOf("value" to "1k")); part("R2", "resistor", 2, 8, v = arrayOf("value" to "33k")); part("C1", "capacitor_electrolytic", 2, 17, v = arrayOf("value" to "10u")); part("C2", "capacitor", 24, 13, v = arrayOf("value" to "10n")); part("U2", "CD4026", 36, 9); part("DS1", "seg7_1_cc", 78, 7); part("V1", "vsource", 93, 3, v = arrayOf("value" to "5"))
        "abcdefg".forEachIndexed { i, c -> part("R${i + 3}", "resistor", 56, 4 * i - 6, H, v = arrayOf("value" to "470")) }
        wire("R1.2 R2.1 U1.DIS"); wire("R2.2 C1.+ U1.THR U1.TRIG"); wire("U1.CTRL C2.1"); tie("clk", "U1.OUT U2.CLK"); "abcdefg".forEachIndexed { i, c -> if (c < 'c') tie("s$c", "U2.$c R${i + 3}.1") else wire("U2.$c R${i + 3}.1"); wire("R${i + 3}.2 DS1.$c") }
        vcc("5V", "R1.1 U1.RST U1.VCC U2.DEI U2.VDD V1.+"); gnd("C1.- U1.GND C2.2 U2.INH U2.RST U2.VSS DS1.CC V1.-"); run(".tran 0 3 0 1m uic") },
)

internal val ARDUINO = listOf(
    ex("Arduino", "traffic", "Traffic light", "Three lamps take turns, as on the street.", listOf("V(red)", "V(yellow)", "V(green)")) {
        part("U1", "arduino_uno", 0, 0); listOf("led_red", "led_yellow", "led_green").forEachIndexed { i, d -> part("R${i + 1}", "resistor", 16, 13 - 8 * i, H, v = arrayOf("value" to "330")); part("D${i + 1}", d, 25, 13 - 8 * i, H) }
        tie("red", "U1.D10 R1.1"); tie("yellow", "U1.D9 R2.1"); tie("green", "U1.D8 R3.1"); for (i in 1..3) wire("R$i.2 D$i.A"); gnd("U1.GND D1.K D2.K D3.K")
        program("U1", "traffic.ino", bench.firmware.Sample.of("traffic").text); run(".tran 20m") },
    ex("Arduino", "presses", "Count presses", "Press the button and watch the serial monitor. The contact bounces, and the program makes sure that each press counts once.", listOf("V(button)")) {
        part("U1", "arduino_uno", 0, 0); part("SW1", "pushbutton", 14, -4); tie("button", "U1.D2 SW1.A"); gnd("U1.GND SW1.B"); program("U1", "presses.ino", bench.firmware.Sample.of("count").text); run(".tran 20m") },
    ex("Arduino", "melody", "Melody", "The Arduino plays a tune. Turn the sound of the tablet on.", listOf("V(tone)")) {
        part("U1", "arduino_uno", 0, 0); part("R1", "resistor", 13, 3, H, v = arrayOf("value" to "100")); part("LS1", "speaker", 22, 9); tie("tone", "U1.D8 R1.1"); wire("R1.2 LS1.1"); gnd("U1.GND LS1.2"); program("U1", "melody.ino", bench.firmware.Sample.of("melody").text); run(".tran 20m") },
    ex("Arduino", "steer", "Servo follows a knob", "The Arduino measures the knob and turns the servo to the same angle.", listOf("V(knob)", "V(arm)")) {
        part("U1", "arduino_uno", 0, 0); part("RV1", "potentiometer", -18, -3, 2, true, v = arrayOf("value" to "10k")); part("M1", "servo_sg90", 24, 7); tie("knob", "RV1.W U1.A0"); tie("arm", "U1.D9 M1.SIG"); vcc("5V", "U1.5V RV1.2 M1.VCC"); gnd("U1.GND RV1.1 M1.GND")
        program("U1", "steer.ino", code("""
            // The servo follows the knob.
            #include <Servo.h>

            Servo arm;

            void setup() {
              arm.attach(9);
            }

            void loop() {
              int turn = analogRead(A0);                // 0 to 1023
              arm.write(map(turn, 0, 1023, 0, 180));    // 0 to 180 degrees
              delay(15);
            }
        """)); run(".tran 60m") },
    ex("Arduino", "shift", "Eight lights on three wires", "The 74HC595 takes the bits one after another and shows them all at once. Here it counts in binary.", listOf("V(data)", "V(clock)", "V(latch)")) {
        part("U1", "arduino_uno", 0, 0); part("U2", "74HC595", 20, 5); part("DS1", "bargraph", 40, 4); part("RN1", "resistor_network", 56, 2, mirror = true, v = arrayOf("value" to "470"))
        tie("data", "U1.D11 U2.SER"); tie("clock", "U1.D13 U2.SRCLK"); tie("latch", "U1.D10 U2.RCLK"); "ABCDEFGH".forEachIndexed { i, c -> wire("U2.Q$c DS1.A${i + 1}"); wire("DS1.K${i + 1} RN1.R${i + 1}") }
        vcc("5V", "U1.5V U2.VCC U2.nSRCLR"); gnd("U1.GND U2.GND U2.nOE RN1.COM"); program("U1", "shift.ino", bench.firmware.Sample.of("shift").text); run(".tran 20m") },
    ex("Arduino", "weather", "Weather station", "Temperature and humidity on a small display. Press play and move the sliders of the sensor.", listOf("V(bus)")) {
        part("U1", "arduino_uno", 0, 0); part("U2", "dht22", 24, -8); part("DS1", "oled_ssd1306", -34, 6); part("R1", "resistor", 15, -14, v = arrayOf("value" to "10k"))
        tie("bus", "U1.D2 U2.DATA R1.2"); wire("U1.A4 DS1.SDA"); wire("U1.A5 DS1.SCL"); vcc("5V", "U1.5V U2.VCC DS1.VCC R1.1"); gnd("U1.GND U2.GND DS1.GND")
        program("U1", "weather.ino", code("""
            #include <DHT.h>
            #include <Adafruit_SSD1306.h>

            DHT sensor(2, DHT22);
            Adafruit_SSD1306 display(128, 64, &Wire);

            void setup() {
              sensor.begin();
              display.begin(SSD1306_SWITCHCAPVCC, 0x3C);
              display.setTextColor(SSD1306_WHITE);
              delay(1000);     // the sensor needs a second to wake up
            }

            void loop() {
              float warm = sensor.readTemperature();
              float damp = sensor.readHumidity();
              display.clearDisplay();
              display.setTextSize(2);
              display.setCursor(0, 8);
              display.print(warm, 1);
              display.println(" C");
              display.setCursor(0, 36);
              display.print(damp, 0);
              display.println(" %");
              display.display();
              delay(2000);     // the sensor needs two seconds between readings
            }
        """)); run(".tran 1.1") },
    ex("Arduino", "clock", "Clock", "The DS3231 keeps the time, even while the Arduino is off. The display shows hours and minutes.", listOf("V(sda)", "V(scl)")) {
        part("U1", "arduino_uno", 0, 0); part("U2", "ds3231", -26, 6, mirror = true); part("DS1", "tm1637_clock", 28, -8)
        tie("sda", "U1.A4 U2.SDA"); tie("scl", "U1.A5 U2.SCL"); wire("U1.D2 DS1.CLK"); wire("U1.D3 DS1.DIO"); vcc("5V", "U1.5V U2.VCC DS1.VCC"); gnd("U1.GND U2.GND DS1.GND")
        program("U1", "clock.ino", code("""
            #include <RTClib.h>
            #include <TM1637Display.h>

            RTC_DS3231 rtc;
            TM1637Display display(2, 3);   // CLK, DIO

            void setup() {
              rtc.begin();
              display.setBrightness(5);
            }

            void loop() {
              DateTime now = rtc.now();
              // The dots in the middle blink once a second.
              uint8_t dots = now.second() % 2 ? 0b01000000 : 0;
              display.showNumberDecEx(now.hour() * 100 + now.minute(), dots, true);
              delay(100);
            }
        """)); run(".tran 60m") },
    ex("Arduino", "rainbow", "Rainbow", "Eight coloured lights on a single wire. Each one takes its colour from the message and passes the rest on.", listOf("V(din)")) {
        part("U1", "arduino_uno", 0, 0); part("DS1", "ws2812_stick", 32, -1); part("R1", "resistor", 13, -1, H, v = arrayOf("value" to "330")); tie("din", "U1.D6 R1.1"); wire("R1.2 DS1.DIN"); vcc("5V", "U1.5V DS1.5V"); gnd("U1.GND DS1.GND")
        program("U1", "rainbow.ino", code("""
            #include <Adafruit_NeoPixel.h>

            Adafruit_NeoPixel strip(8, 6, NEO_GRB + NEO_KHZ800);
            byte turn = 0;

            // 0 to 255 goes once around the colours.
            uint32_t wheel(byte at) {
              if (at < 85) return strip.Color(255 - at * 3, at * 3, 0);
              if (at < 170) { at -= 85; return strip.Color(0, 255 - at * 3, at * 3); }
              at -= 170;
              return strip.Color(at * 3, 0, 255 - at * 3);
            }

            void setup() {
              strip.begin();
              strip.setBrightness(80);
            }

            void loop() {
              for (int i = 0; i < 8; i++) strip.setPixelColor(i, wheel(turn + i * 32));
              strip.show();
              turn += 4;
              delay(30);
            }
        """)); run(".tran 40m") },
    ex("Arduino", "lock", "Door lock with a code", "Type 1 2 3 4 on the keypad while the circuit runs. The right code turns the servo, a wrong one is refused.", listOf("V(arm)")) {
        part("U1", "arduino_uno", 0, 0); part("SW1", "keypad_4x4", 34, -12); part("DS1", "lcd_16x2_i2c", -40, 6); part("M1", "servo_sg90", 26, 13)
        for (i in 1..4) wire("U1.D${i + 1} SW1.R$i"); for (i in 1..4) wire("U1.D${i + 5} SW1.C$i"); tie("arm", "U1.D10 M1.SIG"); wire("U1.A4 DS1.SDA"); wire("U1.A5 DS1.SCL"); vcc("5V", "U1.5V DS1.VCC M1.VCC"); gnd("U1.GND DS1.GND M1.GND")
        program("U1", "lock.ino", code("""
            #include <Keypad.h>
            #include <LiquidCrystal_I2C.h>
            #include <Servo.h>

            const char secret[] = "1234";

            char keys[4][4] = {
              { '1', '2', '3', 'A' },
              { '4', '5', '6', 'B' },
              { '7', '8', '9', 'C' },
              { '*', '0', '#', 'D' }
            };
            byte rows[4] = { 2, 3, 4, 5 };
            byte cols[4] = { 6, 7, 8, 9 };
            Keypad pad = Keypad(makeKeymap(keys), rows, cols, 4, 4);
            LiquidCrystal_I2C lcd(0x27, 16, 2);
            Servo bolt;
            char typed[5];
            byte count = 0;

            void ask() {
              count = 0;
              lcd.clear();
              lcd.print("Code:");
              lcd.setCursor(0, 1);
            }

            void setup() {
              lcd.init();
              lcd.backlight();
              bolt.attach(10);
              bolt.write(0);
              ask();
            }

            void loop() {
              char key = pad.getKey();
              if (!key) return;
              typed[count++] = key;
              lcd.print('*');
              if (count < 4) return;
              typed[4] = 0;
              lcd.clear();
              if (strcmp(typed, secret) == 0) {
                lcd.print("Open");
                bolt.write(90);
                delay(2000);
                bolt.write(0);
              } else {
                lcd.print("Wrong code");
                delay(1000);
              }
              ask();
            }
        """)); run(".tran 60m") },
    ex("Arduino", "stepper", "Stepper motor", "Four coils are switched on in turn and pull the shaft round step by step. The ULN2003 supplies the current that the Arduino cannot.", listOf("V(in1)", "V(in2)", "V(in3)", "V(in4)")) {
        part("U1", "arduino_uno", 0, 0); part("U2", "ULN2003", 20, 7); part("M1", "stepper_28byj", 44, 4); part("V1", "vsource", 66, 6, v = arrayOf("value" to "5"))
        for (i in 1..4) tie("in$i", "U1.D${i + 7} U2.${i}B"); wire("U2.1C M1.BLUE"); wire("U2.2C M1.PINK"); wire("U2.3C M1.YELLOW"); wire("U2.4C M1.ORANGE"); vcc("5V", "V1.+ M1.RED U2.COM"); gnd("U1.GND U2.GND V1.- U2.5B U2.6B U2.7B")
        program("U1", "stepper.ino", code("""
            // One turn to the right, one to the left.
            #include <Stepper.h>

            const int turn = 2048;               // steps for one turn of the shaft
            Stepper motor(turn, 8, 10, 9, 11);   // the coils in the order in which they follow

            void setup() {
              motor.setSpeed(6);                 // turns per minute
            }

            void loop() {
              motor.step(turn);
              delay(500);
              motor.step(-turn);
              delay(500);
            }
        """)); run(".tran 40m") },
    ex("Arduino", "direction", "Motor in both directions", "The knob turns the motor forwards or backwards. In the middle it stands still. The L293D can swap the two ends of the motor.", listOf("V(knob)", "V(m1)", "V(m2)")) {
        part("U1", "arduino_uno", 0, 0); part("RV1", "potentiometer", -18, -3, 2, true, v = arrayOf("value" to "10k", "wiper" to "0.8")); part("U2", "L293D", 21, 6); part("M1", "motor_dc", 36, 8); part("V1", "vsource", 46, 6, v = arrayOf("value" to "9"))
        tie("knob", "RV1.W U1.A0"); wire("U1.D9 U2.EN12"); wire("U1.D7 U2.1A"); wire("U1.D8 U2.2A"); tie("m1", "U2.1Y M1.1"); tie("m2", "U2.2Y M1.2"); vcc("5V", "U1.5V RV1.2 U2.VSS"); vcc("9V", "V1.+ U2.VS"); gnd("U1.GND RV1.1 U2.GND U2.EN34 U2.3A U2.4A V1.-")
        program("U1", "direction.ino", code("""
            // Left half of the knob: backwards. Right half: forwards.
            const int speed = 9, forward = 7, backward = 8;

            void setup() {
              pinMode(speed, OUTPUT);
              pinMode(forward, OUTPUT);
              pinMode(backward, OUTPUT);
            }

            void loop() {
              int turn = analogRead(A0) - 512;        // -512 to 511
              digitalWrite(forward, turn > 0);
              digitalWrite(backward, turn < 0);
              analogWrite(speed, min(abs(turn) / 2, 255));
              delay(10);
            }
        """)); run(".tran 100m") },
    ex("Arduino", "alarm", "Motion alarm", "When somebody moves, the relay switches the lamp on. Choose \"Somebody moves\" on the sensor while the circuit runs.", listOf("V(moves)", "V(relay)", "V(lamp)")) {
        part("U1", "arduino_uno", 0, 0); part("U2", "pir_sr501", 22, -9, mirror = true); part("U3", "relay_module", 22, 8); part("LA1", "lamp", 36, 12, v = arrayOf("value" to "12", "watt" to "3")); part("V1", "vsource", 46, 8, v = arrayOf("value" to "12"))
        tie("moves", "U1.D2 U2.OUT"); tie("relay", "U1.D7 U3.IN"); tie("lamp", "U3.NO1 LA1.1"); vcc("5V", "U1.5V U2.VCC U3.VCC"); vcc("12V", "V1.+ U3.COM"); gnd("U1.GND U2.GND U3.GND LA1.2 V1.-")
        program("U1", "alarm.ino", code("""
            const int moves = 2;
            const int relay = 7;     // this module switches on when its input is LOW

            void setup() {
              pinMode(moves, INPUT);
              digitalWrite(relay, HIGH);
              pinMode(relay, OUTPUT);
              Serial.begin(9600);
            }

            void loop() {
              bool somebody = digitalRead(moves);
              digitalWrite(relay, !somebody);
              Serial.println(somebody ? "Somebody is here" : "Quiet");
              delay(200);
            }
        """)); run(".tran 60m") },
)
