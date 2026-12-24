# Progress

To resume: read this file, then `PLAN.md` section 10 (ticked items are done), `docs/SPEC-10-LIBRARY.md` (the library list; it overrides PLAN.md) and `DECISIONS.md`.

**Now:** Run 1, final checks. Target device: Xiaomi Pad 7.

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
