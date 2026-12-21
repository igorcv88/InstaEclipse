#!/data/data/com.termux/files/usr/bin/bash
# Recovers a collection whose Enter never arrived (collector pr14-r2). Run it in a NEW Termux
# session while the stuck one is still open:  bash /sdcard/Download/IE_PR14_Recover.sh
# Source, in order: the stuck collector's raw temp file; otherwise Android's log buffer.
# Same privacy filter as IE_PR14_Enter.sh: aliases and counters only.
set -u
umask 077
download=/storage/emulated/0/Download
stamp="$(date +%Y%m%d_%H%M%S)"
rand="$(tr -dc 'A-Za-z0-9' </dev/urandom 2>/dev/null | head -c 6)"
txt="$download/IE_PR14_${stamp}_${rand:-x}_recovered.txt"
raw="$(mktemp)"
crash="$(mktemp)"
trap 'rm -f "$raw" "$crash"' EXIT
su -c id >/dev/null 2>&1 </dev/null || { echo 'Root (su) indisponível no Termux.'; exit 1; }

snapshot() {
    local label="$1"
    {
        echo "snapshot=$label"
        su -c 'dumpsys package com.instagram.android' | grep -m2 -E 'versionCode|versionName' | sed 's/^ *//; s/ minSdk.*//'
        su -c 'dumpsys package ps.reso.instaeclipse' | grep -m2 -E 'versionCode|versionName' | sed 's/^ *//; s/ minSdk.*//'
        for db in /data/user/0/com.instagram.android/databases/ie_unsent.db \
                  /data/user/0/ps.reso.instaeclipse/databases/direct_mirror.db \
                  /data/user/0/ps.reso.instaeclipse/databases/media_library.db; do
            name="$(basename "$db" .db)"
            size="$(su -c "stat -c %s '$db' 2>/dev/null" | tr -d '\r')"
            echo "${name}_bytes=${size:-absent}"
        done
        if su -c 'command -v sqlite3' >/dev/null 2>&1; then
            echo "history_schema=$(su -c "sqlite3 -readonly /data/user/0/com.instagram.android/databases/ie_unsent.db 'PRAGMA user_version'" 2>/dev/null | tr -d '\r')"
            echo "history_rows,with_payload,unassigned=$(su -c "sqlite3 -readonly /data/user/0/com.instagram.android/databases/ie_unsent.db \"SELECT count(*)||','||sum(json IS NOT NULL)||','||sum(account='' OR sender='') FROM history\"" 2>/dev/null | tr -d '\r')"
        fi
    } >>"$txt"
}


source=
for f in $(ls -t "${TMPDIR:-$PREFIX/tmp}"/tmp.* 2>/dev/null); do
    [ "$f" = "$raw" ] && continue
    if grep -q 'IEDirectTrace' "$f" 2>/dev/null; then cp "$f" "$raw"; source=collector_temp; break; fi
done
if [ -z "$source" ]; then
    su -c "logcat -d -v threadtime -s IEDirectTrace:D InstaEclipse:I '*:S'" </dev/null >"$raw" 2>/dev/null
    source=log_buffer
fi
su -c "logcat -b crash -d -v threadtime" </dev/null >"$crash" 2>/dev/null

: >"$txt"
echo "collector=pr14-r3-recover source=$source" >>"$txt"
echo "trace_level=DEBUG" >>"$txt"
snapshot after

# Aliases become small numbers; PIDs become process=N; only whitelisted module lines are kept and
# every long digit run is masked, so ids, keys and timestamps from payloads never reach the file.
awk '
function num(map, key, prefix,    v) { if (!(key in map)) { map[key] = ++counter[prefix] } return map[key] }
{
    time = $2; pid = $3; tag = $6
    proc = num(P, pid, "p")
    line = $0
    if (tag ~ /^IEDirectTrace/) {
        rest = substr(line, index(line, "IEDirectTrace:") + 15)
        out = ""
        n = split(rest, f, " ")
        for (i = 1; i <= n; i++) {
            if (f[i] ~ /^thread=/) { out = out " chat=" num(C, substr(f[i], 8), "c"); continue }
            if (f[i] ~ /^part=/)   { out = out " item=" num(C, substr(f[i], 6), "c"); continue }
            if (f[i] ~ /^parent=/ || f[i] ~ /^copy=/) continue
            out = out " " f[i]
        }
        printf "%s process=%d %s\n", time, proc, substr(out, 2)
        events++
        next
    }
    if (tag ~ /^InstaEclipse/ && line ~ /(UnsentLog|KeepUnsent|UnsentMarker|ViewOnceMedia|VOBadge|SeenAfterKeep|SeenAfter|MediaLibrary|Mirror)/) {
        rest = substr(line, index(line, "InstaEclipse:") + 14)
        gsub(/[0-9]{5,}/, "#", rest)
        gsub(/keys=\[[^]]*\]/, "keys=[…]", rest)
        printf "%s process=%d module %s\n", time, proc, rest
        events++
    }
}
END { print "events=" events + 0 > "/dev/stderr" }
' "$raw" >>"$txt" 2>"$raw.count"
events="$(sed -n 's/^events=//p' "$raw.count")"
rm -f "$raw.count"
crashes="$(grep -c 'Process: com.instagram.android' "$crash" 2>/dev/null)"
echo "host_crashes_in_buffer=${crashes:-0}" >>"$txt"
grep -oE 'at ps\.reso\.instaeclipse\.[A-Za-z0-9_.$]+\([A-Za-z0-9_]+\.java:[0-9]+\)' "$crash" 2>/dev/null \
    | sed 's/^at /module_frame /' | sort | uniq -c >>"$txt"
echo "events=${events:-0}" >>"$txt"
printf 'Fonte: %s\nEventos: %s\nArquivo: %s\n' "$source" "${events:-0}" "$txt"
[ "${events:-0}" = 0 ] && printf 'ATENÇÃO: nenhum evento recuperado.\n'
printf 'Agora pode fechar a sessão travada do Termux.\n'
