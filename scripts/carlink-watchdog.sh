#!/usr/bin/env bash
# Keeps scripts/carlink_host.py running: restarts it whenever it exits (crash, USB error, dongle reboot).
# Without a host the dongle's own watchdog reboots it every ~10 s. Stop with Ctrl-C.
# Usage: scripts/carlink-watchdog.sh [carlink_host.py args...]   (default: runs a day per start)
cd "$(dirname "$0")/.."
trap 'kill $pid 2>/dev/null; exit 0' INT TERM
n=0
while :; do
  python3 scripts/carlink_host.py --seconds 86400 "$@" & pid=$!
  wait $pid; rc=$?
  n=$((n + 1))
  echo "$(date +%T) watchdog: carlink_host.py exited ($rc), restart #$n in 2 s" >&2
  sleep 2
done
