# Handoff — GlassDrive v2 (Stand 16.12.2026, v2.2.0)

## Command für den nächsten Agenten

Lies zuerst `~/claude/glassdrive/AGENTS.md` (die harten Regeln), dann diese Datei und
`docs/entscheidungen.md`. Die harten Regeln sind **nicht verhandelbar**:

- Nach **jeder** Änderung Build+Test grün: `./gradlew --offline -q :core:test :app:assembleDebug`.
- **GdWire-Format nicht brechen** (`core/.../wire/GdWire.kt`, identisch in beiden Repos): bei
  Änderung `scripts/sync-wire.sh`, danach in beiden Repos testen.
- **Keine Fremdbibliotheken in `app/`** (Ausnahmen: `androidx.media:media`; Paul-freigegeben
  Shizuku `dev.rikka.shizuku:api:13.1.5` + `org.lsposed.hiddenapibypass:6.1`). Kein Compose.
- **Keine Inhalte im Log.** Kein Cloud. Daten nur Handy ↔ Radio.
- **K30 nie entsperren** (PIN-gesperrt), **kein `input tap` auf Pauls Handy**. adb immer
  `~/Android/Sdk/platform-tools/adb`.
- **Laufend smaller committen** (jede abgeschlossene Teiländerung sofort als eigenen Commit,
  nicht stapeln). Branch **`v2-direkt`** (GlassDrive; nie `main` = v1-AAP-Prototyp), `main` (NeoKit).
- **Nach jedem abgeschlossenen Stand einen GitHub-Release mit APK-Asset** (GlassDrive + NeoKit,
  wenn beide etwas ändern). Tag-Schema `v2.x.y`.
- Nicht bauen: Blitzer-Warnung, Video-/Spiel-Bild bei Fahrt, Cloud, Fremd-Apps auf dem
  VirtualDisplay (nur Machbarkeit in `docs/fremd-apps.md`; Bau nur nach Pauls Ansage — **Maps ist
  freigegeben** und gebaut).

Arbeite **kontinuierlich und autonom**: Entscheidungen → `docs/entscheidungen.md` (Datum + Grund),
Fortschritt → `docs/fortschritt.md`. Halt nicht bei „Bug gefixt" an — nächsthöchwertigen Punkt
anpacken. Anhalten nur bei Hardware-Gefahr, Aktionen außerhalb der Projektordner oder echten Blockern.

## Aktueller Stand (16.12.2026)

- **GlassDrive `v2-direkt` @ `427a914`, Version 2.2.0 (code 220).** GitHub-Release **`v2.2.0` ist
  LIVE** mit `glassdrive-phone-2.2.0.apk` (Signatur `CN=GlassDrive`, installierbar über bestehend).
  Vorher: v2.1.0 (Maps via Shizuku), v2.0.0. Alle Builds/Tests grün (`--offline`).
- **Pauls Handy** Nothing A059P, Android 17 — wireless adb, Serial
  `adb-00166152J000746-bLLXbz._adb-tls-connect._tcp`, IP 192.168.178.120:
  - GlassDrive **2.2.0 installiert + läuft** (in dieser Session von 2.0.0-dev aktualisiert), startet
    clean (kein Crash). **Aber kein Radio antwortet:** Reconnect-Loop, `ECONNREFUSED` auf LAN
    `192.168.178.151:47800` **und** P2P `192.168.49.1:47800`. → `lanHost` ist auf
    `192.168.178.151` gesetzt (statisch); dort lauscht nichts (veraltet oder Radio aus). **Da
    `lanHost` gesetzt ist, läuft der neue NSD-Probe nicht** (der ist nur bei leerem `lanHost` +
    gültigem Kopplungscode aktiv).
  - **Gearhead (Android Auto) installiert + hat Notification-Access.** Benachrichtigungszugriff für
    **GlassDrive: nicht freigegeben** (Pauls Aufgabe).
  - **Shizuku installiert** (`moe.shizuku.privileged.api`), **Server-Status unklar** — Paul muss
    ihn ggf. (neu) starten; nach jedem Handy-Reboot manuell neu starten (für Maps + evtl. CDM nötig).
  - Melo, Spotify, YT-Music, YouTube ReVanced, Google Maps alle installiert.
- **K30-Testtablet** `K30YCE15K2641464`, Android 15, 1280×800: GlassDrive-Debug + Shizuku v13.6.0
  installiert. **Server-Start auf K30 blockiert** (Production-Build, `adbd cannot run as root`;
  PIN-gesperrt → kein `input tap`). „Radio" = adb-Loopback `127.0.0.1:47800` (NeoKit) → der
  Reconnect-Loop dort ist ein **Test-Artefakt** (kein echtes Head-Unit), kein Code-Bug.

