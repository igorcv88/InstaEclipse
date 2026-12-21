#!/data/data/com.termux/files/usr/bin/bash
# Run in Termux. Only summary.txt may be shared. Keep the private directory on this device.
set -eu
umask 077
PY=$(command -v python3) || { echo 'Termux: pkg install python'; exit 1; }
case "$PY" in /data/data/com.termux/files/usr/bin/python3|/data/user/0/com.termux/files/usr/bin/python3) ;; *) echo 'Use Termux Python'; exit 1;; esac
out=$(mktemp -d "$HOME/ie-check.XXXXXXXX")
echo "Resumo: $out/summary.txt"
su -c "$PY -I -B -" >"$out/summary.txt" <<'PYTHON' || { cat "$out/summary.txt"; exit 1; }
import hashlib,os,re,sqlite3,subprocess,tempfile,collections,json,time
from pathlib import Path
assert os.getuid()==0
os.umask(0o077)
dst=Path(tempfile.mkdtemp(prefix="ie-private-",dir="/data/local/tmp"))
print("PRIVATE local only:",dst)
ig=Path("/data/user/0/com.instagram.android")
app=Path("/data/user/0/ps.reso.instaeclipse")
def digest(p):
    h=hashlib.sha256()
    with p.open("rb") as stream:
        for data in iter(lambda:stream.read(1048576),b""):h.update(data)
    return h.hexdigest()
crash=subprocess.run(["/system/bin/logcat","-b","crash","-d","-v","threadtime"],capture_output=True)
blocks=re.split(rb'(?m)(?=^.*?FATAL EXCEPTION:)',crash.stdout)
host=[b for b in blocks if b'FATAL EXCEPTION:' in b and b'Process: com.instagram.android,' in b]
(dst/"private-crash.log").write_bytes(b"".join(host))
print("host_crashes",len(host),"logcat_exit",crash.returncode)
for block in host:
    for frame in re.findall(rb'\bat ([\w.$]+)\([^)]*?:(\d+)\)',block):
        if frame[0].startswith(b"ps.reso.instaeclipse."):print("module_frame",frame[0].decode(),int(frame[1]))
log=subprocess.run(["/system/bin/logcat","-d","-s","InstaEclipse","IEDirectTrace"],capture_output=True)
print("events",dict(collections.Counter(v.decode() for v in re.findall(rb'\b(inserted|already_present|invalid_scope|unsupported_type|serialize_failed|commit_failed|migration_committed|read_failed|lookup_confirmed|rendered|native_route|stale|source_unavailable)\b',log.stdout))))
errors=0
for suffix in ("",".bak",".new"):
    p=ig/"files"/("ie_unsent_log.json"+suffix)
    if not p.exists():print("legacy"+suffix,"absent");continue
    q=dst/p.name
    q.write_bytes(p.read_bytes())
    if digest(p)!=digest(q):errors+=1;print("legacy_changed");continue
    try:print("legacy"+suffix,"rows",len(json.loads(q.read_bytes())))
    except ValueError:print("legacy unreadable");errors+=1
for p in (ig/"databases/ie_unsent.db",app/"databases/direct_mirror.db",app/"databases/media_library.db"):
    if not p.exists():
        print(p.name,"absent")
        if p.name=="ie_unsent.db":errors+=1
        continue
    try:
        src=sqlite3.connect(p.as_uri()+"?mode=ro",uri=True,timeout=5)
        src.execute("PRAGMA query_only=ON")
        q=dst/p.name
        db=sqlite3.connect(q)
        deadline=time.monotonic()+180
        def progress(*args):
            if time.monotonic()>deadline:raise TimeoutError()
        src.backup(db,pages=256,progress=progress)
        src.close()
        ok=db.execute("PRAGMA integrity_check").fetchall()==[("ok",)]
        print(p.name,"version",db.execute("PRAGMA user_version").fetchone()[0],"integrity",ok,"fk_errors",len(db.execute("PRAGMA foreign_key_check").fetchall()))
        if not ok:raise ValueError()
        if p.name=="ie_unsent.db":
            print("history total,unassigned",db.execute("SELECT count(*),sum(account='' OR sender='') FROM history").fetchone())
            print("categories",db.execute("SELECT CASE WHEN kind IN ('legacy','text','media','media_share','clip','clips','raven_media','visual_media') THEN kind ELSE 'other' END,count(*) FROM history GROUP BY 1").fetchall())
        elif p.name=="direct_mirror.db":print("mirror rows",db.execute("SELECT count(*) FROM messages").fetchone()[0])
        else:
            root=app/"files/media_library/blobs"
            refs=set()
            counts=collections.Counter()
            for sha,size in db.execute("SELECT sha256,size_bytes FROM blobs"):
                if not re.fullmatch("[0-9a-f]{64}",sha):counts["invalid"]+=1;continue
                path=root/sha[:2]/sha
                refs.add(path)
                counts["missing" if not path.is_file() else "bad_size" if path.stat().st_size!=size else "bad_hash" if digest(path)!=sha else "verified"]+=1
            print("catalog",dict(counts),"unreferenced_files",sum(p.is_file() and p not in refs for p in root.glob("*/*")))
            print("broken_links",db.execute("SELECT count(*) FROM items i LEFT JOIN blobs b ON b.sha256=i.sha256 WHERE b.sha256 IS NULL").fetchone()[0],"unlinked_blobs",db.execute("SELECT count(*) FROM blobs b WHERE NOT EXISTS(SELECT 1 FROM items i WHERE i.sha256=b.sha256)").fetchone()[0])
        db.close()
    except Exception as e:print(p.name,"failed",type(e).__name__);errors+=1
files=[f for f in dst.iterdir() if f.is_file()]
manifest={f.name:digest(f) for f in files}
(dst/"manifest.json").write_text(json.dumps(manifest))
if any(digest(dst/k)!=h for k,h in manifest.items()):errors+=1
print("backup_errors",errors,"manifest_sha256",digest(dst/"manifest.json"))
raise SystemExit(int(bool(errors)))
PYTHON
cat "$out/summary.txt"
