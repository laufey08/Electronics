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

**New in 0.2.1**

21. **Go from the breadboard back to the schematic a few times.** This crashed before.
22. **Sun button on the breadboard:** change the light, its warmth and the table.
23. **Place a resistor:** tap two holes. Then try two holes at opposite ends of the board: it should say how far the legs reach.
24. **Place a potentiometer or a chip:** drag it, rotate it, then *Set it in*. Try to put it onto another part: refused.
25. **Turn the knob of the potentiometer with your finger on the board,** and the two knobs of the supply. While it runs, the slider in the bar should stay under your finger. Tap the number to type a value.
26. **Lock a part** with the padlock and drag across it. It should stay, and its knob should still turn.
27. **In the schematic, delete the short wire to ground.** The loop above it should stay whole.

28. **Drag the oscilloscope's picture** up, down and sideways. The signal should stay in sight. Then choose *Ground: probe* and put it on another pin.

**New in 0.2.2**

29. **On the breadboard, switch on *Select several*** (dashed square with an arrow) and tap two parts, or draw a frame around them. Tap *Group*. Then drag one of them: both should move with their wires.
30. **Tap *Duplicate*,** drag the ghost to a free place, turn it, *Set it in*. Do the same in the schematic: there the copy then waits to be built on the breadboard.
31. **Highlight the group** with the marker button and give it a name. Both views should show it.
32. **T button:** tap a free place, write a note, drag it, change its colour. Then select a part and add a note to it: it should follow the part.
33. **Open the 5 V supply example and build it.** No wire should go through a part. Tell me which one if you find any.
34. **Tap a wire and choose *Height*,** then drag its bend: it should only go up and down. The same with *Along* and *Across*.
35. **Place an Uno, a Nano and a stepper driver.** They are boards of their own now.

**New in 0.3.0**

36. **Put an Uno on the schematic, press the button with the pointed brackets, choose *Examples*, *Blink*, then *Upload*.** With a resistor and an LED at pin 13 it should blink once a second.
37. **Type with the on-screen keyboard and, if you have one, a real one.** The line you type should stay in sight above the keyboard. Make a mistake on purpose and press the tick: it should name the right line.
38. **Example *Echo*:** open *Serial*, type something and send it.
39. **Tap a line number while a program runs.** Everything should stand still there. Then step, and go on.
40. **Build the same circuit on the breadboard** and run it there. Tell me the pace shown in the bar (such as *0.8x*). It is the one number I cannot measure here.
41. **Wires beside a capacitor, the legs of push buttons and potentiometers, and probes between tall parts:** these were wrong before. Nothing should float or go through a part.

**New in 0.4.0**

Please run *Settings, Check this device* once more. It now also moves a breadboard with 100 parts, and I need those numbers.

42. **Open a display example** and press the play button. The text should be readable in both views.
43. **Move the slider of a sensor** while the circuit runs. The circuit should not start again.
44. **Build a circuit, then take one wire out of the breadboard.** A number appears beside *Schematic | Breadboard*. Tap it, look at the marked pins, and mend it from either side.
45. **Start an empty project on the breadboard,** put in a few parts and wires, then the blocks button, *Draw what is here in the schematic*. Is the drawing readable?
46. **Buzzer:** an active buzzer on 5 V, or the Arduino example *Melody* with a passive one. Can you hear it, and does it stop when you pause?
47. **Logic analyser:** clips on the two data wires of the display. Does it show the address and the text?

**New in 0.5.0**

48. **Open the 555 blinker, choose *PCB*, then *Make the board for me*.** How long does it take? Then the cube: turn the board, turn it over, change its colour.
49. **Drag a part with the finger, then with the pen.** Its tracks should follow. Undo.
50. **Lay a track by hand:** track tool, drag from pad to pad. Try to cross another track: it should turn red and say why.
51. **Make the files, then *Paper at 1:1*.** Print it at 100 % and measure the ruler. Lay a real chip on the print if you have one.
52. **If you send the ZIP to a maker's site,** look at the picture there before you order. I could only check the files with one other program.
53. **Open *Motor speed control*, run it on the breadboard and turn the knob from end to end several times.** It must keep running.
54. **Turn the 3D view while it runs.** Is it smooth? Are the letters on the parts clean once it stands still?

**New in 0.5.1**
55. **Open three examples from groups you know from class** and run them. Are the drawings easy to read, and do the numbers agree with your own calculation?
56. **Oscilloscope on *Integrator*:** put CH1 on the input and CH2 on the output, tap *Fit signal*, then *Add a trace*, CH1 − CH2. A third trace appears.
57. **Make CH3 a current clamp** and touch a resistor. Is the value what Ohm's law says?
58. **Measure page:** tap *Frequency* and *Vpp* (peak to peak). They stay on the picture.
59. **Drag the trigger mark at the edge of the screen** up and down with a finger and with the pen. Is it easy to catch?
60. **Home screen:** scroll through all the examples. Is it smooth while the pictures are being drawn?

**New in 1.0.0**
61. **Settings > Check this device,** and send me the report. It holds the last two open figures of the whole plan.
62. **Open *Electret microphone preamp*** and go through *Schematic*, *Breadboard* and *PCB*. All three should be finished.
63. **Explain this circuit** (menu under the project's name) on an amplifier. Is the text understandable? Do the two columns agree?
64. **Import an LTspice or KiCad file of your own.** Read the list of what was changed and tell me what should have come through.
65. **Oscilloscope, *Measure*:** two traces, look at phase and rise time.
66. **On the PCB, switch on *Push other tracks aside*** and drag a track through a narrow place.
67. **Settings, text size to the largest.** Is anything cut off?
68. **Put a heatsink on a voltage regulator** on the breadboard. Does it look right, and does its warning go away?

If something is wrong, a screenshot and the step number are enough.

**New in 1.0.1**
69. **Scroll the start page to the end**, then open *Weather station* and press play.
70. **Run a circuit on the breadboard and zoom in and out.** Does the light stay inside the wires? Is the movement smooth?
