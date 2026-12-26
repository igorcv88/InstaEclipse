#!/usr/bin/env python3
"""Turn an item's preview into a small WebP still for the Get more list.

Usage: small_still.py items/<Id> [...]      (or --all)

Reads files.preview (the PNG that render_preview.py or render_character_preview.py drew), writes
preview.webp next to it at the same size (270x480 for scenes and wallpapers), with the best WebP
quality that stays at or under 15 KB (never below quality 40), points files.preview at it and removes
the PNG. Published previews are never deleted from the bucket, so older app builds that still list
the PNG keep working. Run publish.py afterwards; the catalog format does not change.

Needs Pillow with WebP, for example the skia venv used for the render tools.
"""
import argparse
import io
import json
import os
import sys

try:
    from PIL import Image
except ImportError:
    sys.exit("Pillow is needed: run this with a Python that has it (pip install pillow)")

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(HERE)
TARGET = 15 * 1024
MIN_Q = 40


def still(data, target=TARGET):
    """WebP bytes of the image in data: the highest quality (90 down to MIN_Q) at or under target."""
    im = Image.open(io.BytesIO(data))
    im.load()
    im = im.convert("RGBA" if im.mode in ("RGBA", "LA", "P") else "RGB")
    if im.mode == "RGBA" and im.getextrema()[3][0] == 255:
        im = im.convert("RGB")      # fully opaque: no alpha plane to store
    best = None
    for q in range(90, MIN_Q - 1, -5):
        buf = io.BytesIO()
        im.save(buf, "WEBP", quality=q, method=6)
        best = buf.getvalue()
        if len(best) <= target:
            break
    return best


def convert(folder):
    meta_path = os.path.join(folder, "item.json")
    with open(meta_path, encoding="utf-8") as f:
        meta = json.load(f)
    name = meta.get("files", {}).get("preview")
    if not name:
        raise RuntimeError("no files.preview")
    if name.endswith(".webp") and os.path.getsize(os.path.join(folder, name)) <= TARGET:
        return name, os.path.getsize(os.path.join(folder, name)), False
    src = os.path.join(folder, name)
    with open(src, "rb") as f:
        data = still(f.read())
    out = os.path.join(folder, "preview.webp")
    with open(out, "wb") as f:
        f.write(data)
    meta["files"]["preview"] = "preview.webp"
    with open(meta_path, "w", encoding="utf-8") as f:
        json.dump(meta, f, indent=2, ensure_ascii=False)
        f.write("\n")
    if os.path.abspath(src) != os.path.abspath(out):
        os.remove(src)
    return "preview.webp", len(data), True


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("items", nargs="*", help="item folders")
    ap.add_argument("--all", action="store_true", help="every folder under items/")
    a = ap.parse_args()
    folders = list(a.items)
    if a.all:
        root = os.path.join(REPO, "items")
        folders += [os.path.join(root, d) for d in sorted(os.listdir(root))
                    if os.path.isfile(os.path.join(root, d, "item.json"))]
    if not folders:
        ap.error("name item folders or use --all")
    bad = 0
    for folder in folders:
        n = os.path.basename(os.path.normpath(folder))
        try:
            name, size, changed = convert(folder)
            print(f"{n}: {name} {size / 1024:.1f} KB{'' if changed else ' (already small)'}")
        except Exception as e:
            bad += 1
            print(f"{n}: FAILED {e}")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
