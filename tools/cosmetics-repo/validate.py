#!/usr/bin/env python3
"""Check cosmetics items the same way InstaEclipse does (docs/COSMETICS-APP.md in the app repo).

Usage:
  validate.py items/<Id> [items/<Id> ...]   check item folders
  validate.py --all                         check every folder under items/
  validate.py --catalog catalog.json        check a published catalog (a file, or an https URL)

Prints one line per problem ("<Id>: ...") and a summary. Exit code 0 only when nothing failed;
warnings don't fail. Standard library only. When skia-python can be imported, every AGSL program is
also compiled with skia.RuntimeEffect.MakeForShader (close to what Android's RuntimeShader accepts).
"""
import argparse
import io
import json
import os
import re
import struct
import sys
import unicodedata
import urllib.request
import zipfile

try:
    import skia  # optional
except ImportError:
    skia = None

HERE = os.path.dirname(os.path.abspath(__file__))
ITEMS = os.path.join(HERE, "items")
RETIRED = os.path.join(HERE, "retired.json")

KB = 1024
MB = 1024 * 1024

# ------------------------------------------------------------------ lists shared with the fonts tab (fonts.py)
LICENCES = ["SIL OFL 1.1", "Apache 2.0", "MIT", "CC BY 4.0", "CC BY-SA 4.0", "Ubuntu Font Licence"]
ORIGINAL = "Eclipse Mods original"
ALL_LICENCES = LICENCES + [ORIGINAL]
BANNED = ("apple color emoji", "apple inc", "samsung", "segoe ui emoji", "microsoft corporation. all rights reserved")
BANNED_WORDS = re.compile(r"\b(apple|ios|macos|iphone|ipados|samsung|one ?ui|whatsapp|facebook|huawei|emojione ?2|joypixels|htc|lg ?emoji)\b", re.I)

# ------------------------------------------------------------------ app rules
ID_RE = re.compile(r"^[A-Za-z0-9]{1,48}$")
TAG_RE = re.compile(r"^[a-z0-9 -]{1,20}$")
VERSION_RE = re.compile(r"^\d+\.\d+\.\d+$")
FILE_KEY_RE = re.compile(r"^[a-z0-9_]{1,24}$")
SAFE_PATH_RE = re.compile(r"^[a-z]+/[A-Za-z0-9]+-[0-9a-f]{8}(-[a-z0-9]+)?\.[a-z0-9]+$")
SHA_RE = re.compile(r"^[0-9a-f]{64}$")
LOCAL_NAME_RE = re.compile(r"^[A-Za-z0-9_-]{1,48}\.[a-z0-9]{1,5}$")
ZIP_NAME_RE = re.compile(r"^[A-Za-z0-9_-]{1,48}\.(agsl|png|webp|jpg|json)$")

SHADER_KINDS = ("wallpaper.live", "ring", "chatscene", "storybar", "typingdots")
KINDS = ("wallpaper.static", "wallpaper.moving") + SHADER_KINDS + ("pack",)
# Kinds whose programs may read iInner / iOuter / iProgress ("ring kinds only" in COSMETICS-APP.md).
RING_KINDS = ("ring", "ring_small")
# Kinds that also get iProgress (story bar progress, like time).
PROGRESS_KINDS = ("storybar", "like")
PACK_KEYS = ("ring", "ring_small", "chatscene", "storybar", "typingdots", "like", "wallpaper")

IMAGE_EXT = ("png", "jpg", "webp")
# kind -> (folder, extensions, byte cap, max side in px or None)
MAIN = {
    "wallpaper.static": ("wallpaper", IMAGE_EXT, 8 * MB, 4096),
    "wallpaper.moving": ("wallpaper", ("mp4", "webm"), 24 * MB, None),
    "pack": ("pack", ("zip",), 24 * MB, None),
}
for _k in SHADER_KINDS:
    MAIN[_k] = ("shader", ("agsl",), 64 * KB, None)
PREVIEW = ("preview", ("png", "webp"), 512 * KB, None)
SMALL = ("shader", ("agsl",), 64 * KB, None)
TEXTURE = ("shader", IMAGE_EXT, 2 * MB, 2048)
LICENCE_CAP = 64 * KB
MAX_VIDEO_S = 30.0

CATALOG_MAX = 512 * KB
CATALOG_ITEMS_MAX = 500
PACK_ENTRIES_MAX = 64
PACK_UNPACKED_MAX = 48 * MB
PACK_JSON_MAX = 16 * KB
PACK_IMAGE = (8 * MB, 4096)
SHADER_MAX = 64 * KB
LOOP_MAX = 64

ITEM_KEYS = {"id", "kind", "title", "author", "licence", "tags", "min_module", "params", "files", "example"}


# ------------------------------------------------------------------ small helpers
def kind_folder(kind):
    return MAIN[kind][0]


def has_control(s):
    return any(unicodedata.category(ch) == "Cc" for ch in s)


