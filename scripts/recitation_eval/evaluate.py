#!/usr/bin/env python3
"""Measures recitation from memory on recordings of ordinary reciters, with the app's own recognizer and tracker.

    evaluate.py prepare            download the recordings and cut them into clips and sessions
    evaluate.py clips [set]        one clip at a time: words revealed, false flags, and mistakes caught
    evaluate.py pairs [--noise N]  a reciter saying one ayah while its near twin is expected
    evaluate.py live [--noise N]   whole sessions through the listener's pieces and previews
    evaluate.py perfect FILE       the whole Quran in standard spelling, which must reveal every word and flag none

README.md explains each measure and how to build the recognizer this drives.
"""
import argparse, collections, glob, hashlib, io, json, os, random, re, subprocess, sys, urllib.request
from pathlib import Path
import numpy as np

HERE = Path(__file__).resolve().parent
REPO = HERE.parent.parent
DATA = Path(os.environ.get("RECITATION_EVAL_DATA", HERE / "data"))
MODELS = REPO / "app/src/main/assets/recitation-local"
RATE, FRAME = 16000, 512
RECITERS = ["Alafasy_128kbps", "Husary_128kbps", "Ghamadi_40kbps"]

# RecitationListener.kt's constants, in frames and seconds.
STARTS, CONTINUES = 0.5, 0.35
PRE_ROLL, TRAIL = 10, 7
END_PAUSE, LONG_PAUSE, MIN_PIECE, MAX_PIECE, MIN_SPEECH, PREVIEW_EVERY, MIN_PREVIEW = 0.6, 1.0, 4.0, 24.0, 0.4, 0.5, 0.6
SECONDS = FRAME / RATE

# ---- The Quran's words and their skeletons. This must agree with recitationSkeleton in RecitationMatcher.kt, which
# `perfect` checks through the tracker. It is used here only to choose mistakes and to align the datasets' labels.

HARAKAT, PAUSES = "ً-ٟ", "ۖ-ۭ"
SAD_AS_SIN = re.compile("ص(?=[ً-ْ]*ۜ)")
MEDIAL_MAQSURA = re.compile(f"ى(?=[{HARAKAT}]*ٰ[{HARAKAT}{PAUSES}]*[^\\W\\d_])")
MARKS = re.compile("[ً-ٰٟۖ-ۭـ​-‏  ]")
WAW_FOR_LONG_A = re.compile("وٰ")
FINAL_HAMZA_ON_WAW = re.compile(f"ؤ[{HARAKAT}{PAUSES}]*ا?[{HARAKAT}{PAUSES}]*$")
HAMZA_ON_WAW_BEFORE_YA = re.compile(f"ؤ(?=[{HARAKAT}]*ي)")
DOUBLED_LAM = re.compile(f"^([وفب]?[ً-ْ]*[اٱ]ل[ً-ْ]*)ل(?![{HARAKAT}]*ه)")
UNWRITTEN_YA = re.compile(f"[يى]۟|(?<=[أءئ]َ)ى[ٰ{PAUSES}]*$")


def skeleton(word):
    word = SAD_AS_SIN.sub("س", word)
    for pattern in (WAW_FOR_LONG_A, UNWRITTEN_YA, FINAL_HAMZA_ON_WAW, HAMZA_ON_WAW_BEFORE_YA):
        word = pattern.sub("", word)
    word = DOUBLED_LAM.sub(r"\1", word).replace("ۧ", "ي").replace("ۨ", "ن")
    letters = []
    for letter in MARKS.sub("", MEDIAL_MAQSURA.sub("", word)):
        if letter in "ٱأإآٲٳاءئ":
            continue
        letters.append({"ى": "ي", "ی": "ي", "ؤ": "و", "ة": "ه"}.get(letter, letter if letter.isalpha() else ""))
    return "".join(letters).replace("وو", "و").replace("يي", "ي")


def tanzil():
    """Each ayah's words, without pause marks and without the basmala Tanzil prepends to a surah's first ayah."""
    verses = {}
    for line in open(REPO / "app/src/main/assets/quran-uthmani.txt", encoding="utf-8"):
        parts = line.rstrip("\n").split("|")
        if len(parts) == 3 and parts[0].isdigit():
            words = [word for word in parts[2].split(" ") if skeleton(word)]
            if parts[1] == "1" and parts[0] not in ("1", "9"):
                words = words[4:]
            verses[(int(parts[0]), int(parts[1]))] = words
    return verses


