package bench.schematic

private const val H = 3

internal val BASICS = listOf(
    ex("Basics", "divider", "Voltage divider", "Two resistors share the voltage in the ratio of their values. 9 V becomes 6 V.", listOf("V(in)", "V(out)")) {
        part("V1", "vsource", 0, 6, v = arrayOf("value" to "9")); part("R1", "resistor", 10, 2, v = arrayOf("value" to "1k")); part("R2", "resistor", 10, 11, v = arrayOf("value" to "2k"))
        tie("in", "V1.+ R1.1"); tie("out", "R1.2 R2.1"); gnd("V1.- R2.2"); run(".dc V1 0 12 0.1", ".op") },
    ex("Basics", "led", "LED and resistor", "The LED takes about 1.9 V and the resistor the rest, so it sets the current. Tap the switch while the circuit runs.", listOf("I(D1)", "V(led)")) {
        part("V1", "vsource", 0, 7, v = arrayOf("value" to "5")); part("SW1", "switch", 7, 0, H, v = arrayOf("state" to "closed")); part("R1", "resistor", 16, 0, H, v = arrayOf("value" to "220")); part("D1", "led_red", 23, 7)
        wire("V1.+ SW1.A"); wire("SW1.B R1.1"); tie("led", "R1.2 D1.A"); gnd("V1.- D1.K"); run(".dc V1 0 5 0.02", ".op") },
    ex("Basics", "charge", "Charging a capacitor", "The voltage rises quickly at first, then ever slower. After one second (R times C) it has reached 63 %. Flip the switch while it runs to empty it again.", listOf("V(cap)")) {
        part("V1", "vsource", 0, 7, v = arrayOf("value" to "9")); part("SW1", "switch_spdt", 9, 0, H, v = arrayOf("state" to "B")); part("R1", "resistor", 18, 0, H, v = arrayOf("value" to "10k")); part("C1", "capacitor_electrolytic", 25, 7, v = arrayOf("value" to "100u"))
        wire("V1.+ SW1.B"); wire("SW1.C R1.1"); tie("cap", "R1.2 C1.+"); gnd("V1.- SW1.A C1.-"); run(".tran 5 uic") },
    ex("Basics", "superposition", "Two sources", "Both sources push current into the same node. Work it out with one source at a time, then add the results: 3.33 V and 1.67 V make 5 V.", listOf("V(mid)")) {
        part("V1", "vsource", 0, 7, v = arrayOf("value" to "10")); part("R1", "resistor", 7, 0, H, v = arrayOf("value" to "1k")); part("R3", "resistor", 13, 7, v = arrayOf("value" to "1k")); part("R2", "resistor", 19, 0, H, v = arrayOf("value" to "1k")); part("V2", "vsource", 26, 7, v = arrayOf("value" to "5"))
        wire("V1.+ R1.1"); tie("mid", "R1.2 R2.1 R3.1"); wire("R2.2 V2.+"); gnd("V1.- R3.2 V2.-"); run(".dc V2 0 10 0.1", ".op") },
    ex("Basics", "wheatstone", "Bridge with a temperature sensor", "At 25 degrees both sides divide alike and there is no voltage between a and b. Warm the sensor and the balance is lost.", listOf("V(a,b)")) {
        part("V1", "vsource", 0, 8, v = arrayOf("value" to "5")); part("R1", "resistor", 9, 3, v = arrayOf("value" to "10k")); part("R2", "resistor", 9, 13, v = arrayOf("value" to "10k")); part("RT1", "ntc", 20, 3, v = arrayOf("value" to "10k", "t" to "35")); part("R3", "resistor", 20, 13, v = arrayOf("value" to "10k"))
        tie("5V", "V1.+ R1.1 RT1.1"); tie("a", "R1.2 R2.1"); tie("b", "RT1.2 R3.1"); gnd("V1.- R2.2 R3.2"); run(".dc V1 0 5 0.05", ".op") },
    ex("Basics", "transformer", "Transformer", "Two coils on one core. Half as many turns give half the voltage and twice the current.", listOf("V(in)", "V(out)")) {
        part("V1", "vsine", 0, 6, v = arrayOf("value" to "17", "freq" to "60")); part("T1", "transformer", 10, 6, v = arrayOf("ratio" to "0.5")); part("R1", "resistor", 20, 6, v = arrayOf("value" to "100", "power" to "0.5"))
        tie("in", "V1.+ T1.P1"); tie("out", "T1.S1 R1.1"); gnd("V1.- T1.P2 T1.S2 R1.2"); run(".tran 50m") },
)

