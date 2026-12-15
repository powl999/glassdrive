# GlassDrive v2 – Handoff (Stand 15.12.2026, ~23:45)

Auftrag: der deutsche MASTERPROMPT (eigener AA-Ersatz: Handy rendert Liquid-Glass-UI auf
VirtualDisplay → H.264 → Radio-App NeoKit dekodiert, Touch zurück). Phasen 12a–12g.

## Wo was liegt

| Was | Pfad |
|---|---|
| GlassDrive (Handy-App) | `~/claude/glassdrive`, Branch **`v2-direkt`** (nie main) |
| NeoKit (Radio-App, Empfänger) | `~/claude/autokit-neu`, Branch `main`, Code `app/src/main/kotlin/app/neokit/glassdrive/` |
| Melo-Fork (Musik-App, unverändert) | `~/claude/melo`, Branch `main` |
| Doku v2 | `docs/` : `transport.md`, `design-system.md`, `entscheidungen.md`, `melo.md`, `fremd-apps.md`, `ist-stand.md`, `assistent.md` (12f), Beweisbilder `docs/shots/12b`, `12d` |
| Doku v1 (alt) | `docs/v1/` (Maps/Shizuku, Blitzer = nicht mehr Teil von v2) |
| `AGENTS.md` im Repo | ✅ neu für v2 geschrieben und committet (`fab0594`) — Leitlinie für Agenten: Repos, Harte Regeln, Code-Karte, Phasenstand, Geräte, Werkzeuge |
| APKs | `app/build/outputs/apk/debug/app-debug.apk` (beide Repos) |
| Wire-Protokoll + Regeln (Android-frei, getestet) | `core/src/main/kotlin/app/glassdrive/core/` (`wire/GdWire`, `link/LinkMath`, `design/Tokens`, `notify/NotifyRules`) |
| Scratch (Screenshots, flüchtig) | `/tmp/claude-1000/s/109522447897/scratchpad/` |

### Code-Karte GlassDrive (`app/src/main/kotlin/app/glassdrive/`)
- `link/` StreamService, Conn (TCP/USB-AOA, VPN-EPERM-Rückfall), P2pLink (Wi-Fi Direct), RadioLock (WLAN-Sperre), AutoStart (CDM-Präsenz)
- `screen/` DisplayHost (VirtualDisplay; `requestRefreshRate=false`!), VideoEncoder, CarScreen (Erstbild-Wächter)
- `ui/` Theme, Glass (GlassDrawable, Tone **FLOAT** für Banner/Sheets), Widgets, Controls, AppIcon
- `car/` CarShell (Rail, Seiten, Sheets, Hints, Banner, Radiotasten), HomePage, Tiles, MusicPage, MessagesPage, Banner, NotifyViews (Avatar, FlowLayout, SwipeAway), CarKeyboard, CarSettingsPage, CarActions, CarUi/CarRoot, CarState
- `media/` MediaHub (alle Musik-Apps via MediaSession), MediaApps
- `notify/` NotifyListener, NotifyHub (nur RAM, keine Inhalte im Log)
- `phone/` MainActivity (Setup-Seite), PhoneSetup, RadioPairing
- `debug/` DebugReceiver, FakeMedia, FakeMessages (+FakeReplyReceiver), Shots

