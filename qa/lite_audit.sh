#!/bin/bash
# usage: lite_audit.sh APK OUTDIR   (Tubify Lite feature audit)
APK=$1; OUT=$2; PKG=${PKG:-com.tubify.lite}; M=${WAITX:-1}
mkdir -p "$OUT"; R="$OUT/report.txt"; : > "$R"
log(){ echo "$*" | tee -a "$R"; }
shot(){ timeout 60 adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null || true; }
dump(){ timeout 60 adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull /sdcard/u.xml "$OUT/$1.xml" >/dev/null 2>&1 || true; }
adb uninstall $PKG >/dev/null 2>&1
adb install -r --no-incremental "$APK" >/dev/null && log "installed $(adb shell getprop ro.build.version.sdk) webview=$(adb shell dumpsys webviewupdate | grep -m1 'Current WebView package' )"
# run NAME URL WAIT extras...
run(){ n=$1; u=$2; w=$3; shift 3
  adb shell am force-stop $PKG; adb logcat -c
  adb shell am start -n $PKG/.MainActivity -a android.intent.action.VIEW -d "$u" "$@" >/dev/null 2>&1
  sleep $((w*M)); shot "$n"; dump "$n"; adb logcat -d > "$OUT/$n.log"
}
H=https://m.youtube.com/
grabprof(){ # grabprof TAG : dump Gecko profile theme state via adb root
  t=$1
  adb root >/dev/null 2>&1; sleep 2
  adb shell "ls /data/data/$PKG/files/ ; ls /data/data/$PKG/files/mozilla/ 2>/dev/null" > "$OUT/profdirs-$t.txt" 2>/dev/null || true
  prof=$(adb shell "ls -d /data/data/$PKG/files/mozilla/*.default* 2>/dev/null" | tr -d '\r' | head -1)
  echo "profile=$prof" >> "$OUT/profdirs-$t.txt"
  if [ -n "$prof" ]; then
    adb shell "cat '$prof/prefs.js'" > "$OUT/prefs-$t.js" 2>/dev/null || true
    adb shell "ls '$prof/storage/default/' 2>/dev/null" > "$OUT/storage-$t.txt" 2>/dev/null || true
    adb shell "ls -R '$prof/storage/default/'https+++m.youtube.com/ 2>/dev/null" > "$OUT/storage-tree-$t.txt" 2>/dev/null || true
    for s in $(adb shell "ls '$prof/storage/default/https+++m.youtube.com/idb/' 2>/dev/null" | tr -d '\r' | grep -a sqlite | grep -av '\-'); do
      adb shell "cat '$prof/storage/default/https+++m.youtube.com/idb/$s'" > "$OUT/idb-$t-$s" 2>/dev/null || true
    done
    for d in $(adb shell "ls -d '$prof/storage/default/'*youtube* 2>/dev/null" | tr -d '\r'); do
      b=$(basename "$d" | tr -cd 'A-Za-z0-9+_-')
      adb shell "cat '$d/ls/data.sqlite'" > "$OUT/ls-$t-$b.sqlite" 2>/dev/null || true
      adb shell "cat '$prof/cookies.sqlite'" > "$OUT/cookies-$t.sqlite" 2>/dev/null || true
    done
  fi
}
if [ "$THEMEONLY" = 1 ]; then
 run x1-light-first "$H" 25 --es tubify_theme light --ez tubify_probe true
 run x2-dark "$H" 25 --es tubify_theme dark --ez tubify_probe true
 grabprof after-x2
 run x3-light-again "$H" 25 --es tubify_theme light --ez tubify_probe true
 adb shell input swipe 160 250 160 600; sleep $((15*M)); shot x3r-reloaded; dump x3r-reloaded; adb logcat -d > "$OUT/x3r-reloaded.log"
 grabprof after-x3
 run x3b-light-twice "$H" 25 --es tubify_theme light --ez tubify_probe true
 run x4-auto "$H" 25 --es tubify_theme auto --ez tubify_probe true
 for f in x1-light-first x2-dark x3-light-again x3b-light-twice x4-auto; do
   log "== $f: $(grep -a 'TubifyTheme\|probe ' "$OUT/$f.log" | tail -6 | tr '\n' '|')"
 done
 log done; exit 0
fi
W="https://m.youtube.com/watch?v=jNQXAC9IVRw"
base="--ez tubify_shorts false --ez tubify_suggestions false --ez tubify_comments false --ez tubify_home false --ez tubify_adblock true --ez tubify_sponsors true --ez tubify_bgplay false --es tubify_theme light"
run h0-home-default $H 25 $base
run h1-home-hide-home $H 25 --ez tubify_home true --es tubify_theme light
grep -h "TUBIFY_TWEAK homeclass" "$OUT/h1-home-hide-home.log" | tail -2 | tee -a "$R"
grep -q "homeclass=true" "$OUT/h1-home-hide-home.log" && log "PASS home class set on /" || log "FAIL home class never set on /"
run s1-shorts-hidden $H 25 --ez tubify_shorts true --ez tubify_home false --es tubify_theme light
grep -q "Shorts" "$OUT/h0-home-default.xml" && log "NOTE Shorts tab present with shorts toggle off"
grep -q 'text="Shorts"\|content-desc="Shorts"' "$OUT/s1-shorts-hidden.xml" && log "FAIL Shorts tab still visible with toggle on" || log "PASS Shorts tab hidden with toggle on"
run w0-watch-default "$W" 30 $base
run w1-watch-hide-comments-suggestions "$W" 30 --ez tubify_comments true --ez tubify_suggestions true --ez tubify_home false --ez tubify_shorts false --es tubify_theme light
run t1-dark $H 20 --es tubify_theme dark --ez tubify_home false --ez tubify_shorts false
run t2-light $H 20 --es tubify_theme light
log "== ad block: tweak logs"; grep -h "TUBIFY_TWEAK" "$OUT/w0-watch-default.log" | sed 's/.*TUBIFY_TWEAK/TUBIFY_TWEAK/' | sort | uniq -c | head -8 | tee -a "$R"
grep -h "TUBIFY_GEAR_ERR\|requires 'TrustedHTML'\|Trusted Types" "$OUT"/*.log | head -3 | tee -a "$R"
log "== background playback"
run b1-bgplay-on "$W" 25 --ez tubify_bgplay true --ez tubify_shorts false --ez tubify_home false --es tubify_theme light
adb shell input tap 160 200; sleep 3
adb shell input keyevent 3; sleep 6
adb shell dumpsys media_session 2>/dev/null | grep -i "state=PlaybackState" | head -3 | tee -a "$R"
adb shell dumpsys audio 2>/dev/null | grep -i "players" -A3 | head -6 | tee -a "$R"
shot b2-after-home
run b3-bgplay-off "$W" 25 --ez tubify_bgplay false --ez tubify_shorts false --ez tubify_home false --es tubify_theme light
adb shell input tap 160 200; sleep 3
adb shell input keyevent 3; sleep 6
adb shell dumpsys media_session 2>/dev/null | grep -i "state=PlaybackState" | head -3 | tee -a "$R"
log done
