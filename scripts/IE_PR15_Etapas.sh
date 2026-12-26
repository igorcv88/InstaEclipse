#!/data/data/com.termux/files/usr/bin/bash
# InstaEclipse PR #15 — Coletor avançado por etapas independentes [pr15-etapas-r5].
# Uso interativo:   bash ~/IE_PR15_Etapas.sh
# Uso direto:       bash ~/IE_PR15_Etapas.sh 7        (ou: 1 2 3 4 5 6 7)
set -u
umask 077

download=/storage/emulated/0/Download
stamp="$(date +%Y%m%d_%H%M%S)"
rand="$(tr -dc 'A-Za-z0-9' </dev/urandom 2>/dev/null | head -c 6)"
txt="$download/IE_PR15_etapas_${stamp}_${rand:-x}.txt"

su -c id </dev/null >/dev/null 2>&1 || { echo 'Root (su) indisponível no Termux.'; exit 1; }

LOG_MIRROR="/data/user/0/ps.reso.instaeclipse/files/ig_logs/com.instagram.android.log"
LOG_HOST="/data/user/0/com.instagram.android/files/instaeclipse_logging.log"

wait_key() {
    local _out="$1"
    stty sane </dev/tty 2>/dev/null || true
    local _k=""
    IFS= read -r -n 1 _k </dev/tty || return 1
    printf '\n'
    printf -v "$_out" '%s' "$_k"
}

wait_enter() {
    stty sane </dev/tty 2>/dev/null || true
    local _k=""
    IFS= read -r -s -n 1 _k </dev/tty || true
    printf '\n'
}

pick_log_file() {
    if su -c "test -s '$LOG_MIRROR'" </dev/null 2>/dev/null; then
        echo "$LOG_MIRROR"
    elif su -c "test -s '$LOG_HOST'" </dev/null 2>/dev/null; then
        echo "$LOG_HOST"
    else
        echo ""
    fi
}

log_line_count() {
    local f="$1"
    [ -z "$f" ] && { echo 0; return; }
    su -c "wc -l < '$f' 2>/dev/null" </dev/null | tr -d ' \r'
}

dump_internal_log_delta() {
    local f="$1" start_line="$2"
    if [ -z "$f" ]; then
        echo "internal_log=absent"
        su -c "ls -la /data/user/0/ps.reso.instaeclipse/files/ig_logs /data/user/0/com.instagram.android/files/instaeclipse_logging.log 2>&1" </dev/null | head -n 10
        return
    fi
    local now_line
    now_line="$(log_line_count "$f")"
    echo "internal_log_file=$(basename "$f") lines_before=$start_line lines_after=$now_line"
    if [ "${now_line:-0}" -gt "${start_line:-0}" ]; then
        su -c "sed -n '$((start_line + 1)),${now_line}p' '$f' 2>/dev/null" </dev/null \
            | sed -E 's/[0-9]{7,}/#/g' | tail -n 180
    else
        echo "(sem novas linhas nesta etapa; últimas 60 linhas relevantes:)"
        su -c "tail -n 300 '$f' 2>/dev/null" </dev/null \
            | grep -E '(Glass|FullScreenStory|DownloadButtons|ProfileMenu|Theme|Unsent|ViewOnce|MediaLibrary|DirectInline|IgNames|ERROR|⚠️|❌)' \
            | sed -E 's/[0-9]{7,}/#/g' | tail -n 60
    fi
}

