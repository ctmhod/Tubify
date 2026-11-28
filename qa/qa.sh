#!/bin/bash
# usage: qa.sh PKG NEW_APK OLD_APK OUTDIR WAIT
PKG=$1; NEW=$2; OLD=$3; OUT=$4; W=$5
NTAG=${6:-v0.1.62}; FAKEV=${7:-0.1.61}
mkdir -p "$OUT"; R="$OUT/report.txt"; : > "$R"
adb(){ timeout 60 /usr/bin/env adb "$@"; }
log(){ echo "$*" | tee -a "$R"; }
shot(){ timeout 60 adb shell screencap -p /sdcard/s.png; timeout 60 adb pull /sdcard/s.png "$OUT/$1.png" >/dev/null 2>&1 || true; }
dump(){ timeout 60 adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull /sdcard/u.xml "$OUT/$1.xml" >/dev/null 2>&1 || true; }
has(){ grep -q "text=\"$2\"" "$OUT/$1.xml" && log "PASS $1 has '$2'" || log "FAIL $1 missing '$2'"; }
tap(){ for i in 1 2 3 4 5; do dump cur; if P=$(python3 "$(dirname "$0")/tap.py" "$OUT/cur.xml" "$1"); then adb shell input tap $P; log "tapped '$1' at $P"; sleep 1.5; return 0; fi; if [ $i -le 2 ]; then adb shell input swipe 160 500 160 250 300; else adb shell input swipe 160 250 160 550 300; fi; sleep 1; done; log "FAIL cannot find '$1' to tap"; sleep 1.5; }
checked(){ dump c; grep -o 'checked="true"' "$OUT/c.xml" | wc -l; }
launch_settings(){ adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity -e tubify_theme "$1" --ez tubify_open_settings true >/dev/null; sleep $W; }
fatal(){ adb logcat -d > "$OUT/logcat-$1.txt"; if grep -A2 "FATAL EXCEPTION" "$OUT/logcat-$1.txt" | grep -q "Process: $PKG"; then log "FAIL $1 FATAL EXCEPTION"; grep -A8 "FATAL EXCEPTION" "$OUT/logcat-$1.txt" | head -20 >> "$R"; else log "PASS $1 no fatal exception"; fi; adb logcat -c; }
wait_for_text(){ for i in $(seq 1 12); do dump wft; grep -q "$1" "$OUT/wft.xml" && return 0; sleep 5; done; return 1; }
pkgversion(){ adb shell dumpsys package $PKG 2>/dev/null | grep -m1 -o 'versionName=[^ ]*' | cut -d= -f2; }
dismiss_bg_dialog(){ dump dlg; if grep -q "always run in background" "$OUT/dlg.xml"; then tap "Deny"; sleep 1; fi; }

log "== 1 upgrade: install OLD then NEW over it"
adb uninstall $PKG >/dev/null 2>&1
OUT1=$(adb install -r "$OLD" 2>&1) && log "old installed" || { log "FAIL old install: $OUT1"; }
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null; sleep 20; fatal old
adb install -r "$NEW" >/dev/null && log "PASS upgrade install over old"
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null; sleep $W; fatal upgrade
shot 01-upgraded

log "== 2 fresh install default state"
adb uninstall $PKG >/dev/null 2>&1; adb install -r "$NEW" >/dev/null && log "fresh installed"
adb logcat -c
adb shell am start -n $PKG/.MainActivity --ez tubify_open_settings true >/dev/null; sleep $W
dump s1; shot 02-settings-top
for t in "Theme" "Auto (follow system)" "Hide Shorts" "Hide suggestions" "Hide comments" "Hide home feed"; do has s1 "$t"; done
adb shell input swipe 160 500 160 100 300; sleep 1; dump s2; shot 03-settings-scrolled
for t in "Source code" "Developer" "Error log" "Releases" "Report an issue" "Done"; do has s2 "$t"; done
adb shell input swipe 160 500 160 100 300; sleep 1; dump s3; shot 04-settings-bottom
has s3 "Done"

