# Plan from version 0.3.0 to 1.0

Written 2026-12-25 after the request: "continue with run 3 and 0.3.0, the microcontroller code compiler and upload (generalised to many microcontrollers), the clipping wires next to a component on an edge, more components, especially sensors and actuators, double check, and the extra tasks of run 3 such as the autorouter."

It replaces PLAN.md where they differ. PLAN.md section 10 keeps the item numbers. Work goes from top to bottom; every version is tested, built, tried on the emulator and sent before the next one starts.

## Choices made instead of asking
| Question | Choice | Why |
|---|---|---|
| Compile where? | **On the tablet, with a compiler of our own.** No laptop, no network. | Android does not let an app start `avr-gcc`, and its licence (GPL) would bind the whole app. A compiler that is part of the app has neither problem. This replaces PLAN 3.1 and item 2.33. |
| Which language? | The part of Arduino C++ that sketches use: all of C, classes, references, overloads, `String`, and the usual libraries. Templates, exceptions and inheritance with virtual functions are reported as unsupported, by line. | Better a clear message than a wrong program. |
| What comes out? | **Real machine code**, as the same Intel HEX file `avrdude` takes. | So it can also go onto a real board, and the simulated chip runs what the real one would. `.hex` files made elsewhere work too. |
| Which chips? | One compiler and one simulated core; each chip is a **data file** (memory, registers, pins, timers). First: ATmega328P with Uno and Nano, ATmega2560 with Mega, ATmega32A, ATtiny85. | A new AVR chip is then a new table. ARM and ESP32 need a different core and are not promised. |
| Radio modules, SD card and the like | FUNCTIONAL, and they say so. | SPEC 10.7. |
| Autorouter | An assistant: it routes what it can, says what it could not, and one undo takes everything back. | A router that hides failure is worse than none. |

## 0.3.0 Program
1. **Wires next to a body.** The bare tip must go into its hole and never stand beside it. Test: every hole around every body, from four sides.
2. **Simulated AVR** (C++, beside ngspice): every instruction, ports with pull-ups, external and pin-change interrupts, timers 0/1/2 (and 3/4/5) with all PWM modes, ADC, comparator, USART, SPI, TWI, EEPROM, watchdog, sleep. *Proof:* programs built with `avr-gcc` run on it and on `simavr` with the same registers and memory afterwards; every instruction with random operands. Neither tool ships.
3. **Compiler** (`firmware` module, plain Kotlin): preprocessor, parser, type checker, code generator, assembler, HEX. *Proof:* each test program is compiled by ours and by `avr-gcc`; both print the same through the simulated serial port. Plus wrong programs that must give the right message on the right line.
4. **Arduino functions and libraries**, written by us in the same language: digital and analog I/O, `millis`, `delay`, `tone`, interrupts, `Serial`, `Wire`, `SPI`, `EEPROM`, `Servo`, `LiquidCrystal`, and those the parts of 0.4.0 need.
5. **Lockstep with the circuit.** A pin drives through its real output resistance; an input has its real thresholds and pull-up; edges land on the analog time axis. *Proof:* PWM frequency and duty on the simulated scope, ADC reading of a divider, blink and button circuits, I2C between two chips.
6. **Editor:** highlighting, line numbers, errors at their line, examples, find; **Check** and **Upload**; serial monitor and plotter; registers, pins and breakpoints; import and share `.hex` and `.ino`.
7. Chips in the library get their Simulate badge.

## 0.4.0 Parts
Digital parts talk to the processor through real wires, with the timing of their datasheets. The simulated-chip interface of 0.3.0 is general, so a sensor is one more "chip" with its own behaviour.
1. **What was started** on `wip-displays`: 7-segment, bargraph, matrix, lamp, motor, fan, buzzer, speaker, relays, animated in both views.
2. **Inputs:** switches (toggle, rocker, DIP, rotary, limit, reed), 4x4 keypad, rotary encoder, joystick.
3. **Displays:** 16x2 and 20x4 LCD, I2C backpack, SSD1306, MAX7219, TM1637, WS2812B.
4. **Actuators:** SG90 servo, 28BYJ-48, NEMA 17, solenoid, relay module.
5. **Sensors with sliders:** LM35, TMP36, DS18B20, DHT11, DHT22, BMP280, HC-SR04, PIR, MPU6050, A3144, ACS712, soil moisture, MQ-2, sound, TCRT5000, HX711 with load cell.
6. **Modules:** DS3231, DS1307, SD card, HC-05, nRF24L01, RC522, level shifter, microphone.
7. **Power, wiring, connectors, hardware** of SPEC 10.8. Batteries sag and run down.
8. Logic analyser, Bode plotter, Differences screen, schematic from breadboard (2.18, 2.19, 2.20, 2.22). Parallel EEPROM (2.34).

*Proof for every part:* a circuit test with its library program or a hand calculation; pins against a second source where one can be reached; its body in the "no part inside another" test.

## 0.5.0 Board
1. Footprints generated from package dimensions, for every package in the library, and a generator for custom ones.
2. Editor: placement, guide lines, 45-degree routing, vias, outline, pours with thermal reliefs, up to 4 layers.
3. Live design rules; export only without errors, or with a written reason.
4. **Autorouter** with rip-up and retry, for all or for selected connections.
5. Gerber, drill, parts list, pick-and-place, PDF at 1:1. A viewer reads the files back and compares them with the design. *Proof:* `gerbv` opens them, and the copper of the files is connected exactly like the netlist.
6. 3D view of the finished board.

## 0.6.0 The rest of run 3
Imports (LTspice, KiCad), KiCad export, calculators, "Explain this", hand calculation beside simulation, push-and-shove, differential pairs, eye diagram, STEP bodies, part creator, accessibility and speed.

## 1.0 Check everything
Section 14 of the brief in one report, broken-file tests for each importer, a long random-use test, a review of the whole code for faults, and the open items of PROGRESS.md either done or listed with the reason.

## Rules that stay
Failing test first. Nothing that only looks as if it worked. What a model leaves out is said in the app. Each version says what was not checked.
