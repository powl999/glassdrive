#!/usr/bin/env bash
# Renders a car screen offscreen on a device and pulls the PNG.
# scripts/shot.sh <serial> <screen> <WxH> <dpi> <dark|light> <off|reduced|full> <out.png>
set -euo pipefail
A=${ADB:-$HOME/Android/Sdk/platform-tools/adb}
s=$1; screen=$2; size=$3; dpi=$4; theme=$5; fx=$6; out=$7
name=$(basename "$out" .png)
remote="/sdcard/Android/data/app.glassdrive/files/shots/$name.png"
for try in 1 2 3; do   # a virtual display right after the previous one sometimes shows nothing: retry
  $A -s "$s" shell rm -f "$remote"
  $A -s "$s" shell am broadcast -n app.glassdrive/.debug.DebugReceiver --es do shot --es screen "$screen" --es size "$size" --ei dpi "$dpi" --es theme "$theme" --es fx "$fx" --es name "$name" >/dev/null
  $A -s "$s" pull "$remote" "$out" >/dev/null 2>&1 && break
  [ $try = 3 ] && { echo "shot failed: $name" >&2; exit 1; }
  sleep 1
done
echo "$out"
