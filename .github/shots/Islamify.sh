#!/usr/bin/env bash
# Islamify: the app's own regression sweep, which walks exactly the eight README screens.
source "$(dirname "$0")/lib.sh"
display; immersive
# The phone the app sees is in Cairo: same timezone and same place as the owner.
adb root >/dev/null 2>&1; adb wait-for-device; sleep 3
adb shell settings put global auto_time_zone 0 >/dev/null 2>&1
adb shell setprop persist.sys.timezone Africa/Cairo >/dev/null 2>&1
adb shell settings put global auto_time 0 >/dev/null 2>&1
adb emu geo fix 31.2357 30.0444 >/dev/null 2>&1
sleep 3
adb unroot >/dev/null 2>&1; adb wait-for-device; sleep 3
echo "timezone: $(adb shell getprop persist.sys.timezone | tr -d '\r')"
echo "date: $(adb shell date | tr -d '\r')"
cd "$APP_DIR" || exit 1
bash ci/qa-emulator.sh || echo "walk reported failures, keeping the shots"
pick() {
  local f
  f=$(ls -1 shots/$1 2>/dev/null | tail -1)
  if [ -n "$f" ]; then cp "$f" "$OUT/$2.png"; echo "SHOT $2 <- $(basename "$f")"; else echo "MISSING $1 for $2"; fi
}
pick 'm01-*.png' 01-welcome
pick 'm02-*.png' 02-home
pick 'm03-*.png' 03-adhkar
pick 'm04-*.png' 04-morning-adhkar
pick 'm05-*.png' 05-quran
pick 'm06-*.png' 06-quran-reader
pick 'm07-*.png' 07-tools
pick 'm08-*.png' 08-settings
echo ISLAMIFY DONE
