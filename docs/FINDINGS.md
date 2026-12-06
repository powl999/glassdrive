# Performance + Bug findings (2026-12-06)

Baseline: `./gradlew :protocol:test :app:testDebugUnitTest` green.
Target: car screen snappier, 30 fps is enough. No hardware yet, so
everything here is either pure-logic (unit-testable now) or a code review
note to verify on the dongle later.

## Performance (car display — the "100x" path)

Ranked by expected win. H = needs hardware to measure, L = logic/static.

1. **[DONE] Full-tree invalidate every frame.** `CarDisplay.tick` called
   `decorView.invalidate()` at `fps` Hz, forcing a complete re-draw +
   re-encode of a 1080p surface even when nothing moved — the single biggest
   CPU/GPU/encoder waste. Now: a pre-draw listener records real UI draws, and
   the tick forces a redraw only as a 1 Hz heartbeat when the UI drew nothing
   (~30x fewer forced full redraws at 30 fps). `KEY_REPEAT_PREVIOUS_FRAME_AFTER`
   keeps the stream alive meanwhile. **Verify on dongle:** that the HU does not
   drop the session while static; if it does, lower `HEARTBEAT_MS`.

2. **[DONE] Keyframe every 1 s.** `KEY_I_FRAME_INTERVAL` 1 -> 2 s: fewer
   bitrate spikes. Focus regain / dropped frame still forces a sync frame via
   `keyFrame()`, so recovery stays instant.

3. **[skipped] Per-frame allocations in `drain`.** `ByteArray(info.size)` +
   copy per frame. A reuse buffer helps only when frames are the same size;
   `sendVideoFrame` copies immediately so it is safe, but the win is marginal
   next to #1 and added branching. Revisit only if profiling on hardware shows
   GC pressure here.

4. **[DONE] Touch dispatch allocation.** Replaced `map{}.toTypedArray()`
   (two passes + boxed list) with directly-sized arrays, one pass per event.

## Blitzer (speed cameras) — bugs

1. **`lastAnnounced` never resets.** `CameraWarner.update` sets
   `lastAnnounced = id to stage` and never clears it when the camera is
   passed (`next == null`) or changes. Re-approaching the same camera later
   in the same session → no warning. Also no warning if you leave and come
   back. Fix: clear when `next` is null or its id changed.

2. **Heading gate uses m/s, not km/h.** `speed > 10` with `loc.speed` in m/s
   = 36 km/h. Below that, `heading = null`, so `CameraMath.ahead` falls back
   to "every camera within half range" — opposite-carriageway cameras warn in
   town. Fix: compare in km/h with a sane threshold (~3 km/h / 10 km/h).

3. **Stage downgrade re-warns.** Jitter that moves stage 2→1 re-announces
   stage 1. Only announce on an *increasing* stage for the same camera.

## Not touched (needs hardware / out of scope tonight)
- AAP reconnect timing, Wi-Fi join latency (`CarLinkService`): needs dongle.
- Car audio over AAP, HU mic, Maps (M6): per README, not done / waiting.

## Session 2 — shipped (PRs #1–#11, all merged to main)

Each is build-green with unit tests where the logic is pure.

- **#1** Blitzer warning dedup + heading gate (km/h not m/s) + stage-downgrade;
  cut the per-frame full redraw; eased keyframe interval. (findings above)
- **#2** Blitzer distance rounded to *nearest*, never floored (99 m was shown
  as "90 m" — understated a safety distance). Pure `CameraMath.roundDistance`.
- **#3** `InboxScreens.ago` clamps future/clock-skewed timestamps; injectable
  clock + `AgoTest`.
- **#4** Incoming calls were dropped when the notification was `FLAG_ONGOING`
  (returned before the call-category check). Extracted pure
  `NotificationHub.shouldShow` + `NotificationFilterTest`.
- **#5** Voice: pure `parse(raw): Command` grammar (`VoiceParseTest`) + new
  `vorherige/voriger/zurück` → previous track (MediaHub already supported it).
- **#6** `Glass.pressable` built a `GradientDrawable` on every touch; build the
  rest/pressed states once per view.
- **#7** `CameraWarner.post` leaked the Overpass connection (no `disconnect()`,
  error stream never drained). try/finally + drain.
