#!/usr/bin/env bash
# Starts a stream with some encoder tuning keys left out and prints how many frames came out.
# Needs a running receiver (radio app or scripts/gd_pc.py radio) the phone app is configured for.
# scripts/enc-probe.sh <serial> "<skip,list>" [plain]
A=${ADB:-$HOME/Android/Sdk/platform-tools/adb}
s=$1; skip=$2; mode=${3:-normal}
r() { $A -s "$s" shell am broadcast -n app.glassdrive/.debug.DebugReceiver "$@" | sed -n 's/.*data="\(.*\)"/\1/p'; }
r --es do stop >/dev/null
$A -s "$s" shell "dumpsys deviceidle whitelist +app.glassdrive" >/dev/null
sleep 1
r --es do enc --es v "$mode" --es skip "$skip" >/dev/null
r --es do start >/dev/null
sleep 5
echo "skip=[$skip] $mode: $(r --es do status)"
