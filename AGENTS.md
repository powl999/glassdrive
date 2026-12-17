# GlassDrive v2 — Leitlinie für Agenten

Das hier zuerst lesen, dann `docs/handoff.md` (Momentaufnahme 15.12.2026) und
`docs/entscheidungen.md`. Der Auftrag heißt MASTERPROMPT (eigener
Android-Auto-Ersatz, Phasen 12a–12g).

Owner-Auftrag: **kontinuierlich, autonom verbessern**. Ohne Pausen
durcharbeiten, Entscheidungen selbst treffen und in `docs/entscheidungen.md`
festhalten (mit Datum + Grund), Fortschritt in `docs/fortschritt.md`,
Git-Commit pro Teilphase auf Branch `v2-direkt`, zusätzlich **laufend smaller committen** — jede abgeschlossene Teiländerung sofort als eigenen Commit, nicht am Ende alles stapeln (Paul, 16.12.: „immer zwischen durch committen"). Zusätzlich: **nach jedem abgeschlossenen Stand einen GitHub-Release mit APK-Asset bauen** (beide Repos: GlassDrive + NeoKit; Tag-Schema wie `v2.0.0` / NeoKit `v0.6.x`), damit Paul von GitHub installieren kann (Paul, 16.12.: „mach immer Releases auf GitHub"). Anhalten nur bei
Hardware-Gefahr, Aktionen außerhalb der Projektordner oder echten Blockern.
Nicht bei „Bug gefixt" aufhören — nächsthöchwertige Punkt anpacken und
weiter.

## Was GlassDrive v2 ist

Pauls eigener Android-Auto-Ersatz: Eine App auf dem **Handy** rendert eine
Liquid-Glass-Oberfläche auf einen **VirtualDisplay** (Größe = Radio-Profil) →
H.264-Encoder → die Radio-App **NeoKit** dekodiert in eine Surface → Touch
geht zurück und wird als Motion-Event in die Views eingespeist. Das Radio
dekodiert nur Video, der starke Teil (UI, Blur) läuft am Handy. Ton zuerst
über Bluetooth A2DP. Nur privater Gebrauch, kein Play Store.

Owner-Prioritäten (alle laufen dauerhaft weiter):
1. **Performance** — das Auto-Bild muss sich sofort anfühlen. 30 fps reichen.
2. **Bugs** — finden und beheben; jeder Fix hinterlässt einen lauffähigen Check.
3. **Design UND Funktionen** — ausdrücklich SEHR wichtig, kein optionales Extra.

**Nicht bauen:** eigene Video-/Spielanzeigen während der Fahrt, Cloud-Dienste
oder Daten weiter als Handy ↔ Radio. Fremd-Apps auf dem VirtualDisplay sind seit
17.12. gewollt (AppPage), Blitzer-Apps eingeschlossen (Paul 17.12.: Blitzer.de
läuft auch nativ in Android Auto, Regel gestrichen).

## Repos

| Was | Pfad | Branch |
|---|---|---|
| GlassDrive (Handy-App) | `~/claude/glassdrive` | **`v2-direkt`** (nie `main`; `main` = v1-AAP-Prototyp) |
| NeoKit (Radio-App, Empfänger) | `~/claude/autokit-neu` | `main`, Code `app/src/main/kotlin/app/neokit/glassdrive/` |
| Melo-Fork (Musik-App) | `~/claude/melo` | `main` — nur anfassen, wenn die Media-Session unvollständig ist, dann eigener Branch |

APKs nach dem Build: `app/build/outputs/apk/debug/app-debug.apk` (beide Repos).
Alte v1-Dokus: `docs/v1/` (Blitzer, Maps/Shizuku — nicht Teil von v2).

## Harte Regeln

- **Nach jeder Änderung build + test, grün erforderlich:**
  `./gradlew --offline -q :core:test :app:assembleDebug`
- **Wire-Format nicht brechen:** `core/.../wire/GdWire.kt` ist dieselbe Datei
  in beiden Repos → nach Änderungen `scripts/sync-wire.sh`, danach in beiden
  Repos testen (gleiche Prüfvektoren). Rahmen: `[Typ u8][Länge u24]`,
  binär für Video/Touch/Tasten, Schlüssel=Wert-Text für Steuerung.
