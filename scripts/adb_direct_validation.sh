#!/usr/bin/env bash
# Physical validation of the Direct work (PR #11): captures only the module's own tags.
# The traces carry hashed aliases, stages and counters; no message text, URL, token or id.
#
# Usage: scripts/adb_direct_validation.sh [seconds] [outfile]
#   Default: 180 s into direct_validation_<time>.log (UTF-8).
# Nothing here writes to the device: it reads logcat and the module's own database row counts.
set -euo pipefail
SECONDS_TO_RUN="${1:-180}"
OUT="${2:-direct_validation_$(date +%Y%m%d_%H%M%S).log}"
ADB="${ADB:-adb}"

"$ADB" get-state >/dev/null
echo "# device: $("$ADB" shell getprop ro.product.model | tr -d '\r') android $("$ADB" shell getprop ro.build.version.release | tr -d '\r')" > "$OUT"
echo "# instagram: $("$ADB" shell dumpsys package com.instagram.android | grep -m1 versionName | tr -d '\r ')" >> "$OUT"

"$ADB" logcat -c
echo "Recording ${SECONDS_TO_RUN}s. Follow the checklist below on the phone."
cat <<'CHECK'
  1. Open a conversation with a kept photo: expect inline_index awaited/late, inline_presented frame_committed.
  2. Scroll up past one page: expect page_hook observer=... stage=reached and mirror_offer stage=persisted.
  3. Thread menu > "Save the whole conversation now": expect "(InstaEclipse | JumpFirst) ended reason=" and "save_whole result=".
  4. View-once (seen-after-keep ON, test account): open it; expect SeenAfterKeep held -> dispatch -> delivery result=confirmed.
  5. Other account: send plain text; open it once; refresh inbox. It must NOT turn unread again.
  6. Airplane mode, open "Saved conversation (offline)": pages must scroll with no network.
  7. (Regression matrix, third run) T01 open a kept copy in a View row; T02 scroll a new conversation;
     T03 scroll away and back to a kept copy; T04 open a kept copy in a Compose row (EXPIRING_MEDIA),
     also right after a modal/viewer; T05 reopen a saved conversation.
     Expect for T04: inline_tap action=down/up tap=true -> gallery_open stage=request -> token -> launched,
     or inline_tap result=refused reason=... naming why.
  8. Experimental "show saved older messages" ON, airplane mode, scroll up past the cached part:
     expect native_history stage=lookup -> mirror_page stage=answered -> native_history stage=answered.
CHECK
timeout "$SECONDS_TO_RUN" "$ADB" logcat -v threadtime -s IEDirectTrace:D InstaEclipse:V LSPosed-Bridge:V >> "$OUT" || true

echo "---- summary ----" | tee -a "$OUT"
for k in "inline_index" "inline_presented" "inline_compose" "page_hook" "page_summary" "mirror_offer stage=persisted" \
         "mirror_stage" "mirror_unsent" "save_whole" "JumpFirst) ended" "SeenAfterKeep" "result=confirmed" "result=failed" "GhostModeSeen"          "observer=native_page stage=reached" "inline_tap" "result=refused" "gallery_open stage=launched"          "gallery_open stage=refused" "native_history stage=answered" "native_history stage=declined" "mirror_page"; do
  printf '%-32s %s\n' "$k" "$(grep -c -- "$k" "$OUT" || true)" | tee -a "$OUT"
done
echo "Wrote $OUT"