internal val FILTERS = listOf(
    ex("Filters", "highpass", "RC high-pass filter", "Slow changes are held back, fast ones pass. Cut-off at 159 Hz.", listOf("V(in)", "V(out)")) {
        part("V1", "vsource", 0, 7, v = arrayOf("value" to "PULSE(0 1 0 1u 1u 5m 10m)", "ac" to "1")); part("C1", "capacitor", 8, 0, H, v = arrayOf("value" to "100n")); part("R1", "resistor", 16, 7, v = arrayOf("value" to "10k"))
        tie("in", "V1.+ C1.1"); tie("out", "C1.2 R1.1"); gnd("V1.- R1.2"); run(".ac dec 50 1 100k", ".tran 20m") },
    ex("Filters", "bandpass", "Band-pass filter", "Coil and capacitor cancel each other at one frequency only, 5.03 kHz. There the whole signal reaches the resistor.", listOf("V(out)")) {
        part("V1", "vsource", 0, 7, v = arrayOf("value" to "SINE(0 1 5k)", "ac" to "1")); part("L1", "inductor", 7, 0, H, v = arrayOf("value" to "10m", "rser" to "0")); part("C1", "capacitor", 16, 0, H, v = arrayOf("value" to "100n")); part("R1", "resistor", 23, 7, v = arrayOf("value" to "100"))
        tie("in", "V1.+ L1.1"); wire("L1.2 C1.1"); tie("out", "C1.2 R1.1"); gnd("V1.- R1.2"); run(".ac dec 200 100 100k", ".tran 2m") },
    ex("Filters", "notch", "Notch filter against mains hum", "A twin-T. Two ways through the circuit arrive in opposite phase at 60 Hz and cancel. Everything else passes.", listOf("V(out)")) {
        part("V1", "vsource", 0, 13, v = arrayOf("value" to "SINE(0 1 60)", "ac" to "1")); part("R1", "resistor", 9, 0, H, v = arrayOf("value" to "26.5k")); part("R2", "resistor", 21, 0, H, v = arrayOf("value" to "26.5k")); part("C3", "capacitor", 15, 5, v = arrayOf("value" to "200n"))
        part("C1", "capacitor", 9, 13, H, v = arrayOf("value" to "100n")); part("C2", "capacitor", 21, 13, H, v = arrayOf("value" to "100n")); part("R3", "resistor", 15, 18, v = arrayOf("value" to "13.25k"))
        tie("in", "V1.+ R1.1 C1.1"); wire("R1.2 R2.1 C3.1"); wire("C1.2 C2.1 R3.1"); tie("out", "R2.2 C2.2"); gnd("V1.- C3.2 R3.2"); run(".ac dec 200 1 10k") },
    ex("Filters", "pi", "LC low-pass filter", "Flat up to 10 kHz, then falling 60 dB per decade. It wastes no power, because coils and capacitors only store it. Half the voltage stays in the 50 ohms of the source.", listOf("V(out)")) {
        part("V1", "vsource", 0, 7, v = arrayOf("value" to "SINE(0 1 5k)", "ac" to "1")); part("R1", "resistor", 6, 0, H, v = arrayOf("value" to "50")); part("C1", "capacitor", 12, 7, v = arrayOf("value" to "318n")); part("L1", "inductor", 18, 0, H, v = arrayOf("value" to "1.59m", "rser" to "0")); part("C2", "capacitor", 24, 7, v = arrayOf("value" to "318n")); part("R2", "resistor", 31, 7, v = arrayOf("value" to "50"))
        wire("V1.+ R1.1"); wire("R1.2 C1.1 L1.1"); tie("out", "L1.2 C2.1 R2.1"); gnd("V1.- C1.2 C2.2 R2.2"); run(".ac dec 100 100 1meg", ".tran 1m") },
    ex("Filters", "eye", "Eye diagram of a slow line", "A million random bits a second go down a line that rounds every edge. Open the Eye page of the results: the gap in the middle is what tells a receiver 0 from 1.", listOf("V(in)", "V(far)")) {
        part("V1", "vsource", 0, 7, v = arrayOf("value" to "BITS(0 1 1Meg)")); part("R1", "resistor", 8, 0, H, v = arrayOf("value" to "1k")); part("C1", "capacitor", 17, 7, v = arrayOf("value" to "400p"))
        wire("V1.+ R1.1"); tie("far", "R1.2 C1.1"); gnd("V1.- C1.2"); net("in", 0, 0); run(".tran 130u") },
)

