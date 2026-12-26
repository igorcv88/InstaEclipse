#!/data/data/com.termux/files/usr/bin/bash
# InstaEclipse PR #15 — Coletor por etapas com Enter (sem timers) [pr15-enter-v7].
# Coleta geometria e eventos filtrados. Revise o arquivo antes de compartilhar.
# Uso:
#   bash ~/IE_PR15_Etapas.sh
set -u
umask 077

PY=${IE_PY:-$(command -v python3)} || { echo 'Falta o Python. Rode: pkg install python'; exit 1; }
[ "$(su -c 'id -u' </dev/null | tr -d '\r')" = 0 ] || { echo 'Root (su) indisponivel no Termux.'; exit 1; }

DOWNLOAD=/storage/emulated/0/Download
STAMP="$(date +%Y%m%d_%H%M%S)"
RAND="$(tr -dc 'A-Za-z0-9' </dev/urandom 2>/dev/null | head -c 6)"
OUT="$DOWNLOAD/IE_PR15_diag_${STAMP}_${RAND:-x}.txt"
PRIV="$(su -c 'mktemp -d /data/local/tmp/ie-diag.XXXXXX' </dev/null | tr -d '\r')"
case "$PRIV" in /data/local/tmp/ie-diag.??????) ;; *) echo 'Falha ao criar pasta temporaria.'; exit 1 ;; esac

OLD_TRACE="$(su -c 'getprop log.tag.IEDirectTrace' </dev/null | tr -d '\r')"
case "$OLD_TRACE" in *[!a-zA-Z0-9_.-]*) su -c "rm -rf $PRIV"; echo 'Valor de trace inesperado'; exit 1 ;; esac
DONE=
HELPER="$(mktemp)"
finish() {
    [ -z "$DONE" ] || return
    DONE=1
    su -c "touch $PRIV/stop; setprop log.tag.IEDirectTrace '$OLD_TRACE'" </dev/null
    if [ -n "$worker" ]; then wait "$worker" || echo 'Etapa interrompida.'; fi
    su -c "rm -rf $PRIV" </dev/null
    rm -f "$HELPER"
    printf '\nRelatorio: %s\n' "$OUT"
}
worker=
trap finish EXIT
trap 'exit 130' INT TERM HUP
: > "$OUT" || exit 1
cat > "$HELPER" <<'PYTHON'
import collections, re, subprocess, sys, time
import xml.etree.ElementTree as ET
from pathlib import Path

base = Path(sys.argv[1])
pkg = 'com.instagram.android'
mod = Path('/data/user/0/' + pkg + '/files/instaeclipse_module.log')
errors = collections.Counter()

def run(*args):
    try:
        p = subprocess.run(args, capture_output=True, text=True, errors='replace', timeout=6)
        if p.returncode or not p.stdout.strip() or 'Permission Denial' in p.stdout:
            errors['/'.join(args[:2])] += 1
        return p.stdout
    except (OSError, subprocess.TimeoutExpired):
        errors['/'.join(args[:2])] += 1
        return ''

def tree(dump):
    rows = []
    inside = False
    for line in dump.splitlines():
        if 'View Hierarchy:' in line:
            inside = True
            continue
        if not inside or not line.strip():
            continue
        m = re.match(r'^(\s*)([\w.$]+)\{[0-9a-fA-F]+\s+([A-Z.]+)\s+[^{}]*?(-?\d+,-?\d+--?\d+,-?\d+)', line)
        if m:
            ident = re.search(r'\bid/([\w.]+)', line)
            rows.append(''.join(m.groups()[:2])+' '+m[3]+' '+m[4]+' '+(ident[1] if ident else '-'))
        elif re.match(r'^\s*(?:ACTIVITY |Local |Looper |ViewRoot|Resources|Fragment)', line):
            inside = False
    return '\n'.join(rows)

def windows(dump):
    result = []
    for block in re.split(r'(?m)^\s*Window #\d+ ', dump)[1:]:
        if pkg not in block.splitlines()[0] and 'package='+pkg not in block:
            continue
        kind = 'popup' if 'PopupWindow' in block.splitlines()[0] else 'window'
        result.append(kind+' '+' '.join(re.findall(r'(?:mHasSurface|mViewVisibility|alpha|dimAmount|blurBehindRadius|mFrame|frame)=[\w.,\[\]-]+',block)))
    return '\n'.join(result)

