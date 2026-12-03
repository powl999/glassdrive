#!/usr/bin/env bash
# adb wrapper for GlassDrive: always the SDK adb with the libusb backend (USB hangs without it).
# The USB link wedges now and then: a command that times out (ADB_TIMEOUT s, default 30, 0 = none)
# restarts the adb server and is retried once. Falls back to wireless (mDNS) when USB is absent.
export ADB_LIBUSB=1
ADB="$HOME/Android/Sdk/platform-tools/adb"
SERIAL=00166152J000746
T="${ADB_TIMEOUT:-30}"

restart() {
  timeout 5 "$ADB" kill-server >/dev/null 2>&1
  pkill -x adb 2>/dev/null
  timeout 15 "$ADB" start-server >/dev/null 2>&1
  timeout 10 "$ADB" -s "$SERIAL" wait-for-device 2>/dev/null
}

if [ -z "${ANDROID_SERIAL:-}" ]; then
  if timeout 5 "$ADB" -s "$SERIAL" shell true 2>/dev/null; then
    export ANDROID_SERIAL=$SERIAL
  elif restart && timeout 5 "$ADB" -s "$SERIAL" shell true 2>/dev/null; then
    export ANDROID_SERIAL=$SERIAL
  else
    ep=$("$ADB" mdns services 2>/dev/null | awk '/tls-connect/{print $NF; exit}')
    [ -n "$ep" ] && "$ADB" connect "$ep" >/dev/null 2>&1 && export ANDROID_SERIAL=$ep
  fi
fi
[ "$T" = 0 ] && exec "$ADB" "$@"
timeout "$T" "$ADB" "$@"
rc=$?
[ $rc -ne 124 ] && exit $rc
echo "adb.sh: '$1' timed out, restarting adb server" >&2
restart
exec timeout "$T" "$ADB" "$@"
