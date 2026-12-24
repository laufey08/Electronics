# Specification, section 10 (revised 2026-12-24)

Supplied by the project owner after PLAN.md was approved. Where it differs from section 10 or 13 of the original brief, this one wins.

## 10.1 RULES
- Store parts as data files, not code, so new ones can be added without changing the app.
- Every part links: symbol, simulation model, 3D body, footprint, pinout, maximum ratings, datasheet link.
- Badges show what it supports: Simulate / Breadboard / PCB. Never show a badge for something missing.
- Label each model's quality: MANUFACTURER, FITTED (tuned to datasheet curves), GENERIC (typical behaviour), or FUNCTIONAL (correct logic only).
- Never invent parameters. If the datasheet lacks a value, use a generic one and label it.
- Do not bundle LTspice's library or vendor models unless their licence allows it. Write original models from datasheets and let me import vendor files.
- Surface-mount-only parts sit on a breakout adapter in the breadboard view.
- Each family has variants for package, value, tolerance, and rating.
- Keep PARTS.md as a checklist of every item below: symbol, model, 3D, footprint, pinout checked, test passed. No item may be dropped silently.

## 10.2 SIMULATION MODEL TYPES
- Passive: R (temperature coefficients, noise), C (ESR, ESL, leakage, initial voltage), L (series resistance, saturation), coupled inductors, ideal and real transformers, crystal, fuse, memristor
- Lines: lossless, lossy, uniform RC, coupled lines
- Sources: independent V and I with all waveforms; voltage- and current-controlled sources (E, F, G, H); behavioural sources; Laplace and table functions; noise source; WAV and PWL files
- Switches: voltage-controlled, current-controlled, time-controlled, with hysteresis
- Diodes: junction, Schottky, Zener, LED, varactor, photodiode, TVS, tunnel
- BJT: Gummel-Poon, VBIC
- JFET, MESFET
- MOSFET: levels 1, 2, 3; BSIM3; BSIM4; power VDMOS with body diode and gate charge
- Power: IGBT, SCR, TRIAC, DIAC, UJT, PUT, built as subcircuits where the engine has no native model
- Op-amp: ideal, single-pole, and full (offset, bias current, slew rate, output swing, current limit, noise)
- Behavioural blocks: comparator, Schmitt trigger, regulator, voltage reference, multiplier, integrator, differentiator, summer, limiter, sample-and-hold, VCO, PLL, PWM controller
- Digital: all gates, tri-state buffer, latches, D/JK/T/SR flip-flops, counters, registers, RAM, ROM, state machine, with propagation delay, setup and hold checks, and unknown states
- Mixed-signal: ADC and DAC bridges with thresholds for TTL, 5 V CMOS, and 3.3 V CMOS
- Thermal: junction temperature from power loss and thermal resistance

## 10.3 PASSIVE COMPONENTS
- Resistors: carbon film, metal film, wirewound, power, SMD, network; E12, E24, E96 values; 1/8 W to 10 W
- Variable: potentiometer (linear, log), trimmer, multi-turn, slide, rheostat
- Special: NTC, PTC, LDR, varistor, shunt
- Capacitors: ceramic, film, electrolytic, tantalum, supercapacitor, trimmer, X and Y safety types
- Inductors: axial, toroid, shielded SMD, common-mode choke, ferrite bead
- Transformers: mains with single and centre-tapped secondary, audio, pulse, flyback
- Timing: 32.768 kHz, 8, 12, 16, 20 MHz crystals; ceramic resonators; oscillator modules

## 10.4 DISCRETE SEMICONDUCTORS
- Diodes: 1N4148, 1N914, 1N4001 to 1N4007, 1N5400 to 1N5408, UF4007, 1N34A
- Schottky: 1N5817, 1N5818, 1N5819, 1N5822, BAT85, SS14, SS34
- Zener: 1N4728A to 1N4764A, BZX55 series
- Bridges and protection: W04, DB107, KBP and GBJ types, P6KE and SMAJ TVS
- LEDs: 3 mm, 5 mm, 10 mm, SMD; red, green, blue, yellow, orange, white, UV, IR; bicolour; RGB common anode and cathode; WS2812B
- NPN: 2N2222A, 2N3904, 2N5551, BC337, BC547, BC549, S8050, S9013, S9014, C1815, BD139, TIP31C, TIP41C, TIP120, TIP122, 2N3055
- PNP: 2N2907A, 2N3906, 2N5401, BC327, BC557, S8550, S9012, S9015, A1015, BD140, TIP32C, TIP42C, TIP127, MJE2955
- N-MOSFET: 2N7000, BS170, BSS138, AO3400, IRF520N, IRF540N, IRF640N, IRF840, IRFZ44N, IRLZ44N, IRLB8721
- P-MOSFET: BS250, AO3401, IRF9520, IRF9540N, IRF4905
- JFET: 2N3819, 2N5457, 2N5460, J201, J310, BF245
- Thyristors and triggers: C106, 2N5060, BT151, TYN612, BT136, BTA16, DB3, 2N2646, 2N6027
- IGBT: generic 600 V and 1200 V
- Optical: PC817, 4N25, 4N35, 6N137, 6N138, MOC3021, MOC3041, BPW34, phototransistor, IR emitter and receiver

