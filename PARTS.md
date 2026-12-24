# Parts checklist

Made by `tools/parts_md.py`; do not edit by hand. The list of items is `docs/parts-checklist.txt`.

- **Model**: the quality label shown in the app. "–" means the part can be placed and wired but not simulated.
- **Pinout**: "2nd source" means the pin numbers agree with KiCad's symbol library. "unchecked" means they are written from memory. No pinout has been checked against the maker's datasheet yet, because this build machine cannot reach the makers' sites.
- **Test**: what was measured automatically. "runs" means only that the model simulates without an error.
- **3D** comes in Run 2 and **footprint** in Run 3, so both columns are still empty.

640 parts: 630 simulate, 221 of them have a measured test, 486 have a pinout that is second-sourced or has only two pins, 78 pinouts are unchecked.

151 listed items are still open; each says why.


## 10.2 Simulation models

| Item | Part | Symbol | Model | 3D | Footprint | Pinout | Test |
|---|---|---|---|---|---|---|---|
| **Passive** | | | | | | | |
| R with temperature and noise | resistor | yes | generic |  |  | two pins | runs |
| C with ESR, ESL, leakage | capacitor_real | yes | generic |  |  | two pins | runs |
| L with series resistance | inductor | yes | generic |  |  | two pins | runs |
| L with saturation | inductor_sat | yes | generic |  |  | two pins | runs |
| Coupled inductors, real transformer | transformer | yes | generic |  |  | unchecked | runs |
|  | transformer_ct | yes | generic |  |  | unchecked | runs |
| Ideal transformer | transformer_ideal | yes | functional |  |  | – | runs |
| Crystal | crystal_8m | yes | generic |  |  | two pins | runs |
| Fuse | fuse | yes | generic |  |  | two pins | runs |
| Memristor | memristor | yes | functional |  |  | – | runs |
| **Lines** | | | | | | | |
| Lossless | tline | yes | generic |  |  | – | runs |
| Lossy | tline_lossy | yes | generic |  |  | – | runs |
| Uniform RC | urc | yes | generic |  |  | – | runs |
| Coupled | cline | yes | generic |  |  | – | runs |
| **Sources** | | | | | | | |
| V, any waveform | vsource | yes | functional |  |  | – | runs |
|  | vsine | yes | functional |  |  | – | runs |
|  | vpulse | yes | functional |  |  | – | runs |
|  | vexp | yes | functional |  |  | – | runs |
|  | vsffm | yes | functional |  |  | – | runs |
|  | vam | yes | functional |  |  | – | runs |
|  | vpwl | yes | functional |  |  | – | runs |
| I, any waveform | isource | yes | functional |  |  | – | runs |
| E F G H | vcvs | yes | functional |  |  | – | runs |
|  | cccs | yes | functional |  |  | – | runs |
|  | vccs | yes | functional |  |  | – | runs |
|  | ccvs | yes | functional |  |  | – | runs |
| Behavioural | bv | yes | functional |  |  | – | runs |
|  | bi | yes | functional |  |  | – | runs |
| Laplace | laplace | yes | functional |  |  | – | runs |
| Table | table | yes | functional |  |  | – | runs |
| Noise | vnoise | yes | functional |  |  | – | runs |
| WAV and PWL files | vpwl | yes | functional |  |  | – | runs |
| **Switches** | | | | | | | |
| Voltage-controlled, with hysteresis | sw_v | yes | functional |  |  | – | runs |
| Current-controlled | sw_i | yes | functional |  |  | – | runs |
| Time-controlled | sw_t | yes | functional |  |  | – | runs |
| **Diodes** | | | | | | | |
| Junction | 1N4148 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| Schottky | 1N5819 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| Zener | 1N4733A | yes | generic |  |  | two pins | zener voltage and impedance |
| LED | led_red | yes | generic |  |  | two pins | diode forward voltage |
| Varactor | varactor | yes | generic |  |  | two pins | diode forward voltage |
| Photodiode | photodiode | yes | generic |  |  | two pins | diode forward voltage |
| TVS | P6KE15CA | yes | generic |  |  | two pins | runs |
| Tunnel | tunnel_diode | yes | generic |  |  | two pins | runs |
| **Transistors** | | | | | | | |
| Gummel-Poon | 2N3904 | yes | generic |  |  | yes (2nd source) | BJT gain, base voltage and transition frequency |
| VBIC | npn_vbic | yes | generic |  |  | – | runs |
| JFET | 2N3819 | yes | generic |  |  | yes (2nd source) | JFET saturation current and cut-off |
| MESFET | mesfet | yes | generic |  |  | – | runs |
| MOSFET level 1 | nmos_l1 | yes | generic |  |  | – | runs |
|  | pmos_l1 | yes | generic |  |  | – | runs |
| MOSFET level 2 | nmos_l2 | yes | generic |  |  | – | runs |
|  | pmos_l2 | yes | generic |  |  | – | runs |
| MOSFET level 3 | nmos_l3 | yes | generic |  |  | – | runs |
|  | pmos_l3 | yes | generic |  |  | – | runs |
| BSIM3 | nmos_l8 | yes | generic |  |  | – | runs |
|  | pmos_l8 | yes | generic |  |  | – | runs |
| BSIM4 | nmos_l14 | yes | generic |  |  | – | runs |
|  | pmos_l14 | yes | generic |  |  | – | runs |
| Power VDMOS | IRF540N | yes | generic |  |  | yes (2nd source) | MOSFET threshold and on-resistance |
|  | IRF9540N | yes | generic |  |  | yes (2nd source) | MOSFET threshold and on-resistance |
| **Power** | | | | | | | |
| IGBT | igbt_600 | yes | generic |  |  | unchecked | runs |
| SCR | C106 | yes | generic |  |  | unchecked | thyristors latch and release |
| TRIAC | BT136 | yes | generic |  |  | yes (2nd source) | thyristors latch and release |
| DIAC | DB3 | yes | generic |  |  | yes (2nd source) | runs |
| UJT | 2N2646 | yes | generic |  |  | yes (2nd source) | runs |
| PUT | 2N6027 | yes | generic |  |  | unchecked | runs |
| **Op-amp models** | | | | | | | |
| Ideal | opamp_ideal | yes | functional |  |  | – | runs |
| Single-pole | opamp_1pole | yes | functional |  |  | – | runs |
| Full | LM741 | yes | generic |  |  | yes (2nd source) | op-amp bandwidth, slew rate and swing |
| **Blocks** | | | | | | | |
| Comparator | LM393 | yes | generic |  |  | yes (2nd source) | runs |
| Schmitt trigger | schmitt | yes | functional |  |  | – | runs |
| Regulator | 7805 | yes | generic |  |  | yes (2nd source) | regulator output and dropout |
| Voltage reference | vref | yes | functional |  |  | – | runs |
| Multiplier | multiplier | yes | functional |  |  | – | runs |
| Integrator | integrator | yes | functional |  |  | – | runs |
| Differentiator | differentiator | yes | functional |  |  | – | runs |
| Summer | summer | yes | functional |  |  | – | runs |
| Limiter | limiter | yes | functional |  |  | – | runs |
| Sample-and-hold | samplehold | yes | functional |  |  | – | runs |
| VCO | vco | yes | functional |  |  | – | runs |
| PLL | pll | yes | functional |  |  | – | runs |
| PWM controller | pwm | yes | functional |  |  | – | runs |
| **Digital blocks** | | | | | | | |
| Gates | g_and | yes | functional |  |  | – | runs |
|  | g_nand | yes | functional |  |  | – | runs |
|  | g_or | yes | functional |  |  | – | runs |
|  | g_nor | yes | functional |  |  | – | runs |
|  | g_xor | yes | functional |  |  | – | runs |
|  | g_xnor | yes | functional |  |  | – | runs |
|  | g_not | yes | functional |  |  | – | runs |
| Tri-state buffer | g_tri | yes | functional |  |  | – | runs |
| Latches | g_sr | yes | functional |  |  | – | runs |
|  | g_dl | yes | functional |  |  | – | runs |
| D flip-flop | g_dff | yes | functional |  |  | – | runs |
| JK flip-flop | g_jk | yes | functional |  |  | – | runs |
| T flip-flop | g_t | yes | functional |  |  | – | runs |
| SR flip-flop | g_srff | yes | functional |  |  | – | runs |
| Counter | g_cnt4 | yes | functional |  |  | – | runs |
| Register | g_reg4 | yes | functional |  |  | – | runs |
| RAM | g_ram | yes | functional |  |  | – | runs |
| ROM | rom | yes | functional |  |  | – | runs |
| State machine | fsm | yes | functional |  |  | – | runs |
| Setup and hold checks | setup_hold | yes | functional |  |  | – | runs |
| **Mixed-signal bridges** | | | | | | | |
| TTL | br_ttl | yes | functional |  |  | – | runs |
| 5 V CMOS | br_cmos5 | yes | functional |  |  | – | runs |
| 3.3 V CMOS | br_cmos3 | yes | functional |  |  | – | runs |
| **Thermal** | | | | | | | |
| Junction temperature | thermal | yes | functional |  |  | – | runs |