def expected_from(verses, surah, ayah, first=1, limit=None):
    """The words from a place to the end of its surah as (reference, word), which is what the app expects."""
    words = []
    while (surah, ayah) in verses and (limit is None or len(words) < limit):
        words += [(f"{surah}:{ayah}:{i}", word) for i, word in enumerate(verses[(surah, ayah)], 1) if i >= first]
        ayah, first = ayah + 1, 1
    return words


def edit_distance(a, b):
    row = list(range(len(b) + 1))
    for i in range(1, len(a) + 1):
        previous, row[0] = row[:], i
        for j in range(1, len(b) + 1):
            row[j] = min(previous[j - 1] + (a[i - 1] != b[j - 1]), previous[j] + 1, row[j - 1] + 1)
    return row[len(b)]


# ---- The app's recognizer and tracker, each a process answering one line at a time.

class Process:
    def __init__(self, command, **options):
        self.process = subprocess.Popen(command, stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True, errors="replace", **options)

    def ask(self, *parts):
        self.process.stdin.write("\t".join(str(part) for part in parts) + "\n")
        self.process.stdin.flush()
        return self.process.stdout.readline().rstrip("\n")

    def close(self):
        self.process.stdin.close()
        self.process.wait()


class Recognizer(Process):
    def __init__(self, model):
        binary = HERE / "build/recognize"
        if not binary.exists():
            sys.exit("Build the recognizer first: see README.md")
        super().__init__([binary, model, MODELS / "ggml-silero-v6.2.0.bin"])

    def speech(self, path):
        return [float(p) for p in self.ask("vad", path).split()]

    def hear(self, path, start=0, end=10**9, guide="0\t", finished=True):
        took, _, words = self.ask("hear" if finished else "preview", path, start, end, guide).partition("\t")
        return float(took), words.strip()


class Tracker(Process):
    def __init__(self):
        java_home = os.environ.get("JAVA_HOME")
        if not java_home:
            sys.exit("Set JAVA_HOME and ANDROID_HOME as AGENTS.md describes")
        build = subprocess.run(["./gradlew", "-q", ":app:compileDebugUnitTestKotlin"], cwd=REPO, capture_output=True, text=True)
        if build.returncode:
            sys.exit(build.stdout + build.stderr)
        stdlib = glob.glob(os.path.expanduser("~/.gradle/caches/modules-2/**/kotlin-stdlib-2*.jar"), recursive=True)
        classes = REPO / "app/build/tmp/kotlin-classes"
        shared = REPO / "shared/build/tmp/kotlin-classes"
        classpath = f"{classes}/debugUnitTest:{classes}/debug:{shared}/debug:{sorted(stdlib)[-1]}"
        super().__init__([f"{java_home}/bin/java", "-cp", classpath, "io.github.mrafik92.quran.RecitationReplay"], cwd=REPO / "app")

    def begin(self, expected):
        self.ask("session")
        for reference, word in expected:
            self.ask("expect", reference, word)

    def decisions(self, paused, words):
        """What a finished piece decided, as {reference: recited|missed|wrong}."""
        return {event.split(":", 1)[1]: event.split(":", 1)[0] for event in self.ask("piece", int(paused), words).split()}


# ---- Sound

def load(path):
    return np.fromfile(path, dtype="float32")


def degraded(path, decibels):
    """The recording as a phone hears it in a busy, echoing room: reverberant, band-limited and quiet, with other
    reciters and hiss [decibels] below the voice."""
    if decibels is None:
        return path
    out = DATA / "noisy" / f"{decibels:g}-{path.name}"
    if out.exists():
        return out
    from scipy.signal import butter, fftconvolve, sosfilt
    out.parent.mkdir(exist_ok=True)
    seed = int(hashlib.md5(path.name.encode()).hexdigest(), 16) % 2**31
    chance, pick = np.random.default_rng(seed), random.Random(seed)
    voice = load(path)
    time = np.arange(int(0.45 * RATE)) / RATE
    echo = chance.standard_normal(len(time)) * np.exp(-6.9 * time / 0.45)
    echo[0] = 4.0
    sound = fftconvolve(voice, echo / np.abs(echo).sum() * 4)[:len(voice)]
    noise = chance.standard_normal(len(voice)) * 0.3
    others = sorted((DATA / "everyayah").glob("*.f32"))
    for _ in range(3):
        other = np.resize(load(pick.choice(others)), len(voice))
        noise += other / (np.sqrt((other ** 2).mean()) + 1e-9)
    noise *= np.sqrt((sound ** 2).mean() / 10 ** (decibels / 10) / (noise ** 2).mean())
    sound = sosfilt(butter(4, [150, 6000], "bandpass", fs=RATE, output="sos"), sound + noise)
    (sound * 0.05 / (np.sqrt((sound ** 2).mean()) + 1e-9)).astype("float32").tofile(out)
    return out


