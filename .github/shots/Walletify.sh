#!/usr/bin/env bash
# Probe: install Walletify, finish onboarding, then print what is on screen at each step.
source "$(dirname "$0")/lib.sh"
display; immersive
apk="$(apk_path)"
[ -n "$apk" ] || { echo "no debug APK"; exit 1; }
cp "$apk" /tmp/promo.apk
cd "$APP_DIR" || exit 1
PKG=com.ctmhod.walletify.debug
adb install -r /tmp/promo.apk >/dev/null 2>&1
grant POST_NOTIFICATIONS
launch 12
report() {
  dump || return 0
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
    if not (txt or desc or rid):
        continue
    print('  ', txt[:40], '|', desc[:30], '|', rid, '|', b.groups() if b else '')
PY
}
echo "=== after launch" >> "$OUT/tree.txt"
report
shot probe-home
adb shell input tap 523 2257; sleep 4
echo "=== after tapping 523,2257" >> "$OUT/tree.txt"
report
shot probe-add
adb shell input keyevent 4; sleep 2
adb shell input tap 961 251; sleep 3
echo "=== after tapping 961,251" >> "$OUT/tree.txt"
report
shot probe-topright
adb shell input tap 825 2320; sleep 4
echo "=== after tapping 825,2320" >> "$OUT/tree.txt"
report
shot probe-bottombar2
echo PROBE DONE
