#!/usr/bin/env python3
"""Turn the app's character ring / small ring / chat programs into hosted catalog packs.

Usage: convert_characters.py [--ref GIT_REF] [--out items-folder] [--force]

The programs are taken from the app's sources at GIT_REF (default: the working tree), the way the app
builds them (SceneShaders.ring/ringSmall/chat), by compiling tools/DumpScenes.java with javac against
the Android jar. Each character listed in CHARACTERS becomes items/<Id>/ with main.zip (pack.json, ring.agsl,
ring_small.agsl, chatscene.agsl (stored, fixed dates, so the same text always
gives the same sha)) and item.json. Previews: render_character_preview.py (needs skia-python).

The programs move onto the shared shader contract:
  ring and small ring (the app draws them in a square of side 2 * (r + 1.7 * stroke) round the avatar,
  iInner = avatar edge, iOuter = r + stroke / 2):
      uC -> iResolution * 0.5, uW -> (iResolution.x - 2 iOuter) / 2.4, uR -> iOuter - uW / 2,
      uA -> iInner, uT -> mod(iTime, 24), uDark -> iDark
  chat: uRes -> iResolution, uT -> mod(iTime, 120), uDark -> iDark
"""
import argparse
import glob
import io
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(HERE)
APP = os.path.normpath(os.path.join(REPO, "..", ".."))
SEEKBAR = "app/src/main/java/ps/reso/instaeclipse/ui/seekbar"

# design id -> (catalog id, title, tags). Ids are fixed forever; the app has the same table
# (ui/cosmetics/CharacterPacks.java).
CHARACTERS = {
    3: ("CharAnime", "Anime", ["character", "cute"]),
    4: ("CharSnail", "Snail", ["character", "nature"]),
    5: ("CharCute", "Cute", ["character", "cute"]),
    6: ("CharGlass", "Liquid glass", ["character", "calm"]),
    7: ("CharArcade", "Arcade", ["character", "games"]),
    8: ("CharRocket", "Rocket", ["character", "space"]),
    10: ("CharAurora", "Aurora", ["character", "sky"]),
    11: ("CharHeartbeat", "Heartbeat", ["character", "love"]),
    12: ("CharComet", "Comet", ["character", "space"]),
    13: ("CharThread", "Needle and thread", ["character", "craft"]),
    14: ("CharWeb", "Web", ["character", "dark"]),
    15: ("CharOoze", "Black ooze", ["character", "dark"]),
    16: ("CharKatana", "Katana", ["character", "dark"]),
    18: ("CharStretch", "Stretchy label", ["character", "fun"]),
    19: ("CharCharge", "Charge", ["character", "energy"]),
    28: ("CharNinja", "Ninja", ["character", "dark"]),
    29: ("CharSeaFriend", "Sea friend", ["character", "water"]),
    38: ("VibeMicDrop", "Mic Drop", ["vibes", "music"]),
    39: ("VibeStormKeys", "Storm Keys", ["vibes", "music"]),
    40: ("VibeOrbit", "Orbit", ["vibes", "music"]),
    41: ("VibePaperPlane", "Paper Plane", ["vibes", "music"]),
    42: ("VibeLowrider", "Lowrider", ["vibes", "music"]),
    43: ("VibeCairoRock", "Cairo Rock", ["vibes", "music"]),
    44: ("VibeBlackRose", "Black Rose", ["vibes", "music"]),
    45: ("VibePhoenix", "Phoenix", ["vibes", "music"]),
}

RING_UNIFORMS = ("uniform float2 iResolution;\nuniform float iTime;\nuniform float iDark;\n"
                 "uniform float iInner;\nuniform float iOuter;\n")
CHAT_UNIFORMS = "uniform float2 iResolution;\nuniform float iTime;\nuniform float iDark;\n"
STROKE = "((iResolution.x - 2.0 * iOuter) / 2.4)"
RING_MAP = {
    "uC": "(iResolution * 0.5)",
    "uW": STROKE,
    "uR": "(iOuter - " + STROKE + " * 0.5)",
    "uA": "iInner",
    "uT": "mod(iTime, 24.0)",
    "uDark": "iDark",
}
CHAT_MAP = {"uRes": "iResolution", "uT": "mod(iTime, 120.0)", "uDark": "iDark"}
DECL = re.compile(r"^[ \t]*uniform\s+\w+\s+(\w+)\s*;[ \t]*\n", re.M)


def to_contract(text, mapping, header):
    names = set(DECL.findall(text))
    if names != set(mapping):
        raise ValueError(f"unexpected uniforms {sorted(names)}")
    text = DECL.sub("", text)
    text = re.sub(r"\b(" + "|".join(mapping) + r")\b", lambda m: mapping[m.group(1)], text)
    if re.search(r"\bu[A-Z]\w*\b", text) and re.search(r"\b(uC|uR|uW|uA|uT|uDark|uRes)\b", text):
        raise ValueError("an old uniform is left")
    return "// Eclipse Mods original. Shader contract v1.\n" + header + text.strip() + "\n"