## 10.5 ANALOG AND POWER ICS
- Op-amps: LM741, LM358, LM324, TL071, TL072, TL074, TL081, TL082, NE5532, NE5534, RC4558, LM833, OP07, OP27, OPA2134, MCP6002, LMV358
- Instrumentation: INA128, AD620
- Comparators: LM393, LM339, LM311
- Audio: LM386, TDA2003, TDA2030, PAM8403
- Timers and oscillators: NE555, NE556, TLC555, ICL8038, XR2206, CD4046, LM567
- Linear regulators: 7805, 7806, 7809, 7812, 7815, 7905, 7912, 7915, LM317, LM337, LP2950, AMS1117 (3.3 V, 5 V, adjustable)
- Switching: LM2596, LM2577, MC34063, TL494, UC3842, SG3525, MT3608
- References and charging: TL431, LM4040, TP4056
- Data converters: ADC0804, DAC0808, MCP3008, MCP4725, ADS1115, PCF8591
- Drivers: ULN2003, ULN2803, L293D, L298N, TB6612FNG, A4988, IR2110

## 10.6 DIGITAL ICS
74HC and 74LS, with the correct electrical levels for each family:
- Gates: 00, 02, 04, 08, 10, 11, 14, 20, 27, 30, 32, 86, 125, 126
- Flip-flops and latches: 73, 74, 75, 107, 109, 112, 173, 174, 175, 273, 373, 374, 573, 574
- Counters: 90, 93, 160, 161, 163, 190, 191, 192, 193, 390, 393
- Shift registers: 164, 165, 194, 595
- Decoders, encoders, multiplexers: 47, 138, 139, 147, 148, 151, 153, 154, 157, 257
- Arithmetic: 83, 85, 181, 283
- Buffers: 240, 244, 245, 541
- CD4000: 4001, 4011, 4013, 4015, 4016, 4017, 4020, 4021, 4026, 4027, 4029, 4040, 4043, 4047, 4049, 4050, 4051, 4052, 4053, 4060, 4066, 4069, 4070, 4071, 4073, 4081, 4093, 4094, 4511, 4518, 4538
- Memory: 74LS189, 6116, 62256, 28C16, 28C256, 24C02, 24C256, 93C46
- Programmable: ATmega328P, ATtiny85, Arduino Uno, Arduino Nano

Create a 74HC, 74LS, or 74HCT version only if that part really exists.

## 10.7 INPUT, OUTPUT, SENSORS, MODULES
- Switches: tactile, latching, toggle, slide, rocker, DIP, rotary, limit, reed, 4x4 keypad, rotary encoder, joystick
- Displays: 7-segment (1, 2, 4 digits; common anode and cathode), bargraph, 8x8 matrix, 16x2 and 20x4 LCD, I2C LCD backpack, SSD1306 OLED, MAX7219, TM1637
- Sound: active and passive buzzer, speaker, electret microphone, piezo disc
- Motion: DC motor, SG90 servo, 28BYJ-48 and NEMA 17 steppers, solenoid, fan
- Relays: 5 V and 12 V, SPST, SPDT, DPDT, relay module
- Sensors: LM35, TMP36, DS18B20, DHT11, DHT22, BMP280, HC-SR04, PIR, MPU6050, A3144 Hall, ACS712, soil moisture, MQ-2, sound, TCRT5000, load cell with HX711
- Modules: DS3231, DS1307, SD card, HC-05, nRF24L01, RC522, logic level shifter

For sensors, give me sliders for temperature, light, distance, and so on.
Radio modules are FUNCTIONAL only; do not claim real radio simulation.

## 10.8 POWER, WIRING, MECHANICAL
- Supplies: AA, AAA, 9 V, CR2032, 18650, LiPo, battery holders, bench supply, USB, barrel jack, breadboard supply module. Batteries have internal resistance and discharge.
- Wiring: solid jumpers, male and female jumpers, alligator leads, probes
- Connectors: pin headers, sockets, screw terminals, JST-XH, JST-PH, USB-A, USB-C, micro USB, 3.5 mm audio, IDC, BNC, DB9
- Hardware: IC sockets, heatsinks, standoffs, mounting holes, test points, jumpers, perfboard, fuse holders

## 10.9 PCB FOOTPRINTS
- Through-hole: axial, radial, disc, DO-35, DO-41, DO-201AD, TO-92, TO-126, TO-220, TO-247, TO-3, DIP-4 to DIP-40, SIP, HC-49
- SMD passives: 0201, 0402, 0603, 0805, 1206, 1210, 2010, 2512, tantalum A to D, electrolytic cans
- SMD discretes: SOD-123, SOD-323, SMA, SMB, SMC, SOT-23, SOT-23-5, SOT-23-6, SOT-223, SOT-89, DPAK, D2PAK
- SMD ICs: SOIC, SSOP, TSSOP, MSOP, QFP, LQFP, QFN, DFN, BGA

Plus every module, connector, and display listed above, and a generator for custom packages.

## 10.10 GETTING BEYOND THIS LIST
- Import SPICE .lib, .mod, .sub, .cir, LTspice .asy symbols, KiCad symbols and footprints, and STEP bodies
- Part creator: enter datasheet values, preview the curves, and compare them with the datasheet
- "Similar part" suggestions, with every difference listed
- Import and export part packs as files

## 10.11 PROOF THAT PARTS WORK
Test every simulated part automatically: diode forward voltage, BJT gain, MOSFET threshold and on-resistance, op-amp gain-bandwidth and slew rate, regulator output and dropout, full truth table or state sequence for logic.
Compare against datasheet limits. A failing part loses its Simulate badge until fixed.

## 10.12 WHICH RUN
- Run 1: all of 10.2, and simulation models plus symbols for 10.3 to 10.6
- Run 2: 3D bodies, and all of 10.7 and 10.8
- Run 3: all of 10.9, 10.10, and anything still open in PARTS.md