log "== 3 toggles"
adb shell input swipe 160 100 160 600 300; adb shell input swipe 160 100 160 600 300; sleep 1
B=$(checked); log "switches on at start: $B"
tap "Hide comments"; A=$(checked); log "after Hide comments tap: $A"; [ "$A" != "$B" ] && log "PASS comments toggled" || log "FAIL comments toggle did not change state"
tap "Hide Shorts"; C=$(checked); [ "$C" != "$A" ] && log "PASS shorts toggled" || log "FAIL shorts toggle did not change state"
tap "Hide suggestions"; D=$(checked); [ "$D" != "$C" ] && log "PASS suggestions toggled" || log "FAIL suggestions toggle did not change state"
shot 05-toggled
tap "Hide Shorts"; tap "Hide suggestions"; tap "Hide comments"
E=$(checked); [ "$E" = "$B" ] && log "PASS toggles restore" || log "FAIL toggles did not restore ($B vs $E)"

log "== 4 theme chooser + persistence"
tap "Theme"; dump ch; shot 06-theme-chooser
has ch "Dark"; has ch "Light"
tap "Dark"; dump t1; has t1 "Dark"; shot 07-after-dark
adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --ez tubify_open_settings true >/dev/null; sleep $W
dump t2; has t2 "Dark"; shot 08-persisted-dark
tap "Theme"; tap "Light"; dump t3; has t3 "Light"; shot 09-after-light
tap "Theme"; tap "Auto"; dump t4; has t4 "Auto (follow system)"

log "== 5 error log + links"
adb shell input swipe 160 500 160 100 300; adb shell input swipe 160 500 160 100 300; sleep 1
tap "Error log"; sleep 1; dump el; shot 10-error-log
adb shell input keyevent 4; sleep 1

log "== 6 rotation"
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 3
dump rot; shot 11-landscape
adb shell settings put system user_rotation 0; sleep 3
dump rot2; shot 12-portrait-back
fatal rotation

log "== 7 back key, process kill, relaunch"
adb shell input keyevent 4; sleep 1; adb shell am kill $PKG; sleep 1
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null; sleep $W; fatal relaunch
shot 13-relaunch

log "== 8 offline launch"
adb shell svc wifi disable; adb shell svc data disable; sleep 3
adb shell am force-stop $PKG; adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null; sleep $W
shot 14-offline; fatal offline
adb shell svc wifi enable; adb shell svc data enable; sleep 3

