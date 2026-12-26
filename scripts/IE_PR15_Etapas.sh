#!/data/data/com.termux/files/usr/bin/bash
# InstaEclipse PR #15 — Coletor por etapas com Enter (sem timers) [pr15-enter-v6].
# Nao altera dados do Instagram nem do InstaEclipse. Nao grava textos privados, nomes ou tokens.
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
OLD_TRACE="${OLD_TRACE//[^a-zA-Z]/}"
DONE=
HELPER="$(mktemp)"

cat > "$HELPER" <<'PYTHON'
import collections, json, os, re, shutil, sqlite3, subprocess, sys, time
import xml.etree.ElementTree as ET

IG = "/data/user/0/com.instagram.android"
APP = "/data/user/0/ps.reso.instaeclipse"
MOD_LOG = IG + "/files/instaeclipse_module.log"
MIRROR_LOG = APP + "/files/ig_logs/com.instagram.android.log"
PREFS = IG + "/shared_prefs/instaeclipse_prefs.xml"

cmd = sys.argv[1]
priv = sys.argv[2]
state_path = priv + "/state.json"

VH_KEYS = (
    "profile_action_bar", "profile_tabs_container", "tab_appbar", "profile_header_container",
    "action_bar_container", "direct_inbox", "inbox_", "message_list", "direct_thread",
    "bottom_sheet", "layout_container_bottom_sheet", "reel_view_group", "reel_viewer_",
    "reel_item_toolbar", "viewer_reel_item_toolbar", "message_composer_container",
    "toolbar_buttons_container", "comment_background", "comment_profile",
    "clips_viewer", "clips_video", "clips_ufi", "tab_bar", "context_menu",
    "PopupDecorView", "CardView", "SurfaceView", "TextureView", "TabLayout",
    "AppBarLayout", "CoordinatorLayout", "ComposeView", "MetaComposeView",
    "AndroidComposeView", "LithoView", "RecyclerView", "ViewPager", "igds"
)

def run(*args):
    return subprocess.run(args, capture_output=True, text=True, errors="replace").stdout

def sanitize(s):
    s = re.sub(r"\b\d{7,}\b", "#", s)
    return s

def load_state():
    if os.path.isfile(state_path):
        with open(state_path) as f:
            return json.load(f)
    return {}

def save_state(s):
    with open(state_path, "w") as f:
        json.dump(s, f)

def file_size(p):
    try:
        return os.path.getsize(p)
    except OSError:
        return 0

def read_tail_from(path, offset, limit=200):
    if not os.path.isfile(path):
        return []
    size = file_size(path)
    start = offset if size >= offset else 0
    with open(path, errors="replace") as f:
        f.seek(start)
        lines = [sanitize(l.rstrip("\n")) for l in f]
    return lines[-limit:]

if cmd == "header":
    save_state({"t0": time.time(), "mod_off": file_size(MOD_LOG), "mir_off": file_size(MIRROR_LOG), "trace_off": 0})
    print("collector=pr15-enter-v6")
    print("timestamp=" + time.strftime("%Y-%m-%d %H:%M:%S"))
    for label, pkg in (("instagram", "com.instagram.android"), ("instaeclipse", "ps.reso.instaeclipse")):
        d = run("dumpsys", "package", pkg)
        vn = re.search(r"versionName=([\w.\-]+)", d)
        vc = re.search(r"versionCode=(\d+)", d)
        print(f"{label}={vn.group(1) if vn else '?'} ({vc.group(1) if vc else '?'})")
    print("android=" + run("getprop", "ro.build.version.release").strip() + " sdk=" + run("getprop", "ro.build.version.sdk").strip())
    print("wm_size=" + run("wm", "size").replace("\n", " ").strip())
    print("wm_density=" + run("wm", "density").replace("\n", " ").strip())
    print("--- PREFS ---")
    try:
        root = ET.parse(PREFS).getroot()
        for el in sorted(root, key=lambda e: e.get("name", "")):
            name = el.get("name", "")
            if el.tag == "boolean" and re.search(r"(glass|story|full_screen|theme|oled|permanent|unsent|ghost|view_once|direct|download)", name, re.I):
                print(f"  {name}={el.get('value')}")
            elif el.tag == "int" and re.search(r"(glass|theme)", name, re.I):
                print(f"  {name}={el.get('value')}")
            elif name == "glassConfigJson" and el.text:
                print("  glassConfigJson=" + el.text.strip()[:400])
    except Exception as e:
        print("  prefs_error=" + type(e).__name__)

elif cmd == "mark":
    s = load_state()
    s["mod_off"] = file_size(MOD_LOG)
    s["mir_off"] = file_size(MIRROR_LOG)
    s["trace_off"] = file_size(priv + "/trace.log")
    save_state(s)

