"""Draws the map symbols from Phosphor icons. Icons are distance fields, so the style can tint them.

usage: make_sprite.py PHOSPHOR_FILL_DIR
"""
import io, json, os, re, subprocess, sys
import numpy as np
from PIL import Image
from scipy.ndimage import distance_transform_edt as edt
SRC = sys.argv[1]; OUT = os.path.join(os.path.dirname(__file__), "../app/src/main/assets/map")
MAP = dict(fork="fork-knife", burger="hamburger", cup="coffee", wine="wine", beer="beer-stein", ice="ice-cream", bread="bread", cart="shopping-cart", shirt="t-shirt", scissors="scissors",
    bus="bus", train="train", plane="airplane-tilt", boat="boat", fuel="gas-pump", parking="letter-circle-p", car="car-profile", bike="bicycle", hospital="first-aid", pill="pill", doctor="stethoscope", paw="paw-print",
    school="graduation-cap", book="books", museum="bank", palette="palette", castle="castle-turret", mask="mask-happy", film="film-slate", pray="hands-praying", stadium="soccer-ball", camera="camera", info="info",
    bed="bed", tent="tent", tree="tree", play="park", swim="swimming-pool", golf="golf", flower="flower-lotus", bank="money", mail="envelope-simple", police="shield-star", fire="fire-truck", town="buildings", toilet="toilet",
    drop="drop", wash="washing-machine", office="briefcase", arrow="arrow-right")
UP = 8
def sdf(mask, r):           # r: pixels of ratio 1x the image holds, distance in image px, radius 8
    d = (edt(~mask) - edt(mask)) / UP
    h, w = d.shape
    d = d.reshape(h // UP, UP, w // UP, UP).mean((1, 3))
    return np.clip(np.round(255 - 255 * (d / 8 + .25)), 0, 255).astype(np.uint8)
def icon(name, size, pad):
    px = size * UP
    png = subprocess.run(["rsvg-convert", "-w", str(px), "-h", str(px), f"{SRC}/{name}-fill.svg"], capture_output=True, check=True).stdout
    a = np.array(Image.open(io.BytesIO(png)).convert("RGBA"))[:, :, 3] > 127
    return np.pad(a, pad * UP)
for ratio, suffix in ((1, ""), (2, "@2x")):
    imgs = {}
    for k, n in MAP.items(): imgs[k] = sdf(icon(n, 18 * ratio, 3 * ratio), ratio)
    n = 18 * ratio; yy, xx = np.mgrid[0:(n + 6 * ratio) * UP, 0:(n + 6 * ratio) * UP]; m = (n + 6 * ratio) * UP / 2
    imgs["dot"] = sdf((xx - m) ** 2 + (yy - m) ** 2 < (3.4 * ratio * UP) ** 2, ratio)
    for theme, fill, line in (("light", (255, 255, 255), (150, 160, 154)), ("dark", (35, 42, 40), (89, 100, 95))):
        cell = 24 * ratio; cols = 10; rows = -(-(len(imgs) + 1) // cols)
        sheet = np.zeros((rows * cell, cols * cell, 4), np.uint8); meta = {}
        for i, (k, a) in enumerate(imgs.items()):
            x, y = i % cols * cell, i // cols * cell
            sheet[y:y + cell, x:x + cell, 3] = a
            meta[k] = dict(x=x, y=y, width=cell, height=cell, pixelRatio=ratio, sdf=True)
        i = len(imgs); x, y = i % cols * cell, i // cols * cell     # the road number shield
        s = 16 * ratio; im = Image.new("RGBA", (s * 8, s * 8), line + (0,))
        from PIL import ImageDraw
        d = ImageDraw.Draw(im); d.rounded_rectangle((0, 0, s * 8 - 1, s * 8 - 1), 4 * ratio * 8, fill=line + (255,)); q = ratio * 8
        d.rounded_rectangle((q, q, s * 8 - 1 - q, s * 8 - 1 - q), 3 * ratio * 8, fill=fill + (255,))
        sheet[y:y + s, x:x + s] = np.array(im.resize((s, s), Image.LANCZOS))
        # pins: whole pictures, not tinted
        ink, paper = (("#161b19", "#ffffff") if theme == "light" else ("#f3f7f5", "#161b19"))
        def glyph(n, x, y, s, col):
            d_ = " ".join(re.findall(r' d="([^"]+)"', open(f"{SRC}/{n}-fill.svg").read()))
            return f'<path transform="translate({x} {y}) scale({s / 256})" fill="{col}" d="{d_}"/>'
        art = {"pin": (34, 44, f'<path d="M17 42C11 34 3 26.5 3 16.5a14 14 0 0 1 28 0C31 26.5 23 34 17 42Z" fill="{ink}" stroke="{paper}" stroke-width="2.4"/><circle cx="17" cy="16.5" r="5.2" fill="{paper}"/>')}
        for n, ic in dict(spot=None, home="house-simple", work="briefcase", star="star", park="letter-circle-p", bus="bus", train="train", plane="airplane-tilt").items():
            art["pin-" + n] = (28, 28, f'<circle cx="14" cy="14" r="{12 if ic else 6.2}" fill="{ink}" stroke="{paper}" stroke-width="2.4"/>' + (glyph(ic, 6.5, 6.5, 15, paper) if ic else ""))
        art["me-cone"] = (76, 76, '<defs><linearGradient id="g" x1="0" y1="2" x2="0" y2="38" gradientUnits="userSpaceOnUse"><stop offset="0" stop-color="#d92d20" stop-opacity="0"/><stop offset="1" stop-color="#d92d20" stop-opacity=".62"/></linearGradient></defs><path d="M38 38L20 4C31-1 45-1 56 4Z" fill="url(#g)"/>')
        art["me-arrow"] = (58, 58, '<circle cx="29" cy="29" r="28" opacity=".14"/><circle cx="29" cy="29" r="25" fill="#fff"/><path d="M29 13L41 41L29 35L17 41Z" fill="#d92d20" stroke="#d92d20" stroke-width="3" stroke-linejoin="round"/>')
        need = sum(a[0] for a in art.values()) * ratio
        if sheet.shape[1] < need: sheet = np.concatenate([sheet, np.zeros((sheet.shape[0], need - sheet.shape[1], 4), np.uint8)], 1)
        extra = np.zeros((76 * ratio, sheet.shape[1], 4), np.uint8); x0 = 0
        for n, (w, h, body) in art.items():
            png = subprocess.run(["rsvg-convert", "-w", str(w * ratio), "-h", str(h * ratio)], input=f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} {h}">{body}</svg>'.encode(), capture_output=True, check=True).stdout
            a = np.array(Image.open(io.BytesIO(png)).convert("RGBA")); extra[:h * ratio, x0:x0 + w * ratio] = a
            meta[n] = dict(x=x0, y=sheet.shape[0], width=w * ratio, height=h * ratio, pixelRatio=ratio); x0 += w * ratio
        sheet = np.concatenate([sheet, extra])
        t = 5 * ratio
        meta["shield"] = dict(x=x, y=y, width=s, height=s, pixelRatio=ratio, stretchX=[[t, s - t]], stretchY=[[t, s - t]], content=[2 * ratio, 2 * ratio, s - 2 * ratio, s - 2 * ratio])
        Image.fromarray(sheet).save(f"{OUT}/sprite-{theme}{suffix}.png"); json.dump(meta, open(f"{OUT}/sprite-{theme}{suffix}.json", "w"), separators=(",", ":"))
