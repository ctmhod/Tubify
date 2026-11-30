#!/bin/bash
# usage: auto_install.sh PKG APK OUTDIR WAIT
# Posing as an older version: Check updates -> Download -> must go straight to Android's installer (or the allow-installs screen), no "Ready to install" screen.
PKG=$1; APK=$2; OUT=$3; W=$4
mkdir -p "$OUT"; R="$OUT/report.txt"; : > "$R"
adb(){ timeout 60 /usr/bin/env adb "$@"; }
log(){ echo "$*" | tee -a "$R"; }
shot(){ timeout 60 adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null || true; }
dump(){ timeout 60 adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull /sdcard/u.xml "$OUT/$1.xml" >/dev/null 2>&1 || true; }
tap(){ for i in 1 2 3 4 5; do dump cur; if P=$(python3 "$(dirname "$0")/tap.py" "$OUT/cur.xml" "$1"); then adb shell input tap $P; log "tapped '$1' at $P"; sleep 1.5; return 0; fi; adb shell input swipe 160 500 160 250 300; sleep 1; done; return 1; }
adb uninstall $PKG >/dev/null 2>&1
adb install -r "$APK" >/dev/null 2>&1 && log installed || { log "FAIL install"; exit 1; }
adb shell am start -n $PKG/.MainActivity -e tubify_theme dark --ez tubify_open_settings true -e tubify_fake_version 0.1.61 >/dev/null
sleep $W
adb shell input swipe 160 500 160 100 300; sleep 1
tap "Check updates" || log "FAIL row not found"
for i in 1 2 3 4; do sleep 12; dump chk; grep -q "A new version is available" "$OUT/chk.xml" && break; done
shot 1-available
grep -q "A new version is available" "$OUT/chk.xml" && log "PASS available text" || log "FAIL available text"
tap "Download" || log "FAIL no Download button"
for i in $(seq 1 24); do
  sleep 5; dump after
  grep -qE "Open settings|package-installer|packageinstaller|Do you want to" "$OUT/after.xml" && break
done
shot 2-after-download
if grep -q "Open settings" "$OUT/after.xml"; then
  log "PASS permission message with Open settings button shown (no settings screen forced open)"
  grep -q "allow Tubify to install apps" "$OUT/after.xml" && log "PASS message text" || log "FAIL message text"
  tap "Open settings" && sleep 4 || log "FAIL no Open settings button"
  dump set; shot 3-settings
  grep -qiE "install unknown|unknown apps|Allow from this source|install other apps" "$OUT/set.xml" && log "PASS Open settings opens the allow-installs screen" || log "FAIL settings screen not opened"
elif grep -qiE "package-installer|packageinstaller|Do you want to" "$OUT/after.xml"; then log "PASS straight to Android installer (already allowed)"
else log "FAIL did not reach installer or message"; fi
grep -q 'text="Ready to install"' "$OUT/after.xml" && log "FAIL separate Ready screen still shown" || log "PASS no separate Ready screen"
adb logcat -d > "$OUT/logcat.txt"
! grep -A2 "FATAL EXCEPTION" "$OUT/logcat.txt" | grep -q "Process: $PKG" && log "PASS no fatal exception" || log "FAIL fatal exception"
