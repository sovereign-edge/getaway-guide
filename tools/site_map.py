#!/usr/bin/env python3
"""Turns a place on the community map of Leonida into the outlines a walkthrough's site map is drawn from.

  .cache/venv/bin/python tools/site_map.py X Y SPAN [--preview out.png]
  .cache/venv/bin/python tools/site_map.py --all            # rebuild content/sites/shapes.json from content/sites/*.json

X and Y are the centre in the map's world coordinates (metres, north up) and SPAN is how many metres the site map is
wide; it is always 100 wide and 70 tall on the app's grid, so one grid unit is SPAN/100 metres.

The outlines come from the static map service of gtadb.org, a community map of the game published under CC BY 4.0
(https://gtadb.org). The image is sorted by colour into buildings, roads, water, sand and greenery, and each is
traced into simple polygons. Nothing is drawn by hand here: what a building is, and where the route goes, is written
separately in content/sites/*.json by someone who has read the walkthrough.

Needs opencv, numpy and pillow (a dev-only virtualenv in .cache/venv; see the README).
"""
import argparse, json, sys, time, urllib.request
from pathlib import Path

import cv2
import numpy as np

ROOT = Path(__file__).resolve().parent.parent
CACHE = ROOT / ".cache" / "static"
SITES = ROOT / "content" / "sites"
SHAPES = ROOT / "content" / "sites" / "shapes.json"
W, H = 100.0, 70.0
UP = 6  # the service tops out at one pixel per metre, so the picture is enlarged before tracing


def fetch(x: float, y: float, span: float) -> np.ndarray:
    """The map picture for a site, one pixel per metre, cached so that a rebuild does not ask twice.

    A wider picture than needed is asked for and the middle cut out: very small pictures come back badly compressed.
    """
    w, h = int(round(span)), int(round(span * H / W))
    fw, fh = max(w + 160, 480), max(h + 160, 400)
    CACHE.mkdir(parents=True, exist_ok=True)
    # Named after the centre as it is asked for below (one decimal), so two centres within a metre of each other never
    # share a picture. A whole-metre centre keeps its name without the ".0", so pictures already cached stay in use.
    cx, cy = (f"{v:.1f}".removesuffix(".0") for v in (x, y))
    path = CACHE / f"{cx}_{cy}_{fw}x{fh}.jpg"
    if not path.exists():
        url = f"https://api.gtadb.org/staticmap?gta=6&x={x:.1f}&y={y:.1f}&w={fw}&h={fh}&scale=1"
        with urllib.request.urlopen(url, timeout=60) as response:
            data = response.read()
        if not data.startswith(b"\xff\xd8"):
            raise SystemExit(f"no map picture for {x},{y}: {data[:200]!r}")
        path.write_bytes(data)
        time.sleep(0.5)  # be a polite guest
    full = cv2.imdecode(np.frombuffer(path.read_bytes(), np.uint8), cv2.IMREAD_COLOR)
    left, top = (fw - w) // 2, (fh - h) // 2
    return full[top:top + h, left:left + w]


def classify(img: np.ndarray) -> dict:
    """Masks by colour. The map uses flat tones: blue-grey roofs, pale roads, neutral ground, teal water."""
    b, g, r = [img[:, :, i].astype(np.int16) for i in range(3)]
    water = (r < 125) & (b > 140) & (b - r > 60)
    green = (g - r > 18) & (g - b > 5) & ~water
    sand = (r - b > 22) & (r > 150) & ~green
    road = (np.minimum(np.minimum(r, g), b) > 200) & (abs(r - b) < 22)
    building = (b - r > 21) & (r > 135) & ~water & ~road & ~green
    # Light and dark roofs are traced apart, so a warehouse and the annex against it come out as two shapes.
    light = building & (r > 178)
    return {"w": water, "g": green, "s": sand, "r": road, "b": light, "d": building & ~light & ((b - r > 31) | ((r > 166) & (b - r > 24)))}


