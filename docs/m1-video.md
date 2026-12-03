# M1: car screen video + touch

Works against the Carlinkit dongle (2026-12-03): GlassDrive renders its own car UI into a private
VirtualDisplay, encodes it (H.264 baseline, 1280x720@30) and streams it over AAP; the dongle forwards
it to the head unit (on the bench: `scripts/carlink_host.py`, `.scratch/carlink/video.h264`).
Touches from the head unit arrive on the input channel and are dispatched into the car UI.

## What the dongle offers (service discovery)

"AutoBox" / "OpenAuto Autoapp" (aasdk based): video ch3 (1280x720, 30 fps, 160 dpi), input ch1
(touch 1280x720 + keys), sensors ch2 (driving status, night, location), audio sinks ch4 media 48k
stereo, ch5 guidance 16k, ch6 system 16k, mic ch7, plus ch8/10/12 (bluetooth, nav status, media info).
Raw response: `adb shell run-as app.glassdrive cat files/headunit.bin`.

## Lessons

- After opening channels: video SETUP -> HU CONFIG (status 2, **max_unacked 1**) -> START -> codec
  config (0x0001) -> frames (0x0000, 8-byte µs timestamp). The HU acks every frame (0x8004).
- **Never exceed the ack window.** Flooding the dongle makes it drop the session within ~30 s.
  `AapServices.sendVideoFrame` waits ≤100 ms, then drops the frame; the encoder restarts at a key frame.
- **Keep the video flowing.** The encoder only emits frames for new input; with a static UI the
  dongle ends the session after ~15 s. `CarDisplay` redraws at the stream frame rate.
- Frames > 16 KB are split into several AAP frames, each sealed as its own TLS record; the first
  carries the total size.
- The HU toggles video focus (3 -> 1) when the USB host asks for a key frame (Carlinkit command 12);
  GlassDrive answers with a key frame.

## Bench limits (not GlassDrive bugs)

- At home the phone stays on the home Wi-Fi (5 GHz, 160 MHz) and joins the dongle (5180 MHz) as a
  second, local-only network, so the radio time-shares two 5 GHz channels. Sessions then end after
  20–75 s; Google Android Auto on the same bench also disconnects after ~20 s
  ("Android Auto has disconnected"). In the car there is no second Wi-Fi.
- USB adb wedges after long sessions; `scripts/adb.sh` restarts the server and retries,
  `scripts/deploy.sh` installs via push + `pm install`.
- The dongle needs a rear USB port (enough power) and sometimes a USB reset/restart of the host.

## Test

    scripts/carlink_host.py --seconds 600 &      # PC plays the head unit
    scripts/deploy.sh --fresh-log                # build, install, start GlassDrive
    echo "tap 640 230" > .scratch/carlink/cmd    # touch the car screen through the dongle
    scripts/adb.sh shell run-as app.glassdrive cat files/glassdrive.log

# M2: car UI

`app/.../car/`: `CarShell` (rail + screens + banner layer), `HomeScreen` (grid), `SplitScreen`
(main pane + side column), `InboxScreens` (notification centre, messages with quick replies,
dictation, read aloud; notification centre slides in from the rail now), `NowPlayingCard`
(MediaSession of the active player, expands to real app), `Banner` (8 s), `Voice` (German commands),
`Glass` (design tokens, glass panels, glowing vector icons; touch targets ≥ 56 dp).
Data: `notify/NotificationHub` (NotificationListenerService, call detection), `notify/MediaHub`.

Preview without a car: `PreviewActivity` renders the car screen 1280x720 on the phone.
`scripts/preview-shot.sh out.jpg --es screen MESSAGES` (extras: `screen`, `inject "Name|Text"`,
`notify "Title|Text"`, `voice "navigiere nach Berlin"`; `--ez car true` drives the live car screen).
