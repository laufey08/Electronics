# Decisions

Choices made while building, in the order they came up. Each says why, and what it costs if it turns out to be wrong.

## How the app is put together
1. **All Android screens live in one `app` module; `core-model`, `library`, `schematic` and `sim-engine` are plain Kotlin.** The plain parts run and are tested on a laptop in seconds. Cost: `app` grows; it can be split later without touching the logic.
2. **No Material design library and no navigation library.** The look is our own, and there are only a few screens. Cost: we maintain our own buttons and sheets.
3. **ngspice runs in a second process, and Stop means ending that process.** After a fatal error ngspice cannot be used again, and some circuits never return. Ending the process is the only stop that always works. Cost: about a second to restart.
4. **No permissions at all.** Files go in and out through Android's own pickers and share sheet.
5. **Wires that cross do not connect. A wire that ends on another wire does.** This is the usual schematic convention and avoids accidental joints.

## Simulation
6. **`.step` and Monte Carlo are done by BENCH as separate runs**, because ngspice has no `.step`.
7. **My own switch model, `bench_edge`.** ngspice may take a time step that jumps over the moment a threshold is crossed, which made 555-style oscillators run slow. The model makes the solver land on the crossing. Cost: slightly more steps.
8. **Class-D audio (PAM8403) and stepper currents (A4988) are shown as averages**, not each switching pulse. Simulating every pulse would take minutes and look the same to the ear or the motor.
9. **Not simulated inside otherwise working chips:** the SG3525 sync pin, the XR2206 symmetry pins, and CD4047 retriggering.
10. **Serial and programmable chips came with the microcontrollers.** Until 0.3.0 they could only be drawn and wired. Since 0.4.0 the converters, memories, clocks and displays answer a program (see 70).
11. **Values with a unit show "M" for mega (1 MΩ); values without one show "Meg".** In SPICE a bare M means milli. What you type always follows SPICE.

12. **Every point in a circuit leaks a little to ground (1 TΩ).** Real circuits do too. Without it a loose pin or a point between two capacitors has no defined voltage, and ngspice then fails or, worse, returns a wrong answer. Cost: about one part in a billion of error in a kilohm circuit.
13. **ngspice's last-resort guess is never shown as a normal result.** When it cannot find the starting voltages it runs the circuit for 10 µs and calls that steady. BENCH first tries its own ways, and says so if only the guess is left.
14. **Without a ground symbol, the minus side of the first source counts as 0 V**, and BENCH says so.
15. **A wire never lies on top of a part.** Nobody can see what it joins, and from pin to pin it shorts the part. A part dropped on a wire goes into it, and a two-pin part turns to fit. A wire drawn along a part with up to three pins stops at its pins; across its leg it joins that pin. Across the middle, or over a chip, it is led around and joins nothing, because guessing a pin there would build the wrong circuit. A connected part that is moved over a wire pushes the wire aside. If there is no room, a moved wire becomes two net labels.
16. **The simulator process is Android's isolated kind:** no files, no network, no access to other data. The engine is also built without any way to start a program, and only known instructions reach it. Project files from others are therefore only data.
17. **Turning a knob repeats the last analysis** if it took under 3 seconds. Slower ones wait for Run.

## Library
18. **Pin numbers are written from memory, then compared with KiCad's symbol library as a second source.** The build machine cannot reach the makers' datasheet sites. The app says which pinouts agree and which are unchecked, and PARTS.md lists them. Cost: a mistake in an unchecked part would matter when you wire a real one, so check its datasheet.
19. **No part is labelled MANUFACTURER or FITTED.** No maker's model was used and no curve was fitted, so nothing may claim it. Everything is GENERIC or FUNCTIONAL.

## Screen and touch
20. **One finger on empty canvas draws a selection box; two fingers move the sheet.** Once the pen has been used, fingers move the sheet and the pen draws.
21. **After a run the probe tool is chosen**, since measuring is what comes next.
22. **The Schematic | Breadboard | PCB switch is hidden** until the other two views exist.
23. **Custom colours:** you choose hue, strength and canvas brightness. BENCH works out the lightness so that text always has a contrast of at least 4.5 to 1. Exports always use the light palette, because they are printed.
24. **Made for the Xiaomi Pad 7:** pictures are checked at its 3:2 screen in landscape, upright and split screen, at a scale of 2.79, measured from a picture the user sent. The app asks for the fastest refresh rate the screen has. Phones and other tablets still work.

