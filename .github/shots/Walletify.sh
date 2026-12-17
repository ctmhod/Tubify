#!/usr/bin/env bash
# Walletify: the app's own promo walk (dark, seeded wallet) on the same Pixel 6 surface.
source "$(dirname "$0")/lib.sh"
display; immersive
apk="$(apk_path)"
[ -n "$apk" ] || { echo "no debug APK"; exit 1; }
cp "$apk" /tmp/promo.apk
cd "$APP_DIR" || exit 1
bash scripts/promo-shots.sh /tmp/wout
pick() { # pick <glob> <target name>
  local f
  f=$(ls -1 /tmp/wout/$1 2>/dev/null | tail -1)
  if [ -n "$f" ]; then cp "$f" "$OUT/$2.png"; echo "SHOT $2 <- $(basename "$f")"; else echo "MISSING $1 for $2"; fi
}
pick '*-home.png' 01-home
pick '*-add-expense-keypad.png' 02-add-expense
pick '*-categories.png' 03-categories
pick '*-settings.png' 04-settings
pick '*-quick-access.png' 05-quick-access
echo WALLETIFY DONE
