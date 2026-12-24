#!/usr/bin/env python3
"""Publish reviewed cosmetics items to R2 (owner only).

Usage:
  publish.py items/<Id> [...]            dry run: validates, prints the uploads and the catalog changes
  publish.py items/<Id> [...] --yes      validates again, uploads the files, then rewrites catalog.json
  publish.py --all [--yes]               every folder under items/ (examples are skipped)
  publish.py --remove <Id> [--yes]       takes an item out of the catalog and retires the id for good
  publish.py --catalog-only-check        downloads the public catalog.json and runs the validator on it

Options: --include-examples publishes items with "example": true, --diff prints the full JSON diff.

Files go to bucket eclipse-mods under instaeclipse/cosmetics/ with immutable names
(<kind-folder>/<Id>-<sha8>[-<key>].<ext>, preview/<Id>-<sha8>.<ext>, licence/<Id>-<sha8>.txt) and
are never deleted. catalog.json is written last, after a backup to _history/catalog-<UTC time>.json,
so the app never sees a file that isn't there yet. Keys come from ~/keys/r2.env (R2_ACCOUNT,
R2_KEY, R2_SECRET) and are never printed. Standard library only.
"""
import argparse
import datetime
import difflib
import hashlib
import hmac
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

import validate

BUCKET = "eclipse-mods"
PREFIX = "instaeclipse/cosmetics/"
PUBLIC = "https://get.eclipsemods.com/instaeclipse/cosmetics/"
KEYS = os.path.expanduser("~/keys/r2.env")
RETIRED = validate.RETIRED

IMMUTABLE = "public, max-age=31536000, immutable"
CATALOG_CACHE = "public, max-age=300"
CTYPES = {
    "agsl": "text/plain; charset=utf-8", "txt": "text/plain; charset=utf-8", "md": "text/markdown; charset=utf-8",
    "png": "image/png", "jpg": "image/jpeg", "webp": "image/webp",
    "mp4": "video/mp4", "webm": "video/webm", "zip": "application/zip", "json": "application/json",
}


class PublishError(Exception):
    pass


# ------------------------------------------------------------------ R2 (S3 API, SigV4 by hand, as in the worker's fonts.py)
def _keys():
    vals = {}
    try:
        with open(KEYS, encoding="utf-8") as f:
            for line in f:
                k, sep, v = line.strip().partition("=")
                if sep:
                    vals[k.strip()] = v.strip().strip('"').strip("'")
    except OSError:
        raise PublishError(f"The R2 keys file ({KEYS}) isn't readable.")
    if not all(vals.get(k) for k in ("R2_ACCOUNT", "R2_KEY", "R2_SECRET")):
        raise PublishError("The R2 keys file is incomplete (needs R2_ACCOUNT, R2_KEY, R2_SECRET).")
    return vals["R2_ACCOUNT"], vals["R2_KEY"], vals["R2_SECRET"]


def _sign(key, msg):
    return hmac.new(key, msg.encode(), hashlib.sha256).digest()


def r2(method, name, body=b"", ctype=None, cache=None, query=""):
    """One S3 request to BUCKET/PREFIX+name. Returns (status, body); 404 is returned, other errors raise."""
    account, key_id, secret = _keys()
    host = f"{account}.r2.cloudflarestorage.com"
    path = "/" + BUCKET + "/" + urllib.parse.quote(PREFIX + name, safe="/-_.~")
    amz = time.strftime("%Y%m%dT%H%M%SZ", time.gmtime())
    day = amz[:8]
    payload = hashlib.sha256(body).hexdigest()
    hdrs = {"host": host, "x-amz-content-sha256": payload, "x-amz-date": amz}
    if ctype:
        hdrs["content-type"] = ctype
    if cache:
        hdrs["cache-control"] = cache
    signed = ";".join(sorted(hdrs))
    canon = "\n".join([method, path, query, "".join(f"{k}:{hdrs[k]}\n" for k in sorted(hdrs)), signed, payload])
    scope = f"{day}/auto/s3/aws4_request"
    to_sign = "\n".join(["AWS4-HMAC-SHA256", amz, scope, hashlib.sha256(canon.encode()).hexdigest()])
    k = ("AWS4" + secret).encode()
    for part in (day, "auto", "s3", "aws4_request"):
        k = _sign(k, part)
    hdrs["authorization"] = (f"AWS4-HMAC-SHA256 Credential={key_id}/{scope}, SignedHeaders={signed}, "
                             f"Signature={hmac.new(k, to_sign.encode(), hashlib.sha256).hexdigest()}")
    del hdrs["host"]
    url = "https://" + host + path + ("?" + query if query else "")
    req = urllib.request.Request(url, data=body if method == "PUT" else None, method=method, headers=hdrs)
    try:
        with urllib.request.urlopen(req, timeout=120) as r:
            return r.status, r.read()
    except urllib.error.HTTPError as e:
        if e.code == 404:
            return 404, b""
        raise PublishError(f"R2 refused the {method} of {name} ({e.code}).")
    except (urllib.error.URLError, OSError) as e:
        raise PublishError(f"R2 couldn't be reached ({type(e).__name__}).")


