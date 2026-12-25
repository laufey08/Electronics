#!/usr/bin/env python3
"""Checks an APK before it is installed: every native library must find everything it needs, and load on 16 KB-page devices.
usage: scripts/check-apk.py app.apk"""
import pathlib, struct, sys, zipfile
SYSTEM = {'libc.so', 'libm.so', 'libdl.so', 'liblog.so', 'libandroid.so', 'libEGL.so', 'libGLESv2.so', 'libGLESv3.so', 'libjnigraphics.so', 'libz.so'}
def elf(b):
    ph, n = struct.unpack_from('<Q', b, 32)[0], struct.unpack_from('<H', b, 56)[0]
    seg = [struct.unpack_from('<IIQQQQQQ', b, ph + 56 * i) for i in range(n)]
    off = lambda va: next(va - s[3] + s[2] for s in seg if s[0] == 1 and s[3] <= va < s[3] + s[5])
    dyn = next(s for s in seg if s[0] == 2); d = [struct.unpack_from('<qQ', b, dyn[2] + 16 * i) for i in range(dyn[5] // 16)]
    strings = off(next(v for t, v in d if t == 5)); name = lambda o: b[strings + o:b.index(b'\0', strings + o)].decode()
    return [name(v) for t, v in d if t == 1], min(s[7] for s in seg if s[0] == 1)
bad = []; z = zipfile.ZipFile(sys.argv[1]); libs = [n for n in z.namelist() if n.startswith('lib/') and n.endswith('.so')]
abis = {n.split('/')[1] for n in libs}
for n in libs:
    needs, align = elf(z.read(n)); have = {x.split('/')[-1] for x in libs if x.split('/')[1] == n.split('/')[1]}
    bad += [f'{n} needs {x}, which is not in the APK' for x in needs if x not in have | SYSTEM]
    if align < 16384: bad.append(f'{n} is aligned to {align} bytes, not 16384')
for a in abis:
    for want in ('libngspice.so', 'libbenchsim.so', 'libcm_analog.so', 'libcm_digital.so', 'libcm_xtradev.so'):
        if f'lib/{a}/{want}' not in libs: bad.append(f'{a}: {want} is missing')
# The packager drops some files without a word, such as names that start with an underscore.
root = pathlib.Path(__file__).resolve().parent.parent; have = set(z.namelist())
for d in root.glob('*/src/main/resources'): bad += [f'{f.relative_to(root)} is not in the APK' for f in d.rglob('*') if f.is_file() and f.relative_to(d).as_posix() not in have]
for f in (root / 'app/src/main/assets').rglob('*'):
    if f.is_file() and 'assets/' + f.relative_to(root / 'app/src/main/assets').as_posix() not in have: bad.append(f'{f.relative_to(root)} is not in the APK')
if 'arm64-v8a' not in abis: bad.append('no arm64 libraries')
print('\n'.join(bad) or f'{len(libs)} native libraries for {", ".join(sorted(abis))}: all complete'); sys.exit(bool(bad))