def banned(s):
    """True when a name hits the fonts BANNED / BANNED_WORDS lists. CamelCase and file names are also split
    into words, so "AppleRing" or "apple_ring.png" don't slip past the word boundaries."""
    if not isinstance(s, str):
        return False
    split = re.sub(r"(?<=[a-z0-9])(?=[A-Z])|[_.\-/]", " ", s)
    for v in (s, split):
        low = v.lower()
        if any(b in low for b in BANNED) or BANNED_WORDS.search(v):
            return True
    return False


def is_int(v):
    return isinstance(v, int) and not isinstance(v, bool)


def is_num(v):
    return isinstance(v, (int, float)) and not isinstance(v, bool)


def ext_of(name):
    return name.rsplit(".", 1)[-1].lower() if "." in name else ""


def retired_ids():
    try:
        with open(RETIRED, encoding="utf-8") as f:
            data = json.load(f)
        return {e["id"] if isinstance(e, dict) else e for e in data}
    except (OSError, ValueError, KeyError, TypeError):
        return set()


# ------------------------------------------------------------------ media headers
def image_size(data):
    """(format, width, height) from PNG IHDR, JPEG SOFn or WebP VP8/VP8L/VP8X; None when not understood."""
    if data[:8] == b"\x89PNG\r\n\x1a\n" and data[12:16] == b"IHDR" and len(data) >= 24:
        w, h = struct.unpack(">II", data[16:24])
        return "png", w, h
    if data[:2] == b"\xff\xd8":
        i = 2
        while i + 4 <= len(data):
            if data[i] != 0xFF:
                return None
            marker = data[i + 1]
            if marker == 0xFF:  # fill byte
                i += 1
                continue
            if marker in (0xD8, 0x01) or 0xD0 <= marker <= 0xD7:
                i += 2
                continue
            if marker == 0xD9:
                return None
            seg = struct.unpack(">H", data[i + 2:i + 4])[0]
            if 0xC0 <= marker <= 0xCF and marker not in (0xC4, 0xC8, 0xCC):
                if i + 9 > len(data):
                    return None
                h, w = struct.unpack(">HH", data[i + 5:i + 9])
                return "jpg", w, h
            i += 2 + seg
        return None
    if data[:4] == b"RIFF" and data[8:12] == b"WEBP" and len(data) >= 30:
        chunk = data[12:16]
        d = data[20:]
        if chunk == b"VP8 " and len(d) >= 10 and d[3:6] == b"\x9d\x01\x2a":
            w, h = struct.unpack("<HH", d[6:10])
            return "webp", w & 0x3FFF, h & 0x3FFF
        if chunk == b"VP8L" and len(d) >= 5 and d[0] == 0x2F:
            bits = struct.unpack("<I", d[1:5])[0]
            return "webp", (bits & 0x3FFF) + 1, ((bits >> 14) & 0x3FFF) + 1
        if chunk == b"VP8X" and len(d) >= 10:
            w = int.from_bytes(d[4:7], "little") + 1
            h = int.from_bytes(d[7:10], "little") + 1
            return "webp", w, h
    return None


def _boxes(data, start, end):
    i = start
    while i + 8 <= end:
        size, typ = struct.unpack(">I4s", data[i:i + 8])
        head = 8
        if size == 1:
            if i + 16 > end:
                return
            size = struct.unpack(">Q", data[i + 8:i + 16])[0]
            head = 16
        elif size == 0:
            size = end - i
        if size < head or i + size > end:
            return
        yield typ, i + head, i + size
        i += size


def mp4_info(data):
    """(duration seconds or None, has H.264 sample entry)."""
    if data[4:8] != b"ftyp":
        return None, False
    for typ, s, e in _boxes(data, 0, len(data)):
        if typ != b"moov":
            continue
        avc = b"avc1" in data[s:e] or b"avc3" in data[s:e]
        for t2, s2, e2 in _boxes(data, s, e):
            if t2 != b"mvhd":
                continue
            ver = data[s2]
            if ver == 1 and s2 + 32 <= e2:
                scale, dur = struct.unpack(">IQ", data[s2 + 20:s2 + 32])
            elif s2 + 20 <= e2:
                scale, dur = struct.unpack(">II", data[s2 + 12:s2 + 20])
            else:
                return None, avc
            return (dur / scale if scale else None), avc
        return None, avc
    return None, False


def _vint(data, i, keep_marker):
    if i >= len(data):
        return None, i
    first = data[i]
    n = 1
    while n <= 8 and not first & (0x80 >> (n - 1)):
        n += 1
    if n > 8 or i + n > len(data):
        return None, i
    v = first if keep_marker else first & (0xFF >> n)
    for b in data[i + 1:i + n]:
        v = (v << 8) | b
    if not keep_marker and v == (1 << (7 * n)) - 1:
        v = -1  # unknown size
    return v, i + n