internal val POWER = listOf(
    ex("Diodes and power", "halfwave", "Half-wave rectifier", "The diode lets current through one way. The capacitor fills the gap until the next wave comes.", listOf("V(in)", "V(out)")) {
        part("V1", "vsine", 0, 7, v = arrayOf("value" to "10", "freq" to "50")); part("D1", "1N4001", 8, 0, H); part("C1", "capacitor_electrolytic", 16, 7, v = arrayOf("value" to "470u")); part("R1", "resistor", 23, 7, v = arrayOf("value" to "1k"))
        tie("in", "V1.+ D1.A"); tie("out", "D1.K C1.+ R1.1"); gnd("V1.- C1.- R1.2"); run(".tran 100m") },
    ex("Diodes and power", "doubler", "Voltage doubler", "The first capacitor is charged on one half wave and lifts the other. 10 V peak give almost 19 V.", listOf("V(in)", "V(out)")) {
        part("V1", "vsine", 0, 7, v = arrayOf("value" to "10", "freq" to "50")); part("C1", "capacitor_electrolytic", 7, 0, 1, v = arrayOf("value" to "100u")); part("D1", "1N4001", 13, 7, 2); part("D2", "1N4001", 19, 0, H); part("C2", "capacitor_electrolytic", 26, 7, v = arrayOf("value" to "100u")); part("R1", "resistor", 33, 7, v = arrayOf("value" to "10k"))
        tie("in", "V1.+ C1.-"); wire("C1.+ D1.K D2.A"); tie("out", "D2.K C2.+ R1.1"); gnd("V1.- D1.A C2.- R1.2"); run(".tran 400m") },
    ex("Diodes and power", "clipper", "Clipper", "Two diodes back to back cut off everything above about 0.7 V, in both directions. They protect sensitive inputs.", listOf("V(in)", "V(out)")) {
        part("V1", "vsource", 0, 7, v = arrayOf("value" to "SINE(0 5 1k)")); part("R1", "resistor", 8, 0, H, v = arrayOf("value" to "1k")); part("D1", "1N4148", 16, 7); part("D2", "1N4148", 23, 7, 2)
        tie("in", "V1.+ R1.1"); tie("out", "R1.2 D1.A D2.K"); gnd("V1.- D1.K D2.A"); run(".tran 3m") },
    ex("Diodes and power", "clamp", "Clamp", "The shape stays, but it is moved up until its lowest point touches the ground line.", listOf("V(in)", "V(out)")) {
        part("V1", "vsource", 0, 7, v = arrayOf("value" to "SINE(0 5 1k)")); part("C1", "capacitor", 8, 0, H, v = arrayOf("value" to "1u")); part("D1", "1N4148", 16, 7, 2); part("R1", "resistor", 23, 7, v = arrayOf("value" to "100k"))
        tie("in", "V1.+ C1.1"); tie("out", "C1.2 D1.K R1.1"); gnd("V1.- D1.A R1.2"); run(".tran 5m") },
    ex("Diodes and power", "zener", "Zener regulator", "The Zener diode takes just as much current as is needed to keep 5.1 V. Below that the circuit is only a divider.", listOf("V(in)", "V(out)")) {
        part("V1", "vsource", 0, 7, v = arrayOf("value" to "12")); part("R1", "resistor", 8, 0, H, v = arrayOf("value" to "470")); part("D1", "BZX55C5V1", 16, 7, 2); part("R2", "resistor", 28, 7, v = arrayOf("value" to "1k"))
        tie("in", "V1.+ R1.1"); tie("out", "R1.2 D1.K R2.1"); gnd("V1.- D1.A R2.2"); run(".dc V1 0 15 0.05", ".op") },
    ex("Diodes and power", "lm317", "Adjustable supply", "The LM317 keeps 1.25 V across R1. The same current flows through R2, so its value sets the output: 1.25 V times (1 + R2/R1).", listOf("V(in)", "V(out)")) {
        part("V1", "vsource", 0, 7, v = arrayOf("value" to "12")); part("C1", "capacitor", 7, 7, v = arrayOf("value" to "100n")); part("U1", "LM317", 16, 0); part("R1", "resistor", 24, 5, v = arrayOf("value" to "240")); part("R2", "resistor", 16, 13, v = arrayOf("value" to "720")); part("C2", "capacitor_electrolytic", 32, 7, v = arrayOf("value" to "10u")); part("R3", "resistor", 39, 7, v = arrayOf("value" to "100", "power" to "0.5"))
        tie("in", "V1.+ C1.1 U1.IN"); tie("out", "U1.OUT R1.1 C2.+ R3.1"); wire("U1.ADJ R2.1 R1.2"); gnd("V1.- C1.2 R2.2 C2.- R3.2"); run(".dc V1 0 15 0.1", ".op") },
    ex("Diodes and power", "buck", "Step-down converter", "The transistor switches 100 000 times a second. The coil turns the pulses into an even current. Half the time on gives half the voltage, with little loss.", listOf("V(sw)", "V(out)", "I(L1)")) {
        part("V1", "vsource", 0, 8, v = arrayOf("value" to "12")); part("V2", "vsource", 8, 19, v = arrayOf("value" to "PULSE(12 0 0 50n 50n 5u 10u)")); part("Q1", "IRF9540N", 16, 0); part("D1", "1N5822", 17, 11, 2); part("L1", "inductor", 25, 5, H, v = arrayOf("value" to "100u", "rser" to "50m", "imax" to "5")); part("C1", "capacitor_electrolytic", 32, 11, v = arrayOf("value" to "100u")); part("R1", "resistor", 39, 11, v = arrayOf("value" to "10", "power" to "5"))
        tie("12V", "V1.+ Q1.S"); tie("gate", "V2.+ Q1.G"); tie("sw", "Q1.D D1.K L1.1"); tie("out", "L1.2 C1.+ R1.1"); gnd("V1.- V2.- D1.A C1.- R1.2"); run(".tran 3m") },
    ex("Diodes and power", "boost", "Step-up converter", "While the transistor conducts, the coil stores energy. When it opens, the coil pushes that energy to the output, above the input voltage.", listOf("V(sw)", "V(out)", "I(L1)")) {
        part("V1", "vsource", 0, 7, v = arrayOf("value" to "5")); part("L1", "inductor", 8, 0, H, v = arrayOf("value" to "47u", "rser" to "50m", "imax" to "5")); part("Q1", "IRLZ44N", 14, 8); part("V2", "vsource", 7, 14, v = arrayOf("value" to "PULSE(0 5 0 50n 50n 5u 10u)")); part("D1", "1N5822", 22, 0, H); part("C1", "capacitor_electrolytic", 29, 7, v = arrayOf("value" to "100u")); part("R1", "resistor", 36, 7, v = arrayOf("value" to "50", "power" to "5"))
        tie("5V", "V1.+ L1.1"); tie("sw", "L1.2 Q1.D D1.A"); tie("gate", "V2.+ Q1.G"); tie("out", "D1.K C1.+ R1.1"); gnd("V1.- V2.- Q1.S C1.- R1.2"); run(".tran 5m") },
)

