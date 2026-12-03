#!/usr/bin/env bash
# Tap the first on-screen element whose text matches the regex $1 (uiautomator). Exit 1 if absent.
ADB="$(dirname "$0")/adb.sh"
"$ADB" shell uiautomator dump --compressed /sdcard/ui.xml >/dev/null 2>&1
b=$("$ADB" shell cat /sdcard/ui.xml | grep -oE "text=\"($1)\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]')
[ -z "$b" ] && exit 1
set -- $(echo "$b" | grep -oE '[0-9]+')
"$ADB" shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
