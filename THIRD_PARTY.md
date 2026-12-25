# Third-party software in BENCH

Everything here is allowed in a closed or open app. Nothing under the GPL is included. The full licence texts are in `licences/` and in the app under Settings, Licences.

## Inside the app

| Part | Version | Licence | Used for |
|---|---|---|---|
| ngspice | 47 | Modified BSD, with parts under LGPL-2.1, MIT and public domain | Circuit simulation |
| Inter | 4.1 (Latin, Greek and symbols only) | SIL Open Font License 1.1 | All text |
| Lucide | 1.96.0 | ISC | Most interface icons |
| Kotlin, kotlinx.serialization, kotlinx.coroutines | 2.5.0, 1.13.0, 1.11.0 | Apache-2.0 | Language and libraries |
| AndroidX: Compose, Activity, Lifecycle, Room, DataStore, Core | see `gradle/libs.versions.toml` | Apache-2.0 | Interface, project list, settings |
| Filament | 1.82.0 | Apache-2.0 | The 3D pictures of the breadboard and the finished circuit board |
| Clipper2, in the Java version by Michael Carleton (`third_party/clipper2`, unchanged) | 3.0.0 | Boost Software License 1.0 | Joining, cutting and widening shapes for copper areas and board files |

Test tools (JUnit, Robolectric, Roborazzi) and build tools (Gradle, Android SDK and NDK) are not in the app.

## ngspice in detail

ngspice is a mixture of licences, so three things were done on purpose.

- **GPL parts are deleted before building.** `native/build-ngspice.sh` removes the XSPICE `table` models, `tclspice.c` and the Verilog and VHDL adapters, and stops if they are still there.
- **LGPL parts stay in their own file.** The KLU solver and the parameter code (`numparam`) are LGPL. They are inside `libngspice.so`, which is a separate library that can be replaced.
- **Small changes were made:** the signal handlers are removed because they break Android's own, one memory fault is corrected, and time steps can be shortened for microcontrollers. The script and `native/bench_live.c` hold the exact edits.

**If you give the app to other people**, the LGPL asks you to also offer the source of `libngspice.so`: the ngspice 47 archive plus `native/build-ngspice.sh`. Using it yourself needs nothing.

ngspice's archive also contains example circuits and manufacturers' models. None of them are used.

## Made for BENCH

- Part symbols, the part library and all simulation models. The models use typical values, not a manufacturer's file.
- The wire, ground, supply, mirror and bus icons.
- Example circuits and example programs.
- The AVR chips, the compiler and the Arduino functions. Chip data (register addresses, memory sizes) was read from avr-libc's headers, which are BSD-licensed. Function names are Arduino's, the code behind them is ours.

avr-gcc and simavr (both GPL) were used on the build machine to compare results. Nothing of them is in the app.

KiCad's symbol library was used on the build machine to compare pin numbers (`tools/check_pinouts.py`). Only the list of part names that agree is in the app; no KiCad file is.

KiCad's footprint library was used on the build machine in the same way (`tools/check_footprints.py`), to compare pad positions with footprints that BENCH works out from the measurements of each package. gerbv (GPL) was used there to read the board files with a program that is not ours. Nothing of either is in the app.

LTspice, CRUMB and KiCad were references for which features matter. None of their code, artwork, icons or model files are here. "LTspice" is a trademark of Analog Devices and is mentioned only to say which files can be imported.
