#!/usr/bin/env bash
# Vpnify: main, servers sheet, add a server, paste, settings. Uses the app's own capture walk.
source "$(dirname "$0")/lib.sh"
display; immersive
cd "$APP_DIR" || exit 1
bash ci/capture-shots.sh
for f in 01-main 02-servers 03-add-server 04-paste 05-settings; do
  if [ -f "shots/$f.png" ]; then cp "shots/$f.png" "$OUT/$f.png"; echo "SHOT $f"; else echo "MISSING $f"; fi
done
echo VPNIFY DONE
