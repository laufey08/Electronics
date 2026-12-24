#!/usr/bin/env python3
"""Writes a random program for the comparison of BENCH's compiler with avr-gcc. random_programs.py seed > program.cpp
Everything it does is defined with -fwrapv: shifts stay in range, divisors are odd, loops end."""
import random, sys
R = random.Random(int(sys.argv[1])); T = ["int8_t", "uint8_t", "int16_t", "uint16_t", "int32_t", "uint32_t", "int8_t", "uint8_t", "int16_t", "uint16_t", "int32_t", "uint32_t", "int64_t", "uint64_t", "bool", "float"]
SIZE = {"int8_t": 8, "uint8_t": 8, "int16_t": 16, "uint16_t": 16, "int32_t": 32, "uint32_t": 32, "int64_t": 64, "uint64_t": 64}
def num(t):
    if t == "bool": return R.choice(["true", "false"])
    if t == "float": return R.choice(["0.5f", "3.0f", "-7.25f", "100.0f", "0.1f", "1e3f"])
    b = SIZE[t]; u = t[0] == "u"; v = R.choice([0, 1, 2, 3, 7, 10, 100, 127, 128, 200, 255, 256, 1000, 32767, 40000, 65535, 65536, 100000, R.getrandbits(b)]) & ((1 << b) - 1)
    if not u and v >> (b - 1): v = v - (1 << b)
    s = f"{v}{'U' if u else ''}{'LL' if b == 64 else 'L' if b == 32 else ''}"
    if v == -(1 << (b - 1)): s = f"({v + 1}{'LL' if b == 64 else 'L' if b == 32 else ''} - 1)"
    return f"({t}){s}" if b <= 16 or v < 0 else s