def events(lines, direct):
    aliases = {}
    for line in lines:
        if 'IEGeometry' in line and ' IEgeo ' in line:
            data = line.split(' IEgeo ',1)[1].strip()
            if re.fullmatch(r'[0-9]+ (?:story|storyCard|storySheet|profile|inbox|inboxOLED|menu|reel) [\w.,= /$-]+',data):
                yield data
        elif direct and 'IEDirectTrace' in line:
            parts = []
            for k,v in re.findall(r'\b(thread|part|stage|result|source|reason|retry|observed|from_me|allowed|event|status|hide_dm|hide_visual|item)=([\w.-]{1,64})\b',line):
                if k in ('thread','part','item'):
                    v = str(aliases.setdefault((k,v),len(aliases)+1))
                if not re.search(r'\d{7}',v):
                    parts.append(k+'='+v)
            if parts:
                yield ' '.join(parts)

def collect(label, target, direct):
    print('\n---', label, time.strftime('%H:%M:%S'), '---')
    snapshots = collections.OrderedDict()
    best = None
    count = 0
    start = mod.stat().st_size if mod.exists() else None
    with (base/'trace').open('wb') as out:
        trace = subprocess.Popen(['logcat','-T','1','-v','time','-s','IEDirectTrace:D','IEGeometry:D','*:S'],stdout=out)
        try:
            (base/'ready').touch()
            while not (base/'stop').exists():
                win = run('dumpsys','window','windows')
                focus = any(pkg in line and re.search('mCurrentFocus|mFocusedApp|mTopFocusedWindow',line) for line in win.splitlines())
                if not focus:
                    focus = any(pkg in line and 'resumedactivity' in line.lower() for line in run('dumpsys','activity','activities').splitlines())
                if focus:
                    rows = tree(run('dumpsys','activity',pkg))
                    if rows:
                        count += 1
                        key = (rows, windows(win))
                        stamp = time.strftime('%H:%M:%S')
                        snapshots[key] = stamp
                        snapshots.move_to_end(key)
                        if len(snapshots)>2:
                            snapshots.popitem(last=False)
                        if re.search(target,rows+'\n'+key[1],re.I):
                            best = (key,stamp)
                time.sleep(.65)
        finally:
            if trace.poll() is not None:
                errors['logcat'] += 1
            else:
                trace.terminate()
                try:
                    trace.wait(timeout=2)
                except subprocess.TimeoutExpired:
                    trace.kill()
                    trace.wait()
    if best:
        snapshots[best[0]] = best[1]
    for (rows,win),stamp in snapshots.items():
        print(stamp, 'VH_nodes=',len(rows.splitlines()),'\n',win,'\n',rows)
    with (base/'trace').open(errors='replace') as f:
        logs = list(events(f,direct))
    print('events=',len(logs))
    for entry in logs:
        print(entry)
    try:
        size = mod.stat().st_size
        begin = start if start is not None and size >= start else 0
        print('module_delta_bytes=',size-begin,'rotated_or_new=',begin == 0)
        counts = collections.Counter()
        with mod.open('rb') as f:
            f.seek(begin)
            for line in f:
                tag = re.search(rb'InstaEclipse [|] (Glass\w+|FullScreenStories|SeenAfterKeep|Theme)',line)
                if tag:
                    error = re.search(rb'\b[A-Za-z]+(?:Exception|Error)\b',line)
                    counts[(tag[1].decode(),error[0].decode() if error else 'event')] += 1
        print('module_events=',dict(counts))
    except OSError as e:
        print('module_error=',type(e).__name__)
    gfx = run('dumpsys','gfxinfo',pkg)
    for line in gfx.splitlines():
        if re.match(r'\s*(Total frames rendered|Janky frames|9[059]th percentile)',line):
            print('cumulative',line.strip())
    status = 'alvo encontrado' if best else 'INCOMPLETA: alvo ausente'
    if not direct and not logs:
        status += ' | SEM TELEMETRIA DE GEOMETRIA'
    if direct and not any('stage=seen' in l for l in logs):
        status += ' | SEM EVENTO DE VISUALIZACAO'
    msg = f'{status} | amostras VH={count} | eventos={len(logs)} | falhas={dict(errors)}'
    print(msg)
    print(msg,file=sys.stderr)