## Was in dieser Session (16.12) gemacht wurde

1. **K30-Test-Pass** (Paul: „teste alles uebers tablet"): Skalierung über echte Radio-Profile
   verifiziert — 800×480, 1280×480, 1920×720 (dark): alle Apps sauber, Rail passt überall,
   Musik-Controls (inkl. Volume + Warteschlange) bei 1920×720 vollständig, Tile-Grid fließt pro
   Breite. In `docs/fortschritt.md` (`e1f6eb7`).
2. **Shizuku v13.6.0 auf K30 installiert** (Server-Start dort blockiert, s. oben).
3. **NSD-Auto-Discovery gebaut + released (v2.2.0)** — Paul bestimmte Option „b". Neu
   `app/.../link/NsdDiscovery.kt` (DNS-SD `_glassdrive._tcp`, Port 47800) als zusätzlicher
   Parallel-Probe in `StreamService.openConnBoth()`, **nur wenn `lanHost` leer + Kopplungscode
   gültig**. Gives den zuverlässigen LAN-Weg, wenn Wi-Fi Direct versagt (Heim-DFS-Kanalwechsel),
   ohne manuelle IP. Reuses `Lan.open` (Netz-Binding); kein Wire-Change; best-effort (findet kein
   Radio → USB/LAN/P2P-Race läuft unverändert weiter = keine Regression). **Mechanik auf K30
   verifiziert** (logcat: mDNS-Listener registriert + sauber gestoppt); echte Finding braucht einen
   Radio im echten Netzwerk. Commits `9f6baca` (Code) + `427a914` (Version+Doku), Tag/Release v2.2.0.
   Test-Hook: `am broadcast -n app.glassdrive/.debug.DebugReceiver --es do nsd [--es ms N]`.
4. **Pauls Handy auf 2.2.0 aktualisiert** (wireless adb) + Launch verifiziert (clean).
5. **Lock-Case untersucht** (Handy *gesperrt* während Streaming → Car-Bild evtl. schwarz): Code
   gelesen (`DisplayHost.kt` + MapsHosts CDM-Mechanik) → **architektonische Wand gefunden** (unten).
   Bewusst **nicht** gebaut, weil es als conceived nicht funktioniert.

## Wichtige Befunde & Fallen für den nächsten Agenten

- **False-Positiv, nicht wieder „fixen":** Ein Subagent-Meldung lautete „MapsHost-Watchdog blockiert
  den Main-Thread mit synchronem `dumpsys`". **Verifiziert falsch:** `shell()` (MapsHost.kt:284)
  spawn einen eigenen `app-shell`-Background-Thread für `shellSync`; der Main-Thread-Watchdog-Tick
  ruft nur `ensureRunning()`, das sofort zurückkehrt. Der Main-Thread (der die Car-UI-Frames treibt)
  ist **nicht** blockiert. Der Code ist korrekt — keine Änderung nötig.
- **Lock-Case-Architekturwand:** GlassDrive's **eigenes Car-UI-Fenster kann nicht auf einem
  shell-owned CDM-Display renderen.** MapsHost (MapsHost.kt:73–76) sagt explizit: *„Shell owns it, so
  our own windows may not go there ([DisplayHost] makes its own)."* Deshalb läuft Maps auf einem
  eigenen shell-owned Display und wird per SurfaceView (`MapsView`) in den Car-Stream composited.
  → Ein „Car-Display auf CDM"-Fix funktioniert **nicht**. Der Car-Display ist app-owned (privater
  PRESENTATION-Display, `DisplayHost.kt`) und übersteht **Doze** (Bildschirm aus) schon
  (`FLAG_NEVER_BLANK` + Wake-Lock, v1-Befund verifiziert). Ob er den **Phone-Lock** übersteht, ist
  **unverified** — wahrscheinlich schon (app-owned Content ist nicht der „third-party"-Inhalt, den
  der Keyguard verdeckt). `ALWAYS_UNLOCKED`/CDM wird nur für **Fremd-Apps** (Maps) gebraucht — das
  handled MapsHost schon. Eine echte Lock-Parität à la AA würde **volle CDM-Companion-Device-
  Integration** erfordern (Handy ↔ Radio als Companion-Devices) — großer Change, radio-seitig auch.
- **AA-Integration fehlt in v2 bewusst:** Der alte AAP-Stack liegt nur auf `main` (v1). Out-of-scope
  (DHU braucht Google-signiertes Zertifikat; kabelloses AA + GlassDrive können nicht gleichzeitig
  laufen — Kanal-Konflikt, `docs/ist-stand.md` / `docs/transport.md`). Die *kabelgebundene*
  „Android-Auto-Verbindung" ist **USB-AOA** (`AccessoryConn`, Hersteller „NeoKit"/Modell „GlassDrive
  Radio") — wird schon unterstützt. **AAP nicht nach v2 porten** ohne Pauls ausdrückliche Entscheidung.
