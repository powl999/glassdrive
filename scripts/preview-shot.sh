#!/usr/bin/env bash
# Screenshot of the car screen preview on the phone after optional PreviewActivity extras.
# Usage: scripts/preview-shot.sh OUT.jpg [am start extras...]   e.g. --es screen MESSAGES
# Add --ez car true to drive the live car screen instead (then grab the frame from the dongle video).
cd "$(dirname "$0")/.."
out="$1"; shift
A=scripts/adb.sh
$A shell "am start -n app.glassdrive/.PreviewActivity $(printf "%q " "$@")" >/dev/null
end=$((SECONDS + ${WAIT:-2})); until [ $SECONDS -ge $end ]; do sleep 0.3; done
$A exec-out screencap -p > .scratch/shot.png
python3 - "$out" <<'EOF'
import sys
from PIL import Image
im = Image.open(".scratch/shot.png").convert("RGB")
if im.width < im.height: im = im.rotate(90, expand=True)
# crop the 16:9 car area out of the letterboxed preview
w, h = im.size; cw = h * 16 // 9; x = (w - cw) // 2
im.crop((x, 0, x + cw, h)).resize((960, 540)).save(sys.argv[1], quality=60)
EOF
rm -f .scratch/shot.png
