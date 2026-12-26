#!/usr/bin/env python3
"""Draw the preview of shader items on the CPU with skia-python.

Usage: render_preview.py items/<Id> [...]      (or --all)

Reads item.json, compiles files.main with skia.RuntimeEffect.MakeForShader and writes files.preview:
- wallpaper.live and chatscene: 270x480, iResolution = (270, 480)
- ring: 256x256 with a grey avatar disc in the middle, iInner = 84, iOuter = 112, iProgress = 1
- storybar: 480x24, iProgress = 0.6;  typingdots: 160x80
Uniforms: iTime = 8.0, iDark = 1.0 (--light for 0.0), iAccent = Instagram blue premultiplied.
Textures named in params.uniforms are bound from the item folder.
The PNG is kept under 512 KB (quantized with Pillow if it is bigger).

Needs skia-python, for example: python3 tools/render_preview.py --all
"""
import argparse
import io
import json
import os
import sys

try:
    import skia
except ImportError:
    sys.exit("skia-python is needed: run this with a Python that has it (pip install skia-python)")

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(HERE)
PREVIEW_MAX = 512 * 1024
ACCENT = (0.0, 0.584, 0.965, 1.0)  # #0095F6, alpha 1 so premultiplied is the same

SIZES = {
    "wallpaper.live": (270, 480),
    "chatscene": (270, 480),
    "ring": (256, 256),
    "storybar": (480, 24),
    "typingdots": (160, 80),
}


def uniform_names(effect):
    return {u.name for u in effect.uniforms()}


def texture_files(meta):
    u = (meta.get("params") or {}).get("uniforms") or {}
    pairs = []
    if isinstance(u, dict):
        pairs = [(k, (v or {}).get("file")) for k, v in u.items()]
    elif isinstance(u, list):
        pairs = [(e.get("name"), e.get("file")) for e in u if isinstance(e, dict)]
    return [(n, f) for n, f in pairs if n and f]


def render(folder, dark=True):
    meta = json.load(open(os.path.join(folder, "item.json"), encoding="utf-8"))
    kind = meta.get("kind")
    if kind not in SIZES:
        raise RuntimeError(f"no preview drawing for kind {kind}")
    w, h = SIZES[kind]
    text = open(os.path.join(folder, meta["files"]["main"]), encoding="ascii").read()
    effect = skia.RuntimeEffect.MakeForShader(text)  # raises RuntimeError with the compiler message
    names = uniform_names(effect)
    b = skia.RuntimeShaderBuilder(effect)
    vals = {
        "iResolution": [float(w), float(h)],
        "iTime": 8.0,
        "iDark": 1.0 if dark else 0.0,
        "iAccent": list(ACCENT),
        "iInner": 84.0,
        "iOuter": 112.0,
        "iProgress": 0.6 if kind == "storybar" else 1.0,
    }
    for n, v in vals.items():
        if n in names:
            b.setUniform(n, v)
    for name, local in texture_files(meta):
        img = skia.Image.open(os.path.join(folder, local))
        b.setChild(name, img.makeShader(skia.TileMode.kRepeat, skia.TileMode.kRepeat))

    surf = skia.Surface(w, h)
    c = surf.getCanvas()
    c.clear(skia.Color(16, 18, 22) if dark else skia.Color(245, 245, 245))
    if kind == "ring":
        c.drawCircle(w / 2, h / 2, 80, skia.Paint(Color=skia.Color(120, 126, 134), AntiAlias=True))
    c.drawRect(skia.Rect(0, 0, w, h), skia.Paint(Shader=b.makeShader()))
    data = bytes(surf.makeImageSnapshot().encodeToData(skia.kPNG, 100))
    if len(data) > PREVIEW_MAX:
        data = shrink(data)
    out = os.path.join(folder, meta["files"]["preview"])
    with open(out, "wb") as f:
        f.write(data)
    return out, len(data)


def shrink(png):
    try:
        from PIL import Image
    except ImportError:
        raise RuntimeError("preview is over 512 KB and Pillow isn't there to quantize it")
    im = Image.open(io.BytesIO(png)).convert("RGB")
    for colours in (256, 128, 64):
        buf = io.BytesIO()
        im.quantize(colours, dither=Image.Dither.FLOYDSTEINBERG).save(buf, "PNG", optimize=True)
        if buf.tell() <= PREVIEW_MAX:
            return buf.getvalue()
    raise RuntimeError("preview is still over 512 KB after quantizing")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("items", nargs="*", help="item folders")
    ap.add_argument("--all", action="store_true", help="every folder under items/")
    ap.add_argument("--light", action="store_true", help="draw with iDark = 0")
    a = ap.parse_args()
    folders = list(a.items)
    if a.all:
        root = os.path.join(REPO, "items")
        folders += [os.path.join(root, d) for d in sorted(os.listdir(root)) if os.path.isdir(os.path.join(root, d))]
    if not folders:
        ap.error("name item folders or use --all")
    bad = 0
    for folder in folders:
        try:
            out, size = render(folder, dark=not a.light)
            print(f"{os.path.basename(os.path.normpath(folder))}: {os.path.relpath(out, REPO)} {size // 1024} KB")
        except Exception as e:  # skia compile errors arrive as RuntimeError
            bad += 1
            print(f"{os.path.basename(os.path.normpath(folder))}: FAILED {e}")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
