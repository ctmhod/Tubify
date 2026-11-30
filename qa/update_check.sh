#!/bin/bash
# usage: update_check.sh PKG APK OUTDIR WAIT EXPECT(latest|update)
# Installs APK, opens Settings > Check for updates, reads what the dialog says.
PKG=$1; APK=$2; OUT=$3; W=$4; EXPECT=$5
mkdir -p "$OUT"; R="$OUT/report.txt"; : > "$R"
adb(){ timeout 60 /usr/bin/env adb "$@"; }
log(){ echo "$*" | tee -a "$R"; }
shot(){ timeout 60 adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null || true; }
dump(){ timeout 60 adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull /sdcard/u.xml "$OUT/$1.xml" >/dev/null 2>&1 || true; }
tap(){ for i in 1 2 3 4 5; do dump cur; if P=$(python3 "$(dirname "$0")/tap.py" "$OUT/cur.xml" "$1"); then adb shell input tap $P; log "tapped '$1' at $P"; sleep 1.5; return 0; fi; adb shell input swipe 160 500 160 250 300; sleep 1; done; return 1; }
adb uninstall $PKG >/dev/null 2>&1
adb install -r "$APK" >/dev/null 2>&1 && log "installed" || { log "FAIL install"; exit 1; }
V=$(adb shell dumpsys package $PKG | grep -m1 -o 'versionName=[^ ]*' | cut -d= -f2 | tr -d '\r')
log "INSTALLED versionName=$V"
adb shell am start -n $PKG/.MainActivity -e tubify_theme dark --ez tubify_open_settings true >/dev/null
sleep $W
adb shell input swipe 160 500 160 100 300; sleep 1
tap "Check updates" || log "FAIL could not find Check updates row"
for i in 1 2 3 4; do
  sleep 14; dump chk; shot update-dialog
  grep -qE "You are on the latest version|A new version is available|Ready to install|Downloading" "$OUT/chk.xml" && break
  grep -q "Could not check for updates" "$OUT/chk.xml" && { log "INFO check failed transiently, Retry ($i)"; tap "Retry"; }
done
STATUS=$(grep -o 'text="\(You are on the latest version\|A new version is available\|Ready to install[^"]*\|Downloading[^"]*\|Could not check[^"]*\)"' "$OUT/chk.xml" | head -1)
log "DIALOG SAYS: $STATUS"
case "$EXPECT" in
  latest) echo "$STATUS" | grep -q "You are on the latest version" && log "PASS installed $V says up to date" || log "FAIL installed $V does not say up to date" ;;
  update) echo "$STATUS" | grep -qE "A new version is available|Ready to install|Downloading" && log "REPRO installed $V is offered an update (bug reproduced)" || log "NOTE installed $V did not reproduce the bug" ;;
esac
adb logcat -d > "$OUT/logcat.txt"
! grep -A2 "FATAL EXCEPTION" "$OUT/logcat.txt" | grep -q "Process: $PKG" && log "PASS no fatal exception" || log "FAIL fatal exception"
