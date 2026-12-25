"""Turns TTF files into the signed-distance glyph files that MapLibre draws labels with.

usage: make_glyphs.py OUT_DIR "Name=font.ttf" ...
"""
import os, sys
import freetype, numpy as np
from scipy.ndimage import distance_transform_edt as edt

SIZE, UP, BUF, RADIUS, CUT, ASC = 24, 8, 3, 8.0, 0.25, 26

def varint(n):
    out = b""
    n &= (1 << 64) - 1
    while True:
        b = n & 127; n >>= 7
        out += bytes([b | (128 if n else 0)])
        if not n: return out
def u(field, n): return varint(field << 3) + varint(n)
def s(field, n): return u(field, (n << 1) ^ (n >> 31) if n >= 0 else ((-n) << 1) - 1)
def b(field, data): return varint(field << 3 | 2) + varint(len(data)) + data

def glyph(face, cp):
    face.load_char(chr(cp), freetype.FT_LOAD_RENDER | freetype.FT_LOAD_NO_HINTING)
    g = face.glyph; bm = g.bitmap
    adv = round(g.linearHoriAdvance / 65536 / UP)
    if bm.width == 0:
        return u(1, cp) + u(3, 0) + u(4, 0) + s(5, 0) + s(6, 0) + u(7, adv)
    a = np.array(bm.buffer, np.uint8).reshape(bm.rows, bm.pitch)[:, :bm.width] > 127
    left, top = g.bitmap_left, g.bitmap_top                       # in 1/UP px
    x0, y1 = int(np.floor(left / UP)), int(np.ceil(top / UP))
    x1, y0 = int(np.ceil((left + bm.width) / UP)), int(np.floor((top - bm.rows) / UP))
    w, h = x1 - x0, y1 - y0
    W, H = (w + 2 * BUF) * UP, (h + 2 * BUF) * UP
    big = np.zeros((H, W), bool)
    ox, oy = left - x0 * UP + BUF * UP, y1 * UP - top + BUF * UP
    big[oy:oy + bm.rows, ox:ox + bm.width] = a
    d = (edt(~big) - edt(big)) / UP
    c = UP // 2
    d = (d[c - 1::UP, c - 1::UP] + d[c::UP, c::UP]) / 2
    v = np.clip(np.round(255 - 255 * (d / RADIUS + CUT)), 0, 255).astype(np.uint8)
    return u(1, cp) + b(2, v.tobytes()) + u(3, w) + u(4, h) + s(5, x0) + s(6, y1 - ASC) + u(7, adv)

out = sys.argv[1]
for spec in sys.argv[2:]:
    name, path = spec.split("=")
    face = freetype.Face(path); face.set_pixel_sizes(0, SIZE * UP)
    cps = sorted(c for c, _ in face.get_chars() if c < 65536)
    os.makedirs(f"{out}/{name}", exist_ok=True)
    for r in sorted({c // 256 for c in cps}):
        lo = r * 256
        body = b(1, name.encode()) + b(2, f"{lo}-{lo + 255}".encode())
        for c in cps:
            if c // 256 == r: body += b(3, glyph(face, c))
        open(f"{out}/{name}/{lo}-{lo + 255}.pbf", "wb").write(b(1, body))
    print(name, len(cps), "glyphs")