def webm_duration(data):
    """Seconds from Segment > Info > Duration (scaled by TimecodeScale); None when not found."""
    if data[:4] != b"\x1a\x45\xdf\xa3":
        return None
    i = 0
    end = len(data)
    # Top level: EBML header, then the Segment.
    while i < end:
        eid, i = _vint(data, i, True)
        size, i = _vint(data, i, False)
        if eid is None or size is None:
            return None
        if eid == 0x18538067:  # Segment
            seg_end = end if size < 0 else min(end, i + size)
            while i < seg_end:
                cid, i = _vint(data, i, True)
                csize, i = _vint(data, i, False)
                if cid is None or csize is None or csize < 0:
                    return None
                if cid == 0x1549A966:  # Info
                    scale, dur = 1000000, None
                    j, info_end = i, min(seg_end, i + csize)
                    while j < info_end:
                        fid, j = _vint(data, j, True)
                        fsize, j = _vint(data, j, False)
                        if fid is None or fsize is None or fsize < 0:
                            break
                        raw = data[j:j + fsize]
                        if fid == 0x2AD7B1:
                            scale = int.from_bytes(raw, "big")
                        elif fid == 0x4489:
                            if fsize == 4:
                                dur = struct.unpack(">f", raw)[0]
                            elif fsize == 8:
                                dur = struct.unpack(">d", raw)[0]
                        j += fsize
                    return dur * scale / 1e9 if dur is not None else None
                if cid == 0x1F43B675:  # Cluster before Info: give up
                    return None
                i += csize
            return None
        if size < 0:
            return None
        i += size
    return None


# ------------------------------------------------------------------ shader checks
def strip_comments(text):
    out, i, n = [], 0, len(text)
    while i < n:
        if text.startswith("//", i):
            j = text.find("\n", i)
            i = n if j < 0 else j
        elif text.startswith("/*", i):
            j = text.find("*/", i + 2)
            out.append(" ")
            i = n if j < 0 else j + 2
        else:
            out.append(text[i])
            i += 1
    return "".join(out)


NUM = r"[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?"
FOR_HEAD_RE = re.compile(r"^\s*(int|float)\s+([A-Za-z_]\w*)\s*=\s*(" + NUM + r")\s*;\s*([A-Za-z_]\w*)\s*(<=|<)\s*(" + NUM + r")\s*;")
UNIFORM_RE = re.compile(r"\buniform\s+([A-Za-z_]\w*)\s+([A-Za-z_]\w*)\s*;")
MAIN_RE = re.compile(r"\bhalf4\s+main\s*\(\s*float2\s+[A-Za-z_]\w*\s*\)")


def shader_problems(raw, ring, images, progress=False):
    """Static checks of COSMETICS-APP.md. raw: file bytes; ring: iInner/iOuter/iProgress allowed;
    images: the iImageN names params.uniforms names."""
    probs = []
    if len(raw) > SHADER_MAX:
        probs.append(f"is {len(raw)} bytes, over {SHADER_MAX}")
    try:
        text = raw.decode("utf-8")
    except UnicodeDecodeError:
        return probs + ["is not UTF-8 text"]
    code = strip_comments(text)
    if any(ord(c) > 127 for c in code):
        probs.append("has non-ASCII characters outside comments")
    if len(code.encode("utf-8")) > SHADER_MAX:
        probs.append("is over 64 KB without comments")
    if not MAIN_RE.search(code):
        probs.append("has no `half4 main(float2 p)`")
    allowed = {"iResolution": ("float2",), "iTime": ("float",), "iDark": ("float",), "iAccent": ("float4", "half4")}
    if ring:
        allowed.update({"iInner": ("float",), "iOuter": ("float",), "iProgress": ("float",)})
    if progress:  # story bars and likes get their progress too (the app's uniform table)
        allowed["iProgress"] = ("float",)
    for n in images:
        allowed[n] = ("shader",)
    declared = UNIFORM_RE.findall(code)
    if len(re.findall(r"\buniform\b", code)) != len(declared):
        probs.append("has a uniform declaration that isn't `uniform <type> <name>;`")
    seen = set()
    for typ, name in declared:
        if name in seen:
            probs.append(f"declares uniform {name} twice")
        seen.add(name)
        if name not in allowed:
            if name in ("iInner", "iOuter", "iProgress"):
                probs.append(f"uniform {name} is only for rings")
            elif re.fullmatch(r"iImage[0-3]", name):
                probs.append(f"uniform {name} isn't named in params.uniforms")
            else:
                probs.append(f"uniform {name} isn't allowed")
        elif typ not in allowed[name]:
            probs.append(f"uniform {name} must be {' or '.join(allowed[name])}, not {typ}")
    for m in re.finditer(r"\bfor\s*\(", code):
        j, depth = m.end(), 1
        while j < len(code) and depth:
            depth += {"(": 1, ")": -1}.get(code[j], 0)
            j += 1
        head = code[m.end():j - 1]
        fm = FOR_HEAD_RE.match(head)
        if not fm or fm.group(2) != fm.group(4):
            probs.append(f"loop `for ({' '.join(head.split())[:60]})` isn't `for (int|float v = <number>; v < <number>; ...)`")
        elif float(fm.group(6)) > LOOP_MAX:
            probs.append(f"loop bound {fm.group(6)} is over {LOOP_MAX}")
    if re.search(r"\bwhile\b", code):
        probs.append("uses `while`")
    if re.search(r"\bdo\b", code):
        probs.append("uses `do`")
    if "#" in code:
        probs.append("has a `#` directive")
    if re.search(r"\blayout\b", code):
        probs.append("uses `layout`")
    # in / out / inout at the top level (function parameters are fine)
    depth = 0
    for tok in re.finditer(r"[A-Za-z_]\w*|[{}()]", code):
        t = tok.group()
        if t in "{(":
            depth += 1
        elif t in "})":
            depth -= 1
        elif depth == 0 and t in ("in", "out", "inout"):
            probs.append(f"has a global `{t}`")
            break
    return probs


