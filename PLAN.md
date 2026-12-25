# BENCH: Plan

Status: approved and in progress. From version 0.3.0 on, `docs/PLAN-2.md` leads.
Written 2026-12-23. Versions and licences marked "checked" were read from the source that day.

**Goal.** One offline Android app that takes an electronics project from schematic, to simulation, to 3D breadboard, to PCB, to manufacturing files, using one shared circuit.

**How to read this.** Sections 1–3 are the decisions worth your attention. Section 4 onward is the detail I build from. Section 10 is the full checklist.

---

## 1. Read this first

### 1.1 What I need from you

| # | What | Why | If you don't |
|---|---|---|---|
| 1 | **A GitHub repository** attached to this session | This build machine is temporary and is wiped when idle. Today there is nowhere to save the code. | Work can be lost between sessions |
| 2 | **Your tablet, at three moments** (one per run) | This machine has no graphics hardware or fast emulator. It cannot measure frame rate, touch, stylus, haptics or sound. | I report those items as "not verified", never as passed |

For item 2 you either install the APK and tap **Diagnostics → Run**, which produces a text report to send back, or connect your laptop through Remote Control so I can use `adb` on it.

### 1.2 Can this fit in 3 runs?

The full list is 150 checklist items across what are normally three separate products. I will build in checklist order so that every stopping point is usable, but **finishing everything in three uninterrupted sessions is not guaranteed**. A run may span several sessions; saying "continue" resumes from PROGRESS.md.

If time runs short, items are cut in this order, first to go first:

1. The "only if time remains" items (section 10, Stretch)
2. KiCad export, DXF import, PCB impedance calculator
3. Logic analyser, Bode plotter, motor and sensor models on the breadboard
4. Extra library parts beyond those the examples need

Never cut: simulation correctness, pin-mapping tests, autosave, rule checks before export.

### 1.3 Two conflicts in the brief, and how I resolved them

- Section 0 says start building without approval; the last line says stop for approval. I followed the last line. After you approve, I won't stop again except for the reasons section 0 allows.
- Eye diagram is listed in section 6 (Run 1) and also under "only if time remains". I treat it as a stretch item. The same applies to 4 layers, autorouter, push-and-shove, differential pairs, STEP and ATtiny85.

### 1.4 Facts found while planning that shaped the design

| Finding (checked in the ngspice 47 source) | Consequence |
|---|---|
| No `.step` support, as you suspected | BENCH expands `.step` into separate runs and overlays them |
| A `save none` mode keeps only the newest sample when used as a library | Live breadboard simulation can run indefinitely without filling memory |
| Voltage sources can be marked `EXTERNAL`: the app supplies their value at every time step | Knobs, buttons and Arduino pins can change *during* a run, without a restart |
| The app can shorten the engine's next time step | Arduino pin edges can land at the correct instant |
| WAV read/write is built in since version 47 | No custom audio-file code |
| The XSPICE `table` models and two Verilog/VHDL adapters are GPL | Left out of our build |
| `numparam` and the KLU solver are LGPL | Fine for any kind of app, provided ngspice stays a separate, replaceable library file |
| Its example folder contains vendor models (e.g. `TLC555.LIB`) | Must not be bundled; BENCH uses its own models |

---

## 2. Architecture

### 2.1 The central idea: intent versus reality

The three views do not each hold "a circuit". There is one **intended** circuit, and each view can report what its own drawing **actually** connects.

```
                    Circuit (the intent)
           parts · values · models · footprints · nets
          ▲                  ▲                    ▲
          │ defines          │ compared with      │ compared with
     Schematic wires    Breadboard strips     PCB copper
                        + jumper wires
```

- **Schematic** wires define the intended nets.
- **Breadboard** connectivity is computed from which holes share a metal strip, plus jumper wires.
- **PCB** connectivity is computed from which copper shapes touch.

This matters most in simulation. **Breadboard simulation uses what is physically wired, not what the schematic says.** If you plug a wire into the wrong hole, the simulated circuit misbehaves as the real one would. That is the point of the tool.

A single comparison function finds mismatches between intent and either physical view, listing exact pins (`U1.3 is on net OUT in the schematic, on net GND on the breadboard`). You choose which side to fix; nothing is overwritten silently.

If you start on the breadboard with no schematic, "Make schematic from breadboard" turns the physical connections into the intent.

### 2.2 Processes