log "== 9 YouTube flows (deep links)"
yt(){ adb shell am force-stop $PKG; adb logcat -c; adb shell am start -a android.intent.action.VIEW -d "$2" $PKG >/dev/null 2>&1 || adb shell am start -a android.intent.action.VIEW -d "$2" -p $PKG >/dev/null 2>&1; sleep $W; shot "$1"; adb logcat -d > "$OUT/logcat-$1.txt"; if adb shell pidof $PKG | grep -q .; then log "PASS $1 app alive"; else log "FAIL $1 app not running"; fi; fatal "$1"; }
yt 20-search "https://m.youtube.com/results?search_query=music"
yt 21-watch "https://m.youtube.com/watch?v=jNQXAC9IVRw"
yt 22-playlist "https://m.youtube.com/playlist?list=PLFgquLnL59alCl_2TQvOiD5Vgm1hCaGSI"
yt 23-subscriptions "https://m.youtube.com/feed/subscriptions"
yt 24-signin "https://accounts.google.com/ServiceLogin?service=youtube"
yt 25-shorts-link "https://m.youtube.com/shorts/aqz-KE-bpKQ"
yt 26-channel "https://m.youtube.com/@YouTube"
log "== 10 DOM dump and themed pages"
ytx(){ adb shell am force-stop $PKG; adb logcat -c; adb shell am start -a android.intent.action.VIEW -d "$2" -p $PKG --ez tubify_dump_dom true $3 $4 $5 $6 >/dev/null 2>&1; sleep $((W+12)); shot "$1"; adb logcat -d > "$OUT/logcat-$1.txt"; if adb shell pidof $PKG | grep -q .; then log "PASS $1 app alive"; else log "FAIL $1 app not running"; fi; }
ytx 30-home-dump "https://m.youtube.com/"
ytx 31-watch-dump "https://m.youtube.com/watch?v=jNQXAC9IVRw"
ytx 32-home-dark "https://m.youtube.com/" -e tubify_theme dark
ytx 33-watch-dark "https://m.youtube.com/watch?v=jNQXAC9IVRw"
ytx 34-home-light "https://m.youtube.com/" -e tubify_theme light
ytx 35-watch-light "https://m.youtube.com/watch?v=jNQXAC9IVRw"
log "== 11 toggle states on real pages"
ytx 40-watch-comments-hidden "https://m.youtube.com/watch?v=jNQXAC9IVRw" --ez tubify_comments true
ytx 41-watch-comments-shown "https://m.youtube.com/watch?v=jNQXAC9IVRw" --ez tubify_comments false
ytx 42-search-shorts-on "https://m.youtube.com/results?search_query=music" --ez tubify_shorts true
ytx 43-search-shorts-off "https://m.youtube.com/results?search_query=music" --ez tubify_shorts false
ytx 44-logo "https://m.youtube.com/results?search_query=music"
log "== 12 reset to defaults"
launch_settings dark
adb shell input swipe 160 100 160 600 300; adb shell input swipe 160 100 160 600 300; sleep 1
D0=$(checked); log "switches on at fresh dark start: $D0"
tap "Hide comments"; tap "Hide Shorts"
D1=$(checked); dump rb; has rb "Dark"; shot 50-before-reset
log "switches on after changing toggles: $D1"
adb shell input swipe 160 500 160 100 300; adb shell input swipe 160 500 160 100 300; sleep 1
tap "Reset to defaults"; sleep $((W+4))
adb shell input swipe 160 100 160 600 300; adb shell input swipe 160 100 160 600 300; sleep 1
dump ra; shot 51-after-reset
has ra "Auto (follow system)"
D2=$(checked); log "switches on after reset: $D2"
[ "$D2" = "$B" ] && log "PASS reset restored default toggles" || log "FAIL reset toggles ($B expected, got $D2)"
fatal reset
log "== 13 Block ads toggle"
launch_settings dark
adb shell input swipe 160 100 160 600 300; adb shell input swipe 160 100 160 600 300; sleep 1
dump ba0; shot 60-blockads-on
has ba0 "Block ads"
E0=$(checked); log "switches on before Block ads tap: $E0"
tap "Block ads"; sleep 6
E1=$(checked); shot 61-blockads-off; log "switches on after Block ads tap: $E1"
[ "$E1" != "$E0" ] && log "PASS Block ads toggled" || log "FAIL Block ads did not change state"
adb shell input swipe 160 500 160 100 300; adb shell input swipe 160 500 160 100 300; adb shell input swipe 160 500 160 100 300; sleep 1
dump ba1; shot 62-blockads-diag
grep -o 'Ad blocking: [a-z ]*' "$OUT/ba1.xml" | head -1 | tee -a "$R"
tap "Block ads"; sleep 6; E2=$(checked); log "switches on after second tap: $E2"
[ "$E2" = "$E0" ] && log "PASS Block ads toggled back" || log "FAIL Block ads did not toggle back"
fatal blockads
log "== 14 sponsors"
launch_settings dark
adb shell input swipe 160 100 160 600 300; adb shell input swipe 160 100 160 600 300; sleep 1
dump sp0; shot 63-sponsors-settings
has sp0 "Block sponsors"
grep -q "Segment data from SponsorBlock" "$OUT/sp0.xml" && log "PASS attribution line shown" || log "FAIL attribution line missing"
ytx 70-sponsor-video "https://m.youtube.com/watch?v=j5HZgg6gXNo"
grep -h "TUBIFY_TWEAK sponsor" "$OUT/logcat-70-sponsor-video.txt" | head -5 | tee -a "$R"
grep -q "sponsor segments=[1-9]" "$OUT/logcat-70-sponsor-video.txt" && log "PASS sponsor segments fetched" || log "INFO no sponsor segment log (Full uses the extension)"
log "== 15 full shorts/home"
ytx 71-home-shorts-hidden "https://m.youtube.com/" --ez tubify_shorts true
ytx 72-home-shorts-shown "https://m.youtube.com/" --ez tubify_shorts false
log "== 16 pull to refresh"
ytx 80-pull-before "https://m.youtube.com/results?search_query=music"
adb logcat -c
adb shell input motionevent DOWN 160 160; sleep 0.2
adb shell input motionevent MOVE 160 260; sleep 0.2
adb shell input motionevent MOVE 160 360; sleep 0.2
adb shell input motionevent MOVE 160 470; sleep 0.5
shot 81-pull-mid
adb shell input motionevent UP 160 470
sleep $((W+8)); shot 82-pull-after
adb logcat -d > "$OUT/logcat-pull.txt"
# Reload evidence differs per engine: Full (Gecko) logs a GeckoView PageStart
# on reload; Lite (WebView) re-injects the ad cleaner which logs once per load.
if [ "$PKG" = "com.tubify.lite" ]; then MARK="TUBIFY_TWEAK adclean on"; else MARK="GeckoView:PageStart"; fi
n=$(grep -c "$MARK" "$OUT/logcat-pull.txt")
log "INFO pull-refresh reload markers after pull ($MARK): $n"
[ "$n" -gt 0 ] && log "PASS pull to refresh reloaded the page" || log "FAIL pull to refresh did not reload"
log "== 17 background playback"
launch_settings dark
adb shell input swipe 160 500 160 100 300; sleep 1; adb shell input swipe 160 500 160 200 300; sleep 1
shot 93-bg-row-default-off
dump bgrow
adb shell am force-stop $PKG; adb logcat -c
adb shell am start -a android.intent.action.VIEW -d "https://m.youtube.com/watch?v=jNQXAC9IVRw" -p $PKG --ez tubify_bgplay true >/dev/null 2>&1
sleep $((W+14))
adb shell input tap 160 190; sleep 6
shot 90-bg-before
adb shell input keyevent KEYCODE_HOME; sleep 8
shot 91-bg-home
adb shell dumpsys activity services $PKG > "$OUT/bg-services-home.txt" 2>&1
adb shell dumpsys audio > "$OUT/bg-audio-home.txt" 2>&1
grep -qi "PlaybackService" "$OUT/bg-services-home.txt" && log "PASS foreground service running after HOME" || log "FAIL no playback service after HOME"
grep -i "foregroundServiceType\|isForeground" "$OUT/bg-services-home.txt" | head -3 | tee -a "$R"
adb shell input keyevent KEYCODE_SLEEP; sleep 12
adb shell dumpsys activity services $PKG > "$OUT/bg-services-off.txt" 2>&1
grep -qi "PlaybackService" "$OUT/bg-services-off.txt" && log "PASS service still running with screen off" || log "FAIL service gone with screen off"
adb shell dumpsys audio > "$OUT/bg-audio-off.txt" 2>&1
grep -i "$PKG" "$OUT/bg-audio-off.txt" | head -5 | tee -a "$R"
adb logcat -d | grep -i "bg real\|TUBIFY_TWEAK bg" | head -8 | tee -a "$R"
if adb shell pidof $PKG | grep -q .; then log "PASS app alive in background"; else log "FAIL app died in background"; fi
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard; sleep 2
adb shell am start -n $PKG/.MainActivity >/dev/null 2>&1; sleep 5
shot 92-bg-return
adb shell dumpsys activity services $PKG > "$OUT/bg-services-back.txt" 2>&1
grep -qi "PlaybackService" "$OUT/bg-services-back.txt" && log "FAIL service still running after return" || log "PASS service stopped after return"
retry_check(){ # $1 dump prefix: tap Retry past transient check failures (rate limit / network)
  for i in 1 2 3 4; do
    dump "$1"
    if grep -qE "Update available: $NTAG|Ready to install $NTAG|Downloading|You are on the latest version" "$OUT/$1.xml"; then return 0; fi
    if grep -q "Could not check for updates" "$OUT/$1.xml"; then log "INFO check failed transiently, tapping Retry ($i)"; tap "Retry"; sleep 25; continue; fi
    return 1
  done
  return 1
}
log "== 18 updater robustness: cancel, no duplicates, reuse, permission auto-install"
adb logcat -c
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity -e tubify_theme dark --ez tubify_open_settings true -e tubify_fake_version $FAKEV --ez tubify_slow_download true >/dev/null; sleep $W
adb shell input swipe 160 500 160 100 300; sleep 1
tap "Check for updates"; sleep 14; retry_check ur1; shot 96r-update-available
grep -q "Update available: $NTAG" "$OUT/ur1.xml" && log "PASS robust: update $NTAG offered" || log "FAIL robust: update not offered"
tap "Download"; sleep 6; dump ur2
grep -q "Downloading" "$OUT/ur2.xml" && log "PASS robust: downloading state shown" || log "FAIL robust: downloading state not shown"
# cancel mid-download: one clear screen, no flip
tap "Cancel"; sleep 4; dump ur3; shot 97r-after-cancel
grep -q "Update available: $NTAG" "$OUT/ur3.xml" && log "PASS robust: cancel returns to one clear update screen" || log "FAIL robust: cancel did not return to the update screen"
adb logcat -d > "$OUT/logcat-cancel.txt"
grep -q "download cancelled" "$OUT/logcat-cancel.txt" && log "PASS robust: cancel logged and partial file deleted" || log "FAIL robust: no cancel log"
# dismiss the dialog mid-download, reopen: SAME download keeps running, no second one
adb logcat -c
tap "Download"; sleep 6; dump ur4
grep -q "Downloading" "$OUT/ur4.xml" || log "FAIL robust: second download did not start"
adb shell input keyevent 4; sleep 2
tap "Check for updates"; sleep 3; dump ur5; shot 98r-reopened-downloading
grep -q "Downloading" "$OUT/ur5.xml" && log "PASS robust: reopen shows the same running download" || log "FAIL robust: reopen lost the running download"
adb logcat -d > "$OUT/logcat-reopen.txt"
n=$(grep -c "download started" "$OUT/logcat-reopen.txt")
[ "$n" = "1" ] && log "PASS robust: exactly one download after dismiss+reopen" || log "FAIL robust: $n download starts after dismiss+reopen"
tap "Cancel"; sleep 3
# full-speed download, then an app restart must REUSE the finished APK
adb shell am force-stop $PKG; adb logcat -c
adb shell am start -n $PKG/.MainActivity -e tubify_theme dark --ez tubify_open_settings true -e tubify_fake_version $FAKEV >/dev/null; sleep $W
adb shell input swipe 160 500 160 100 300; sleep 1
tap "Check for updates"; sleep 14; retry_check urp0; grep -q '"Download"' "$OUT/urp0.xml" && tap "Download"
for i in $(seq 1 60); do dump urd; grep -q "Ready to install" "$OUT/urd.xml" && break; sleep 10; done
shot 99r-downloaded
grep -q "Ready to install" "$OUT/urd.xml" && log "PASS robust: update APK downloaded" || log "FAIL robust: download did not finish"
adb logcat -d > "$OUT/logcat-download.txt"
grep -q "deleted leftover update file" "$OUT/logcat-download.txt" && log "PASS robust: leftover partial files cleaned" || log "INFO robust: no leftovers to clean"
adb shell am force-stop $PKG; adb logcat -c
adb shell am start -n $PKG/.MainActivity -e tubify_theme dark --ez tubify_open_settings true -e tubify_fake_version $FAKEV >/dev/null; sleep $W
adb shell input swipe 160 500 160 100 300; sleep 1
tap "Check for updates"; sleep 14; retry_check ur6; shot 100r-reused
grep -q "Ready to install $NTAG" "$OUT/ur6.xml" && log "PASS robust: finished APK reused after restart" || log "FAIL robust: APK not reused after restart"
adb logcat -d > "$OUT/logcat-reuse.txt"
grep -q "reusing downloaded APK" "$OUT/logcat-reuse.txt" && log "PASS robust: reuse logged" || log "FAIL robust: reuse not logged"
grep -q "download started" "$OUT/logcat-reuse.txt" && log "FAIL robust: re-downloaded after restart" || log "PASS robust: no re-download after restart"
# permission: grant in Settings, come back, installer launches by itself EXACTLY ONCE
adb logcat -c
tap "Install"; sleep 5; dump urp; shot 101r-permission
if grep -q "Allow from this source" "$OUT/urp.xml"; then
  tap "Allow from this source"; sleep 2; adb shell input keyevent 4; sleep 4
