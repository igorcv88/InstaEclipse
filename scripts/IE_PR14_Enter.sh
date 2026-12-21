#!/data/data/com.termux/files/usr/bin/bash
# InstaEclipse PR #14 collector. One command, one Enter:
#   bash /sdcard/Download/IE_PR14_Enter.sh
# Starts collecting at once. Use Instagram normally, come back to Termux and press Enter once.
# The TXT holds only aliases (chat=N item=N), stages and counters: no message text, URLs,
# usernames, IDs or file paths. Collector revision: pr14-r3 (module 0.8.8-pr.101 and later).
# r3: the background logcat no longer shares the terminal (it swallowed Enter); Ctrl+C also
# finishes and writes the file.
set -u
umask 077

download=/storage/emulated/0/Download
stamp="$(date +%Y%m%d_%H%M%S)"
rand="$(tr -dc 'A-Za-z0-9' </dev/urandom 2>/dev/null | head -c 6)"
txt="$download/IE_PR14_${stamp}_${rand:-x}.txt"
raw="$(mktemp)"
crash="$(mktemp)"

su -c id >/dev/null 2>&1 || { echo 'Root (su) indisponível no Termux.'; exit 1; }

previous="$(su -c 'getprop log.tag.IEDirectTrace' | tr -d '\r')"
reader=
pidfile=/data/local/tmp/ie_pr14_logcat.pid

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

stop_reader() {
    if [ -n "$reader" ]; then
        # logcat runs as root: stop it as root, then the wrapper exits.
        su -c "kill \$(cat $pidfile) 2>/dev/null; rm -f $pidfile" </dev/null >/dev/null 2>&1
        kill "$reader" 2>/dev/null
        wait "$reader" 2>/dev/null
        reader_exit=$?
        reader=
    fi
}

finish() {
    stop_reader
    su -c "setprop log.tag.IEDirectTrace '${previous//[^a-zA-Z0-9]/}'" >/dev/null 2>&1
    rm -f "$raw" "$crash"
}
trap finish EXIT

: >"$txt"
echo "collector=pr14-r3" >>"$txt"
echo "trace_level=DEBUG" >>"$txt"
snapshot before

su -c 'setprop log.tag.IEDirectTrace DEBUG'
since="$(su -c "date '+%m-%d %H:%M:%S.000'" | tr -d '\r')"
detach=; command -v setsid >/dev/null 2>&1 && detach=setsid
# stdin from /dev/null and its own session: su must never take the terminal away from read.
$detach su -c "echo \$\$ > $pidfile; exec logcat -v threadtime -T '$since' -s IEDirectTrace:D InstaEclipse:I '*:S'" </dev/null >"$raw" 2>/dev/null &
reader=$!
reader_exit=0

printf '\nColeta iniciada às %s.\n' "$(date +%H:%M:%S)"
printf 'Use o Instagram normalmente e reproduza o problema. Depois volte aqui e pressione Enter uma vez.\n'
stty sane 2>/dev/null
stopped=no
trap 'stopped=yes' INT
# Enter or Ctrl+C both end the collection; the file is written either way.
IFS= read -r -s -n 1 _ </dev/tty || true
trap - INT
printf '\nEncerrando…\n'

alive=yes
kill -0 "$reader" 2>/dev/null || alive=no
stop_reader
su -c "logcat -b crash -d -v threadtime" >"$crash" 2>/dev/null
snapshot after
echo "reader_alive_at_end=$alive" >>"$txt"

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

# Crash: only module frames (class:line) of Instagram crashes in this window.
crashes="$(grep -c 'Process: com.instagram.android' "$crash" 2>/dev/null)"
echo "host_crashes_in_buffer=${crashes:-0}" >>"$txt"
grep -oE 'at ps\.reso\.instaeclipse\.[A-Za-z0-9_.$]+\([A-Za-z0-9_]+\.java:[0-9]+\)' "$crash" 2>/dev/null \
    | sed 's/^at /module_frame /' | sort | uniq -c >>"$txt"

echo "events=${events:-0} logcat_exit=${reader_exit}" >>"$txt"

printf 'Coleta encerrada às %s.\n' "$(date +%H:%M:%S)"
printf 'Eventos: %s\n' "${events:-0}"
[ "$alive" = no ] && printf 'ATENÇÃO: o leitor do logcat parou antes do Enter. A coleta pode estar incompleta.\n'
[ "${events:-0}" = 0 ] && printf 'ATENÇÃO: nenhum evento. Confira se o módulo está ativo e o Instagram foi reiniciado após instalar.\n'
printf 'Arquivo: %s\n' "$txt"
