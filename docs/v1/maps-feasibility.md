# Google Maps in the car via VirtualDisplay: feasibility (2026-12-03)

**Verdict: feasible, but only with Shizuku (shell privileges), which is already on the phone.**
No build yet; waiting for your go.

## What was tested (`app/.../maps/MapsProbe.kt`)

GlassDrive created three virtual displays (1280x720, 160 dpi) and tried to start Google Maps
navigation on each:

| Display flags                      | as GlassDrive (normal app) | as shell (`am start --display`) |
|------------------------------------|----------------------------|---------------------------------|
| private                            | SecurityException          | not allowed (private)           |
| PUBLIC + OWN_CONTENT_ONLY          | SecurityException          | **works**                       |
| PUBLIC + OWN_CONTENT_ONLY + PRESENTATION | SecurityException    | **works**                       |

With the shell launch, Maps ran on GlassDrive's display in landscape, turn-by-turn navigation
included, and the frames arrived in GlassDrive (checked as a PNG).

## How it would be built (M6)

1. GlassDrive binds to Shizuku (user grants GlassDrive once in the Shizuku app).
2. GlassDrive creates a PUBLIC + OWN_CONTENT_ONLY display whose surface is a SurfaceTexture
   shown in the split layout's main pane (and full-screen "Karte").
3. Through Shizuku: `am start --display <id>` for Maps (navigation intent from voice/search),
   and touch injection with `InputManager.injectInputEvent` on that display id, coordinates
   mapped from the car touch.
4. Night mode from the head unit sensor -> Maps follows the system theme only; optional.

## Limits / risks

- Shizuku must be running. After a phone reboot it has to be started again (Wireless debugging
  start from the Shizuku app, or root). Without it GlassDrive falls back to starting Maps on the
  phone itself.
- Maps shows its phone UI (in landscape), not the Android Auto UI. Google's AA map UI is only
  available to Android Auto and cannot be hosted.
- Keyboard input on the virtual display is unreliable. Destinations come from GlassDrive voice or
  search and are passed as intents.
- Maps keeps running as a normal app. Navigation voice is played by the phone (or by the car once
  GlassDrive streams audio).

## Built (M6, 2026-12-03)

`app/.../maps/MapsHost.kt` + `MapsView.kt`: GlassDrive asks Shizuku for permission once
("Allow all the time"), creates the Maps display at the size of the split layout's main pane,
starts Maps there, injects car touches via `IInputManager.injectInputEvent` (shell rights) and
routes voice navigation ("navigiere nach …") into it. Without Shizuku the pane shows a hint
(tap = request permission) and navigation opens Maps on the phone.