def public_get(name):
    """GET from the public site; (status, body), 404 returned."""
    req = urllib.request.Request(PUBLIC + name, headers={"User-Agent": "cosmetics-publish", "Cache-Control": "no-cache"})
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            return r.status, r.read()
    except urllib.error.HTTPError as e:
        if e.code == 404:
            return 404, b""
        raise PublishError(f"{PUBLIC}{name} answered {e.code}.")
    except (urllib.error.URLError, OSError) as e:
        raise PublishError(f"{PUBLIC} couldn't be reached ({type(e).__name__}).")


# ------------------------------------------------------------------ plan
def utc_now():
    return datetime.datetime.now(datetime.timezone.utc).replace(microsecond=0)


def retired_list():
    try:
        with open(RETIRED, encoding="utf-8") as f:
            data = json.load(f)
        return data if isinstance(data, list) else []
    except (OSError, ValueError):
        return []


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def plan_item(folder):
    """(catalog entry without "added", [upload dicts]) for a validated item folder."""
    with open(os.path.join(folder, "item.json"), encoding="utf-8") as f:
        meta = json.load(f)
    iid, kind = meta["id"], meta["kind"]
    uploads, files, by_local = [], {}, {}
    for key, local in meta["files"].items():
        src = os.path.join(folder, local)
        sha = sha256_file(src)
        ext = validate.ext_of(local)
        if key == "preview":
            name = f"preview/{iid}-{sha[:8]}.{ext}"
        elif key == "main":
            name = f"{validate.kind_folder(kind)}/{iid}-{sha[:8]}.{ext}"
        else:  # small ring program and textures live with the shaders
            name = f"shader/{iid}-{sha[:8]}-{re.sub(r'[^a-z0-9]', '', key.lower())}.{ext}"
        size = os.path.getsize(src)
        files[key] = {"path": name, "sha256": sha, "size": size}
        by_local[local] = name
        uploads.append({"name": name, "src": src, "size": size, "sha": sha, "ctype": CTYPES.get(ext, "application/octet-stream")})
    entry = {
        "id": iid, "kind": kind, "title": meta["title"], "author": meta["author"], "licence": meta["licence"],
    }
    lic = os.path.join(folder, "LICENCE.txt")
    if os.path.isfile(lic):
        sha = sha256_file(lic)
        name = f"licence/{iid}-{sha[:8]}.txt"
        entry["licence_file"] = name
        uploads.append({"name": name, "src": lic, "size": os.path.getsize(lic), "sha": sha, "ctype": CTYPES["txt"]})
    params = json.loads(json.dumps(meta.get("params", {})))
    if isinstance(params.get("small"), str):
        params["small"] = by_local[params["small"]]
    u = params.get("uniforms")
    if isinstance(u, dict):
        for v in u.values():
            v["file"] = by_local[v["file"]]
    elif isinstance(u, list):
        for v in u:
            v["file"] = by_local[v["file"]]
    entry.update({"tags": meta.get("tags", []), "min_module": meta["min_module"], "files": files, "params": params})
    return entry, uploads


