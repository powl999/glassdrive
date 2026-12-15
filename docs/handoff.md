# Handoff — GlassDrive v2, Phase 12g (Stand 15.12.2026)

## Command für den nächsten Agenten

Lies zuerst `~/claude/glassdrive/AGENTS.md`, dann `docs/handoff.md` und `docs/entscheidungen.md`.
Die harten Regeln aus AGENTS.md sind nicht verhandelbar (Build+Test nach jeder Änderung grün,
GdWire-Sync zwischen den Repos, keine Fremdbibliotheken in `app/`, K30 nie entsperren).

Arbeite kontinuierlich und autonom: Entscheidungen in `docs/entscheidungen.md` (mit Datum + Grund),
Fortschritt in `docs/fortschritt.md`, Git-Commit pro Teilphase auf Branch `v2-direkt`
(GlassDrive) bzw. `main` (NeoKit). Halte die offenen Paul-Aufgaben im Blick, aber warte nicht auf sie:
Benachrichtigungszugriff am Handy freigeben · 12f-Realtests (gesprochene Frage → SPEAKING,
Lenkradtaste im Auto, Ducking) · Tastatur-Optik aus 12e prüfen · OBD2-Kopplung am Radio nach dem
Repair-Versuch testen (siehe „OBD2“ unten).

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
  Paul nutzt das Tablet als Head-Unit-Ersatz für alle Tests; am Ende läuft das Auto-Setup über
  den Carlinkit-Dongle am ESSGOO-Radio → Moduswechsel deckt das ab (`docs/entscheidungen.md`).
  PIN-gesperrt → nie entsperren. NeoKit-Kopplungscode in `run-as app.neokit shared_prefs/neokit.xml`.
  Die Vendor-ROM loggt jeden Bildschirmtext (`cyk`/`chenhy`-Tags) → keine sensiblen Inhalte anzeigen.
- **Pauls Handy** Nothing A059P, Android 17: adb-Serial
  `adb-00166152J000746-bLLXbz._adb-tls-connect._tcp`, IP 192.168.178.120. GlassDrive installiert,
  Battery-Whitelist gesetzt, Overlay-Recht gesetzt, **kein** Benachrichtigungszugriff (Paul gibt ihn frei).

## Was in 12g steht und gemessen ist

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

### Reconnect ✅ (GlassDrive, Fix in `link/StreamService.kt`)

Der alte Bug: nach einem Neustart nur der Radio-App stand das Handy auf einem langen Backoff-Schlaf
und verbrannte zudem die volle 25-s-Deadline von `openConnBoth()`, obwohl alle Transports schon
gescheitert waren. Beides ist gefixt (Backoff-Reset bei kurzem Neustart + Früh-Aufbruch, sobald
alle Probes geantwortet haben). **Gemessen auf dem K30 (Loopback):** Erholung nach Receiver-Neustart
**28 996 ms → 9 448 ms**; fehlgeschlagene Proben enden jetzt in ~100–300 ms, die Backoff-Leiter
(1 s → 2 s → 4 s …) trifft den Radio, der ~2 s nach Neustart lauscht. Worst-Case bleibt ein
langer Backoff-Schlaf mitten im Hochfahren des Radios (bis 30 s) — erst improved, wenn Paul das
im Auto misst (dann wäre NSD-getrieben Wiederverbinden der nächste Schritt).

### Zündung → Erstbild ✅ mit dem neuen Code gemessen

`Marks.kt` liefert `GD_SERVER_UP`, `GD_HANDSHAKE`, `GD_FIRST_PICTURE`. Kaltstart-K30-Messung nach
dem Reconnect-Fix: **3 623 ms ab Prozessstart, 2 426 ms ab Empfänger** (vorher 5 963 ms, davon
~4,5 s Warten auf das Handy). Handshake→Erstbild ~1,6 s: das Ziel „< 1 s nach Verbindung“ aus
`docs/transport.md` ist nah, aber Encoder-Init und erster Keyframe dauern mit. Im echten Auto läuft
das Handy schon und probeiert kontinuierlich → dann kostet der Anlauf nur einen Backoff-Schritt.

### Touch ✅