```
 Main process                                   ":sim" process
┌─────────────────────────────┐   Binder/AIDL  ┌───────────────────────────┐
│ UI, editors, 3D, project    │ ─────────────► │ SimService                │
│ SimQueue (one job at a time)│                │  libbenchsim.so (C++)     │
│ Autosave                    │ ◄───────────── │   ├ AVR processor core    │
└─────────────────────────────┘ shared memory  │   └ libngspice.so (LGPL)  │
                                 (waveforms)   └───────────────────────────┘
```

If ngspice crashes, only the right-hand box dies. The app reports it, restarts the service, and continues the queue. The process is also restarted after any fatal engine error, because ngspice keeps global state that cannot be trusted afterwards.

### 2.3 Modules

Your suggested list, plus one addition.

| Module | Type | Responsibility | Depends on |
|---|---|---|---|
| `core-model` | plain Kotlin | Circuit, project file, undo, units, netlist comparison | none |
| `library` | plain Kotlin + data | Part definitions, pin maps, SPICE models, footprint generator | core-model |
| `sim-engine` | Kotlin + C++ | Netlist writer, analyses, `.step`, error translation, ngspice bridge | core-model, library |
| `mcu` | C++ + Kotlin | AVR emulation, hex loading, laptop compile client | core-model, sim-engine |
| `design-system` | Android | Colours, type, motion, components, gallery | none |
| `schematic` | Android | Schematic editor, ERC, import/export | core-model, library, design-system |
| `waveform` | Android | Viewer, expressions, FFT, cursors | core-model, sim-engine, design-system |
| `scene3d` **(added)** | Android | Filament wrapper: camera, picking, materials, procedural meshes | core-model |
| `breadboard3d` | Android | Workbench, wiring, live simulation, instruments | scene3d, sim-engine, mcu, design-system |
| `pcb` | Kotlin + Android | Geometry, routing, DRC, pours, Gerber, viewer | core-model, library, scene3d, design-system |
| `app` | Android | Home, navigation, settings, learning tools | all |

`scene3d` exists because both the breadboard and the 3D board view need the same renderer.

**Rule:** all circuit logic lives in code with no Android dependency, so it is tested here at full speed, including the real ngspice engine compiled for Linux.

### 2.4 Live simulation loop

1. The breadboard is converted to a netlist from its physical connections.
2. Potentiometers, buttons and switches become elements whose control value is an `EXTERNAL` source.
3. ngspice runs one very long transient with `save none`.
4. Each accepted time step is written to a ring buffer in shared memory. LEDs, meters and scopes read from it.
5. If the engine is ahead of real time it is paused briefly. If it is behind, the speed badge shows the measured ratio, for example "0.2x real time".
6. Adding or removing a part changes the circuit's structure, so the run restarts. Capacitor voltages are carried over where possible, and the restart is shown.

### 2.5 Arduino and analog together

The analog engine and the processor each have their own idea of time, so they advance in lockstep:

1. ngspice proposes a step from `t` to `t + dt`.
2. The AVR core executes instructions up to that moment, using pin voltages from the last accepted step.
3. If an output pin changes partway through, the step is shortened so the change lands exactly there.
4. The pin drives the circuit through a realistic output resistance. An input pin has a high impedance, an optional pull-up, and the datasheet's HIGH/LOW thresholds.

**Limit, to be shown in the app:** inputs are seen up to one time step late. The maximum step is capped to keep that delay small.

---

## 3. Key decisions

Reasons are brief here; DECISIONS.md will track changes from Run 1 onward.

| Topic | Decision | Why |
|---|---|---|
| Undo | The project is immutable data. Undo keeps earlier versions, which share unchanged parts in memory | Covers every edit in every view with no per-command undo code |
| Autosave | 1 s after the last edit: write a temporary file, flush it, swap it in. Keep the last 5 versions | A crash can never leave a half-written project |
| 2D drawing | Compose Canvas, which Android already renders on the GPU, plus culling and cached layers | No second graphics engine. Replaced only if the 200-part benchmark fails |
| 3D models | Generated in code from real package dimensions | Original, small, and lead spacing is exact |
| Footprints | Generated from datasheet/IPC dimensions, not copied from KiCad | KiCad's libraries are CC-BY-SA, which adds obligations |
| Numbers | Parsed once by our own unit parser and written to ngspice in plain form (`4700`) | Prevents `4k7`, `M`/`MEG` and `1F` (one femtofarad!) from being misread |
| Part models | Our own typical-value models, labelled "BENCH typical" | Vendor models usually cannot be redistributed |
| AVR core | Port the MIT-licensed avr8js to C++ | The main alternative, simavr, is GPL-3.0 |
| Compiling sketches | On your laptop with `arduino-cli`; `.hex` import always works | See 3.1 |
| Code editor | Our own, on Compose text input | The main ready-made option (sora-editor) is LGPL, and we need little of it |
| Translucent bars | Tinted transparency, no live blur | Live blur over a moving 3D scene costs frame time |
| Dependency injection | Plain constructors | No framework needed |
| Application ID | `app.bench.eda`; test builds `app.bench.eda.dev` | Hard to change after release. Tell me now if you want another |
| Release signing | `scripts/sign-release.sh`, run on **your laptop**, creates the key and signs | The private key never exists on this temporary machine. You must back it up |
| Minimum Android | Android 10 (API 29), target API 36 | Needed for low-latency stylus drawing. The Pad 7 shipped with Android 15 |

