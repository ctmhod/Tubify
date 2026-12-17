#!/usr/bin/env bash
# Stationify: home, the search results for one word, a second list of stations, the saved
# stations and settings.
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
# a second directory list, with a different word, and no player sheet open
taprid search_box_card 2 || true
adb shell input keyevent 123
for _ in 1 2 3 4 5 6 7; do adb shell input keyevent 67; done
sleep 1
adb shell input text "egypt"; sleep 10
adb shell input keyevent 4; sleep 3
shot 03-playing
adb shell am start -n $PKG/.MainActivity >/dev/null 2>&1; sleep 6
shot 04-saved-stations
taprid settings_button 4 || tapq "Settings" bottom 4 || true
shot 05-settings
echo STATIONIFY DONE