def load_catalog(raw):
    if raw is None:
        return {"version": 1, "updated": None, "items": []}
    cat = json.loads(raw.decode("utf-8"))
    if not isinstance(cat, dict) or not isinstance(cat.get("items"), list):
        raise PublishError("The current catalog.json isn't in the expected shape; fix it by hand first.")
    return cat


def merge(cat, entries, removes, today):
    """New catalog dict and the change lines."""
    items = [dict(it) for it in cat["items"]]
    index = {it.get("id"): i for i, it in enumerate(items)}
    changes = []
    for e in entries:
        i = index.get(e["id"])
        if i is None:
            new = dict(e)
            new["added"] = today
            items.append(_order(new))
            index[e["id"]] = len(items) - 1
            changes.append(f"  new     {e['id']} ({e['kind']})")
        else:
            old = items[i]
            new = dict(e)
            new["added"] = old.get("added", today)
            new = _order(new)
            diff = sorted(k for k in set(old) | set(new) if old.get(k) != new.get(k))
            if diff:
                items[i] = new
                changes.append(f"  update  {e['id']}: {', '.join(diff)}")
            else:
                changes.append(f"  same    {e['id']}")
    for rid in removes:
        if rid in index:
            items = [it for it in items if it.get("id") != rid]
            index = {it.get("id"): i for i, it in enumerate(items)}
            changes.append(f"  remove  {rid} (its id is retired; files stay in the bucket)")
        else:
            changes.append(f"  retire  {rid} (not in the catalog; the id is retired)")
    return {"version": 1, "updated": cat.get("updated"), "items": items}, changes


ORDER = ("id", "kind", "title", "author", "licence", "licence_file", "tags", "min_module", "added", "files", "params")


def _order(e):
    return {k: e[k] for k in ORDER if k in e} | {k: v for k, v in e.items() if k not in ORDER}


def dumps(cat):
    return (json.dumps(cat, indent=2, ensure_ascii=False) + "\n").encode("utf-8")


