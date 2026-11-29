#!/bin/bash
# TEMP: About-section restructure verification. Delete with temp-aboutshot.yml.
# usage: aboutshot.sh PKG APK OUTDIR
PKG=$1; APK=$2; OUT=$3
mkdir -p "$OUT"
adb install -r "$APK" | tee "$OUT/install.log"
grep -q Success "$OUT/install.log" || { echo "INSTALL FAILED"; exit 1; }
adb shell wm size 720x1440; adb shell wm density 320; sleep 2
adb shell cmd uimode night yes; sleep 1

shot(){ adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$OUT/$1.png" >/dev/null 2>&1; }
dump(){ adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull /sdcard/u.xml "$OUT/cur.xml" >/dev/null 2>&1; }
open_settings(){
  adb shell am force-stop $PKG; sleep 1
  adb shell am start -n $PKG/.MainActivity --ez tubify_open_settings true >/dev/null
  sleep 12
  adb shell dumpsys window 2>/dev/null | grep -E "mCurrentFocus|mFocusedApp" | head -2 | grep -q "$PKG" \
    || { adb shell am start -n $PKG/.MainActivity --ez tubify_open_settings true >/dev/null; sleep 12; }
}
scroll_to(){
  for i in 1 2 3 4 5 6 7 8; do
    dump
    grep -q "$1" "$OUT/cur.xml" && return 0
    adb shell input swipe 360 1100 360 450 300; sleep 1
  done
  return 1
}
order_check(){ # file, then text args in required top-to-bottom order
  python3 - "$1" "${@:2}" <<'PYEOF'
import re, sys
xml = open(sys.argv[1], encoding='utf-8', errors='ignore').read()
tops = []
for label in sys.argv[2:]:
    m = re.search(r'text="%s"[^>]*bounds="\[(\d+),(\d+)\]' % re.escape(label), xml)
    if not m:
        m = re.search(r'bounds="\[(\d+),(\d+)\][^>]*text="%s"' % re.escape(label), xml)
    if not m:
        print('MISSING in dump: ' + label); sys.exit(1)
    tops.append((int(m.group(2)), label))
ys = [t[0] for t in tops]
if ys != sorted(ys):
    print('WRONG ORDER: ' + str(tops)); sys.exit(1)
print('ORDER OK: ' + ' < '.join(t[1] for t in tops))
PYEOF
}

switch_state(){ # label -> prints checked true/false of the switch next to the label
  python3 - "$OUT/cur.xml" "$1" <<'PY1'
import re, sys
xml = open(sys.argv[1], encoding='utf-8', errors='ignore').read()
i = xml.find('text="%s"' % sys.argv[2])
if i < 0:
    print('LABEL_MISSING'); sys.exit(0)
m = re.search(r'checked="(true|false)"', xml[i:i+2000])
print(m.group(1) if m else 'SWITCH_MISSING')
PY1
}
tap_text(){ # tap center of the node with this text in the last dump
  B=$(python3 - "$OUT/cur.xml" "$1" <<'PY2'
import re, sys
xml = open(sys.argv[1], encoding='utf-8', errors='ignore').read()
i = xml.find('text="%s"' % sys.argv[2])
m = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml[i:i+600])
print('%d %d' % ((int(m.group(1))+int(m.group(3)))//2, (int(m.group(2))+int(m.group(4)))//2) if m else '')
PY2
)
  [ -n "$B" ] && adb shell input tap $B
}
sheet_open(){ dump; grep -q "Reset to defaults" "$OUT/cur.xml" || grep -q "Check updates" "$OUT/cur.xml"; }

FAIL=0

# --- 1) Developer options OFF: four rows only, no Error log, no Releases, no DEVELOPER header
adb shell settings put global development_settings_enabled 0
open_settings
dump
grep -q 'text="Done"' "$OUT/cur.xml" && echo "floating Done visible without scrolling" || { echo "FAIL: Done not visible before scrolling"; FAIL=1; }
scroll_to "Contact developer" || { echo "FAIL: Contact developer never visible"; FAIL=1; }
shot about-default
for absent in "Error log" "Releases" "Report an issue" "DEVELOPER"; do
  grep -q "$absent" "$OUT/cur.xml" && { echo "FAIL: '$absent' visible with dev options off"; FAIL=1; }
done
order_check "$OUT/cur.xml" "Report issue" "Contact developer" || FAIL=1
# scroll back up to catch the top pair
for i in 1 2 3 4 5 6; do
  dump; grep -q "Check updates" "$OUT/cur.xml" && grep -q "Source code" "$OUT/cur.xml" && break
  adb shell input swipe 360 450 360 1100 300; sleep 1
done
order_check "$OUT/cur.xml" "Check updates" "Source code" || FAIL=1

# --- 2) Developer options ON: Error log appears below Contact developer
adb shell settings put global development_settings_enabled 1
open_settings
scroll_to "Error log" || { echo "FAIL: Error log not visible with dev options on"; FAIL=1; }
shot about-dev-on
order_check "$OUT/cur.xml" "Report issue" "Contact developer" "Error log" || FAIL=1

# --- 3) Full only: Error log screen contains the diagnostics block
if [ "$PKG" = "com.tubify.app" ]; then
  B=$(grep -o 'text="Error log"[^>]*bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' "$OUT/cur.xml" | grep -o 'bounds.*' | grep -o '[0-9]*' | tr '\n' ' ')
  set -- $B
  if [ -n "$4" ]; then
    adb shell input tap $(( ($1+$3)/2 )) $(( ($2+$4)/2 ))
    sleep 3
    dump
    grep -q "Tweaks extension" "$OUT/cur.xml" && echo "diagnostics visible in Error log" || { echo "FAIL: diagnostics missing in Error log screen"; FAIL=1; }
    shot about-errorlog
  else
    echo "FAIL: could not locate Error log row bounds"; FAIL=1
  fi
fi

# --- 4) Apply-on-Done: discard without Done, persist with Done
adb shell settings put global development_settings_enabled 0
open_settings
scroll_to "Hide Shorts" || { echo "FAIL: Hide Shorts never visible"; FAIL=1; }
ORIG=$(switch_state "Hide Shorts")
echo "Hide Shorts initial: $ORIG"
case "$ORIG" in true|false) ;; *) echo "FAIL: cannot read Hide Shorts switch"; FAIL=1; ORIG=false;; esac
tap_text "Hide Shorts"; sleep 1; dump
FLIP=$(switch_state "Hide Shorts")
[ "$FLIP" != "$ORIG" ] && echo "switch toggled visually" || { echo "FAIL: switch did not toggle"; FAIL=1; }
adb shell input keyevent 4; sleep 2
dump
sheet_open && { adb shell input keyevent 4; sleep 2; }
open_settings
scroll_to "Hide Shorts"
BACK=$(switch_state "Hide Shorts")
[ "$BACK" = "$ORIG" ] && echo "discard without Done OK" || { echo "FAIL: change survived close-without-Done ($BACK != $ORIG)"; FAIL=1; }
tap_text "Hide Shorts"; sleep 1
dump; tap_text "Done"; sleep 4
open_settings
scroll_to "Hide Shorts"
SAVED=$(switch_state "Hide Shorts")
[ "$SAVED" = "$FLIP" ] && echo "apply on Done OK" || { echo "FAIL: Done did not apply ($SAVED != $FLIP)"; FAIL=1; }
tap_text "Hide Shorts"; sleep 1
dump; tap_text "Done"; sleep 4

[ "$FAIL" = "0" ] && echo "ABOUTSHOT PASS" || { echo "ABOUTSHOT FAIL"; exit 1; }
