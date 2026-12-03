# Milestone 9A–C: Split like Coolwalk, Notification Centre, Call Overlay (2026-12-03)

This document describes the new car UI features merged after M8.

## 9A Split layout (Coolwalk-like)

**Layout:** The large main pane (Google Maps or Blitzer.de) takes most of the screen. A side column shows:
1. Media player card (Mini now-playing; taps expand it to the real app)
2. Latest message card
3. Speed-camera status

**Media expansion:** Tapping the media card swaps the column for the *real* phone app (Spotify, YouTube Music, Melo). The main pane shrinks next to it but stays connected — its virtual display only resizes; navigation **does not** stop.

- **Switch main view:** Settings → "Große Ansicht" → Google Maps / Blitzer.de
- **Side position:** Settings → "Seitenspalte" → Links / Rechts (like Android Auto's "Navigation näher am Fahrer")
- **Start screen:** Settings → "Startbildschirm" → Home / Karte

**App display mapping:** While an app expands next to the main view, its surface is on a *new* virtual display. Maps' own display stays active with reduced size, so GPS updates and route guidance continue uninterrupted.

**Blitzer.de integration:** The Blitzer.de PRO App (Package `de.blitzer.plus`) accepts GlassDrive as a host via its `AndroidAutoService`. When selected as the main view, Google Maps opens in the pane instead of the camera screen.

**Robustness:** On pane resize (e.g., expanding/collapsing), the app's old surface is discarded and a fresh one handed over, avoiding "drawRenderNode called on a context with no surface!" crashes that previously killed Blitzer.de.

## 9B Notification centre (slide-in panel)

A new slide-in panel appears from the right when tapping the **Mitteilungen** icon in the rail. The current screen stays under it:
- Maps keeps running while the panel overlays (no flicker, no route interruption).
- Panel content is the notification list (messages and other alerts).
- A close button (X) or tap on the darkened backdrop slides it away again.

## 9C Call overlay (TelephonyCallback + TelecomManager)

A call overlay appears **only during** ringing/active calls:
- **Detection:** TelephonyCallback listens to `READ_PHONE_STATE`; caller name from the dialer's notification (`NotificationHub.caller`).
- **Actions:** Accept/Ring, Decline/End via `TelecomManager.acceptRingingCall()` / `endCall()`.
- **Permissions:** `READ_PHONE_STATE` and `ANSWER_PHONE_CALLS` requested.

**Test mode:** `PreviewActivity --es call ringing|active|idle` simulates incoming/active calls without a second phone.

## Testing

- Split layout: deploy, tap "Große Ansicht → Blitzer.de", tap media card; verify Maps resizes but continues.
- Notification centre: tap "Mitteilungen" icon; slide out via X button.
- Calls: `scripts/adb.sh shell am start -n app.glassdrive/.PreviewActivity --es call ringing`; answer/decline taps; verify logcat shows `call: end` without exception.

## Known issues / notes

- Some apps (Spotify, Teams) refuse GlassDrive as a host; they run on Shizuku virtual displays instead.
- Blitzer.de crashes when the surface size changes; fixed by discarding the old surface before handing over a new one.
- The call overlay is simulated for testing; real calls work but require carrier permissions (already granted).

## Commits

```text
8b27c12 Split like Coolwalk: media card expands to the real app next to a shrunk Maps/Blitzer.de; settings for big view, side and start screen; Blitzer.de survives pane resizes
eb6fef4 Notification centre slides in over the current screen from the rail and closes again
c615846 Call overlay: appears on ringing/active calls (TelephonyCallback), answer/decline/hang up via TelecomManager
a383130 Design pass: all clickable targets ≥ 56 dp, text contrast +30%, smaller font sizes adjusted
```
