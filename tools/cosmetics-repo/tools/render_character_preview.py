#!/usr/bin/env python3
"""Draw the preview of character packs (convert_characters.py) on the CPU with skia-python.

Usage: render_character_preview.py items/<Id> [...]     (or --all: every pack folder)

The preview is the pack's chat scene (270x480, dark) with its ring round a grey avatar in the
middle, the way the character looks in Instagram. Written to files.preview (PNG, under 512 KB).
"""
import argparse
import json
import os
import sys
import zipfile

try:
    import skia
except ImportError:
    sys.exit("skia-python is needed (pip install skia-python)")

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(HERE)
sys.path.insert(0, HERE)
from render_preview import shrink, PREVIEW_MAX  # noqa: E402

W, H = 270, 480


def shader(text, vals):
    e = skia.RuntimeEffect.MakeForShader(text)
    b = skia.RuntimeShaderBuilder(e)
    names = {u.name for u in e.uniforms()}
    for k, v in vals.items():
        if k in names:
            b.setUniform(k, v)
    return b.makeShader()


def render(folder, dark=True):
    meta = json.load(open(os.path.join(folder, "item.json"), encoding="utf-8"))
    z = zipfile.ZipFile(os.path.join(folder, meta["files"]["main"]))
    pack = json.loads(z.read("pack.json"))

    def part(k):
        v = pack.get(k)
        return z.read(v if isinstance(v, str) else v["file"]).decode("ascii") if v else None

    d = 1.0 if dark else 0.0
    surf = skia.Surface(W, H)
    c = surf.getCanvas()
    c.clear(skia.Color(16, 18, 22) if dark else skia.Color(245, 245, 245))
    chat = part("chatscene")
    if chat:
        c.drawRect(skia.Rect(0, 0, W, H), skia.Paint(Shader=shader(chat, {"iResolution": [float(W), float(H)], "iTime": 8.0, "iDark": d})))
    ring = part("ring")
    if ring:
        r, st = 66.0, 6.5
        av = r - st * 1.6
        m = r + st * 1.7
        cx, cy = W / 2, H * 0.42
        c.drawCircle(cx, cy, av, skia.Paint(Color=skia.Color(120, 126, 134), AntiAlias=True))
        c.save()
        c.translate(cx - m, cy - m)
        c.drawRect(skia.Rect(0, 0, 2 * m, 2 * m), skia.Paint(Shader=shader(ring, {
            "iResolution": [2 * m, 2 * m], "iTime": 8.0, "iDark": d, "iInner": av, "iOuter": r + st / 2})))
        c.restore()
    data = bytes(surf.makeImageSnapshot().encodeToData(skia.kPNG, 100))
    if len(data) > PREVIEW_MAX:
        data = shrink(data)
    out = os.path.join(folder, meta["files"]["preview"])
    with open(out, "wb") as f:
        f.write(data)
    return out, len(data)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("items", nargs="*")
    ap.add_argument("--all", action="store_true")
    a = ap.parse_args()
    folders = list(a.items)
    if a.all:
        root = os.path.join(REPO, "items")
        for n in sorted(os.listdir(root)):
            p = os.path.join(root, n, "item.json")
            if os.path.exists(p) and json.load(open(p)).get("kind") == "pack" and os.path.exists(os.path.join(root, n, "main.zip")):
                folders.append(os.path.join(root, n))
    bad = 0
    for f in folders:
        try:
            out, size = render(f)
            print(f"{os.path.basename(os.path.normpath(f))}: {size // 1024} KB")
        except Exception as e:
            bad += 1
            print(f"{os.path.basename(os.path.normpath(f))}: FAILED {e}")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
