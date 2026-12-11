#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

download=/storage/emulated/0/Download
script="$download/termux_direct_stabilization.sh"
if [[ "$(realpath "$0")" != "$script" ]]; then
    cp -- "$0" "$script"
    chmod +x "$script" 2>/dev/null || true
fi
su -c id >/dev/null
stamp="$(date +%Y%m%d_%H%M%S)"
out="$(mktemp -d)"
archive="$download/InstaEclipse_Direct_${stamp}.tar.gz"
capture=
previous="$(su -c 'getprop log.tag.IEDirectTrace' | tr -d '\r')"

stop_capture() {
    if [[ -n "$capture" ]]; then
        kill "$capture" 2>/dev/null || true
        wait "$capture" 2>/dev/null || true
        capture=
    fi
}

finish() {
    stop_capture
    su -c "setprop log.tag.IEDirectTrace '${previous//[^a-zA-Z0-9]/}'" || true
    if tar -C "$out" -czf "$archive" .; then
        printf '\nArquivo salvo em %s\n' "$archive"
    else
        printf '\nOs registros continuam em %s\n' "$out"
    fi
}

trap finish EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
su -c 'setprop log.tag.IEDirectTrace DEBUG'
printf 'Logs do módulo com aliases. Use duas contas de teste e fotos sem conteúdo privado.\n'
printf 'Cada coleta começa após o primeiro Enter. Faça todas as ações no Instagram e volte ao Termux para encerrar com Enter.\n'

stage() {
    local name="$1" instructions="$2" since
    printf '\n%s\n%s\n' "$name" "$instructions"
    read -r -p 'Enter para começar. ' _
    since="$(su -c "date '+%m-%d %H:%M:%S.000'" | tr -d '\r')"
    su -c "logcat -v threadtime -T '$since' -s IEDirectTrace:D '*:S'" > "$out/$name.log" &
    capture=$!
    read -r -p 'Enter para encerrar a etapa. ' _
    stop_capture
    read -r -p 'Resultado observado, sem nomes nem conteúdo privado. Enter para pular. ' note
    printf '%s\n' "$note" > "$out/$name.txt"
}

stage 01_explorar_foto_apos_story 'Na conta A, responda a um story da conta B. Volte ao Direct da conta B, envie duas fotos convencionais distintas e peça para B conferir as duas. Volte ao inbox, reabra o chat e confira os thumbnails.'
stage 02_confirmar_reciclagem 'Abra uma conversa com fotos próprias e recebidas. Role rapidamente para cima e para baixo, abra e feche uma foto guardada, depois passe por chat A, chat B e chat A. Alterne de conta e reabra o Direct.'
stage 03_confirmar_remocao 'Em uma conversa de teste, mantenha uma foto guardada na biblioteca. Mova somente essa cópia de teste para a lixeira da biblioteca. Reabra a conversa e confira a foto nativa. Restaure a cópia e reabra a conversa.'
stage 04_explorar_unsent 'Com a retenção e o espelho ligados, peça à conta B para enviar duas mensagens de teste e desenviar uma delas pelo comando Desenviar. Confira a marca, saia e reabra o chat, atualize a conversa e role para carregar uma página antiga. Feche o Instagram pelo menu Informações do app > Forçar parada, reabra e confira a bolha e o histórico local.'
stage 05_confirmar_vistos 'Deixe Hide DM Seen desligado e Hide View Once ligado. Abra uma conversa com texto novo, volte ao inbox e reabra após forçar a parada. Abra uma foto de visualização única de teste, guarde-a e compare o estado no outro aparelho antes e depois de a cópia aparecer na bolha. Repita com mídia convencional.'
stage 06_explorar_offline 'Abra uma conversa espelhada, ative o modo avião e abra a conversa salva pelo atalho offline. Confira várias páginas. Com o histórico nativo experimental habilitado, role até pedir uma página mais antiga. Desative o modo avião e repita a paginação.'
