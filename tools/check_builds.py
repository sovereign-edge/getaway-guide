#!/usr/bin/env python3
"""Checks build advice before it goes into the pack.

  tools/check_builds.py content/builds/missions_1.json [more files...]

Each file is a JSON array of {"kind", "title", "build": {...}}. "build" holds advice that only applies to players who
chose that build in their playthrough setup. Every key is optional; leave a key out when the walkthrough gives no
real difference for it. An empty object is a valid answer.

  "quiet"    for a character steered toward a Professional or Hardened Criminal Profile (stealth, non-lethal, few kills)
  "loud"     for a character steered toward Violent or Psycho (open combat)
  "strength" where maximum health matters (a long fight, a fist fight, heavy fire with little cover)
  "cardio"   where stamina matters (a long run, swim, climb, bike or foot chase)
  "focus"    where slow-motion aiming matters (precise or timed shots, shooting from a moving vehicle)

Each value is one or two plain sentences, at most 240 characters, written as advice ("Crouch and take the two dock
guards from behind; the mission does not fail if you are seen, but ..."). Fails on unknown keys, over-long or
empty text, titles with no walkthrough, and advice that names a step number the walkthrough does not have.
"""
import json, re, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
KEYS = {"quiet", "loud", "strength", "cardio", "focus"}


def walkthroughs() -> dict:
    found = {}
    for name in ("missions.json", "explore.json", "operations.json"):
        path = ROOT / "content" / name
        if path.exists():
            for row in json.loads(path.read_text()):
                found[(row["kind"], row["title"])] = len(re.findall(r"(?m)^\s*\d{1,2}[.)]\s", row.get("body", "")))
    return found


def main() -> int:
    known, failed, total, tips = walkthroughs(), 0, 0, 0
    for file in sys.argv[1:]:
        for entry in json.loads(Path(file).read_text()):
            total += 1
            key, out = (entry.get("kind"), entry.get("title")), []
            build = entry.get("build")
            if key not in known:
                out.append("no walkthrough with this kind and title")
            if not isinstance(build, dict):
                out.append("build is not an object")
                build = {}
            for name, text in build.items():
                tips += 1
                if name not in KEYS:
                    out.append(f"unknown key {name!r}")
                if not isinstance(text, str) or not text.strip() or len(text) > 240:
                    out.append(f"{name}: empty or over 240 characters")
                elif key in known:
                    # "steps 2, 3 and 9" or "steps 2 to 9" names several steps: every number in the list is checked.
                    for plural, listed in re.findall(r"\bstep(s?) (\d+(?:(?:\s*[,–-]\s*|\s*,?\s+(?:and|or|to|through)\s+)\d+)*)", text.lower()):
                        for step in re.findall(r"\d+", listed)[:None if plural else 1]:
                            if not 1 <= int(step) <= known[key]:
                                out.append(f"{name}: mentions step {step}, walkthrough has {known[key]}")
            if out:
                failed += 1
                print(f"FAIL {entry.get('title')}:")
                for line in out:
                    print(f"    {line}")
    print(f"{failed} of {total} failing" if failed else f"all {total} clear ({tips} pieces of advice)")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