### 3.1 Why not compile Arduino code on the tablet?

Android 10 and later forbid running programs from an app's writable storage. The only route is shipping `avr-gcc` inside the APK as fake "libraries". That means rebuilding a large GPL compiler for Android, and accepting its distribution terms.

Instead, a small Python script runs on the laptop beside `arduino-cli`. It shows a one-time pairing key, you type it into the app once, and every request is then signed with that key. The app needs Android's network permission for this feature only. It makes no other connections, and the feature is off until you pair.

---

## 4. Data model

### 4.1 Types

```kotlin
data class Project(
    val formatVersion: Int, val id: ProjectId, val name: String,
    val circuit: Circuit,             // the intent, shared by all views
    val schematic: SchematicLayout,   // positions, wires, labels, directives
    val breadboard: BreadboardLayout, // boards, lead-to-hole map, jumpers
    val pcb: PcbLayout,               // outline, placements, tracks, vias, pours, rules
    val analyses: List<Analysis>, val firmware: List<Firmware>, val models: List<ImportedModel>,
)
data class Circuit(
    val parts: Map<PartId, Part>, val nets: Map<NetId, Net>,
    val sheets: Map<SheetId, Sheet>, val params: List<Param>,
)
data class Part(
    val id: PartId, val refDes: String, val definition: PartDefId, val sheet: SheetId,
    val values: Map<String, String>,  // as typed: "4k7", "{R*2}"
    val tolerance: Double?, val model: ModelRef?, val footprint: FootprintId?,
)
data class PinRef(val part: PartId, val terminal: TerminalId)
data class Net(val id: NetId, val name: String, val pins: Set<PinRef>, val netClass: String)

data class PartDefinition(
    val id: PartDefId, val terminals: List<Terminal>, val symbol: Symbol,
    val spice: SpiceBinding?,         // null -> no "Simulate" badge
    val breadboard: LeadMap?,         // null -> no "Breadboard" badge
    val footprints: List<PadMap>,     // empty -> no "PCB" badge
    val ratings: Ratings, val pinoutSource: PinoutSource?,
)
```

### 4.2 Why pin mapping is safe by construction

A part's terminals have **names**, such as B, C and E. Symbol pins, SPICE nodes, breadboard leads and footprint pads each map to those names, never directly to each other.

A transistor whose package order differs (2N3904 is E-B-C, BC547 is C-B-E) then changes one map only. A test checks every part: each map must cover every terminal exactly once.

The test catches inconsistency, but not a wrong datasheet reading. So each part records the datasheet, revision and page used. **A part without a checked source does not get the PCB badge.**

### 4.3 The three functions everything relies on

```kotlin
fun BreadboardLayout.physicalNets(circuit: Circuit, library: Library): Netlist
fun PcbLayout.physicalNets(circuit: Circuit, library: Library): Netlist
fun compareNetlists(intent: Netlist, actual: Netlist): List<PinMismatch>
```

### 4.4 Rules

- PCB coordinates are whole nanometres, so there is no rounding drift. Schematic coordinates are whole grid units. Breadboard positions are hole addresses.
- Deleting a part from the breadboard or PCB only *unplaces* it. "Delete from project" is a separate, named action.
- A value may be changed in any view, because all views edit the same `Part`.

### 4.5 Project file: `name.bench`

A zip containing `manifest.json` (format version, app version), `circuit.json`, `schematic.json`, `breadboard.json`, `pcb.json`, `analyses.json`, `models/`, `firmware/` and `thumbnail.png`. Waveform results are cached outside it.

Import checks: total and per-file size limits, compression-ratio limit, no path escapes, schema validation, and no missing references. Older versions are upgraded one step at a time, with a sample file of each version kept as a test. Newer versions open with a clear refusal. The format is documented in `docs/FILE_FORMAT.md`.

---

## 5. Libraries and licences

### 5.1 Shipped in the app