internal val TRANSISTORS = listOf(
    ex("Transistors", "relay", "Transistor drives a relay", "A small current into the base switches the large one through the coil. The diode catches the kick when the coil is switched off.", listOf("V(signal)", "V(coil)", "V(lamp)")) {
        part("V2", "vsource", 0, 17, v = arrayOf("value" to "PULSE(0 5 5m 10u 10u 25m 50m)")); part("R1", "resistor", 7, 11, H, v = arrayOf("value" to "1k")); part("Q1", "2N2222A", 14, 11); part("D1", "1N4148", 5, 1, 2); part("K1", "relay", 18, 1); part("R2", "resistor", 21, 11, v = arrayOf("value" to "330")); part("D2", "led_green", 21, 19); part("V1", "vsource", 32, 5, v = arrayOf("value" to "5"))
        tie("signal", "V2.+ R1.1"); wire("R1.2 Q1.B"); tie("coil", "Q1.C K1.L2 D1.A"); tie("lamp", "K1.COM R2.1"); wire("R2.2 D2.A"); vcc("5V", "V1.+ K1.L1 D1.K K1.NO1"); gnd("V2.- Q1.E D2.K V1.-"); run(".tran 100m") },
    ex("Transistors", "follower", "Emitter follower", "The output copies the input, 0.7 V lower. The voltage does not grow, but the current does: the source hardly notices the load.", listOf("V(in)", "V(out)")) {
        part("V1", "vsource", 0, 13, v = arrayOf("value" to "SINE(4.5 2 1k)")); part("R1", "resistor", 6, 6, H, v = arrayOf("value" to "1k")); part("Q1", "2N3904", 13, 6); part("R2", "resistor", 14, 14, v = arrayOf("value" to "1k")); part("V2", "vsource", 24, 7, v = arrayOf("value" to "9"))
        tie("in", "V1.+ R1.1"); wire("R1.2 Q1.B"); tie("out", "Q1.E R2.1"); vcc("9V", "Q1.C V2.+"); gnd("V1.- R2.2 V2.-"); run(".tran 3m") },
    ex("Transistors", "mirror", "Current mirror", "Both transistors see the same base voltage, so the right one carries the same current as the left one, whatever its load is.", listOf("I(R1)", "I(R2)")) {
        part("V1", "vsource", 0, 8, v = arrayOf("value" to "9")); part("R1", "resistor", 10, 2, v = arrayOf("value" to "8.2k")); part("Q1", "BC547", 11, 13, mirror = true); part("Q2", "BC547", 21, 13); part("R2", "resistor", 22, 2, v = arrayOf("value" to "4.7k"))
        wire("R1.2 Q1.C"); wire("Q1.B Q2.B"); wire("Q1.C Q1.B"); tie("out", "R2.2 Q2.C"); tie("9V", "V1.+ R1.1 R2.1"); gnd("V1.- Q1.E Q2.E"); run(".dc V1 1 12 0.1", ".op") },
    ex("Transistors", "diffpair", "Differential amplifier", "Two transistors compete for one current. Only the difference between their inputs is amplified, about 100 times. Every op-amp starts like this.", listOf("V(in)", "V(out)")) {
        part("V1", "vsource", 0, 14, v = arrayOf("value" to "SINE(0 5m 1k)", "ac" to "1")); part("Q1", "2N3904", 9, 8); part("Q2", "2N3904", 21, 8, mirror = true); part("R1", "resistor", 10, 0, v = arrayOf("value" to "10k")); part("R2", "resistor", 20, 0, v = arrayOf("value" to "10k")); part("R3", "resistor", 15, 17, v = arrayOf("value" to "10k"))
        part("V2", "vsource", 34, 2, v = arrayOf("value" to "12")); part("V3", "vsource", 34, 12, v = arrayOf("value" to "12"))
        tie("in", "V1.+ Q1.B"); wire("R1.2 Q1.C"); tie("out", "R2.2 Q2.C"); wire("Q1.E Q2.E R3.1"); vcc("+12", "R1.1 R2.1 V2.+"); vcc("-12", "R3.2 V3.-"); gnd("V1.- Q2.B V2.- V3.+"); run(".tran 3m", ".ac dec 20 10 10meg") },
    ex("Transistors", "pushpull", "Push-pull output stage", "One transistor pushes, the other pulls. The two diodes keep both just awake, so that nothing is lost where they take turns.", listOf("V(in)", "V(out)", "I(R3)")) {
        part("V1", "vsource", 0, 17, v = arrayOf("value" to "SINE(0 5 1k)")); part("R1", "resistor", 9, 0, v = arrayOf("value" to "1k")); part("D1", "1N4148", 9, 8); part("D2", "1N4148", 9, 16); part("R2", "resistor", 9, 24, v = arrayOf("value" to "1k")); part("Q1", "BD139", 18, 5); part("Q2", "BD140", 18, 19); part("R3", "resistor", 27, 17, v = arrayOf("value" to "100"))
        part("V2", "vsource", 38, 6, v = arrayOf("value" to "12")); part("V3", "vsource", 38, 18, v = arrayOf("value" to "12"))
        wire("R1.2 D1.A Q1.B"); tie("in", "V1.+ D1.K D2.A"); wire("D2.K R2.1 Q2.B"); tie("out", "Q1.E Q2.E R3.1"); vcc("+12", "R1.1 Q1.C V2.+"); vcc("-12", "R2.2 Q2.C V3.-"); gnd("V1.- R3.2 V2.- V3.+"); run(".tran 3m") },
    ex("Transistors", "astable", "Two transistors blink in turn", "Each transistor switches the other off for as long as a capacitor needs to charge. About 1.8 times a second.", listOf("V(a)", "V(b)")) {
        part("R1", "resistor", 4, 0, v = arrayOf("value" to "330")); part("D1", "led_red", 4, 7); part("R2", "resistor", 13, 3, v = arrayOf("value" to "47k")); part("R3", "resistor", 23, 3, v = arrayOf("value" to "56k")); part("R4", "resistor", 32, 0, v = arrayOf("value" to "330")); part("D2", "led_green", 32, 7)
        part("C1", "capacitor_electrolytic", 9, 14, H, v = arrayOf("value" to "10u")); part("C2", "capacitor_electrolytic", 27, 14, 1, v = arrayOf("value" to "10u")); part("Q1", "2N3904", 5, 23, mirror = true); part("Q2", "2N3904", 31, 23); part("V1", "vsource", 43, 8, v = arrayOf("value" to "5"))
        wire("R1.2 D1.A"); wire("R4.2 D2.A"); tie("a", "D1.K C1.+ Q1.C"); tie("b", "D2.K C2.+ Q2.C"); wire("C1.- R2.2 Q2.B"); wire("C2.- R3.2 Q1.B"); vcc("5V", "R1.1 R2.1 R3.1 R4.1 V1.+"); gnd("Q1.E Q2.E V1.-"); run(".tran 0 3 0 1m uic") },
    ex("Transistors", "nightlight", "Night light", "In the dark the light sensor has a high resistance, so the base voltage rises and the LED goes on. Turn the knob of the sensor.", listOf("V(sense)", "I(D1)")) {
        part("R1", "resistor", 0, 0, v = arrayOf("value" to "47k")); part("RL1", "ldr", 0, 12, v = arrayOf("value" to "10k", "lux" to "1")); part("Q1", "2N3904", 10, 6); part("D1", "led_white", 11, -2); part("R2", "resistor", 11, -10, v = arrayOf("value" to "100")); part("V1", "vsource", 21, 1, v = arrayOf("value" to "5"))
        tie("sense", "R1.2 RL1.1 Q1.B"); wire("D1.K Q1.C"); wire("R2.2 D1.A"); vcc("5V", "R1.1 R2.1 V1.+"); gnd("RL1.2 Q1.E V1.-"); run(".dc V1 0 6 0.05", ".op") },
)

