# GlassDrive

Own Android Auto phone app with a liquid-glass car UI. Private use.

The phone speaks wireless Android Auto (AAP) to the car's Carlinkit dongle. Instead of Google's
projection, the dongle shows GlassDrive's own car screen, which is rendered on the phone and
streamed as H.264. Touch comes back from the car.

## Status (2026-12-06)

| Milestone | State | Doc |
|---|---|---|
| M0 wireless bootstrap + AAP handshake (TLS, service discovery) | works with the real dongle | `docs/m0-result.md` |
| M1 car screen video + touch | works with the real dongle | `docs/m1-video.md` |
| M2 car UI: home grid, split layout, messages, notification centre, 8 s banner, voice, now playing | works (preview + dongle) | `docs/m1-video.md` (M2 section) |
| M3 speed cameras (OSM, Germany offline) | works (simulated drive) | `docs/m3-blitzer.md` |
| M5 Melo hosted via the Car App Library | works with a Melo test build; needs Melo branch `glassdrive-host` merged | `docs/m5-melo-host.md` |
| M6 phone apps (Maps, Melo, Spotify) on virtual displays | works via Shizuku; the apps keep running with the phone screen off. **Open:** their pane stays black while the phone is locked | `docs/FINDINGS.md` |

Needs Shizuku, running and granted to GlassDrive, for the virtual displays, the
silent Wi-Fi join and audio capture.

Not done yet: car audio in the car (audio capture runs on the phone, but
playback in the car was still silent or buggy in tests), the HU microphone, and
apps on the car screen while the phone is locked (see M6 above).

## Layout

- `protocol/`: pure Kotlin AAP and wireless bootstrap, with unit tests (`./gradlew :protocol:test`).
- `app/`: the Android app.
  - `link/`: car connection service.
  - `car/`: car UI.
  - `notify/`: notifications and media.
  - `blitzer/`: speed cameras.
  - `apps/`: Car App Library host.
  - `maps/`: Maps probe.
- `scripts/`: bench and phone tooling (see below).
- `docs/`: one document per milestone.
- `.scratch/`: git-ignored scratch space.

## Use it

    scripts/phone-setup.sh     # install, grant, notification access, disable Google Android Auto
    scripts/phone-restore.sh   # undo: enable Google Android Auto, uninstall GlassDrive

## Test without a car

- `scripts/carlink_host.py`: the PC plays the head unit with the car's dongle on USB
  (`docs/test-bench.md`).
- `scripts/preview-shot.sh`: the car screen preview on the phone, with test extras for screens,
  fake messages, voice commands, GPS fixes and taps.
- `scripts/deploy.sh` builds and installs; `scripts/adb.sh` is an adb wrapper that retries when
  adb hangs.

The release signing key lives in `.signing/` (git-ignored). Keep a backup.