| Library | Version (checked) | Licence | Use |
|---|---|---|---|
| Kotlin, coroutines | 2.5.0, 1.11.0 | Apache-2.0 | Language |
| kotlinx.serialization | 1.13.0 | Apache-2.0 | JSON |
| Jetpack Compose BOM, Material 3 | 2026.12.00, 1.5.0 | Apache-2.0 | UI |
| Navigation, Lifecycle, Activity | 2.10.2, 2.11.1, 1.13.1 | Apache-2.0 | App shell |
| Room, DataStore | 2.8.5, 1.3.0 | Apache-2.0 | Project index, settings |
| graphics-core, input-motionprediction | 1.0.4, 1.0.1 | Apache-2.0 | Low-latency stylus |
| Filament | 1.82.0 | Apache-2.0 (checked) | 3D |
| **ngspice** | 47 | Modified BSD, with **LGPL-2** parts (checked) | Simulation |
| avr8js (ported to C++) | 0.21.1 | MIT (checked) | AVR core |
| JTS Topology Suite | 1.20.0 | EPL-2.0 **or** EDL-1.0 (checked); we choose EDL, a BSD-style licence | Copper pours, clearances |
| Inter, JetBrains Mono | current | SIL OFL 1.1 (checked) | Fonts |
| Lucide icons | 1.96.0 | ISC (checked) | Interface icons |

Exact compatible sets are locked by the first successful build in Run 1. The Kotlin and AndroidX licences come from general knowledge, except Material 3, which I checked; all are re-read when THIRD_PARTY.md is written.

### 5.2 Used only for building or testing, not shipped

Gradle 9.9.4, Android Gradle Plugin 9.5.3, KSP 2.3.16, NDK r28c (28.2.13676358), Filament `matc`, Robolectric 4.18.1, Roborazzi 1.83.0. Also desktop ngspice, gerbv (GPL-2), avr-gcc and avr-libc from Ubuntu, and arduino-cli (GPL-3) on your laptop. Because these are not distributed with the app, their licences do not affect it.

### 5.3 Copyleft summary

- **No GPL code is shipped.** Excluded from the ngspice build: `xspice/icm/table`, `xspice/verilog/vpi.c`, `xspice/vhdl/ghdl_vpi.c`, `tclspice.c`.
- **LGPL is shipped**, inside `libngspice.so`. We must include the licence, offer the exact source and build script, and keep it a separate replaceable file. You could still sell or close the app.

---

## 6. Simulation engine plan

### 6.1 Build

ngspice is compiled three times by one script, `native/build-ngspice.sh`: arm64 Android, x86-64 Android (emulator), and x86-64 Linux (tests). The XSPICE model files ship as `libcm_*.so`, since the engine opens them by plain library name.

### 6.2 How each analysis is done

| Analysis | Method |
|---|---|
| `.op .tran .ac .dc .noise .tf .four .meas .pz .sens` | ngspice directly |
| `.step`, Monte Carlo, worst case | BENCH generates repeated runs and overlays them. Random runs store their seed, so results can be reproduced |
| Worst case | Every min/max combination up to 8 toleranced parts. Beyond that, sensitivity-guided, and labelled as an estimate |
| FFT, THD | Our FFT with selectable windows, cross-checked against ngspice's `fft` and `four` |
| Loop gain, phase margin | A probe part placed in the feedback path. Two AC runs (voltage and current injection) combined with Tian's method, so the loop is not broken |
| LTspice models | ngspice compatibility mode `ltpsa`. Unsupported constructs are listed by name on import |

### 6.3 Error translation

A table maps ngspice messages to *what happened*, *likely part or node* and *what to try*. Each entry has a test built from a circuit that truly fails that way. Unknown errors show the raw log and say it was not recognised. The raw log is always available.

---

## 7. Screens

```
Home ─ project grid · search · folders · templates · import · share
 ├─ Project
 │   ├─ [Schematic | Breadboard | PCB]      selection carries across
 │   │    left: Library    right: Inspector (phones: bottom sheets)
 │   ├─ Analysis setup      guided form ↔ live SPICE command
 │   ├─ Results             waveforms · tables · cursors · raw log
 │   ├─ Differences         schematic vs breadboard vs PCB, with fixes
 │   ├─ Breadboard: instruments · guided build · code editor · serial · registers
 │   └─ PCB: rules · DRC list · 3D board · Gerber viewer · export review
 ├─ Library manager         parts · custom parts · model import · footprint editor
 ├─ Learn                   calculators · examples · "Explain this"
 └─ Settings                theme · text size · laptop pairing · licences · Diagnostics
```

**Gestures.** A two-finger touch counts as "undo" only if both fingers lift within 250 ms with almost no movement; otherwise it is pan or zoom. When a stylus is in use, finger touches pan and never draw. Every gesture also has a visible button.