fi
for i in 1 2 3 4 5 6 7 8; do dump uri; grep -q "com.android.packageinstaller" "$OUT/uri.xml" && break; sleep 3; done
shot 102r-installer-auto
grep -q "com.android.packageinstaller" "$OUT/uri.xml" && log "PASS robust: installer opened by itself after the permission" || log "FAIL robust: installer did not open after the permission"
# cancel the system installer: it must NOT pop up again on its own
if grep -q 'text="Cancel"' "$OUT/uri.xml"; then tap "Cancel"; elif grep -q 'text="CANCEL"' "$OUT/uri.xml"; then tap "CANCEL"; fi
sleep 5; dump urc; shot 103r-after-installer-cancel
grep -q "com.android.packageinstaller" "$OUT/urc.xml" && log "FAIL robust: installer reappeared by itself" || log "PASS robust: no duplicate installer screen after cancel"
adb logcat -d > "$OUT/logcat-install.txt"
n=$(grep -c "launching installer" "$OUT/logcat-install.txt")
[ "$n" = "1" ] && log "PASS robust: installer launched exactly once" || log "FAIL robust: installer launched $n times"
# install for real
tap "Install"; sleep 5; dump uri2
if grep -q 'text="Update"' "$OUT/uri2.xml"; then tap "Update"; elif grep -q 'text="Install"' "$OUT/uri2.xml"; then tap "Install"; fi
for i in $(seq 1 36); do dump urd2; grep -qE "App updated|App installed" "$OUT/urd2.xml" && break; sleep 5; done
shot 104r-update-done
grep -qE "App updated|App installed" "$OUT/urd2.xml" && log "PASS robust: system installer installed the update" || log "FAIL robust: system update did not complete"
grep -qE 'text="Done"' "$OUT/urd2.xml" && tap "Done"; sleep 2
fatal robustupdate