## 10.3 Passive components

| Item | Part | Symbol | Model | 3D | Footprint | Pinout | Test |
|---|---|---|---|---|---|---|---|
| **Resistors** | | | | | | | |
| Carbon film, metal film, wirewound, power, SMD | resistor | yes | generic |  |  | two pins | runs |
| Network | resistor_network | yes | generic |  |  | unchecked | runs |
| **Variable** | | | | | | | |
| Potentiometer, linear and log | potentiometer | yes | generic |  |  | yes (2nd source) | runs |
| Trimmer | trimmer | yes | generic |  |  | unchecked | runs |
| Multi-turn | trimmer_multiturn | yes | generic |  |  | unchecked | runs |
| Slide | slide_pot | yes | generic |  |  | unchecked | runs |
| Rheostat | rheostat | yes | generic |  |  | two pins | runs |
| **Special** | | | | | | | |
| NTC | ntc | yes | generic |  |  | two pins | runs |
| PTC | ptc | yes | generic |  |  | two pins | runs |
| LDR | ldr | yes | generic |  |  | two pins | runs |
| Varistor | varistor | yes | generic |  |  | yes (2nd source) | runs |
| Shunt | shunt | yes | generic |  |  | two pins | runs |
| **Capacitors** | | | | | | | |
| Ceramic | capacitor | yes | generic |  |  | two pins | runs |
| Film | capacitor_film | yes | generic |  |  | two pins | runs |
| Electrolytic | capacitor_electrolytic | yes | generic |  |  | two pins | runs |
| Tantalum | capacitor_tantalum | yes | generic |  |  | two pins | runs |
| Supercapacitor | supercapacitor | yes | generic |  |  | two pins | runs |
| Trimmer | capacitor_trimmer | yes | generic |  |  | two pins | runs |
| X safety | capacitor_x2 | yes | generic |  |  | two pins | runs |
| Y safety | capacitor_y2 | yes | generic |  |  | two pins | runs |
| **Inductors** | | | | | | | |
| Axial | inductor | yes | generic |  |  | two pins | runs |
| Toroid | inductor_toroid | yes | generic |  |  | two pins | runs |
| Shielded SMD | inductor_shielded | yes | generic |  |  | two pins | runs |
| Common-mode choke | choke_cm | yes | generic |  |  | unchecked | runs |
| Ferrite bead | ferrite | yes | generic |  |  | two pins | runs |
| **Transformers** | | | | | | | |
| Mains, single | transformer_mains | yes | generic |  |  | unchecked | runs |
| Mains, centre tap | transformer_ct | yes | generic |  |  | unchecked | runs |
| Audio | transformer_audio | yes | generic |  |  | yes (2nd source) | runs |
| Pulse | transformer_pulse | yes | generic |  |  | unchecked | runs |
| Flyback | transformer_flyback | yes | generic |  |  | unchecked | runs |
| **Timing** | | | | | | | |
| 32.768 kHz | crystal_32k | yes | generic |  |  | two pins | runs |
| 8 MHz | crystal_8m | yes | generic |  |  | two pins | runs |
| 12 MHz | crystal_12m | yes | generic |  |  | two pins | runs |
| 16 MHz | crystal_16m | yes | generic |  |  | two pins | runs |
| 20 MHz | crystal_20m | yes | generic |  |  | two pins | runs |
| Ceramic resonator | resonator | yes | generic |  |  | two pins | runs |
| Oscillator module | oscillator | yes | functional |  |  | unchecked | runs |

## 10.4 Discrete semiconductors

