Gerätetests für GlassDrive auf `00166152J000746` (Carlinkit Dongle)

---

## 1. Blitzer Loop & Fallback (Bounded Retry)
**Ziel:** Nicht endlos reconnecten; nach 2 Fehlversuchen auf Google Maps wechseln.

- **Vorbereitung:** Dongle host stoppen und neu starten:
  ```bash
  pkill -f "[c]arlink_host.py"
  nohup python3 scripts/carlink_host.py --seconds 7200 > .scratch/carlink/stdout.log 2>&1 &
  ```
- **Test:** PreviewActivity HOME → schnell auf Blitzer-Kachel tippen (oder via logcat trigger).
- **Erwartung (logcat `GlassDrive:*`):**
  - CarApp bind: `car app bound: de.blitzer.plus/...`
  - Bei Failure (z.B. Service nicht verfügbar): `blitzer failed: ... (attempt 1)`, `blitzer failed: ... (attempt 2)` → dann `blitzer fallback: restoring Google Maps`.
- **Check:** Nichts über „Blitzer verbindet..." hinaus; keine Loop-Log-Nach attempt=3.

---

## 2. App Launcher Back Button
**Ziel:** Aus einem geöffneten App-Bildschirm (z.B. Melo, Spotify) zur Übersicht/Home navigieren.

- **Vorbereitung:** GlassDrive neu installieren/restart.
- **Test:** Apps → auf „Melo" tippen → Header CloseButton (✕) drücken → zurück zu Home/Grid?
- **Erwartung:** Back aus App-Seite zum Grid, dann Home (oder direkt Home via close). Log: `apps: Melo` → `screen: HOME`.

---

## 3. Music Autostart nach Audio Ready
**Ziel:** Musik startet automatisch nach Dongle-Audio-Zuspielung; Retry bis Session aktiv.

- **Vorbereitung:** MediaHub logs prüfen (`logcat -d | grep MediaHub`).
- **Test:** GlassDrive starten, Audio ready (SINK_TYPE=3) → warten bis Session erscheint.
- **Erwartung:** `MediaHub resume attempt N` Logs ≤7×; dann Play aktiv; NowPlayingCard zeigt App/Titel.

---

## 4. Melo Jam Panel im Querformat auf dem Head Unit
**Ziel:** Melo Car-Dash in Querformat; Jam-Kachel nutzbar.

- **Vorbereitung:** Gelochte Melo-Version (Branch `glassdrive-host-local` → release-signed mit Original-Key) installieren. Falls nicht verfügbar → Test-Build `in.melo.glassdrivetest` temporär installieren.
- **Test:** Melo Icon tippen → Jam öffnen → Head Unit Landscape: Kachel breit, kein portrait-only Player.
- **Check:** CarLayout zeigt landscape panel (via `MeloCarAppService`/`CarNowPlaying`).

---

## 5. Melo Settings Back Button
**Ziel:** Aus Melo Settings zurückkommen ohne Blockade.

- **Vorbereitung:** Gleiche Melo-Version wie Punkt 4 nutzen (patched SettingsScreen mit reliably back).
- **Test:** Melo → Settings → auf einen Eintrag tippen → zurück navigieren.
- **Erwartung:** Back-Btn verfügbar, Navigation funktioniert; kein gefrieren/Blockade.

---

## 6. Map Switcher & Shizuku Permission
**Ziel:** Karten-Fenster zwischen Google Maps/Blitzer umschalten; Shizuku erlauben bei Bedarf.

- **Test:** Blitzer/Kacheln tippen → switcher rechts oben → Quelle wechseln (Maps ↔ Blitzer).
- **Shizuku:** Bei „Karte braucht Shizuku" → Tippen → am Handy erlauben → MapsView erscheint.

---

## 7. Voice: Navigation und Musikbefehle
**Ziel:** `Voice.handle` pure Parserlogik validieren (Robolectric bereits grün).
- **Manuell:** Mikrofetzen → „navigiere nach Berlin" / „spiele Mozart".
- **Erwartung:** Google Maps öffnet; Music Screen mit Play.

---

