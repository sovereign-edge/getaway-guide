#!/usr/bin/env python3
"""Merges researched walkthroughs into content/missions.json.

  tools/merge_walkthroughs.py wt_out_1.json wt_out_2.json ...

Each input is an array of {title, body, confidence, sources, note}. A walkthrough is taken only when it has a body
and is not marked low confidence. An existing "Where it starts" line on the mission is kept above it. Missions that
already have a full walkthrough are left alone. Prints what was merged and what is still missing.
"""
import json, sys
from pathlib import Path

MISSIONS = Path(__file__).resolve().parent.parent / "content/missions.json"


def main() -> None:
    missions = json.loads(MISSIONS.read_text())
    by_title = {m["title"]: m for m in missions}
    merged, skipped = 0, []
    for path in sys.argv[1:]:
        for row in json.loads(Path(path).read_text()):
            mission = by_title.get(row.get("title", ""))
            body = str(row.get("body", "")).strip()
            if mission is None:
                skipped.append((row.get("title"), "no such mission"))
                continue
            if "**Objectives**" in mission["body"]:
                continue
            if not body or str(row.get("confidence", "")).lower() == "low":
                skipped.append((mission["title"], row.get("note") or "no confirmed walkthrough"))
                continue
            # Only the first paragraph is the start line; anything below it is a walkthrough merged on an earlier run.
            start = mission["body"].split("\n\n", 1)[0].strip() if mission["body"].startswith("**Where it starts") else ""
            mission["body"] = (start + "\n\n" if start else "") + body
            mission["sources"] = list(dict.fromkeys([s for s in row.get("sources", []) if isinstance(s, str)][:3] + mission.get("sources", [])[:1]))
            # The page is only as sure as its walkthrough.
            if str(row.get("confidence", "")).lower() != "high" and mission.get("confidence") == "high":
                mission["confidence"] = "medium"
            merged += 1
    MISSIONS.write_text(json.dumps(missions, ensure_ascii=False, indent=1) + "\n")
    shipped = [m for m in missions if m.get("confidence") != "low"]
    done = sum(1 for m in shipped if "**Objectives**" in m["body"])
    print(f"merged {merged}; walkthroughs now on {done} of {len(shipped)} shipped missions")
    for title, why in skipped:
        print(f"  still missing: {title} — {why}")


if __name__ == "__main__":
    main()
