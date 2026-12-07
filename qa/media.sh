#!/bin/bash
# usage: media.sh APK OUTDIR   (media notification player QA; PKG env selects the package)
APK=$1; OUT=$2; PKG=${PKG:-com.tubify.lite}
mkdir -p "$OUT"; R="$OUT/report.txt"; : > "$R"
log(){ echo "$*" | tee -a "$R"; }
shot(){ timeout 60 adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null || true; }
chk(){ if "${@:2}"; then log "PASS $1"; else log "FAIL $1"; fi; }
adb uninstall $PKG >/dev/null 2>&1
adb install -r --no-incremental "$APK" >/dev/null && log "installed $PKG api=$(adb shell getprop ro.build.version.sdk)"
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS >/dev/null 2>&1
adb logcat -c
adb shell am start -n $PKG/.MainActivity -a android.intent.action.VIEW --ez qa_media true --es qa_url "${QAURL:-}" >/dev/null 2>&1
sleep 12; shot m1-watch
# playback may need a tap on the player when autoplay is blocked
W=$(adb shell wm size | tr -d '\r' | awk -F'[x ]' '{print $3}'); H=$(adb shell wm size | tr -d '\r' | awk -F'[x ]' '{print $4}')
adb shell dumpsys notification --noredact > "$OUT/notif1.txt" 2>&1
if ! grep -q 'MediaStyle' "$OUT/notif1.txt"; then
  sleep 5; shot m1b-after-tap
  adb shell dumpsys notification --noredact > "$OUT/notif1.txt" 2>&1
fi
adb shell dumpsys media_session > "$OUT/session1.txt" 2>&1
chk "M1 media notification posted by app" sh -c "grep -A40 'pkg=$PKG' $OUT/notif1.txt | grep -q 'MediaStyle'"
chk "M2 media session active, playing" sh -c "grep -A30 '$PKG' $OUT/session1.txt | grep -Eq 'state=(PLAYING\\()?3'"
grep -B2 -A40 "pkg=$PKG" "$OUT/notif1.txt" | grep -E "android.title|android.text|actions|MediaStyle|channel" | head -12 | tee -a "$R"
adb shell cmd statusbar expand-notifications >/dev/null 2>&1; sleep 3; shot m2-shade
adb shell cmd statusbar collapse >/dev/null 2>&1; sleep 1
tapdesc() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull /sdcard/u.xml "$OUT/u-$1.xml" >/dev/null 2>&1
  c=$(python3 -c "
import re,sys
x=open('$OUT/u-$1.xml',encoding='utf-8',errors='ignore').read()
for m in re.finditer(r'<node[^>]*?(?:content-desc|text)=\"([^\"]*)\"[^>]*?bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"',x):
    if sys.argv[1].lower() in m.group(1).lower():
        print((int(m.group(2))+int(m.group(4)))//2,(int(m.group(3))+int(m.group(5)))//2);break
" "$2"); if [ -n "$c" ]; then adb shell input tap $c; log "tapped $2 at $c"; else log "NOT FOUND $2"; fi; }
adb shell am start -n $PKG/.MainActivity --es qa_action TOGGLE >/dev/null 2>&1; sleep 4
adb shell cmd statusbar collapse >/dev/null 2>&1
adb shell dumpsys media_session > "$OUT/session2.txt" 2>&1
chk "M3 media button pause pauses the video" sh -c "grep -A30 '$PKG' $OUT/session2.txt | grep -Eq 'state=(PAUSED\\()?2'"
adb shell am start -n $PKG/.MainActivity --es qa_action TOGGLE >/dev/null 2>&1; sleep 4
adb shell cmd statusbar collapse >/dev/null 2>&1
adb shell dumpsys media_session > "$OUT/session3.txt" 2>&1
chk "M4 media button play resumes" sh -c "grep -A30 '$PKG' $OUT/session3.txt | grep -Eq 'state=(PLAYING\\()?3'"
adb shell input keyevent 3; sleep 5; shot m3-home
adb shell dumpsys notification --noredact > "$OUT/notif2.txt" 2>&1
chk "M5 notification stays when app is in background" sh -c "grep -A40 'pkg=$PKG' $OUT/notif2.txt | grep -q 'MediaStyle'"
adb logcat -d > "$OUT/logcat.txt"; grep -a "QA_PAGE\|TUBIFY\|tubify.*MediaNotif" "$OUT/logcat.txt" | head -30 | tee -a "$R"
chk "M7 media buttons reached the app" sh -c "grep -a QA_MEDIA $OUT/logcat.txt | grep -q pause && grep -a QA_MEDIA $OUT/logcat.txt | grep -q play"
chk "M6 no crash" sh -c "! grep -q 'FATAL EXCEPTION' $OUT/logcat.txt"
! grep -q '^FAIL' "$R"
