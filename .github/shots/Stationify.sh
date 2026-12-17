#!/usr/bin/env bash
# Stationify: home, search results, the playing station with its player sheet open,
# saved stations, settings.
source "$(dirname "$0")/lib.sh"
PKG=com.ctmhod.stationify
display; immersive
install_apk || exit 1
grant POST_NOTIFICATIONS
# the app asks to be exempt from battery optimisation before its first play; give it that up front
adb shell cmd deviceidle whitelist +$PKG >/dev/null 2>&1
adb shell appops set $PKG RUN_IN_BACKGROUND allow >/dev/null 2>&1
adb shell cmd uimode night no
launch 12
shot 01-home
taprid search_box_card 2 || true
adb shell input text "quran"; sleep 9
adb shell input keyevent 4; sleep 2
shot 02-search
taprid station_name 6 || true
for _ in $(seq 1 8); do
  if texts | grep -qi "background"; then tapq "ALLOW" exact 3 || tapq "Allow" "" 3 || true; break; fi
  sleep 2
done
sleep 12
# open the player sheet so the shot shows the station, its artwork and its details
taprid player_station_name 3 || tapq "Quran Radio" "" 3 || true
sleep 3
shot 03-playing
back; sleep 2
adb shell am start -n $PKG/.MainActivity >/dev/null 2>&1; sleep 6
shot 04-saved-stations
taprid settings_button 4 || tapq "Settings" bottom 4 || true
shot 05-settings
echo STATIONIFY DONE