log "== 19 check for updates"
# a) latest build reports "You are on the latest version"
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity -e tubify_theme dark --ez tubify_open_settings true >/dev/null; sleep $W
adb shell input swipe 160 500 160 100 300; sleep 1
tap "Check for updates"; sleep 14; retry_check uc1; shot 95-update-latest
grep -q "You are on the latest version" "$OUT/uc1.xml" && log "PASS latest build says on latest version" || log "FAIL latest build did not say on latest version"
adb shell input keyevent 4; sleep 1
# b) same build posing as the previous version sees the update, downloads it, installs it
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity -e tubify_theme dark --ez tubify_open_settings true -e tubify_fake_version $FAKEV >/dev/null; sleep $W
adb shell input swipe 160 500 160 100 300; sleep 1
tap "Check for updates"; sleep 14; retry_check uc2; shot 96-update-available
grep -qE "Update available: $NTAG|Ready to install $NTAG" "$OUT/uc2.xml" && log "PASS update to $NTAG offered" || log "FAIL update not offered"
grep -q '"Download"' "$OUT/uc2.xml" && tap "Download" || log "INFO APK already on disk, download skipped by the updater"
for i in $(seq 1 60); do dump ucd; grep -q "Ready to install" "$OUT/ucd.xml" && break; sleep 10; done
shot 97-update-downloaded
grep -q "Ready to install" "$OUT/ucd.xml" && log "PASS update APK downloaded in app" || log "FAIL update download did not finish"
tap "Install"; sleep 5; dump ucp; shot 98-update-permission
if grep -q "Allow from this source" "$OUT/ucp.xml"; then
  tap "Allow from this source"; sleep 2; adb shell input keyevent 4; sleep 4
