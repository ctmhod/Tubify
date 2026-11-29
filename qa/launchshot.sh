#!/bin/bash
# TEMP: launch-screen + DEVELOPER row-order verification. Delete with temp-launchshot.yml.
# usage: launchshot.sh PKG APK OUTDIR NIGHT(no|yes) DEVSHOT(no|yes)
PKG=$1; APK=$2; OUT=$3; NIGHT=$4; DEVSHOT=$5
mkdir -p "$OUT"
adb install -r "$APK" | tee "$OUT/install.log"
grep -q Success "$OUT/install.log" || { echo "INSTALL FAILED"; exit 1; }
adb shell wm size 720x1440; adb shell wm density 320; sleep 2
adb shell cmd uimode night "$NIGHT"; sleep 1

shot(){ adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$OUT/$1.png" >/dev/null 2>&1; }
focused(){ adb shell dumpsys window 2>/dev/null | grep -E "mCurrentFocus|mFocusedApp" | head -2 | grep -q "$PKG"; }

# cold-start burst: catch the launch frame (black + centered icon)
adb shell am force-stop $PKG; sleep 1
adb shell am start -n $PKG/.MainActivity >/dev/null 2>&1 &
for i in 1 2 3 4 5 6 7 8 9 10 11 12; do
  adb exec-out screencap -p > "$OUT/launch-$i.png" 2>/dev/null || true
done
wait
sleep 20
focused || { adb shell am start -n $PKG/.MainActivity >/dev/null 2>&1; sleep 15; }
shot settled
focused && echo "app focused" || echo "WARN app not focused"

if [ "$DEVSHOT" = "yes" ]; then
  adb shell am force-stop $PKG; sleep 1
  adb shell am start -n $PKG/.MainActivity --ez tubify_open_settings true >/dev/null
  sleep 12
  focused || { adb shell am start -n $PKG/.MainActivity --ez tubify_open_settings true >/dev/null; sleep 12; }
  for i in 1 2 3 4 5 6 7 8; do
    adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1
    adb pull /sdcard/u.xml "$OUT/cur.xml" >/dev/null 2>&1
    grep -q "Report an issue" "$OUT/cur.xml" && break
    adb shell input swipe 360 1100 360 450 300; sleep 1
  done
  shot developer-section
fi
true