| Item | Part | Symbol | Model | 3D | Footprint | Pinout | Test |
|---|---|---|---|---|---|---|---|
| **Diodes** | | | | | | | |
| 1N4148 | 1N4148 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| 1N914 | 1N914 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| 1N4001 | 1N4001 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| 1N4002 | 1N4002 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| 1N4003 | 1N4003 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| 1N4004 | 1N4004 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| 1N4005 | 1N4005 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| 1N4006 | 1N4006 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| 1N4007 | 1N4007 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| 1N5400 | 1N5400 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| 1N5401 | 1N5401 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| 1N5402 | 1N5402 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| 1N5403 | 1N5403 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| 1N5404 | 1N5404 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| 1N5405 | 1N5405 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| 1N5406 | 1N5406 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| 1N5407 | 1N5407 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| 1N5408 | 1N5408 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| UF4007 | UF4007 | yes | generic |  |  | two pins | diode forward voltage |
| 1N34A | 1N34A | yes | generic |  |  | two pins | diode forward voltage |
| **Schottky** | | | | | | | |
| 1N5817 | 1N5817 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| 1N5818 | 1N5818 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| 1N5819 | 1N5819 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| 1N5822 | 1N5822 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| BAT85 | BAT85 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| SS14 | SS14 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| SS34 | SS34 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| **Zener** | | | | | | | |
| 1N4728A | 1N4728A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4729A | 1N4729A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4730A | 1N4730A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4731A | 1N4731A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4732A | 1N4732A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4733A | 1N4733A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4734A | 1N4734A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4735A | 1N4735A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4736A | 1N4736A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4737A | 1N4737A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4738A | 1N4738A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4739A | 1N4739A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4740A | 1N4740A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4741A | 1N4741A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4742A | 1N4742A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4743A | 1N4743A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4744A | 1N4744A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4745A | 1N4745A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4746A | 1N4746A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4747A | 1N4747A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4748A | 1N4748A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4749A | 1N4749A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4750A | 1N4750A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4751A | 1N4751A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4752A | 1N4752A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4753A | 1N4753A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4754A | 1N4754A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4755A | 1N4755A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4756A | 1N4756A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4757A | 1N4757A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4758A | 1N4758A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4759A | 1N4759A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4760A | 1N4760A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4761A | 1N4761A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4762A | 1N4762A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4763A | 1N4763A | yes | generic |  |  | two pins | zener voltage and impedance |
| 1N4764A | 1N4764A | yes | generic |  |  | two pins | zener voltage and impedance |
| BZX55 series | BZX55C2V4 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C2V7 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C3V0 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C3V3 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C3V6 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C3V9 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C4V3 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C4V7 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C5V1 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C5V6 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C6V2 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C6V8 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C7V5 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C8V2 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C9V1 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C10 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C11 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C12 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C13 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C15 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C16 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C18 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C20 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C22 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C24 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C27 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C30 | yes | generic |  |  | two pins | zener voltage and impedance |
|  | BZX55C33 | yes | generic |  |  | two pins | zener voltage and impedance |
| **Bridges and protection** | | | | | | | |
| W04 | W04 | yes | generic |  |  | unchecked | runs |
| DB107 | DB107 | yes | generic |  |  | unchecked | runs |
| KBP | KBP206 | yes | generic |  |  | unchecked | runs |
| GBJ | GBJ2510 | yes | generic |  |  | unchecked | runs |
| P6KE | P6KE6.8CA | yes | generic |  |  | two pins | runs |
|  | P6KE12CA | yes | generic |  |  | two pins | runs |
|  | P6KE15CA | yes | generic |  |  | two pins | runs |
|  | P6KE18CA | yes | generic |  |  | two pins | runs |
|  | P6KE24CA | yes | generic |  |  | two pins | runs |
|  | P6KE33CA | yes | generic |  |  | two pins | runs |
|  | P6KE68CA | yes | generic |  |  | two pins | runs |
|  | P6KE200CA | yes | generic |  |  | two pins | runs |
| SMAJ | SMAJ5CA | yes | generic |  |  | yes (2nd source) | runs |
|  | SMAJ12CA | yes | generic |  |  | yes (2nd source) | runs |
|  | SMAJ15CA | yes | generic |  |  | yes (2nd source) | runs |
|  | SMAJ18CA | yes | generic |  |  | yes (2nd source) | runs |
|  | SMAJ24CA | yes | generic |  |  | yes (2nd source) | runs |
|  | SMAJ33CA | yes | generic |  |  | yes (2nd source) | runs |
|  | SMAJ58CA | yes | generic |  |  | yes (2nd source) | runs |
| **LEDs** | | | | | | | |
| Red | led_red | yes | generic |  |  | two pins | diode forward voltage |
| Green | led_green | yes | generic |  |  | two pins | diode forward voltage |
| Blue | led_blue | yes | generic |  |  | two pins | diode forward voltage |
| Yellow | led_yellow | yes | generic |  |  | two pins | diode forward voltage |
| Orange | led_orange | yes | generic |  |  | two pins | diode forward voltage |
| White | led_white | yes | generic |  |  | two pins | diode forward voltage |
| UV | led_uv | yes | generic |  |  | two pins | diode forward voltage |
| IR | led_ir | yes | generic |  |  | two pins | diode forward voltage |
| Bicolour | led_bi | yes | generic |  |  | unchecked | runs |
| RGB common anode | led_rgb_ca | yes | generic |  |  | unchecked | runs |
| RGB common cathode | led_rgb_cc | yes | generic |  |  | unchecked | runs |
| WS2812B | WS2812B | yes | – |  |  | yes (2nd source) | open: simulation comes with the Arduino work in Run 2 |
| **NPN** | | | | | | | |
| 2N2222A | 2N2222A | yes | generic |  |  | yes (2nd source) | BJT gain, base voltage and transition frequency |
| 2N3904 | 2N3904 | yes | generic |  |  | yes (2nd source) | BJT gain, base voltage and transition frequency |
| 2N5551 | 2N5551 | yes | generic |  |  | unchecked | BJT gain, base voltage and transition frequency |
| BC337 | BC337 | yes | generic |  |  | yes (2nd source) | BJT gain, base voltage and transition frequency |
| BC547 | BC547 | yes | generic |  |  | yes (2nd source) | BJT gain, base voltage and transition frequency |
| BC549 | BC549 | yes | generic |  |  | yes (2nd source) | BJT gain, base voltage and transition frequency |
| S8050 | S8050 | yes | generic |  |  | yes (2nd source) | BJT gain, base voltage and transition frequency |
| S9013 | S9013 | yes | generic |  |  | unchecked | BJT gain, base voltage and transition frequency |
| S9014 | S9014 | yes | generic |  |  | unchecked | BJT gain, base voltage and transition frequency |
| C1815 | C1815 | yes | generic |  |  | yes (2nd source) | BJT gain, base voltage and transition frequency |
| BD139 | BD139 | yes | generic |  |  | yes (2nd source) | BJT gain, base voltage and transition frequency |
| TIP31C | TIP31C | yes | generic |  |  | unchecked | BJT gain, base voltage and transition frequency |
| TIP41C | TIP41C | yes | generic |  |  | yes (2nd source) | BJT gain, base voltage and transition frequency |
| TIP120 | TIP120 | yes | generic |  |  | yes (2nd source) | runs |
| TIP122 | TIP122 | yes | generic |  |  | yes (2nd source) | runs |
| 2N3055 | 2N3055 | yes | generic |  |  | yes (2nd source) | BJT gain, base voltage and transition frequency |
| **PNP** | | | | | | | |
| 2N2907A | 2N2907A | yes | generic |  |  | unchecked | BJT gain, base voltage and transition frequency |
| 2N3906 | 2N3906 | yes | generic |  |  | yes (2nd source) | BJT gain, base voltage and transition frequency |
| 2N5401 | 2N5401 | yes | generic |  |  | unchecked | BJT gain, base voltage and transition frequency |
| BC327 | BC327 | yes | generic |  |  | yes (2nd source) | BJT gain, base voltage and transition frequency |
| BC557 | BC557 | yes | generic |  |  | yes (2nd source) | BJT gain, base voltage and transition frequency |
| S8550 | S8550 | yes | generic |  |  | yes (2nd source) | BJT gain, base voltage and transition frequency |
| S9012 | S9012 | yes | generic |  |  | unchecked | BJT gain, base voltage and transition frequency |
| S9015 | S9015 | yes | generic |  |  | unchecked | BJT gain, base voltage and transition frequency |
| A1015 | A1015 | yes | generic |  |  | yes (2nd source) | BJT gain, base voltage and transition frequency |
| BD140 | BD140 | yes | generic |  |  | yes (2nd source) | BJT gain, base voltage and transition frequency |
| TIP32C | TIP32C | yes | generic |  |  | unchecked | BJT gain, base voltage and transition frequency |
| TIP42C | TIP42C | yes | generic |  |  | yes (2nd source) | BJT gain, base voltage and transition frequency |
| TIP127 | TIP127 | yes | generic |  |  | yes (2nd source) | runs |
| MJE2955 | MJE2955 | yes | generic |  |  | unchecked | BJT gain, base voltage and transition frequency |
| **N-MOSFET** | | | | | | | |
| 2N7000 | 2N7000 | yes | generic |  |  | yes (2nd source) | MOSFET threshold and on-resistance |
| BS170 | BS170 | yes | generic |  |  | yes (2nd source) | MOSFET threshold and on-resistance |
| BSS138 | BSS138 | yes | generic |  |  | yes (2nd source) | MOSFET threshold and on-resistance |
| AO3400 | AO3400 | yes | generic |  |  | yes (2nd source) | MOSFET threshold and on-resistance |
| IRF520N | IRF520N | yes | generic |  |  | yes (2nd source) | MOSFET threshold and on-resistance |
| IRF540N | IRF540N | yes | generic |  |  | yes (2nd source) | MOSFET threshold and on-resistance |
| IRF640N | IRF640N | yes | generic |  |  | yes (2nd source) | MOSFET threshold and on-resistance |
| IRF840 | IRF840 | yes | generic |  |  | yes (2nd source) | MOSFET threshold and on-resistance |
| IRFZ44N | IRFZ44N | yes | generic |  |  | yes (2nd source) | MOSFET threshold and on-resistance |
| IRLZ44N | IRLZ44N | yes | generic |  |  | yes (2nd source) | MOSFET threshold and on-resistance |
| IRLB8721 | IRLB8721 | yes | generic |  |  | yes (2nd source) | MOSFET threshold and on-resistance |
| **P-MOSFET** | | | | | | | |
| BS250 | BS250 | yes | generic |  |  | yes (2nd source) | MOSFET threshold and on-resistance |
| AO3401 | AO3401 | yes | generic |  |  | yes (2nd source) | MOSFET threshold and on-resistance |
| IRF9520 | IRF9520 | yes | generic |  |  | yes (2nd source) | MOSFET threshold and on-resistance |
| IRF9540N | IRF9540N | yes | generic |  |  | yes (2nd source) | MOSFET threshold and on-resistance |
| IRF4905 | IRF4905 | yes | generic |  |  | yes (2nd source) | MOSFET threshold and on-resistance |
| **JFET** | | | | | | | |
| 2N3819 | 2N3819 | yes | generic |  |  | yes (2nd source) | JFET saturation current and cut-off |
| 2N5457 | 2N5457 | yes | generic |  |  | unchecked | JFET saturation current and cut-off |
| 2N5460 | 2N5460 | yes | generic |  |  | unchecked | JFET saturation current and cut-off |
| J201 | J201 | yes | generic |  |  | unchecked | JFET saturation current and cut-off |
| J310 | J310 | yes | generic |  |  | unchecked | JFET saturation current and cut-off |
| BF245 | BF245 | yes | generic |  |  | yes (2nd source) | JFET saturation current and cut-off |
| **Thyristors and triggers** | | | | | | | |
| C106 | C106 | yes | generic |  |  | unchecked | thyristors latch and release |
| 2N5060 | 2N5060 | yes | generic |  |  | unchecked | thyristors latch and release |
| BT151 | BT151 | yes | generic |  |  | unchecked | thyristors latch and release |
| TYN612 | TYN612 | yes | generic |  |  | unchecked | thyristors latch and release |
| BT136 | BT136 | yes | generic |  |  | yes (2nd source) | thyristors latch and release |
| BTA16 | BTA16 | yes | generic |  |  | yes (2nd source) | thyristors latch and release |
| DB3 | DB3 | yes | generic |  |  | yes (2nd source) | runs |
| 2N2646 | 2N2646 | yes | generic |  |  | yes (2nd source) | runs |
| 2N6027 | 2N6027 | yes | generic |  |  | unchecked | runs |
| **IGBT** | | | | | | | |
| 600 V | igbt_600 | yes | generic |  |  | unchecked | runs |
| 1200 V | igbt_1200 | yes | generic |  |  | unchecked | runs |
| **Optical** | | | | | | | |
| PC817 | PC817 | yes | generic |  |  | yes (2nd source) | optocoupler transfer ratio |
| 4N25 | 4N25 | yes | generic |  |  | yes (2nd source) | optocoupler transfer ratio |
| 4N35 | 4N35 | yes | generic |  |  | yes (2nd source) | optocoupler transfer ratio |
| 6N137 | 6N137 | yes | generic |  |  | yes (2nd source) | runs |
| 6N138 | 6N138 | yes | generic |  |  | yes (2nd source) | runs |
| MOC3021 | MOC3021 | yes | generic |  |  | yes (2nd source) | runs |
| MOC3041 | MOC3041 | yes | generic |  |  | yes (2nd source) | runs |
| BPW34 | BPW34 | yes | generic |  |  | yes (2nd source) | diode forward voltage |
| Phototransistor | phototransistor | yes | generic |  |  | two pins | runs |
| IR emitter | led_ir | yes | generic |  |  | two pins | diode forward voltage |
| IR receiver | ir_receiver | yes | functional |  |  | unchecked | runs |

