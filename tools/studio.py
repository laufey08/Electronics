#!/usr/bin/env python3
"""Draws the light around the workbench: a pale room with soft lamps above, in front and to one side.
Usage: python3 tools/studio.py out.hdr, then: cmgen -q --format=ktx --size=64 --deploy=DIR out.hdr (cmgen comes with Filament)."""
import sys
import numpy as np
W, H = 512, 256
v, u = np.mgrid[0:H, 0:W]
th = (v + .5) / H * np.pi; ph = (u + .5) / W * 2 * np.pi - np.pi
x = np.sin(th) * np.sin(ph); y = np.cos(th); z = np.sin(th) * np.cos(ph)
def smooth(a, b, t): s = np.clip((t - a) / (b - a), 0, 1); return s * s * (3 - 2 * s)
base = 0.62 + 0.28 * smooth(-.2, 1, y)
col = np.stack([base, base, base * 1.03], -1); col[y < 0] *= np.array([.75, .73, .70])
def lamp(c, size, power, tint):
    global col
    n = np.array(c, float); n /= np.linalg.norm(n); up = np.array([0, 1, 0.]) if abs(n[1]) < .9 else np.array([0, 0, 1.])
    s = np.cross(up, n); s /= np.linalg.norm(s); t = np.cross(n, s); d = np.maximum(x * n[0] + y * n[1] + z * n[2], 1e-3)
    a = (x * s[0] + y * s[1] + z * s[2]) / d; b = (x * t[0] + y * t[1] + z * t[2]) / d
    on = (1 - smooth(size[0] * .9, size[0] * 1.1, abs(a))) * (1 - smooth(size[1] * .9, size[1] * 1.1, abs(b))) * (d > 2e-3)
    col += on[..., None] * power * np.array(tint)
lamp((-.3, 1, -.35), (.75, .4), 4.5, (1, .985, .95)); lamp((.25, .45, 1), (.9, .28), 3.0, (1, .99, .97)); lamp((1, .45, .1), (.18, .7), 3.0, (.93, .97, 1)); lamp((-1, .35, -.3), (.12, .6), 2.0, (1, .97, .93))
e = np.ceil(np.log2(col.max(-1))).astype(int); out = np.zeros((H, W, 4), np.uint8)
out[..., :3] = np.clip(col * (256 / 2.0 ** e)[..., None], 0, 255); out[..., 3] = e + 128
open(sys.argv[1], "wb").write(b"#?RADIANCE\nFORMAT=32-bit_rle_rgbe\n\n-Y %d +X %d\n" % (H, W) + out.tobytes())
