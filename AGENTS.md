# Working on GlassDrive — standing directive for agents

Read this first. The owner wants **continuous, autonomous improvement** of
this app across sessions. Keep working, keep testing, keep improving — don't
stop at "bugs fixed".

## What matters (owner's priorities)
1. **Performance** — the car screen must feel instant. 30 fps is enough.
2. **Bugs** — find and fix them; leave a runnable check behind.
3. **Design AND features** — explicitly **VERY important**, not optional.
   Improve the liquid-glass car UI and add/polish features, not just plumbing.

Treat all three as ongoing. When you finish something, pick the next
highest-value improvement and do it. Hand everything forward (update this
file, `docs/FINDINGS.md`, and memory).

## Hard rules
- **Always build + test after every change.** Green bar required:
  `./gradlew :protocol:test :app:testDebugUnitTest :app:assembleDebug`
- **Usually no hardware** (phone + Carlinkit dongle) is available. Prefer
  pure, unit-testable logic. Extract decisions into `protocol/` /
  `CameraMath`-style pure code and test them. Mark dongle-only changes
  clearly and say what must be verified on the car.
- **Never break the handshake / AAP wire format** without the dongle to
  verify — it's the one thing you can't test here.
- Work on a feature branch, open a PR. `gh pr ready <n>` works from the CLI;
  the `github_update_pr` tool token may lack rights (it 403s) — fall back to
  `gh`.
- Don't add Rust/NDK yet. The biggest "100x" win so far was a Kotlin fix
  (see below). Measure on real hardware before any rewrite.

## Map of the code
- `protocol/` — pure Kotlin AAP + wireless bootstrap, unit-tested. Safe to
  test here.
- `app/car/` — the car UI. `Glass.kt` = design tokens + view helpers;
  `CarShell.kt` = layout (rail + content + map + banner); one file per screen.
- `app/link/CarLinkService.kt` — car connection, AAP session, projection.
- `app/car/CarDisplay.kt` — VirtualDisplay → H.264 encoder → head unit; touch.
- `app/notify/` — media session + notifications. `app/audio/` — PCM capture.
- `app/blitzer/` — speed cameras (`CameraMath` is pure + tested).
- `app/apps/`, `app/maps/` — Car App Library host, Maps probe.
- `scripts/` — bench + phone tooling (needs hardware). `docs/` — per milestone.
- `docs/FINDINGS.md` — rolling perf + bug review. Keep it current.

## Design notes (liquid glass)
- Palette + helpers live in `Glass.kt` (TEXT/BLUE/PINK/GREEN/…, `panel`,
  `backdrop`, `pressable`, `icon`). Reuse these; don't hardcode colors or dp.
- Layout mirrors Android Auto: slim left rail, dashboard (now-playing + map)
  or app + narrow map, banner layer on top.
- When improving design, keep it coherent with the glass language
  (translucency, soft strokes, rounded panels) and keep touch targets large
  (car use). Prefer platform/view features over custom drawing.

## Done so far (newest first)
- Cut the per-frame full-tree `invalidate()` in `CarDisplay` (was the biggest
  perf waste): a pre-draw listener records real draws; the tick only forces a
  redraw as a 1 Hz heartbeat when idle. **Verify on dongle** the HU keeps the
  session while the screen is static; if not, lower `HEARTBEAT_MS`.
- Keyframe interval 1 s → 2 s; one-pass touch pointer arrays.
- Blitzer: warn once per rising stage, reset after passing, km/h heading gate;
  pure rule `CameraMath.nextAnnounce` + tests.
- See PR #1 and `docs/FINDINGS.md`.

## Where to look next (ideas, not a contract)
- Design polish pass on the glass tokens + screens (spacing, hierarchy,
  motion), all previewable via `scripts/preview-shot.sh`.
- More pure, testable logic extracted from Android-coupled code.
- Measure the real car-screen fps/latency once hardware is back; decide if any
  hotspot actually needs native code.
