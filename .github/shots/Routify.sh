#!/usr/bin/env bash
# Routify: Tethering, Clients, VPN (empty), VPN with two saved servers, Settings.
source "$(dirname "$0")/lib.sh"
PKG=app.routify
display; immersive
install_apk || exit 1
launch_main() { # the launcher activity by name: debug builds also expose LeakCanary's
  adb shell am force-stop "$PKG" >/dev/null 2>&1
  sleep 1
  adb shell am start -n "$PKG/be.mygod.vpnhotspot.MainActivity" >/dev/null 2>&1
  sleep "${1:-10}"
}
grant ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS NEARBY_WIFI_DEVICES BLUETOOTH_CONNECT BLUETOOTH_SCAN
launch_main 12
allow_dialog; allow_dialog; allow_dialog
tapq "Ok" exact 2 || true
shot 01-tethering
tapq "Clients" bottom 3 || true
shot 02-clients
tapq "VPN" bottom 3 || true
shot 03-vpn

# Two saved servers, written straight into the app's prefs (the same way the app stores them).
LONG='vless://11111111-2222-3333-4444-555555555555@a-very-long-server-address-that-keeps-going-vpnjantit.example.com:443?type=ws&security=tls&sni=a-very-long-server-address-that-keeps-going-vpnjantit.example.com&path=%2Fsome%2Fpath#My very long server name that will not fit on one line at all'
SHORT='vless://11111111-2222-3333-4444-555555555555@10.0.2.2:10452?type=tcp&security=none#Test'
adb root >/dev/null 2>&1; adb wait-for-device; sleep 3
adb shell am force-stop $PKG
python3 - "$LONG" "$SHORT" <<'PY'
import html, json, sys
links = [sys.argv[1], sys.argv[2]]
xml = ('<?xml version="1.0" encoding="utf-8" standalone="yes" ?><map>'
       '<string name="log_level">info</string><string name="mode">proxy</string>'
       '<boolean name="allow_insecure" value="false" /><boolean name="phone_vpn" value="false" />'
       '<boolean name="force_allowlist" value="false" /><int name="selected" value="0" />'
       '<string name="links">%s</string></map>') % html.escape(json.dumps(links), quote=False)
open('/tmp/routify-prefs.xml', 'w').write(xml)
PY
adb shell mkdir -p /data/data/$PKG/shared_prefs
adb push /tmp/routify-prefs.xml /data/data/$PKG/shared_prefs/routify_xray.xml >/dev/null
uid=$(adb shell stat -c %u /data/data/$PKG | tr -d '\r')
adb shell chown -R "$uid:$uid" /data/data/$PKG/shared_prefs
adb shell restorecon -R /data/data/$PKG/shared_prefs
adb unroot >/dev/null 2>&1; adb wait-for-device; sleep 3
launch_main 12
allow_dialog; allow_dialog
tapq "Ok" exact 2 || true
tapq "VPN" bottom 3 || true
shot 04-servers
tapq "Settings" bottom 3 || true
shot 05-settings
echo ROUTIFY DONE
