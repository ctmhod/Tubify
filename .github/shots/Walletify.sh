#!/usr/bin/env bash
# Walletify: the app's own promo walk (dark, seeded wallet), with its few fixed taps
# replaced by lookups so the same walk works on the full-screen Pixel 6 surface.
source "$(dirname "$0")/lib.sh"
display; immersive
apk="$(apk_path)"
[ -n "$apk" ] || { echo "no debug APK"; exit 1; }
cp "$apk" /tmp/promo.apk
cd "$APP_DIR" || exit 1
cp scripts/promo-shots.sh /tmp/walk.sh
python3 - "$UI" <<'PY'
import sys
ui = sys.argv[1]
snap = ('adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; '
        'adb pull /sdcard/u.xml /tmp/u.xml >/dev/null 2>&1; ')
s = open('/tmp/walk.sh').read()
s = s.replace('adb shell input tap 540 2093', 'adb shell input tap $(' + snap + 'python3 ' + ui + ' lowest)')
s = s.replace('adb shell input tap 870 2170', 'adb shell input tap $(' + snap + 'python3 ' + ui + ' bottomright 0.85)')
s = s.replace('adb shell input tap 961 251', 'adb shell input tap $(' + snap + 'python3 ' + ui + ' tap "quick access" || python3 ' + ui + ' tap quick || echo 961 190)')
open('/tmp/walk.sh', 'w').write(s)
print('patched walk')
PY
grep -n "lowest\|bottomright\|quick" /tmp/walk.sh | head
bash /tmp/walk.sh /tmp/wout || echo "walk reported failures, keeping the shots"
pick() {
  local f
  f=$(ls -1 /tmp/wout/$1 2>/dev/null | tail -1)
  if [ -n "$f" ]; then cp "$f" "$OUT/$2.png"; echo "SHOT $2 <- $(basename "$f")"; else echo "MISSING $1 for $2"; fi
}
pick '*-home.png' 01-home
pick '*-add-expense-keypad.png' 02-add-expense
pick '*-categories.png' 03-categories
pick '*-settings.png' 04-settings
pick '*-quick-access.png' 05-quick-access
echo WALLETIFY DONE
