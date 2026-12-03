# Übergabe für eine neue Session (Stand 2026-12-03)

Kopiere alles ab der nächsten Zeile als ersten Prompt in die neue Session.

---

Wir arbeiten an **GlassDrive**, meinem privaten Ersatz für Android Auto (nur für mich).

**Zuerst lesen:** `~/claude/glassdrive/README.md`, alle Dateien in `~/claude/glassdrive/docs/` und deine Memory-Datei `glassdrive.md`. Hinweis: README und manche Docs sind älter als dieser Stand; bei Widersprüchen gilt diese Übergabe.

## Kontext
- **Kette im Auto:** ELGOO-Android-Headunit mit AutoKit (Carlinkit) ⇄ USB ⇄ Carlinkit-Dongle (intern „AutoBox / OpenAuto Autoapp“, BT/WLAN `AutoKit-7548`) ⇄ kabelloses Android Auto ⇄ mein Handy (Nothing Phone 3a Pro, Android 17).
- **Was GlassDrive tut:** GlassDrive (`app.glassdrive`) spricht selbst AAP mit dem Dongle (RFCOMM-Bootstrap, WLAN, TCP, TLS mit eigenem Zertifikat) und streamt seine eigene Glass-Oberfläche als H.264. Touch, Sensoren und Audio laufen über das Protokoll.
- **Repo:** privat, `github.com/powl999/glassdrive`. Ein Branch pro Meilenstein/Thema, `main` = letzter getesteter Stand (`m8-audio`). Nicht direkt auf `main` arbeiten: neuer Branch, nach Test pushen.
- **Struktur:** `protocol/` (reines Kotlin, Unit-Tests), `app/` mit `link/` (Verbindung), `car/` (Oberfläche), `notify/`, `blitzer/`, `apps/` (Car-App-Host und Launcher), `maps/` (App-Displays via Shizuku), `audio/`; dazu `scripts/`, `docs/` und `.scratch/` (git-ignoriert).
- **Betrieb:** Google AA ist deaktiviert und bleibt deaktiviert (es konkurriert um den Dongle). Auf GlassDrive umschalten mit `scripts/phone-setup.sh`, rückgängig mit `scripts/phone-restore.sh`. Shizuku muss laufen; das App-Op `PROJECT_MEDIA` ist gesetzt.
- **Testmittel:** `./gradlew :protocol:test`, `scripts/preview-shot.sh` (UI ohne Auto; Extras `screen`, `inject`, `voice`, `gps`, `tap`, `--ez car true`), `scripts/carlink_host.py` (Dongle am PC), `scripts/deploy.sh`. Für adb immer `scripts/adb.sh` nutzen (`ADB_LIBUSB=1`, SDK-adb; der Server hängt oft). Kein rohes `input tap` aufs Handy (landete schon in den Einstellungen) — stattdessen `--es tap x,y` injizieren. Der Signing-Key in `.signing/` ist git-ignoriert: nicht verlieren.

## Stand (2026-12-03, alles gepusht)
- **M0–M3 + Einstellungen:** Verbindung, Video, Touch, Glass-UI mit Leiste und Home-Grid, Split-Layout (Maps groß, Musik/Nachrichten/Blitzer an der Seite), Mitteilungszentrale, Nachrichten mit Schnellantworten, Diktieren und Vorlesen, 8-Sekunden-Banner, deutsche Sprachbefehle, Blitzer aus OSM (Deutschland offline, Aktualisierung alle 14 Tage).
- **M5 Melo:** Melo läuft über die Car App Library im eigenen Auto-Layout. Mein Melo-Fork ist auf Upstream v1.4.1 gemergt, als Release v1.4.1 auf dem Handy installiert und akzeptiert GlassDrive.
- **M6 Maps:** Google Maps läuft über Shizuku auf einem eigenen virtuellen Display im Split-Layout, mit Touch-Injektion und Navigation per Sprache.
- **M7 Apps:** App-Launcher mit runden Icons im Android-Auto-Stil. Melo und Blitzer.de zeigen ihr echtes Auto-Layout. Spotify, YouTube Music und WhatsApp lehnen jeden Host außer Googles AA ab (Signaturprüfung, auch Shizuku hilft nicht); sie laufen deshalb als echte App im Querformat auf einem Auto-Display.
- **M8 Audio:** Medien-Ton wird per AudioPlaybackCapture mitgeschnitten (Zustimmung über das Shizuku-App-Op `PROJECT_MEDIA`) und als PCM zum Dongle geschickt; getestet mit einem 440-Hz-Ton. Der Handy-Lautsprecher wird während der Session stummgeschaltet und danach wiederhergestellt. Die Wiederherstellung war fehlerhaft, ist gefixt, aber noch nicht in einer vollen Session nachgetestet.

