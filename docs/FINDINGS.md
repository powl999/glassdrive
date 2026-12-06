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

## Rust?
Not warranted yet. The hottest path (#1) is a one-line Kotlin logic fix, not a
language problem. Rust via NDK would only pay off for frame/protocol crunching
after #1–#4 are done and measured on real hardware — and none of that is
testable without the dongle. Recommend: ship the Kotlin fixes, measure, then
decide.
