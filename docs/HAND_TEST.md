# What to try on the Xiaomi Pad 7

These are the things a computer without a screen, pen or graphics chip cannot judge. Allow about 15 minutes.

1. **Settings > Check this device > Start.** Every line should say OK. Tap *Share the report* and send it back: it holds the frame times and the simulation speed.
2. **Open the RC low-pass filter and press the chart button.** V(out) should climb to about 0.63 V after 1 ms. Tap the plot to place cursor A, then drag.
3. **Tap a wire, then a part, then hold a part.** You should get its voltage, its current and its power.
4. **Two fingers:** drag to move, pinch to zoom, tap to undo. **Three fingers:** tap to redo.
5. **Pen:** hover over a pin (a preview should appear), drag from it to draw a wire, and rest your palm on the glass while you draw. Nothing should move or be drawn by your palm.
6. **Turn the tablet upright, then put BENCH beside another app.** Nothing should overlap or be cut off.
7. **Draw something of your own:** a source, two resistors, a ground. Run `.op` from the analysis setup.
8. **Swipe BENCH away from the recent apps in the middle of an edit**, then open it again. At most the last few seconds should be missing.
9. **Share a project as a PDF** and open it in another app.
10. **Rebuild the LED and potentiometer circuit** with the wiper left open. With 5 V, a blue LED and 10 kΩ, `.op` should show about 240 µA. Then drag the knob, and connect the wiper to the lower end and drag it again: now the current changes.
11. **Tap a switch** to flip it.
12. **Results panel:** put it left, right and floating; drag and resize the window; close and reopen the project. It should be where you left it.
13. **Settings > Colours:** pick your own, in light and dark.

**New in 0.2.0**

14. **Open the 555 LED blinker and press play.** The LED should flash about seven times a second and light should run inside the wires. Set the speed ten times slower.
15. **Hold the pen above a wire.** Its name and voltage should appear.
16. **Gauge button:** put red on the 555's OUT pin and black on ground, then try the oscilloscope's channel 1 and *Fit signal*. About 6.8 Hz.
17. **Turn a potentiometer while it runs.** The plate should show which side shrinks.
18. **Breadboard tab, blocks button, Build the rest at once, then play.** This is the first time the 3D view meets a real graphics chip, so please tell me if it is smooth.
19. **Lay a jumper from pin to pin, bend it, make it square, move its end.** Drag a resistor. Add a second board.
20. **Take the LED's resistor away and bridge it with a wire.** You should get a warning, then smoke.

If something is wrong, a screenshot and the step number are enough.