- **Auto-Start existiert** (BootReceiver + RadioPresenceService/CDM + AccessoryActivity + manueller
  Toggle). Lücken sind Hardware-Edge-Cases: USB-only-Boot (kein frisches Event), Presence-Rearm nach
  Reboot unverified. Phone-seitig fehlte NSD-Listening — **jetzt in 2.2.0 ergänzt**.
- **NsdManager-Methodenname:** `stopServiceDiscovery` (nicht `stopDiscovery`) — sonst Compile-Fehler.
- **Wire-Sync:** `GdWire.kt` ist in beiden Repos byte-identisch (nur package-Zeile differing) — bei
  Änderungen `scripts/sync-wire.sh` + in beiden Repos testen.

## Nachtrag 16.12.2026 (spät): Verbindung läuft

- `lanHost=192.168.178.151` war **nicht** veraltet: das ist das K30. NeoKit war dort nur nicht im GlassDrive-Modus.
- Bug 1 (Handy, Fix in 2.2.1): nach dem ersten erfolgreichen Transport wartete das Handy bis 5 s auf die anderen
  Versuche → NeoKit trennte („Handy antwortet nicht (5 s)“). Jetzt sofort anmelden, späte Verbindungen schließen.
- Bug 2 (NeoKit, Fix in 0.6.8 / 2a2b877): schon `accept()` einer zweiten Verbindung schloss die laufende Sitzung.
  Jetzt ersetzt erst `onReady` (nach Auth).
- Falle: DebugReceiver `config --es code` speichert ungefiltert → Code **ohne Bindestriche** übergeben.
- Pauls Handy: Kopplungscode des K30 gesetzt, 2.2.1 Release installiert, streamt über WLAN.
- Auf dem K30 ist zusätzlich `app.glassdrive` installiert (alter Test-Client mit anderem Code) → periodisch
  „falscher Kopplungscode“ im NeoKit-Log. Harmlos, kann deinstalliert werden.

## Next Steps (priorisiert, mit Owner)

**Für Paul (Hardware — kann vom PC aus nicht):**
1. **Lock-Case verifizieren:** im Auto mit Radio streamen + Handy sperren → bleibt der Car-Bild an?
   (Wahrscheinlich ja. Wenn schwarz: volle CDM-Companion-Integration nötig — dann gesondert besprechen.)
2. **NSD-Realtest:** Radio im Netzwerk → GlassDrive verbindet ohne manuelle IP (bei leerem `lanHost`).
3. **Maps E2E:** Shizuku am Handy läuft + GlassDrive erlaubt → „Karte"-Button.
4. **Benachrichtigungszugriff** am Handy für GlassDrive freigeben (für Melo/Spotify/YT-Music).
5. **Wi-Fi Direct + USB-AOA im Auto** am ESSGOO-Radio messen; „Ziehen"-Latenz.

**Für den nächsten Agenten (sicher, vom PC aus machbar):**
1. **Pauls Handy-Reconnect-Loop prüfen:** `lanHost=192.168.178.151` ist `ECONNREFUSED` (Radio lauscht
   nicht / veraltet). Wenn Pauls Radio eine andere IP hat oder aus ist: `lanHost` ggf. aktualisieren
   oder leeren — **bei leerem `lanHost` + Kopplungscode würde der neue NSD-Probe den Radio automatisch
   finden.** (Nicht blind ändern — Pauls Config; ggf. fragen oder via `run-as app.glassdrive` prüfen.)
2. **Shizuku-Server-Status am Handy** verifizieren (Maps + evtl. CDM brauchen ihn).
3. Restliche 12g-Punkte: „Ziehen"-Latenz-Messung, ESSGOO-Realtests (Paul), Bericht-Finalisierung.

## Referenzen

- Detail-Fortschritt: `docs/fortschritt.md` · Entscheidungen (Datum+Grund): `docs/entscheidungen.md`
- Transport-Messungen: `docs/transport.md` · Fremd-Apps-Machbarkeit: `docs/fremd-apps.md`
- Phasen-Details + alte 12g-Messwerte: Git-Log auf `v2-direkt` (12a–12g) + `docs/fortschritt.md`.
- Repos: GlassDrive `~/claude/glassdrive` (`v2-direkt`) · NeoKit `~/claude/autokit-neu` (`main`,
  Code `app/src/main/kotlin/app/neokit/glassdrive/`) · Melo-Fork `~/claude/melo`.
