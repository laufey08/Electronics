# Using BENCH, part 1: draw, simulate, measure

## The idea
A project holds one circuit. You draw it, BENCH works out which pins are joined, and the simulator solves the voltages and currents. Nothing leaves the tablet.

## Draw
1. Tap **New project** on the home screen, or open an example.
2. Open the library (the books icon), tap a category, then a part, then the sheet. Hold a part in the library to make it a favourite. Drop a part on a wire, or just beside it, and it turns and snaps *into* the wire. While placing, use the rotate and mirror buttons in the hint bar.
3. Choose the wire tool and tap or drag from one pin to another. With the pen you can start on a pin without choosing the tool.
4. Place a **ground** at the point that should count as 0 V. If you leave it out, BENCH picks one (the minus side of the first source) and tells you which.

Two wires that cross are **not** joined. A wire that ends on another wire is. A wire never lies on top of a part: draw it along a small part and it stops at the pins on both sides, let it go on a part and it joins the nearest pin, draw it across the middle and it goes around. To join both ends of a part on purpose, draw the wire around it.

**Loose pins are fine.** An open potentiometer wiper or an unused switch contact works as it would on a bench. Only the unused inputs of chips get a reminder, because on a real chip they pick up noise.

**Knobs and switches.** A potentiometer, light sensor or temperature sensor shows a knob beside it: drag it up or right to turn it. Tap a switch to flip it. After a run the results follow as you turn, as long as the analysis is quick. The inspector has the same control as a slider, and the keyboard button there takes an exact value.

**Typing values.** `4k7`, `100n`, `2.2u` all work. As in SPICE, `M` means *milli* and `MEG` means *mega*; BENCH warns when a value could be misread. A name in braces, such as `{R*2}`, uses a value you defined once under *Values you can reuse*.

**Your own parts.** Select a part with the values or model you want and tap *Save as my part*. It then appears under *My parts* in every project.

**Sheets.** A sheet with ports can be placed as a part on another sheet, so a filter you drew once can be reused.

## Simulate
Press the play button to run the selected analysis. The sliders icon opens the setup:

| Analysis | It answers |
|---|---|
| Operating point `.op` | What are the steady voltages and currents? |
| Time `.tran` | What happens as time passes? |
| Frequency `.ac` | How much gets through at each frequency? |
| Sweep `.dc` | What happens as a source or value changes? |
| Noise, transfer, poles and zeros, sensitivity | The finer questions, once the circuit works |

The form writes the SPICE command for you, and you can edit the command directly; the form follows. Variations repeat a run for several values, temperatures or random tolerances (Monte Carlo).

If a run fails, BENCH says what happened, which part or node it probably is, and what to try. The *Log* tab keeps the simulator's own words.

## Measure
The results can stand at the bottom, left, right, or in a floating window: use the panel button in their top bar. Drag the edge between the circuit and the results to share the space. Drag the window by its bar and resize it by its corner. BENCH remembers the place.

After a run the probe is chosen. Tap a wire for its voltage, a part for its current, hold a part for its power. In the plot:

- Pinch and drag to look closer. Tap to place cursors A and B; the table below shows the difference, slope, frequency, average and RMS between them.
- **+** adds a trace from a formula: `V(out)/V(in)`, `d(V(out))` for the slope, `integ(I(R1))` for the running total, `dB(V(out))`.
- *Spectrum* shows which frequencies a signal contains and its distortion.

## How far to trust it
Tap *notes about accuracy* under a plot. Most parts are **typical**: right for the type, not for one maker's exact part. **Simplified** parts do the job but leave out detail. The library uses no maker's own models; you can import one from a file.

Mains circuits are for simulation only. Do not build them from BENCH.

Pin numbers marked as not checked must be compared with the datasheet before you wire a real part.

## Files
From the project's name at the top: share the project file, the SPICE netlist, or a PNG, SVG or PDF. The home screen can import `.bench` projects and SPICE netlists; anything it could not convert is listed. BENCH saves by itself and keeps five earlier versions in case a file is damaged.
