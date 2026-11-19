"""Validate local QPC V2 data and generate its canonical page index."""

import json
from pathlib import Path
from fontTools.ttLib import TTFont

assets = Path(__file__).resolve().parents[1] / "app/src/main/assets"
madani = assets / "madani-local"
canonical = [
    tuple(map(int, row.split("|", 2)[:2]))
    for row in (assets / "quran-uthmani.txt").read_text().splitlines() if row and row[0].isdigit()
]
actual, starts = [], []
for page in range(1, 605):
    layout = json.loads((madani / f"page-{page:03}.json").read_text())
    assert layout["page"] == page
    assert [line["line"] for line in layout["lines"]] == list(range(1, 16))
    words = [word for line in layout["lines"] for word in line["words"]]
    keys = [tuple(map(int, word["location"].split(":")[:2])) for word in words]
    starts.append(keys[0])
    actual.extend(keys)
    assert all(word["qpcV2"] for word in words)
    with TTFont(madani / f"p{page}.ttf", lazy=True) as font:
        cmap = font.getBestCmap()
        missing = {ord(glyph) for word in words for glyph in word["qpcV2"] if not glyph.isspace() and ord(glyph) not in cmap}
    assert not missing, (page, missing)
assert list(dict.fromkeys(actual)) == canonical
assert len(set(starts)) == 604
assert starts[48] == (2, 283)
assert starts[49] == (3, 1)
(madani / "page-starts.txt").write_text("".join(f"{surah}:{ayah}\n" for surah, ayah in starts))
print("Verified 604 layouts, glyph coverage, and 6,236 ayat in canonical order.")
