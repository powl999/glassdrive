#!/usr/bin/env bash
# Test helper: keeps answering Android's Wi-Fi device chooser for the dongle's network
# (only needed until Android remembers the approval). Usage: scripts/wifi-approve.sh [ssid] [seconds]
d="$(dirname "$0")"; ssid="${1:-AutoKit-7548}"; end=$((SECONDS + ${2:-300}))
while [ $SECONDS -lt $end ]; do
  "$d/tap-text.sh" "$ssid" && echo "picked $ssid"
  "$d/tap-text.sh" '(Connect|Verbinden|Try again|Erneut versuchen)' && echo "pressed button"
done
