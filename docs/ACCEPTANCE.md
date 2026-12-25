# Acceptance report, version 1.0

Measured on the build machine, a Linux computer without a graphics chip. What only the tablet can show is marked.

## Circuits with a known answer

| Test | By hand | Simulated | Allowed | Result |
|---|---|---|---|---|
| RC low-pass, 1 kΩ and 1 µF: cutoff | 159.15 Hz | 159.16 Hz | 1 % | passed |
| The same, 1 ms after a step | 63.21 % | 63.21 % | 1 % | passed |
| Series RLC, 10 Ω, 1 mH, 1 µF: resonance | 5032.9 Hz | 5034.7 Hz | 1 % | passed |
| The same, Q | 3.162 | 3.163 | 2 % | passed |
| 555 blinker, 1 kΩ, 10 kΩ, 10 µF | 6.86 Hz | 6.82 Hz | 5 % | passed |
| Bridge rectifier, 12 V RMS, light load | 15.57 V | 15.42 V | 15.2 to 15.9 V | passed |
| Transistor amplifier against Ubuntu's own ngspice | 2.0591 V at the base | 2.0591 V | 0.1 % | passed |

## The three views

| Test | How | Result |
|---|---|---|
| Schematic and breadboard agree | every example is built on the breadboard by the app, the connections are compared, and the voltages must be the same | passed |
| Pins agree for every part | symbol, model, breadboard and footprint are compared for all 740 parts | passed. 154 pinouts have no second *source*; they are marked |
| Board files in another program | the files are read by gerbv, and their copper has the same area within 1 % and the same connections | passed |
| One project from start to end | the microphone amplifier: drawing, breadboard with nothing missing, board with nothing missing and no fault, files that agree with the board | passed |

## Safety of your work

| Test | How | Result |
|---|---|---|
| Crash while saving | the save is cut off at every point; an intact version must remain | passed |
| App killed while editing | killed on the emulator four seconds after an edit, then started again | passed: the edit was there |
| Damaged or hostile files | thousands of damaged projects, KiCad, LTspice, footprint, part, DXF and HEX files, and half-typed programs. They must be refused with words, or do no harm | passed |
| Random use | random edits in all three views, and a program that presses everything on the screen, 20,000 presses per round | passed after the faults it found were mended |
| Permissions | the app asks for none, not even the internet. The simulator runs in a process that Android keeps away from your files | passed |

## Ease of use

| Test | How | Result |
|---|---|---|
| Screen reader | every button has a name | passed; not tried with TalkBack itself |
| Size of buttons | at least 48 dp | passed |
| Contrast | at least 4.4 to 1 for every colour setting | passed |
| Large text | pictures at 1.5 times, tablet and phone | passed |
| Colour-blind eyes | distances between the trace colours and between the copper layers, worked out for three kinds of colour blindness | passed after new colours were chosen; the distances are small beyond the fourth trace |

## Open: needs the tablet

- Frame times of the 200-part drawing and the 100-part breadboard. *Settings > Check this device* measures them. The goal is 90 % of the pictures within 8.3 ms.
- Pen, palm, vibration and sound.
