#!/usr/bin/env bash
# Prepare the phone: install GlassDrive, grant its permissions and notification access,
# disable Google Android Auto (it owns the wireless AA Bluetooth service).
# Undo with scripts/phone-restore.sh.
set -eu
cd "$(dirname "$0")/.."
scripts/deploy.sh
A=scripts/adb.sh
for p in BLUETOOTH_CONNECT BLUETOOTH_SCAN ACCESS_FINE_LOCATION NEARBY_WIFI_DEVICES POST_NOTIFICATIONS RECORD_AUDIO READ_PHONE_STATE ANSWER_PHONE_CALLS; do
  $A shell pm grant app.glassdrive android.permission.$p
done
$A shell cmd notification allow_listener app.glassdrive/app.glassdrive.notify.NotificationHub
$A shell pm disable-user --user 0 com.google.android.projection.gearhead
