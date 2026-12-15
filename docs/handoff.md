# Handoff — GlassDrive v2, Phase 12g (Stand 15.12.2026)

## Command für den nächsten Agenten

Lies zuerst `~/claude/glassdrive/AGENTS.md`, dann `docs/handoff.md` und `docs/entscheidungen.md`.
Die harten Regeln aus AGENTS.md sind nicht verhandelbar (Build+Test nach jeder Änderung grün,
GdWire-Sync zwischen den Repos, keine Fremdbibliotheken in `app/`, K30 nie entsperren).

Arbeite kontinuierlich und autonom: Entscheidungen in `docs/entscheidungen.md` (mit Datum + Grund),
Fortschritt in `docs/fortschritt.md`, Git-Commit pro Teilphase auf Branch `v2-direkt`
(GlassDrive) bzw. `main` (NeoKit). Halte die offenen Paul-Aufgaben im Blick, aber warte nicht auf sie:
Benachrichtigungszugriff am Handy freigeben · 12f-Realtests (gesprochene Frage → SPEAKING,
Lenkradtaste im Auto, Ducking) · Tastatur-Optik aus 12e prüfen.

## Repos

| Was | Pfad | Branch |
|---|---|---|
| GlassDrive (Handy-App) | `~/claude/glassdrive` | **`v2-direkt`** (nie main; main = v1-AAP-Prototyp) |
| NeoKit (Radio-App, Empfänger) | `~/claude/autokit-neu` | `main`, Code unter `app/src/main/kotlin/app/neokit/glassdrive/` |
| Melo-Fork | `~/claude/melo` | `main` — nur anfassen, wenn MediaSession unvollständig |

APK: `app/build/outputs/apk/debug/app-debug.apk` (beide Repos).
Testbefehle: GlassDrive `./gradlew --offline -q :core:test :app:assembleDebug`,
NeoKit zusätzlich `./gradlew --offline -q :protocol:test` (reine Logik + Tests im `protocol/`-Modul).

## Geräte