## 10.5 Analog and power ICs

| Item | Part | Symbol | Model | 3D | Footprint | Pinout | Test |
|---|---|---|---|---|---|---|---|
| **Op-amps** | | | | | | | |
| LM741 | LM741 | yes | generic |  |  | yes (2nd source) | op-amp bandwidth, slew rate and swing |
| LM358 | LM358 | yes | generic |  |  | yes (2nd source) | op-amp bandwidth, slew rate and swing |
| LM324 | LM324 | yes | generic |  |  | yes (2nd source) | op-amp bandwidth, slew rate and swing |
| TL071 | TL071 | yes | generic |  |  | yes (2nd source) | op-amp bandwidth, slew rate and swing |
| TL072 | TL072 | yes | generic |  |  | yes (2nd source) | op-amp bandwidth, slew rate and swing |
| TL074 | TL074 | yes | generic |  |  | yes (2nd source) | op-amp bandwidth, slew rate and swing |
| TL081 | TL081 | yes | generic |  |  | yes (2nd source) | op-amp bandwidth, slew rate and swing |
| TL082 | TL082 | yes | generic |  |  | yes (2nd source) | op-amp bandwidth, slew rate and swing |
| NE5532 | NE5532 | yes | generic |  |  | yes (2nd source) | op-amp bandwidth, slew rate and swing |
| NE5534 | NE5534 | yes | generic |  |  | yes (2nd source) | op-amp bandwidth, slew rate and swing |
| RC4558 | RC4558 | yes | generic |  |  | yes (2nd source) | op-amp bandwidth, slew rate and swing |
| LM833 | LM833 | yes | generic |  |  | unchecked | op-amp bandwidth, slew rate and swing |
| OP07 | OP07 | yes | generic |  |  | yes (2nd source) | op-amp bandwidth, slew rate and swing |
| OP27 | OP27 | yes | generic |  |  | unchecked | op-amp bandwidth, slew rate and swing |
| OPA2134 | OPA2134 | yes | generic |  |  | yes (2nd source) | op-amp bandwidth, slew rate and swing |
| MCP6002 | MCP6002 | yes | generic |  |  | yes (2nd source) | op-amp bandwidth, slew rate and swing |
| LMV358 | LMV358 | yes | generic |  |  | yes (2nd source) | op-amp bandwidth, slew rate and swing |
| **Instrumentation** | | | | | | | |
| INA128 | INA128 | yes | generic |  |  | yes (2nd source) | runs |
| AD620 | AD620 | yes | generic |  |  | yes (2nd source) | runs |
| **Comparators** | | | | | | | |
| LM393 | LM393 | yes | generic |  |  | yes (2nd source) | runs |
| LM339 | LM339 | yes | generic |  |  | yes (2nd source) | runs |
| LM311 | LM311 | yes | generic |  |  | yes (2nd source) | runs |
| **Audio** | | | | | | | |
| LM386 | LM386 | yes | functional |  |  | yes (2nd source) | runs |
| TDA2003 | TDA2003 | yes | generic |  |  | yes (2nd source) | runs |
| TDA2030 | TDA2030 | yes | generic |  |  | yes (2nd source) | runs |
| PAM8403 | PAM8403 | yes | functional |  |  | yes (2nd source) | runs |
| **Timers and oscillators** | | | | | | | |
| NE555 | NE555 | yes | generic |  |  | yes (2nd source) | 555 family frequency |
| NE556 | NE556 | yes | generic |  |  | yes (2nd source) | runs |
| TLC555 | TLC555 | yes | generic |  |  | yes (2nd source) | 555 family frequency |
| ICL8038 | ICL8038 | yes | functional |  |  | unchecked | runs |
| XR2206 | XR2206 | yes | functional |  |  | unchecked | runs |
| CD4046 | CD4046 | yes | functional |  |  | yes (2nd source) | runs |
| LM567 | LM567 | yes | functional |  |  | unchecked | runs |
| **Linear regulators** | | | | | | | |
| 7805 | 7805 | yes | generic |  |  | yes (2nd source) | regulator output and dropout |
| 7806 | 7806 | yes | generic |  |  | yes (2nd source) | regulator output and dropout |
| 7809 | 7809 | yes | generic |  |  | yes (2nd source) | regulator output and dropout |
| 7812 | 7812 | yes | generic |  |  | yes (2nd source) | regulator output and dropout |
| 7815 | 7815 | yes | generic |  |  | yes (2nd source) | regulator output and dropout |
| 7905 | 7905 | yes | generic |  |  | yes (2nd source) | regulator output and dropout |
| 7912 | 7912 | yes | generic |  |  | yes (2nd source) | regulator output and dropout |
| 7915 | 7915 | yes | generic |  |  | yes (2nd source) | regulator output and dropout |
| LM317 | LM317 | yes | generic |  |  | yes (2nd source) | regulator output and dropout |
| LM337 | LM337 | yes | generic |  |  | yes (2nd source) | regulator output and dropout |
| LP2950 | LP2950 | yes | generic |  |  | yes (2nd source) | regulator output and dropout |
| AMS1117 | AMS1117-3.3 | yes | generic |  |  | yes (2nd source) | regulator output and dropout |
|  | AMS1117-5.0 | yes | generic |  |  | yes (2nd source) | regulator output and dropout |
|  | AMS1117-ADJ | yes | generic |  |  | yes (2nd source) | regulator output and dropout |
| **Switching** | | | | | | | |
| LM2596 | LM2596-3.3 | yes | functional |  |  | yes (2nd source) | runs |
|  | LM2596-5.0 | yes | functional |  |  | yes (2nd source) | runs |
|  | LM2596-12 | yes | functional |  |  | yes (2nd source) | runs |
|  | LM2596-ADJ | yes | functional |  |  | yes (2nd source) | runs |
| LM2577 | LM2577-ADJ | yes | functional |  |  | unchecked | runs |
| MC34063 | MC34063 | yes | functional |  |  | yes (2nd source) | runs |
| TL494 | TL494 | yes | functional |  |  | yes (2nd source) | runs |
| UC3842 | UC3842 | yes | functional |  |  | yes (2nd source) | runs |
| SG3525 | SG3525 | yes | functional |  |  | yes (2nd source) | runs |
| MT3608 | MT3608 | yes | functional |  |  | yes (2nd source) | runs |
| **References and charging** | | | | | | | |
| TL431 | TL431 | yes | generic |  |  | yes (2nd source) | runs |
| LM4040 | LM4040-2.5 | yes | generic |  |  | yes (2nd source) | runs |
| TP4056 | TP4056 | yes | functional |  |  | yes (2nd source) | runs |
| **Data converters** | | | | | | | |
| ADC0804 | ADC0804 | yes | functional |  |  | unchecked | runs |
| DAC0808 | DAC0808 | yes | functional |  |  | unchecked | runs |
| MCP3008 | MCP3008 | yes | – |  |  | yes (2nd source) | open: simulation comes with the Arduino work in Run 2 |
| MCP4725 | MCP4725 | yes | – |  |  | yes (2nd source) | open: simulation comes with the Arduino work in Run 2 |
| ADS1115 | ADS1115 | yes | – |  |  | yes (2nd source) | open: simulation comes with the Arduino work in Run 2 |
| PCF8591 | PCF8591 | yes | – |  |  | yes (2nd source) | open: simulation comes with the Arduino work in Run 2 |
| **Drivers** | | | | | | | |
| ULN2003 | ULN2003 | yes | generic |  |  | yes (2nd source) | runs |
| ULN2803 | ULN2803 | yes | generic |  |  | yes (2nd source) | runs |
| L293D | L293D | yes | generic |  |  | yes (2nd source) | runs |
| L298N | L298N | yes | generic |  |  | yes (2nd source) | runs |
| TB6612FNG | TB6612FNG | yes | functional |  |  | yes (2nd source) | runs |
| A4988 | A4988 | yes | functional |  |  | yes (2nd source) | runs |
| IR2110 | IR2110 | yes | functional |  |  | yes (2nd source) | runs |