Receiver-Statistik auf dem K30: **Touch→Bild Median 76 ms / p90 91 ms (n = 4)** — unter dem Ziel
120 ms. Loopback ist die pessimistische Schranke (ein Gerät kodiert und dekodiert selbst). Die frühere
„n = 0“-Messung war ein Artefakt (Taps landeten auf der Menü-Seite, nicht auf dem Bild).
**Offen:** „Ziehen“-Latenz wird nicht mitgetestet (`Ziehen – ms` leer in beiden Läufen) —
Drag-Pfad bzw. Messung prüfen, sobald der echte Radio sitzt.

### Hell/Dunkel und Tokens ✅

Offscreen-Render mit `scripts/shot.sh` (1280×800 @ 189 dpi, Effektstufe voll) auf dem K30: beide
Themes sauber — durchscheinende Flächen, feine helle Kante, keine Abweichungen von den Tokens.
Token-Politur für die kritischen Werte erledigt (`ui/Widgets.kt`), `tokens.json` exportiert und
synchron (`UPDATE_TOKENS=1 ./gradlew :core:test`).

### OBD2-Kopplung „wrong code“ (NeoKit, Paul-Test 15.12.)

Der Android-Bluetooth-Dialog auf dem Radio/K30 zeigt beim Koppeln des OBD2-Adapters immer
„wrong code“ (kein NeoKit-Text; der Adapter ist nicht am Handy gekoppelt). Ursache vermutlich
Adapter-Firmware bei der SSP-Prüfung — NeoKit kann den System-Dialog nicht überschreiben.
`ui/BtScanDialog.kt` wurde umgebaut: Ergebnis-Check von `createBond()` (Repair-Hinweis bei
Ablehnung), Bond-Beobachter loggt jeden Schritt („Koppelstatus …“) in den Log-Export.
**Paul:** alten Adapter-Bond entfernen, neu koppeln, ggf. 1234/0000 eingeben; bleibt der Fehler:
Log-Export schicken. Am echten Adapter noch nicht geprüft (der PC hat keinen).

## Was noch in 12g fehlt

1. „Ziehen“-Latenz messen bzw. den Mess-Pfad prüfen (Drag-Events kommen am Empfänger an?).
2. Realtests am ESSGOO-Radio im Auto: Wi-Fi Direct und USB-AOA, Zündung→Erstbild, Moduswechsel
   zum Dongle — alles Paul-Aktion (`docs/fortschritt.md`).
3. Tastatur-Optik aus 12e (Paul), Benachrichtigungszugriff am Handy (Paul), 12f-Realtests (Paul).
4. Abschlussbericht `docs/fortschritt.md` nach den Radio-Messungen finalisieren.

## Phase-Stand zum Handoff

- 12a Transport ✅ (`8af5ca1`): Handy→WLAN→K30 **107 ms Median / p90 139 ms, Erstbild 562 ms**.
  Wi-Fi Direct daheim unbrauchbar (Handy-WLAN auf 5500 MHz DFS → Kanalwechsel); im Auto neu messen.
- 12b Design ✅ (`84c697e`) · 12c Pipeline ✅ (`17edfa3`) · 12d Home+Music ✅ (`d2d574d`)
- 12e Nachrichten ✅ (`0266242`): Banner 8 s, Verlauf, Swipe=entfernen, Quick Replies via RemoteInput,
  eigene Tastatur nur bei Parkstellung, Inhalt pro App. **Offen: Tastatur-Optik nach dem Rebuild.**
- 12f Assistent ✅ gebaut, Kern verifiziert (GlassDrive `d6c1e1d`, NeoKit `1f67ced`):
  System-Intent-Start mit BAL-Overlay-Fix, Phasen-Tracking über 400-ms-Polling, Ducking via
  `GAIN_TRANSIENT_MAY_DUCK`. Auf A059P + K30 geprüft: `state=STREAMING kbps=8000 dropped=0`,
  `assist=LISTENING` stabil ≥ 30 s, sauberer Abschluss. **Realtests offen (Paul).**
- **12g:** Moduswechsel ✅, Reconnect-Fix ✅ verifiziert, Kaltstart-Messung ✅, Hell/Dunkel ✅,
  Tokens ✅ — **offen:** Ziehen-Messung, ESSGOO-Realtests (Paul), Bericht-Finalisierung.