class P:
    def __init__(self): self.vars = []; self.fns = []; self.procs = []; self.n = 0; self.loop = 0; self.depth = 0; self.infn = False
    def name(self, p): self.n += 1; return f"{p}{self.n}"
    def leaf(self, t):
        c = [v for v in self.vars if v[1] == t] or [v for v in self.vars if t == 'float' or v[1] != 'float']
        if c and R.random() < .75:
            n, u, k = R.choice(c)
            if k == "arr": return f"{n}[{self.ix()}]"
            if k == "ptr": return f"*{n}" if R.random() < .5 else f"{n}[{R.randrange(2)}]"
            if k == "rec": return f"{n}.{R.choice(['a', 'b', 'c', 'd', 'e'])}"
            if k == "recp": return f"{n}->{R.choice(['a', 'b', 'c', 'd', 'e'])}"
            return n
        return num(t)
    def ix(self):
        i = [v[0] for v in self.vars if v[2] in ("var", "loop") and v[1] in SIZE]
        return f"({R.choice(i)} & 7)" if i and R.random() < .6 else str(R.randrange(8))
    def ex(self, t, d):
        if d <= 0 or R.random() < .15: return self.leaf(t)
        r = R.random(); a = lambda u=t: self.ex(u, d - 1); it = t if t in SIZE else R.choice(["int16_t", "uint8_t", "int32_t"])
        if t == "float" and r < .5: return f"({a()} {R.choice('+-*')} {a()})"
        if r < .35: return f"({a()} {R.choice(['+', '-', '*', '&', '|', '^'] if t != 'float' else ['+', '-'])} {a()})" if t != "bool" else f"({a(it)} {R.choice(['<', '>', '<=', '>=', '==', '!='])} {a(R.choice([it, it, R.choice(T)]))})"
        if r < .43 and t in SIZE: return f"(({t}){a()} {R.choice(['<<', '>>'])} ({a('uint8_t')} & {min(SIZE[t], 64) - 1 if SIZE[t] > 8 else 7}))"
        if r < .48 and t in SIZE: return f"(({t}){a()} {R.choice(['<<', '>>'])} {R.randrange(SIZE[t])})"
        if r < .55 and t in SIZE: return f"(({t}){a()} {R.choice(['/', '%'])} ({t})(({t}){a()} | 1))"
        if r < .60 and t in SIZE: return f"({a()} {R.choice(['/', '%'])} {R.choice([1, 2, 3, 5, 7, 8, 10, 16, 60, 100, 127])})"
        if r < .66: return f"({a('bool')} ? {a()} : {a()})"
        if r < .72: return f"({a(it)} {R.choice(['<', '>', '==', '!=', '<=', '>='])} {a(it)})" if R.random() < .5 else f"({a('bool')} {R.choice(['&&', '||'])} {a('bool')})"
        if r < .78: return f"!{a('bool')}" if t in ("bool", "float") else f"{R.choice(['~', '-', '!'])}({a()})"
        if r < .90:
            f = [g for g in self.fns if not self.infn or R.random() < .2]
            if f: g = R.choice(f); return f"{g[0]}({', '.join(self.ex(p, d - 2) for p in g[2])})"
        u = R.choice(T); return self.cast(t, u, self.ex(u, d - 1))
    def cast(self, t, u, e):
        # A float that does not fit a whole number has no defined value there.
        return f"({t})safe({e})" if u == "float" and t in SIZE else f"({t}){e}"
    def show(self, t, e): return f"sh({e});" if t != "float" else f"hf({e});"
    def place(self):
        c = [v for v in self.vars if v[2] not in ("loop", "const") and not (self.infn and v[0][0] == "g")]   # the order of calls inside a sum is open in C++, so functions with a result change nothing outside
        if not c: return None
        n, t, k = R.choice(c)
        if k == "rec" or k == "recp": f, t = R.choice([("a", "uint8_t"), ("b", "int32_t"), ("c", "int16_t"), ("d", "uint8_t"), ("e", "int16_t")]); return n + ("." if k == "rec" else "->") + f, t
        return (f"{n}[{self.ix()}]" if k == "arr" else f"(*{n})" if k == "ptr" else n), t
    def st(self, d, ind):
        I = "    " * ind; r = R.random()
        if r < .42 or d <= 0:
            p = self.place()
            if not p: return I + ";\n"
            l, t = p
            if t == "float": return f"{I}{l} {R.choice(['=', '+=', '-='])} {self.ex('float', 2)};\n"
            if t == "bool": return f"{I}{l} = {self.ex('bool', 3)};\n"
            q = R.random()
            if q < .15: return f"{I}{R.choice([l + '++', l + '--', '++' + l, '--' + l])};\n"
            if q < .55: u = R.choice([t, t, R.choice(T[:12])]); return f"{I}{l} {R.choice(['+=', '-=', '*=', '&=', '|=', '^='])} {self.ex(u, 2)};\n"
            if q < .62: return f"{I}{l} {R.choice(['<<=', '>>='])} {R.randrange(SIZE[t])};\n"
            if q < .68: return f"{I}{l} {R.choice(['/=', '%='])} ({t})({self.ex(t, 1)} | 1);\n"
            u = R.choice(T); return f"{I}{l} = {self.cast(t, u, self.ex(u, 3)) if R.random() < .5 else self.ex(t, 3)};\n"
        if r < .55: return f"{I}if ({self.ex('bool', 3)}) {{\n{self.body(d - 1, ind + 1)}{I}}}" + (f" else {{\n{self.body(d - 1, ind + 1)}{I}}}\n" if R.random() < .5 else "\n")
        if r < .68 and self.loop < 2:
            i = self.name("i"); t = R.choice(["uint8_t", "int8_t", "int", "uint16_t", "long"]); n = R.randrange(1, 9); self.loop += 1; self.vars.append((i, {"int": "int16_t", "long": "int32_t"}.get(t, t), "loop")); b = self.body(d - 1, ind + 1); x = R.random(); stop = f"{I}    if ({self.ex('bool', 2)}) {R.choice(['break', 'continue'])};\n" if x < .3 else ""; self.vars.pop(); self.loop -= 1
            h = f"for ({t} {i} = 0; {i} < {n}; {i}++)" if R.random() < .7 else f"for ({t} {i} = {n}; {i} > 0; {i}--)"; return f"{I}{h} {{\n{stop}{b}{I}}}\n"
        if r < .76:
            t = R.choice(["uint8_t", "int16_t", "int32_t"]); cs = R.sample(range(-3 if t != "uint8_t" else 0, 9), R.randrange(1, 6)); s = f"{I}switch ({self.ex(t, 2)} & 7) {{\n" if R.random() < .7 else f"{I}switch (({t})({self.ex(t, 2)})) {{\n"
            for c in cs: s += f"{I}case {c}: {{\n{self.body(d - 2, ind + 1)}{I}}}{' break;' if R.random() < .7 else ''}\n"
            return s + (f"{I}default: {{\n{self.body(d - 2, ind + 1)}{I}}}\n" if R.random() < .6 else "") + I + "}\n"
        if r < .88: return self.decl(ind)
        if self.infn: return self.decl(ind)
        if self.procs and R.random() < .3: q = R.choice(self.procs); return f"{I}{q[0]}({', '.join(self.ex(p, 2) for p in q[1])});\n"
        t = R.choice(T); return I + self.show(t, self.ex(t, 3)) + "\n"
    def decl(self, ind):
        I = "    " * ind; t = R.choice(T); r = R.random(); n = self.name("v")
        if r < .12: s = f"{I}{t} {n}[8] = {{{', '.join(self.ex(t, 1) if t != 'bool' else num(t) for _ in range(R.randrange(1, 9)))}}};\n".replace("= {", "= {", 1); s = f"{I}{t} {n}[8]; for (uint8_t k = 0; k < 8; k++) {n}[k] = ({t})(k * 3);\n"; self.vars.append((n, t, "arr")); return s
        if r < .2: self.vars.append((n, "", "rec")); return f"{I}Rec {n} = {{{num('uint8_t')}, {num('int32_t')}, {num('int16_t')}, {R.randrange(8)}, {R.randrange(-15, 15)}}};\n"
        if r < .28:
            a = [v for v in self.vars if v[2] == "arr" and not (self.infn and v[0][0] == "g")]
            if a: v = R.choice(a); self.vars.append((n, v[1], "ptr")); return f"{I}{v[1]}* {n} = &{v[0]}[{R.randrange(7)}];\n"
        s = f"{I}{t} {n} = {self.cast(t, t, self.ex(t, 2))};\n"; self.vars.append((n, t, "var")); return s
    def body(self, d, ind):
        k = len(self.vars); s = "".join(self.st(d, ind) for _ in range(R.randrange(1, 5))); del self.vars[k:]; return s
    def fn(self):
        n = self.name("f"); t = R.choice(T); ps = [R.choice(T) for _ in range(R.randrange(0, 6))]; g = [v for v in self.vars]; ns = [self.name("p") for _ in ps]; self.vars += [(a, b, "var") for a, b in zip(ns, ps)]; self.infn = True
        s = f"{R.choice(['', 'static ', '__attribute__((noinline)) '])}{t} {n}({', '.join(b + ' ' + a for a, b in zip(ns, ps))}) {{\n" + "".join(self.st(2, 1) for _ in range(R.randrange(1, 5))) + f"    return {self.ex(t, 3)};\n}}\n"; self.infn = False; self.vars = g; self.fns.append((n, t, ps)); return s
    def proc(self):
        n = self.name("f"); ps = [R.choice(T) for _ in range(R.randrange(0, 5))]; g = [v for v in self.vars]; ns = [self.name("p") for _ in ps]; self.vars += [(a, b, "var") for a, b in zip(ns, ps)]
        s = f"static void {n}({', '.join(b + ' ' + a for a, b in zip(ns, ps))}) {{\n" + "".join(self.st(2, 1) for _ in range(R.randrange(1, 5))) + "}\n"; self.vars = g; self.procs.append((n, ps)); return s