# ---- prepare

def prepare(_):
    """Downloads the recordings, which stay out of git, and writes 16 kHz clips with the words each should hold."""
    import pyarrow.parquet as parquet
    import soundfile
    from huggingface_hub import snapshot_download
    from scipy.signal import resample_poly

    verses = tanzil()
    (DATA / "clips").mkdir(parents=True, exist_ok=True)
    aligned = set((HERE / "aligned-clips.txt").read_text().split())

    def save(name, sound, rate):
        sound = sound.mean(1) if sound.ndim > 1 else sound
        if rate != RATE:
            sound = resample_poly(sound, RATE, rate)
        sound.astype("float32").tofile(DATA / "clips" / f"{name}.f32")
        return len(sound) / RATE

    clips = []
    # Reciters of the last juz, checked word by word. A clip may hold part of an ayah.
    source = Path(snapshot_download("sobolev210/quran-recitation-errors", repo_type="dataset", local_dir=DATA / "download/errors"))
    for line in open(source / "metadata.jsonl", encoding="utf-8"):
        row = json.loads(line)
        name = "sob-" + row["recording_id"][:8] + "-" + Path(row["file_name"]).stem
        if row["riwayah"] != "Hafs" or row["errors"] or name not in aligned:
            continue
        key = (int(row["surah"]), int(row["ayah"]))
        said = [skeleton(word) for word in row["text"].replace("﻿", "").split()]
        whole = [skeleton(word) for word in verses[key]]
        first = next(i for i in range(len(whole)) if whole[i:i + len(said)] == said)
        seconds = save(name, *soundfile.read(source / row["file_name"], dtype="float32"))
        order = int(re.search(r"chunk(\d+)", name).group(1))
        clips.append(dict(id=name, set="arabic", reciter=row["recording_id"], order=order, surah=key[0], ayah=key[1], first=first + 1, count=len(said), seconds=seconds))
    # Reciters who are not Arabic speakers, judged correct by annotators.
    source = Path(snapshot_download("RetaSy/quranic_audio_dataset", repo_type="dataset", local_dir=DATA / "download/learners"))
    ayat = {" ".join(skeleton(word) for word in words): key for key, words in verses.items()}
    for file in sorted(source.glob("data/*.parquet")):
        for row in parquet.read_table(file).to_pylist():
            name = "ret-" + row["audio"]["path"][:13]
            key = ayat.get(" ".join(filter(None, (skeleton(word) for word in row["Aya"].split()))))
            if row["final_label"] != "correct" or key is None or name not in aligned:
                continue
            seconds = save(name, *soundfile.read(io.BytesIO(row["audio"]["bytes"]), dtype="float32"))
            clips.append(dict(id=name, set="learners", reciter=row["reciter_id"], order=0, surah=key[0], ayah=key[1], first=1, count=len(verses[key]), seconds=seconds))
    json.dump(clips, open(DATA / "clips.json", "w"))

    # Each Arabic reciter's consecutive clips joined into a session, with a pause between them.
    (DATA / "sessions").mkdir(exist_ok=True)
    sessions, run = [], []

    def finish():
        if len(run) >= 3:
            chance = np.random.default_rng(len(sessions))
            quiet = lambda seconds: chance.standard_normal(int(RATE * seconds)).astype("float32") * 0.0005
            sound, marks = [quiet(0.5)], []
            for clip in run:
                sound.append(load(DATA / "clips" / f"{clip['id']}.f32"))
                marks.append(dict(clip, end=sum(len(part) for part in sound) / RATE))
                sound.append(quiet(chance.uniform(0.5, 1.6)))
            # The reciter stops, so the last piece ends.
            np.concatenate(sound + [quiet(2.5)]).tofile(DATA / "sessions" / f"session-{len(sessions):02d}.f32")
            sessions.append(dict(id=f"session-{len(sessions):02d}", clips=marks))
        run.clear()

    for clip in sorted((c for c in clips if c["set"] == "arabic"), key=lambda c: (c["reciter"], c["order"])):
        last = run[-1] if run else None
        follows = last and clip["reciter"] == last["reciter"] and clip["order"] == last["order"] + 1 and (clip["surah"], clip["ayah"], clip["first"]) in (
            (last["surah"], last["ayah"] + 1, 1), (last["surah"], last["ayah"], last["first"] + last["count"]))
        if not follows:
            finish()
        run.append(clip)
    finish()
    json.dump(sessions, open(DATA / "sessions.json", "w"))

    # Ayat that differ from another in one word, recited by three reciters of EveryAyah.
    twins = collections.defaultdict(list)
    for key, words in verses.items():
        skeletons = [skeleton(word) for word in words]
        if 5 <= len(skeletons) <= 16 and key[1] != 1:
            for i in range(len(skeletons)):
                twins[(tuple(skeletons[:i]), tuple(skeletons[i + 1:]))].append((key, i, skeletons[i]))
    pairs = [dict(expect=a, said=b, index=i) for group in twins.values() for a, i, x in group for b, _, y in group if a != b and x != y]
    random.Random(7).shuffle(pairs)
    pairs = pairs[:100]
    json.dump(pairs, open(DATA / "pairs.json", "w"))
    (DATA / "everyayah").mkdir(exist_ok=True)
    for reciter in RECITERS:
        for surah, ayah in sorted({tuple(pair["said"]) for pair in pairs}):
            out = DATA / "everyayah" / f"{reciter}-{surah:03d}{ayah:03d}.f32"
            if not out.exists():
                request = urllib.request.Request(f"https://everyayah.com/data/{reciter}/{surah:03d}{ayah:03d}.mp3", headers={"User-Agent": "curl/8"})
                mp3 = urllib.request.urlopen(request, timeout=60).read()
                subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", "-", "-ac", "1", "-ar", str(RATE), "-f", "f32le", out], input=mp3, check=True)
    print(len(clips), "clips,", len(sessions), "sessions,", len(pairs), "pairs of similar ayat")


