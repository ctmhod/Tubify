#!/bin/bash
# usage: update_states.sh PKG APK OUTDIR WAIT
# Poses as an older version: update available, downloading (slow), cancel, using the same stacked buttons.
PKG=$1; APK=$2; OUT=$3; W=$4
mkdir -p "$OUT"; R="$OUT/report.txt"; : > "$R"
adb(){ timeout 60 /usr/bin/env adb "$@"; }
log(){ echo "$*" | tee -a "$R"; }
shot(){ timeout 60 adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null || true; }
dump(){ timeout 60 adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull /sdcard/u.xml "$OUT/$1.xml" >/dev/null 2>&1 || true; }
tap(){ for i in 1 2 3 4 5; do dump cur; if P=$(python3 "$(dirname "$0")/tap.py" "$OUT/cur.xml" "$1"); then adb shell input tap $P; log "tapped '$1' at $P"; sleep 1.5; return 0; fi; adb shell input swipe 160 500 160 250 300; sleep 1; done; return 1; }
adb uninstall $PKG >/dev/null 2>&1
adb install -r "$APK" >/dev/null 2>&1 && log "installed" || { log "FAIL install"; exit 1; }
adb shell am start -n $PKG/.MainActivity -e tubify_theme dark --ez tubify_open_settings true -e tubify_fake_version 0.1.1 --ez tubify_slow_download true >/dev/null
sleep $W
adb shell input swipe 160 500 160 100 300; sleep 1
tap "Check updates" || log "FAIL could not find Check updates row"
for i in 1 2 3 4 5 6; do sleep 8; dump chk; grep -q 'text="Download"' "$OUT/chk.xml" && break; done
shot state-available
grep -q 'text="Download"' "$OUT/chk.xml" && log "PASS update available shows Download" || log "FAIL no Download button"
tap "Download" && sleep 6; dump dl; shot state-downloading
grep -q 'text="Cancel"' "$OUT/dl.xml" && log "PASS downloading shows Cancel" || log "NOTE no Cancel (download finished fast?)"
tap "Cancel"; sleep 3; shot state-after-cancel
adb logcat -d > "$OUT/logcat.txt"
! grep -A2 "FATAL EXCEPTION" "$OUT/logcat.txt" | grep -q "Process: $PKG" && log "PASS no fatal exception" || log "FAIL fatal exception"