/** The two supplies that an op-amp needs to go above and below zero. */
private fun Draft.rails(x: Int, y: Int, vararg amps: String) { part("V8", "vsource", x, y, v = arrayOf("value" to "12")); part("V9", "vsource", x, y + 10, v = arrayOf("value" to "12")); vcc("+12", amps.joinToString(" ") { "$it.V+" } + " V8.+"); vcc("-12", amps.joinToString(" ") { "$it.V-" } + " V9.-"); gnd("V8.- V9.+") }

internal val OPAMPS = listOf(
    ex("Op-amps", "inverting", "Inverting amplifier", "The op-amp keeps its two inputs equal. The current through R1 must go on through R2, so the output is ten times larger and upside down.", listOf("V(in)", "V(out)")) {
        part("V1", "vsource", 0, 11, v = arrayOf("value" to "SINE(0 0.5 1k)", "ac" to "1")); part("R1", "resistor", 6, 4, H, v = arrayOf("value" to "1k")); part("R2", "resistor", 17, -3, H, v = arrayOf("value" to "10k")); part("U1", "TL071", 17, 5)
        tie("in", "V1.+ R1.1"); wire("R1.2 U1.IN-"); wire("U1.IN- R2.1"); tie("out", "U1.OUT R2.2"); rails(34, 0, "U1"); gnd("V1.- U1.IN+"); run(".tran 3m", ".ac dec 20 10 10meg") },
    ex("Op-amps", "noninverting", "Non-inverting amplifier", "R1 and R2 feed one eleventh of the output back. The op-amp raises its output until that equals the input: 11 times.", listOf("V(in)", "V(out)")) {
        part("V1", "vsource", -4, 11, v = arrayOf("value" to "SINE(0 0.5 1k)", "ac" to "1")); part("U1", "TL071", 14, 3); part("R2", "resistor", 14, 11, H, v = arrayOf("value" to "10k")); part("R1", "resistor", 8, 16, v = arrayOf("value" to "1k"))
        tie("in", "V1.+ U1.IN+"); wire("U1.IN- R1.1 R2.1"); tie("out", "U1.OUT R2.2"); rails(30, 0, "U1"); gnd("V1.- R1.2"); run(".tran 3m", ".ac dec 20 10 10meg") },
    ex("Op-amps", "summing", "Mixer", "Two signals are added without disturbing each other, because the point where they meet stays at 0 V.", listOf("V(a)", "V(b)", "V(out)")) {
        part("V1", "vsource", 0, 5, v = arrayOf("value" to "SINE(0 1 100)")); part("V2", "vsource", 7, 12, v = arrayOf("value" to "SINE(0 0.5 1k)")); part("R1", "resistor", 13, 0, H, v = arrayOf("value" to "10k")); part("R2", "resistor", 13, 6, H, v = arrayOf("value" to "10k")); part("R3", "resistor", 25, -5, H, v = arrayOf("value" to "10k")); part("U1", "TL071", 25, 7)
        tie("a", "V1.+ R1.1"); tie("b", "V2.+ R2.1"); wire("R1.2 R2.2 U1.IN-"); wire("U1.IN- R3.1"); tie("out", "U1.OUT R3.2"); rails(41, 0, "U1"); gnd("V1.- V2.- U1.IN+"); run(".tran 20m") },
    ex("Op-amps", "integrator", "Integrator", "A steady input makes the output climb steadily. A square wave therefore becomes a triangle. R2 keeps it from drifting away.", listOf("V(in)", "V(out)")) {
        part("V1", "vsource", 0, 11, v = arrayOf("value" to "PULSE(-1 1 0 1u 1u 0.5m 1m)")); part("R1", "resistor", 6, 4, H, v = arrayOf("value" to "10k")); part("C1", "capacitor", 17, -3, H, v = arrayOf("value" to "100n")); part("R2", "resistor", 17, -8, H, v = arrayOf("value" to "100k")); part("U1", "TL071", 17, 5)
        tie("in", "V1.+ R1.1"); wire("R1.2 U1.IN-"); wire("U1.IN- C1.1 R2.1"); tie("out", "U1.OUT C1.2 R2.2"); rails(34, 0, "U1"); gnd("V1.- U1.IN+"); run(".tran 0 60m 50m 5u") },
    ex("Op-amps", "instrument", "Instrumentation amplifier", "A few millivolts ride on 2.5 V. The INA128 sees only the difference and makes it 51 times larger. RG sets how much.", listOf("V(a,b)", "V(out)")) {
        part("V1", "vsource", -6, 14, v = arrayOf("value" to "2.5")); part("V2", "vsource", -6, 4, v = arrayOf("value" to "SINE(0 5m 50)")); part("R1", "resistor", 8, 5, v = arrayOf("value" to "1k")); part("U1", "INA128", 20, 5); part("R2", "resistor", 31, 12, v = arrayOf("value" to "10k"))
        part("V8", "vsource", 41, 0, v = arrayOf("value" to "12")); part("V9", "vsource", 41, 10, v = arrayOf("value" to "12"))
        tie("a", "V2.+ U1.IN+"); tie("b", "V2.- V1.+ U1.IN-"); wire("R1.1 U1.RG1"); wire("R1.2 U1.RG2"); tie("out", "U1.OUT R2.1"); vcc("+12", "U1.V+ V8.+"); vcc("-12", "U1.V- V9.-"); gnd("V1.- U1.REF R2.2 V8.- V9.+"); run(".tran 60m") },
    ex("Op-amps", "schmitt", "Comparator with hysteresis", "The output jumps when the input passes +3.4 V, and back only at -3.4 V. A little noise in between changes nothing.", listOf("V(in)", "V(out)", "V(level)")) {
        part("V1", "vsource", 0, 11, v = arrayOf("value" to "SINE(0 5 100)")); part("U1", "TL071", 14, 3); part("R1", "resistor", 14, 11, H, v = arrayOf("value" to "22k")); part("R2", "resistor", 8, 16, v = arrayOf("value" to "10k"))
        tie("in", "V1.+ U1.IN-"); tie("level", "U1.IN+ R1.1 R2.1"); tie("out", "U1.OUT R1.2"); rails(30, 0, "U1"); gnd("V1.- R2.2"); run(".tran 30m") },
    ex("Op-amps", "rectifier", "Precise rectifier", "A bare diode would swallow this 0.2 V signal. Inside the loop of an op-amp its 0.6 V no longer count.", listOf("V(in)", "V(out)")) {
        part("V1", "vsource", 0, 11, v = arrayOf("value" to "SINE(0 0.2 100)")); part("U1", "TL071", 13, 3); part("D1", "1N4148", 22, 3, H); part("R1", "resistor", 28, 10, v = arrayOf("value" to "10k"))
        tie("in", "V1.+ U1.IN+"); wire("U1.OUT D1.A"); tie("out", "D1.K R1.1 U1.IN-"); rails(40, 0, "U1"); gnd("V1.- R1.2"); run(".tran 30m") },
)

