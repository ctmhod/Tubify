#!/usr/bin/env bash
# Shared helpers: one 1080x2400 Pixel 6 surface, no system bars, screenshots of the app only.
set -uo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
OUT=${OUT:-$PWD/shots}
APP_DIR=${APP_DIR:-$PWD/app}
mkdir -p "$OUT"
UI="python3 $HERE/ui.py"

dump() {
  for _ in 1 2 3 4; do
    adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1
    adb pull /sdcard/u.xml /tmp/u.xml >/dev/null 2>&1
    [ -s /tmp/u.xml ] && return 0
    sleep 2
  done
  return 1
}

shot() {
  sleep 2
  adb exec-out screencap -p > "$OUT/$1.png"
  echo "SHOT $1 ($(adb shell wm size | tr -d '\r'), $(adb shell wm density | tr -d '\r'))"
}

tapq() { # tapq LABEL [mode: bottom|exact] [sleep]
  local label="$1" mode="${2:-}" pause="${3:-2}" xy
  dump || { echo "MISS '$label' (no dump)"; return 1; }
  xy=$($UI tap "$label" "$mode")
  if [ -n "$xy" ]; then
    adb shell input tap $xy
    echo "TAP '$label' $mode -> $xy"
    sleep "$pause"
    return 0
  fi
  cp /tmp/u.xml "$OUT/miss-$(echo "$label" | tr -c 'a-zA-Z0-9' '-').xml" 2>/dev/null
  echo "MISS '$label'"
  return 1
}

taprid() { # taprid RESOURCE-ID-SUFFIX [sleep]
  local want="$1" pause="${2:-2}" xy
  dump || return 1
  xy=$($UI rid "$want")
  if [ -n "$xy" ]; then
    adb shell input tap $xy
    echo "TAP rid '$want' -> $xy"
    sleep "$pause"
    return 0
  fi
  echo "MISS rid '$want'"
  return 1
}

texts() { dump && $UI texts; }

swipe_up() { adb shell input swipe 540 1750 540 750 400; sleep 1; }
back() { adb shell input keyevent 4; sleep 2; }

launch() { # launch [wait]
  adb shell am force-stop "$PKG" >/dev/null 2>&1
  sleep 1
  adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  sleep "${1:-8}"
}

display() {
  adb shell wm size 1080x2400 >/dev/null 2>&1
  adb shell wm density 420 >/dev/null 2>&1
  adb shell settings put system font_scale 1.0 >/dev/null 2>&1
  sleep 2
  echo "display: $(adb shell wm size | tr -d '\r') / $(adb shell wm density | tr -d '\r')"
}

immersive() {
  adb shell settings put secure immersive_mode_confirmations confirmed >/dev/null 2>&1
  adb shell settings put global policy_control null >/dev/null 2>&1
  adb shell settings put global hide_error_dialogs 1 >/dev/null 2>&1
  adb shell settings put global window_animation_scale 0 >/dev/null 2>&1
  adb shell settings put global transition_animation_scale 0 >/dev/null 2>&1
  adb shell settings put global animator_duration_scale 0 >/dev/null 2>&1
  sleep 2
}

apk_path() { # prefer an ABI the x86_64 emulator can install
  local all pick
  all=$(find "$APP_DIR" -path '*build/outputs/apk/debug/*.apk' | sort)
  [ -n "$all" ] || return 0
  pick=$(echo "$all" | grep -E 'x86_64|universal' | head -1)
  [ -n "$pick" ] && { echo "$pick"; return 0; }
  echo "$all" | head -1
}

install_apk() {
  local apk
  apk="$(apk_path)"
  [ -n "$apk" ] || { echo "no debug APK under $APP_DIR"; return 1; }
  echo "installing $apk"
  adb install -r --no-incremental "$apk" 2>&1 | tail -2
}

allow_dialog() { # answer a system permission prompt if one is up
  dump || return 0
  local xy
  xy=$($UI tap "Allow" exact)
  if [ -n "$xy" ]; then
    adb shell input tap $xy
    echo "ALLOWED at $xy"
    sleep 3
  fi
}

grant() {
  local p
  for p in "$@"; do adb shell pm grant "$PKG" "android.permission.$p" >/dev/null 2>&1; done
}

# The bottom-most clickable thing on screen (the add button on a list screen).
lowest_tap() { dump && $UI lowest; }
# The right-most clickable in the bottom strip (the keypad's Enter pill).
enter_tap() { dump && $UI bottomright 0.85; }
# The quick-access grid icon in the top bar, wherever immersive mode put it.
quick_tap() {
  dump
  local xy
  xy=$($UI tap "quick access")
  [ -z "$xy" ] && xy=$($UI tap "quick")
  [ -z "$xy" ] && xy="961 190"
  echo "$xy"
}

# Where the app's own window sits on the 1080x2400 surface: the bars are cut off by exactly this much.
frame_report() {
  dump || return 0
  python3 - "$OUT/frame.txt" <<'PY'
import re, sys
x = open('/tmp/u.xml', encoding='utf-8', errors='ignore').read()
m = re.search(r'<node[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)
open(sys.argv[1], 'w').write('root %s\n' % (m.groups() if m else 'none'))
PY
  adb shell dumpsys window | grep -m6 -E "mStableInsets|statusBarHeight|mSystemBarAttributes" >> "$OUT/frame.txt" 2>/dev/null
  echo "FRAME $(head -1 "$OUT/frame.txt")"
}
