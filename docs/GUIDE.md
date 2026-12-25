# Using BENCH

## The idea
A project holds one circuit. You draw it, BENCH works out which pins are joined, and the simulator solves the voltages and currents. Nothing leaves the tablet.

## Draw
1. Tap **New project** on the home screen, or open an example. There are 70, in eight groups from a voltage divider to a door lock with a keypad; the search field finds them by title and description. Opening one makes a copy, so you cannot spoil it. Ten of them come already built on the breadboard, and *Electret microphone preamp* also has its finished circuit board: open that one to see the whole path at once.
2. Open the library (the books icon), tap a category, then a part, then the sheet. Hold a part in the library to make it a favourite. Drop a part on a wire, or just beside it, and it turns and snaps *into* the wire. While placing, use the rotate and mirror buttons in the hint bar.
3. Choose the wire tool and tap or drag from one pin to another. With the pen you can start on a pin without choosing the tool.
4. Place a **ground** at the point that should count as 0 V. If you leave it out, BENCH picks one (the minus side of the first source) and tells you which.

A tap on a wire selects the stretch up to the next junction, so deleting the wire to ground leaves the loop above it whole.

**Several parts at once.** Drag a frame from an empty spot, or switch on *Select several* and tap one after another. **Group** then keeps them together in both views: a tap on one picks them all, another tap just that one. The marker button **highlights** a part or a group in a colour. Groups can be named, copied, cut, pasted, duplicated, turned and locked. The buttons appear above the toolbar, and the same list opens when you hold a part.

Two wires that cross are **not** joined. A wire that ends on another wire is. A wire never lies on top of a part: draw it along a small part and it stops at the pins on both sides, let it go on a part and it joins the nearest pin, draw it across the middle and it goes around. To join both ends of a part on purpose, draw the wire around it.

**Loose pins are fine.** An open potentiometer wiper or an unused switch contact works as it would on a bench. Only the unused inputs of chips get a reminder, because on a real chip they pick up noise.

**Knobs and switches.** A potentiometer, light sensor or temperature sensor shows a knob beside it: drag it up or right to turn it. Tap a switch to flip it. After a run the results follow as you turn, as long as the analysis is quick. The inspector has the same control as a slider, and the keyboard button there takes an exact value.

**Typing values.** `4k7`, `100n`, `2.2u` all work. As in SPICE, `M` means *milli* and `MEG` means *mega*; BENCH warns when a value could be misread. A name in braces, such as `{R*2}`, uses a value you defined once under *Values you can reuse*.

**Your own parts.** Select a part with the values or model you want and tap *Save as my part*. It then appears under *My parts* in every project.

**Make a part.** In the library, *Make a part* builds a transistor, diode, op-amp or other type from the figures of a datasheet. You see its curves before you save it. It takes its drawing, body and pin order from a library part of the same kind, so check the pins. *Similar parts* lists what could replace a part and what would be different. A pack of your own parts can be shared as a file.

**Sheets.** A sheet with ports can be placed as a part on another sheet, so a filter you drew once can be reused.

## Run
Press play. The circuit runs until you press stop: LEDs light up, pulses of light inside the wires show the current, and knobs and switches work while it runs. This is the same in the schematic and on the breadboard.

A small bar appears while it runs: pause, one step, start again, the speed, and what is shown. Tap the speed for the run settings:

- **Speed of time**, from ten million times slower to a hundred times faster. A 1 kHz signal is a blur in real time; at 1,000 times slower you can follow it. If the speed turns orange, the circuit is too much work and runs slower than you asked.
- **Start**: with empty capacitors, or already settled.
- **Pause by itself after** a time you choose, and **Detail** for finer or quicker steps.

The eye opens what is shown: current on or off, from + to − or the way the electrons go, light, balls or dashes, their colour and speed, wires coloured by voltage, and a name on every node. The marks are a picture, not a measurement: they use a stretched scale.

**Turn a knob** and a small plate shows which way its contact moves, which side shrinks (▼) and which grows (▲). Light and temperature sensors show the same.

## Analyse
The chart button does one analysis and plots it. The sliders icon opens the setup:

| Analysis | It answers |
|---|---|
| Operating point `.op` | What are the steady voltages and currents? |
| Time `.tran` | What happens as time passes? |
| Frequency `.ac` | How much gets through at each frequency? |
| Sweep `.dc` | What happens as a source or value changes? |
| Noise, transfer, poles and zeros, sensitivity | The finer questions, once the circuit works |

