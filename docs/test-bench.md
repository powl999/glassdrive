# Test bench without a car

The car's Carlinkit dongle (USB `1314:1520` "Auto Box", BT/Wi-Fi name `AutoKit-7548`,
firmware 2025.10.15) plugs into the PC. `scripts/carlink_host.py` plays the head unit
(the role AutoKit has in the car):

    phone --wireless Android Auto--> dongle --USB (H.264 + PCM)--> PC

    scripts/carlink_host.py --seconds 90      # writes .scratch/carlink/video.h264 + session.log

Needs `/etc/udev/rules.d/51-carlinkit.rules`:
`SUBSYSTEM=="usb", ATTR{idVendor}=="1314", MODE="0666"`

Verified 2026-12-03: the phone (Google Android Auto) connects by itself within ~40 s,
`Plugged 5` (= Android Auto), video 1280x720 arrives and decodes with ffmpeg.

Known issue: during the session the phone's Wi-Fi is on the dongle's network, so
wireless adb drops. USB adb on this phone is stuck at "authorizing".
