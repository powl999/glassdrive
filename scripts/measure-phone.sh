#!/usr/bin/env bash
# Phone (GlassDrive) -> radio (NeoKit receiver page) measurement with taps and drags on the radio.
# scripts/measure-phone.sh <phone-serial> <radio-serial> <transport> [host] [ui-mode]
#   transport: lan (host = radio IP) | p2p (Wi-Fi Direct to the radio's group)
# The phone stops by itself after 150 s (safety when the phone is only reachable over WLAN adb).
set -u
A=${ADB:-$HOME/Android/Sdk/platform-tools/adb}
p=$1; r=$2; transport=$3; host=${4:-}; mode=${5:-test}
code=$($A -s "$r" shell run-as app.neokit cat shared_prefs/neokit.xml 2>/dev/null | sed -n 's/.*name="gdCode">\([^<]*\)<.*/\1/p')
rp() { $A -s "$p" shell am broadcast -n app.glassdrive/.debug.DebugReceiver "$@" | sed -n 's/.*data="\(.*\)"/\1/p'; }
$A -s "$r" shell am broadcast -n app.glassdrive/.debug.DebugReceiver --es do stop >/dev/null 2>&1   # GlassDrive on the radio itself must not compete
$A -s "$r" shell am start -n app.neokit/.glassdrive.GlassDriveActivity >/dev/null
rp --es do stop >/dev/null
sleep 2
rp --es do config --es code "$code" --es transport "$transport" --es host "$host" --es port 47800 >/dev/null
rp --es do ui --es mode "$mode" >/dev/null
$A -s "$r" logcat -c
t0=$(date +%s%N)
rp --es do start --es stopAfter 150 >/dev/null
# wait for the first frame on the radio
for i in $(seq 1 60); do
  $A -s "$r" logcat -d | grep -q "gd: phone " && break
  sleep 0.5
done
echo "connected after $(( ($(date +%s%N) - t0) / 1000000 )) ms (incl. adb)"
sleep 3
$A -s "$r" shell input tap 489 441     # "Zurück zum Bild" if the menu is open
sleep 2
$A -s "$r" logcat -c
for i in $(seq 1 25); do $A -s "$r" shell input tap $((150 + (i % 10) * 40)) $((300 + (i % 5) * 50)); sleep 0.5; done
for i in 1 2 3 4 5; do
  $A -s "$r" shell input swipe 950 700 950 150 500; sleep 0.6
  $A -s "$r" shell input swipe 950 150 950 700 500; sleep 0.6
done
sleep 10
$A -s "$r" logcat -d | grep -E "gd: stats" | tail -1 | sed 's/.*gd: stats: //' | tr '|' '\n'
echo "phone: $(rp --es do status)"
