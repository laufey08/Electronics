# Part files

The library is `library/src/main/resources/library/*.json`. A part is data, never code. Unknown fields are an error, so a typing mistake cannot pass unnoticed.

```json
{"id": "2N3904", "base": "_npn", "description": "NPN transistor, 40 V 0.2 A",
 "data": {"hfe": 230, "ic": 0.01, "ft": 3e8},
 "ratings": {"VCEO": 40, "IC": 0.2, "PTOT": 0.625},
 "packages": {"TO-92": "E B C", "SOT-23": "B E C"}}
```

| Field | Meaning |
|---|---|
| `id`, `name`, `category`, `prefix`, `description`, `keywords` | what you see and search; `prefix` starts the name, as in R1 |
| `group` | the heading the part stands under inside its category |
| `base` | take everything that is not given here from another part. A part with `"abstract": true` is only a base |
| `fields` | what the user can change: `key`, `label`, `default`, `unit`, optional `choices`. Unit `text` is a waveform or formula, `hex` a table, `part` another part's name |
| `units` | the drawings. Either `symbol` with `pins` to rename its pins, or a box from `left`, `right` and `title`; `-` leaves a gap |
| `spice` | the netlist lines, see below |
| `logic`, `family` | for logic chips, equations that are compiled to SPICE, with the voltage levels of a logic family |
| `maker`, `data` | build the model from datasheet figures (`ModelMaker.kt`) |
| `quality` | `MANUFACTURER`, `FITTED`, `GENERIC` or `FUNCTIONAL`. Only claim what is true |
| `packages` | package name(s) to the terminal on each pin, in order; `NC` for none |
| `shows` | what can be seen or heard while it runs, see below |
| `ratings` | absolute maximums |
| `pinout` | `document` and `checked`: where the pin numbers come from |

In `spice` lines, `@` is the part's own name, `<PIN>` the net on a pin, `{key}` a field or a formula of fields. `{bits key n size}` writes bit n of every digit of a hex field; `{power key}` is the power lost in the part named by that field.

**Controls.** A numeric field with the key `wiper` (0 to 1), `load`, `lux` or `t` gets a knob on the schematic. A field `state` with choices makes the part a switch that flips when tapped; the first choice is position 0. In `art`, a line that starts with a digit, as in `1L 0 1 0 -1`, is drawn only in that position.

**What a running part shows.** `shows` gives each thing a name and says `kind plus minus scale`. `plus` and `minus` are points in the model: `0`, `@_x` for a node of its own, `<PIN>` for the inside of a pin, `I<PIN>` for the current into it. `scale` is a formula of the fields and may be left out.

| Kind | Meaning |
|---|---|
| `light` | light of an LED: the value is its current in ampere, measured over 1 Ω |
| `level` | 0 to 1, for instance the position of a relay (name it `state`) |
| `hot` | glowing wire: 1 is its normal temperature |
| `turn` | turns a second |
| `sound` | loudness from 0 to 1; only what changes counts |

In `art`, `@name ` before a line means that it is always drawn and lights up, `~name ` that it is only there while running, `%name ` that it turns. In 3D the bodies in `Shapes.kt` read the same names.

A part without `spice` or `logic` can be drawn and wired, and shows no Simulate badge. After a change run `./gradlew :library:test :sim-engine:test`.
