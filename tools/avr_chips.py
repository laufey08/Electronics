#!/usr/bin/env python3
"""Writes firmware/src/main/resources/chips/*.txt: what the compiler and the simulated processor know about each AVR chip.
Addresses, bits and interrupt numbers come from the chip's header in avr-libc (needs avr-gcc and avr-libc). Which pin does what is written down here from the datasheets.
Usage: python3 tools/avr_chips.py"""
import re, subprocess, pathlib
OUT = pathlib.Path(__file__).resolve().parent.parent / 'firmware/src/main/resources/chips'
def seq(p, a, b): return [f'{p}{i}' for i in (range(a, b + 1) if a <= b else range(a, b - 1, -1))]
def fn(name, pins, first=0): return {f'{name}{first + i}': p for i, p in enumerate(pins)}
CHIPS = {
 'atmega328p': dict(title='ATmega328P', pins={**dict(OC0A='D6', OC0B='D5', OC1A='B1', OC1B='B2', OC2A='B3', OC2B='D3', ICP1='B0', T0='D4', T1='D5', INT0='D2', INT1='D3', RXD0='D0', TXD0='D1', XCK0='D4', SS='B2', MOSI='B3', MISO='B4', SCK='B5', SDA='C4', SCL='C5', AIN0='D6', AIN1='D7', RESET='C6'),
    **fn('PCINT', seq('B', 0, 7)), **fn('PCINT', seq('C', 0, 6), 8), **fn('PCINT', seq('D', 0, 7), 16), **fn('ADC', seq('C', 0, 5)), 'ADC6': 'Z6', 'ADC7': 'Z7'}, digital=seq('D', 0, 7) + seq('B', 0, 5) + seq('C', 0, 5), analog=seq('C', 0, 5) + ['Z6', 'Z7'], led=13),
 'attiny85': dict(title='ATtiny85', pins={**dict(OC0A='B0', OC0B='B1', OC1A='B1', OC1B='B4', T0='B2', INT0='B2', ADC0='B5', ADC1='B2', ADC2='B4', ADC3='B3', AIN0='B0', AIN1='B1', DI='B0', DO='B1', USCK='B2', RESET='B5'), **fn('PCINT', seq('B', 0, 5))}, digital=seq('B', 0, 5) + ['B5', 'B2', 'B4', 'B3'], analog=['B5', 'B2', 'B4', 'B3'], led=1),
 'atmega32a': dict(title='ATmega32A', pins={**dict(OC0='B3', OC1A='D5', OC1B='D4', OC2='D7', ICP1='D6', T0='B0', T1='B1', INT0='D2', INT1='D3', INT2='B2', RXD0='D0', TXD0='D1', SS='B4', MOSI='B5', MISO='B6', SCK='B7', SDA='C1', SCL='C0', AIN0='B2', AIN1='B3'), **fn('ADC', seq('A', 0, 7))}, digital=seq('B', 0, 7) + seq('D', 0, 7) + seq('C', 0, 7) + seq('A', 0, 7), analog=seq('A', 0, 7), led=7),
 'atmega2560': dict(title='ATmega2560', pins={**dict(OC0A='B7', OC0B='G5', OC1A='B5', OC1B='B6', OC1C='B7', OC2A='B4', OC2B='H6', OC3A='E3', OC3B='E4', OC3C='E5', OC4A='H3', OC4B='H4', OC4C='H5', OC5A='L3', OC5B='L4', OC5C='L5', ICP1='D4', ICP3='E7', ICP4='L0', ICP5='L1', T0='D7', T1='D6', T3='E6', T4='H7', T5='L2', RXD0='E0', TXD0='E1', RXD1='D2', TXD1='D3', RXD2='H0', TXD2='H1', RXD3='J0', TXD3='J1', SS='B0', SCK='B1', MOSI='B2', MISO='B3', SCL='D0', SDA='D1', AIN0='E2', AIN1='E3'),
    **fn('INT', seq('D', 0, 3)), **fn('INT', seq('E', 4, 7), 4), **fn('PCINT', seq('B', 0, 7)), 'PCINT8': 'E0', **fn('PCINT', seq('J', 0, 6), 9), **fn('PCINT', seq('K', 0, 7), 16), **fn('ADC', seq('F', 0, 7)), **fn('ADC', seq('K', 0, 7), 8)},
    digital='E0 E1 E4 E5 G5 E3 H3 H4 H5 H6 B4 B5 B6 B7 J1 J0 H1 H0 D3 D2 D1 D0'.split() + seq('A', 0, 7) + seq('C', 7, 0) + 'D7 G2 G1 G0'.split() + seq('L', 7, 0) + 'B3 B2 B1 B0'.split() + seq('F', 0, 7) + seq('K', 0, 7), analog=seq('F', 0, 7) + seq('K', 0, 7), led=13),
}
def macros(mcu):
    t = subprocess.run(['avr-gcc', '-mmcu=' + mcu, '-E', '-dM', '-x', 'c', '-'], input='#include <avr/io.h>\n', capture_output=True, text=True, check=True).stdout
    return dict(m.groups() for m in re.finditer(r'^#define (\w+)(?!\() +(.+)$', t, re.M))