elif cmd == "capture":
    title = sys.argv[3]
    is_direct = (len(sys.argv) > 4 and sys.argv[4] == "direct")
    s = load_state()
    print("\n========================================")
    print(f"ETAPA: {title} ({time.strftime('%H:%M:%S')})")
    print("========================================")

    # 1. Full Instagram Activity View Hierarchy (works even after switching back to Termux!)
    print(f"--- DUMPSYS ACTIVITY VIEW HIERARCHY ({title}) ---")
    act_dump = run("dumpsys", "activity", "com.instagram.android")
    in_vh = False
    vh_lines = []
    for raw_line in act_dump.splitlines():
        if raw_line.startswith("  ACTIVITY ") or raw_line.startswith("ACTIVITY "):
            in_vh = False
            vh_lines.append(sanitize(raw_line.strip()))
        elif "View Hierarchy:" in raw_line:
            in_vh = True
            vh_lines.append("  View Hierarchy:")
        elif in_vh and (raw_line.lstrip().startswith("Looper ") or raw_line.startswith("  Local FragmentActivity")):
            in_vh = False
        elif in_vh:
            if any(k in raw_line for k in VH_KEYS):
                vh_lines.append(sanitize(raw_line))
                if len(vh_lines) >= 350:
                    vh_lines.append("  ... (truncado em 350 linhas)")
                    break
    if vh_lines:
        print("\n".join(vh_lines))
    else:
        print("(vazio: dumpsys activity com.instagram.android sem View Hierarchy)")

    # 2. Instagram Windows (Main, Modal, TransparentModal, PopupWindow, Dialog, Blur flags)
    print(f"--- WINDOWS INSTAGRAM ({title}) ---")
    win_dump = run("dumpsys", "window", "windows")
    keep = False
    win_lines = []
    for line in win_dump.splitlines():
        if re.match(r"^\s*Window #\d+", line):
            keep = ("com.instagram.android" in line or "PopupWindow" in line or "KHCD." in line)
        if keep:
            if any(k in line for k in ("Window #", "mAttrs=", "mViewVisibility=", "mHasSurface=", "mFrame=", "mParentWindow=", "blurBehind", "dimAmount", "alpha=", "mSurface=")):
                win_lines.append(sanitize(line.rstrip()))
    print("\n".join(win_lines[:120]) if win_lines else "(nenhuma janela do Instagram listada)")

    # 3. GfxInfo jank summary
    print(f"--- GFXINFO ({title}) ---")
    gfx = run("dumpsys", "gfxinfo", "com.instagram.android")
    for line in gfx.splitlines():
        if any(k in line for k in ("Total frames rendered", "Janky frames", "50th percentile", "90th percentile", "95th percentile", "99th percentile", "Number Missed Vsync", "Number Slow UI thread")):
            print(line.strip())

    # 4. Module log delta (real release log: instaeclipse_module.log)
    print(f"--- MODULE LOG DELTA ({title}) ---")
    mod_delta = read_tail_from(MOD_LOG, s.get("mod_off", 0), 120)
    print(f"instaeclipse_module.log: {len(mod_delta)} novas linhas")
    for l in mod_delta:
        print("  " + l)

    # 5. Live logcat delta (IEDirectTrace + InstaEclipse + crashes)
    print(f"--- LOGCAT & IEDIRECTTRACE ({title}) ---")
    trace_lines = read_tail_from(priv + "/trace.log", s.get("trace_off", 0), 220)
    chat_map, part_map = {}, {}
    def alias(m, k):
        if k not in m:
            m[k] = len(m) + 1
        return m[k]
    out_trace = []
    for l in trace_lines:
        if "IEDirectTrace" in l:
            idx = l.find("IEDirectTrace")
            rest = l[idx:]
            parts = []
            for tok in rest.split():
                if tok.startswith("thread="):
                    parts.append(f"chat={alias(chat_map, tok[7:])}")
                elif tok.startswith("part="):
                    parts.append(f"item={alias(part_map, tok[5:])}")
                elif tok.startswith("parent=") or tok.startswith("copy="):
                    continue
                else:
                    parts.append(tok)
            out_trace.append(" ".join(parts))
        else:
            out_trace.append(l)
    print(f"logcat_delta={len(out_trace)} linhas")
    for l in out_trace[-180:]:
        print("  " + l)

    # 6. Direct DB anonymized summary (only on Direct stage)
    if is_direct:
        print("--- DIRECT DBS (anonimizado) ---")
        for name, src in (
            ("ie_unsent", IG + "/databases/ie_unsent.db"),
            ("direct_mirror", APP + "/databases/direct_mirror.db"),
            ("media_library", APP + "/databases/media_library.db"),
        ):
            print(f"  {name}_bytes={file_size(src)}")
        lib_src = APP + "/databases/media_library.db"
        if os.path.isfile(lib_src):
            dst = priv + "/media_library_copy.db"
            try:
                for tail in ("", "-wal", "-shm", "-journal"):
                    if os.path.isfile(lib_src + tail):
                        shutil.copyfile(lib_src + tail, dst + tail)
                db = sqlite3.connect(dst)
                row = db.execute("SELECT COUNT(*), SUM(view_once), SUM(from_me), SUM(CASE WHEN trashed_at>0 THEN 1 ELSE 0 END) FROM items").fetchone()
                dups = db.execute("SELECT COUNT(*) FROM (SELECT account_id,thread_key,message_key,from_me FROM items WHERE trashed_at=0 GROUP BY account_id,thread_key,message_key,from_me HAVING COUNT(*)>1)").fetchone()[0]
                print(f"  media_library_items: total={row[0]} view_once={row[1]} from_me={row[2]} trashed={row[3]} dup_keys={dups}")
                db.close()
            except Exception as e:
                print(f"  media_library_query_error={type(e).__name__}")

    sys.stderr.write(f"  [OK] {title}: VH={len(vh_lines)} linhas | Windows={len(win_lines)} | ModuleLog={len(mod_delta)} | Logcat={len(out_trace)}\n")
