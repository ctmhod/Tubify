#!/usr/bin/env bash
# Stationify: home, search results, playing, saved stations, settings.
source "$(dirname "$0")/lib.sh"
PKG=com.ctmhod.stationify
display; immersive
install_apk || exit 1
grant POST_NOTIFICATIONS
adb shell cmd uimode night no
launch 12
shot 01-home
taprid search_box_card 2 || true
adb shell input text "quran"; sleep 9
adb shell input keyevent 4; sleep 2
shot 02-search
taprid station_name 6 || true
if texts | grep -qi "allow"; then tapq "Allow" "" 2 || true; fi
sleep 12
shot 03-playing
adb shell am start -n $PKG/.MainActivity >/dev/null 2>&1; sleep 6
shot 04-saved-stations
taprid settings_button 4 || tapq "Settings" bottom 4 || true
shot 05-settings
echo "policy: $(adb shell settings get global policy_control | tr -d '\r')"
adb shell dumpsys window | grep -iE "mStableInsets|mSystemBarAttributes" | head -3
adb shell pm disable-user --user 0 com.android.systemui >/dev/null 2>&1
sleep 8
shot 06-diag-nosysui
adb shell pm enable com.android.systemui >/dev/null 2>&1
echo STATIONIFY DONE