dump_screen_state() {
    local stage_name="$1"
    echo "--- ACTIVITY TOP & VIEW HIERARCHY ($stage_name) ---"
    su -c "dumpsys activity top 2>/dev/null" </dev/null | awk '
        /ACTIVITY com\.instagram\.android/ { in_ig=1; print; next }
        /ACTIVITY / && !/com\.instagram\.android/ { in_ig=0 }
        in_ig && /View Hierarchy:/ { in_vh=1; next }
        in_vh && /Looper / { in_vh=0 }
        in_vh && /(profile_action_bar|profile_tabs_container|tab_appbar|profile_header_container|action_bar_container|direct_inbox|inbox_|message_list|direct_thread|LithoView|ComposeView|MetaComposeView|AndroidComposeView|bottom_sheet_container|layout_container_bottom_sheet|reel_view_group|reel_viewer_|viewer_reel_item_toolbar|message_composer_container|toolbar_buttons_container|clips_viewer_view_pager|clips_video_container|clips_ufi_component|tab_bar|ig_tab|PopupDecorView|CardView|SurfaceView|TextureView|TabLayout|RecyclerView|FrameLayout.*message)/ {
            gsub(/[0-9]{7,}/, "#")
            print
            n++
            if (n >= 260) exit
        }
    '
    echo "--- WINDOWS (Popup/Dialog/Main/Blur) ---"
    su -c "dumpsys window windows 2>/dev/null" </dev/null \
        | grep -E 'Window #|mHasSurface|mFrame=|mAttrs=|mViewVisibility|blurBehind|dimAmount|alpha=|com\.instagram\.android|PopupWindow' \
        | head -n 70
    echo "--- UIAUTOMATOR SUMMARY ($stage_name) ---"
    local xml=/data/local/tmp/ie_ui_dump.xml
    su -c "rm -f $xml; uiautomator dump $xml >/dev/null 2>&1 && cat $xml" </dev/null 2>/dev/null \
        | grep -oE '<node [^>]*>' \
        | grep -E '(download|save|like|comment|more|tab|profile|inbox|reel|story|sheet|composer|toolbar|action_bar|Photo|Video|visual|ephemeral|direct|message)' \
        | sed -E 's/text="[^"]*"/text="..."/g' \
        | head -n 80 || echo "(uiautomator indisponível)"
    su -c "rm -f $xml" </dev/null 2>/dev/null
    echo "--- GFXINFO JANK SUMMARY ($stage_name) ---"
    su -c "dumpsys gfxinfo com.instagram.android 2>/dev/null" </dev/null \
        | grep -E 'Total frames rendered|Janky frames|50th percentile|90th percentile|95th percentile|99th percentile|Number Missed Vsync|Number Slow UI thread|Number Slow bitmap' \
        | head -n 15
}

HAS_CLI_STAGES=0
[ "$#" -gt 0 ] && HAS_CLI_STAGES=1
SELECTED_STAGES=" $* "

stage_wanted() {
    local num="$1"
    local prompt="$2"
    if [ "$HAS_CLI_STAGES" = "1" ]; then
        case "$SELECTED_STAGES" in
            *" $num "*|*" all "*) return 0 ;;
            *) return 1 ;;
        esac
    fi
    local key=""
    while true; do
        printf '\n%s — capturar? [aperte s ou n]: ' "$prompt"
        if ! wait_key key; then
            printf '(não foi possível ler /dev/tty; use: bash ~/IE_PR15_Etapas.sh 7)\n'
            return 1
        fi
        case "$key" in
            s|S|y|Y) return 0 ;;
            n|N) return 1 ;;
            *) printf 'Aperte apenas s (sim) ou n (não).\n' ;;
        esac
    done
}

run_visual_stage() {
    local title="$1"
    local hint="$2"
    local wait_sec="${3:-6}"
    local lf start_l raw pidfile since reader detach
    lf="$(pick_log_file)"
    start_l="$(log_line_count "$lf")"
    raw="$(mktemp)"
    pidfile=/data/local/tmp/ie_pr15_stage.pid
    since="$(su -c "date '+%m-%d %H:%M:%S.000'" </dev/null | tr -d '\r')"
    detach=; command -v setsid >/dev/null 2>&1 && detach=setsid
    $detach su -c "echo \$\$ > $pidfile; exec logcat -v threadtime -T '$since' -s InstaEclipse:V IEDirectTrace:D AndroidRuntime:E '*:S'" </dev/null >"$raw" 2>/dev/null &
    reader=$!

    printf '\n==> [%s]\n%s\n' "$title" "$hint"
    printf 'Aperte qualquer tecla aqui e mude para o Instagram (captura automática em %ds)... ' "$wait_sec"
    wait_enter
    for i in $(seq "$wait_sec" -1 1); do
        printf '%d... ' "$i"
        sleep 1
    done
    printf '\nCapturando [%s]...\n' "$title"
    {
        echo ""
        echo "========================================"
        echo "ETAPA: $title ($(date +%H:%M:%S))"
        echo "========================================"
        dump_screen_state "$title"
        echo "--- LOG INTERNO ($title) ---"
        dump_internal_log_delta "$lf" "$start_l"
    } >>"$txt"

    su -c "kill \$(cat $pidfile) 2>/dev/null; rm -f $pidfile" </dev/null >/dev/null 2>&1
    kill "$reader" 2>/dev/null
    wait "$reader" 2>/dev/null
    {
        echo "--- LOGCAT ($title) ---"
        sed -E 's/[0-9]{7,}/#/g' "$raw" | tail -n 80
    } >>"$txt"
    rm -f "$raw"
    printf 'Captura [%s] concluída! Pode voltar ao Termux.\n' "$title"
}