**Look.** Neutral surfaces, one accent colour, circuit fills the screen, controls float at the edges. Net colours come from the Okabe-Ito colour-blind-safe set and are always paired with a label or line style. Tokens and a component gallery are built before any screen.

---

## 8. Risks

| # | Risk | Likelihood | What I do about it |
|---|---|---|---|
| 1 | Scope exceeds three runs | **High** | Build in vertical slices, keep PROGRESS.md exact, use the cut order in 1.2 |
| 2 | Frame rate, touch, stylus and sound cannot be tested here | **Certain** | Diagnostics screen on your tablet; reported as unverified until then |
| 3 | A wrong pinout ruins a real board | Medium | Section 4.2, and the PCB badge is withheld without a checked source. Datasheet sites may be unreachable from here, which could limit how many parts get the badge |
| 4 | ngspice fails on Android | Low–medium | First experiment in Run 1. Fallback: ngspice as a separate executable packaged in the APK |
| 5 | Live simulation is too slow with Arduino | Medium | Honest speed badge, step-size control, digital-only parts simulated as events |
| 6 | Changing parts mid-run destabilises the engine | Medium | Only `EXTERNAL` values change mid-run; structural edits restart |
| 7 | A circuit does not converge | **High** (normal in SPICE) | Automatic retries with documented settings, always disclosed; translated errors |
| 8 | Results look right but are wrong | Medium | Every acceptance circuit is compared with *both* theory and desktop ngspice |
| 9 | LTspice files use features ngspice lacks | High | Import what is possible, list the rest line by line |
| 10 | Copper pour geometry errors | Medium | Integer coordinates, and re-reading exported Gerbers to compare areas |
| 11 | Hostile import files | Low | Size limits and strict parsers. `.include` cannot leave the project; ngspice `shell` and `.control` commands are stripped from imports |
| 12 | Android's new developer verification blocks sharing the APK | Low now | Google plans worldwide rollout in 2027. Installing with `adb` is stated to keep working |

---

## 9. Verification

### 9.1 Acceptance tests

Expected values below were recalculated from theory, and all of them agree with your brief.

| Test | Theory | Pass if | Where |
|---|---|---|---|
| RC low-pass, 1 kΩ, 1 µF | $f_c = 1/(2\pi RC) = 159.15$ Hz; 63.2% at 1 ms | within 1% | here |
| Series RLC, 10 Ω, 1 mH, 1 µF | $f_0 = 5032.9$ Hz, $Q = \frac{1}{R}\sqrt{L/C} = 3.162$ | within 1%, 2% | here |
| 555 astable, 1 k, 10 k, 10 µF | $1.44/((R_1+2R_2)C) = 6.86$ Hz | within 5% | here |
| 12 V RMS bridge, light load | $12\sqrt2 - 2(0.7) = 15.57$ V | 15.2–15.9 V | here |
| All four against desktop ngspice | same netlist, same settings | within 0.1% | here |
| Schematic vs breadboard | same circuit in both views | identical netlist, same results | here |
| Pin mapping, every part | four maps agree | 100% | here |
| Gerbers in an independent viewer | gerbv opens them; image matches design | no missing features | here |
| Kill app mid-edit | restart and compare | at most 2 s of edits lost | here for file logic, tablet for the real kill |
| 200-part schematic, 100-part breadboard | none | 90% of frames under 8.3 ms, 99% under 16.7 ms | **tablet only** |

### 9.2 What can be proven where

| Can be proven here | Needs your tablet |
|---|---|
| All circuit, PCB, file and netlist logic | Frame rate and smoothness |
| Real ngspice results (Linux build) | Touch, stylus, palm rejection |
| arm64 ngspice computes correctly (CPU emulation) | Haptics, buzzer sound |
| Real Arduino firmware on the AVR core | 3D appearance on its GPU |
| UI layout screenshots, APK builds | Release APK on HyperOS |

App launch will be attempted here on a software-only Android emulator. It is very slow and may not work; if not, launch also moves to the right-hand column and I will say so.

### 9.3 Definition of done for each item

A test that failed before and passes now, no broken tests elsewhere, the box ticked, PROGRESS.md updated, and a commit. Interface items also need: 48dp targets, a screen-reader label, light and dark, and both tablet and phone layouts.

---

## 10. Checklist

Built top to bottom within each run. `[T]` means final confirmation needs the tablet.

### RUN 1: Draw and simulate

