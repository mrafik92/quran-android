"""Builds the iOS app's interface fonts in iosApp/fonts from Roboto and Noto Naskh Arabic UI.

Android draws interface text in the system's sans-serif: Roboto, with Noto Naskh Arabic UI for the Arabic letters
Roboto lacks. iOS has neither, and Compose there takes a family's glyphs from one font, so a missing letter falls
back to the system font instead of to the next font in the family. Each output font therefore holds Roboto's Latin
glyphs first and Noto Naskh Arabic UI's for everything else, at the weights the app's Material type scale uses:

    QuranInterface-Regular.ttf  Roboto Regular + Noto Naskh Arabic UI Regular
    QuranInterface-Medium.ttf   Roboto Medium  + Noto Naskh Arabic UI Regular (Android has no Medium Arabic face)

Both sources are under the SIL Open Font License 1.1 with no reserved font names; their licences are copied next to
the fonts. Run from the repository root:

    uv run --with fonttools python iosApp/scripts/make-interface-fonts.py
"""

import hashlib
import io
import pathlib
import sys
import tempfile
import urllib.request
import zipfile

from fontTools import subset
from fontTools.merge import Merger
from fontTools.ttLib import TTFont
from fontTools.ttLib.scaleUpem import scale_upem

NOTO = (
    "https://github.com/notofonts/arabic/releases/download/NotoNaskhArabicUI-v2.017/NotoNaskhArabicUI-v2.017.zip",
    "5bd38dec1322298da5ec0b083c0cb4e081100bba1c8ce1f83198c07621460b32",
)
ROBOTO = (
    "https://github.com/googlefonts/roboto-3-classic/releases/download/v3.016/Roboto_v3.016.zip",
    "1653dbe12f248da8fb0b9920db7b9496cd677ed3981154f6f15285c8bd4e334f",
)
# The Roboto release has no licence file, so it comes from the repository at the release's tag.
ROBOTO_LICENCE = "https://raw.githubusercontent.com/googlefonts/roboto-3-classic/v3.016/OFL.txt"

# Roboto supplies Latin letters, their marks, and the punctuation, digits and symbols Latin text uses. Format and
# bidi controls (U+200B–U+200F, U+2028–U+202F, U+2060–U+206F) stay with Noto, whose Arabic shaping expects them.
ROBOTO_RANGES = [
    (0x0020, 0x007E), (0x00A0, 0x024F), (0x02B0, 0x036F), (0x1E00, 0x1EFF),
    (0x2010, 0x2027), (0x2030, 0x205E), (0x20A0, 0x20CF), (0x2100, 0x2122),
]

WEIGHTS = {"Regular": ("Roboto-Regular.ttf", 400), "Medium": ("Roboto-Medium.ttf", 500)}
FAMILY = "Quran Interface"


def download(url, digest=None):
    data = urllib.request.urlopen(url).read()
    if digest and hashlib.sha256(data).hexdigest() != digest:
        sys.exit(f"Checksum mismatch for {url}")
    return data


def member(archive, suffix):
    names = [name for name in archive.namelist() if name.endswith(suffix) and "__MACOSX" not in name]
    if len(names) != 1:
        sys.exit(f"Expected one {suffix} in the archive, found {names}")
    return archive.read(names[0])


def latin_part(data, work):
    font = TTFont(io.BytesIO(data))
    options = subset.Options()
    options.layout_features = ["*"]
    options.name_IDs = ["*"]
    options.notdef_outline = True
    options.glyph_names = True
    subsetter = subset.Subsetter(options)
    subsetter.populate(unicodes=[c for start, end in ROBOTO_RANGES for c in range(start, end + 1)])
    subsetter.subset(font)
    # The merge needs one em size; Noto's is 1000 and Roboto's 2048.
    scale_upem(font, 1000)
    path = work / "latin.ttf"
    font.save(path)
    return path


def arabic_part(data, work):
    font = TTFont(io.BytesIO(data))
    # Noto's Latin and default-script lookups would replace Roboto's punctuation with Noto's. Arabic runs, including
    # the digits and punctuation inside them, are shaped as Arabic, so that script's lookups are all Noto needs.
    for table in ("GSUB", "GPOS"):
        scripts = font[table].table.ScriptList
        scripts.ScriptRecord = [record for record in scripts.ScriptRecord if record.ScriptTag == "arab"]
        scripts.ScriptCount = len(scripts.ScriptRecord)
    path = work / "arabic.ttf"
    font.save(path)
    return path


def build(roboto, noto, style, weight, out, work):
    noto_path = arabic_part(noto, work)
    merged = Merger().merge([str(latin_part(roboto, work)), str(noto_path)])
    arabic = TTFont(noto_path)
    # Noto's taller ascent and descent, so Arabic marks keep the room they have on Android.
    for table, fields in (("hhea", ("ascent", "descent", "lineGap")),
                          ("OS/2", ("sTypoAscender", "sTypoDescender", "sTypoLineGap", "usWinAscent", "usWinDescent"))):
        for field in fields:
            setattr(merged[table], field, getattr(arabic[table], field))
    merged["OS/2"].fsSelection |= 1 << 7
    merged["OS/2"].usWeightClass = weight
    merged["OS/2"].fsType = 0
    names = merged["name"]
    postscript = f"{FAMILY.replace(' ', '')}-{style}"
    for record_id, value in ((1, FAMILY), (2, "Regular"), (3, f"{postscript};merged"), (4, f"{FAMILY} {style}"),
                             (6, postscript), (16, FAMILY), (17, style)):
        names.setName(value, record_id, 3, 1, 0x409)
        names.setName(value, record_id, 1, 0, 0)
    names.setName(
        "Roboto (Copyright 2011 The Roboto Project Authors) and Noto Naskh Arabic UI (Copyright 2022 The Noto "
        "Project Authors), merged for the Quran app. Licensed under the SIL Open Font License 1.1.", 10, 3, 1, 0x409)
    merged.save(out / f"{postscript}.ttf")


def main():
    out = pathlib.Path(__file__).resolve().parent.parent / "fonts"
    out.mkdir(exist_ok=True)
    noto_zip = zipfile.ZipFile(io.BytesIO(download(*NOTO)))
    roboto_zip = zipfile.ZipFile(io.BytesIO(download(*ROBOTO)))
    noto = member(noto_zip, "unhinted/ttf/NotoNaskhArabicUI-Regular.ttf")
    with tempfile.TemporaryDirectory() as temporary:
        work = pathlib.Path(temporary)
        for style, (roboto_name, weight) in WEIGHTS.items():
            build(member(roboto_zip, f"android/static/{roboto_name}"), noto, style, weight, out, work)
    (out / "NotoNaskhArabicUI-OFL.txt").write_bytes(member(noto_zip, "OFL.txt"))
    (out / "Roboto-OFL.txt").write_bytes(download(ROBOTO_LICENCE))


if __name__ == "__main__":
    main()
