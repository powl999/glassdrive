#!/usr/bin/env bash
# Prepare the phone for the M0 test: install GlassDrive, grant its permissions,
# disable Google Android Auto (it owns the wireless AA Bluetooth service).
# Undo with scripts/phone-restore.sh.
set -eu
ADB="$HOME/Android/Sdk/platform-tools/adb"
cd "$(dirname "$0")/.."
"$ADB" install -r app/build/outputs/apk/debug/app-debug.apk
for p in BLUETOOTH_CONNECT BLUETOOTH_SCAN ACCESS_FINE_LOCATION NEARBY_WIFI_DEVICES POST_NOTIFICATIONS; do
  "$ADB" shell pm grant app.glassdrive android.permission.$p
done
"$ADB" shell pm disable-user --user 0 com.google.android.projection.gearhead
"$ADB" shell am start -n app.glassdrive/.MainActivity