# Smallest thing worth drawing, in square metres, and how far a traced outline may stray from the picture, in metres.
MIN_AREA = {"b": 14, "d": 14, "r": 60, "w": 80, "g": 90, "s": 90}
TOLERANCE = {"b": 0.9, "d": 0.9, "r": 1.3, "w": 2.0, "g": 2.5, "s": 2.5}


def trace(img: np.ndarray, span: float) -> list:
    big = cv2.resize(img, None, fx=UP, fy=UP, interpolation=cv2.INTER_CUBIC)
    big = cv2.bilateralFilter(big, 9, 30, 9)
    shapes = []
    unit = span / W  # metres per grid unit

    def grid(points) -> list:
        flat = []
        for px, py in points:
            flat += [round(float(min(max(px / UP / unit, 0), W)), 1), round(float(min(max(py / UP / unit, 0), H)), 1)]
        return flat

    for kind, mask in classify(big).items():
        m = mask.astype(np.uint8) * 255
        # Buildings lose anything under three metres across: that is the blurred fringe of a shoreline, not a roof.
        roof = kind in ("b", "d")
        size = int(UP * 2.5) if roof else UP
        k = cv2.getStructuringElement(cv2.MORPH_ELLIPSE if roof else cv2.MORPH_RECT, (size, size))
        m = cv2.morphologyEx(m, cv2.MORPH_OPEN, k)
        if not roof:
            m = cv2.morphologyEx(m, cv2.MORPH_CLOSE, k)
        contours, hierarchy = cv2.findContours(m, cv2.RETR_CCOMP, cv2.CHAIN_APPROX_SIMPLE)
        if hierarchy is None:
            continue
        for contour, info in zip(contours, hierarchy[0]):
            area = cv2.contourArea(contour) / (UP * UP)
            hole = info[3] >= 0
            # Holes matter for roads (the blocks between streets) and water (islands); elsewhere they are noise.
            if area < MIN_AREA[kind] * (3 if hole else 1) or (hole and kind not in ("r", "w")):
                continue
            if roof:
                kind = "b"
                # Most roofs are rectangles: draw them as one, turned the way the building is turned.
                rect = cv2.minAreaRect(contour)
                box_area = rect[1][0] * rect[1][1] / (UP * UP)
                if box_area > 0 and area / box_area > 0.6:
                    shapes.append({"k": kind, "p": grid(cv2.boxPoints(rect))})
                    continue
            poly = cv2.approxPolyDP(contour, TOLERANCE[kind] * UP, True).reshape(-1, 2)
            if len(poly) < 3:
                continue
            shape = {"k": kind, "p": grid(poly)}
            if hole:
                shape["hole"] = True
            shapes.append(shape)
    return shapes


def centroid(p: list) -> tuple:
    xs, ys = p[0::2], p[1::2]
    return sum(xs) / len(xs), sum(ys) / len(ys)