- **#8** Bench host (`carlink_host.py`): close `audio.pcm`, stop leaking the
  cmd-file handle, drop dead vars.
- **#9** Viewer (`headunit_viewer.py`): reused one canvas item instead of
  `create_image` every frame (was leaking Tk items for the whole session).
- **#10** Bench drag fix: viewer appends touch events, host claims the cmd file
  atomically — fast drags no longer lose the `down`/intermediate `move`s.
- **#11** Encoder: `KEY_BITRATE_MODE=CBR` + `KEY_LATENCY=1` for lower
  real-time video lag. **Verify latency on dongle.**
- **#13** Tapping a call banner opened the messages inbox; now fires the
  call's own intent (or nothing) instead.
- **#14** Messages screen was cached and never refreshed on background
  notification changes (nothing subscribed to `onChange`). Now invalidated.
- **#15** Reconnect backoff extracted as pure, tested `nextReconnectDelay`.
- **#16** `IconPack.normalize` deduped (was a fresh Regex per app icon).
- **#18** **Screensaver covered projected apps when the phone screen was off**
  (reported live). Projected apps (Melo/Spotify/Maps) run on GlassDrive-owned
  virtual displays; with the phone screen off the system painted the Dream on
  them. Now disable the screensaver + `svc power stayon true` via Shizuku while
  an app is projected, restored on session end and defensively on start.
  **Verify on hardware.**
- **#19** PCM `attenuate` sign-extension (high byte unmasked); pure + tested.
- **#20** Direct tests for the `Pb` protobuf writer/reader.
- **#21** Tests for AAP transport framing (`Frames`).
- **#22** Voice "spiele X" starts a music app from cold (was a no-op without a
  running session).
- **#23** Capped the pre-init TTS backlog (was unbounded on TTS init failure).
- **#24** Speed-camera warnings now interrupt queued speech (`QUEUE_FLUSH`).

Test suite: 63 unit tests, all green; clean build + APK ok.

## Hardware verification (2026-12-06, box + phone on the PC)
Full end-to-end session verified with the real dongle: RFCOMM → Wi-Fi join →
TLS → AAP → **1280×720 H.264 video** (1101 frames, decodes with ffmpeg) + audio
channel. Car UI renders and streams; frames in `.scratch/live-*.png`.

- **#29** The real start blocker was Android's `NetworkRequestDialogActivity`:
  a plain `WifiNetworkSpecifier` pops *"connect to AutoKit-7548?"* on **every**
  drive, and its first scan is often empty (*"No devices found"* → *Try again*).
  Now joins silently via Shizuku `cmd wifi connect-network` first; falls back
  to the dialog when Shizuku isn't permitted.
- **Audio capture is silent without Shizuku**: `car audio: capture not allowed` —
  the MediaProjection consent dialog goes unanswered. With Shizuku it is granted
  via `appops set PROJECT_MEDIA allow` (dialog-free).
- **#31** The Shizuku permission was only reachable via a hidden button, so it
  stayed ungranted and every session hit the dialog paths. Now asked on start.
- **Verified with Shizuku granted (the "allow all the time" prompt):**
  - Wi-Fi joined silently (`cmd wifi connect-network`), no `NetworkRequestDialog`.
  - `appops set PROJECT_MEDIA allow` → **no screen-share dialog** (the *"share
    screen: this app or whole screen"* consent; Google's Android Auto skips it
    because it is privileged). Audio capture runs: 150 chunks / 3.3 MB PCM.
  - **#18** `screensaver_enabled 1→0` + `stayon true` while an app is projected
    (Maps came up on virtual display 138, `alive`), restored to `1`/`false` on
    session close.
  - 500 video frames per 75 s bench run, ffmpeg-decodable.
- Still open: audio content was silence in the bench run because nothing was
  playing; needs a real Melo/Spotify playback test.

## Rust?
Not warranted yet. The hottest path (#1) is a one-line Kotlin logic fix, not a
language problem. Rust via NDK would only pay off for frame/protocol crunching
after #1–#4 are done and measured on real hardware — and none of that is
testable without the dongle. Recommend: ship the Kotlin fixes, measure, then
decide.
