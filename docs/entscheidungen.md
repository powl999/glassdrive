# Entscheidungen (GlassDrive v2)

Jede Entscheidung mit Datum und Grund. Neueste unten.

## 15.12.2026 – Projekt und Aufbau

- **Weiter im bestehenden Repo** `~/claude/glassdrive` statt `~/projects/glassdrive`: Der Prototyp ist brauchbar (VirtualDisplay → H.264 → Touch lief am echten Dongle), Paul hat seine Projekte nach `~/claude/` verschoben. Neuer Branch `v2-direkt`, `main` bleibt der v1-Stand.
- **v1-Code im Branch entfernt** (AAP-Protokoll, Blitzer, Fremd-App-Displays über Shizuku, Ton-Mitschnitt): v2 hat eine andere Verbindung, Blitzer ist verboten, Fremd-Apps sind nicht Teil des Auftrags. Alles bleibt in `main` und der Historie. v1-Dokumente liegen unter `docs/v1/`.
- **Module**: `core/` (reines Kotlin, Unit-Tests am PC: Protokoll, Regeln, Mathe), `app/` (Android). Keine AndroidX-, Compose- oder Fremdbibliotheken in `app/`: kleine APK, volle Kontrolle über das Zeichnen auf dem virtuellen Display, wie NeoKit.
- **Gleiche Signatur wie v1** (`.signing/`), damit Melo GlassDrive weiter kennt und Updates über v1 installieren.
- **minSdk 31** am Handy (Pauls Handy hat API 37), Empfänger in NeoKit bleibt bei dessen minSdk 26.

## 15.12.2026 – Leitungsprotokoll

- **Eigenes, schlankes Protokoll** statt RTSP/WebRTC: Rahmen `[Typ u8][Länge u24]`, binär für Video/Touch/Tasten, Schlüssel=Wert-Text für Steuerung (keine JSON-Bibliothek nötig, im Log lesbar). Gleiche Datei in beiden Repos (`scripts/sync-wire.sh`), gleiche Prüfvektoren in beiden Testsuiten; die HMAC-Prüfvektoren sind unabhängig mit Python berechnet.
- **TCP** für den Bildstrom: im WLAN/Wi-Fi Direct sind Verluste selten und werden in Millisekunden neu gesendet. Gegen Stau: höchstens 3 Bilder in der Warteschlange, sonst werden alte Bilder verworfen, das nächste Schlüsselbild angefordert und die Bitrate um 30 % gesenkt (danach +300 kbit/s je 2 s ruhig).
- **Kopplung**: Das Radio erzeugt einmal einen 12-stelligen Code (≈59 bit, ohne verwechselbare Zeichen), zeigt ihn an, Paul tippt ihn einmal am Handy ein. Daraus werden Name und Passwort der Wi-Fi-Direct-Gruppe und der Schlüssel für die gegenseitige HMAC-Anmeldung jeder Sitzung abgeleitet. Kein Code geht über die Leitung.
- **Latenzmessung ohne gemeinsame Uhr**: Das Radio nummeriert jede Berührung; das Handy schreibt die Nummer in das erste Bild, das nach dem Neuzeichnen kodiert wurde; das Radio misst „Berührung gesendet → dieses Bild angezeigt“ auf seiner eigenen Uhr. Berührungen ohne sichtbare Reaktion (kein Neuzeichnen binnen 250 ms) zählen nicht.

## 15.12.2026 – Bild

- **H.264 Baseline**, CBR, keine B-Frames, Echtzeit-Priorität, Low-Latency wo der Encoder es kann, Schlüsselbild alle 2 s und auf Anforderung, SPS/PPS vor jedem Schlüsselbild, Wiederholung des letzten Bildes nach 100 ms Stillstand. Baseline wegen der breitesten Decoder-Unterstützung auf alten Radio-SoCs (MT8163).
- **Bildrate 30 fps** fest im Profil, das VirtualDisplay wird ab Android 14 auf 30 Hz gestellt (`setRequestedRefreshRate`), der Encoder verwirft alles darüber (`KEY_MAX_FPS_TO_ENCODER`).
- **Bitraten-Obergrenze** aus dem Radio-Profil (Standard 8 Mbit/s), Startwert 60 % davon.
- **Profil = Bildfläche der Radio-Seite in Pixeln** und die Dichte des Radios (mit Skalierung in %), gemeldet beim Verbindungsaufbau und bei jeder Größenänderung. So rendert das Handy genau die Pixel, die das Radio zeigt (kein Skalieren, kein Rand).
- **Private VirtualDisplay** (nicht PUBLIC) mit eigener Presentation: braucht keine Systemrechte; private Displays laufen laut v1-Befund weiter, wenn der Handy-Bildschirm ausgeht.