run_direct_stage() {
    local lf start_l raw pidfile since previous reader detach
    lf="$(pick_log_file)"
    start_l="$(log_line_count "$lf")"
    raw="$(mktemp)"
    pidfile=/data/local/tmp/ie_pr15_direct.pid
    previous="$(su -c 'getprop log.tag.IEDirectTrace' </dev/null | tr -d '\r')"
    su -c 'setprop log.tag.IEDirectTrace DEBUG' </dev/null
    since="$(su -c "date '+%m-%d %H:%M:%S.000'" </dev/null | tr -d '\r')"
    detach=; command -v setsid >/dev/null 2>&1 && detach=setsid
    $detach su -c "echo \$\$ > $pidfile; exec logcat -v threadtime -T '$since' -s IEDirectTrace:D InstaEclipse:V AndroidRuntime:E '*:S'" </dev/null >"$raw" 2>/dev/null &
    reader=$!

    printf '\n==> [Directs: Lista + Conversa com Efêmera/Unsent]\n'
    printf '1) Aperte qualquer tecla aqui e mude para a LISTA DE DIRECTS (captura automática em 6s)... '
    wait_enter
    for i in 6 5 4 3 2 1; do printf '%d... ' "$i"; sleep 1; done
    printf '\nCapturando Lista de Directs...\n'
    {
        echo ""
        echo "========================================"
        echo "ETAPA: Directs Lista ($(date +%H:%M:%S))"
        echo "========================================"
        dump_screen_state "Directs Lista"
    } >>"$txt"

    printf 'Lista capturada! Agora abra a conversa com as fotos/vídeos efêmeros, role até os balões pretos/não substituídos, toque em um se quiser, e volte aqui para apertar qualquer tecla: '
    wait_enter

    printf 'Capturando tela da conversa (6s — volte para a conversa se quiser capturar o View Hierarchy dela, ou aguarde)...\n'
    for i in 6 5 4 3 2 1; do printf '%d... ' "$i"; sleep 1; done

    su -c "kill \$(cat $pidfile) 2>/dev/null; rm -f $pidfile" </dev/null >/dev/null 2>&1
    kill "$reader" 2>/dev/null
    wait "$reader" 2>/dev/null
    su -c "setprop log.tag.IEDirectTrace '${previous//[^a-zA-Z0-9]/}'" </dev/null >/dev/null 2>&1

    {
        echo ""
        echo "========================================"
        echo "ETAPA: Directs Conversa + IEDirectTrace ($(date +%H:%M:%S))"
        echo "========================================"
        dump_screen_state "Directs Conversa"
        echo "--- IEDIRECTTRACE & LOGCAT (Directs) ---"
        awk '
        function num(map, key, prefix) { if (!(key in map)) map[key] = ++c[prefix]; return map[key] }
        /IEDirectTrace:/ {
            rest = substr($0, index($0, "IEDirectTrace:") + 15)
            out = ""
            n = split(rest, f, " ")
            for (i = 1; i <= n; i++) {
                if (f[i] ~ /^thread=/) { out = out " chat=" num(C, substr(f[i], 8), "c"); continue }
                if (f[i] ~ /^part=/)   { out = out " item=" num(C, substr(f[i], 6), "c"); continue }
                if (f[i] ~ /^parent=/ || f[i] ~ /^copy=/) continue
                out = out " " f[i]
            }
            printf "%s [T] %s\n", $2, substr(out, 2)
            next
        }
        {
            gsub(/[0-9]{7,}/, "#")
            print
        }' "$raw" | tail -n 220
        echo "--- MEDIA LIBRARY DB STATS (anonimizado) ---"
        for db in /data/user/0/com.instagram.android/databases/ie_unsent.db \
                  /data/user/0/ps.reso.instaeclipse/databases/direct_mirror.db \
                  /data/user/0/ps.reso.instaeclipse/databases/media_library.db; do
            name="$(basename "$db" .db)"
            size="$(su -c "stat -c %s '$db' 2>/dev/null" </dev/null | tr -d '\r')"
            echo "${name}_bytes=${size:-absent}"
        done
        if su -c "command -v sqlite3 >/dev/null 2>&1 && test -r /data/user/0/ps.reso.instaeclipse/databases/media_library.db" </dev/null 2>/dev/null; then
            su -c "sqlite3 /data/user/0/ps.reso.instaeclipse/databases/media_library.db \"SELECT 'items_total='||COUNT(*), 'view_once='||SUM(view_once), 'from_me='||SUM(from_me), 'trashed='||SUM(CASE WHEN trashed_at>0 THEN 1 ELSE 0 END) FROM items; SELECT 'dup_keys='||COUNT(*) FROM (SELECT account_id,thread_key,message_key,from_me FROM items WHERE trashed_at=0 GROUP BY account_id,thread_key,message_key,from_me HAVING COUNT(*)>1);\"" </dev/null 2>/dev/null
        fi
        echo "--- LOG INTERNO (Directs) ---"
        dump_internal_log_delta "$lf" "$start_l"
    } >>"$txt"
    rm -f "$raw"
    printf 'Etapa Directs concluída!\n'
}

