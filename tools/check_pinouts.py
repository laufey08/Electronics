#!/usr/bin/env python3
"""Compares BENCH pin numbers with KiCad's symbol library, as an independent second source.

usage: python3 -I tools/check_pinouts.py <kicad-symbols folder> [part ...]
       --write  record the parts that agree in library/.../pinouts-checked.txt
Only compares. Nothing from KiCad is copied into BENCH.
Prints one line per part: same / DIFF with the pins that differ / no match in KiCad.
Names differ by habit (1Q or Q0); pairs that a person judged to mean the same pin are listed in pinout_names.json.
"""
import json, os, re, sys
ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..')
TOK = re.compile(r'"((?:[^"\\]|\\.)*)"|([()])|([^\s()"]+)')

def sexp(t):
    st = [[]]
    for m in TOK.finditer(t):
        if m.group(2) == '(': st.append([])
        elif m.group(2) == ')': x = st.pop(); st[-1].append(x)
        else: st[-1].append(m.group(1) if m.group(1) is not None else m.group(3))
    return st[0][0]

def kicad(folder):
    raw = {}
    for d, _, fs in os.walk(folder):
        if '.git' in d or '_IEEE' in d: continue
        for f in fs:
            if f.endswith('.kicad_sym'):
                raw.setdefault(f[:-10].upper(), []).append(os.path.join(d, f))
    return raw

def pins(path, raw, depth=0):
    """pin number -> (name, electrical type, unit)"""
    for s in sexp(open(path, encoding='utf8').read()):
        if isinstance(s, list) and s[0] == 'symbol':
            for x in s:
                if isinstance(x, list) and x[0] == 'extends' and depth < 3:
                    near = [p for p in raw.get(x[1].upper(), []) if os.path.dirname(p) == os.path.dirname(path)]
                    return pins(near[0], raw, depth + 1) if near else {}
            out = {}
            for u in s:
                if isinstance(u, list) and u[0] == 'symbol':
                    unit, style = u[1].rsplit('_', 2)[-2:]
                    if style not in ('0', '1'): continue
                    for p in u:
                        if isinstance(p, list) and p[0] == 'pin':
                            g = {y[0]: y[1] for y in p if isinstance(y, list) and len(y) > 1}
                            out[g['number']] = (g['name'], p[1], unit)
            return out
    return {}

def units(k): return {u for _, _, u in k.values()}

def tidy(n):
    n = n.split('/')[0] if n.startswith('PB5/') or n.startswith('PC6/') else n
    n = re.sub(r'~\{([^}]*)\}', r'N\1', n).upper()
    n = re.sub(r'[^A-Z0-9+\-~]', '', n)
    return n

def load():
    parts = {}
    for f in ('basic', 'discrete', 'analog', 'mixed', 'logic'):
        for p in json.load(open(f'{ROOT}/library/src/main/resources/library/{f}.json'))['parts']: parts[p['id']] = p
    def up(p, k):
        while p:
            if k in p: return p[k]
            p = parts.get(p.get('base'))
    return {i: {'packages': up(p, 'packages') or {}, 'units': up(p, 'units') or []} for i, p in parts.items() if not p.get('abstract')}

if __name__ == '__main__':
    raw = kicad(sys.argv[1]); want = [a for a in sys.argv[2:] if a[0] != '-']; good = []
    alias = json.load(open(f'{ROOT}/tools/pinout_names.json'))
    for i, p in load().items():
        if want and i not in want: continue
        cand = alias['symbol'].get(i) or [i, i.replace('HCT', 'LS').replace('HC', 'LS'), i.replace('HCT', 'HC').replace('LS', 'HC'), i.replace('74HCT', '74').replace('74HC', '74').replace('74LS', '74'), i.replace('CD4', '4'), i + 'E', i + 'N', i + 'P', i + 'D']
        path = next((q for c in cand for q in raw.get(c.upper(), [])), None)
        if not path or not p['packages']: print(f'{i}: no match'); continue
        k = pins(path, raw); names = alias['name']
        best = None
        for pk, order in p['packages'].items():
            order = order.split()
            if len(order) < max((int(x) for x, v in k.items() if x.isdigit() and v[0] != 'EPAD'), default=0): continue
            diff = []; group = {}
            for n, mine in enumerate(order, 1):
                his, typ, unit = k.get(str(n), ('(none)', 'no_connect', '0'))
                a, b = tidy(mine), tidy(his)
                fine = a == b or names.get(b) == a or names.get(a) == b or f'{a}={b}' in alias['same'].get(i, []) or f'{a}={b}' in alias['same'].get('*', []) or (a.startswith('NC') and typ in ('no_connect', 'free'))
                # Unnamed gate pins: the direction must agree, and one gate here must be one gate there.
                g = re.match(r'(\d)|.*?([A-D])[+\-]?$', mine) if his in ('~', '') and len(units(k)) > 2 else None
                if his in ('~', ''):
                    out = bool(re.search(r'Y|OUT|Q', mine)); g = g and (g.group(1) or g.group(2))
                    fine = out == (typ in ('output', 'tri_state', 'open_collector')) and (g is None or group.setdefault(g, unit) == unit and list(group.values()).count(unit) == 1)
                if not fine: diff.append(f'{n}:{mine}={his}' + (f'[{typ[:3]} u{unit}]' if his in ('~', '') else ''))
            best = diff if best is None or len(diff) < len(best) else best
        name = os.path.basename(path)[:-10]
        if best == [] and len(units(k) | set(k)) > 0: good.append(i)
        print(f'{i}: ' + ('no package of that size' if best is None else f'same as {name}' if not best else f'DIFF {name} ' + ' '.join(best)))
    if '--write' in sys.argv: open(f'{ROOT}/library/src/main/resources/library/pinouts-checked.txt', 'w').write('\n'.join(good) + '\n')
