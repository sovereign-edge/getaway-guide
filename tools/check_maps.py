#!/usr/bin/env python3
"""Checks walkthrough mini-maps before they go into the pack.

  tools/check_maps.py content/maps/maps_1.json [more files...]

Each file is a JSON array of {"kind": "MISSION", "title": "...", "map": {...}}. The map is a schematic on a grid
100 wide and 70 tall, origin top left:

  "areas":  up to 8 labelled shapes: {"label", "kind", "x", "y", "w", "h"}.
            kind is one of building, water, road, zone, hazard, pickup, green. Labels are at most 22 characters.
  "points": the route, in order: {"steps": [1], "x", "y", "label"?}. Every objective number of the walkthrough
            appears exactly once, ascending; steps that happen at the same spot share a point ("steps": [2, 3]).
            Points are at least 9 apart so the numbered circles do not collide, and 6 or more from every edge.
  "legend": optional [{"kind", "label"}] to explain a hazard or pickup in words (label at most 30 characters).
  "note":   optional, at most 220 characters: what is uncertain about this sketch.

The script compares each map with the walkthrough of the same title in content/*.json and fails on any mismatch.
Exit status 1 if anything fails.
"""
import json, re, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
KINDS = {"building", "water", "road", "zone", "hazard", "pickup", "green"}
W, H = 100, 70


def step_counts() -> dict:
    counts = {}
    for name in ("missions.json", "explore.json", "operations.json"):
        path = ROOT / "content" / name
        if not path.exists():
            continue
        for row in json.loads(path.read_text()):
            counts[(row["kind"], row["title"])] = len(re.findall(r"(?m)^\s*\d{1,2}[.)]\s", row.get("body", "")))
    return counts


def problems(entry: dict, steps: int) -> list:
    out = []
    site = "span" in entry
    # A site row (content/sites) carries its map fields at the top level, plus the steps that happen elsewhere.
    m = entry if site else (entry.get("map") or {})
    areas, points = m.get("areas", []), m.get("points", [])
    if site:
        if not all(isinstance(entry.get(k), (int, float)) for k in ("x", "y", "span")) or not 40 <= entry["span"] <= 600:
            out.append("site needs x, y and a span of 40 to 600 metres")
        if not entry.get("site"):
            out.append("site needs a name")
        if entry.get("confidence") not in ("high", "medium"):
            out.append("site confidence must be high or medium (leave uncertain places out)")
        for label in m.get("labels", []):
            if len(label.get("t", "")) > 22 or not (0 <= label.get("x", -1) <= W and 0 <= label.get("y", -1) <= H):
                out.append(f"bad label {label}")
        for label in m.get("labels", []):
            # A label is drawn centred on its spot, roughly 1.5 grid units per letter and 4 tall; no stop may sit on it.
            half = max(len(label.get("t", "")) * 0.75, 3) + 5
            for p in points:
                try:
                    if abs(p["x"] - label["x"]) < half and abs(p["y"] - label["y"]) < 7.5:
                        out.append(f"label {label.get('t')!r} is under the stop for steps {p.get('steps')}")
                except (KeyError, TypeError):
                    pass
        if not 1 <= len(m.get("labels", [])) <= 8:
            out.append("a site map has 1 to 8 labels")
    areas, points = m.get("areas", []), m.get("points", [])
    if len(areas) > 8:
        out.append(f"{len(areas)} areas (max 8)")
    for a in areas:
        if a.get("kind") not in KINDS:
            out.append(f"area kind {a.get('kind')!r}")
        if len(a.get("label", "")) > 22:
            out.append(f"area label too long: {a.get('label')!r}")
        try:
            if not (0 <= a["x"] and 0 <= a["y"] and a["w"] > 0 and a["h"] > 0 and a["x"] + a["w"] <= W and a["y"] + a["h"] <= H):
                out.append(f"area out of bounds: {a.get('label')!r}")
        except (KeyError, TypeError):
            out.append(f"area missing x/y/w/h: {a.get('label')!r}")
    seen = []
    for p in points:
        seen += p.get("steps", [])
        try:
            if not (6 <= p["x"] <= W - 6 and 6 <= p["y"] <= H - 6):
                out.append(f"point for steps {p.get('steps')} too near an edge")
        except (KeyError, TypeError):
            out.append(f"point missing x/y: {p.get('steps')}")
        if len(p.get("label", "")) > 14:
            out.append(f"point label too long: {p.get('label')!r}")
    if site:
        # Checked before everything is sorted below, which would hide stops listed out of route order. A stop the route
        # comes back to carries both steps ("steps": [2, 6]), so stops are ordered by the first step each one has.
        stops = [p.get("steps", []) for p in points]
        if any(s != sorted(s) for s in stops) or [s[0] for s in stops if s] != sorted(s[0] for s in stops if s):
            out.append(f"stops on the site are not in route order: {stops}")
        seen = sorted(seen + m.get("off", []))
        if not points:
            out.append("no step happens on the site")
    if seen != list(range(1, steps + 1)):
        out.append(f"steps on the map are {seen}, the walkthrough has 1..{steps}")
    for i, a in enumerate(points):
        for b in points[i + 1:]:
            try:
                if ((a["x"] - b["x"]) ** 2 + (a["y"] - b["y"]) ** 2) ** 0.5 < 9:
                    out.append(f"points for steps {a['steps']} and {b['steps']} are closer than 9")
            except (KeyError, TypeError):
                pass
    for item in m.get("legend", []):
        if item.get("kind") not in KINDS or len(item.get("label", "")) > 30:
            out.append(f"bad legend item {item}")
    if len(m.get("note", "")) > 220:
        out.append("note longer than 220 characters")
    return out


def main() -> int:
    counts, failed, total = step_counts(), 0, 0
    for file in sys.argv[1:]:
        for entry in json.loads(Path(file).read_text()):
            total += 1
            key = (entry.get("kind"), entry.get("title"))
            if key not in counts:
                failed += 1
                print(f"FAIL {key}: no walkthrough with this kind and title")
                continue
            found = problems(entry, counts[key])
            if found:
                failed += 1
                print(f"FAIL {entry['title']}:")
                for line in found:
                    print(f"    {line}")
    print(f"{failed} of {total} failing" if failed else f"all {total} clear")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
