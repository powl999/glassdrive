# GlassDrive - Android Auto Replacement Dongle

[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](https://opensource.org/licenses/MIT)
[![Android](https://img.shields.io/badge/Android-14+-blue.svg)](https://developer.android.com/)
[![Kotlin](https://img.shields.io/badge/Kotlin-1.9+-purple.svg)](https://kotlinlang.org/)

GlassDrive ist eine Android-Auto-Alternative für die Fahrzeuganzeige (CarPlay/Android Auto Dongle).  
Es zeigt Navigation, Mediensteuerung, Nachrichten und Telefonie auf der Auto-Bildschirmanzeige, während das Handy weiterhin normal nutzbar bleibt.

## Features
1. **Touch-Injektion**: Touches von App-Displays werden direkt an die Fahrzeuganzeige weitergeleitet (Maps, Spotify, WhatsApp, Teams).
2. **Größere UI-Elemente**: Medien-Apps (Spotify/YouTube Music) laufen mit 1.5× DPI für bessere Lesbarkeit und Touch-Targets (≥48dp).
3. **WhatsApp & Teams**: Beide Apps können im Auto-Display laufen (durch Task-Verschiebung auf Virtual Display).
4. **Split-Screen**: Maps + zweite App gleichzeitig sichtbar (Maps links, App rechts; umschaltbar via Startscreen-Config).
5. **Startscreen Config**: Drei Modi:
   - `large`: Blitzer.de groß (Default)
   - `media`: Mediensuche groß, Blitzer klein rechts
   - `small`: Navigation klein (40%), Blitzer groß (60%)
6. **Slide-in Notification Centre**: Oben von oben wischen → Mitteilungen erscheinen slide-in.
7. **CallView**: Telefonie-Ansicht mit Anrufer-ID, Accept/End-Buttons (48dp Touch-Targets).
8. **Design-Pass**: WCAG AA konforme Farben, Liquid-Glass Effekt, Roboto-Schriftart, 48dp+ Touch-Targets für alle Interaktionen.

## Installation
1. APK auf das Android-Gerät installieren (`glassdrive.apk`).
2. Shizuku über ADB aktivieren (`adb shell sh /sdcard/download/start.sh` oder via USB Debugging).
3. GlassDrive öffnen → "Karte braucht Shizuku" erlauben (für Virtual Displays & Touch-Injektion).
4. Dongel verbinden → Auto-Display erscheint automatisch.

## Nutzung
- **Navigation**: Google Maps über Startscreen oder Sprachbefehl "Navigiere nach [Ziel]".
- **Medien**: Spotify/YouTube Music via Startscreen "Musik" oder Voice-Befehl "Spiele [Song]".
- **Nachrichten**: SMS/WhatsApp/Teams in der Inbox (oben rechts Bell-Icon).
- **Telefonie**: Eingehende Anrufe erscheinen automatisch im CallView.
- **Startscreen umschalten**: Einstellungen → Startscreen-Typ wählen (Blitzer/Media/Navi).
- **Slide-in Notifications**: Oben von oben wischen oder auf "Mitteilungen" tippen.

## Entwicklung
```bash
# Build & deploy to device
./scripts/deploy.sh

# Preview screenshot
WAIT=6 scripts/preview-shot.sh .scratch/screenshot.jpg --es screen SPLIT

# ADB shell commands
./scripts/adb.sh shell dumpsys display
./scripts/adb.sh logcat -s GlassDrive
```

## Testplan (bei Dongel-Verbindung)
1. **Touch-Injektion**: Maps-Suchfeld antippen → Textfeld aktiviert? Spotify "Play"-Button antippen → Musik startet?
2. **Split-Screen**: Startscreen auf "Navigation klein" stellen → Maps+Blitzer gleichzeitig sichtbar? Resize funktioniert?
3. **Startscreen Config**: Spinner umschalten → UI reagiert sofort ohne Neustart?
4. **Slide-in Notifications**: Oben wischen → Mitteilungen erscheinen slide-in? Tippen auf Benachrichtigung öffnet Inbox?
5. **CallView**: Anruf simulieren (via ADB oder echtes Telefonat) → CallView erscheint? Accept/End Buttons funktionieren?
6. **Performance**: App-Wechsel ohne Verzögerung, keine Lags beim Slide-in, keine Battery-Drain.

## Architektur
- `MapsHost`: Virtual Display Management, Touch-Injektion, Trusted Displays (via Shizuku).
- `SplitScreen`: Provider-basierte UI für Maps+App Layouts.
- `CallView`: Telefonie-Ansicht mit `TelecomManager` Integration.
- `SettingsScreen`: Config-Speicher & Startscreen-Config.
- `InboxScreens`: Slide-in Notification Centre.

## License
MIT License. Freie Nutzung, Modifikation und Weitergabe erlaubt.

## Roadmap (v2.0)
- [ ] CarPlay Support
- [ ] Offline Maps via OSM/Mapbox
- [ ] Siri/Google Assistant Voice Commands
- [ ] Multi-User Support (Fahrer/Beifahrer Profile)
- [ ] OTA Updates via Google Play

## Credits
- Android Auto SDK (for inspiration)
- Shizuku (for shell rights & trusted displays)
- Google Maps API (for navigation data)
- Spotify SDK (for media integration)
- WhatsApp Business API (for message handling)

---
**Status**: 7/8 Tasks implementiert. Testing pending Dongel connection.  
**Branch**: `m9-car-ui-v2`  
**Last commit**: CallView + Startscreen Config + Icons added.