PYTHON

run_py() {
    su -c "$PY -I -B - $*" < "$HELPER" >> "$OUT"
}

finish() {
    [ -n "$DONE" ] && return
    DONE=1
    su -c "[ -f $PRIV/pid ] && kill \$(cat $PRIV/pid) 2>/dev/null; setprop log.tag.IEDirectTrace '$OLD_TRACE'; rm -rf $PRIV" </dev/null >/dev/null 2>&1
    rm -f "$HELPER"
    printf '\nColeta finalizada! (%s linhas)\nArquivo salvo em:\n%s\n' "$(wc -l < "$OUT" | tr -d ' ')" "$OUT"
}
trap finish EXIT
trap 'exit 130' INT TERM HUP

: > "$OUT"
run_py "header $PRIV"

su -c 'setprop log.tag.IEDirectTrace DEBUG' </dev/null
su -c "echo \$\$ > $PRIV/pid; exec logcat -T 1 -v time -s IEDirectTrace:D InstaEclipse:V AndroidRuntime:E '*:S' > $PRIV/trace.log" </dev/null >/dev/null 2>&1 &
sleep 1

step() {
    local title="$1"
    local instructions="$2"
    local mode="${3:-normal}"
    local ans=""
    printf '\n========================================\n'
    printf 'ETAPA: %s\n' "$title"
    printf '%b\n' "$instructions"
    stty sane </dev/tty 2>/dev/null || true
    printf 'Aperte Enter para iniciar esta etapa, ou p + Enter para pular: '
    IFS= read -r ans </dev/tty || ans=p
    case "$ans" in
        p|P|n|N) printf '  (pulada)\n'; return 0 ;;
    esac
    run_py "mark $PRIV"
    printf '>>> Va para o Instagram, reproduza a tela acima, volte aqui e aperte Enter para capturar: '
    stty sane </dev/tty 2>/dev/null || true
    IFS= read -r _ </dev/tty || true
    run_py "capture $PRIV \"$title\" $mode"
}

printf '\n=== Coletor InstaEclipse PR15 (Enter-only, sem timers) [v6] ===\n'
printf 'Captura View Hierarchy real do Instagram (mesmo voltando ao Termux), Windows, GfxInfo, ModuleLog e IEDirectTrace.\n'

step "1) Perfil de OUTRO usuario (rolado + categorias)" \
     "Abra o perfil de OUTRO usuario e role para baixo ate a barra de categorias ficar presa no topo."

step "2) Perfil de OUTRO usuario (menu Analisar ou menu ...)" \
     "No perfil de outro usuario, abra o menu Analisar (setinha esquerda) OU o menu ... (3 pontinhos) e volte."

step "3) Stories (barra de reply + comentario)" \
     "Abra um Story (de preferencia com comentario visivel embaixo) e volte."

step "4) Stories (menu More Options / About this story)" \
     "No Story, abra o menu More Options (About this story) e volte."

step "5) Reels (comentarios ou salvar com barra preta em cima)" \
     "No Reels, abra os comentarios OU o menu de salvar (com a barra preta aparecendo em cima) e volte."

step "6) Lista de Directs (rolada, topo + fundo cinza)" \
     "Abra a lista de Directs, role um pouco para baixo e volte."

step "7) Directs Conversa (efemera / visualizado / play)" \
     "Saindo da lista de Directs, abra a conversa com midia efemera (com play azul), veja a foto e volte." \
     "direct"