25. **The library shows symbols in a grid, by category and group.** Chips all look like boxes, so their categories have a picture of the job instead.
26. **The results panel can be docked on three sides or float.** It never hides the whole circuit. Phones offer the bottom and the window, because there is no room beside it.

    When no net has a name, a first run plots the busiest nets, so the graph is never empty. The first wire or part you tap replaces them.

## Building and testing
27. **This project lives in the public repository `laufey08/electronics`**, as asked. The signing key and personal data are never in it.
28. **The library's JSON files are the original**, edited directly. No generator stands behind them.
29. **One fix to ngspice itself:** after a run with coupled lines it kept using memory it had given back. `native/build-ngspice.sh` corrects this.
30. **The code is checked against Android 10's Java functions, and text patterns against Android's stricter rules.** Both checks exist because the app once worked on the laptop and failed on Android.
31. **The Filament 3D speed test (item 1.06) moved to the start of Run 2.** It needs a real graphics chip, which the build machine does not have, and nothing in Run 1 uses it. Cost: if Filament is too slow on the tablet we learn it in Run 2, before any 3D part is made.
32. **The signing key lives in `~/.bench-signing`, outside the project.** `scripts/sign-release.sh` makes it on first use.

## Breadboard and running circuits (Run 2)
33. **The breadboard is simulated from its holes, the schematic from its drawing.** Strips and jumper wires decide what is joined on the board. A wrong hole therefore gives a wrong result there, as in reality, even if the schematic is right.
34. **One long run instead of many short ones.** PLAN 2.4 wanted 10 ms pieces. ngspice now runs one endless analysis, and a turned knob changes the value inside it. Voltages never jump, and nothing is lost between pieces. Adding or removing a part starts a new run from the voltages of the old one.
35. **Supplies on the bench stop at 10 A unless you set a limit.** An ideal source would push a million amperes through a slip of the wire and tell you nothing. One-time analyses still use ideal sources.
36. **A part over its limit warns first and burns later:** at twice the limit after about 1.5 s, at ten times after a sixth of a second. Limits marked "typical" belong to the kind of case, not to one datasheet. On the schematic nothing burns, it only warns.
37. **Moving a part leaves its wires where they are**, because real wires do not follow either. Dragging a wire's end moves it.
38. **A finger on a hole that is taken means the pin in it.** The wire goes to a free hole of the same strip, never to the next row.
39. **Run and analyse are two buttons.** Run keeps the circuit going until you stop it. Analyse does one analysis and plots it.
40. **Moving marks show current on a stretched scale**, or a microampere would stand still beside an ampere. Current below a ten-thousandth of the largest one is not drawn: a leak through an LED that is off looked like a real current. The marks are pulses of light inside the wire, evenly spaced, and one enters the next wire exactly when one leaves. Their tail shows the direction even while paused. Balls and dashes can be chosen.
41. **The schematic's ammeter is a clamp around the wire**, so nothing has to be cut open. On the breadboard it goes in line, as a real one does, because learning that matters there.
42. **What a knob does is read from the same formulas the simulator gets**, so the picture cannot disagree with the result.
43. **The light over the bench has its own setting** and does not follow the dark theme: a bench in the dark is hard to read, whatever the colour of the buttons.
44. **On the breadboard, a finger on a knob turns it; a finger on the body moves the part.** The supply's own two knobs work the same way.
45. **A part with two legs is placed by its two holes, everything else as a ghost that is moved and turned until "Set it in".** Legs have a real reach. Too far apart is refused with the distance, not stretched.
46. **Bodies cannot go through each other.** The test uses the turned rectangle under each body and gives 0.45 mm, so neighbouring rows still work.
47. **A lock holds the place, not the value,** separately in each view. A drag that starts on a locked thing moves the view. A part on a board that is moved goes along in its holes. Rotating, taking off and deleting ask to unlock first.
48. **A schematic wire ends at every junction and pin.** Deleting or moving one stretch then leaves the others alone. When a branch is deleted, the straight wire becomes one piece again. Older drawings are split when they are opened.
49. **The oscilloscope's trace cannot be dragged out of sight,** and with *Ground: probe* each channel is the difference to one shared clip. The clip draws no current and is not tied to earth, unlike a real one.
50. **Wires and leads go around bodies.** Each body is cut into thin columns with a lowest and a highest point, and a wire takes the least odd arc that clears them all. Later wires also make way for earlier ones.
51. **A chip on a board of its own has the body of that board:** Uno, Nano and the stepper driver. A chip that is only made for surface mounting still sits on an adapter, because that is the only way to plug it in. Parts whose body changed are put in again when an old project is opened.
52. **Bending a wire has a chosen line:** free over the board, along the numbers, across the letters, or height. A pull along one line changes nothing else.
53. **A group belongs to the circuit, not to a view,** so it is the same in both. A part is in one group at most. A tap picks the whole group, a second tap just the one part. Highlight colours are shared as well; they never restart a simulation.
54. **Parts that move together take their wires along; one part alone leaves them behind,** as a hand would. Ends in the strips of other parts stay plugged in and the wire stretches. A single locked part holds the others, because moving the rest would pull the circuit apart.
55. **A copy keeps only the wires between its own parts and those to the supply rails.** A wire to any other part would silently join two circuits. A copy appears in the view where it was pasted, like any part placed there. One pasted in the schematic waits to be built on the breadboard.
56. **A note stands on the bench or on a part.** On a part it moves with it and goes when the part is taken off.
57. **ngspice may not change the process's signal handlers.** It set SIGILL to "end the process" after each calculation, which Java relies on on some computers. The tests died at random because of it.

