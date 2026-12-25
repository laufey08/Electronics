#!/usr/bin/env python3
"""KiCad 7 opens the boards that BENCH wrote, fills their copper areas and runs its own check on them.
Run :pcb:test first, then: python3 tools/ask_kicad_board.py [folder]   (needs KiCad's Python module, pcbnew)"""
import collections, pathlib, re, sys
import pcbnew
bad = 0
for d in sorted(p for p in pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "pcb/build/kicadout").iterdir() if p.is_dir()):
    f = next(d.glob("*.kicad_pcb")); b = pcbnew.LoadBoard(str(f)); pcbnew.ZONE_FILLER(b).Fill(b.Zones()); r = d / "drc.txt"
    pcbnew.WriteDRCReport(b, str(r), pcbnew.EDA_UNITS_MILLIMETRES, True); b.Save(str(d / "filled.kicad_pcb"))
    kinds = collections.Counter(re.findall(r"^\[(\w+)\]", r.read_text(), re.M)); guides, faults = map(int, (d / "bench.txt").read_text().split())
    # Differences in taste only: KiCad would like a library on the computer and paint that keeps clear of everything.
    real = {k: n for k, n in kinds.items() if k not in ("lib_footprint_issues", "silk_over_copper", "silk_overlap", "silk_edge_clearance", "text_height", "text_thickness")}
    if real.pop("unconnected_items", 0) != guides or real: bad += 1
    print(f"{d.name}: {len(b.GetFootprints())} parts, {len(b.GetTracks())} tracks; BENCH says {guides} missing and {faults} faults, KiCad {dict(kinds)}")
sys.exit(bad > 0)