def skia_problem(raw):
    if skia is None:
        return None
    try:
        skia.RuntimeEffect.MakeForShader(raw.decode("utf-8", "replace"))
    except Exception as e:  # skia raises RuntimeError with the compiler output
        msg = " ".join(str(e).split())
        return f"doesn't compile: {msg[:300]}"
    return None


# ------------------------------------------------------------------ params
def uniform_entries(u):
    """[(name, file)] from {"iImage0": {"file": f}} or [{"name": "iImage0", "file": f}]; raises ValueError."""
    if u is None:
        return []
    out = []
    if isinstance(u, dict):
        for k, v in u.items():
            if not isinstance(v, dict) or not isinstance(v.get("file"), str):
                raise ValueError(f"uniforms.{k} must be {{\"file\": ...}}")
            out.append((k, v["file"]))
    elif isinstance(u, list):
        for e in u:
            if not isinstance(e, dict) or not isinstance(e.get("name"), str) or not isinstance(e.get("file"), str):
                raise ValueError("uniforms entries must be {\"name\": ..., \"file\": ...}")
            out.append((e["name"], e["file"]))
    else:
        raise ValueError("uniforms must be an object or a list")
    names = [n for n, _ in out]
    for n in names:
        if not re.fullmatch(r"iImage[0-3]", n):
            raise ValueError(f"uniform name {n} isn't iImage0..iImage3")
    if len(set(names)) != len(names):
        raise ValueError("a uniform is named twice")
    return out


def params_problems(kind, params, strict=True):
    """Returns (problems, warnings, texture files, small file). File references are not resolved here."""
    probs, warns = [], []
    textures, small = [], None
    if not isinstance(params, dict):
        return ["params must be an object"], warns, textures, small
    extra = (probs if strict else warns)
    if kind in ("wallpaper.static", "wallpaper.moving"):
        known = {"dim_light", "dim_dark"} | ({"muted"} if kind == "wallpaper.moving" else set())
        for k in ("dim_light", "dim_dark"):
            if k in params and not (is_num(params[k]) and 0 <= params[k] <= 1):
                probs.append(f"params.{k} must be a number 0..1")
        if "muted" in params and not isinstance(params["muted"], bool):
            probs.append("params.muted must be true or false")
    elif kind in SHADER_KINDS:
        known = {"fps", "uniforms"} | ({"small"} if kind == "ring" else set())
        if "fps" in params and not (is_int(params["fps"]) and 10 <= params["fps"] <= 30):
            probs.append("params.fps must be a whole number 10..30")
        try:
            textures = uniform_entries(params.get("uniforms"))
        except ValueError as e:
            probs.append(f"params.{e}")
        if kind == "ring" and "small" in params:
            if isinstance(params["small"], str):
                small = params["small"]
            else:
                probs.append("params.small must be a file")
    else:  # pack: everything is in pack.json
        known = set()
    for k in params:
        if k not in known:
            extra.append(f"params.{k} isn't used by kind {kind}")
    return probs, warns, textures, small


