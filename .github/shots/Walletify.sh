#!/usr/bin/env bash
# Walletify: home with a real transaction, the add-expense keypad, the quick-access sheet,
# categories and settings, on the shared Pixel 6 surface.
source "$(dirname "$0")/lib.sh"
display; immersive
apk="$(apk_path)"
[ -n "$apk" ] || { echo "no debug APK"; exit 1; }
cp "$apk" /tmp/promo.apk
cd "$APP_DIR" || exit 1
PKG=com.ctmhod.walletify.debug
U=scripts/ui.py
adb install -r /tmp/promo.apk >/dev/null 2>&1
grant POST_NOTIFICATIONS
adb shell cmd uimode night yes
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 12
T() { python3 $U tap-text "$1" >/dev/null 2>&1; sleep "${2:-2}"; }
to_home() {
  local i
  for i in 1 2 3 4 5; do
    texts | grep -q "Hi Alex" && return 0
    adb shell input keyevent 4; sleep 2
  done
  return 1
}
python3 $U tap-first CheckBox >/dev/null 2>&1; sleep 1
for _ in 1 2; do adb shell input swipe 540 1800 540 600 300; sleep 1; done
python3 $U tap-bottom >/dev/null 2>&1; sleep 5
for _ in $(seq 1 12); do
  X=$(python3 $U texts 2>/dev/null)
  case "$X" in *"Adjust your initial balance"*|*"No transactions"*) break;; esac
  case "$X" in
    *"Offline account"*) T "Offline account" 4 ;;
    *"your name"*|*"What's your name"*) adb shell input text Alex; sleep 1; T Next 3 ;;
    *"Start fresh"*) T "Start fresh" 3 ;;
    *"Set currency"*) T Set 3 ;;
    *"Add accounts"*|*"Add categories"*) T Skip 3 ;;
    *) sleep 3 ;;
  esac
done
sleep 2
tapq "prompt_dismiss" exact 2 || true
FAB_X=540; FAB_Y=2247
QA_X=965;  QA_Y=169
MENU_X=847; MENU_Y=2316
# a real income and a real expense, so home shows a sensible balance and a transaction
adb shell input tap $FAB_X $FAB_Y; sleep 4
tapq "ADD INCOME" "" 3 || true
tapq "2" exact 1 || true
tapq "5" exact 1 || true
tapq "0" exact 1 || true
tapq "0" exact 1 || true
xy=$($UI bottomright 0.85)
[ -n "$xy" ] && adb shell input tap $xy && sleep 4
tapq "Investments" "" 3 || true
tapq "Add" exact 3 || true
tapq "prompt_dismiss" exact 1 || true
to_home
adb shell input tap $FAB_X $FAB_Y; sleep 4
tapq "ADD EXPENSE" "" 3 || true
tapq "5" exact 1 || true
tapq "0" exact 1 || true
xy=$($UI bottomright 0.85)
[ -n "$xy" ] && adb shell input tap $xy && sleep 4
tapq "Food" "" 3 || true
tapq "Add" exact 3 || true
tapq "prompt_dismiss" exact 1 || true
to_home
shot 01-home
# the add-expense screen itself
adb shell input tap $FAB_X $FAB_Y; sleep 4
tapq "ADD EXPENSE" "" 3 || true
tapq "5" exact 1 || true
tapq "0" exact 1 || true
shot 02-add-expense
to_home
# the quick-access sheet, then categories and settings from it
adb shell input tap $QA_X $QA_Y; sleep 3
dump && texts > "$OUT/sheet.txt"
shot 05-quick-access
if tapq "Categories" "" 3; then shot 03-categories; to_home; else
  adb shell input tap $MENU_X $MENU_Y; sleep 3
  dump && texts >> "$OUT/sheet.txt"
  if tapq "Categories" "" 3; then shot 03-categories; to_home; fi
fi
adb shell input tap $QA_X $QA_Y; sleep 3
if tapq "Settings" "" 3; then shot 04-settings; else
  adb shell input tap $MENU_X $MENU_Y; sleep 3
  tapq "Settings" "" 3 && shot 04-settings
fi
echo WALLETIFY DONE
