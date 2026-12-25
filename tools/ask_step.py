#!/usr/bin/env python3
"""Opens the STEP files of StepTest with OpenCASCADE and checks that every body is valid and has the right volume.
Usage: tools/ask_step.py [folder]. Needs: pip install cadquery-ocp (testing only, not part of the app)."""
import sys, glob
from OCP.STEPControl import STEPControl_Reader
from OCP.BRepCheck import BRepCheck_Analyzer
from OCP.GProp import GProp_GProps
from OCP.BRepGProp import BRepGProp
from OCP.TopExp import TopExp_Explorer
from OCP.TopAbs import TopAbs_SOLID
from OCP.Bnd import Bnd_Box
from OCP.BRepBndLib import BRepBndLib
bad = 0
for f in sorted(glob.glob((sys.argv[1] if len(sys.argv) > 1 else "pcb/build/step") + "/*.step")):
    r = STEPControl_Reader(); r.ReadFile(f); r.TransferRoots(); s = r.OneShape(); e = TopExp_Explorer(s, TopAbs_SOLID); vol = []; ok = True
    while e.More():
        b = e.Current(); ok = ok and BRepCheck_Analyzer(b).IsValid(); g = GProp_GProps(); BRepGProp.VolumeProperties_s(b, g); vol.append(g.Mass()); e.Next()
    want, parts = open(f[:-5] + ".txt").read().split(); box = Bnd_Box(); BRepBndLib.Add_s(s, box); near = bool(vol) and abs(vol[0] - float(want)) < 0.002 * float(want) and all(v > 0 for v in vol)
    print(f, "valid" if ok else "NOT VALID", len(vol), "bodies for", parts, "parts; board", round(vol[0], 1) if vol else None, "mm3, wanted", want, "" if near else "WRONG"); bad += not (ok and near)
sys.exit(bad)