- APKs: `app/build/outputs/apk/debug/app-debug.apk` (Debug) / `.../release/app-release.apk` (Release);
  beide mit dem gleichen Key (`.signing/glassdrive.keystore`, git-ignored) signiert.
## Nachtrag 17.12.2026 (morgens): AA-Layout + Karte bei gesperrtem Handy

- v2.3.0–2.5.0: AA-Aufbau (Karte groß + Medien-Karte, links/rechts einstellbar), App-Raster eigene Seite, Nachrichten volle Breite.
- Shizuku-Provider fehlte (Karte ging nie) → behoben. Pauls Handy: Shizuku per adb gestartet, GlassDrive in `/data/user_de/0/com.android.shell/shizuku.json` freigegeben.
- **Offen (am Handy testen, Paul unterwegs):** Karte bei gesperrtem Handy. Befund: Plain-Display → Keyguard schläft die Anzeige (`isSleeping=true`, Maps STOPPED → schwarz).
  VirtualDevice-Weg scheiterte mit „Could not obtain display info“ (Client-Abfrage mit unserer uid sieht shell-eigene Anzeige nicht). Fix in 521add6: `DisplayManagerGlobal.mDm` während der Erzeugung gegen Shell-Binder tauschen. Log-Zeile prüfen: `virtual device display N (stays on while locked)`.
  Verworfen: OWN_DISPLAY_GROUP+ALWAYS_UNLOCKED (startet OFF; `input -d N keyevent WAKEUP` weckt auch den Handy-Bildschirm).
- **Achtung:** Auf Pauls Handy ist noch ein Zwischenstand mit Weck-Schleife installiert (Handy-Bildschirm geht ggf. alle ~20 s an) → als Erstes 2.5.0 installieren.

## 17.12.2026 – Nachtrag: Dongle-Modus in v2
Das Portier-Vetop („AAP nicht nach v2 porten ohne Pauls ausdrückliche Entscheidung") ist
gelöst: Paul wollte den Dongle-Weg ausdrücklich (Handy→Dongle→Radio, ersetzt Android
Auto), umgesetzt in 2.10.0 (Commits 1922a61/a8f4125/939567f, Issue #34, siehe
`docs/entscheidungen.md`). Der GdWire-Weg (StreamService) bleibt der Standard; bei
`dongleMode` leitet `StreamService.start()` auf `DongleService` um.

## 17.12.2026 – Stand-Update für den nächsten Agenten (Abend)

**GlassDrive 2.10.0 (Pre-Release, Issue #34 geschlossen):** Der Dongle-Modus ist fertig —
Handy → Carlinkit-Dongle → Radio ersetzt kabelloses Android Auto. Gebaut: `protocol/`
(AAP aus v1, 1:1, Tests grün), `car/CarDisplay` (Bild+Touch, Ack-Fenster-Disziplin),
`audio/CarAudio` (Ton in den AAP-Media-Sink, Shizuku-Projection ohne Dialog),
`link/DongleService` (RFCOMM-Bootstrap mit Google-Order, WLAN-Join, AAP-Handshake,
Keepalive, DHU-Bench Port 5277) + Schalter „Über Dongle verbinden" mit Gearhead-Guard
per Shizuku (ohne Shizuku: Notification sagt es Paul manuell). `StreamService.start()`
leitet bei `dongleMode` um; der Boot startet den Dongle-Modus von selbst. Vier Commits
auf `v2-direkt` (1922a61…837454b), alle Tests bei jedem grün; die grüne Barincludes
jetzt `:app:testDebugUnitTest` (App-Unit-Tests ohne Robolectric, junit nur als Test-Dep).

**NeoKit 0.10.0 (Pre-Release, Issue #2 geschlossen):** OBD2-Seite mit Kacheln und
Trend-Graphen (Drehzahl, geschätzte Leistung kW/PS, Geschwindigkeit, Motorlast,
Kühlmittel, Batterie) plus Verbrauchs-Schätzung.

**Was Paul am Hardware noch prüfen muss:** Dongle-Checkliste in `docs/fortschritt.md`
(Kopplung, Bild+Touch am ESSGOO, Ton, Reconnect; der Gearhead-Guard nur wirksam,
wenn Shizuku läuft) und die NeoKit-OBD2-Kacheln am Radio. Danach: Releases final
machen statt Pre-Release.

**Nächste höchstwerte Punkte (bewusst offen):** RateControl für den AAP-Videostream,
MediaHub-Autoplay wie v1, Mikro/Assistent über den Dongle; 12g-Restpunkte (ESSGOO-
Realtests im Auto, „Ziehen"-Latenz-Messung). Sonst weiter nach AGENTS.md: nächstem
Punkt anpacken, decisions nach `docs/entscheidungen.md`, pro Teilschritt committen,
nach jedem Stand GitHub-Release mit APK.