**1A. Prove the risky parts**
- [x] 1.01 Gradle project, all modules, version catalogue, one-command build and test
- [x] 1.02 DECISIONS.md, PROGRESS.md and THIRD_PARTY.md started
- [x] 1.03 Experiment: ngspice built for Linux and arm64; RC circuit correct on both
- [x] 1.04 Experiment: ngspice inside the `:sim` process in an APK; forced crash leaves the app running `[T]`
- [x] 1.05 Experiment: XSPICE models load; `save none` run stays flat in memory; `EXTERNAL` source changes mid-run
- [ ] 1.06 Experiment: Filament breadboard with 830 holes and 100 parts, with frame-time report `[T]` *(moved to the start of Run 2: it needs a real graphics chip; see DECISIONS 20)*
- [x] 1.07 Diagnostics screen that runs benchmarks and shares a text report

**1B. Foundation**
- [x] 1.08 Shared circuit model for all three views, including hierarchy and parameters
- [x] 1.09 Unit parser: 4k7, 100n, 1meg, 2.2u, µ; ambiguity warnings for `M` and `F`
- [x] 1.10 Expressions such as `{R*2}`, with circular-reference detection
- [x] 1.11 Undo and redo across every view
- [x] 1.12 Project file: save, load, validate, migrate; format documented
- [x] 1.13 Autosave, 5 kept versions, crash recovery
- [x] 1.14 Netlist comparison, tested with hand-built mismatches

**1C. Design system and shell**
- [x] 1.15 Tokens: colour, type, spacing, motion; Inter font; light and dark
- [x] 1.16 Component gallery: segmented control, floating bars, grouped lists, bottom sheets, context menus, large titles, keypad
- [x] 1.17 Interruptible spring motion, reduced-motion option, adjustable text size, haptics `[T]` *(built; feel to be confirmed on the tablet)*
- [x] 1.18 Home: grid, live thumbnails, search, folders, templates, import, share
- [x] 1.19 Project shell: view switcher, library left, inspector right, phone bottom sheets
- [x] 1.20 Settings and licence screen

**1D. Part library**
- [x] 1.21 Part definition format with symbol, model, 3D, footprint, pinout, ratings, datasheet link
- [x] 1.22 Pin-map test covering every part
- [x] 1.23 Passives: R, L, C with parasitics, coupled inductors, transformers, potentiometer
- [x] 1.24 Diodes, Zeners, LEDs, bridge rectifier; BJT, JFET, MOSFET
- [x] 1.25 Op-amps, comparators, regulators, 555
- [x] 1.26 Switches, relays, transmission lines, controlled and behavioural sources
- [x] 1.27 Logic gates, flip-flops, counters, ADC and DAC bridges
- [x] 1.28 Search by name, value, category, package; favourites, recents, custom parts, badges
- [ ] 1.29 Pinouts checked against datasheets, with source recorded *(open: compared with a second source instead, because the datasheet sites cannot be reached from the build machine; 58 are unchecked, see PARTS.md)*

**1E. Schematic editor**
- [x] 1.30 Canvas: pan, zoom, grid, culling, level of detail
- [x] 1.31 Place, drag, snap, rotate, mirror, copy, multi-select, align
- [x] 1.32 Wires with right-angle routing, junctions, rubber-banding
- [x] 1.33 Net labels, power and ground symbols, buses
- [x] 1.34 Hierarchical sheets and reusable sub-circuits
- [x] 1.35 Engineering keypad and inspector editing
- [x] 1.36 SPICE directives as text on the schematic
- [x] 1.37 ERC: floating nodes, missing ground, shorted sources, unconnected pins, duplicate names; plain explanation, tap to jump
- [x] 1.38 Stylus: wire drawing, hover preview, palm rejection `[T]` *(built; feel to be confirmed on the tablet)*
- [x] 1.39 Keyboard shortcuts; two- and three-finger undo and redo with visible buttons
- [x] 1.40 Export netlist, PNG, SVG, PDF
- [x] 1.41 Import SPICE netlists, listing what was not converted

**1F. Simulation**
- [x] 1.42 Netlist writer, tested against reference files
- [x] 1.43 Job queue, progress, cancel, service restart after a crash
- [x] 1.44 `.op` with voltages and currents on the schematic
- [x] 1.45 `.tran`, `.ac`, `.dc` including nested sweeps
- [x] 1.46 `.noise`, `.tf`, `.pz`, `.sens`
- [x] 1.47 `.four`, FFT, THD
- [x] 1.48 `.meas` results table
- [x] 1.49 `.step` for parameters, temperature and models, overlaid
- [x] 1.50 Monte Carlo and worst case
- [x] 1.51 Loop gain and phase margin
- [x] 1.52 `.param .ic .nodeset .temp .options .model .subckt .lib .include`
- [x] 1.53 Sources: DC, sine, pulse, PWL, exponential, FM, AC, behavioural
- [x] 1.54 WAV input and output
- [x] 1.55 Guided analysis forms with two-way SPICE command editing
- [x] 1.56 Model import (.lib .mod .sub .cir), visual pin mapping, LTspice mode, unsupported list
- [x] 1.57 Error translation with raw log
- [x] 1.58 "Simplified model" notice wherever an ideal or typical model affects the result

