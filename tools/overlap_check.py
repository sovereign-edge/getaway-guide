#!/usr/bin/env python3
"""Checks that write-ups are in our own words, not the sources'.

  tools/overlap_check.py content/walkthroughs/wt_out_1.json [more files...]

For every row with a body, fetches its source pages (cached under .cache/pages) and counts word runs the body shares
with them. A row fails when it shares any run of 9 words, or more than 4 runs of 6 words, with a single source.
Names and fixed terms make a few short shared runs unavoidable; long ones mean a sentence was lifted or barely changed.
Prints the shared runs for failing rows so they can be reworded. A source page that cannot be fetched is listed as
not checked and is not cached. Exit status 1 if any row fails or any page could not be fetched.
"""
import hashlib, html, json, re, subprocess, sys
from pathlib import Path

CACHE = Path(__file__).resolve().parent.parent / ".cache/pages"
MAX_SIX, MAX_NINE = 4, 0


def words(text: str) -> list[str]:
    return re.findall(r"[a-z0-9']+", text.lower())


def grams(w: list[str], n: int) -> set[str]:
    return {" ".join(w[i:i + n]) for i in range(len(w) - n + 1)}


def page_words(url: str) -> list[str] | None:
    """The words of a source page, or None when it could not be fetched."""
    CACHE.mkdir(parents=True, exist_ok=True)
    path = CACHE / (hashlib.sha256(url.encode()).hexdigest()[:24] + ".txt")
    # An empty file is what a failed fetch used to leave behind, so it is fetched again rather than trusted.
    if not path.exists() or not path.stat().st_size:
        got = subprocess.run(["curl", "-sfL", "--max-time", "30", "-A", "Mozilla/5.0", url], capture_output=True, text=True)
        text = html.unescape(re.sub(r"<[^>]+>", " ", re.sub(r"(?s)<(script|style).*?</\1>", " ", got.stdout)))
        found = words(text)
        # A failed fetch is not cached: the next run should try again, not read an empty page as "nothing shared".
        if got.returncode != 0 or not found:
            return None
        path.write_text(" ".join(found))
    return path.read_text().split()


def main() -> int:
    failed, missing = 0, []
    for file in sys.argv[1:]:
        for row in json.loads(Path(file).read_text()):
            body = row.get("body", "")
            if not body:
                continue
            bw = words(body)
            worst6, worst9 = set(), set()
            for url in [u for u in row.get("sources", []) if isinstance(u, str) and u.startswith("http")][:3]:
                pw = page_words(url)
                if pw is None:
                    missing.append((row.get("title"), url))
                    continue
                six, nine = grams(bw, 6) & grams(pw, 6), grams(bw, 9) & grams(pw, 9)
                if (len(nine), len(six)) > (len(worst9), len(worst6)):
                    worst6, worst9 = six, nine
            if len(worst9) > MAX_NINE or len(worst6) > MAX_SIX:
                failed += 1
                print(f"FAIL {row['title']}: {len(worst9)} nine-word runs, {len(worst6)} six-word runs shared")
                for run in sorted(worst6):
                    print(f"    {run}")
    for title, url in missing:
        print(f"NOT CHECKED {title}: could not fetch {url}")
    if missing:
        print(f"incomplete: {len(missing)} source pages could not be fetched" + (f"; {failed} failing" if failed else ""))
    else:
        print(f"{failed} failing" if failed else "all clear")
    return 1 if failed or missing else 0


if __name__ == "__main__":
    sys.exit(main())