def number(m, s, depth=0):
    s = s.strip()
    while re.fullmatch(r'\(.*\)', s) and s.count('(') == 1: s = s[1:-1].strip()
    if re.fullmatch(r'0[xX][0-9a-fA-F]+[UuLl]*|\d+[UuLl]*', s): return int(re.sub('[UuLl]+$', '', s), 0)
    return number(m, m[s], depth + 1) if s in m and depth < 6 else None
for mcu, c in CHIPS.items():
    m = macros(mcu); regs, bits, vecs = {}, {}, {}
    for k, v in m.items():
        if r := re.fullmatch(r'_SFR_(IO|MEM)(8|16)\s*\(\s*(0[xX][0-9a-fA-F]+)\s*\)', v): regs[k] = (int(r[3], 16) + (0x20 if r[1] == 'IO' else 0), int(r[2]) // 8)
        elif r := re.fullmatch(r'_VECTOR\((\d+)\)', v): vecs[k.removesuffix('_vect')] = int(r[1])
    for k, v in m.items():
        if v in regs and k not in regs and not k.startswith('_'): regs[k] = regs[v]
    for k, v in m.items():
        if k in regs or k.startswith('_') or k.endswith(('_vect', '_vect_num')) or not re.fullmatch(r'[A-Z][A-Z0-9]*', k): continue
        n = number(m, v)
        if n is not None and 0 <= n < 8 and not k.startswith(('SIGNATURE', 'FUSE', 'LOCK')): bits[k] = n
    n = lambda k: number(m, m[k]); end = number(m, m.get('XRAMEND', m['RAMEND'])); start = number(m, m['RAMSTART']) if 'RAMSTART' in m else 0x60
    vsize = 4 if '__AVR_HAVE_JMP_CALL__' in m else 2
    lines = [f'chip {mcu}', f'title {c["title"]}', f'flash {n("FLASHEND") + 1}', f'ram {start} {n("RAMEND") + 1 - start}', f'eeprom {n("E2END") + 1}', f'page {n("SPM_PAGESIZE")}', f'vector {vsize}', f'mul {int("__AVR_HAVE_MUL__" in m)}', f'pc {3 if n("FLASHEND") > 0x1FFFF else 2}',
        f'vectors {max(vecs.values()) + 1}', 'digital ' + ' '.join(c['digital']), 'analog ' + ' '.join(c['analog']), f'led {c["led"]}']
    lines += [f'pin {k} {v}' for k, v in c['pins'].items()] + [f'reg {k} {a} {w}' for k, (a, w) in sorted(regs.items(), key=lambda x: (x[1], x[0]))] + [f'vec {k} {v}' for k, v in sorted(vecs.items(), key=lambda x: (x[1], x[0]))] + [f'bit {k} {v}' for k, v in sorted(bits.items())]
    (OUT / f'{mcu}.txt').write_text('\n'.join(lines) + '\n'); print(mcu, len(regs), 'registers', len(vecs), 'vectors', len(bits), 'bits')