- **Keine Fremdbibliotheken in `app/`** (kleine APK, volle Kontrolle über das
  Zeichnen; wie NeoKit). Kein Compose. Einzige Ausnahme, bewusst:
  `androidx.media:media` für `MediaControllerCompat` (Shuffle/Wiederholen
  fremder Sessions — die Platform-API hat dafür keine Getter).
- **Keine Inhalte im Log** (NotifyHub nur RAM), kein Cloud-Zugriff.
- **Geräte-Sicherheit:** K30 nie entsperren (PIN-gesperrt). Private DNS am
  K30 nicht ändern. Kein `input tap` auf Pauls Handy. adb immer
  `~/Android/Sdk/platform-tools/adb`. Hersteller-ROM des K30 loggt
  Bildschirmtexte → nichts Sensibles auf dem Screen während Tests.
- Benachrichtigungszugriff am Handy gibt **Paul selbst** frei; die App erklärt
  nur, was er dafür tun muss.

## Code-Karte GlassDrive (`app/src/main/kotlin/app/glassdrive/`)

- `core/` (eigenes Gradle-Modul, reines Kotlin, am PC testbar):
  `wire/GdWire` (Rahmenprotokoll), `link/LinkMath`, `design/Tokens`,
  `notify/NotifyRules`. Ohne Android-Bezug, gleiche Datei in NeoKit.
- `link/` — StreamService, Conn (TCP/USB-AOA, VPN-EPERM-Rückfall), P2pLink
  (Wi-Fi Direct), RadioLock (WLAN-Sperre), AutoStart (CDM-Präsenz),
  PhoneSession, Status
- `screen/` — DisplayHost (VirtualDisplay; `requestRefreshRate=false`!),
  VideoEncoder, CarScreen (Erstbild-Wächter)
- `ui/` — Theme, Glass (GlassDrawable, Tone **FLOAT** für Banner/Sheets),
  Widgets, Controls, AppIcon
- `car/` — CarShell (Rail, Seiten, Sheets, Hints, Banner, Radiotasten),
  HomePage, Tiles, MusicPage, MessagesPage, Banner, NotifyViews (Avatar,
  FlowLayout, SwipeAway), CarKeyboard, CarSettingsPage, CarActions,
  CarUi/CarRoot, CarState
- `media/` — MediaHub (alle Musik-Apps via MediaSession), MediaApps
- `notify/` — NotifyListener, NotifyHub (nur RAM)
- `phone/` — MainActivity (Setup-Seite), PhoneSetup, RadioPairing
- `debug/` — DebugReceiver, FakeMedia, FakeMessages, Shots
- `assist/` — leer (12f), `util/` — Log

## Phasenstand (15.12.2026)

- **12a Transport ✅** (8af5ca1): Handy→WLAN→K30 **107 ms Median / p90 139 ms,
  erstes Bild 562 ms**. Wi-Fi Direct zuhause unbrauchbar (Handy-WLAN auf
  5500 MHz DFS → Kanalwechsel); im Auto neu messen. `docs/transport.md`.
- **12b Design ✅** (84c697e) · **12c Pipeline ✅** (17edfa3) ·
  **12d Startseite+Musik ✅** (d2d574d)
- **12e Nachrichten ✅** (0266242): Banner 8 s, Verlauf, Wischen=entfernen,
  Schnellantworten über RemoteInput, eigene Tastatur nur im Stand, Inhalt pro
  App (Standard App+Absender), Text in Fahrt nur per Einstellung. Ende-zu-
  Ende auf K30 geprüft. **Offen: Tastatur-Optik nach Umbau anschauen.**
- **12f Assistent ✅ gebaut + Kern verifiziert** (`d6c1e1d`): System-Intent-Start mit
  BAL-Overlay-Fix, Phasen-Tracking per 400-ms-Polling, Ducking via
  `GAIN_TRANSIENT_MAY_DUCK`. Auf A059P+K30 geprüft. **Realtests offen (Paul).**
