#!/bin/bash
# usage: update_fallback.sh PKG APK OUTDIR WAIT
# With no network, Check updates must fail and offer "Open download page"; tapping it must open the releases page.
PKG=$1; APK=$2; OUT=$3; W=$4
mkdir -p "$OUT"; R="$OUT/report.txt"; : > "$R"
adb(){ timeout 60 /usr/bin/env adb "$@"; }
log(){ echo "$*" | tee -a "$R"; }
shot(){ timeout 60 adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null || true; }
dump(){ timeout 60 adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull /sdcard/u.xml "$OUT/$1.xml" >/dev/null 2>&1 || true; }
tap(){ for i in 1 2 3 4 5; do dump cur; if P=$(python3 "$(dirname "$0")/tap.py" "$OUT/cur.xml" "$1"); then adb shell input tap $P; log "tapped '$1' at $P"; sleep 1.5; return 0; fi; adb shell input swipe 160 500 160 250 300; sleep 1; done; return 1; }
adb uninstall $PKG >/dev/null 2>&1
adb install -r "$APK" >/dev/null 2>&1 && log "installed" || { log "FAIL install"; exit 1; }
adb shell am start -n $PKG/.MainActivity -e tubify_theme dark --ez tubify_open_settings true >/dev/null
sleep $W
adb shell input swipe 160 500 160 100 300; sleep 1
adb shell svc wifi disable; adb shell svc data disable; adb shell cmd connectivity airplane-mode enable >/dev/null 2>&1; sleep 4
tap "Check updates" || log "FAIL could not find Check updates row"
sleep 12; dump chk; shot failed-check
grep -q "Could not check for updates" "$OUT/chk.xml" && log "PASS failed check says so" || log "FAIL no failure message"
grep -q "Open download page" "$OUT/chk.xml" && log "PASS dialog offers Open download page" || log "FAIL no Open download page button"
adb logcat -c
tap "Open download page" || log "FAIL could not tap Open download page"
sleep 5; shot after-open-page
adb logcat -d | grep -E "START u0|VIEW" | grep -i "ctmhod/Tubify/releases/latest" | head -3 > "$OUT/intent.txt"
[ -s "$OUT/intent.txt" ] && log "PASS the releases page was opened" || log "FAIL no VIEW intent for the releases page seen"
adb shell cmd connectivity airplane-mode disable >/dev/null 2>&1; adb shell svc wifi enable
adb logcat -d > "$OUT/logcat.txt"
! grep -A2 "FATAL EXCEPTION" "$OUT/logcat.txt" | grep -q "Process: $PKG" && log "PASS no fatal exception" || log "FAIL fatal exception"