p = P(); out = '#include "speak.h"\nstruct Rec { uint8_t a; int32_t b; int16_t c; uint8_t d : 3; int16_t e : 5; };\nstatic float safe(float f) { return f > 100 ? 100 : f < 0 ? 0 : f == f ? f : 1; }\n'
out += "static void sh(int64_t x) { h8(x); if (!(++seed & 7)) nl(); }\n"
for i in range(R.randrange(3, 9)):
    t = R.choice(T); n = p.name("g"); r = R.random(); q = R.choice(["", "", "volatile ", "static "])
    if r < .25: out += f"{q}{t} {n}[8] = {{{', '.join(num(t) for _ in range(8))}}};\n"; p.vars.append((n, t, "arr")) if "vol" not in q else p.vars.append((n, t, "varr"))
    elif r < .4: out += f"Rec {n};\n"; p.vars.append((n, "", "rec"))
    else: out += f"{q}{t} {n} = {num(t)};\n"; p.vars.append((n, t, "var"))
p.vars = [(a, b, "arr" if c == "varr" else c) for a, b, c in p.vars]; vol = [l.split()[2].split("[")[0] for l in out.split("\n") if l.startswith("volatile") and "[" in l]
p.vars = [v for v in p.vars if v[0] not in vol]
for i in range(R.randrange(1, 5)): out += p.fn()
for i in range(R.randrange(0, 3)): out += p.proc()
out += "int main() {\n    begin();\n" + "".join(p.st(3, 1) for _ in range(R.randrange(6, 16)))
for n, t, k in [v for v in p.vars]:
    out += f"    for (uint8_t k = 0; k < 8; k++) {p.show(t, n + '[k]')}\n" if k == "arr" else f"    sh({n}.a); sh({n}.b); sh({n}.c); sh({n}.d); sh({n}.e);\n" if k == "rec" else f"    {p.show(t, n)}\n" if k == "var" else ""
print(out + '    text("\\nend\\n"); for (;;);\n}')