## Stand der Phasen
- **12a Transport** ✅ (commit 8af5ca1): Handy→WLAN→K30 **107 ms Median / p90 139 ms, erstes Bild 562 ms**. Wi-Fi Direct zuhause unbrauchbar (Handy-WLAN auf 5500 MHz DFS → Kanalwechsel); im Auto neu messen. Details `docs/transport.md`.
- **12b Design** ✅ 84c697e · **12c Pipeline/Handy-Seite** ✅ 17edfa3 · **12d Startseite+Musik** ✅ d2d574d
- **12e Nachrichten ✅** (0266242): Banner 8 s, Verlauf, Wischen=entfernen, Schnellantworten über RemoteInput der App, eigene Tastatur nur im Stand, Inhalt pro App (Standard App+Absender), Text in Fahrt nur mit Einstellung. End-to-End auf K30 geprüft (Antwort kam in der App an). **Offen: Tastatur-Optik nach Umbau prüfen** (Screenshot war im Scratch verloren → ggf. neu erzeugen: `scripts/shot.sh` car-Seite, dann Scheck per Hand).
- **12f Assistent ✅ gebaut, Kern verifiziert** (GlassDrive `d6c1e1d`, NeoKit `1f67ced`):
  - Weg: Handy-System-Intent (`ACTION_VOICE_COMMAND`, Rückfall `ACTION_ASSIST`) → HandsFreeActivity am Handy; Mikrofon = Handys, Antwort über Handy-Ton (im Auto A2DP zum Radio). Details + Messwerte: `docs/assistent.md`.
  - **BAL-Blocker gemessen und gefixt:** Hintergrund-Start war von Android blockiert (Auto-Oberfläche auf privatem VirtualDisplay zählt nie als „sichtbar"). Fix: `SYSTEM_ALERT_WINDOW` + 1×1-px-Overlay-Fenster vor `startActivity` → 0 BAL-Blockaden, HandsFree aktiv. Erlaubnis per `appops set app.glassdrive SYSTEM_ALERT_WINDOW allow` gesetzt; PhoneSetup führt Paul dorthin.
  - Phasen-Tracking: Fokus-Callbacks traf am Nothing OS **nie** ein (HardeningEnforcer), Playback-Callback feuert nur bei Änderungen → stattdessen 400-ms-Polling von `activeRecordingConfigurations` (→ LISTENING) und `activePlaybackConfigurations` gegen Start-Baseline (neuer Usage → SPEAKING). „Denkt" läuft in LISTENING mit. Ende: 6 s Ruhe oder 60 s Stille; `launch()` resetet vorher (kein Häng-Bug mehr).
  - **Verifiziert am Handy+K30 (15.12., ~22:15):** APK installiert, Verbindung phone→K30 lan 192.168.178.151:47800 (`state=STREAMING kbps=8000 dropped=0`), `do assist` → `assist=LISTENING` stabil ≥30 s, Pill „Assistent hört zu…" im K30-Stream sichtbar (Screenshot `/tmp/opencode/k30-12f-listening.png`, nicht beschnitten — Bottom-Margin wirkt), Sitzung endete sauber (`assist=OFF`).
  - **Offen (braucht Paul):** SPEAKING-Übergang mit gesprochener Frage; Lenkradtaste im echten Auto gegen KeyRouter (Codes 231/219/84, NeoKit-Lernseite); Ducking mit echter Musik; Tastatur-Optik aus 12e.
- **12g offen:** Moduswechsel in NeoKit (LinkService aus im GlassDrive-Modus), Zündung→Erstbild messen, Profile, Politur gegen Tokens, Hell/Dunkel, mehrere Radioprofile, Abschlussbericht `docs/fortschritt.md`.

## Geräte
- **Test-Tablet K30**: adb `K30YCE15K2641464`, spielt „Radio“. PIN-gesperrt → **nie entsperren**. Private DNS nicht ändern. Hersteller-ROM loggt Bildschirmtexte. NeoKit-gdCode `TCWW7TXVJNEG` (liegt in `run-as app.neokit shared_prefs/neokit.xml`). GlassDrive dort auf `lan 127.0.0.1:47800` (Loopback), Notification-Listener erlaubt, Fake-Nachrichten evtl. noch aktiv (`do=msgs v=0` löscht).
- **Pauls Handy** Nothing A059P, Android 17: nur WLAN-adb, Name aus `adb mdns services` (zuletzt `adb-00166152J000746-bLLXbz._adb-tls-connect._tcp`, IP 192.168.178.120). **Verbindung instabil:** adbd-Port wechselt bei jedem Restart (39195→41117→44399), mDNS-Auto-Connect ist der verlässliche Weg (`adb mdns services` → `adb connect <ip>:<port>` aus der Service-Zeile); „No route to host" = Handy schläft/WLAN-Power-Save → Paul einmal entsperren. GlassDrive installiert (neuestes APK mit 12f), Akku-Whitelist, Overlay-Erlaubnis gesetzt (`appops … SYSTEM_ALERT_WINDOW allow`), **kein** Benachrichtigungszugriff (Paul soll selbst freigeben). Tailscale-VPN aktiv.
- Kein `input tap` aufs Handy. adb immer `~/Android/Sdk/platform-tools/adb`.

## Werkzeuge
- Build: `./gradlew --offline -q :core:test :app:assembleDebug`
- Screenshots offscreen: `scripts/shot.sh <serial> car:home|car:music|car:messages|car:home+banner <WxH> <dpi> dark|light off|reduced|full out.png`
- Messung Handy→Radio: `scripts/measure-phone.sh <phone> <radio> lan <radio-ip>|p2p` · K30-Loopback: `scripts/loopback-k30.sh`
- Debug-Befehle: `adb shell am broadcast -n app.glassdrive/.debug.DebugReceiver --es do <cmd>` mit `config/start [stopAfter s]/stop/status/ui/driving v=0|1/night/media v=1|0/msgs v=only|0/level v=none|sender|full/notifs/shot` **/ `assist`** (startet den Assistenten; Status trägt `assist=OFF|LISTENING|SPEAKING`)
- Verbindung phone→K30 aufsetzen: K30 `GlassDriveActivity` im Vordergrund → am Handy `do stop`, dann `do config --es code TCWW7TXVJNEG --es transport lan --es host 192.168.178.151 --es port 47800`, `do ui --es mode car`, `do start`; prüfen: K30-Logcat „gd: phone" + Handy `do status` (`state=STREAMING`).

## Was Paul testen muss
1. Wi-Fi Direct **im Auto** (ohne Heim-WLAN) + am ESSGOO-Radio; 2. USB-AOA am Radio; 3. Melo-Checkliste in `docs/melo.md`; 4. Tailscale: GlassDrive ausnehmen, falls Exit-Node genutzt wird; 5. Benachrichtigungszugriff am Handy freigeben; 6. **12f:** gesprochene Frage an den Assistenten (SPEAKING-Übergang), Lenkradtaste im echten Auto (KeyRouter-Codes gegen NeoKit-Lernseite prüfen), Ducking mit Musik.
GlassDrive + kabelloses AA gleichzeitig: **nein** (Kanalwechsel) → Moduswechsel im Radio (12g).