: >"$txt"
{
    echo "collector=pr15-etapas-r5"
    echo "timestamp=$(date '+%Y-%m-%d %H:%M:%S')"
    su -c 'dumpsys package com.instagram.android 2>/dev/null' </dev/null | awk '/versionCode=|versionName=/{sub(/^ +/,""); sub(/ minSdk.*/,""); print; if (++n>=2) exit}'
    su -c 'dumpsys package ps.reso.instaeclipse 2>/dev/null' </dev/null | awk '/versionCode=|versionName=/{sub(/^ +/,""); sub(/ minSdk.*/,""); print; if (++n>=2) exit}'
    echo "wm_size=$(su -c 'wm size' </dev/null 2>/dev/null | tr '\n' ' ' | tr -d '\r')"
    echo "wm_density=$(su -c 'wm density' </dev/null 2>/dev/null | tr '\n' ' ' | tr -d '\r')"
    echo "--- PREFS GLASS/DOWNLOAD/STORY ---"
    su -c "grep -hE '(glass|download|full_screen|theme|oled|permanent|unsent)' /data/user/0/ps.reso.instaeclipse/shared_prefs/*.xml 2>/dev/null | grep -v 'browser_download_url' | head -n 80" </dev/null || echo "(prefs indisponível)"
} >>"$txt"

printf '\n=== Coletor Avançado InstaEclipse PR15 por Etapas (r5) ===\n'
printf 'Captura: View Hierarchy, Windows/Blur, UIAutomator, GfxInfo (jank), Logcat, IEDirectTrace e Log Interno.\n'
printf 'Dica: pode passar números direto, ex: bash ~/IE_PR15_Etapas.sh 7  (ou 1 2 3 4 5 6 7)\n'

if stage_wanted 1 "1) Feed / Posts (download + barra superior + indicador)"; then
    run_visual_stage "Feed Posts" "Deixe o Feed aberto em um post onde o botão de download sumiu ou o vidro/indicador falhou." 6
fi

if stage_wanted 2 "2) Reels (comentários, salvar, about ou botões)"; then
    run_visual_stage "Reels" "Deixe o Reels aberto (com comentários, salvar, about ou coluna de botões visível)." 6
fi

if stage_wanted 3 "3) Stories (barra de reply / botões inferiores)"; then
    run_visual_stage "Stories Barra" "Deixe um Story aberto mostrando a barra de reply e botões inferiores." 6
fi

if stage_wanted 4 "4) Stories (menu More Options / About this story)"; then
    run_visual_stage "Stories Menu" "Deixe o menu More Options (About this story) aberto." 6
fi

if stage_wanted 5 "5) Perfil de OUTRO usuário (rolado, header + categorias)"; then
    run_visual_stage "Perfil Outro Rolado" "Abra o perfil de OUTRO usuário e role para baixo até a barra de categorias encostar no topo." 6
fi

if stage_wanted 6 "6) Perfil (menu Analisar ou menu ... aberto)"; then
    run_visual_stage "Perfil Menu" "Abra o menu Analisar (setinha esquerda) ou o menu ... (3 pontinhos) no perfil." 6
fi

if stage_wanted 7 "7) Directs (lista + conversa com visualização única / placeholder preto)"; then
    run_direct_stage
fi

printf '\nColeta finalizada! Tamanho: %s | Arquivo:\n%s\n' "$(wc -l < "$txt" | tr -d ' ') linhas" "$txt"