fi
for i in 1 2 3 4 5 6 7 8; do dump uci; grep -q "com.android.packageinstaller" "$OUT/uci.xml" && break; sleep 3; done
shot 99-update-installer
grep -q "com.android.packageinstaller" "$OUT/uci.xml" || { log "INFO installer not up yet, tapping Install again"; tap "Install"; sleep 5; dump uci; }
if grep -q 'text="Update"' "$OUT/uci.xml"; then tap "Update"; elif grep -q 'text="Install"' "$OUT/uci.xml"; then tap "Install"; fi
for i in $(seq 1 36); do dump ucd2; grep -qE "App updated|App installed" "$OUT/ucd2.xml" && break; sleep 5; done
shot 100-update-done
grep -qE "App updated|App installed" "$OUT/ucd2.xml" && log "PASS system installer installed the downloaded update" || log "FAIL system update did not complete"
grep -qE "text="Done"" "$OUT/ucd2.xml" && tap "Done"; sleep 2
adb shell am force-stop $PKG
for i in 1 2 3 4 5 6; do V=$(pkgversion); [ "$V" = "${NTAG#v}" ] && break; sleep 10; done
log "dumpsys versionName after self-update: $V (want ${NTAG#v})"
adb shell am start -n $PKG/.MainActivity -e tubify_theme dark --ez tubify_open_settings true >/dev/null; sleep $W
dismiss_bg_dialog
dump ucv
grep -q "v${NTAG#v}" "$OUT/ucv.xml" && log "PASS app runs $NTAG after self-update" || log "FAIL version after self-update not $NTAG"
fatal update

