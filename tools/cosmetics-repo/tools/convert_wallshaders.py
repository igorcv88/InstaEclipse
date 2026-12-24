#!/usr/bin/env python3
"""Turn the built-in live chat wallpapers (WallShaders.java in the app) into catalog items.

Every key except "aurora" (which stays built in) becomes items/<Id>/ with main.agsl and item.json.
The shader text is LIB + the key's body, moved onto the shared contract:
  uRes -> iResolution, uTime -> iTime, uDark -> iDark, uTilt dropped (the app tilts the layer instead).

Previews are drawn by render_preview.py (needs skia-python), run it afterwards.

Usage: convert_wallshaders.py [--src path/to/WallShaders.java] [--out items-folder] [--force]
"""
import argparse
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(HERE)
DEFAULT_SRC = os.path.join(REPO, "..", "..", "app", "src", "main", "java", "ps", "reso", "instaeclipse",
                           "ui", "wallpaper", "WallShaders.java")

KEEP_BUILT_IN = {"aurora"}

# A few plain words per look (tags: ^[a-z0-9 -]{1,20}$, at most 8).
TAGS = {
    "liquid": ["calm", "colourful"],
    "starfield": ["space", "dark", "calm"],
    "rain": ["water", "calm"],
    "waves": ["water", "calm"],
    "bokeh": ["lights", "calm"],
    "nebula": ["space", "colourful"],
    "lava": ["warm", "retro"],
    "coderain": ["tech", "dark"],
    "snow": ["winter", "calm"],
    "fireflies": ["night", "nature"],
    "geodrift": ["shapes", "calm"],
    "silk": ["soft", "calm"],
    "caustics": ["water", "light"],
    "sunset": ["warm", "sky"],
    "sakura": ["nature", "spring"],
    "ink": ["water", "calm"],
    "topo": ["lines", "calm"],
    "dunes": ["warm", "desert"],
    "meteors": ["space", "night"],
    "bubbles": ["water", "fun"],
    "embers": ["warm", "fire"],
    "horizon": ["retro", "neon"],
    "northern": ["sky", "night"],
}


def text_blocks(java):
    """name -> value of every `static final String NAME = \"\"\"...\"\"\";` text block (Java 15 rules, no escapes used)."""
    out = {}
    for m in re.finditer(r'String\s+([A-Z_][A-Z0-9_]*)\s*=\s*"""[ \t]*\n(.*?)"""', java, re.S):
        name, raw = m.group(1), m.group(2)
        if "\\" in raw:
            raise SystemExit(f"{name}: escapes in the text block are not handled, convert it by hand")
        lines = raw.split("\n")
        # The last element is the indentation before the closing """ (it counts for the common indent).
        sig = [l for l in lines[:-1] if l.strip()] + [lines[-1]]
        indent = min(len(l) - len(l.lstrip(" ")) for l in sig)
        body = [l[indent:].rstrip() for l in lines[:-1]]
        out[name] = "\n".join(body) + "\n"
    return out


def string_array(java, name):
    m = re.search(r"String\[\]\s+" + name + r"\s*=\s*\{(.*?)\};", java, re.S)
    if not m:
        raise SystemExit(f"{name} not found")
    return re.findall(r'"([^"]*)"', m.group(1))


def ident_array(java, name):
    m = re.search(r"String\[\]\s+" + name + r"\s*=\s*\{(.*?)\};", java, re.S)
    if not m:
        raise SystemExit(f"{name} not found")
    return re.findall(r"[A-Z_][A-Z0-9_]*", m.group(1))


def to_contract(src):
    src = re.sub(r"^[ \t]*uniform\s+float2\s+uTilt\s*;[ \t]*\n", "", src, flags=re.M)
    # uTilt.x / uTilt.y are 0.0; any other use is a zero vector.
    src = re.sub(r"\buTilt\.[xy]\b", "0.0", src)
    src = re.sub(r"\buTilt\b", "float2(0.0)", src)
    for old, new in (("uRes", "iResolution"), ("uTime", "iTime"), ("uDark", "iDark")):
        src = re.sub(r"\b" + old + r"\b", new, src)
    return src


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--src", default=DEFAULT_SRC, help="WallShaders.java")
    ap.add_argument("--out", default=os.path.join(REPO, "items"), help="items folder")
    ap.add_argument("--force", action="store_true", help="overwrite item.json too (main.agsl is always rewritten)")
    a = ap.parse_args()

    java = open(a.src, encoding="utf-8").read()
    keys = string_array(java, "KEYS")
    names = string_array(java, "EN_NAMES")
    src_names = ident_array(java, "SRC")
    blocks = text_blocks(java)
    if not (len(keys) == len(names) == len(src_names)):
        raise SystemExit("KEYS, EN_NAMES and SRC differ in length")
    lib = blocks["LIB"]
    made = 0
    for key, title, sname in zip(keys, names, src_names):
        if key in KEEP_BUILT_IN:
            continue
        item_id = key[:1].upper() + key[1:]
        folder = os.path.join(a.out, item_id)
        os.makedirs(folder, exist_ok=True)
        text = f"// {title} by Eclipse Mods (Eclipse Mods original)\n" + to_contract(lib + blocks[sname])
        for bad in ("uRes", "uTime", "uDark", "uTilt"):
            if re.search(r"\b" + bad + r"\b", text):
                raise SystemExit(f"{item_id}: {bad} left over")
        with open(os.path.join(folder, "main.agsl"), "w", encoding="ascii", newline="\n") as f:
            f.write(text)
        meta_path = os.path.join(folder, "item.json")
        if a.force or not os.path.exists(meta_path):
            meta = {
                "id": item_id,
                "kind": "wallpaper.live",
                "title": title,
                "author": "Eclipse Mods",
                "licence": "Eclipse Mods original",
                "tags": TAGS.get(key, ["calm"]),
                "min_module": "1.0.0",
                "params": {"fps": 20, "uniforms": {}},
                "files": {"main": "main.agsl", "preview": "preview.png"},
            }
            with open(meta_path, "w", encoding="utf-8", newline="\n") as f:
                json.dump(meta, f, indent=2, ensure_ascii=False)
                f.write("\n")
        made += 1
        print(f"{item_id}: {len(text.encode())} bytes")
    print(f"{made} items written to {a.out}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