# ---- Mistakes, made by changing what is expected while the reciter says the right words

class Mistakes:
    def __init__(self, verses):
        self.words = {}
        for key in sorted(verses):
            for word in verses[key]:
                self.words.setdefault(skeleton(word), word)
        self.skeletons = sorted(self.words)

    def near(self, word, chance):
        """Another word of the Quran one letter from [word], such as تعلمون for يعلمون, or None."""
        target = skeleton(word)
        close = [other for other in self.skeletons if len(other) == len(target) and sum(a != b for a, b in zip(other, target)) == 1]
        return self.words[chance.choice(close)] if close else None

    def far(self, word, chance):
        target = skeleton(word)
        while True:
            other = chance.choice(self.skeletons)
            if abs(len(other) - len(target)) <= 1 and edit_distance(other, target) >= max(2, len(target) - 1):
                return self.words[other]


class Tally:
    """Counts of words revealed and flagged, and of mistakes caught, by kind of test."""
    def __init__(self):
        self.counts = collections.defaultdict(collections.Counter)

    def add(self, kind, expected, spoken, target, decided):
        count = self.counts[kind]
        count["tests"] += 1
        for reference, _ in expected[:spoken]:
            if reference == target:
                count["caught"] += decided.get(reference) in ("wrong", "missed")
                count["passed"] += decided.get(reference) == "recited"
            else:
                count["words"] += 1
                count["revealed"] += reference in decided
                count["flags"] += decided.get(reference) in ("wrong", "missed")

    def report(self, title):
        print(title)
        for kind, count in self.counts.items():
            line = f"  {kind:8s} {count['tests']:4d} tests  revealed {100 * count['revealed'] / count['words']:5.1f}% of words  " \
                   f"false flags {count['flags']:3d} ({1000 * count['flags'] / count['words']:4.1f} in 1000 words)"
            if kind != "correct":
                line += f"  mistakes caught {100 * count['caught'] / count['tests']:5.1f}%, passed as recited {100 * count['passed'] / count['tests']:5.1f}%"
            print(line)


def guide_for(expected):
    return "0\t" + ",".join(skeleton(word) for _, word in expected[:100])


# ---- clips