## 10.6 Digital ICs

| Item | Part | Symbol | Model | 3D | Footprint | Pinout | Test |
|---|---|---|---|---|---|---|---|
| **Gates** | | | | | | | |
| 7400 | 74HC00 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT00 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS00 | yes | functional |  |  | yes (2nd source) | runs |
| 7402 | 74HC02 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT02 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS02 | yes | functional |  |  | yes (2nd source) | runs |
| 7404 | 74HC04 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT04 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS04 | yes | functional |  |  | yes (2nd source) | runs |
| 7408 | 74HC08 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT08 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS08 | yes | functional |  |  | yes (2nd source) | runs |
| 7410 | 74HC10 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT10 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS10 | yes | functional |  |  | yes (2nd source) | runs |
| 7411 | 74HC11 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT11 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS11 | yes | functional |  |  | yes (2nd source) | runs |
| 7414 | 74HC14 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT14 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS14 | yes | functional |  |  | yes (2nd source) | runs |
| 7420 | 74HC20 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT20 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS20 | yes | functional |  |  | yes (2nd source) | runs |
| 7427 | 74HC27 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT27 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS27 | yes | functional |  |  | yes (2nd source) | runs |
| 7430 | 74HC30 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT30 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS30 | yes | functional |  |  | yes (2nd source) | runs |
| 7432 | 74HC32 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT32 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS32 | yes | functional |  |  | yes (2nd source) | runs |
| 7486 | 74HC86 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT86 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS86 | yes | functional |  |  | yes (2nd source) | runs |
| 74125 | 74HC125 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT125 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS125 | yes | functional |  |  | yes (2nd source) | runs |
| 74126 | 74HC126 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT126 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS126 | yes | functional |  |  | yes (2nd source) | runs |
| **Flip-flops and latches** | | | | | | | |
| 7473 | 74HC73 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT73 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS73 | yes | functional |  |  | yes (2nd source) | runs |
| 7474 | 74HC74 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT74 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS74 | yes | functional |  |  | yes (2nd source) | runs |
| 7475 | 74HC75 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT75 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS75 | yes | functional |  |  | yes (2nd source) | runs |
| 74107 | 74HC107 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT107 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS107 | yes | functional |  |  | yes (2nd source) | runs |
| 74109 | 74HC109 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT109 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS109 | yes | functional |  |  | yes (2nd source) | runs |
| 74112 | 74HC112 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT112 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS112 | yes | functional |  |  | yes (2nd source) | runs |
| 74173 | 74HC173 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT173 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS173 | yes | functional |  |  | yes (2nd source) | runs |
| 74174 | 74HC174 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT174 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS174 | yes | functional |  |  | yes (2nd source) | runs |
| 74175 | 74HC175 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT175 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS175 | yes | functional |  |  | yes (2nd source) | runs |
| 74273 | 74HC273 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT273 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS273 | yes | functional |  |  | yes (2nd source) | runs |
| 74373 | 74HC373 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT373 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS373 | yes | functional |  |  | yes (2nd source) | runs |
| 74374 | 74HC374 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT374 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS374 | yes | functional |  |  | yes (2nd source) | runs |
| 74573 | 74HC573 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT573 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS573 | yes | functional |  |  | yes (2nd source) | runs |
| 74574 | 74HC574 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT574 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS574 | yes | functional |  |  | yes (2nd source) | runs |
| **Counters** | | | | | | | |
| 7490 | 74LS90 | yes | functional |  |  | yes (2nd source) | runs |
| 7493 | 74HC93 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT93 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS93 | yes | functional |  |  | yes (2nd source) | runs |
| 74160 | 74HC160 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT160 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS160 | yes | functional |  |  | yes (2nd source) | runs |
| 74161 | 74HC161 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT161 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS161 | yes | functional |  |  | yes (2nd source) | runs |
| 74163 | 74HC163 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT163 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS163 | yes | functional |  |  | yes (2nd source) | runs |
| 74190 | 74HC190 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT190 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS190 | yes | functional |  |  | yes (2nd source) | runs |
| 74191 | 74HC191 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT191 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS191 | yes | functional |  |  | yes (2nd source) | runs |
| 74192 | 74HC192 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT192 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS192 | yes | functional |  |  | yes (2nd source) | runs |
| 74193 | 74HC193 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT193 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS193 | yes | functional |  |  | yes (2nd source) | runs |
| 74390 | 74HC390 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT390 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS390 | yes | functional |  |  | yes (2nd source) | runs |
| 74393 | 74HC393 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT393 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS393 | yes | functional |  |  | yes (2nd source) | runs |
| **Shift registers** | | | | | | | |
| 74164 | 74HC164 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT164 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS164 | yes | functional |  |  | yes (2nd source) | runs |
| 74165 | 74HC165 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT165 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS165 | yes | functional |  |  | yes (2nd source) | runs |
| 74194 | 74HC194 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT194 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS194 | yes | functional |  |  | yes (2nd source) | runs |
| 74595 | 74HC595 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT595 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS595 | yes | functional |  |  | yes (2nd source) | runs |
| **Decoders, encoders, multiplexers** | | | | | | | |
| 7447 | 74LS47 | yes | functional |  |  | yes (2nd source) | runs |
| 74138 | 74HC138 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT138 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS138 | yes | functional |  |  | yes (2nd source) | runs |
| 74139 | 74HC139 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT139 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS139 | yes | functional |  |  | yes (2nd source) | runs |
| 74147 | 74HC147 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT147 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS147 | yes | functional |  |  | yes (2nd source) | runs |
| 74148 | 74HC148 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS148 | yes | functional |  |  | yes (2nd source) | runs |
| 74151 | 74HC151 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT151 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS151 | yes | functional |  |  | yes (2nd source) | runs |
| 74153 | 74HC153 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT153 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS153 | yes | functional |  |  | yes (2nd source) | runs |
| 74154 | 74HC154 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT154 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS154 | yes | functional |  |  | yes (2nd source) | runs |
| 74157 | 74HC157 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT157 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS157 | yes | functional |  |  | yes (2nd source) | runs |
| 74257 | 74HC257 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT257 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS257 | yes | functional |  |  | yes (2nd source) | runs |
| **Arithmetic** | | | | | | | |
| 7483 | 74LS83 | yes | functional |  |  | yes (2nd source) | runs |
| 7485 | 74HC85 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT85 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS85 | yes | functional |  |  | yes (2nd source) | runs |
| 74181 | 74HC181 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT181 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS181 | yes | functional |  |  | yes (2nd source) | runs |
| 74283 | 74HC283 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT283 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS283 | yes | functional |  |  | yes (2nd source) | runs |
| **Buffers** | | | | | | | |
| 74240 | 74HC240 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT240 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS240 | yes | functional |  |  | yes (2nd source) | runs |
| 74244 | 74HC244 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT244 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS244 | yes | functional |  |  | yes (2nd source) | runs |
| 74245 | 74HC245 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT245 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS245 | yes | functional |  |  | yes (2nd source) | runs |
| 74541 | 74HC541 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74HCT541 | yes | functional |  |  | yes (2nd source) | runs |
|  | 74LS541 | yes | functional |  |  | yes (2nd source) | runs |
| **CD4000** | | | | | | | |
| CD4001 | CD4001 | yes | functional |  |  | yes (2nd source) | runs |
| CD4011 | CD4011 | yes | functional |  |  | yes (2nd source) | runs |
| CD4013 | CD4013 | yes | functional |  |  | yes (2nd source) | runs |
| CD4015 | CD4015 | yes | functional |  |  | unchecked | runs |
| CD4016 | CD4016 | yes | functional |  |  | yes (2nd source) | runs |
| CD4017 | CD4017 | yes | functional |  |  | yes (2nd source) | runs |
| CD4020 | CD4020 | yes | functional |  |  | yes (2nd source) | runs |
| CD4021 | CD4021 | yes | functional |  |  | yes (2nd source) | runs |
| CD4026 | CD4026 | yes | functional |  |  | unchecked | runs |
| CD4027 | CD4027 | yes | functional |  |  | yes (2nd source) | runs |
| CD4029 | CD4029 | yes | functional |  |  | yes (2nd source) | runs |
| CD4040 | CD4040 | yes | functional |  |  | yes (2nd source) | runs |
| CD4043 | CD4043 | yes | functional |  |  | unchecked | runs |
| CD4047 | CD4047 | yes | functional |  |  | yes (2nd source) | runs |
| CD4049 | CD4049 | yes | functional |  |  | yes (2nd source) | runs |
| CD4050 | CD4050 | yes | functional |  |  | yes (2nd source) | runs |
| CD4051 | CD4051 | yes | functional |  |  | yes (2nd source) | runs |
| CD4052 | CD4052 | yes | functional |  |  | yes (2nd source) | runs |
| CD4053 | CD4053 | yes | functional |  |  | yes (2nd source) | runs |
| CD4060 | CD4060 | yes | functional |  |  | yes (2nd source) | runs |
| CD4066 | CD4066 | yes | functional |  |  | yes (2nd source) | runs |
| CD4069 | CD4069 | yes | functional |  |  | yes (2nd source) | runs |
| CD4070 | CD4070 | yes | functional |  |  | yes (2nd source) | runs |
| CD4071 | CD4071 | yes | functional |  |  | yes (2nd source) | runs |
| CD4073 | CD4073 | yes | functional |  |  | yes (2nd source) | runs |
| CD4081 | CD4081 | yes | functional |  |  | yes (2nd source) | runs |
| CD4093 | CD4093 | yes | functional |  |  | yes (2nd source) | runs |
| CD4094 | CD4094 | yes | functional |  |  | yes (2nd source) | runs |
| CD4511 | CD4511 | yes | functional |  |  | unchecked | runs |
| CD4518 | CD4518 | yes | functional |  |  | yes (2nd source) | runs |
| CD4538 | CD4538 | yes | functional |  |  | yes (2nd source) | runs |
| **Memory** | | | | | | | |
| 74LS189 | 74LS189 | yes | functional |  |  | unchecked | runs |
| 6116 | 6116 | yes | functional |  |  | unchecked | runs |
| 62256 | 62256 | yes | functional |  |  | yes (2nd source) | runs |
| 28C16 | 28C16 | yes | – |  |  | unchecked | open: simulation comes with the Arduino work in Run 2 |
| 28C256 | 28C256 | yes | – |  |  | yes (2nd source) | open: simulation comes with the Arduino work in Run 2 |
| 24C02 | 24C02 | yes | – |  |  | yes (2nd source) | open: simulation comes with the Arduino work in Run 2 |
| 24C256 | 24C256 | yes | – |  |  | yes (2nd source) | open: simulation comes with the Arduino work in Run 2 |
| 93C46 | 93C46 | yes | – |  |  | yes (2nd source) | open: simulation comes with the Arduino work in Run 2 |
| **Programmable** | | | | | | | |
| ATmega328P | ATmega328P | yes | functional |  |  | yes (2nd source) | runs |
| ATmega32A | ATmega32A | yes | functional |  |  | yes (2nd source) | runs |
| ATtiny85 | ATtiny85 | yes | functional |  |  | yes (2nd source) | runs |
| Arduino Mega | arduino_mega | yes | functional |  |  | unchecked | runs |
| Arduino Uno | arduino_uno | yes | functional |  |  | yes (2nd source) | runs |
| Arduino Nano | arduino_nano | yes | functional |  |  | yes (2nd source) | runs |

