# The `.bench` project file, format 1

A zip file of UTF-8 JSON documents. Written and read by `core-model/.../ProjectFile.kt`; the field names are those of the classes in `Model.kt`.

| File | Contents |
|---|---|
| `manifest.json` | `app` ("bench"), `format` (1), project `id` and `name` |
| `circuit.json` | parts, nets, sheets, reusable values, `groups` of parts and `marks` (highlight colours). This is what every view shares |
| `schematic.json` | symbols, wires, labels, SPICE text, buses. Whole grid units, y downwards |
| `breadboard.json` | boards, placed parts, jumpers. Positions are hole addresses. `locked` holds a part or board in place. `notes` are texts, at a place in holes or so far from a part |
| `pcb.json` | outline, footprints, tracks, vias, areas. Whole nanometres |
| `analyses.json` | SPICE commands, in order, each on or off |
| `models.json` | imported model files, in full |
| `firmware.json` | programs for microcontrollers, as Intel HEX |
| `thumbnail.png` | optional |

Fields that hold their default value are left out.

**Reading.** All JSON documents must be present. Limits: 512 entries, 32 MB each and 96 MB in total after unpacking (counted, not taken from the zip header), no paths with `..` or a leading `/`. A reference to a part, sheet or board that does not exist means the file is refused. A higher `format` is refused with a request to update the app.

**Changing the format.** Raise `FORMAT` and add a step to `migrations` that turns the previous version's text into the new one.