def preview(shapes: list, span: float, out: Path, site: dict = None) -> None:
    """A picture of the traced site with every building numbered, for whoever writes the labels and the route."""
    s = 12
    canvas = np.full((int(H * s), int(W * s), 3), (176, 167, 163), np.uint8)
    colours = {"w": (182, 152, 63), "g": (112, 141, 96), "s": (151, 186, 196), "r": (228, 224, 222), "b": (120, 90, 60)}
    for kind in ("w", "s", "g", "r", "b"):
        for shape in shapes:
            if shape["k"] != kind:
                continue
            pts = (np.array(shape["p"]).reshape(-1, 2) * s).astype(np.int32)
            cv2.fillPoly(canvas, [pts], (176, 167, 163) if shape.get("hole") else colours[kind])
    n = 0
    for shape in shapes:
        if shape["k"] == "b":
            cx, cy = centroid(shape["p"])
            cv2.putText(canvas, str(n), (int(cx * s) - 8, int(cy * s) + 5), cv2.FONT_HERSHEY_SIMPLEX, 0.5, (255, 255, 255), 2)
            n += 1
    for gx in range(0, 101, 10):
        cv2.line(canvas, (gx * s, 0), (gx * s, int(H * s)), (255, 255, 255), 1)
        cv2.putText(canvas, str(gx), (gx * s + 2, 12), cv2.FONT_HERSHEY_SIMPLEX, 0.4, (0, 0, 0), 1)
    for gy in range(0, 71, 10):
        cv2.line(canvas, (0, gy * s), (int(W * s), gy * s), (255, 255, 255), 1)
        cv2.putText(canvas, str(gy), (2, gy * s + 12), cv2.FONT_HERSHEY_SIMPLEX, 0.4, (0, 0, 0), 1)
    for point in (site or {}).get("points", []):
        at = (int(point["x"] * s), int(point["y"] * s))
        cv2.circle(canvas, at, 11, (60, 200, 255), -1)
        cv2.putText(canvas, str(point["steps"][0]), (at[0] - 5, at[1] + 5), cv2.FONT_HERSHEY_SIMPLEX, 0.5, (0, 0, 0), 2)
    for area in (site or {}).get("areas", []):
        top, bottom = (int(area["x"] * s), int(area["y"] * s)), (int((area["x"] + area["w"]) * s), int((area["y"] + area["h"]) * s))
        cv2.rectangle(canvas, top, bottom, (60, 60, 230) if area.get("kind") == "hazard" else (40, 150, 240), 2)
        cv2.putText(canvas, area.get("label", ""), (top[0] + 3, top[1] + 14), cv2.FONT_HERSHEY_SIMPLEX, 0.4, (40, 40, 160), 1)
    for label in (site or {}).get("labels", []):
        width = cv2.getTextSize(label["t"], cv2.FONT_HERSHEY_SIMPLEX, 0.5, 1)[0][0]  # centred, as the app draws it
        cv2.putText(canvas, label["t"], (int(label["x"] * s) - width // 2, int(label["y"] * s) + 4), cv2.FONT_HERSHEY_SIMPLEX, 0.5, (0, 0, 120), 1)
    cv2.imwrite(str(out), canvas)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("x", nargs="?", type=float)
    parser.add_argument("y", nargs="?", type=float)
    parser.add_argument("span", nargs="?", type=float, default=140)
    parser.add_argument("--preview")
    parser.add_argument("--all", action="store_true")
    parser.add_argument("--previews", help="with --all or --file: a folder to write a numbered preview of every site into")
    parser.add_argument("--file", help="trace and preview the sites of one content/sites file, without touching shapes.json")
    args = parser.parse_args()

    if args.all or args.file:
        paths = [Path(args.file)] if args.file else sorted(SITES.glob("*.json"))
        sites = [row for path in paths if path.name != "shapes.json" for row in json.loads(path.read_text())]
        out = {}
        for site in sites:
            key = f'{site["x"]:.0f},{site["y"]:.0f},{site["span"]:.0f}'
            if key not in out:
                out[key] = trace(fetch(site["x"], site["y"], site["span"]), site["span"])
            if args.previews:
                folder = Path(args.previews)
                folder.mkdir(parents=True, exist_ok=True)
                name = "".join(c if c.isalnum() else "_" for c in site["title"])[:40]
                preview(out[key], site["span"], folder / f"{name}.png", site)
        if args.file:
            print(f"{len(out)} sites traced from {args.file}")
            return
        SHAPES.write_text(json.dumps(out, separators=(",", ":")))
        print(f"{len(out)} sites traced, {SHAPES.stat().st_size // 1024} KB")
        return

    if args.x is None or args.y is None:
        parser.error("give X Y SPAN, or --all")
    shapes = trace(fetch(args.x, args.y, args.span), args.span)
    counts = {k: sum(1 for s in shapes if s["k"] == k) for k in "bwrgs"}
    print(counts, sum(len(s["p"]) for s in shapes) // 2, "corners")
    n = 0
    for shape in shapes:
        if shape["k"] == "b":
            cx, cy = centroid(shape["p"])
            print(f"  building {n}: centre {cx:.0f},{cy:.0f}")
            n += 1
    if args.preview:
        preview(shapes, args.span, Path(args.preview))


if __name__ == "__main__":
    main()