# ------------------------------------------------------------------ pack zip
def pack_problems(raw):
    probs = []
    try:
        z = zipfile.ZipFile(io.BytesIO(raw))
    except zipfile.BadZipFile:
        return ["is not a zip"]
    infos = z.infolist()
    if len(infos) > PACK_ENTRIES_MAX:
        probs.append(f"has {len(infos)} entries, over {PACK_ENTRIES_MAX}")
    total = 0
    names = set()
    for zi in infos:
        n = zi.filename
        if not ZIP_NAME_RE.match(n):
            probs.append(f"entry name {n!r} isn't allowed (no folders, [A-Za-z0-9_-] + .agsl/.png/.webp/.jpg/.json)")
        if banned(n):
            probs.append(f"entry name {n!r} hits the banned names list")
        if n in names:
            probs.append(f"entry {n!r} is there twice")
        names.add(n)
        if zi.compress_type not in (zipfile.ZIP_STORED, zipfile.ZIP_DEFLATED):
            probs.append(f"entry {n!r} is neither stored nor deflated")
        total += zi.file_size
        e = ext_of(n)
        cap = {"agsl": SHADER_MAX, "json": PACK_JSON_MAX}.get(e, PACK_IMAGE[0])
        if zi.file_size > cap:
            probs.append(f"entry {n!r} is {zi.file_size} bytes, over {cap}")
    if total > PACK_UNPACKED_MAX:
        probs.append(f"unpacks to {total} bytes, over {PACK_UNPACKED_MAX}")
    if probs:
        return probs

    def read(n):
        with z.open(n) as f:
            return f.read(PACK_UNPACKED_MAX + 1)

    for zi in infos:
        if ext_of(zi.filename) in IMAGE_EXT:
            data = read(zi.filename)
            probs += [f"entry {zi.filename!r} {p}" for p in image_problems(data, zi.filename, *PACK_IMAGE)]
    if "pack.json" not in names:
        return probs + ["has no pack.json"]
    try:
        pj = json.loads(read("pack.json").decode("utf-8"))
    except (UnicodeDecodeError, ValueError):
        return probs + ["pack.json isn't valid JSON"]
    if not isinstance(pj, dict):
        return probs + ["pack.json must be an object"]
    used = [k for k in PACK_KEYS if k in pj]
    if not used:
        probs.append(f"pack.json has none of {', '.join(PACK_KEYS)}")
    for k in pj:
        if k not in PACK_KEYS:
            probs.append(f"pack.json key {k!r} isn't known")
    for k in used:
        v = pj[k]
        fps, uniforms = None, None
        if isinstance(v, str):
            fname = v
        elif isinstance(v, dict) and isinstance(v.get("file"), str):
            fname, fps, uniforms = v["file"], v.get("fps"), v.get("uniforms")
            for extra in set(v) - {"file", "fps", "uniforms"}:
                probs.append(f"pack.json {k}.{extra} isn't known")
        else:
            probs.append(f"pack.json {k} must be a file name or {{\"file\", \"fps\", \"uniforms\"}}")
            continue
        if fname not in names:
            probs.append(f"pack.json {k} names {fname!r}, which isn't in the zip")
            continue
        if fps is not None and not (is_int(fps) and 10 <= fps <= 30):
            probs.append(f"pack.json {k}.fps must be a whole number 10..30")
        if k == "wallpaper":
            if ext_of(fname) not in IMAGE_EXT:
                probs.append(f"pack.json wallpaper {fname!r} must be an image")
            if uniforms:
                probs.append("pack.json wallpaper can't have uniforms")
            continue
        if ext_of(fname) != "agsl":
            probs.append(f"pack.json {k} {fname!r} must be an .agsl program")
            continue
        try:
            tex = uniform_entries(uniforms)
        except ValueError as e:
            probs.append(f"pack.json {k}.{e}")
            tex = []
        for n, f in tex:
            if f not in names or ext_of(f) not in IMAGE_EXT:
                probs.append(f"pack.json {k} uniform {n} names {f!r}, which isn't an image in the zip")
        raw_s = read(fname)
        for p in shader_problems(raw_s, k in RING_KINDS, [n for n, _ in tex], k in PROGRESS_KINDS):
            probs.append(f"{fname} ({k}) {p}")
        sp = skia_problem(raw_s)
        if sp:
            probs.append(f"{fname} ({k}) {sp}")
    return probs


# ------------------------------------------------------------------ file content by role
def image_problems(data, name, cap, side):
    probs = []
    info = image_size(data)
    e = ext_of(name)
    if info is None:
        return [f"{name} isn't a readable PNG, JPEG or WebP image"]
    fmt, w, h = info
    if fmt != e:
        probs.append(f"{name} is really a {fmt.upper()} file")
    if len(data) > cap:
        probs.append(f"{name} is {len(data)} bytes, over {cap}")
    if side and (w > side or h > side):
        probs.append(f"{name} is {w}x{h} px, over {side} px a side")
    if w == 0 or h == 0:
        probs.append(f"{name} has no pixels")
    return probs


def content_problems(role, kind, name, data, ring, images):
    """problems, warnings for a file's bytes; role is main / preview / small / texture."""
    probs, warns = [], []
    e = ext_of(name)
    if role == "preview":
        return image_problems(data, name, PREVIEW[2], None), warns
    if role == "texture":
        return image_problems(data, name, TEXTURE[2], TEXTURE[3]), warns
    if role == "small" or (role == "main" and kind in SHADER_KINDS):
        probs += [f"{name} {p}" for p in shader_problems(data, ring, images, kind in PROGRESS_KINDS)]
        sp = skia_problem(data)
        if sp:
            probs.append(f"{name} {sp}")
        return probs, warns
    if kind == "wallpaper.static":
        return image_problems(data, name, MAIN[kind][2], MAIN[kind][3]), warns
    if kind == "wallpaper.moving":
        if e == "mp4":
            dur, avc = mp4_info(data)
            if dur is None:
                probs.append(f"{name} has no readable MP4 duration (moov/mvhd)")
            elif dur > MAX_VIDEO_S:
                probs.append(f"{name} runs {dur:.1f} s, over {MAX_VIDEO_S:.0f} s")
            if not avc:
                warns.append(f"{name} has no H.264 (avc1) track; the app expects H.264")
        else:
            if data[:4] != b"\x1a\x45\xdf\xa3":
                probs.append(f"{name} isn't a WebM file")
            else:
                dur = webm_duration(data)
                if dur is None:
                    warns.append(f"{name}: WebM duration not found, check it is {MAX_VIDEO_S:.0f} s or less")
                elif dur > MAX_VIDEO_S:
                    probs.append(f"{name} runs {dur:.1f} s, over {MAX_VIDEO_S:.0f} s")
        return probs, warns
    if kind == "pack":
        return [f"{name} {p}" for p in pack_problems(data)], warns
    return probs, warns