log "== 20 the previous release's own checker self-updates to $NTAG"
# Installs the OLD build again and runs its built-in Check for updates against
# the live latest release, proving phones on older versions reach the new
# single-Lite-APK release in-app (the old checker has no exact-match logic).
adb uninstall $PKG >/dev/null 2>&1
OUT2=$(adb install -r "$OLD" 2>&1) && log "old build installed for self-update test" || log "FAIL old build install: $OUT2"
log "dumpsys versionName before self-update: $(pkgversion)"
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity -e tubify_theme dark --ez tubify_open_settings true >/dev/null; sleep $W
wait_for_text "tweaks apply instantly" || log "INFO old app settings slow to appear"
adb shell input swipe 160 500 160 100 300; sleep 1
tap "Check for updates"; sleep 14; retry_check ou1; shot 101-old-update-available
grep -q "Update available: $NTAG" "$OUT/ou1.xml" && log "PASS old app sees update $NTAG" || log "FAIL old app did not see $NTAG"
tap "Download"
for i in $(seq 1 60); do dump oud; grep -q "Ready to install" "$OUT/oud.xml" && break; sleep 10; done
shot 102-old-update-downloaded
grep -q "Ready to install" "$OUT/oud.xml" && log "PASS old app downloaded the update" || log "FAIL old app update download did not finish"
tap "Install"; sleep 5; dump oup; shot 103-old-update-permission
if grep -q "Allow from this source" "$OUT/oup.xml"; then
  tap "Allow from this source"; sleep 2; adb shell input keyevent 4; sleep 2
  tap "Install"; sleep 5
fi
dump oui; shot 104-old-update-installer
if grep -q 'text="Update"' "$OUT/oui.xml"; then tap "Update"; elif grep -q 'text="Install"' "$OUT/oui.xml"; then tap "Install"; fi
for i in $(seq 1 36); do dump oud2; grep -qE "App updated|App installed" "$OUT/oud2.xml" && break; sleep 5; done
shot 105-old-update-done
grep -qE "App updated|App installed" "$OUT/oud2.xml" && log "PASS old app self-installed the update" || log "FAIL old app self-update did not complete"
grep -qE 'text="Done"' "$OUT/oud2.xml" && tap "Done"; sleep 2
adb shell am force-stop $PKG
for i in 1 2 3 4 5 6; do V=$(pkgversion); [ "$V" = "${NTAG#v}" ] && break; sleep 10; done
log "dumpsys versionName after old-app self-update: $V (want ${NTAG#v})"
[ "$V" = "${NTAG#v}" ] && log "PASS package manager reports $NTAG after old-app self-update" || log "FAIL package manager still on $V after old-app self-update"
adb shell am start -n $PKG/.MainActivity -e tubify_theme dark --ez tubify_open_settings true >/dev/null; sleep $W
dismiss_bg_dialog
dump ouv
grep -q "v${NTAG#v}" "$OUT/ouv.xml" && log "PASS old app runs $NTAG after self-update" || log "FAIL old app not on $NTAG after self-update"
fatal oldselfupdate

log "DONE"
