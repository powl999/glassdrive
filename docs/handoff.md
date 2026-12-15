# GlassDrive v2 – Handoff (Stand 15.12.2026, ~19:50)

Auftrag: der deutsche MASTERPROMPT (eigener AA-Ersatz: Handy rendert Liquid-Glass-UI auf
VirtualDisplay → H.264 → Radio-App NeoKit dekodiert, Touch zurück). Phasen 12a–12g.

## Wo was liegt

| Was | Pfad |
|---|---|
| GlassDrive (Handy-App) | `~/claude/glassdrive`, Branch **`v2-direkt`** (nie main) |
| NeoKit (Radio-App, Empfänger) | `~/claude/autokit-neu`, Branch `main`, Code `app/src/main/kotlin/app/neokit/glassdrive/` |
| Melo-Fork (Musik-App, unverändert) | `~/claude/melo`, Branch `main` |
| Doku v2 | `docs/` : `transport.md`, `design-system.md`, `entscheidungen.md`, `melo.md`, `fremd-apps.md`, `ist-stand.md`, Beweisbilder `docs/shots/12b`, `12d` |
| Doku v1 (alt) | `docs/v1/` (Maps/Shizuku, Blitzer = nicht mehr Teil von v2) |
| `AGENTS.md` im Repo | **veraltet (v1, Blitzer)** – für v2 neu schreiben |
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
- **12e Nachrichten** ⏳ **gebaut, getestet, NICHT committet** (15 Dateien): Banner 8 s, Verlauf, Wischen=entfernen (auch am Handy), Schnellantworten über RemoteInput der App, eigene Tastatur nur im Stand, Inhalt pro App (Standard App+Absender), Text in Fahrt nur mit Einstellung. End-to-End auf K30 geprüft (Antwort kam in der App an). Offen: Tastatur-Optik nach Umbau prüfen (Screenshot `e7.png` im Scratch), dann commit.
- **12f Assistent** offen (Statusanzeige, Ducking, Lenkradtaste via NeoKit KeyRouter, `docs/assistent.md`)
- **12g** offen: Moduswechsel in NeoKit (LinkService aus im GlassDrive-Modus), Zündung→Erstbild, Profile, Politur, Abschlussbericht `docs/fortschritt.md`, `AGENTS.md` neu.

## Geräte
- **Test-Tablet K30**: adb `K30YCE15K2641464`, spielt „Radio“. PIN-gesperrt → **nie entsperren**. Private DNS nicht ändern. Hersteller-ROM loggt Bildschirmtexte. NeoKit-gdCode `TCWW7TXVJNEG` (liegt in `run-as app.neokit shared_prefs/neokit.xml`). GlassDrive dort auf `lan 127.0.0.1:47800` (Loopback), Notification-Listener erlaubt, Fake-Nachrichten evtl. noch aktiv (`do=msgs v=0` löscht).
- **Pauls Handy** Nothing A059P, Android 17: nur WLAN-adb, Name aus `adb mdns services` (zuletzt `adb-00166152J000746-bLLXbz._adb-tls-connect._tcp`, IP 192.168.178.120). GlassDrive installiert, Akku-Whitelist, **kein** Benachrichtigungszugriff (Paul soll selbst freigeben). Tailscale-VPN aktiv.
- Kein `input tap` aufs Handy. adb immer `~/Android/Sdk/platform-tools/adb`.

## Werkzeuge
- Build: `./gradlew --offline -q :core:test :app:assembleDebug`
- Screenshots offscreen: `scripts/shot.sh <serial> car:home|car:music|car:messages|car:home+banner <WxH> <dpi> dark|light off|reduced|full out.png`
- Messung Handy→Radio: `scripts/measure-phone.sh <phone> <radio> lan <radio-ip>|p2p` · K30-Loopback: `scripts/loopback-k30.sh`
- Debug-Befehle: `adb shell am broadcast -n app.glassdrive/.debug.DebugReceiver --es do <cmd>` mit `config/start [stopAfter s]/stop/status/ui/driving v=0|1/night/media v=1|0/msgs v=only|0/level v=none|sender|full/notifs/shot`

## Was Paul testen muss
1. Wi-Fi Direct **im Auto** (ohne Heim-WLAN) + am ESSGOO-Radio; 2. USB-AOA am Radio; 3. Melo-Checkliste in `docs/melo.md`; 4. Tailscale: GlassDrive ausnehmen, falls Exit-Node genutzt wird; 5. Benachrichtigungszugriff am Handy freigeben.
GlassDrive + kabelloses AA gleichzeitig: **nein** (Kanalwechsel) → Moduswechsel im Radio.
