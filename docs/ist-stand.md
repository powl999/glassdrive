# Ist-Stand vor GlassDrive v2 (15.12.2026)

## Fundorte

| Ort | Was | Bewertung |
|---|---|---|
| `~/claude/glassdrive` | Git-Repo `powl999/glassdrive` (privat), `main` = b5f86b9 vom 06.12.2026, sauber | **aktiv**, hier wird weitergearbeitet (Branch `v2-direkt`) |
| `~/claude/glassdrive`, Branch `m9-car-ui-v2` | 20 Commits seitlich von `main` (Split-Layout, Inbox, Anruf-Overlay), Stand 04.12. | nicht in `main`, nur als Ideenquelle |
| `~/glassdrive` | ältere Kopie desselben Repos (3a3a90c, 06.12. 10:33), keine eigenen Änderungen | veraltet, nicht benutzt, nicht gelöscht |
| `~/projects/` | leer | Die Pfade im Auftrag (`~/projects/...`) sind veraltet: Paul hat die Projekte nach `~/claude/` verschoben |

## Was der Prototyp ist

GlassDrive v1 spricht selbst **kabelloses Android Auto (AAP)** mit dem Carlinkit-Dongle: Bluetooth-Bootstrap, WLAN des Dongles, TLS, eigene Dienste. Der Dongle hält GlassDrive für ein Android-Auto-Handy und reicht dessen H.264-Bild an die Radio-App weiter. Das ist ein anderer Weg als der Auftrag (eigene Verbindung Handy ↔ Radio-App).

| Baustein (v1) | Stand laut Doku | Für v2 |
|---|---|---|
| `protocol/` AAP + Bootstrap | am echten Dongle gelaufen (M0/M1) | **nicht übernommen**: v2 hat eine eigene Verbindung zur Radio-App; bleibt in `main` |
| `car/CarDisplay.kt` VirtualDisplay → H.264 → Touch-Einspeisung | am Dongle gelaufen | **übernommen als Vorlage** (Presentation auf privatem VirtualDisplay, Encoder-Einstellungen, Redraw-Herzschlag) |
| `car/Glass.kt` Farben + Helfer | Farben/dp teils hart im Code | **ersetzt** durch echtes Token-System (12b) |
| `car/*Screen.kt`, `CarShell.kt` Raster, Split, Banner, Inbox | Vorschau + Dongle | **neu gebaut** nach dem Design-System; Ideen (Leiste, 8-s-Banner, Schnellantworten) übernommen |
| `notify/MediaHub.kt` | funktioniert, aber ohne Zufall/Wiederholen/Warteschlange/Lautstärke | **neu gebaut** mit vollem Umfang |
| `notify/NotificationHub.kt` | Banner, Filter | **neu gebaut** mit Inhaltsstufe pro App und Log-Sperre |
| `car/Voice.kt`, `Speech.kt` eigene Sprachbefehle | Vorschau | **nicht übernommen**: Auftrag will den Google Assistant per System-Intent |
| `blitzer/` Blitzer aus OSM | simulierte Fahrt | **entfernt**: Blitzer-Warnung ist für Fahrer in Deutschland verboten und laut Auftrag nicht zu bauen |
| `maps/`, `apps/` Fremd-Apps auf virtuellen Displays (Shizuku), Car-App-Host | über Shizuku gelaufen | **nicht in diesem Durchlauf** (Auftrag), nur Machbarkeit in `docs/fremd-apps.md` |
| `audio/` Ton-Mitschnitt (AudioPlaybackCapture via Shizuku-App-Op) | Testton | **nicht übernommen**: Ton zuerst über Bluetooth (A2DP), siehe `docs/transport.md` |
| `scripts/` Prüfstand für den Dongle | – | nicht mehr nötig; neue Skripte für v2 |
| Signaturschlüssel `.signing/` | vorhanden, nicht im Git | **weiter benutzt** (Melo kennt dieses Zertifikat) |

Alles, was v2 nicht übernimmt, bleibt unverändert in `main` und in der Git-Historie.

## Melo-Fork

- `~/claude/melo`, GitHub `powl999/melo`, `main` 9dcfdf7 (06.12.), Branches `glassdrive-host`, `glassdrive-host-local` (Car-App-Host für v1), `merge-upstream-v1.4.1`.
- Auf dem Handy installiert (`in.melo`). Melo bleibt eigene App; v2 bindet es nur über die Media-Session an. Prüfung der Session in 12d (`docs/melo.md`).

## Radio-App (NeoKit)

- `~/claude/autokit-neu`, privates Repo `powl999/autokit-neu`, Paket `app.neokit`, Phasen 0–11.
- Bausteine, die v2 nutzt:
  - **Display-Profile** (`protocol/`, „Erkennen“): Breite, Höhe, DPI, Bildrate. v2 nimmt sie als Streamformat.
  - **Video**: NeoKit dekodiert den Dongle-Strom nativ (AMediaCodec → SurfaceView, 28,5–30 fps, Decode 10–13 ms am K30).
  - **Handy-Brücke** (Phase 11): Bluetooth-RFCOMM, App `app.neokit.handy` auf dem Handy, Auto-Start über CompanionDeviceManager vorbereitet, aber ungetestet.
  - **Tasten** (Phase 5): Lenkrad-/Radiotasten kommen in NeoKit an; die Assistent-Taste fängt am Tablet das System ab.
- Keine Prüfung von Wi-Fi Direct oder USB-AOA bisher.

## Geräte (heute geprüft)

| Gerät | Befund |
|---|---|
| Handy | Nothing Phone (3a) Pro, `A059P`, **Android 17 (API 37)**, kabelloses adb. Google Android Auto (Gearhead) ist **aktiv**; GlassDrive v1 ist **nicht installiert**; Melo, Spotify, YouTube Music, Shizuku, NeoKit-Brücke installiert. Wi-Fi Direct und USB-Accessory vorhanden. Im Heim-WLAN auf 5 GHz. |
| Test-Radio | Tablet Rebecco K30, Android 15, 1280×800 (Quer), 189 dpi, USB-adb. Wi-Fi Direct und USB-Host vorhanden. Im Heim-WLAN auf 2,4 GHz (11n). PIN-gesperrt: wird nicht entsperrt. |
| ESSGOO-Radio | MT8163. Android-Version uneinheitlich: Paul sagt 12 (unbestätigt), NeoKit-Doku nennt 13 (Phase 2) und 9 (Entscheidungen). v2 muss deshalb ab Android 9 (API 28) empfangen können. |
| PC | kein `/dev/kvm`, keine System-Images → **kein Emulator**. Ersatz: GlassDrive rendert jedes Radio-Profil selbst offscreen auf dem Handy und speichert Bilder (siehe `docs/entscheidungen.md`). |

## Folgen für den Plan

1. v2 = neuer Zweig `v2-direkt` im bestehenden Repo, App von Grund auf nach dem Auftrag, Vorlagen aus v1 wo sinnvoll.
2. Neue Verbindung Handy ↔ NeoKit statt AAP über den Dongle. Der Dongle bleibt der Weg für echtes Android Auto.
3. Gemeinsames Leitungsprotokoll in beiden Repos als identische Datei mit gemeinsamen Prüfvektoren.