The form writes the SPICE command for you, and you can edit the command directly; the form follows. Variations repeat a run for several values, temperatures or random tolerances (Monte Carlo).

If a run fails, BENCH says what happened, which part or node it probably is, and what to try. The *Log* tab keeps the simulator's own words.

## Understand
- **Explain this circuit** (in the menu under the project's name) looks for building blocks it knows, such as a divider, a filter or an amplifier stage. It first says in plain words what happens, then gives the formula with the values of your circuit. What it does not know, it does not guess.
- **By hand and simulated.** Below the formula stands the result by hand beside the simulated one, and by how many percent they differ. If they differ a lot, the text says which simplification is behind it.
- Select a part and tap *Explain* to read about that part alone.
- **Calculators** (home screen or the same menu): colour code, divider, RC, RL and RLC, filters, op-amp gain, LED resistor, 555, units, and for boards track width, via current, impedance and distances for high voltage. Each shows its formula, what it assumes, and the range in which it holds.
- **Eye diagram:** set a source to *Random bits*, run long enough for a hundred of them and open *Eye* in the results. All bits are laid on top of each other. The wider the opening, the easier the bits can still be told apart.

## Multimeter and oscilloscope
The gauge button opens them in the schematic; on the breadboard they are behind the wave button. Choose a probe, then tap a wire, pin or hole. Drag a probe by its grip to move it. Hold a part and choose *Measure across* to put red and black on its two ends.

- **Volts** needs both probes. **Ω** works with the power off, as in reality.
- **Moving the scope picture:** drag it. Up and down moves the chosen channel, sideways goes back and forth in time, pinching changes the time per square. The trace always stays in sight, and *Fit signal* brings everything back.
- **Ground of the scope:** *0 V* measures from the circuit's own zero, which BENCH chooses if you drew no ground. *Probe* gives the scope a ground clip of its own that you put where you like, so you can also see the voltage across a part in the middle of a circuit. A real scope's clip is usually joined to earth, so there you cannot put it just anywhere.
- **Amperes** in the schematic is a clamp: put red on the wire. On the breadboard the meter goes in line, so take the wire away and put the probes at its two ends.
- The oscilloscope has four channels; the next section is about it.
- **Logic analyser** (*Logic*): put the clips D0 to D7 on data wires. Say what each wire is, for instance SDA and SCL, and it writes the numbers it reads above the trace. Use it when a display stays dark: you see at once whether the program sends anything, and whether the part answers.
- **Bode plotter** (*Bode*): put red on the input and the scope on the output, choose the generator, and start. It shows how much gets through at each frequency, by how much it is late, and where 3 dB are lost.

## Oscilloscope in detail
Put CH1 to CH4 on the circuit and tap *Fit signal*. The controls below the picture are on five pages.

- **Trace:** which channels are on, volts per square, position, and AC coupling, which takes away the steady part so that a small ripple can be seen large.
- **Current** (on the Trace page): each channel can be a current clamp instead of a voltage probe. The app says where the clamp sits, for example "into R3 pin 1", and the trace is in amperes.
- **Add a trace** (on the Trace page): choose two traces and what to do with them: plus, minus, times, divided by. Voltage times current gives power. Or write a formula yourself, such as `ch1-ch2`, `abs(ch1)`, `lp(ch1,1k)` (only what is below 1 kHz), `hp(ch1,1k)`, `d(ch1)` (how fast it changes) or `idt(ch1)` (the area so far). There can be eight traces in all.
- **Measure:** frequency, period, peak to peak, highest, lowest, average, effective value, rise and fall time, pulse widths, duty cycle, overshoot and more, for any trace, and the delay between two traces. Tap a reading to keep it on the picture.
- **Cursors:** two lines for time and two for voltage. Drag them on the picture; the differences are shown, and 1/Δt as a frequency.
- **Trigger:** the picture stands still because each sweep begins at the same place of the wave. Choose the trace, the direction and the level (drag the mark at the edge). *Pulse* waits for a pulse shorter or longer than a time you give, which finds a rare glitch. *Once* waits for a single event and stops.
- **View:** time per square, *Spectrum* (which frequencies the signal is made of) and *X-Y* (one channel against another).
- **Hold** freezes the picture while the circuit goes on. What the memory holds can still be moved, zoomed and measured.

In the results of an analysis, *Two waves together, or a formula* does the same, for instance `V(n001)-V(n002)`.

Hold the pen above a wire, or tap it, to read its name, such as `V(n001)`. A running circuit adds its voltage and current. Parts show `I(R1)`.

## Breadboard
- **Boards:** the grid button adds one, as many as you like. Hold a board to move it or add another like it.
- **Parts:** take one from the library, or let the blocks button build your schematic, all at once or step by step. For a part with two legs, tap its two holes, or drag from one to the other. Anything else waits as a ghost: drag it, rotate it, then tap *Set it in*.
- **Knobs:** drag a knob on the board itself, or the slider in the bar, or tap the number and type the value.
- **Lock:** the padlock keeps a part, the supply or a board where it is. Its knobs and switches still work, and a drag across it turns the view. Hold an empty spot to lock or unlock everything. Schematic parts can be locked the same way.
- **Light and table:** the sun button sets how bright and warm the light is, where it comes from, and the table.
- **Wires:** choose the wire tool and drag from pin to pin, or tap both. Drag the middle of a wire to bend it, its ends to plug them elsewhere. With *Free, Along, Across* and *Height* you choose which way a pull may go. Wires find their own way around parts. A selected wire has buttons for square corners, straightening and height.
- **Select:** tap a part once for the part, again for one of its pins. Tap a hole to see everything it is joined to. Drag a part to move it. Its wires stay where they are, as on a real board.
- **Several parts:** switch on *Select several*, then tap them or draw a frame around them. They move, turn, copy and lock as one, and the wires between them come along. *Duplicate* and *Paste* give you a ghost: put it where you want it, then *Set it in*. Wires to the supply rails are copied, wires to other parts are not.
- **Highlight:** the marker button puts a coloured plate under a part or a group.
- **Text:** with the T button, tap where a note should stand. With a part selected the note stays with that part. Drag a note to move it, tap it to change its words or colour.
- **Solder board:** besides the plug-in boards there is a stripboard-like board for soldered builds, in the same list.
- **Heatsink:** select a power part and *Put a heatsink on*. The part then stays cooler for the same power. The figures are typical ones, not those of one maker.
- **Look around:** one finger beside the parts turns the view, two fingers move and zoom.
- **Supply and generator:** one box for DC, sine, square, triangle, ramp and pulse, with a current limit.
- **Too much current or heat:** you get a warning with the value and the limit first. After that the part burns out, until you tap *Replace*. You can turn this off in the run settings.

## When the two views differ
You can build on the breadboard without a drawing, or draw without building. If the two do not match, a number appears beside *Schematic | Breadboard*. Tap it.

- Each line says what is wrong, such as *R4 pin 1 should be joined to Q1 pin 1*. Tap it to see the pins: red is the one that is off, amber are the others.
- Then say which side is right. *Lay a wire* changes the breadboard, *Separate in the drawing* the schematic. Nothing changes by itself, and undo takes it back.
- **A schematic from your breadboard:** the blocks button, *Draw what is here in the schematic*.

## Circuit board
Choose **PCB** at the top. The panel on the left holds the steps in the order in which a board is made. A tick appears when a step is finished.

**The quick way:** *Make the board for me* places the parts, draws the edge and lays the tracks. One undo takes it all back. Parts that you placed or locked first stay where they are.

1. **Parts.** Tap a part in the list, then the board. Drag it to move it, and its tracks come along. Thin lines show which pads still have to be joined. A voltage source becomes a screw terminal, because that is where your real supply is connected.
2. **Edge.** Type a size, fit the edge around the parts, draw your own shape corner by corner, or take one from a DXF drawing. *Screw holes in the corners* adds holes for M3 screws.
3. **Copper.** *Lay the tracks* connects everything by itself. To do it by hand, choose the track tool and drag from pad to pad, or tap each corner. A track that would come too near to something turns red and says what is in the way. *Go on through a via* carries it to the other side. A **ground area** fills the free room with copper that belongs to ground.
4. **Checks.** Every distance, hole and connection is checked while you work. Tap a fault to see it. Repair it, or use the pencil to write down why it may stay.
5. **Files for the maker.** The button works once nothing is open in the checks. BENCH writes the files, reads them back and compares them with your board. The picture you see there is drawn from the files alone. The ZIP is what a maker wants. *Paper at 1:1* is for etching at home or for laying your parts on the print to see if they fit: measure the printed ruler first, it must be 100 mm long.

**A track in the way?** Switch on *Push other tracks aside* while you draw: other tracks move aside as far as the distances allow. Pads, vias, holes and the edge stand firm.

**Two tracks side by side** (the button *Draw two tracks side by side*) for signals such as USB D+ and D-. Start on a pad that has its partner beside it. A pair stays on one layer.

***Solid shape for CAD (STEP)*** gives you the finished board as a body for designing a housing. The parts are plain blocks of the right size.

**T** and **B** in the bottom bar choose the copper you work on. The cube shows the finished board in 3D: turn it with one finger, *Turn over* shows the underside, and the dots choose the colour of the paint.

**Other footprints.** Select a part and open *Footprint* on the right. Take another one, *Make your own* from the measurements in a datasheet, or *Open a KiCad footprint* (`.kicad_mod`). "Measure your part" means that such parts differ from maker to maker.

**Rules.** With nothing selected, the right panel holds what the maker can do. *Easy* suits hand soldering, *Etched at home* has wide gaps, *Fine* is for chips with narrow pins. Compare the numbers with your maker's page before you order.

Keys: R rotate, F other side, W track, V via while drawing, / change the corner, L lock, 3 the 3D view.

## Sensors, displays and motors
- **Sensors** have a slider for what they sense: temperature, light, distance, tilt. Move it while the circuit runs and watch the program react.
- **Displays** show what the program writes, in both views. A display that stays dark usually has the wrong address or no contrast voltage, as in reality.
- **Motors** need a driver. A motor straight on a pin overloads the pin, and BENCH tells you so.
- **Buzzers and speakers** can be heard, with the pitch the circuit gives them. The eye button, *Sound*, turns that off.
- **Radio modules and the SD card** only answer commands and pass text on. They say nothing about real radio.

## Microcontrollers
Place an **Arduino Uno, Nano or Mega**, or a bare ATmega328P, ATmega32A or ATtiny85. The button with the pointed brackets opens its program. Everything happens on the tablet, without a network.

1. **Write**, or take one from *Examples* in the **...** menu. `.ino`, `.h` and `.cpp` files can be opened and shared.
2. **Check** (the tick) looks for mistakes. Tap one to go to its line.
3. **Upload** puts the program on the chip and starts the circuit. Below you see how much of the chip's memory it fills.

- **Serial** shows what the chip sends and lets you answer. *Curves* draws the numbers: print them as `light:300 temp:21`.
- **Stop at a line:** tap its number. The whole circuit stands still there, so you can measure in peace. Then go on, or step to the next line.
- **Inside** shows the variables, the pins and the registers of the running chip.
- **Finished programs** made elsewhere can be loaded as a `.hex` file. A HEX file made here also works on a real chip.

The language is the usual Arduino one, with `Serial`, `Wire`, `SPI`, `Servo`, `EEPROM`, `Stepper`, `LiquidCrystal`, `String`, classes and simple templates. Libraries that are not built in can be added as files if they are plain enough. Inline assembler works for simple cases.

A tablet has to calculate every pin change. Slow signals run in real time; a pin that switches a hundred thousand times a second does not, and the bar at the top then shows the real pace.

## Measure
The results can stand at the bottom, left, right, or in a floating window: use the panel button in their top bar. Drag the edge between the circuit and the results to share the space. Drag the window by its bar and resize it by its corner. BENCH remembers the place.

After an analysis the probe is chosen. Tap a wire for its voltage, a part for its current, hold a part for its power. In the plot:

- Pinch and drag to look closer. Tap to place cursors A and B; the table below shows the difference, slope, frequency, average and RMS between them.
- **+** adds a trace from a formula: `V(out)/V(in)`, `d(V(out))` for the slope, `integ(I(R1))` for the running total, `dB(V(out))`.
- *Spectrum* shows which frequencies a signal contains and its distortion.

## How far to trust it
Tap *notes about accuracy* under a plot. Most parts are **typical**: right for the type, not for one maker's exact part. **Simplified** parts do the job but leave out detail. The library uses no maker's own models; you can import one from a file.

Mains circuits are for simulation only. Do not build them from BENCH.

Pin numbers marked as not checked must be compared with the datasheet before you wire a real part.

## Files
From the project's name at the top: share the project file, the SPICE netlist, or a PNG, SVG or PDF. The home screen can import `.bench` projects and SPICE netlists; anything it could not convert is listed.

**LTspice** (`.asc`) and **KiCad** (`.kicad_sch`, `.kicad_pcb`, or the whole project as a ZIP) open too. A part that BENCH does not know becomes a box with its real pins, so the wiring stays right. A list tells you what was replaced or left out; read it before you trust a result.

**To KiCad:** *Share or export > KiCad project (ZIP)*. Unpack it and open the `.kicad_pro` file. In the board editor press B once, which fills the copper areas. BENCH saves by itself and keeps five earlier versions in case a file is damaged.
