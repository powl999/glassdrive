# Übergabe für eine neue Session (Stand 2026-12-03)

Kopiere alles ab der nächsten Zeile als ersten Prompt in die neue Session.

---

Wir arbeiten an **GlassDrive**, meinem eigenen Ersatz für Android Auto. Er ist privat, nur für mich. Lies zuerst `~/claude/glassdrive/README.md` und `docs/` (eine Datei pro Meilenstein) sowie deine Memory-Datei `glassdrive.md`.

## Was es ist
- **Kette im Auto:** ELGOO-Android-Headunit mit AutoKit (Carlinkit) ⇄ USB ⇄ Carlinkit-Dongle (intern „AutoBox / OpenAuto Autoapp“, BT/WLAN `AutoKit-7548`) ⇄ kabelloses Android Auto ⇄ mein Handy (Nothing Phone 3a Pro, Android 17).
- **Was GlassDrive tut:** GlassDrive (`app.glassdrive`) spricht selbst AAP mit dem Dongle (RFCOMM-Bootstrap, WLAN, TCP, TLS mit eigenem Zertifikat) und streamt seine eigene Glass-Oberfläche als H.264. Touch, Sensoren und Audio laufen über das Protokoll.
- **Repo:** privat, `github.com/powl999/glassdrive`. Ein Branch pro Meilenstein, `main` = letzter getesteter Stand (`m8-audio`).
- **Struktur:**
  - `protocol/`: reines Kotlin mit Unit-Tests.
  - `app/`:
    - `link/`: Verbindung.
    - `car/`: Oberfläche.
    - `notify/`, `blitzer/`
    - `apps/`: Car-App-Host und App-Launcher.
    - `maps/`: App-Displays über Shizuku.
    - `audio/`
  - `scripts/`, `docs/`
  - `.scratch/`: von git ignoriert.

## Stand (alles gepusht)
- **M0–M3 + Einstellungen:** Verbindung, Video, Touch, Glass-UI.
  - Leiste und Home-Grid.
  - Split-Layout: Maps groß, Musik, Nachricht und Blitzer an der Seite.
  - Mitteilungszentrale, Nachrichten mit Schnellantworten, Diktieren und Vorlesen.
  - 8-Sekunden-Banner, deutsche Sprachbefehle.
  - Blitzer aus OSM: Deutschland offline in der App, Aktualisierung alle 14 Tage.
- **M5 Melo:** Melo läuft über die Car App Library im eigenen Auto-Layout. Mein Melo-Fork wurde dafür auf Upstream v1.4.1 gemergt, ist als Release v1.4.1 auf dem Handy installiert und akzeptiert GlassDrive.
- **M6 Maps:** Google Maps läuft über Shizuku auf einem eigenen virtuellen Display im Split-Layout, mit Touch-Injektion und Navigation per Sprache.
- **M7 Apps:** App-Launcher mit runden Icons im Android-Auto-Stil.
  - Melo und Blitzer.de zeigen ihr echtes Auto-Layout.
  - Spotify, YouTube Music und WhatsApp lehnen jeden Host außer Googles AA ab (per Signatur, auch Shizuku hilft nicht). Sie laufen deshalb als echte App im Querformat auf einem Auto-Display.
- **M8 Audio:** Medien-Ton wird per AudioPlaybackCapture mitgeschnitten (Zustimmung über das Shizuku-App-Op `PROJECT_MEDIA`) und als PCM zum Dongle geschickt. Getestet mit einem 440-Hz-Ton.
  - Der Handy-Lautsprecher wird während der Session stummgeschaltet und danach wiederhergestellt. Die Wiederherstellung war fehlerhaft, ist gefixt, aber noch nicht in einer vollen Session nachgetestet.

