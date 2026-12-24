#!/usr/bin/env python3
"""Add (or replace) one Instagram build's DexKit seed in app/src/main/assets/instaeclipse_dexkit_seed.json.

  python3 -I tools/dexkit-seed/add_seed.py EXPORT.json      # a completed-sweep export from the phone
  python3 -I tools/dexkit-seed/add_seed.py --from-log LOG    # or the "(DexKitCache) seedchunk" lines of a logcat

Get the export on a phone running that Instagram build: adb shell setprop debug.instaeclipse.exportcache 1,
clear the module's DexKit cache, start Instagram and wait for the sweep to finish
("(DexKitCache) seedchunkend"). Then run .github/scripts/check-dex-seed.py.
"""
import json, re, sys
from pathlib import Path

SEED = Path(__file__).resolve().parents[2] / "app/src/main/assets/instaeclipse_dexkit_seed.json"


def from_log(text):
    chunks = {}
    for m in re.finditer(r"\(DexKitCache\) seedchunk (\d+) (.*)", text):
        chunks.setdefault(int(m.group(1)), m.group(2))
    end = re.search(r"\(DexKitCache\) seedchunkend (\d+)", text)
    if not end: sys.exit("no seedchunkend line: the sweep didn't finish or the log rotated")
    data = "".join(chunks[k] for k in sorted(chunks))
    if len(data) != int(end.group(1)): sys.exit(f"export is {len(data)} chars, expected {end.group(1)}")
    return json.loads(data)


def main():
    a = sys.argv[1:]
    if len(a) == 2 and a[0] == "--from-log": new = from_log(Path(a[1]).read_text(errors="replace"))
    elif len(a) == 1: new = json.loads(Path(a[0]).read_text())
    else: sys.exit(__doc__)
    key, entries = new.get("key", ""), new.get("entries")
    if not re.fullmatch(r"\d+\|s\d+", key) or not entries: sys.exit(f"not a seed export (key {key!r})")
    if "s_InstallComplete" not in entries: sys.exit("export is from an unfinished sweep (no s_InstallComplete)")
    entries["_v"] = key
    entries.pop("_mod", None)  # a seed is never tied to one module build
    root = json.loads(SEED.read_text())
    seeds = root.get("seeds") if "seeds" in root else [{"key": root["key"], "entries": root["entries"]}]
    seeds = [s for s in seeds if s["key"] != key] + [{"key": key, "entries": entries}]
    seeds.sort(key=lambda s: s["key"])
    root = {"note": root.get("note", ""), "seeds": seeds}
    SEED.write_text(json.dumps(root, ensure_ascii=False, separators=(",", ":")))
    print(f"{key}: {len(entries)} entries; file now has {len(seeds)} seeds")


main()
