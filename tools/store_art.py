#!/usr/bin/env python3
"""Draws the store artwork from the same geometry as the launcher icon (res/drawable/ic_launcher_foreground.xml).

  .cache/venv/bin/python tools/store_art.py icon OUT.png            512 x 512 icon
  .cache/venv/bin/python tools/store_art.py feature OUT.png [SHOT]  1024 x 500 feature graphic, optionally with a phone screenshot

Original artwork only: no game assets, logos or trademarks.
"""
import sys
from PIL import Image, ImageDraw, ImageFilter, ImageFont

BG = (27, 16, 53)
TOP, BOTTOM = (255, 200, 87), (255, 79, 154)
PIN = (46, 230, 208)
SS = 4  # supersampling


def cubic(p0, p1, p2, p3, n=24):
    return [tuple((1 - t) ** 3 * a + 3 * (1 - t) ** 2 * t * b + 3 * (1 - t) * t ** 2 * c + t ** 3 * d for a, b, c, d in zip(p0, p1, p2, p3))
            for t in (i / n for i in range(1, n + 1))]


# The Material map-pin outline on its 24-unit grid: head centred at (12, 9) with radius 7, tip at (12, 22).
PIN_OUTLINE = [(12, 2)] + cubic((12, 2), (8.13, 2), (5, 5.13), (5, 9)) + cubic((5, 9), (5, 14.25), (12, 22), (12, 22)) \
    + cubic((12, 22), (12, 22), (19, 14.25), (19, 9)) + cubic((19, 9), (19, 5.13), (15.87, 2), (12, 2))


def emblem(size: int) -> Image.Image:
    """The icon's foreground on its background, as a square of [size] pixels (108 icon units across)."""
    s = size * SS / 108.0
    im = Image.new("RGB", (size * SS, size * SS), BG)
    # The sun, with a vertical gradient, masked to a circle.
    grad = Image.new("RGB", im.size)
    gd = ImageDraw.Draw(grad)
    for y in range(im.size[1]):
        t = min(max((y / s - 28) / 40, 0), 1)
        gd.line([(0, y), (im.size[0], y)], fill=tuple(int(a + (b - a) * t) for a, b in zip(TOP, BOTTOM)))
    mask = Image.new("L", im.size, 0)
    ImageDraw.Draw(mask).ellipse([(34 * s, 28 * s), (74 * s, 68 * s)], fill=255)
    im.paste(grad, (0, 0), mask)
    d = ImageDraw.Draw(im)
    for y0, h in ((51.5, 1.6), (56, 2.2), (61, 2.8)):
        d.rectangle([(30 * s, y0 * s), (78 * s, (y0 + h) * s)], fill=BG)
    # The pin: scaled by 1.6 and moved as in the vector, outlined in the background colour, with its hole.
    pts = [((34.8 + 1.6 * x) * s, (47.6 + 1.6 * y) * s) for x, y in PIN_OUTLINE]
    d.polygon(pts, fill=PIN, outline=BG, width=int(1.6 * s))
    cx, cy, r = (34.8 + 1.6 * 12) * s, (47.6 + 1.6 * 9) * s, 1.6 * 2.5 * s
    d.ellipse([(cx - r, cy - r), (cx + r, cy + r)], fill=BG)
    return im.resize((size, size), Image.LANCZOS)


def font(size: int, bold=True):
    for path in ("/System/Library/Fonts/Supplemental/Futura.ttc", "/System/Library/Fonts/Supplemental/Arial Bold.ttf", "/System/Library/Fonts/Helvetica.ttc"):
        try:
            return ImageFont.truetype(path, size, index=4 if path.endswith("Futura.ttc") and bold else 0)
        except OSError:
            continue
    # No macOS fonts here. Pillow's built-in font scales from 10.1 on, so the heading and captions keep their sizes.
    try:
        return ImageFont.load_default(size)
    except TypeError:  # an older Pillow only has the fixed-size bitmap font
        return ImageFont.load_default()


def feature(shot: str | None) -> Image.Image:
    w, h = 1024, 500
    im = Image.new("RGB", (w, h), BG)
    d = ImageDraw.Draw(im)
    # A sunset sky behind everything: dark violet at the top to warm pink at the horizon.
    for y in range(h):
        t = y / h
        d.line([(0, y), (w, y)], fill=tuple(int(a + (b - a) * t ** 1.6) for a, b in zip(BG, (120, 36, 90))))
    icon = emblem(300)
    # Only the emblem itself, not its square: pixels close to the background colour become transparent.
    emblem_only = icon.crop((40, 40, 260, 260)).resize((220, 220), Image.LANCZOS)
    import numpy as np
    distance = np.abs(np.asarray(emblem_only, dtype=np.int16) - np.array(BG, dtype=np.int16)).sum(axis=2)
    mask = Image.fromarray(np.where(distance < 40, 0, 255).astype(np.uint8), "L")
    im.paste(emblem_only, (70, 60), mask.filter(ImageFilter.GaussianBlur(0.6)))
    d.text((70, 300), "GETAWAY GUIDE", font=font(64), fill=(255, 255, 255))
    d.text((72, 378), "Unofficial companion guide for Grand Theft Auto VI", font=font(24, bold=False), fill=(255, 214, 230))
    d.text((72, 412), "Map  ·  walkthroughs  ·  playthrough tracking  ·  works offline", font=font(20, bold=False), fill=(200, 190, 230))
    if shot:
        phone = Image.open(shot).convert("RGB")
        ph = 560
        phone = phone.resize((int(phone.width * ph / phone.height), ph), Image.LANCZOS)
        frame = Image.new("RGB", (phone.width + 16, phone.height + 16), (12, 8, 24))
        frame.paste(phone, (8, 8))
        glow = Image.new("RGBA", im.size, (0, 0, 0, 0))
        ImageDraw.Draw(glow).rounded_rectangle([(w - frame.width - 70, 20), (w - 50, h + 80)], 40, fill=(255, 79, 154, 90))
        im = Image.alpha_composite(im.convert("RGBA"), glow.filter(ImageFilter.GaussianBlur(30))).convert("RGB")
        im.paste(frame, (w - frame.width - 60, 40))
    return im


if __name__ == "__main__":
    kind, out = sys.argv[1], sys.argv[2]
    # The store masks the icon itself, so the emblem is drawn larger than in the launcher's safe zone.
    (emblem(768).crop((128, 128, 640, 640)) if kind == "icon" else feature(sys.argv[3] if len(sys.argv) > 3 else None)).save(out)
