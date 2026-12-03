#!/usr/bin/env bash
# adb wrapper for GlassDrive: always the SDK adb with the libusb backend (USB hangs without it),
# prefers USB and falls back to wireless (mDNS) when USB does not answer.
export ADB_LIBUSB=1
ADB="$HOME/Android/Sdk/platform-tools/adb"
SERIAL=00166152J000746
if [ -z "${ANDROID_SERIAL:-}" ]; then
  if timeout 5 "$ADB" -s "$SERIAL" shell true 2>/dev/null; then
    export ANDROID_SERIAL=$SERIAL
  else
    ep=$("$ADB" mdns services 2>/dev/null | awk '/tls-connect/{print $NF; exit}')
    [ -n "$ep" ] && "$ADB" connect "$ep" >/dev/null 2>&1 && export ANDROID_SERIAL=$ep
  fi
fi
exec "$ADB" "$@"