## Offen / als Nächstes
1. Lautstärke-Wiederherstellung am Session-Ende in einer echten Dongle-Session prüfen.
2. Navigationsansagen und Telefonie über das Auto: Normale Apps dürfen Navi-Ton nicht mitschneiden. Optionen prüfen, z. B. Ansagen über GlassDrives eigenes TTS auf dem Guidance-Kanal ch5, oder Bluetooth-HFP der Headunit.
3. Das Mikrofon der Headunit (Mic-Kanal ch7) für die Spracheingabe.
4. Der Android-Auto-Simulator (DHU) lehnt nicht von Google signierte Handy-Zertifikate ab. Ich hatte erlaubt, Googles AA-Schlüssel zu nutzen; das wäre nur für DHU-Tests nötig, niedrige Priorität.
5. Feinschliff Design (Liquid Glass) und eine echte Probefahrt.

## Prüfstand (ohne Auto)
- **Dongle am PC:** Der Dongle hängt am PC an einem hinteren USB-Port, Bus 1. `scripts/carlink_host.py --seconds 7200` spielt die Headunit und schreibt nach `.scratch/carlink/`: `video.h264`, `audio.pcm` und `host.log`. Taps kommen über `echo "tap X Y" > .scratch/carlink/cmd`.
- **Deploy:** `scripts/deploy.sh [--fresh-log]` baut, installiert per Push + `pm install` und startet die App mit `am start -S`. Nach jedem Deploy bleibt der Dongle oft hängen („HU silent“), dann den Host neu starten.
- **Vorschau ohne Auto:** `scripts/preview-shot.sh out.jpg --es screen MUSIC`. Weitere Extras: `inject "Name|Text"`, `voice "…"`, `gps lat,lon,kmh,bearing`, `tap x,y`, `app <paket>`, `tone true`; `--ez car true` steuert die echte Car-UI. Echte `input tap` auf dem Handy vermeiden.
- **App-Log:** `scripts/adb.sh shell run-as app.glassdrive cat files/glassdrive.log`
- **adb:** Nur über `scripts/adb.sh`. USB-Seriennummer `00166152J000746`, `ADB_LIBUSB=1`. Der Server hängt oft, das Skript startet ihn neu und wiederholt den Befehl.
- **Google Android Auto (Gearhead)** ist deaktiviert. Läuft es parallel, kämpfen beide um den Dongle und die Sessions brechen ab. Umschalten mit `scripts/phone-setup.sh`, zurück mit `scripts/phone-restore.sh`.
- **Shizuku** läuft, GlassDrive hat „Allow all the time“. Nach einem Neustart des Handys muss Shizuku neu gestartet werden.
- **Signaturschlüssel** in `.signing/`, von git ignoriert. Er ist an Melos Allowlist gebunden. Ich soll ihn sichern.

## Melo (`~/claude/melo`, Fork `powl999/melo`)
- **Upstream-Merge:** `main` enthält den Merge mit Upstream v1.4.1. Die Fork-AutoLibrary (Gate, gemeinsame Queue, Jam) und Spotify Connect sind erhalten, dazu de/es/it/pt-Texte.
- **Release:** Der Release-Workflow baut den Phone-Flavor (`assemblePhoneRelease`). `gh` braucht immer `-R powl999/melo`.
- **Test-Build:** Testversion neben dem echten Melo mit `-PmeloTestApplicationId=in.melo.glassdrivetest`. Danach wieder deinstallieren.

## Arbeitsweise, die ich will
- Selbstständig durcharbeiten, ohne bei jedem Schritt zu fragen. Nicht bei kleinen Problemen stoppen. Effizient sein, nicht lange warten.
- Alles leicht umkehrbar halten. Keine anderen Handy-Einstellungen oder App-Daten anfassen, ohne zu fragen. Erlaubt sind Screenshots, Touch, adb-Installationen von GlassDrive/Melo und logcat.
- Kleine Commits, nach jedem getesteten Meilenstein pushen.
- Antworten auf Deutsch, kurz.
- Mods: Die Token-Saving-Mods sind installiert (`Jakercod/token-saving-mods`). Ich starte Claude mit `tokenless launch`.
