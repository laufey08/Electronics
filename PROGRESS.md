# Progress

To resume: read this file, then `PLAN.md` section 10 (ticked items are done), `docs/SPEC-10-LIBRARY.md` (the library list; it overrides PLAN.md) and `DECISIONS.md`.

**Last version sent: 1.0.1.** It is on branch `finish`. All lists are done except what needs the tablet: PLAN 1.06, 1.70, 2.36 and 3.29 (frame times, from *Settings > Check this device*) and 1.29 (154 pinouts without a second source). Results of the last check: `docs/ACCEPTANCE.md`. Target device: Xiaomi Pad 7.

## Goals now, in this order
Requests made while Run 2 was being built. Ticked means: passes its tests on the laptop build. The 3D picture has only been seen on a slow emulator, never on a real graphics chip.

- [x] A. Run the circuit continuously in both views: pause, step, restart, speed, run settings. Analyses keep their own button.
- [x] B. Multimeter and oscilloscope on the schematic too: probes on wires and pins.
- [x] C. Node and branch names on hover or tap, V(n001) and I(R1), with live values.
- [x] D. Show which way a knob sweeps and which resistance falls. Also rheostat, LDR, thermistors, trimmer capacitor, photo parts, switches.
- [x] Lights and moving current in both views, with settings (direction, speed, arrows, voltage colours).
- [x] Wires pin to pin and bendable, highlighting, dragging, any number of boards. Built and tested by gestures; not yet sent.
- [x] E. All test suites green, commit, push.
- [x] F. Send a signed APK with pictures: 0.2.0, the first one with the breadboard.
- [x] F2. 0.2.1, from what came back after the first use on the tablet: crash on leaving the breadboard (3D objects were freed in the wrong order), knobs that turn on the board itself, light and table of the 3D view, typing a number beside every slider, a bar that stands still while a slider moves, placing by two holes or as a ghost, bodies that cannot overlap, locks, wires deleted stretch by stretch.
- [x] F3. 0.2.2: wires go around bodies, Uno, Nano and stepper driver with their own bodies, bending along a chosen line, several parts at once, groups, highlights, copy and paste in both views, text notes on the bench.
- [x] F4. 0.3.0, microcontrollers: a compiler for Arduino code inside the app, a simulated AVR chip that runs in step with the circuit, code editor with Check, Upload, serial monitor and curves, stops at lines, Intel HEX in and out; Uno, Nano, Mega 2560, ATmega328P, ATmega32A, ATtiny85 (PLAN 2.24 to 2.33).
- [x] F5. 0.4.0, parts: 740 parts, all simulated; displays, sensors with sliders, motors, servos, memories, clocks, smart LEDs, radio and SD modules (FUNCTIONAL); logic analyser and Bode plotter; differences between the two views with a fix for either side; a schematic drawn from the breadboard; buzzers and speakers can be heard; three new examples; 100-part speed check.
- [x] F6. 0.5.0, circuit board: footprints for all parts and your own, placing and tracks by hand or by the autorouter, copper areas, checks while you work, Gerber, drill, parts list, placement list, PDF and SVG at 1:1, a viewer that compares the files with the board, the finished board in 3D (PLAN 3.01 to 3.19 without 3.11).
- [x] F7. 0.5.1: oscilloscope with 19 measurements, traces made from others, current clamps, cursors, pulse trigger, spectrum and X-Y; 56 more examples (69 in all) in eight groups, each checked against a hand calculation and built on the breadboard. Faults found on the way are in DECISIONS 98 to 105.
- [x] 0.5.1 also: the bench fits itself again when a panel opens, as long as nobody turned the view; while a probe is being placed its question stands where the tools were. Damage warnings no longer add up the extremes of both legs, or take one pulse for steady heat; no example overloads a part any more (transformer, bridge, power supply, LM317, buck and boost did).
- [x] F8. 1.0.0 (holds all of 0.6.0): calculators, "Explain this", by hand beside simulated, LTspice and KiCad files in, KiCad project out, pushing tracks aside, pairs, STEP, eye diagram, own parts with curves, similar parts, packs, KiCad footprints, heatsinks, solder board, ten finished examples, more readings on the oscilloscope.
- [x] Fault hunt for 1.0. Found and mended: a project that could not be opened again after a part was taken off the breadboard; a program or drawing that was not saved while someone kept editing without a pause; a damaged DXF drawing that hung the app; crashes on SVG export of a plot, on an unknown name in a waveform, on two own parts of one name, and on a difference that was already gone; tabs cut off with large text; trace colours too alike for colour-blind eyes.
- [x] 1.0.1, from use on the tablet: the app stopped at the Arduino examples, because the Android packager had dropped a file whose name starts with an underscore; the current in the 3D view is part of the scene now, so it no longer drifts from the wires while zooming.

**Known blemishes:** long names are tiny on small parts in 3D; buck, boost and fast logic run far slower than real time; the choice "current clamp" of a scope channel is not saved; pairs do not push other tracks; a live run that got stuck starts its pulse sources anew.

Faults of 0.3.0 found and mended on the way: assigning an object with virtual functions, a destructor or a String did nothing; a global object that was only constructed was reported as missing; the ATmega32A serial speed setting lay in the wrong place. In the builder: a part could cover all holes of its own rows, and a third part on the table got no wire.

## Added after the first preview
Knobs and switches on the schematic, the library as an icon grid, a results panel that docks or floats, circuits with loose pins or no ground, parts that go into the wire they are dropped on, and the security fixes from the first review.

**0.1.2:** wires and parts never lie on top of each other (DECISIONS.md 15). Known blemish: a wire led around a part can cross its name or value.

**0.1.3:** the results panel also docks, resizes and floats when the tablet is upright, and on phones. Upright tablets now get the tablet layout with side panels.

## Seen working
- Unit and circuit tests on the laptop build of the engine: `./gradlew test`.
- On an Android 11 emulator without graphics: start, open an example, run it in the separate `:sim` process, results, share sheet with a valid PDF, and recovery after the `:sim` process was ended by force.

- Version 0.1.1 on the same emulator: update over the old version, Check this device with the isolated simulator, recovery after a forced crash, Stop during a long run, placing parts from the icon library, a run without ground or wires, and the floating results window.
- Only in automatic tests so far: turning knobs, flipping switches, the left and right results positions, hostile project files.

## Not seen yet; needs the tablet
Pictures on real Android, frame rate, touch, pen, palm rejection, vibration, speed on arm64.

## Rules for whoever continues
- Library files are JSON in `library/src/main/resources/library`. After changing pins run `python3 -I tools/check_pinouts.py <clone of gitlab.com/kicad/libraries/kicad-symbols> --write`.
- `python3 tools/parts_md.py` rewrites PARTS.md; run the `sim-engine` tests first.
- Rebuild the engine with `native/build-ngspice.sh linux|arm64|x86_64` after changing `native/`.