internal val TIMERS = listOf(
    ex("Timers and oscillators", "monostable", "Timer for one second", "A short pulse starts it, and the output stays on for 1.1 times R1 times C1. Good for a stair light.", listOf("V(trig)", "V(cap)", "V(out)")) {
        part("U1", "NE555", 16, 6); part("R1", "resistor", 4, 0, v = arrayOf("value" to "10k")); part("C1", "capacitor_electrolytic", 4, 13, v = arrayOf("value" to "100u")); part("V2", "vsource", -5, 23, v = arrayOf("value" to "PULSE(5 0 0.1 1u 1u 10m 5)")); part("C2", "capacitor", 26, 12, v = arrayOf("value" to "10n")); part("R2", "resistor", 32, 9, v = arrayOf("value" to "330")); part("D1", "led_green", 32, 16); part("V1", "vsource", 42, 5, v = arrayOf("value" to "5"))
        tie("cap", "R1.2 C1.+ U1.DIS U1.THR"); tie("trig", "V2.+ U1.TRIG"); wire("U1.CTRL C2.1"); tie("out", "U1.OUT R2.1"); wire("R2.2 D1.A"); vcc("5V", "R1.1 U1.RST U1.VCC V1.+"); gnd("C1.- V2.- U1.GND C2.2 D1.K V1.-"); run(".tran 2") },
    ex("Timers and oscillators", "pwm", "Dimmer with a 555", "The capacitor charges through one side of the knob and empties through the other. Turning it changes how long the LED is on, not how often.", listOf("V(cap)", "V(out)")) {
        part("U1", "NE555", 22, 6); part("R1", "resistor", 2, -4, v = arrayOf("value" to "1k")); part("D1", "1N4148", -3, 7); part("D2", "1N4148", 7, 7, 2); part("RV1", "potentiometer", 2, 15, 1, true, v = arrayOf("value" to "100k")); part("C1", "capacitor", 9, 25, v = arrayOf("value" to "10n")); part("C2", "capacitor", 32, 12, v = arrayOf("value" to "10n")); part("R2", "resistor", 38, 9, v = arrayOf("value" to "330")); part("D3", "led_yellow", 38, 16); part("V1", "vsource", 48, 5, v = arrayOf("value" to "5"))
        wire("R1.2 D1.A D2.K U1.DIS"); wire("D1.K RV1.1"); wire("D2.A RV1.2"); tie("cap", "RV1.W C1.1 U1.THR U1.TRIG"); wire("U1.CTRL C2.1"); tie("out", "U1.OUT R2.1"); wire("R2.2 D3.A"); vcc("5V", "R1.1 U1.RST U1.VCC V1.+"); gnd("C1.2 U1.GND C2.2 D3.K V1.-"); run(".tran 10m") },
    ex("Timers and oscillators", "tone", "Tone generator", "The 555 swings about 1000 times a second, and the speaker makes it heard. Change R2 for another pitch.", listOf("V(cap)", "V(out)")) {
        part("U1", "NE555", 16, 6); part("R1", "resistor", 4, -2, v = arrayOf("value" to "1k")); part("R2", "resistor", 4, 8, v = arrayOf("value" to "6.8k")); part("C1", "capacitor", 4, 17, v = arrayOf("value" to "100n")); part("C2", "capacitor", 26, 12, v = arrayOf("value" to "10n")); part("R3", "resistor", 31, 5, H, v = arrayOf("value" to "100")); part("C3", "capacitor_electrolytic", 39, 5, H, v = arrayOf("value" to "10u")); part("LS1", "speaker", 47, 11); part("V1", "vsource", 57, 5, v = arrayOf("value" to "5"))
        wire("R1.2 R2.1 U1.DIS"); tie("cap", "R2.2 C1.1 U1.THR U1.TRIG"); wire("U1.CTRL C2.1"); tie("out", "U1.OUT R3.1"); wire("R3.2 C3.+"); wire("C3.- LS1.1"); vcc("5V", "R1.1 U1.RST U1.VCC V1.+"); gnd("C1.2 U1.GND C2.2 LS1.2 V1.-"); run(".tran 10m") },
    ex("Timers and oscillators", "wien", "Sine-wave oscillator", "A Wien bridge. Only at 1.59 kHz does the signal come back in step with itself. The diodes hold its size, so the sine stays clean.", listOf("V(out)")) {
        part("U1", "TL071", 18, 6); part("R1", "resistor", 14, 15, H, v = arrayOf("value" to "10k")); part("C1", "capacitor", 23, 15, H, v = arrayOf("value" to "10n")); part("R2", "resistor", 3, 21, v = arrayOf("value" to "10k")); part("C2", "capacitor", 9, 21, v = arrayOf("value" to "10n"))
        part("R3", "resistor", 3, 0, v = arrayOf("value" to "10k")); part("R4", "resistor", 11, -4, H, v = arrayOf("value" to "15k")); part("R5", "resistor", 23, -4, H, v = arrayOf("value" to "10k")); part("D1", "1N4148", 23, -9, H); part("D2", "1N4148", 23, -16, 1)
        tie("plus", "U1.IN+ R1.1 R2.1 C2.1"); wire("R1.2 C1.1"); wire("U1.IN- R3.1 R4.1"); wire("R4.2 R5.1 D1.A D2.K"); tie("out", "U1.OUT R5.2 D1.K D2.A C1.2"); rails(42, 0, "U1"); gnd("R2.2 C2.2 R3.2"); run(".tran 0 40m 30m 5u") },
    ex("Timers and oscillators", "functions", "Square and triangle generator", "One op-amp is a switch with two levels, the other integrates. Each drives the other, 500 times a second.", listOf("V(square)", "V(triangle)")) {
        part("U1", "TL071", 14, 4); part("R1", "resistor", 14, 12, H, v = arrayOf("value" to "20k")); part("R2", "resistor", 14, 18, H, v = arrayOf("value" to "10k")); part("R3", "resistor", 26, 4, H, v = arrayOf("value" to "10k")); part("U2", "TL071", 38, 5); part("C1", "capacitor", 38, -4, H, v = arrayOf("value" to "100n"))
        tie("square", "U1.OUT R1.2 R3.1"); wire("U1.IN+ R1.1 R2.1"); wire("R3.2 U2.IN-"); wire("U2.IN- C1.1"); tie("triangle", "U2.OUT C1.2 R2.2"); rails(56, 0, "U1", "U2"); gnd("U1.IN- U2.IN+"); run(".tran 0 30m 20m 5u") },
    ex("Timers and oscillators", "gate", "Oscillator from one gate", "A Schmitt trigger switches at two different levels. The capacitor wanders between them for ever.", listOf("V(cap)", "V(out)")) {
        part("U1", "74HC14", 12, 4); for (i in 2..6) unit("U1", i, 26 + 10 * ((i - 2) % 2), 10 * ((i - 2) / 2) - 2); unit("U1", 7, 48, 4); part("V1", "vsource", 56, 4, v = arrayOf("value" to "5")); part("R1", "resistor", 12, -4, H, v = arrayOf("value" to "10k")); part("C1", "capacitor", 2, 11, v = arrayOf("value" to "1u"))
        tie("cap", "U1.1A R1.1 C1.1"); tie("out", "U1.1Y R1.2"); vcc("5V", "U1.VCC V1.+"); gnd("C1.2 U1.GND V1.- U1.2A U1.3A U1.4A U1.5A U1.6A"); run(".tran 0 50m 0 50u uic") },
)