# ------------------------------------------------------------------ main
def catalog_only_check():
    st, raw = public_get("catalog.json")
    if st == 404:
        print("catalog: not published yet (404)")
        return 0
    print(f"catalog: {len(raw)} bytes from {PUBLIC}catalog.json")
    return validate.run_catalog(raw)


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("items", nargs="*", help="item folders (items/<Id>)")
    ap.add_argument("--all", action="store_true", help="every folder under items/")
    ap.add_argument("--yes", action="store_true", help="really upload and write the catalog (default: dry run)")
    ap.add_argument("--remove", action="append", default=[], metavar="ID", help="take an id out of the catalog and retire it")
    ap.add_argument("--include-examples", action="store_true", help="also publish items marked \"example\": true")
    ap.add_argument("--diff", action="store_true", help="print the full JSON diff of catalog.json")
    ap.add_argument("--catalog-only-check", action="store_true", help="validate the public catalog.json and stop")
    a = ap.parse_args(argv)

    try:
        if a.catalog_only_check:
            return catalog_only_check()
        folders = validate.item_folders(a.all, a.items)
        if not folders and not a.remove:
            ap.error("name item folders, --all, or --remove ID")
        for rid in a.remove:
            if not validate.ID_RE.match(rid):
                raise PublishError(f"--remove {rid!r} isn't a valid id")
        retired = {e["id"] if isinstance(e, dict) else e for e in retired_list()}

        # 1. validate (again) and plan
        entries, uploads, failed = [], [], False
        for folder in folders:
            label = os.path.basename(os.path.normpath(folder))
            meta, probs, warns = validate.check_item(folder)
            for w in warns:
                print(f"{label}: warning: {w}")
            if meta and meta.get("example") and not a.include_examples:
                print(f"{label}: skipped (example item; --include-examples publishes it)")
                continue
            if meta and meta.get("id") in retired:
                probs = probs + ["this id was removed before and can't be published again"]
            if meta and meta.get("id") in a.remove:
                probs = probs + ["is both published and removed in the same run"]
            for p in probs:
                print(f"{label}: {p}")
            if probs:
                failed = True
                continue
            e, u = plan_item(folder)
            entries.append(e)
            uploads += u
        if failed:
            print("Nothing was published: fix the problems above first.")
            return 1

        # 2. the current catalog
        if a.yes:
            st, raw = r2("GET", "catalog.json")
            source = "R2"
        else:
            try:
                st, raw = public_get("catalog.json")
                source = PUBLIC + "catalog.json"
            except PublishError as e:
                print(f"note: {e} Comparing against an empty catalog.")
                st, raw, source = 404, b"", "nowhere"
        old_raw = raw if st != 404 else None
        cat = load_catalog(old_raw)
        print(f"Current catalog: {len(cat['items'])} items ({'not published yet' if old_raw is None else 'from ' + source})")

        # 3. merge and check the result like the app would
        now = utc_now()
        new_cat, changes = merge(cat, entries, a.remove, now.date().isoformat())
        new_cat["updated"] = now.strftime("%Y-%m-%dT%H:%M:%SZ")
        body = dumps(new_cat)
        probs, warns, lines = validate.check_catalog(body)
        bad = probs + [f"{lbl}: {p}" for lbl, ps, _ in lines for p in ps]
        if bad:
            for p in bad:
                print(f"new catalog: {p}")
            print("Nothing was published: the new catalog wouldn't pass the app's checks.")
            return 1

        print("Catalog changes:")
        for c in changes:
            print(c)
        if a.diff:
            old_txt = dumps(dict(cat, updated=new_cat["updated"])).decode() if old_raw is not None else ""
            sys.stdout.writelines(difflib.unified_diff(old_txt.splitlines(True), body.decode().splitlines(True),
                                                       "catalog.json (now)", "catalog.json (new)"))
        total = sum(u["size"] for u in uploads)
        print(f"Uploads ({len(uploads)} files, {total / 1024:.0f} KB, Cache-Control: {IMMUTABLE}):")
        for u in uploads:
            print(f"  {PREFIX}{u['name']}  {u['size']} bytes  {u['ctype']}")
        print(f"Then: {PREFIX}_history/catalog-<UTC time>.json (backup), {PREFIX}catalog.json "
              f"({len(body)} bytes, {len(new_cat['items'])} items, Cache-Control: {CATALOG_CACHE})")
        if a.remove:
            print(f"retired.json gets: {', '.join(a.remove)}")
        if not a.yes:
            print("Dry run: nothing uploaded. Add --yes to publish.")
            return 0
        if all(c.startswith("  same") for c in changes):
            print("Nothing changed; catalog.json left as it is.")
            return 0

        # 4. upload files (immutable names: an existing one is the same bytes), backup, catalog last
        for u in uploads:
            st, _ = r2("HEAD", u["name"])
            if st == 200:
                print(f"  exists   {u['name']}")
                continue
            with open(u["src"], "rb") as f:
                data = f.read()
            if hashlib.sha256(data).hexdigest() != u["sha"]:
                raise PublishError(f"{u['src']} changed while publishing; run again.")
            r2("PUT", u["name"], data, u["ctype"], IMMUTABLE)
            print(f"  uploaded {u['name']}")
        if old_raw is not None:
            backup = f"_history/catalog-{now.strftime('%Y%m%dT%H%M%SZ')}.json"
            r2("PUT", backup, old_raw, "application/json", "no-store")
            print(f"  backup   {backup}")
        r2("PUT", "catalog.json", body, "application/json", CATALOG_CACHE)
        print(f"  wrote    catalog.json ({len(new_cat['items'])} items)")
        if a.remove:
            lst = retired_list()
            have = {e["id"] if isinstance(e, dict) else e for e in lst}
            for rid in a.remove:
                if rid not in have:
                    lst.append({"id": rid, "removed": now.date().isoformat()})
            with open(RETIRED, "w", encoding="utf-8", newline="\n") as f:
                json.dump(lst, f, indent=2)
                f.write("\n")
            print("  retired.json updated: commit it to the repo")
        print("Published.")
        return 0
    except PublishError as e:
        print(f"error: {e}")
        return 1


if __name__ == "__main__":
    sys.exit(main())
