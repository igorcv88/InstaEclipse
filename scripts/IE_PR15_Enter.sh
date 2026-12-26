#!/data/data/com.termux/files/usr/bin/bash
# InstaEclipse PR #15 collector (UI/Glass + Downloads + Stories + Profile + Direct 460).
# One command, one Enter:
#   bash /sdcard/Download/IE_PR15_Enter.sh
# Starts collecting immediately. Reproduce the flows in Instagram (Feed, Reels, Comments,
# Save sheet, Stories + More menu, Profile + scrolled tabs + menus, Direct inbox + chat
# with view-once / unsent messages), then return to Termux and press Enter once.
set -u
umask 077

download=/storage/emulated/0/Download
stamp="$(date +%Y%m%d_%H%M%S)"
rand="$(tr -dc 'A-Za-z0-9' </dev/urandom 2>/dev/null | head -c 6)"
txt="$download/IE_PR15_${stamp}_${rand:-x}.txt"
raw="$(mktemp)"
crash="$(mktemp)"

su -c id >/dev/null 2>&1 || { echo 'Root (su) indisponível no Termux.'; exit 1; }

previous="$(su -c 'getprop log.tag.IEDirectTrace' | tr -d '\r')"
reader=
pidfile=/data/local/tmp/ie_pr15_logcat.pid

snapshot() {
    local label="$1"
    {
        echo "snapshot=$label"
        su -c 'dumpsys package com.instagram.android' | grep -m2 -E 'versionCode|versionName' | sed 's/^ *//; s/ minSdk.*//'
        su -c 'dumpsys package ps.reso.instaeclipse' | grep -m2 -E 'versionCode|versionName' | sed 's/^ *//; s/ minSdk.*//'
        echo "wm_size=$(su -c 'wm size' 2>/dev/null | tr '\n' ' ' | tr -d '\r')"
        echo "wm_density=$(su -c 'wm density' 2>/dev/null | tr '\n' ' ' | tr -d '\r')"
        for db in /data/user/0/com.instagram.android/databases/ie_unsent.db \
                  /data/user/0/ps.reso.instaeclipse/databases/direct_mirror.db \
                  /data/user/0/ps.reso.instaeclipse/databases/media_library.db; do
            name="$(basename "$db" .db)"
            size="$(su -c "stat -c %s '$db' 2>/dev/null" | tr -d '\r')"
            echo "${name}_bytes=${size:-absent}"
        done
    } >>"$txt"
}

stop_reader() {
    if [ -n "$reader" ]; then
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
echo "collector=pr15-r1" >>"$txt"
echo "trace_level=DEBUG" >>"$txt"
snapshot before

su -c 'setprop log.tag.IEDirectTrace DEBUG'
since="$(su -c "date '+%m-%d %H:%M:%S.000'" | tr -d '\r')"
detach=; command -v setsid >/dev/null 2>&1 && detach=setsid
$detach su -c "echo \$\$ > $pidfile; exec logcat -v threadtime -T '$since' -s IEDirectTrace:D InstaEclipse:I InstaEclipse:E '*:S'" </dev/null >"$raw" 2>/dev/null &
reader=$!
reader_exit=0

printf '\nColeta PR15 iniciada às %s.\n' "$(date +%H:%M:%S)"
printf 'Teste no Instagram: Feed (Reels + download), Reels (comentários foto/vídeo + salvar), Stories (reply + menu), Perfil (abas + menus) e Directs (lista + efêmeras/desenviadas).\n'
printf 'Depois volte aqui e pressione Enter uma vez.\n'
stty sane 2>/dev/null
stopped=no
trap 'stopped=yes' INT
IFS= read -r -s -n 1 _ </dev/tty || true
trap - INT
printf '\nEncerrando…\n'

alive=yes
kill -0 "$reader" 2>/dev/null || alive=no
stop_reader
su -c "logcat -b crash -d -v threadtime" >"$crash" 2>/dev/null
snapshot after
echo "reader_alive_at_end=$alive" >>"$txt"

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
    if (tag ~ /^InstaEclipse/ && line ~ /(Glass|FullScreenStory|DownloadButtons|ProfileMenu|Theme|UnsentLog|KeepUnsent|UnsentMarker|ViewOnceMedia|VOBadge|SeenAfterKeep|MediaLibrary|Mirror|IgNames)/) {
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

echo "events=${events:-0} logcat_exit=${reader_exit}" >>"$txt"

printf 'Coleta encerrada às %s.\n' "$(date +%H:%M:%S)"
printf 'Eventos: %s\n' "${events:-0}"
[ "$alive" = no ] && printf 'ATENÇÃO: o leitor do logcat parou antes do Enter. A coleta pode estar incompleta.\n'
[ "${events:-0}" = 0 ] && printf 'ATENÇÃO: nenhum evento. Confira se o módulo está ativo e o Instagram foi reiniciado após instalar.\n'
printf 'Arquivo: %s\n' "$txt"
