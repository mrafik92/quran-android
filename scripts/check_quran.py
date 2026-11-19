"""Validate the bundled Tanzil data against its pinned digest and metadata."""
import hashlib
from pathlib import Path
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app/src/main/assets"
source = (ASSETS / "quran-uthmani.txt").read_bytes()
expected = (ROOT / "scripts/quran-uthmani.sha256").read_text().strip()
assert hashlib.sha256(source).hexdigest() == expected, "Tanzil text digest changed"
metadata = ElementTree.parse(ASSETS / "quran-data.xml")
surahs = metadata.findall("./suras/sura")
juzs = metadata.findall("./juzs/juz")
assert len(surahs) == 114 and len(juzs) == 30
assert [int(chapter.attrib["index"]) for chapter in surahs] == list(range(1, 115))
expected_keys = [
    (int(chapter.attrib["index"]), ayah)
    for chapter in surahs
    for ayah in range(1, int(chapter.attrib["ayas"]) + 1)
]
actual_keys = []
for line in source.decode("utf-8").splitlines():
    if line and line[0].isdigit():
        surah, ayah, text = line.split("|", 2)
        assert text.strip()
        actual_keys.append((int(surah), int(ayah)))
assert actual_keys == expected_keys and len(actual_keys) == 6236
assert {(int(j.attrib["sura"]), int(j.attrib["aya"])) for j in juzs} <= set(actual_keys)
print("Verified 114 surahs, 6,236 ayat, 30 juz boundaries, and the Tanzil digest.")