## Microcontrollers (0.3.0)
58. **Programs are compiled on the tablet, by a compiler of our own.** PLAN 3.1 sent code to a laptop. That needs a network and a second machine, and avr-gcc itself is GPL and far too large to carry. Ours takes the part of Arduino C++ that sketches use and makes real AVR machine code, so the same HEX file also runs on a real chip. The laptop script (2.33) is therefore dropped. Checked against avr-gcc: the same programs must print the same, including thousands of random ones.
59. **The chip is simulated instruction by instruction,** with its timers, converter and serial ports, also written for BENCH. Checked against simavr with random programs. simavr and avr-gcc only ran on the build machine; nothing of them is in the app.
60. **Chip and circuit take turns.** The chip runs ahead until one of its pins changes, and the circuit is calculated exactly up to that moment. A pin is a voltage behind a resistance of about 25 Ω, not an ideal switch, so an overloaded pin sags as in reality. A breakpoint stops the time of the whole circuit.
61. **The start-up pause and the bootloader are left out.** A real Uno waits about 65 ms after power-up, and up to a second more for a new program. In a slowed-down circuit that would look like a fault.
62. **While running live, chip pins that touch nothing are not calculated by the circuit engine.** Their level is still shown. This made an Uno several times faster. One-time analyses calculate every pin.
63. **The USB cable is a 5 V supply behind half an ohm,** and the voltage regulators are simple ones: they hold their voltage, drop out and limit their current, but do not heat up.
64. **The engine is only steered when a circuit has a microcontroller.** All other circuits are calculated exactly as ngspice alone would. The engine's search for the starting voltages is never steered, or some circuits hang.
65. **Three small limits of the compiler are on purpose:** `%f` in `printf` prints `?` as on a real Uno, numbers below 1.2e-38 become zero, and `Serial` does not exist on the ATtiny85, which has no serial port.
66. **The text of a program is part of the project** and of Undo. *Upload* keeps the finished HEX beside it, so a project opens and runs without compiling again. When the text has changed since, the app says so.
67. **On an upright tablet the program stands below the circuit, otherwise beside it.** Each remembers its own place.

## Probes and wire tips
68. **A test probe that cannot stand at a pin is put on an extension lead.** The tip comes down beside the parts, never through one. If there is no free place around the pin, a thin lead with a clip bridges the distance, as you would do on a real bench.
69. **A hole that a body covers is drawn darker** and takes no wire, because nothing could reach it.