if __name__ == '__main__':
    if len(sys.argv)==2:
        print('pr15-enter-v7',time.strftime('%F %T'))
        for name in (pkg,'ps.reso.instaeclipse'):
            print(name,re.findall(r'version(?:Code|Name)=[\w.-]+',run('dumpsys','package',name))[:2])
        for key in ('size','density'):
            print(run('wm',key).strip())
        print('trace=',run('getprop','log.tag.IEDirectTrace').strip())
        try:
            prefs = ET.parse(mod.parents[1]/'shared_prefs'/'instaeclipse_prefs.xml')
            for node in prefs.getroot():
                key = node.get('name','')
                if (node.tag == 'boolean' and node.get('value') in ('true','false')
                        and re.fullmatch(r'[a-zA-Z_]{2,55}',key)
                        and re.search('glass|theme|oled|story|ghost|view_once|direct',key,re.I)):
                    print(key,node.get('value'))
        except (OSError, ET.ParseError) as e:
            print('prefs_error=',type(e).__name__)
    else:
        collect(sys.argv[2],sys.argv[3],sys.argv[4]=='direct')
PYTHON

su -c 'setprop log.tag.IEDirectTrace DEBUG' </dev/null || exit 1
su -c "$PY -I -B - $PRIV" < "$HELPER" >> "$OUT" || exit 1
step() {
    local ans mode
    mode="$3"
    printf '\n%s\nEnter inicia, p pula: ' "$1"
    IFS= read -r ans </dev/tty || exit 1
    case "$ans" in p|P) return ;; esac
    su -c "rm -f $PRIV/stop $PRIV/ready" </dev/null || exit 1
    su -c "$PY -I -B - $PRIV '$1' '$2' '$mode'" < "$HELPER" >> "$OUT" &
    worker=$!
    until su -c "test -f $PRIV/ready" </dev/null; do
        kill -0 "$worker" 2>/dev/null || { echo 'Coletor falhou'; exit 1; }
        sleep .2
    done
    printf 'Abra a tela no Instagram. Mantenha-a visivel por alguns segundos. Volte ao Termux e pressione Enter para encerrar: '
    IFS= read -r ans </dev/tty || exit 1
    su -c "touch $PRIV/stop" </dev/null || exit 1
    wait "$worker" || echo 'ERRO na coleta desta etapa'
    worker=
}
echo 'PR15 v7 | Cada etapa termina com Enter. Volte ao Termux sem fechar a tela pelo botao Voltar.'
step '1a Perfil proprio rolado' 'profile_tabs_container|tab_appbar' ui
step '1b Perfil de terceiro rolado' 'profile_tabs_container|tab_appbar' ui
step '2a Perfil de terceiro - Analisar' 'popup|context_menu_item' ui
step '2b Perfil de terceiro - tres pontos' 'context_menu_item|popup' ui
step '3a Abrir Story de foto com comentario' 'comment_background|comment_profile_imageview' ui
step '3b Abrir Story de video' 'reel_item_toolbar_footer_container' ui
step '4 Story - About this story' 'bottom_sheet|sheet_container' ui
step '5a Reel sem painel' 'clips_video_container|clips_viewer_view_pager' ui
step '5b Mesmo Reel - comentarios' 'comment|bottom_sheet' ui
step '5c Mesmo Reel - salvar' 'collection|bottom_sheet|save_sheet' ui
step '6a Directs no topo' 'direct_inbox_action_bar|inbox_refreshable' ui
step '6b Directs rolados' 'direct_inbox_action_bar|inbox_refreshable' ui
step '7 Abrir conversa, visualizar midia e voltar para a lista de Directs' 'direct_inbox_action_bar|inbox_refreshable' direct