## 10.7 Input, output, sensors, modules

| Item | Part | Symbol | Model | 3D | Footprint | Pinout | Test |
|---|---|---|---|---|---|---|---|
| **Switches** | | | | | | | |
| tactile | none | | | | | | open: comes in Run 2 |
| latching | none | | | | | | open: comes in Run 2 |
| toggle | none | | | | | | open: comes in Run 2 |
| slide | none | | | | | | open: comes in Run 2 |
| rocker | none | | | | | | open: comes in Run 2 |
| DIP | none | | | | | | open: comes in Run 2 |
| rotary | none | | | | | | open: comes in Run 2 |
| limit | none | | | | | | open: comes in Run 2 |
| reed | none | | | | | | open: comes in Run 2 |
| 4x4 keypad | none | | | | | | open: comes in Run 2 |
| rotary encoder | none | | | | | | open: comes in Run 2 |
| joystick | none | | | | | | open: comes in Run 2 |
| **Displays** | | | | | | | |
| 7-segment (1, 2, 4 digits, common anode and cathode) | none | | | | | | open: comes in Run 2 |
| bargraph | none | | | | | | open: comes in Run 2 |
| 8x8 matrix | none | | | | | | open: comes in Run 2 |
| 16x2 and 20x4 LCD | none | | | | | | open: comes in Run 2 |
| I2C LCD backpack | none | | | | | | open: comes in Run 2 |
| SSD1306 OLED | none | | | | | | open: comes in Run 2 |
| MAX7219 | none | | | | | | open: comes in Run 2 |
| TM1637 | none | | | | | | open: comes in Run 2 |
| **Sound** | | | | | | | |
| active and passive buzzer | none | | | | | | open: comes in Run 2 |
| speaker | none | | | | | | open: comes in Run 2 |
| electret microphone | none | | | | | | open: comes in Run 2 |
| piezo disc | none | | | | | | open: comes in Run 2 |
| **Motion** | | | | | | | |
| DC motor | none | | | | | | open: comes in Run 2 |
| SG90 servo | none | | | | | | open: comes in Run 2 |
| 28BYJ-48 and NEMA 17 steppers | none | | | | | | open: comes in Run 2 |
| solenoid | none | | | | | | open: comes in Run 2 |
| fan | none | | | | | | open: comes in Run 2 |
| **Relays** | | | | | | | |
| 5 V and 12 V | none | | | | | | open: comes in Run 2 |
| SPST | none | | | | | | open: comes in Run 2 |
| SPDT | none | | | | | | open: comes in Run 2 |
| DPDT | none | | | | | | open: comes in Run 2 |
| relay module | none | | | | | | open: comes in Run 2 |
| **Sensors** | | | | | | | |
| LM35 | none | | | | | | open: comes in Run 2 |
| TMP36 | none | | | | | | open: comes in Run 2 |
| DS18B20 | none | | | | | | open: comes in Run 2 |
| DHT11 | none | | | | | | open: comes in Run 2 |
| DHT22 | none | | | | | | open: comes in Run 2 |
| BMP280 | none | | | | | | open: comes in Run 2 |
| HC-SR04 | none | | | | | | open: comes in Run 2 |
| PIR | none | | | | | | open: comes in Run 2 |
| MPU6050 | none | | | | | | open: comes in Run 2 |
| A3144 Hall | none | | | | | | open: comes in Run 2 |
| ACS712 | none | | | | | | open: comes in Run 2 |
| soil moisture | none | | | | | | open: comes in Run 2 |
| MQ-2 | none | | | | | | open: comes in Run 2 |
| sound | none | | | | | | open: comes in Run 2 |
| TCRT5000 | none | | | | | | open: comes in Run 2 |
| load cell with HX711 | none | | | | | | open: comes in Run 2 |
| **Modules** | | | | | | | |
| DS3231 | none | | | | | | open: comes in Run 2 |
| DS1307 | none | | | | | | open: comes in Run 2 |
| SD card | none | | | | | | open: comes in Run 2 |
| HC-05 | none | | | | | | open: comes in Run 2 |
| nRF24L01 | none | | | | | | open: comes in Run 2 |
| RC522 | none | | | | | | open: comes in Run 2 |
| logic level shifter | none | | | | | | open: comes in Run 2 |

