# Assistent (Phase 12f)

Stand 15.12.2026, gemessen am Nothing A059P (Android 17) + Test-Tablet K30.

## Gewählter Weg (Reihenfolge wie im Auftrag)

1. **System-Intent vom Handy** — gewählt und läuft: `Assist.launch()` startet
   `ACTION_VOICE_COMMAND` (fällt auf `ACTION_ASSIST` zurück). Auf dem Testhandy
   löst das `com.google.android.googlequicksearchbox/…HandsFreeActivity` aus
   (gemessen über `mLastFocusedRootTask`). **Mikrofon: das Handys.**
   **Audio: der Handy-Ton** — im Auto über Bluetooth/A2DP zum Radio, dort läuft
   die Antwort über die Radio-Box. Das Radio braucht dafür kein eigenes Mikrofon
   und keinen Ton-Mitschnitt.
2. Radio-Mikrofon streamen — nicht nötig, siehe 1.
3. Bluetooth-Sprachsteuerung (HFP) — nicht nötig, siehe 1.

## Der Blocker, der gemessen werden musste: BAL

Der Assistenten-Start aus der GlassDrive-Oberfläche heraus wurde von Android
blockiert: `ActivityTaskManager: Background activity launch blocked! …
callingUidHasVisibleActivity: false; callingUidProcState: FOREGROUND_SERVICE`.
Grund: die Auto-Oberfläche hängt auf einem **privaten VirtualDisplay** (interaktiv
aber nie „sichtbar" für WindowManager) — die App gilt damit als Hintergrund- Starter.

**Fix (gemessen, wirkt):** Erlaubnis „Über anderen Apps einblenden"
(`SYSTEM_ALERT_WINDOW`) + ein **1×1-px-transparentes Overlay-Fenster**
(`TYPE_APPLICATION_OVERLAY`, notouchable/notfocusable), das `Assist` direkt vor
dem `startActivity` anlegt. Damit hat WindowManager eine „sichtbare" Window der
App und die BAL-Sperre greift nicht mehr: nach dem Fix **0 BAL-Blockaden**,
HandsFree-Aktivität wird aktiv. Ohne die Erlaubnis bleibt der Start aus dem
Hintergrund blockiert — `PhoneSetup` zeigt den Weg dorthin, Paul muss die
Erlaubnis einmal am Handy freigeben (gleiche Schrittliste wie Benachrichtigungs-
zugriff).

## Phasenanzeige (hört zu / spricht)

Beobachtbare Signale ohne Sonderrechte, alle am Handy:

| Signal | Quelle | Verlässlichkeit (gemessen) |
|---|---|---|
| Mikrofon aktiv → LISTENING | `AudioManager.activeRecordingConfigurations` | Polling, 400 ms — funktioniert grundsätzlich |
| neuer Player/Usage → SPEAKING | `AudioManager.activePlaybackConfigurations` (Baseline beim Start) | Polling; der `AudioPlaybackCallback` feuert nur bei Änderungen |
| Fokus-LOSS/GAIN | eigener `AudioFocusRequest` | ** traf am Nothing OS nie ein** — der `AS.HardeningEnforcer` meldet „AudioHardening focus request … would be ignored"; der Antrag selbst gibt GRANTED zurück. AlsBonus eingebaut, nicht als Grundlage verwendet. |

„Denkt" ist vom Handy aus nicht einzeln beobachtbar (passiert im Assistenten
zwischen Mikrofon-Stopp und erster TTS) — es läuft in LISTENING mit, die
Statuszeile unterscheidet also nur **hört zu / spricht / aus**.

Ende der Sitzung, wenn nach dem letzten Observablen 6 s ruhig war (oder 60 s
nichts Observables passierte). `Assist.end()` ist idempotent, `launch()` setzt
vorher sauber zurück (keine hängende Phase).

## Lenkradtaste

NeoKit `KeyRouter`: `KeyAction.VOICE` (Defaults: Tastencodes 231 VOICE_ASSIST,
219 ASSIST, 84 SEARCH) → **solange GlassDrive streamt** geht der Key über die
Leitung an das Handy (`GdWire.KEY`, action KEY_UP) und startet dort den
Assistenten (Handy-Mikrofon). Ohne laufende GlassDrive-Verbindung bleibt der
alte Weg (Dongle, `Cmd.SIRI`). Das Handy reagiert auf KEY_UP (vertragsgemäß
sendet NeoKit KEY_UP).

**Offen für Paul/daheim:** die tatsächliche Lenkradtaste des Autos muss noch
gegen den KeyRouter geprüft werden (Vendor-Broadcasts sind ungeprüft, siehe
NeoKit-`docs/entscheidungen.md`; die Tastencodes-Defaults stehen in
`KeyMap.kt` und sind testbar über die Lern-Seite von NeoKit).

## Was noch offen ist (Testliste)

- Phasenwechsel LISTENING→SPEAKING mit **gesprochener** Frage (Stille-Test am
  Testhandy: ohne Sprache hört der Assistent nach kurzer Zeit auf → end()).
- Lenkradtaste im Auto gegen den KeyRouter.
- Tonpfad im Auto: Handy → A2DP → Radio (laut wird das Radio sprechen;
  Mikrofon im Auto für die Frage — das Handy hört zu, nicht das Radio).
- Ducking wirkt (Musik wird beim Assistenten leiser) — am Testhandy mit
   Musikwiedergabe prüfen.