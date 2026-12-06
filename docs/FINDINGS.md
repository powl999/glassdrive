# Performance + Bug findings (2026-12-06)

Baseline: `./gradlew :protocol:test :app:testDebugUnitTest` green.
Target: car screen snappier, 30 fps is enough. No hardware yet, so
everything here is either pure-logic (unit-testable now) or a code review
note to verify on the dongle later.

## Performance (car display — the "100x" path)

Ranked by expected win. H = needs hardware to measure, L = logic/static.

1. **[L] Full-tree invalidate every frame.** `CarDisplay.tick` calls
   `decorView.invalidate()` at `fps` Hz, forcing a complete re-draw +
   re-encode of a 1080p surface even when nothing moved. This is the single
   biggest CPU/GPU/encoder waste. Fix: only invalidate when the UI is dirty;
   let `KEY_REPEAT_PREVIOUS_FRAME_AFTER` (already set) resend the last frame
   when idle. Expect large battery/heat/latency win. (verify fps on dongle)

2. **[H] Keyframe every 1 s.** `KEY_I_FRAME_INTERVAL = 1` emits a full I-frame
   each second — big bitrate spikes, more to encode and send. 2–5 s is plenty
   for a cabin screen; we still force a keyframe on focus regain / drop
   (`keyFrame()`), so recovery stays fast.

3. **[L] Per-frame allocations in `drain`.** `ByteArray(info.size)` + copy for
   every frame. Reuse a buffer; send a view/slice. Minor vs. #1 but free.

4. **[L] Touch dispatch allocates arrays per event** (`props`, `coords`,
   `toTypedArray`). Hot during a swipe. Pre-size / reuse.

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