## 10.8 Power, wiring, mechanical

| Item | Part | Symbol | Model | 3D | Footprint | Pinout | Test |
|---|---|---|---|---|---|---|---|
| **Supplies** | | | | | | | |
| AA | none | | | | | | open: comes in Run 2 |
| AAA | none | | | | | | open: comes in Run 2 |
| 9 V | none | | | | | | open: comes in Run 2 |
| CR2032 | none | | | | | | open: comes in Run 2 |
| 18650 | none | | | | | | open: comes in Run 2 |
| LiPo | none | | | | | | open: comes in Run 2 |
| battery holders | none | | | | | | open: comes in Run 2 |
| bench supply | none | | | | | | open: comes in Run 2 |
| USB | none | | | | | | open: comes in Run 2 |
| barrel jack | none | | | | | | open: comes in Run 2 |
| breadboard supply module | none | | | | | | open: comes in Run 2 |
| **Wiring** | | | | | | | |
| solid jumpers | none | | | | | | open: comes in Run 2 |
| male and female jumpers | none | | | | | | open: comes in Run 2 |
| alligator leads | none | | | | | | open: comes in Run 2 |
| probes | none | | | | | | open: comes in Run 2 |
| **Connectors** | | | | | | | |
| pin headers | none | | | | | | open: comes in Run 2 |
| sockets | none | | | | | | open: comes in Run 2 |
| screw terminals | none | | | | | | open: comes in Run 2 |
| JST-XH | none | | | | | | open: comes in Run 2 |
| JST-PH | none | | | | | | open: comes in Run 2 |
| USB-A | none | | | | | | open: comes in Run 2 |
| USB-C | none | | | | | | open: comes in Run 2 |
| micro USB | none | | | | | | open: comes in Run 2 |
| 3.5 mm audio | none | | | | | | open: comes in Run 2 |
| IDC | none | | | | | | open: comes in Run 2 |
| BNC | none | | | | | | open: comes in Run 2 |
| DB9 | none | | | | | | open: comes in Run 2 |
| **Hardware** | | | | | | | |
| IC sockets | none | | | | | | open: comes in Run 2 |
| heatsinks | none | | | | | | open: comes in Run 2 |
| standoffs | none | | | | | | open: comes in Run 2 |
| mounting holes | none | | | | | | open: comes in Run 2 |
| test points | none | | | | | | open: comes in Run 2 |
| jumpers | none | | | | | | open: comes in Run 2 |
| perfboard | none | | | | | | open: comes in Run 2 |
| fuse holders | none | | | | | | open: comes in Run 2 |

