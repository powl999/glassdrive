#!/usr/bin/env bash
# Whole pipeline on ONE Android device: GlassDrive (phone role) streams over 127.0.0.1 to the
# NeoKit receiver page on the same device; taps and drags go in through `input`, the receiver's
# statistics come out of logcat. Used on the K30 test tablet while no phone was reachable.
# The device does encoding AND decoding here, so the numbers are a pessimistic bound.
# scripts/loopback-k30.sh <serial> [code]
set -u
A=${ADB:-$HOME/Android/Sdk/platform-tools/adb}
s=$1; code=${2:-}
r() { $A -s "$s" shell am broadcast -n app.glassdrive/.debug.DebugReceiver "$@" | sed -n 's/.*data="\(.*\)"/\1/p'; }
[ -z "$code" ] && code=$($A -s "$s" shell run-as app.neokit cat shared_prefs/neokit.xml 2>/dev/null | sed -n 's/.*name="gdCode">\([^<]*\)<.*/\1/p')
$A -s "$s" shell "dumpsys deviceidle whitelist +app.glassdrive" >/dev/null
r --es do stop >/dev/null
$A -s "$s" shell am start -n app.neokit/.glassdrive.GlassDriveActivity >/dev/null
sleep 2
r --es do config --es code "$code" --es transport lan --es host 127.0.0.1 --es port 47800 >/dev/null
r --es do ui --es mode test >/dev/null
r --es do start >/dev/null
sleep 4
# receiver page: menu button "Zurück zum Bild" (1280x800 layout)
$A -s "$s" shell input tap 489 441
sleep 2
$A -s "$s" logcat -c
for i in $(seq 1 25); do $A -s "$s" shell input tap $((150 + (i % 10) * 40)) $((300 + (i % 5) * 50)); sleep 0.5; done
for i in 1 2 3 4 5; do
  $A -s "$s" shell input swipe 950 700 950 150 500; sleep 0.6
  $A -s "$s" shell input swipe 950 150 950 700 500; sleep 0.6
done
sleep 10
$A -s "$s" logcat -d | grep -E "gd: stats" | tail -1 | sed 's/.*gd: stats: //' | tr '|' '\n'
echo "phone side: $(r --es do status)"
