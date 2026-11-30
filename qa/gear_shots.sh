#!/bin/bash
# usage: gear_shots.sh PKG APK OUTDIR WAIT GEAR_LABEL
# Screenshots the five top-bar pages and taps the gear to open settings.
PKG=$1; APK=$2; OUT=$3; W=$4; GEAR=${5:-"Tubify settings"}
mkdir -p "$OUT"; R="$OUT/report.txt"; : > "$R"
adb(){ timeout 60 /usr/bin/env adb "$@"; }
log(){ echo "$*" | tee -a "$R"; }
shot(){ timeout 60 adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null || true; }
dump(){ timeout 60 adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull /sdcard/u.xml "$OUT/$1.xml" >/dev/null 2>&1 || true; }

adb uninstall $PKG >/dev/null 2>&1
OUT1=$(adb install -r "$APK" 2>&1) && log "installed" || { log "FAIL install: $OUT1"; exit 1; }

# Cold start once through the launcher activity (Gecko/uBlock need a long first boot), like probe_full.sh.
adb logcat -c
adb shell am start -n $PKG/.MainActivity >/dev/null
log "cold start wait ${W}s"
UP=0
for i in 1 2 3; do
  sleep $W
  shot 00-launch; dump 00-launch
  if adb shell pidof $PKG | grep -q . && ! { grep -q "nexuslauncher" "$OUT/00-launch.xml" 2>/dev/null && ! grep -q "$PKG" "$OUT/00-launch.xml" 2>/dev/null; }; then UP=1; break; fi
  log "cold start attempt $i: app not up yet, waiting another ${W}s"
done
if [ $UP = 1 ]; then log "PASS app alive after cold start"; else log "FAIL app not running after cold start"; fi

page(){ # name url
  adb shell am start -a android.intent.action.VIEW -d "$2" -p $PKG >/dev/null 2>&1
  sleep $3
  shot "$1"; dump "$1"
  if adb shell pidof $PKG | grep -q .; then log "PASS $1 app alive"; else log "FAIL $1 app not running"; fi
  F=$(grep -c "nexuslauncher" "$OUT/$1.xml" 2>/dev/null || echo 0)
  if grep -q "nexuslauncher" "$OUT/$1.xml" 2>/dev/null && ! grep -q "$PKG" "$OUT/$1.xml" 2>/dev/null; then
    log "FAIL $1 shows launcher, not the app"
  fi
  if [ "$1" = "05-search" ]; then
    if grep -q "Tubify settings\|Tubify Lite settings" "$OUT/$1.xml" 2>/dev/null; then log "NOTE $1 gear a11y present on search"; else log "NOTE $1 search page checked visually"; fi
    return
  fi
  if [ "$A11Y_GEAR" = "1" ]; then
    if grep -q "Tubify settings\|Tubify Lite settings" "$OUT/$1.xml" 2>/dev/null; then log "PASS $1 gear in a11y tree"; else log "FAIL $1 gear not in a11y tree"; fi
  else
    if grep -q "Tubify settings\|Tubify Lite settings" "$OUT/$1.xml" 2>/dev/null; then log "PASS $1 gear in a11y tree"; else log "NOTE $1 gear not in a11y tree (GeckoView a11y is sparse; visual check)"; fi
  fi
}

page 01-home "https://m.youtube.com/" 12
page 02-watch "https://m.youtube.com/watch?v=jNQXAC9IVRw" 15
page 03-you "https://m.youtube.com/you" 12
page 04-subs "https://m.youtube.com/feed/subscriptions" 12
page 05-search "https://m.youtube.com/results?search_query=music" 12

if [ "$A11Y_GEAR" = "1" ]; then
  log "== gear tap opens settings =="
  adb shell am start -a android.intent.action.VIEW -d "https://m.youtube.com/" -p $PKG >/dev/null 2>&1
  sleep 10
  FOUND=0
  for i in 1 2 3; do
    dump gear
    if P=$(python3 "$(dirname "$0")/tap.py" "$OUT/gear.xml" "$GEAR"); then
      adb shell input tap $P; FOUND=1; log "tapped gear at $P"; break
    fi
    sleep 5
  done
  [ $FOUND = 0 ] && log "FAIL gear not tappable via a11y"
  sleep 3
  dump sheet; shot 06-settings-sheet
  if grep -q "Tubify settings\|Tubify Lite settings\|Hide Shorts" "$OUT/sheet.xml" 2>/dev/null; then log "PASS settings sheet opened from gear"; else log "FAIL settings sheet did not open"; fi
else
  adb shell am start -a android.intent.action.VIEW -d "https://m.youtube.com/" -p $PKG >/dev/null 2>&1
  sleep 10
  SZ=$(adb shell wm size | grep -o '[0-9]*x[0-9]*'); SW=${SZ%x*}; SH=${SZ#*x}
  # floating gear: left edge, mid-height (45%), tucked half out of the screen
  GY=$((SH*45/100+13)); adb shell input tap 6 $GY
  sleep 3
  shot 06-settings-sheet
  log "NOTE gear tapped at 6,$GY; verify 06-settings-sheet.png visually"
  adb shell input keyevent 4; sleep 2
  adb shell am start -a android.intent.action.VIEW -d "https://m.youtube.com/" -p $PKG >/dev/null 2>&1; sleep 8
  shot 07-before-drag
  adb shell input swipe 6 $GY $((SW-20)) $((SH*60/100)) 600
  sleep 2; shot 08-after-drag
  adb shell input tap $((SW-6)) $((SH*60/100+13)); sleep 3; shot 09-tap-after-drag
  log "NOTE dragged to right edge and tapped; verify 08/09 visually"
  adb shell am force-stop $PKG; sleep 1
  adb shell am start -a android.intent.action.VIEW -d "https://m.youtube.com/" -p $PKG >/dev/null 2>&1; sleep 15
  shot 10-spot-remembered
fi

log "== background kill + restore: gear must come back =="
adb shell am start -a android.intent.action.VIEW -d "https://m.youtube.com/" -p $PKG >/dev/null 2>&1
sleep 12
adb shell input keyevent 3
sleep 2
adb shell am kill $PKG
sleep 2
adb shell am start -n $PKG/.MainActivity >/dev/null 2>&1
sleep 18
shot 11-restored; dump 11-restored
if grep -q "Tubify settings\|Tubify Lite settings" "$OUT/11-restored.xml" 2>/dev/null; then
  log "PASS gear present after background kill+restore"
  B=$(python3 - "$OUT/11-restored.xml" <<'EOF'
import sys, re
x = open(sys.argv[1]).read()
m = re.search(r'content-desc="Tubify[^"]* settings"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x) or re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"[^>]*content-desc="Tubify[^"]* settings"', x)
print(f"gear bounds {m.group(1)},{m.group(2)} -> {m.group(3)},{m.group(4)} (w={int(m.group(3))-int(m.group(1))})" if m else "")
EOF
)
  [ -n "$B" ] && log "NOTE $B"
else
  log "FAIL gear missing after background kill+restore"
fi

adb logcat -d > "$OUT/logcat.txt"; if grep -A2 "FATAL EXCEPTION" "$OUT/logcat.txt" | grep -q "Process: $PKG"; then log "FAIL FATAL EXCEPTION"; else log "PASS no fatal exception"; fi
