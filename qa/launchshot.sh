#!/bin/bash
# TEMP: launch-screen + DEVELOPER row-order verification. Delete with temp-launchshot.yml.
# usage: launchshot.sh PKG APK OUTDIR NIGHT(no|yes) DEVSHOT(no|yes)
PKG=$1; APK=$2; OUT=$3; NIGHT=$4; DEVSHOT=$5
mkdir -p "$OUT"
adb install -r "$APK" >/dev/null
adb shell wm size 720x1440; adb shell wm density 320; sleep 2
adb shell cmd uimode night "$NIGHT"; sleep 1

shot(){ adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$OUT/$1.png" >/dev/null 2>&1; }

# cold-start burst: catch the launch frame (black + centered icon)
adb shell am force-stop $PKG; sleep 1
adb shell am start -n $PKG/.MainActivity >/dev/null 2>&1 &
for i in 1 2 3 4 5 6 7 8; do
  adb exec-out screencap -p > "$OUT/launch-$i.png" 2>/dev/null || true
done
wait
sleep 25
shot settled

if [ "$DEVSHOT" = "yes" ]; then
  adb shell am force-stop $PKG; sleep 1
  adb shell am start -n $PKG/.MainActivity --ez tubify_open_settings true >/dev/null
  sleep 15
  for i in 1 2 3 4 5 6 7 8; do
    adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1
    adb pull /sdcard/u.xml "$OUT/cur.xml" >/dev/null 2>&1
    grep -q "Report an issue" "$OUT/cur.xml" && break
    adb shell input swipe 360 1100 360 450 300; sleep 1
  done
  shot developer-section
fi
true