# ------------------------------------------------------------------ common item fields
def field_problems(meta):
    probs = []
    iid = meta.get("id")
    if not isinstance(iid, str) or not ID_RE.match(iid):
        probs.append("id must match ^[A-Za-z0-9]{1,48}$")
    if meta.get("kind") not in KINDS:
        probs.append(f"kind must be one of {', '.join(KINDS)}")
    for k in ("title", "author"):
        v = meta.get(k)
        if not isinstance(v, str) or not 1 <= len(v) <= 60:
            probs.append(f"{k} must be 1..60 characters")
        elif has_control(v):
            probs.append(f"{k} has control characters")
    if meta.get("licence") not in ALL_LICENCES:
        probs.append(f"licence must be one of: {', '.join(ALL_LICENCES)}")
    tags = meta.get("tags", [])
    if not isinstance(tags, list) or len(tags) > 8:
        probs.append("tags must be a list of at most 8")
        tags = []
    for t in tags:
        if not isinstance(t, str) or not TAG_RE.match(t):
            probs.append(f"tag {t!r} must match ^[a-z0-9 -]{{1,20}}$")
    mm = meta.get("min_module")
    if not isinstance(mm, str) or not VERSION_RE.match(mm):
        probs.append("min_module must be X.Y.Z")
    for k in ("id", "title", "author"):
        if banned(meta.get(k)):
            probs.append(f"{k} {meta.get(k)!r} hits the banned names list (no brand or proprietary art)")
    for t in tags:
        if banned(t):
            probs.append(f"tag {t!r} hits the banned names list")
    return probs


# ------------------------------------------------------------------ repo item folder
def check_item(folder):
    """(meta or None, problems, warnings) for one item folder."""
    probs, warns = [], []
    name = os.path.basename(os.path.normpath(folder))
    path = os.path.join(folder, "item.json")
    try:
        with open(path, encoding="utf-8") as f:
            meta = json.load(f)
    except OSError:
        return None, ["has no item.json"], warns
    except ValueError as e:
        return None, [f"item.json isn't valid JSON ({e})"], warns
    if not isinstance(meta, dict):
        return None, ["item.json must be an object"], warns
    for k in meta:
        if k not in ITEM_KEYS:
            probs.append(f"item.json key {k!r} isn't known")
    if "example" in meta and not isinstance(meta["example"], bool):
        probs.append("example must be true or false")
    probs += field_problems(meta)
    if meta.get("id") != name:
        probs.append(f"folder name {name!r} must equal the id {meta.get('id')!r}")
    if meta.get("id") in retired_ids():
        probs.append("this id was removed before and can't be used again")
    kind = meta.get("kind")
    if "tags" not in meta:
        probs.append("tags is missing (use [] for none)")

    # licence
    lic_path = os.path.join(folder, "LICENCE.txt")
    if os.path.isfile(lic_path):
        size = os.path.getsize(lic_path)
        if size == 0 or size > LICENCE_CAP:
            probs.append(f"LICENCE.txt must be 1..{LICENCE_CAP} bytes")
        else:
            try:
                open(lic_path, encoding="utf-8").read()
            except UnicodeDecodeError:
                probs.append("LICENCE.txt must be UTF-8 text")
    elif meta.get("licence") != ORIGINAL:
        probs.append("LICENCE.txt is required for this licence (the full licence text)")

    files = meta.get("files")
    if not isinstance(files, dict):
        return meta, probs + ["files must be an object"], warns
    if kind not in KINDS:
        return meta, probs, warns
    pp, pw, textures, small = params_problems(kind, meta.get("params", {}), strict=True)
    probs += pp
    warns += pw
    if "params" not in meta:
        probs.append("params is missing (use {} for none)")

    roles = {}  # file key -> role
    for k in ("main", "preview"):
        if k not in files:
            probs.append(f"files.{k} is required")
    by_value = {}
    for k, v in files.items():
        if not FILE_KEY_RE.match(k):
            probs.append(f"files key {k!r} must match [a-z0-9_]{{1,24}}")
        if not isinstance(v, str) or not LOCAL_NAME_RE.match(v):
            probs.append(f"files.{k} must be a file name in this folder like main.agsl")
            continue
        if banned(v):
            probs.append(f"file name {v!r} hits the banned names list")
        if v in by_value:
            probs.append(f"files.{k} and files.{by_value[v]} are the same file")
        by_value[v] = k
    tex_names = [n for n, _ in textures]
    for n, f in textures:
        if f not in by_value:
            probs.append(f"params.uniforms {n} names {f!r}, which isn't one of the files")
        else:
            roles[by_value[f]] = "texture"
    if small is not None:
        if small not in by_value:
            probs.append(f"params.small names {small!r}, which isn't one of the files")
        else:
            roles[by_value[small]] = "small"
    roles["main"] = "main"
    roles["preview"] = "preview"
    suffixes = {}
    for k in files:
        if k not in roles:
            probs.append(f"files.{k} isn't used by params (extra files must be params.small or a texture)")
        elif k not in ("main", "preview"):
            sfx = re.sub(r"[^a-z0-9]", "", k.lower())
            if not sfx:
                probs.append(f"files key {k!r} needs a letter or digit")
            elif sfx in suffixes:
                probs.append(f"files keys {k!r} and {suffixes[sfx]!r} publish under the same name")
            suffixes[sfx] = k

    ring = kind == "ring"
    for k, v in files.items():
        if not isinstance(v, str) or not LOCAL_NAME_RE.match(v) or k not in roles:
            continue
        role = roles[k]
        spec = {"main": MAIN[kind], "preview": PREVIEW, "small": SMALL, "texture": TEXTURE}[role]
        e = ext_of(v)
        if e not in spec[1]:
            probs.append(f"{v} ({role}) must be .{' / .'.join(spec[1])}")
            continue
        fp = os.path.join(folder, v)
        if not os.path.isfile(fp):
            probs.append(f"{v} is missing")
            continue
        size = os.path.getsize(fp)
        if size == 0:
            probs.append(f"{v} is empty")
            continue
        if size > spec[2]:
            probs.append(f"{v} is {size} bytes, over {spec[2]}")
            continue
        with open(fp, "rb") as f:
            data = f.read()
        p2, w2 = content_problems(role, kind, v, data, ring, tex_names)
        probs += p2
        warns += w2

    known = set(by_value) | {"item.json", "LICENCE.txt"}
    for f in sorted(os.listdir(folder)):
        if f not in known:
            warns.append(f"{f} isn't listed in item.json and won't be published")
    return meta, probs, warns