- **12g in Arbeit**: Moduswechsel ✅ (NeoKit `0f58b87`), Reconnect-Fix ✅ verifiziert
  (29 s → 9,4 s auf dem K30), Kaltstart-Messung ✅ (3,6 s ab Prozessstart),
  Touch→Bild ✅ 76–91 ms (< 120 ms Ziel), Hell/Dunkel ✅ geprüft. **Offen:**
  „Ziehen“-Latenz-Messung, ESSGOO-Realtests im Auto (Paul), Bericht-Finalisierung.

## Geräte

- **Test-Tablet K30** (spielt „Radio"): adb `K30YCE15K2641464`, PIN-
  gesperrt → nie entsperren. NeoKit-gdCode `TCWW7TXVJNEG` (in
  `run-as app.neokit shared_prefs/neokit.xml`). GlassDrive dort auf
  `lan 127.0.0.1:47800` (Loopback), Fake-Nachrichten evtl. aktiv
  (`do=msgs v=0` löscht).
- **Pauls Handy** Nothing A059P, Android 17: nur WLAN-adb, Name aus
  `adb mdns services` (zuletzt `adb-00166152J000746-bLLXbz…`,
  IP 192.168.178.120). GlassDrive installiert, Akku-Whitelist, **kein**
  Benachrichtigungszugriff (Paul gibt es selbst frei). Tailscale aktiv.

## Werkzeuge

- Build: `./gradlew --offline -q :core:test :app:assembleDebug`
- Screenshots offscreen (auch als Radioprofil):
  `scripts/shot.sh <serial> car:home|car:music|car:messages|car:home+banner <WxH> <dpi> dark|light off|reduced|full out.png`
- Messung Handy→Radio: `scripts/measure-phone.sh <phone> <radio> lan <radio-ip>|p2p`
  · K30-Loopback: `scripts/loopback-k30.sh` · PC-Prüfstand: `scripts/gd_pc.py`
- Debug: `adb shell am broadcast -n app.glassdrive/.debug.DebugReceiver --es do <cmd>`
  mit `config/start [stopAfter s]/stop/status/ui/driving v=0|1/night/media
  v=1|0/msgs v=only|0/level v=none|sender|full/notifs/shot`
- Wire-Sync in NeoKit: `scripts/sync-wire.sh`

## Bekannte Constraints

- **GlassDrive + kabelloses Android Auto gleichzeitig: nein** (gleiches
  Kanalproblem auf dem Handy-WLAN) → Moduswechsel im Radio (12g). USB-AOA
  umgeht das, wenn das Radio einen freien Anschluss hat.
- Wi-Fi Direct zuhause unbrauchbar (DFS-Kanalwechsel) → im Auto neu messen.
- Tailscale-Exit-Node ⇒ Radio nicht erreichbar: GlassDrive ausnehmen oder
  LAN-Zugriff erlauben.
- Kein `/dev/kvm` am PC → kein Emulator. Ersatz für „mehrere Radioprofile":
  offscreen-Renderen via `shot.sh` + `gd_pc.py`.

## Design (Liquid Glass)

- Tokens in `core/design/Tokens.kt` + `app/ui/` (Theme, Glass). Nichts in
  Layouts hartkodieren (Farben, dp, Animationen).
- Look: durchscheinende Flächen, weicher Blur, feine helle Kante,
  zurückhaltende Lichtreflexe, ruhige Hintergründe, große Touch-Ziele
  (≥ 56 dp). Cleaner vor Effektfülle.
- Hell/Dunkel automatisch. Effektstufen aus/reduziert/voll.
- Keine Animationen, die die Bitrate unnötig treiben (großflächiger
  Dauerblur, Rauschen, Partikel). Radio zeigt 25–30 fps.

## Was Paul testen muss (Kann nicht vom PC aus)

1. Wi-Fi Direct **im Auto** + am ESSGOO-Radio; 2. USB-AOA am Radio;
3. Melo-Checkliste `docs/melo.md`; 4. Tailscale (s.o.);
5. Benachrichtigungszugriff am Handy freigeben.