## 15.12.2026 – Test ohne Emulator

- Kein `/dev/kvm` auf dem PC → kein Emulator. Ersatz für „Emulator mit mehreren Profilen“: GlassDrive kann jede Radio-Größe/DPI offscreen auf dem Handy rendern und als PNG speichern (Profil-Prüfung in 12b/12g), und `scripts/gd_pc.py` spielt am PC wahlweise Handy oder Radio.

## 15.12.2026 – Design-System (12b)

- **Tokens in Kotlin (`core`)**, JSON daraus erzeugt und per Test synchron gehalten: Code ist die Quelle, weil die UI in Kotlin gebaut wird; die JSON-Datei ist für die Radio-App.
- **Klassische Views statt Compose**: kleinere APK, kein zusätzlicher Build-Aufwand offline, und auf einer Presentation (VirtualDisplay) ohne Activity einfacher. Die Bausteine sind dünn genug, dass ein späterer Umstieg möglich bleibt.
- **Glas ohne Echtzeit-Weichzeichner**: vorgerechneter weicher Hintergrund + halbtransparente Flächen. Echte Unschärfe (RenderEffect) nur für kurzzeitige Ebenen. Grund: ruhiges Bild = weniger Bitrate und Latenz; auf dem Radio sieht man den Unterschied nicht.
- **Schatten selbst gezeichnet** (nur außerhalb der Fläche), weil Systemschatten durch halbtransparente Flächen durchscheinen.
- **Inter** (OFL) als einzige Schrift, variabel 400–600, Latin-Subset 121 KB. **Lucide** (ISC) als Icon-Satz, per Skript in Vektoren mit einheitlichem Strich umgewandelt.
- **Akzent dunkel #4A78EC** statt helleren Blaus: weiße Schrift auf hellerem Blau hätte nur 2,8:1 Kontrast.
- **Musterbilder auf dem K30** gerendert (Handy offline, kein Emulator); der Offscreen-Renderer funktioniert auf jedem Gerät mit Android 12+.

## 15.12.2026 – Assistent (12f)

