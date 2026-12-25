#!/usr/bin/env python3
"""Asks KiCad itself (kicad-cli 7 or later) which pins are joined in the schematics that BENCH wrote, and compares.
Run :schematic:test first, then: python3 tools/ask_kicad.py [folder]"""
import concurrent.futures as cf, pathlib, re, subprocess, sys
top = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "schematic/build/kicadout")

def ask(d):
    want = {}
    for l in (d / "nets.txt").read_text().splitlines():
        name, pins = l.split("\t"); want[frozenset(pins.split())] = name
    main = min(d.glob("*.kicad_sch"), key=lambda f: len(f.name)); net = d / "k.net"
    # KiCad leaves parts that never go on a board, such as a signal source, out of a net list. Here they have to be in.
    for f in d.glob("*.kicad_sch"): f.write_text(f.read_text().replace("(on_board no) (dnp no)", "(on_board yes) (dnp no)"))
    r = subprocess.run(["kicad-cli", "sch", "export", "netlist", "-o", net, main], capture_output=True, text=True)
    if not net.exists(): return d.name, ["KiCad did not open it: " + (r.stderr + r.stdout)[-300:]]
    got = {}
    for m in re.finditer(r'\(net \(code "\d+"\) \(name "((?:[^"\\]|\\.)*)"\)((?:\s*\(node .*\)+)*)', net.read_text()):
        got[frozenset(".".join(x) for x in re.findall(r'\(ref "([^"]*)"\) \(pin "([^"]*)"\)', m[2]))] = m[1]
    alone = lambda s: {k for k in s if len(k) > 1}
    a, b = alone(want), alone(got); bad = [f"BENCH {want[k]} {sorted(k)}" for k in a - b] + [f"KiCad {got[k]} {sorted(k)}" for k in b - a]
    names = [f"{want[k]} is {got[k]} in KiCad" for k in a & b if want[k] != got[k] and not want[k].startswith("Net-")]
    return d.name, bad + names

if __name__ == "__main__":
    with cf.ThreadPoolExecutor(4) as x: out = list(x.map(ask, sorted(p for p in top.iterdir() if (p / "nets.txt").exists())))
    for n, bad in out:
        for b in bad[:4]: print(n, b[:300])
    print(f"{sum(not b for _, b in out)} of {len(out)} schematics are the same in KiCad"); sys.exit(any(b for _, b in out))
