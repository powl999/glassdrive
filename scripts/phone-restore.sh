#!/usr/bin/env bash
# Undo everything GlassDrive tests change on the phone:
# re-enable Google Android Auto and remove the GlassDrive debug app.
set -u
ADB="$HOME/Android/Sdk/platform-tools/adb"
"$ADB" shell pm enable com.google.android.projection.gearhead
"$ADB" uninstall app.glassdrive || true
echo "Android Auto enabled, GlassDrive removed."