- **Assistent läuft am Handy, nicht am Radio:** Start per System-Intent (`ACTION_VOICE_COMMAND`, Rückfall `ACTION_ASSIST`) aus der GlassDrive-Oberfläche; Mikrofon ist das Handys, die Antwort läuft über den Handy-Ton (im Auto via A2DP zum Radio). Das Radio zeigt nur die Phase. Grund: kein eigenes Mikrofon/Kein Ton-Mitschnitt nötig, funktioniert wie gewohnt wie bei Android Auto.
- **BAL-Blocke gemessen und umgangen:** Hintergrund-Start war blockiert (`callingUidHasVisibleActivity: false`, weil die Auto-Oberfläche auf einem privaten VirtualDisplay hängt). Fix: „Über anderen Apps einblenden" (`SYSTEM_ALERT_WINDOW`) + 1×1-px-Overlay-Fenster vor dem Start → 0 BAL-Blockaden, HandsFree aktiv (gemessen am Nothing A059P). Paul freigibt die Erlaubnis einmal (PhoneSetup führt hin).
- **Phasen-Tracking per Polling, nicht per Callback:** Fokus-Callbacks traf am Nothing OS nie ein (System-Hardening „AudioHardening focus request … would be ignored"), der `AudioPlaybackCallback` feuert nur bei Änderungen (stille Sitzung = nichts). Verlässlich: `activeRecordingConfigurations` (Mikrofon aktiv → LISTENING) und `activePlaybackConfigurations` gegen die Start-Baseline (neuer Usage → SPEAKING), 400-ms-Poll; Fokus bleibt als Bonus eingebaut. „Denkt" ist vom Handy aus nicht einzeln sichtbar und läuft in LISTENING mit.
- **Ende der Sitzung:** nach 6 s Ruhe seit dem letzten Observablen oder 60 s nichts Observables; `launch()` setzt vorher sauber zurück (keine hängende Phase, Taste bleibt bedienbar).
- **Lenkradtaste:** NeoKit `KeyRouter` leitet `KeyAction.VOICE` (Defaults 231/219/84) nur dann ans Handy (`GdWire.KEY`, KEY_UP), solange GlassDrive streamt; sonst bleibt der alte Dongle-Weg. Das Handy reagiert auf KEY_UP (Vertrag).
- **Ducking:** eigener `GAIN_TRANSIENT_MAY_DUCK`-Antrag beim Start senkt laufende Musik während des Assistenten.

## 15.12.2026 – Reconnect-Fix und Token-Politur (12g)

- **Reconnect-Logik in StreamService korrigiert**: Der Backoff wurde nur zurückgesetzt, wenn die Verbindung > 30 s hielt — nach einem kurzen Radio-Restart stand das Handy also auf einem langen Backoff-Schlaf statt den neuen NSD-Namen sofort zu suchen. Jetzt wird der Backoff zurückgesetzt, wenn die Verbindung < 30 s hielt (kurzer Neustart → schnell wieder verbinden).
- **Beide Transports parallel probieren**: `openConn()` wähnte nur einen Transport (`effectiveTransport()` liefert einen Wert) — p2p und lan schlossen sich aus. Der K30 baute die p2p-Gruppe, das Handy suchte aber im LAN. Neue Methode `openConnBoth()`: USB zuerst (wenn verfügbar), dann LAN und P2P parallel mit threads; der erste, der antwortet, gewinnt. Timeout 25 s für alle Transports zusammen.
- **Hartcodierte Werte in Widgets.kt durch Tokens ersetzt**: `minimumHeight = ctx.dp(64)` → `Tokens.Touch.MIN`, Badge-Größen (22, 6, 11) → `Tokens.IconSize.S` und `Tokens.Space.XS`, Toggle-Breite (68) → `Tokens.IconSize.XL`. Regel: Farben/Abstände/Radii/Schriften nur aus Tokens/Theme, nie hartcodiert.

## 15.12.2026 – Teststand und Dongle-Endziel (Paul-Anweisung)

- Paul: Das K30-Tablet ersetzt während der Entwicklung das Radio als Headunit-Ersatz; am Ende läuft das System im Auto über den Carlinkit-Dongle (ESSGOO). Alle offenen 12g-Messungen laufen deshalb auf dem K30, bis Paul das echte RadioTests macht.
- Daraus für Tests: keine tablespezifischen Annahmen. Loopback-Messungen auf dem K30 sind eine **pessimistische Schranke** (das Gerät kodiert und dekodiert selbst, kein echtes Netz) — im Bericht als solches gekennzeichnet.
- Der Dongle ist der Grund für den Moduswechsel in NeoKit: GlassDrive und kabelloses Android Auto teilen sich das WLAN des Handys und laufen nie gleichzeitig (`GdModes` entscheidet; GlassDrive und der alte Dongle-Weg sind zwei Modi, keine simultane Pipeline). Im Auto wählt Paul den Modus; der Dongle-Weg bleibt darunter freigelassen.
- Hat der ESSGOO einen freien USB-Anschluss: USB-AOA ist die Alternative, die den Kanal-Konflikt umgeht (Empfänger-seitig bereits in NeoKit gebaut, 29a0bdc).

## 15.12.2026 – Reconnect-Fix verifiziert und gemessen (12g)

- **Gemessen auf dem K30 (Loopback = pessimistische Schranke, ein Gerät kodiert und dekodiert selbst):**
  - Reconnect nach Receiver-Neustart: **28 996 ms → 9 448 ms**. Vorher verbrannte ein
    fehlgeschlagener `openConnBoth()`-Lauf die volle 25-s-Deadline, obwohl alle Transports
    schon gescheitert waren; jetzt endet der Lauf bei ~100–300 ms (Früh-Aufbruch, sobald alle
    Probes geantwortet haben) und die Backoff-Leiter (1 s → 2 s → 4 s …) trifft den Radio,
    der ~2 s nach Neustart lauscht.
  - Kaltstart (Prozessstart → erstes Bild): **3 623 ms ab Prozessstart, 2 426 ms ab Empfänger**
    (vorher 5 963 ms, davon ~4,5 s Warten auf das Handy). Handshake→Erstbild ~1,6 s; das Ziel
    „< 1 s nach Verbindung“ aus `docs/transport.md` ist nah, aber nicht ganz erreicht —
    Encoder-Init und erster Keyframe dauern mit. Im echten Auto kommt das Handy schon laufend
    und probeiert: dann dauert der Anlauf nur noch einen Backoff-Schritt.
  - Touch→Bild: **Median 76 ms, p90 91 ms (n = 4)** — unter dem Ziel 120 ms. Die frühere
    „n = 0“ war ein Messfenster-Artefakt (Taps landeten auf der Menü-Seite, nicht auf dem Bild).
- **Offen:** „Ziehen“-Latenz wird nicht mitgetestet (`Ziehen – ms` leer in beiden Läufen) —
  Drag-Pfad bzw. Messung prüfen, sobald der echte Radio sitzt. Worst-Case bleibt: kommt der
  Radio mitten in einem langen Backoff-Schlaf (bis 30 s), wartet das Handy bis zum nächsten
  Probe — NSD-getriebenes Wiederverbinden wäre der nächste Schritt, erst wenn Paul es im Auto
  braucht.
