#!/usr/bin/env bash
# Tubify: home (light), settings sheet, About, home (dark), settings (dark).
source "$(dirname "$0")/lib.sh"
PKG=com.tubify.lite
display; immersive
install_apk || exit 1
grant POST_NOTIFICATIONS
adb shell cmd uimode night no
launch 16
shot 01-home
adb shell am force-stop $PKG; sleep 1
adb shell am start -n $PKG/.MainActivity --ez tubify_open_settings true >/dev/null 2>&1
sleep 7
shot 02-settings
for _ in 1 2 3 4 5 6; do
  texts | grep -qi "about" && break
  swipe_up
done
shot 03-about
adb shell cmd uimode night yes; sleep 3
launch 16
shot 04-home-dark
adb shell am force-stop $PKG; sleep 1
adb shell am start -n $PKG/.MainActivity --ez tubify_open_settings true >/dev/null 2>&1
sleep 7
shot 05-settings-dark
adb shell cmd uimode night no
frame_report
echo TUBIFY DONE