# ------------------------------------------------------------------ published catalog
def check_catalog_item(it, seen):
    probs, warns = [], []
    if not isinstance(it, dict):
        return ["isn't an object"], warns
    probs += field_problems(it)
    iid = it.get("id")
    if iid in seen:
        probs.append("id is there twice (the app keeps the first one)")
    seen.add(iid)
    kind = it.get("kind")
    if "added" in it and not (isinstance(it["added"], str) and re.fullmatch(r"\d{4}-\d{2}-\d{2}", it["added"])):
        warns.append("added should be YYYY-MM-DD")
    lf = it.get("licence_file")
    if lf is not None:
        if not isinstance(lf, str) or not SAFE_PATH_RE.match(lf) or not lf.startswith("licence/") or ext_of(lf) not in ("txt", "md"):
            probs.append("licence_file must be a safe licence/<id>-<sha8>.txt path")
        elif isinstance(iid, str) and not lf.startswith(f"licence/{iid}-"):
            probs.append("licence_file must start with licence/<id>-")
    elif it.get("licence") != ORIGINAL:
        probs.append("licence_file is required for this licence")
    files = it.get("files")
    if not isinstance(files, dict):
        return probs + ["files must be an object"], warns
    if kind not in KINDS:
        return probs, warns
    pp, pw, textures, small = params_problems(kind, it.get("params", {}), strict=False)
    probs += pp
    warns += pw
    paths = {}
    for k, v in files.items():
        if not FILE_KEY_RE.match(k):
            probs.append(f"files key {k!r} must match [a-z0-9_]{{1,24}}")
        if not isinstance(v, dict):
            probs.append(f"files.{k} must be {{path, sha256, size}}")
            continue
        p, sha, size = v.get("path"), v.get("sha256"), v.get("size")
        if not isinstance(p, str) or not SAFE_PATH_RE.match(p):
            probs.append(f"files.{k}.path isn't a safe path")
            continue
        if banned(p):
            probs.append(f"files.{k}.path hits the banned names list")
        if not isinstance(sha, str) or not SHA_RE.match(sha):
            probs.append(f"files.{k}.sha256 must be 64 lower-case hex")
        if not is_int(size) or size <= 0:
            probs.append(f"files.{k}.size must be above 0")
        base = p.split("/", 1)[1]
        if isinstance(iid, str):
            if not base.startswith(iid + "-"):
                probs.append(f"files.{k}.path must start with {iid}-")
            elif isinstance(sha, str) and base[len(iid) + 1:len(iid) + 9] != sha[:8]:
                probs.append(f"files.{k}.path hash part isn't the first 8 of its sha256")
        paths[p] = k
    for k in ("main", "preview"):
        if k not in files:
            probs.append(f"files.{k} is required")
    roles = {"main": "main", "preview": "preview"}
    for n, f in textures:
        if f not in paths:
            probs.append(f"params.uniforms {n} names {f!r}, which isn't one of the files paths")
        else:
            roles[paths[f]] = "texture"
    if small is not None:
        if small not in paths:
            probs.append(f"params.small names {small!r}, which isn't one of the files paths")
        else:
            roles[paths[small]] = "small"
    for k, v in files.items():
        if not isinstance(v, dict) or not isinstance(v.get("path"), str) or not SAFE_PATH_RE.match(v["path"]):
            continue
        role = roles.get(k)
        if role is None:
            probs.append(f"files.{k} isn't used by params")
            continue
        spec = {"main": MAIN[kind], "preview": PREVIEW, "small": SMALL, "texture": TEXTURE}[role]
        folder, rest = v["path"].split("/", 1)
        if folder != spec[0]:
            probs.append(f"files.{k} ({role}) must be in {spec[0]}/")
        if ext_of(rest) not in spec[1]:
            probs.append(f"files.{k} ({role}) must be .{' / .'.join(spec[1])}")
        if is_int(v.get("size")) and v["size"] > spec[2]:
            probs.append(f"files.{k} is {v['size']} bytes, over {spec[2]}")
    return probs, warns


