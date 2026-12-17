#!/usr/bin/env bash
# Islamify: the app's own regression sweep, which walks exactly the eight README screens.
source "$(dirname "$0")/lib.sh"
display; immersive
cd "$APP_DIR" || exit 1
bash ci/qa-emulator.sh || echo "walk reported failures, keeping the shots"
pick() {
  local f
  f=$(ls -1 shots/$1 2>/dev/null | tail -1)
  if [ -n "$f" ]; then cp "$f" "$OUT/$2.png"; echo "SHOT $2 <- $(basename "$f")"; else echo "MISSING $1 for $2"; fi
}
pick 'm01-onboarding.png' 01-welcome
pick 'm02-home.png' 02-home
pick 'm03-adhkar.png' 03-adhkar
pick 'm04-adhkar-reader.png' 04-morning-adhkar
pick 'm05-quran.png' 05-quran
pick 'm06-quran-reader.png' 06-quran-reader
pick 'm07-tools.png' 07-tools
pick 'm08-settings.png' 08-settings
echo ISLAMIFY DONE
