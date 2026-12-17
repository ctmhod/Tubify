#!/usr/bin/env bash
# Walletify probe 2: finish onboarding, then dump the home screen's controls.
source "$(dirname "$0")/lib.sh"
display; immersive
apk="$(apk_path)"
[ -n "$apk" ] || { echo "no debug APK"; exit 1; }
cp "$apk" /tmp/promo.apk
cd "$APP_DIR" || exit 1
PKG=com.ctmhod.walletify.debug
U=scripts/ui.py
adb install -r /tmp/promo.apk >/dev/null 2>&1
grant POST_NOTIFICATIONS
adb shell cmd uimode night yes
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 12
tree() {
  dump || return 0
  echo "=== $1" >> "$OUT/tree.txt"
  python3 - >> "$OUT/tree.txt" <<'PY'
import re
x = open('/tmp/u.xml', encoding='utf-8', errors='ignore').read()
for t in re.findall(r'<node[^>]*>', x):
    txt = re.search(r'text="([^"]*)"', t)
    desc = re.search(r'content-desc="([^"]*)"', t)
    rid = re.search(r'resource-id="([^"]*)"', t)
    b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', t)
    txt = txt.group(1) if txt else ''
    desc = desc.group(1) if desc else ''
    rid = rid.group(1).split('/')[-1] if rid else ''
    clk = 'C' if 'clickable="true"' in t else ' '
    if not (txt or desc or rid):
        continue
    print(clk, txt[:40], '|', desc[:30], '|', rid, '|', b.groups() if b else '')
PY
}
T() { python3 $U tap-text "$1" >/dev/null 2>&1; sleep "${2:-2}"; }
python3 $U tap-first CheckBox >/dev/null 2>&1; sleep 1
for _ in 1 2; do adb shell input swipe 540 1800 540 600 300; sleep 1; done
python3 $U tap-bottom >/dev/null 2>&1; sleep 5
for _ in $(seq 1 12); do
  X=$(python3 $U texts 2>/dev/null)
  case "$X" in *"Adjust your initial balance"*|*"No transactions"*) break;; esac
  case "$X" in
    *"Offline account"*) T "Offline account" 4 ;;
    *"your name"*|*"What's your name"*) adb shell input text Alex; sleep 1; T Next 3 ;;
    *"Start fresh"*) T "Start fresh" 3 ;;
    *"Set currency"*) T Set 3 ;;
    *"Add accounts"*|*"Add categories"*) T Skip 3 ;;
    *) sleep 3 ;;
  esac
done
sleep 2
tree "home"
shot probe-home
xy=$(python3 $UI biggest 0.6)
echo "biggest bottom clickable: $xy"
if [ -n "$xy" ]; then adb shell input tap $xy; sleep 4; fi
tree "after biggest-bottom tap"
shot probe-after-fab
echo WALLETIFY PROBE2 DONE