def check_catalog(raw):
    """(problems, warnings, per-item lines) for catalog.json bytes."""
    probs, warns, lines = [], [], []
    if len(raw) > CATALOG_MAX:
        probs.append(f"catalog is {len(raw)} bytes, over {CATALOG_MAX}")
    try:
        cat = json.loads(raw.decode("utf-8"))
    except (UnicodeDecodeError, ValueError) as e:
        return probs + [f"catalog isn't valid JSON ({e})"], warns, lines
    if not isinstance(cat, dict):
        return probs + ["catalog must be an object"], warns, lines
    if cat.get("version") != 1:
        probs.append("version must be 1")
    if not isinstance(cat.get("updated"), str) or not re.fullmatch(r"\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z", cat["updated"]):
        warns.append("updated should be a UTC time like 2026-12-23T10:30:00Z")
    items = cat.get("items")
    if not isinstance(items, list):
        return probs + ["items must be a list"], warns, lines
    if len(items) > CATALOG_ITEMS_MAX:
        probs.append(f"{len(items)} items, over {CATALOG_ITEMS_MAX}")
    seen = set()
    retired = retired_ids()
    for i, it in enumerate(items):
        label = it.get("id") if isinstance(it, dict) and isinstance(it.get("id"), str) else f"item {i}"
        p, w = check_catalog_item(it, seen)
        if label in retired:
            p.append("this id was removed and must not come back")
        lines.append((label, p, w))
    return probs, warns, lines


# ------------------------------------------------------------------ command line
def item_folders(all_items, args):
    folders = list(args)
    if all_items:
        if os.path.isdir(ITEMS):
            folders += [os.path.join(ITEMS, d) for d in sorted(os.listdir(ITEMS)) if os.path.isdir(os.path.join(ITEMS, d))]
    return folders


def run_items(folders):
    bad = nprob = nwarn = 0
    for folder in folders:
        meta, probs, warns = check_item(folder)
        label = os.path.basename(os.path.normpath(folder))
        for p in probs:
            print(f"{label}: {p}")
        for w in warns:
            print(f"{label}: warning: {w}")
        bad += bool(probs)
        nprob += len(probs)
        nwarn += len(warns)
    ok = len(folders) - bad
    print(f"checked {len(folders)} items: {ok} ok, {bad} with problems ({nprob} problems, {nwarn} warnings), "
          f"skia compile {'on' if skia else 'off (skia-python not installed)'}")
    return 0 if bad == 0 else 1


def load_bytes(src):
    if src.startswith("https://"):
        req = urllib.request.Request(src, headers={"User-Agent": "cosmetics-validator"})
        with urllib.request.urlopen(req, timeout=60) as r:
            return r.read(CATALOG_MAX + 1)
    with open(src, "rb") as f:
        return f.read()


def run_catalog(raw):
    probs, warns, lines = check_catalog(raw)
    for p in probs:
        print(f"catalog: {p}")
    for w in warns:
        print(f"catalog: warning: {w}")
    bad = 0
    for label, p, w in lines:
        for x in p:
            print(f"{label}: {x}")
        for x in w:
            print(f"{label}: warning: {x}")
        bad += bool(p)
    print(f"checked catalog: {len(lines)} items, {len(lines) - bad} ok, {bad} with problems"
          f"{', catalog itself has problems' if probs else ''}")
    return 0 if not probs and not bad else 1


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("items", nargs="*", help="item folders (items/<Id>)")
    ap.add_argument("--all", action="store_true", help="check every folder under items/")
    ap.add_argument("--catalog", metavar="FILE_OR_URL", help="check a published catalog.json")
    a = ap.parse_args(argv)
    if a.catalog:
        try:
            raw = load_bytes(a.catalog)
        except (OSError, ValueError) as e:
            print(f"catalog: can't read {a.catalog} ({e})")
            return 1
        return run_catalog(raw)
    folders = item_folders(a.all, a.items)
    if not folders:
        ap.error("name item folders, or use --all or --catalog")
    return run_items(folders)


if __name__ == "__main__":
    sys.exit(main())