## 8. CarAppHost/CarAppView Watchdog & Disconnect
**Ziel:** Bei App-Failure keine stehenden Callbacks mehr; aufDetach sauber aufräumen.

- **Test:** Melo öffnen, dann schnell Home → Apps wieder öffnen (zwei Instanzen hintereinander).
- **Erwartung:** Keine `NullPointerException`, kein doppeltes Bind; Logs: `car app template` OK.

---

## 9. Droplet Icons (inkl. Teams Squircle)
**Ziel:** Teams Icon als Glaskreis mit „M"-Glas-Squircle im App Grid.

- **Test:** Apps → Team Icon sehen; Glas-Rand, runde Kachel.
- **Datei:** `app/src/main/res/drawable-nodpi/drop_com_microsoft_teams.png`.

---

## 10. Updates & Branch-Update-Sicherheit (Melo)
**Ziel:** Melo-GlassDrive-Patches branch-basiert, update-safe; keine zweite Melo-App auf Gerät.

- **Strategie:** Patch in `~/claude/melo` auf `glassdrive-host-local`; pushen → Nutzer zieht neu release mit eigenem Signing-Key. Test-Build nur temporär, danach deinstallieren (`adb uninstall in.melo.glassdrivetest`).
- **Check:** Nach Deinstallation nur `in.melo` vorhanden.

---

## 11. Verifizierter Lauf 2026-12-04
**Gerät:** `00166152J000746`, Nothing Phone (3a) Pro, Android 17 / SDK 37.
**APK/Commit:** Debug-APK installiert, Commit `04cc690`.

### Ausgeführt
- `./gradlew :app:testDebugUnitTest :protocol:test` — grün.
- `./gradlew :app:assembleDebug` — grün.
- APK per `adb install -r` installiert — erfolgreich.
- GlassDrive gestartet, Maps-Virtual-Display erzeugt: Display 24, 702x696, `FLAG_PRESENTATION|FLAG_OWN_CONTENT_ONLY`, Task Maps vorhanden.
- Bildschirm aus/ein geprüft: physisches Display `Dozing`/`ON`; Virtual Display bei Aus `state OFF`, nach Ein `state ON`; Maps-Prozess/Task blieb vorhanden.
- Keine `Permission Denial`-Meldung im gesicherten Log.
- Recovery-Code gegen fehlenden Task begrenzt: maximal ein Relaunch, danach Log `app recovery stopped`.
- Host einmal neu gestartet; Verbindung initialisiert, danach Testlauf ohne nutzbare Video-/Audio-Daten wegen Dongle-Verbindungsabbruch.

### Nicht getestet / offen
- Maps, Spotify, Melo, Blitzer: keine vollständige echte Headunit-Anzeige-/Touch-Abnahme.
- Back-/Launcher-Rückkehr, Detailansicht, Artwork, Progress-Bewegung, Play/Pause/Next/Previous: nicht getestet.
- Bildschirm-aus nach 30 Sekunden, 2 Minuten, 5 Minuten: nicht vollständig getestet; nur kurzer State-Nachweis.
- Audio-Messung mindestens 10 Minuten, ACK-Jitter, Aussetzer, Telefonlautstärke-Restore, Disconnect/Reconnect: nicht erfüllt. Host verlor die Verbindung; `.scratch/carlink/audio.pcm` und `video.h264` blieben leer.
- Melo-Patch-Branch nicht verändert; installierte Melo-Version nicht als Headunit-App bestätigt.

**Technische Grenze:** Android 17 meldet das GlassDrive-Virtual-Display bei Bildschirm aus als `state OFF`. Ohne privilegierte Systemrechte/`ADD_TRUSTED_DISPLAY` kein belastbarer Zwang zu dauerhaftem Bildbetrieb. Keine privaten Display-Flags ergänzt.

## Notes
- Dongle-Hang: Nach jedem APK-Install Dongle host neu starten (carlink_host.py).
- Signature-Mismatch: Debug-Build kann über vorhandene release-signed Melo nicht überschreiben; daher branch + manual rebuild mit User-Key oder temporäre test package mit späterer Deinstall.