## Parts that talk to a program
70. **Displays, sensors with a data line, clocks, memories and smart LEDs run beside the circuit engine,** in the same process and in step with the microcontroller. They see the voltage on each pin and drive it through a resistance, like the chip does. Between 40 % and 60 % of the supply an input keeps the level it had, unless the datasheet says otherwise.
71. **A wire that only joins data pins is not calculated as a voltage.** If nothing but such parts hangs on it, its level is worked out directly. That is many times faster and gives the same bits. No current animation is drawn on it, because no current is calculated. As soon as a resistor or a probe that needs volts is on the wire, it is calculated like any other.
72. **Sensors get sliders for what they sense:** temperature, humidity, distance, light, tilt. Moving one while the circuit runs does not restart it.
73. **Radio modules and the SD card are labelled FUNCTIONAL.** They answer commands and pass text on. Nothing about range, interference or a real network is claimed.
74. **The logic analyser listens to eight clips** and stores only the changes, so a quiet line costs nothing. It names what it reads as I2C, SPI, serial or 1-Wire. The threshold can be set.
75. **The Bode plotter does a real frequency analysis** of the circuit at its present working point. It replaces the generator you choose by a small test signal and puts it back afterwards. It says nothing about large signals, which a real Bode plotter would clip.
76. **Drawing and breadboard are compared all the time, and neither is changed by itself.** Each difference names its pins and has a button for either side. "All at once" adds and rewires, but never takes a part away.
77. **A schematic drawn from the breadboard is laid out by the app.** It is always connected correctly, but a person would often arrange it more nicely. Move the parts afterwards; the wires follow.
78. **Buzzers and speakers play the pitch and loudness of the circuit,** also when it runs slower than real time. The character of the sound is that of a simple buzzer, not of one maker's part. An active buzzer has a tone of its own, 2.3 kHz as is typical.
79. **A terminal on the table takes one wire.** Where three or more meet, the builder uses the rail or an empty strip. Without a separate supply the plus rail belongs to the 5 V pin of the Arduino.

## Circuit board
80. **The board always follows the schematic.** It has no connections of its own, so there is nothing to compare or merge: what is not joined yet is a thin line and an open check.
81. **The steps stand where the library stood.** Placing a part on the board that is not in the schematic makes no sense, so the panel shows the way from parts to files instead.
82. **A voltage or current source becomes a screw terminal.** On a real board the supply comes from outside. A part that should not be on the board can be left off with a written reason.
83. **Footprints are worked out from the measurements of the package,** not copied. 128 were compared with KiCad's; 5 differ, each for a known reason, such as a wider hole for thick pins. Parts that differ from maker to maker say "measure your part".
84. **Tracks run in steps of 45 degrees, on a grid of 0.635 mm for parts.** The autorouter works on a finer grid of its own. It lays all tracks, takes up those that are in the way and tries again. What it cannot connect stays a thin line and is counted.
85. **Files are held back while a check is open.** A written reason lets one fault stay. The reason is saved in the project.
86. **The comparison of the files trusts nothing of the board.** It joins copper and holes as they stand in the files and asks which pads belong together. Tests also read the files with gerbv, a program that is not ours; the areas agree within 1 %.
87. **Rule sets stay on the safe side.** The makers' pages could not be opened from the build machine. The numbers come from what a web search quoted from JLCPCB and OSH Park on 25 December 2026, and were rounded to the safe side. The app asks you to compare them.
88. **The current a track carries is an estimate** by the formula of IPC-2221: 10 degrees warmer, copper 35 µm thick.
89. **A circuit above 42 V alternating or 60 V direct gets a warning** before the files leave the app. BENCH does not check the distances that such a board needs.
90. **The drawing of the board is dark in both themes,** so that the copper colours look the same in both.
91. **Relay SRD:** the two contacts at its far end were swapped on the breadboard compared with KiCad's drawing. They now agree. A breadboard built with the old version may show a difference to the schematic; tap it and choose which side to change.
92. **Supplies and modules have an output capacitor of 1 µF**, as real ones do. Without it the current limit of a supply could jump between its two ends in one instant, and the motor example stopped with "could not find a way past this moment".
93. **Coils of motors, relays, solenoids and steppers lose energy in their iron**, modelled as a resistor of about 100 times their own resistance beside the coil. An ideal coil rings for ever when it is switched off, which no real one does, and the simulator had to follow every swing.
94. **A live run that gets stuck goes on by itself** from the last voltages, in a calmer way of calculating, at most five times within 50 ms of simulated time. Only then does it stop and say so. Generators start their wave anew when this happens.
95. **While the 3D view moves it may be drawn a little less sharp** to keep its pace; the picture that stands still is always at full sharpness. The circuit is worked out at most about 90 times a second, also on a 144 Hz screen.
96. **The oscilloscope's traces are eight in all:** four channels and four made from others. A made trace is worked out from what the memory holds, so it can be added after the event.
97. **A current clamp belongs to the scope, not to the drawing.** It reads the current into the pin or wire end that the channel touches, positive into the part. The choice is not saved with the project.
98. **555:** its discharge pin leaked a little when it was switched off and could pull the timing capacitor below zero. Fixed; the times agree with the hand calculation within 2 %.
99. **INA128 and AD620 worked upside down** (gain -49 instead of +51). Fixed, and now checked by an example. Projects that swapped the inputs to make up for it must swap them back.
100. **Op-amps have 20 pF at their output.** Without it, a comparator made from an op-amp flips in no time at all, which the simulator cannot follow.
101. **Schmitt-trigger inputs notice a slow voltage at the right moment.** Before, the simulator could pass the threshold by a whole step, and an oscillator made from one gate was several percent off. The same helper as in the 555 now stops it exactly there.
102. **The simulator gives up a time step after 20 tries instead of 100** and takes a shorter one. Oscillators with op-amps run about four times as fast. Close to the shortest possible step it still tries 100 times.
103. **Knobs in the examples turn right for more**, as people expect. That means the right end of the potentiometer goes to the supply.
104. **Examples are in eight groups.** Each has a hand calculation in the tests, and each is also built on the breadboard by the app and must give the same voltages there.
105. **The automatic builder avoids holes that lie under a part**, and wires go straight up and over where no arc fits. A probe that would touch a wire on every side goes to another hole of the same strip or wire.
106. **Limits of parts are judged fairly.** The voltage across a part is taken between its legs at the same moment; before, the extremes of both legs were added up, and a sound capacitor could be called overloaded. Heat and current count as an average over 0.02 s, so a circuit that runs in slow motion is not blamed for each pulse. A blinking LED with too much current is still caught.
107. **Every example must run without hurting a part.** The endurance test fails when a part in an example goes over a limit in the second half of its run. Load resistors and converter coils in the examples therefore carry a rating that fits.

