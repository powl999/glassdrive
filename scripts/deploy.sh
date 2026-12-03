#!/usr/bin/env bash
# Build, install and start the GlassDrive debug build on the phone (USB).
# Restarts the adb server first: long logcat/uiautomator sessions wedge its USB transfers.
set -e
cd "$(dirname "$0")/.."
./gradlew -q :app:assembleDebug
export ADB_LIBUSB=1 ANDROID_SERIAL="${ANDROID_SERIAL:-00166152J000746}"
ADB="$HOME/Android/Sdk/platform-tools/adb"
timeout 5 "$ADB" kill-server >/dev/null 2>&1 || true
timeout 15 "$ADB" start-server >/dev/null 2>&1
timeout 15 "$ADB" wait-for-device
timeout 60 "$ADB" push app/build/outputs/apk/debug/app-debug.apk /data/local/tmp/glassdrive.apk >/dev/null
timeout 60 "$ADB" shell 'pm install -r /data/local/tmp/glassdrive.apk && rm /data/local/tmp/glassdrive.apk'
timeout 10 "$ADB" shell am force-stop app.glassdrive
[ "${1:-}" = "--fresh-log" ] && timeout 10 "$ADB" shell run-as app.glassdrive rm -f files/glassdrive.log
timeout 10 "$ADB" shell am start -S -n app.glassdrive/.MainActivity >/dev/null
echo "deployed"
