#!/usr/bin/env bash
# Copies the shared wire protocol (and its golden-vector test) into NeoKit, only the package differs.
set -euo pipefail
here="$(cd "$(dirname "$0")/.." && pwd)"
neo="${NEOKIT:-$HOME/claude/autokit-neu}"
src="$here/core/src/main/kotlin/app/glassdrive/core/wire/GdWire.kt"
tst="$here/core/src/test/kotlin/app/glassdrive/core/wire/GdWireTest.kt"
dst="$neo/protocol/src/main/kotlin/app/neokit/glassdrive"
dtst="$neo/protocol/src/test/kotlin/app/neokit/glassdrive"
mkdir -p "$dst" "$dtst"
sed 's/^package app\.glassdrive\.core\.wire$/package app.neokit.glassdrive/' "$src" > "$dst/GdWire.kt"
sed 's/^package app\.glassdrive\.core\.wire$/package app.neokit.glassdrive/' "$tst" > "$dtst/GdWireTest.kt"
echo "synced to $dst"