def clips(arguments):
    """Each clip alone as one piece of speech: as recited, then with one expected word changed to a word a letter
    away (near) or to an unrelated word (far), and with an extra expected word the reciter never says (skip)."""
    verses = tanzil()
    mistakes, recognizer, tracker, tally = Mistakes(verses), Recognizer(arguments.model), Tracker(), Tally()
    took = []
    for clip in json.load(open(DATA / "clips.json")):
        if clip["set"] != arguments.set:
            continue
        chance = random.Random(clip["id"])
        path = degraded(DATA / "clips" / f"{clip['id']}.f32", arguments.noise)
        right = expected_from(verses, clip["surah"], clip["ayah"], clip["first"], clip["count"] + 30)
        at = chance.randrange(clip["count"])
        tests = [("correct", right, None)]
        near = mistakes.near(right[at][1], chance)
        if near:
            tests.append(("near", right[:at] + [(right[at][0], near)] + right[at + 1:], right[at][0]))
        tests.append(("far", right[:at] + [(right[at][0], mistakes.far(right[at][1], chance))] + right[at + 1:], right[at][0]))
        if clip["count"] >= 3:
            at = chance.randrange(1, clip["count"])
            tests.append(("skip", right[:at] + [("0:0:1", mistakes.far(right[at][1], chance))] + right[at:], "0:0:1"))
        for kind, expected, target in tests:
            time, words = recognizer.hear(path, guide=guide_for(expected))
            took.append(time)
            tracker.begin(expected)
            tally.add(kind, expected, clip["count"] + (kind == "skip"), target, tracker.decisions(True, words))
    tally.report(f"clips of {arguments.set} reciters" + (f", noise {arguments.noise:g} dB below the voice" if arguments.noise is not None else ""))
    print(f"  recognition took {sum(took) / len(took):.0f} ms a clip")


# ---- pairs

def pairs(arguments):
    """A reciter says an ayah while a near twin of it is expected, so the one differing word is a slip. `correct` is
    the same recording with its own ayah expected."""
    verses = tanzil()
    recognizer, tracker, tally = Recognizer(arguments.model), Tracker(), Tally()
    for pair in json.load(open(DATA / "pairs.json")):
        said, expect = tuple(pair["said"]), tuple(pair["expect"])
        for reciter in RECITERS:
            path = degraded(DATA / "everyayah" / f"{reciter}-{said[0]:03d}{said[1]:03d}.f32", arguments.noise)
            own = expected_from(verses, *said, limit=len(verses[said]) + 30)
            twin = expected_from(verses, *expect, limit=len(verses[expect]) + 30)
            for kind, expected, target in (("correct", own, None), ("slip", twin, twin[pair["index"]][0])):
                _, words = recognizer.hear(path, guide=guide_for(expected))
                tracker.begin(expected)
                tally.add(kind, expected, len(verses[said]), target, tracker.decisions(True, words))
    tally.report("similar ayat" + (f", noise {arguments.noise:g} dB below the voice" if arguments.noise is not None else ""))


# ---- live