def dump(ref):
    sdk = os.environ.get("ANDROID_HOME", "/opt/android-sdk")
    jars = sorted(glob.glob(os.path.join(sdk, "platforms", "android-3[3-9]", "android.jar")))
    if not jars:
        sys.exit("no android.jar (API 33+) under " + sdk)
    work = tempfile.mkdtemp(prefix="dumpscenes-")
    src = os.path.join(work, "src")
    if ref:
        os.makedirs(src)
        names = subprocess.check_output(["git", "-C", APP, "ls-tree", "--name-only", ref + ":" + SEEKBAR], text=True).split()
        for n in names:
            if n.endswith(".java"):
                with open(os.path.join(src, n), "wb") as f:
                    f.write(subprocess.check_output(["git", "-C", APP, "show", f"{ref}:{SEEKBAR}/{n}"]))
    else:
        src = os.path.join(APP, SEEKBAR)
    stub = os.path.join(work, "stub", "androidx", "annotation")
    os.makedirs(stub)
    with open(os.path.join(stub, "Nullable.java"), "w") as f:
        f.write("package androidx.annotation; public @interface Nullable {}\n")
    files = [os.path.join(HERE, "DumpScenes.java"), os.path.join(stub, "Nullable.java")]
    for pat in ("SceneShaders.java", "Scenes[A-F].java", "ScenesSmall*.java", "*Scene.java"):
        files += glob.glob(os.path.join(src, pat))
    out = os.path.join(work, "o")
    raw = os.path.join(work, "raw")
    os.makedirs(raw)
    subprocess.check_call(["javac", "-nowarn", "--release", "17", "-cp", jars[-1], "-d", out] + files,
                          stderr=subprocess.DEVNULL)
    subprocess.check_call(["java", "-cp", out + os.pathsep + jars[-1], "ps.reso.instaeclipse.ui.seekbar.DumpScenes", raw])
    return work, raw


def zip_bytes(entries):
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w", zipfile.ZIP_DEFLATED) as z:
        for name, data in entries:
            zi = zipfile.ZipInfo(name, date_time=(2026, 12, 23, 0, 0, 0))
            zi.compress_type = zipfile.ZIP_DEFLATED
            zi.external_attr = 0o644 << 16
            z.writestr(zi, data)
    return buf.getvalue()


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--ref", default="", help="git ref of the app sources (default: working tree)")
    ap.add_argument("--out", default=os.path.join(REPO, "items"))
    ap.add_argument("--force", action="store_true")
    a = ap.parse_args()
    work, raw = dump(a.ref)
    try:
        for style, (cid, title, tags) in sorted(CHARACTERS.items()):
            parts = {}
            for key, place, mapping, header in (("ring", "ring", RING_MAP, RING_UNIFORMS),
                                                ("small", "ring_small", RING_MAP, RING_UNIFORMS),
                                                ("chat", "chatscene", CHAT_MAP, CHAT_UNIFORMS)):
                p = os.path.join(raw, f"{style}-{key}.agsl")
                if not os.path.exists(p):
                    sys.exit(f"{style} has no {key} program at that ref")
                parts[place] = to_contract(open(p, encoding="utf-8").read(), mapping, header)
                if any(ord(ch) > 0x7e for ch in parts[place]):
                    parts[place] = "".join(ch for ch in parts[place] if ord(ch) <= 0x7e)
            folder = os.path.join(a.out, cid)
            if os.path.exists(folder) and not a.force:
                print(f"{cid}: exists, skipped (use --force)")
                continue
            os.makedirs(folder, exist_ok=True)
            pack = {"ring": "ring.agsl", "ring_small": "ring_small.agsl",
                    "chatscene": {"file": "chatscene.agsl", "fps": 20}}
            entries = [("pack.json", json.dumps(pack, indent=1).encode())]
            for place in ("ring", "ring_small", "chatscene"):
                entries.append((place + ".agsl", parts[place].encode("ascii")))
            with open(os.path.join(folder, "main.zip"), "wb") as f:
                f.write(zip_bytes(entries))
            meta = {
                "id": cid, "kind": "pack", "title": title, "author": "Eclipse Mods",
                "licence": "Eclipse Mods original", "tags": tags, "min_module": "1.0.0",
                "params": {}, "files": {"main": "main.zip", "preview": "preview.png"},
            }
            with open(os.path.join(folder, "item.json"), "w") as f:
                json.dump(meta, f, indent=2)
                f.write("\n")
            print(f"{cid}: ring {len(parts['ring'])} B, small {len(parts['ring_small'])} B, chat {len(parts['chatscene'])} B")
    finally:
        shutil.rmtree(work, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