**1G. Waveform viewer**
- [x] 1.59 Tap wire for voltage, tap part for current, long-press for power
- [x] 1.60 Multiple panes, linked zoom, pinch, pan, log and dB axes
- [x] 1.61 Two cursors: time, value, difference, slope, frequency
- [x] 1.62 Expressions: arithmetic, derivative, integral, average, RMS
- [x] 1.63 Bode plot with phase and group delay
- [x] 1.64 FFT windows, X-Y plots
- [x] 1.65 Overlay earlier runs
- [x] 1.66 Point reduction keeping the minimum and maximum of every pixel column; one-sample-glitch test
- [x] 1.67 Export CSV, PNG, SVG

**1H. Close Run 1**
- [x] 1.68 Analog examples: RC filter, RLC resonance, rectifier, 5 V supply, common-emitter, op-amp filter, electret preamp, 555 blinker, logic counter
- [x] 1.69 Acceptance tests: RC, RLC, 555, bridge, against theory and desktop ngspice
- [ ] 1.70 200-part schematic benchmark `[T]` *(built into Settings > Check this device; waiting for the figures from the Xiaomi Pad 7)*
- [x] 1.71 APK, user guide part 1, install commands, hand-test list

Added on request:
- [x] 1.72 Customisable colours: ready-made and your own, in light and dark
- [x] 1.73 The larger library of `docs/SPEC-10-LIBRARY.md`: all of 10.2, and models and symbols for 10.3 to 10.6, tracked in PARTS.md (14 serial or programmable parts are drawing-only until Run 2)
- [x] 1.74 Layout checked at the Xiaomi Pad 7 screen shape

### RUN 2: Build and program

**2A. Breadboard**
- [x] 2.01 Mini, half and full boards; joining; correct strips, rails and split rails, with connectivity tests
- [x] 2.02 Camera: orbit, pan, zoom, presets; finger magnifier `[T]`
- [x] 2.03 Resistors with correct colour bands, capacitors, LEDs, transistors, ICs
- [x] 2.04 Potentiometers, buttons, switches, 7-segment and character LCD displays
- [x] 2.05 Buzzers, motors, sensors, batteries
- [x] 2.06 Placement: hole snapping, preview, bending leads, haptics
- [x] 2.07 Jumper wires with colour and natural curves
- [x] 2.08 Selection shared with the schematic; inspector; undo

**2B. Live simulation**
- [x] 2.09 Physical netlist to live engine loop
- [x] 2.10 Knobs, buttons and switches respond without a restart
- [x] 2.11 Measured speed badge and pacing
- [x] 2.12 LED brightness from current, motor speed, buzzer sound `[T]`
- [x] 2.13 Overload: warning, then smoke or failure, with measured value and limit
- [x] 2.14 Animated current flow, labelled as a visual aid

**2C. Instruments**
- [x] 2.15 Multimeter
- [x] 2.16 4-channel oscilloscope with triggering
- [x] 2.17 Function generator; adjustable supply with current limit
- [x] 2.18 Logic analyser
- [x] 2.19 Bode plotter

**2D. Staying in sync**
- [x] 2.20 Differences screen: exact pins, fix either side
- [x] 2.21 Build from schematic, one part at a time
- [x] 2.22 Make schematic from breadboard
- [x] 2.23 Acceptance test: schematic and breadboard results match

**2E. Microcontroller**
- [x] 2.24 AVR core: every ATmega328P instruction, tested with avr-gcc programs
- [x] 2.25 GPIO, pull-ups, interrupts, timers, PWM
- [x] 2.26 ADC, UART, I2C, SPI, EEPROM
- [x] 2.27 Intel HEX import with checksum validation
- [x] 2.28 Lockstep with the analog engine; output resistance, input thresholds
- [x] 2.29 Uno and Nano boards on the workbench
- [x] 2.30 Code editor with highlighting
- [x] 2.31 Serial monitor and plotter
- [x] 2.32 Breakpoints and register view
- [x] 2.33 ~~Laptop compile script~~ replaced by a compiler on the tablet (DECISIONS.md 58)
- [x] 2.34 Programmable parallel EEPROM
- [x] 2.35 Blink and PWM example, with PWM frequency and duty checked on the simulated scope