- **K30-Testtablet** („Radio"): adb-Serial `K30YCE15K2641464`, Android 15, 1280×800.
  PIN-gesperrt → nie entsperren. NeoKit-Kopplungscode in `run-as app.neokit shared_prefs/neokit.xml`.
  Die Vendor-ROM loggt jeden Bildschirmtext (`cyk`/`chenhy`-Tags) → keine sensiblen Inhalte anzeigen.
- **Pauls Handy** Nothing A059P, Android 17: adb-Serial
  `adb-00166152J000746-bLLXbz._adb-tls-connect._tcp`, IP 192.168.178.120. GlassDrive installiert,
  Battery-Whitelist gesetzt, Overlay-Recht gesetzt, **kein** Benachrichtigungszugriff (Paul gibt ihn frei).

## Was in 12g schon steht

### Moduswechsel ✅ (NeoKit `0f58b87`)

GlassDrive und der Dongle-Lauf dürfen nie gleichzeitig laufen — beide ziehen das WLAN des Handys in
verschiedene Richtungen, der Funkchip würde ständig den Kanal wechseln (`docs/transport.md`).

- `protocol/src/main/kotlin/app/neokit/logic/GdMode.kt`: reine Logik (`GdMode`, `ModePlan`),
  unit-testet in `protocol/src/test/kotlin/app/neokit/logic/GdModeTest.kt`. Der Test hat einen echten
  Fehler gefunden: bei AA-Wunsch mit beiden Diensten lief der Plan fälschlich den Dongle-Stopp.
- `app/.../glassdrive/GdModes.kt`: die einzige Stelle, die entscheidet (`apply()`, `toggle()`).
  Alle Aufrufe (Boot, MainActivity, Einstellungen, GlassDrive-Seite) gehen hindurch.
- Beide Dienste prüfen den Modus in `onStartCommand` und lehnen ab. Ein Start von außen bleibt aus —
  die Services/Aktivitäten sind nicht exported (adb kann sie deshalb nicht direkt testen).
- `LinkService.stop(ctx)` ergänzt; `GdService.openPage(ctx)` öffnet die Empfangsseite.
  **Achtung:** `open` ist ein Kotlin-Schlüsselwort, daher der Name `openPage`.
- MainActivity in GlassDrive-Modus geht zur Empfangsseite und startet den Dongle-Dienst nicht;
  USB-Anschluss geht dann an den GlassDrive-Empfänger.
- Einstellungen: Karte „GlassDrive" mit dem Schalter und dem Grund.

**Auf dem K30 geprüft:** GlassDrive-Modus → nur `GdService` läuft und streamt,
AA-Modus → nur `LinkService`. Build + Tests grün.

### Zündung → Erstbild (Messung läuft) ⚠️

`Marks.kt` bekommt drei neue Punkte: `GD_SERVER_UP`, `GD_HANDSHAKE`, `GD_FIRST_PICTURE`
plus `resetGlassDrive()` für den Wiederaufbau. Der Empfänger loggt
`erstes Bild: N ms ab Prozessstart, M ms ab Empfänger`.

Erste Messung auf dem K30 (Kaltstart): **5963 ms ab Prozessstart, 5025 ms ab Empfänger** —
davon sind ~4,5 s das Warten auf das Handy, nicht die Receiver-Leistung. Der eigentliche Zielwert
(< 1 s nach Verbindung, siehe `docs/transport.md`) ist damit noch offen.

### Offener Bug: der Handy-Seite fehlt der schnelle Reconnect ⚠️

Nach einem Neustart nur der Radio-App ging das Handy in `WAITING` und kam **nicht** zurück —
kein Bild nach 15 s. Das ist der nächste sinnvolle Ansatzpunkt.

Verdächtige Stelle: `app/src/main/kotlin/app/glassdrive/link/StreamService.kt`, `linkLoop()`
(Zeilen ~71–96). Der Backoff setzt erst zurück, wenn die Verbindung > 30 s hielt
(`connectedAt`-Vergleich), danach wächst der Schlafwert. Nach einem kurzen Radio-Restart steht das
Handy also auf einem langen Backoff-Schlaf, statt den neuen NSD-Namen sofort zu suchen.
Zusätzlich: `openConn()` wähnt nur **ein** Transport (`effectiveTransport()` liefert einen Wert) —
p2p und lan schließen sich aus. Der K30 hat `DIRECT-GD-GlassDrive-ZHK3` als Gruppe gebaut, das
Handy suchte aber im LAN. Ein „probe both, take the first that answers" wäre der Fix.

## Was noch in 12g fehlt

1. Reconnect-Fix (oben) und danach die Zündung→Erstbild-Messung wiederholen — jetzt mit dem
   echten Zielwert aus `docs/transport.md` (< 1 s nach Verbindung).
2. Profile/Politur gegen die Tokens prüfen (`core/src/main/kotlin/app/glassdrive/core/design/Tokens.kt`,
   `design/assets/tokens.json`, `TokensTest`; `UPDATE_TOKENS=1 ./gradlew :core:test` schreibt neu).
   Regel: Farben/Abstände/Radii/Schriften nur aus Tokens/Theme, nie hartcodiert.
3. Hell/Dunkel durchprüfen (beide Themes in `docs/design-system.md`).
4. Abschlussbericht `docs/fortschritt.md` schreiben.

## Phase-Stand zum Handoff

- 12a Transport ✅ (`8af5ca1`): Handy→WLAN→K30 **107 ms Median / p90 139 ms, Erstbild 562 ms**.
  Wi-Fi Direct daheim unbrauchbar (Handy-WLAN auf 5500 MHz DFS → Kanalwechsel); im Auto neu messen.
- 12b Design ✅ (`84c697e`) · 12c Pipeline ✅ (`17edfa3`) · 12d Home+Music ✅ (`d2d574d`)
- 12e Nachrichten ✅ (`0266242`): Banner 8 s, Verlauf, Swipe=entfernen, Quick Replies via RemoteInput,
  eigene Tastatur nur bei Parkstellung, Inhalt pro App. **Offen: Tastatur-Optik nach dem Rebuild.**
- 12f Assistent ✅ gebaut, Kern verifiziert (GlassDrive `d6c1e1d`, NeoKit `1f67ced`):
  System-Intent-Start mit BAL-Overlay-Fix, Phasen-Tracking über 400-ms-Polling, Ducking via
  `GAIN_TRANSIENT_MAY_DUCK`. Auf A059P + K30 geprüft: `state=STREAMING kbps=8000 dropped=0`,
  `assist=LISTENING` stabil ≥ 30 s, sauberer Abschluss.
- **12g = die aktuelle Aufgabe.**