## Aufgaben für diese Session
Der Design-Durchgang (Punkt 8) kommt erst nach den funktionalen Änderungen.

1. **Touch-Injektion reparieren:** Die Touch-Eingaben kommen bei den Apps auf dem Auto-Display (v. a. Spotify und YouTube Music) nicht an. Ursache in `IInputManager.injectInputEvent`, Display-ID und Koordinaten-Abbildung suchen. Erfolgskriterium: ein Tap auf einen App-Button löst nachweislich die Aktion aus.
2. **Spotify/YouTube Music größer:** Diese Apps zeigen ihr echtes Querformat-Layout auf dem Auto-Display; die Bedienelemente sind zu klein. Layout/Skalierung so ändern, dass die Tasten wirklich touch-freundlich sind (ca. 48 dp oder größer), nicht nur optisch vergrößern.
3. **WhatsApp und Microsoft Teams:** Starten öffnet sie aktuell nur auf dem Handy. Sie sollen wie Spotify/YouTube Music im Auto-Display erscheinen. Erfolgskriterium: WhatsApp- und Teams-UI im Auto, nicht auf dem Handy.
4. **Mehrere Apps gleichzeitig:** Apps sollen sich öffnen können, ohne dass Maps sich schließt. Maps und die neue App sollen sich danach im Layout gegenseitig platzieren und resizen; die Navigation darf nicht unterbrochen werden.
5. **Start-Screen:** Die Maps-Ansicht soll austauschbar sein, z. B. gegen Blitzer.de als große Ansicht; der Media-Player kommt auf die linke Seite. *(Ich lese „fhrer seite links“ als „für die Seite links“ — falls das gemeinte Layout anders ist, kurz nachfragen, sonst direkt umsetzen.)*
6. **Mitteilungszentrale:** Sie soll nicht immer fest Platz wegnehmen, sondern über eine Taste als Slide-in eingeblendet und wieder geschlossen werden.
7. **Telefonier-Ansicht:** Eine Ansicht für Telefonate im Auto ergänzen (eingehender Anruf, aktiver Anruf, grundlegende Aktionen wie Annehmen/Ablehnen/Auflegen; weitere sinnvolle Aktionen nur, wenn sie im bestehenden Code/Protokoll sauber passen). Erfolgskriterium: Telefonate sind im Auto sichtbar und bedienbar, ohne aufs Handy greifen zu müssen.
8. **Design-Überarbeitung:** Die gesamte Oberfläche nochmal durchgehen — Liquid-Glass-Stil, Lesbarkeit im Auto, konsistente Abstände und Tastengrößen —, nachdem 1–7 sitzen.

## Arbeitsweise
- Autonom arbeiten, keine Zwischenfragen wegen Kleinigkeiten, alles leicht rückbaubar halten, effizient vorgehen.
- UI-Änderungen zuerst per `scripts/preview-shot.sh` prüfen, dann deployen und auf dem Gerät bzw. Bench testen; wenn möglich eine echte Session im Auto.
- Die Lautsprecher-Wiederherstellung aus M8 in einer vollen Session mitprüfen, falls ohnehin eine Session läuft.
- Am Ende: Branch pushen, `README.md` und betroffene `docs/`-Dateien aktualisieren (M6/M8 sind dort teils veraltet) und `glassdrive.md` fortschreiben. Kurz berichten: was geändert, was getestet, was noch offen ist.