**2F. Close Run 2**
- [ ] 2.36 100-part breadboard benchmark `[T]` *(built into Settings > Check this device; waiting for the figures from the Xiaomi Pad 7)*
- [x] 2.37 APK, user guide part 2, hand-test list

### RUN 3: Manufacture and finish

**3A. PCB editor**
- [x] 3.01 Layers: copper, mask, silkscreen, paste, courtyard, edge cuts (data model allows 4 copper layers)
- [x] 3.02 Footprints: through-hole, SMD, headers, connectors, mounting holes
- [x] 3.03 Footprint editor
- [x] 3.04 Start from netlist, placement, unrouted guide lines
- [x] 3.05 Outline: rectangle, rounded, custom, DXF import
- [x] 3.06 45-degree routing, vias, width presets, length readout
- [x] 3.07 Copper pours, thermal reliefs, ground stitching
- [x] 3.08 Live DRC: clearance, width, annular ring, drill, edge distance, unrouted, silkscreen over pads
- [x] 3.09 Editable rule presets; manufacturer page and date cited (the pages themselves could not be opened here, see DECISIONS 87)
- [x] 3.10 Selection and Differences screen extended to PCB
- [x] 3.11 Calculators: track width, via current, impedance, voltage clearance; formula, assumptions and limits shown
- [x] 3.12 3D board view with components `[T]`

**3B. Export**
- [x] 3.13 Gerber and Excellon drill
- [x] 3.14 Built-in Gerber viewer and automatic comparison with the design
- [x] 3.15 gerbv acceptance test
- [x] 3.16 Bill of materials, pick-and-place
- [x] 3.17 PDF and SVG at true 1:1, with a printed ruler for checking
- [x] 3.18 Review checklist; export blocked until errors are fixed or explained
- [x] 3.19 Mains-voltage detection: simulation-only label and warning

**3C. Import**
- [x] 3.20 LTspice .asc, with list of unconverted items
- [x] 3.21 KiCad schematic and board import
- [x] 3.22 KiCad export

**3D. Learning**
- [x] 3.23 "Explain this": intuition, then equation, with your circuit's values
- [x] 3.24 Hand calculation versus simulation, with percentage error
- [x] 3.25 Tools: colour code, divider, RC/RL/RLC, filter, op-amp gain, LED resistor, 555, units
- [x] 3.26 All 10 example projects complete, with breadboard layouts and one full PCB

**3E. Finish**
- [ ] 3.27 Everything still open in PROGRESS.md
- [x] 3.28 Accessibility pass: screen reader, contrast, text scaling, colour-blind check
- [ ] 3.29 Performance pass on both benchmarks `[T]`
- [x] 3.30 Malformed-file tests on every importer
- [ ] 3.31 Kill-during-edit test `[T]`
- [x] 3.32 All section 14 acceptance tests, summarised in one report
- [x] 3.33 End-to-end: one project from schematic to breadboard to Gerbers
- [x] 3.34 Permission review, final THIRD_PARTY.md, complete user guide
- [ ] 3.35 Release APK, signing script, key-backup instructions

**Stretch, only if time remains**
- [x] S.1 Push-and-shove routing
- [x] S.2 4-layer boards
- [x] S.3 Differential pairs
- [x] S.4 Autorouter, presented as an assistant
- [x] S.5 STEP export
- [x] S.6 Eye diagram
- [x] S.7 ATtiny85

---

## 11. Sources

- ngspice 47 source archive: `COPYING`, `NEWS`, `sharedspice.h`, `outitf.c`, `dev.c` ([SourceForge](https://sourceforge.net/projects/ngspice/files/ng-spice-rework/))
- Licence files from the Filament, avr8js, simavr, sora-editor, arduino-cli, gerbv, Inter, JetBrains Mono and KiCad footprint repositories
- Android version metadata from Google Maven and Maven Central
- [Android 10 behaviour changes](https://developer.android.com/about/versions/10/behavior-changes-10): no running programs from app storage
- [Android developer verification](https://developer.android.com/developer-verification) and [Google's June 2026 update](https://android-developers.googleblog.com/2026/06/android-developer-verification.html)
- [Xiaomi Pad 7 specifications](https://www.mi.com/ph/product/xiaomi-pad-7/specs): 3200 × 2136, up to 144 Hz, Snapdragon 7+ Gen 3
- PCB limits: published figures for [JLCPCB](https://jlcpcb.com/capabilities/Capabilities) disagreed between search results, so no numbers are fixed here. They will be read from the live page, and dated, in item 3.09