## The rest and the last check (1.0)
108. **Sheets inside KiCad files are laid into one circuit.** Their parts and nets keep names that show where they came from.
109. **An unknown part becomes a box with its real pins.** The wiring stays right and the import notes name it. For parts with a near relative in the library, BENCH takes that one and says so, for example a TL081 for an op-amp that only one maker has.
110. **Boards with more than four layers lose the inner ones beyond that,** with a note.
111. **A KiCad export carries hidden BENCH fields,** so that a project comes back with the same parts. Copper areas are written unfilled; KiCad fills them when you press B. KiCad's simulator does not know BENCH's random bits.
112. **Pushing moves tracks only.** Pads, vias, holes, locked tracks and the edge stand firm. Pairs stay on one layer and do not push.
113. **STEP files hold plain bodies for the parts,** made from their footprint and height. STEP files of other people cannot be read in.
114. **Random bits are the 127-bit pattern PRBS-7,** the same in every run, so that two runs can be compared.
115. **The formulas for made and library transistors were corrected after measuring the result in the simulator.** The recovery time of the 1N34A was a guess and is gone.
116. **A part you make borrows drawing, body and pin order from a library part.** Drawing one from nothing would be a second editor.
117. **A heatsink is a property of a power part,** with typical figures for three sizes.
118. **A solder board instead of a board with single pads:** its holes are joined like a breadboard's, so circuits move over without a change.
119. **After a switch flips, the simulator takes one step in a calmer way** (backward Euler). Before, a coil that was cut off could swing between two wrong values from step to step.
120. **Ten finished examples are stored as files,** built by the app itself and checked by a test, so they open at once.
121. **Files with leftovers are healed when they are opened.** Taking a part off the breadboard that was never drawn left its program or board place behind, and such a file could not be opened again.
122. **Tabs slide sideways when large letters leave no room;** before, the words were cut to dots.
123. **Two checks that need the tablet stay open:** the frame times of the 200-part drawing and of the 100-part breadboard. The build machine has no graphics chip.
124. **154 pinouts have no second source.** They are marked in the app and in PARTS.md. The makers' datasheets could not be opened from the build machine.
125. **The release script compares the APK with the source folders.** Android's packager leaves out files whose names start with `_` or `.` without a word. The tests read the folders, so they could not notice. A missing file now stops the release.
126. **The current in the 3D view is drawn by the 3D engine**, as ribbons that turn to the camera, no longer on the layer above it. Two layers reach the screen at different moments, so they drifted apart whenever the view moved. A wire in front now also hides the current behind it. Cost: the 3D picture is drawn anew for every step of the marks, which takes more of the battery. The frames, names and rings above the scene follow the camera of the newest 3D picture instead of the finger.
