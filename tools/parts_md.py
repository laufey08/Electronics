#!/usr/bin/env python3
"""Writes PARTS.md from docs/parts-checklist.txt, the library files and the list of parts that passed a measured test.
usage: python3 tools/parts_md.py          (run the sim-engine and pcb tests first; they write sim-engine/build/tested.txt and pcb/build/part-footprints.txt)"""
import json, os, re, sys
os.chdir(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..')); L = 'library/src/main/resources/library/'
raw = {p['id']: p for f in ('basic', 'discrete', 'analog', 'mixed', 'logic', 'io', 'digital', 'devices') for p in json.load(open(L + f + '.json'))['parts']}
def up(i, k):
    p = raw[i]
    while p:
        if k in p: return p[k]
        p = raw.get(p.get('base'))
checked = set(open(L + 'pinouts-checked.txt').read().split('\n'))
T = 'docs/parts-tested.txt'
if os.path.exists('sim-engine/build/tested.txt'): open(T, 'w').write('\n'.join(sorted(set(open('sim-engine/build/tested.txt').read().split('\n')) - {''})) + '\n')
tested = {}
for l in open(T): i, t = l.rstrip('\n').split('\t'); tested.setdefault(i, []).append(t)

F = 'docs/parts-footprints.txt'; B = 'pcb/build/part-footprints.txt'
if os.path.exists(B): open(F, 'w').write(open(B).read())
SAY = {'STANDARD': '', 'PINS': ', pin rows', 'LEADS': ', header', 'CHECK': ', measure first'}
foot = {i: f + SAY[t] for i, f, t in (l.rstrip('\n').split('\t') for l in open(F))}

def names(s):
    m = re.search(r'\{([^}]*)\}', s)
    if not m: return [s]
    g = m[1]
    if ',' in g: r = g.split(',')
    else:
        a, b = g.split('-'); n = re.search(r'\d+$', a); k = re.search(r'\d+$', b); r = [a[:n.start()] + str(x) for x in range(int(n[0]), int(k[0]) + 1)]
    return [s[:m.start()] + x + s[m.end():] for x in r]

out = ['# Parts checklist', '', 'Made by `tools/parts_md.py`; do not edit by hand. The list of items is `docs/parts-checklist.txt`.', '',
    '- **Model**: the quality label shown in the app. "–" means the part can be placed and wired but not simulated.',
    '- **Pinout**: "2nd source" means the pin numbers agree with KiCad\'s symbol library. "unchecked" means they are written from memory. No pinout has been checked against the maker\'s datasheet yet, because this build machine cannot reach the makers\' sites.',
    '- **Test**: what was measured automatically. "runs" means only that the model simulates without an error.',
    '- **3D**: the part has a body for the breadboard. **Footprint**: the pads it gets on a circuit board, worked out from the measurements of its package. "pin rows" are the pins as on the breadboard, "header" means that the part stands off the board and is joined by a header or wires, "measure first" means that such parts differ from maker to maker. Several packages can be chosen for many parts; the first is shown.', '']
count = {}; section = ''
def rows(label, ids):
    for i in ids:
        q = up(i, 'quality'); sim = up(i, 'spice') or up(i, 'logic')
        pk = up(i, 'packages'); two = pk and all(len([x for x in o.split() if x != 'NC']) <= 2 for o in pk.values())
        pin = 'yes (2nd source)' if i in checked else ('–' if not pk else 'two pins' if two else 'unchecked')
        t = '; '.join(sorted(set(tested.get(i, [])))) or ('runs' if sim else 'places and wires only')
        for k, v in (('parts', 1), ('sim', bool(sim)), ('measured', i in tested), ('pin', i in checked or bool(two)), ('nopin', pin == 'unchecked')): count[k] = count.get(k, 0) + (v if i not in seen else 0)
        seen.add(i); yield f'| {label} | {i} | yes | {q.lower() if sim else "–"} | {"yes" if pk else "–"} | {foot.get(i, "–")} | {pin} | {t} |'; label = ''
seen = set(); bad = []
for l in open('docs/parts-checklist.txt'):
    l = l.strip()
    if not l or l[0] == '#': continue
    if l[0] == '[': out += ['', '## ' + l[1:-1], '', '| Item | Part | Symbol | Model | 3D | Footprint | Pinout | Test |', '|---|---|---|---|---|---|---|---|']; continue
    group, items = l.split(': ', 1); out.append(f'| **{group}** | | | | | | | |')
    for item in items.split('; '):
        if ' ! ' in item: n, r = item.split(' ! '); out.append(f'| {n} | none | | | | | | open: {r} |'); continue
        if ' = ' in item: n, r = item.split(' = '); out.append(f'| {n} | – | | | | | | {r} |'); continue
        if ' > ' in item: n, ids = item.split(' > '); out += rows(n, ids.split()); continue
        for x in re.split(r', (?![^{]*\})', item):
            for n in names(x):
                ids = [n] if n in raw else [i for f in ('74HC', '74HCT', '74LS') if n.startswith('74') and (i := f + n[2:]) in raw]
                if not ids: bad.append(n); continue
                out += rows(n, ids)
if bad: sys.exit('no part for: ' + ', '.join(bad))
more = [i for i, p in raw.items() if i not in seen and not p.get('abstract')]
out += ['', '## Parts beyond the list', '', '| Item | Part | Symbol | Model | 3D | Footprint | Pinout | Test |', '|---|---|---|---|---|---|---|---|', *rows('Extra', more)]
out[9:9] = [f'{count["parts"]} parts: {count["sim"]} simulate, {count["measured"]} of them have a measured test, {count["pin"]} have a pinout that is second-sourced or has only two pins, {count["nopin"]} pinouts are unchecked.', '',
    f'{sum("open: " in l for l in out)} listed items are still open; each says why.', '']
open('PARTS.md', 'w').write('\n'.join(out) + '\n'); print(out[9])