def pieces(speech, sound):
    """RecitationListener.capture: yields (preview|piece, first frame, end frame, paused, frame it was sent at)."""
    frames = min(len(speech), len(sound) // FRAME)
    level = np.sqrt((sound[:frames * FRAME].reshape(frames, FRAME) ** 2).mean(1))
    piece, pre_roll, detected = None, collections.deque(maxlen=PRE_ROLL), False
    quiet = spoken = since = 0
    for i in range(frames):
        detected = speech[i] >= (CONTINUES if detected else STARTS)
        if piece is None:
            pre_roll.append(i)
            if detected:
                piece, quiet, spoken, since = pre_roll[0], 0, 1, 0
                pre_roll.clear()
            continue
        quiet, spoken = (0, spoken + 1) if detected else (quiet + 1, spoken)
        length, pause = (i - piece + 1) * SECONDS, quiet * SECONDS
        if (pause >= END_PAUSE and length >= MIN_PIECE) or pause >= LONG_PAUSE:
            if spoken * SECONDS >= MIN_SPEECH:
                yield "piece", piece, min(i + 1, i + 1 - quiet + TRAIL), True, i
            piece = None
        elif length >= MAX_PIECE:
            cut = min(range(i + 1 - int(3 / SECONDS), i + 1), key=lambda frame: level[frame])
            yield "piece", piece, cut + 1, False, i
            piece, spoken, since = cut + 1, i - cut, 0
        else:
            since += 1
            if since * SECONDS >= PREVIEW_EVERY and length >= MIN_PREVIEW:
                since = 0
                yield "preview", piece, i + 1, False, i


def live(arguments):
    """Whole sessions as the app hears them: cut into pieces at pauses, previewed twice a second, and followed by the
    tracker, which guides the recognizer. With --mistakes, one expected word of each ayah is changed."""
    verses = tanzil()
    mistakes, recognizer, tracker = Mistakes(verses), Recognizer(arguments.model), Tracker()
    count, took, audio = collections.Counter(), [], 0.0
    for session in json.load(open(DATA / "sessions.json")):
        path = degraded(DATA / "sessions" / f"{session['id']}.f32", arguments.noise)
        sound = load(path)
        first = session["clips"][0]
        expected = expected_from(verses, first["surah"], first["ayah"], first["first"])
        ends = [clip["end"] for clip in session["clips"] for _ in range(clip["count"])]
        changed, chance, at = {}, random.Random(session["id"]), 0
        for clip in session["clips"] if arguments.mistakes else []:
            i = at + chance.randrange(clip["count"])
            at += clip["count"]
            near = mistakes.near(expected[i][1], chance) if chance.random() < 0.5 else None
            changed[expected[i][0]] = "near" if near else "far"
            expected[i] = (expected[i][0], near or mistakes.far(expected[i][1], chance))
        tracker.begin(expected)
        shown, flagged = {}, set()
        for kind, start, end, paused, sent in pieces(recognizer.speech(path), sound):
            time, words = recognizer.hear(path, start * FRAME, end * FRAME, tracker.ask("guide"), kind == "piece")
            took.append(time)
            when = (sent + 1) * SECONDS
            if kind == "preview":
                for reference in tracker.ask("preview", words).split():
                    shown.setdefault(reference, when)
            else:
                for reference, decision in tracker.decisions(paused, words).items():
                    shown.setdefault(reference, when)
                    if decision != "recited":
                        flagged.add(reference)
        for (reference, _), end in zip(expected, ends):
            if reference in changed:
                count[changed[reference]] += 1
                count[changed[reference] + " caught"] += reference in flagged
                count[changed[reference] + " passed"] += reference in shown and reference not in flagged
                continue
            count["words"] += 1
            count["revealed"] += reference in shown
            count["flags"] += reference in flagged
            count["prompt"] += reference in shown and shown[reference] <= end + 1
        audio += len(sound) / RATE
    print("live sessions" + (f", noise {arguments.noise:g} dB below the voice" if arguments.noise is not None else ""))
    print(f"  revealed {100 * count['revealed'] / count['words']:.1f}% of {count['words']} words, {100 * count['prompt'] / count['words']:.1f}% within a second of their ayah ending")
    print(f"  false flags {count['flags']} ({1000 * count['flags'] / count['words']:.1f} in 1000 words)")
    for kind in ("near", "far"):
        if count[kind]:
            print(f"  {kind} mistakes caught {100 * count[kind + ' caught'] / count[kind]:.0f}%, passed as recited {100 * count[kind + ' passed'] / count[kind]:.0f}% of {count[kind]}")
    print(f"  recognition took {100 * sum(took) / 1000 / audio:.0f}% of the audio's length, and at most {max(took):.0f} ms for a piece or preview")


# ---- perfect

def perfect(arguments):
    """FILE has a line for each ayah, `surah:ayah<TAB>text`, in the standard spelling the recognizer writes."""
    verses, tracker, count = tanzil(), Tracker(), collections.Counter()
    standard = {}
    for line in open(arguments.file, encoding="utf-8"):
        key, text = line.rstrip("\n").split("\t")
        standard[tuple(int(part) for part in key.split(":"))] = text
    for surah in range(1, 115):
        tracker.begin(expected_from(verses, surah, 1))
        for key in sorted(k for k in verses if k[0] == surah):
            decided = tracker.decisions(True, " ".join(f"{word}|1" for word in standard[key].split()))
            count.update(decided.values())
            for reference, decision in decided.items():
                if decision != "recited":
                    print(" ", decision, reference)
    print(sum(len(words) for words in verses.values()), "words:", dict(count))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest="command", required=True)
    options = {"prepare": prepare, "clips": clips, "pairs": pairs, "live": live, "perfect": perfect}
    for name, run in options.items():
        command = commands.add_parser(name)
        command.set_defaults(run=run)
        if name in ("clips", "pairs", "live"):
            command.add_argument("--model", default=MODELS / "ggml-base-ar-quran-q8_0.bin")
            command.add_argument("--noise", type=float, help="decibels of noise below the voice, such as 15")
    commands.choices["clips"].add_argument("set", nargs="?", default="arabic", choices=["arabic", "learners"])
    commands.choices["live"].add_argument("--mistakes", action="store_true")
    commands.choices["perfect"].add_argument("file")
    arguments = parser.parse_args()
    arguments.run(arguments)
