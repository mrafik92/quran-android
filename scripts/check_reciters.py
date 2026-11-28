"""Check that EveryAyah serves the first and last ayah of every surah for each reciter in Recitation.kt."""
import re
import sys
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parents[1]
source = (ROOT / "app/src/main/java/io/github/mrafik92/quran/Recitation.kt").read_text()
directories = re.findall(r'^\s+[A-Z_]+\(R\.string\.reciter_\w+, R\.string\.reciter_\w+, "([^"]+)"\)', source, re.M)
assert directories, "No reciters found in Recitation.kt"
surahs = ElementTree.parse(ROOT / "app/src/main/assets/quran-data.xml").findall("./suras/sura")
ayat = [(int(s.attrib["index"]), ayah) for s in surahs for ayah in sorted({1, int(s.attrib["ayas"])})]


def status(url):
    request = urllib.request.Request(url, method="HEAD", headers={"User-Agent": "quran-android-check"})
    for _ in range(3):
        try:
            with urllib.request.urlopen(request, timeout=20) as response:
                return response.status
        except urllib.error.HTTPError as error:
            return error.code
        except OSError:
            continue
    return 0


failed = 0
with ThreadPoolExecutor(8) as pool:
    for directory in directories:
        urls = [f"https://everyayah.com/data/{directory}/{surah:03d}{ayah:03d}.mp3" for surah, ayah in ayat]
        missing = [url for url, code in zip(urls, pool.map(status, urls)) if code != 200]
        failed += len(missing)
        print(f"{directory}: {len(urls) - len(missing)}/{len(urls)}", *missing[:5], sep="\n  " if missing else "")
sys.exit(1 if failed else 0)