## 10.9 PCB footprints

| Item | Part | Symbol | Model | 3D | Footprint | Pinout | Test |
|---|---|---|---|---|---|---|---|
| **Through-hole** | | | | | | | |
| axial | none | | | | | | open: comes in Run 3 |
| radial | none | | | | | | open: comes in Run 3 |
| disc | none | | | | | | open: comes in Run 3 |
| DO-35 | none | | | | | | open: comes in Run 3 |
| DO-41 | none | | | | | | open: comes in Run 3 |
| DO-201AD | none | | | | | | open: comes in Run 3 |
| TO-92 | none | | | | | | open: comes in Run 3 |
| TO-126 | none | | | | | | open: comes in Run 3 |
| TO-220 | none | | | | | | open: comes in Run 3 |
| TO-247 | none | | | | | | open: comes in Run 3 |
| TO-3 | none | | | | | | open: comes in Run 3 |
| DIP-4 to DIP-40 | none | | | | | | open: comes in Run 3 |
| SIP | none | | | | | | open: comes in Run 3 |
| HC-49 | none | | | | | | open: comes in Run 3 |
| **SMD passives** | | | | | | | |
| 0201 | none | | | | | | open: comes in Run 3 |
| 0402 | none | | | | | | open: comes in Run 3 |
| 0603 | none | | | | | | open: comes in Run 3 |
| 0805 | none | | | | | | open: comes in Run 3 |
| 1206 | none | | | | | | open: comes in Run 3 |
| 1210 | none | | | | | | open: comes in Run 3 |
| 2010 | none | | | | | | open: comes in Run 3 |
| 2512 | none | | | | | | open: comes in Run 3 |
| tantalum A to D | none | | | | | | open: comes in Run 3 |
| electrolytic cans | none | | | | | | open: comes in Run 3 |
| **SMD discretes** | | | | | | | |
| SOD-123 | none | | | | | | open: comes in Run 3 |
| SOD-323 | none | | | | | | open: comes in Run 3 |
| SMA | none | | | | | | open: comes in Run 3 |
| SMB | none | | | | | | open: comes in Run 3 |
| SMC | none | | | | | | open: comes in Run 3 |
| SOT-23 | none | | | | | | open: comes in Run 3 |
| SOT-23-5 | none | | | | | | open: comes in Run 3 |
| SOT-23-6 | none | | | | | | open: comes in Run 3 |
| SOT-223 | none | | | | | | open: comes in Run 3 |
| SOT-89 | none | | | | | | open: comes in Run 3 |
| DPAK | none | | | | | | open: comes in Run 3 |
| D2PAK | none | | | | | | open: comes in Run 3 |
| **SMD ICs** | | | | | | | |
| SOIC | none | | | | | | open: comes in Run 3 |
| SSOP | none | | | | | | open: comes in Run 3 |
| TSSOP | none | | | | | | open: comes in Run 3 |
| MSOP | none | | | | | | open: comes in Run 3 |
| QFP | none | | | | | | open: comes in Run 3 |
| LQFP | none | | | | | | open: comes in Run 3 |
| QFN | none | | | | | | open: comes in Run 3 |
| DFN | none | | | | | | open: comes in Run 3 |
| BGA | none | | | | | | open: comes in Run 3 |

## 10.10 Getting beyond this list

| Item | Part | Symbol | Model | 3D | Footprint | Pinout | Test |
|---|---|---|---|---|---|---|---|
| **Feature** | | | | | | | |
| Import SPICE .lib, .mod, .sub, .cir, LTspice .asy symbols, KiCad symbols and footprints, and STEP bodies | none | | | | | | open: comes in Run 3 |
| **Part creator** | | | | | | | |
| enter datasheet values, preview the curves, and compare them with the datasheet | none | | | | | | open: comes in Run 3 |
| **Feature** | | | | | | | |
| "Similar part" suggestions, with every difference listed | none | | | | | | open: comes in Run 3 |
| **Feature** | | | | | | | |
| Import and export part packs as files | none | | | | | | open: comes in Run 3 |

## Parts beyond the list

| Item | Part | Symbol | Model | 3D | Footprint | Pinout | Test |
|---|---|---|---|---|---|---|---|
| Extra | switch | yes | generic |  |  | two pins | runs |
|  | pushbutton | yes | generic |  |  | unchecked | runs |
|  | switch_spdt | yes | generic |  |  | unchecked | runs |
|  | loopprobe | yes | functional |  |  | – | runs |
|  | seg7_1_cc | yes | generic |  |  | unchecked | displays drop their forward voltage in every segment |
|  | seg7_1_cc_green | yes | generic |  |  | unchecked | displays drop their forward voltage in every segment |
|  | seg7_1_cc_blue | yes | generic |  |  | unchecked | displays drop their forward voltage in every segment |
|  | seg7_2_cc | yes | generic |  |  | unchecked | displays drop their forward voltage in every segment |
|  | seg7_4_cc | yes | generic |  |  | unchecked | displays drop their forward voltage in every segment |
|  | seg7_1_ca | yes | generic |  |  | unchecked | displays drop their forward voltage in every segment |
|  | seg7_1_ca_green | yes | generic |  |  | unchecked | displays drop their forward voltage in every segment |
|  | seg7_1_ca_blue | yes | generic |  |  | unchecked | displays drop their forward voltage in every segment |
|  | seg7_2_ca | yes | generic |  |  | unchecked | displays drop their forward voltage in every segment |
|  | seg7_4_ca | yes | generic |  |  | unchecked | displays drop their forward voltage in every segment |
|  | bargraph | yes | generic |  |  | unchecked | displays drop their forward voltage in every segment |
|  | bargraph_green | yes | generic |  |  | unchecked | displays drop their forward voltage in every segment |
|  | matrix_8x8_cc | yes | generic |  |  | unchecked | displays drop their forward voltage in every segment |
|  | matrix_8x8_ca | yes | generic |  |  | unchecked | displays drop their forward voltage in every segment |
|  | lamp | yes | generic |  |  | two pins | a lamp takes its rated power, and ten times as much when cold |
|  | motor_dc | yes | generic |  |  | two pins | motors draw their figures free and held |
|  | fan_dc | yes | functional |  |  | two pins | motors draw their figures free and held |
|  | buzzer_active | yes | functional |  |  | two pins | buzzers and speakers |
|  | buzzer_passive | yes | generic |  |  | two pins | buzzers and speakers |
|  | speaker | yes | generic |  |  | two pins | buzzers and speakers |
|  | piezo | yes | generic |  |  | two pins | buzzers and speakers |
|  | relay | yes | generic |  |  | unchecked | relays pull in and drop out where they say |
|  | relay_12v | yes | generic |  |  | unchecked | relays pull in and drop out where they say |
|  | relay_spst | yes | generic |  |  | unchecked | relays pull in and drop out where they say |
|  | relay_spst_12v | yes | generic |  |  | unchecked | relays pull in and drop out where they say |
|  | relay_dpdt | yes | generic |  |  | unchecked | relays pull in and drop out where they say |
|  | relay_dpdt_12v | yes | generic |  |  | unchecked | relays pull in and drop out where they say |
