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

## 16.12.2026 – Pauls Anforderung: Maps+Musik nebeneinander, Handy while GlassDrive läuft

- **Auftrag (Paul, 16.12.):** „maps und musik app neben einander und alles soll am handy
  nutzbar sein obwohl glass driv laeuft". Zwei Punkte: (1) Musik und Navigation/Maps gut
  erreichbar nebeneinander, (2) das Handy bleibt während des GlassDrive-Streamings voll
  bedienbar — auch wenn parallel Musik- und Karten-Apps offen sind.
- **Befund Phone-Nutzbarkeit — per Design gewährleistet, im Code verifiziert:**
  - `screen/DisplayHost.kt` legt einen **privaten** VirtualDisplay an
    (`PRESENTATION | OWN_CONTENT_ONLY`, **nicht PUBLIC**) mit eigener `Presentation`. Der
    Radio-Touch wird nur in dieses Virtual-Display-Fenster injiziert (`dispatchTouchEvent`
    auf `presentation.window.decorView`), nie in den Handy-Hauptbildschirm. Der Handy-Screen
    und seine Eingaben bleiben unangetastet; der private Display läuft auch weiter, wenn der
    Handy-Bildschirm ausgeht (v1-Befund, Android 17).
  - **Kein Audio-Focus-Diebstahl beim Streaming:** `grep audioFocus` findet nur `assist/Assist.kt`,
    und das nur mit `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` (duckt die Musik während des
    Assistenten, gibt sie danach frei). Der normale Stream-Pfad fordert keinen Focus an →
    Pauls Musik-App am Handy läuft ungestört weiter.
  - `media/MediaHub` liest fremde `MediaSession` **passiv** (`MediaSessionManager`); es sendet
    Kommandos nur, wenn Paul im Auto die controls tippt. Es blockiert keine App am Handy.
  - Einzige echte Ressourcen-Last am Handy ist der laufende H.264-Encoder (VirtualDisplay →
    MediaCodec). Sie darf die Phone-Usability nicht spürbar degradien — daher als Performance-
    Aufgabe unten geprüft/optimiert.
- **„Maps nebeneinander":** Die Startseite (`car/HomePage.kt`) ist bereits „NowPlayingCard
  (Musik) links, App-Raster rechts" — Musik und die Kacheln stehen side-by-side. Echte
  **Maps/Fremd-Apps auf dem VirtualDisplay** braucht Systemrechte (Shizuku/Wireless-Debugging)
  und ist laut AGENTS.md **nicht ohne ausdrückliche Ansage von Paul** zu bauen; der Nav-Weg ist
  die Android-Auto-Seite der Radio-App (Moduswechsel). Eine Live-Maps-Kachel wird deshalb **nicht**
  gebaut — nur dokumentiert. Wenn Paul eine echte Maps-Integration im Stream will, muss er sie
  ausdrücklich freigeben (siehe `docs/fremd-apps.md`).

## 16.12.2026 – „Ziehen"-Latenz-Lücke (Diagnose, vorbestehend, keine Regression)

- **Befund:** Die Empfänger-Statistik (`GdStats.summary()`) zeigt „Ziehen – ms" (leer), während
  „Touch→Bild" (Taps) Werte liefert (76–91 ms). Diese Lücke ist **vorbestehend** (im Handoff vor
  und nach dem Reconnect-Fix notiert) — keine von mir verursachte Regression.
- **Ursache (im Code gefunden):** Das Latency-Matching läuft phone-seitig über
  `core/link/AckTracker` (reines Kotlin). Ein Touch wird mit `touched(seq)` erfasst, der nächste
  Draw mit `drew()` gefixt, und der erste encodierte Frame danach trägt die seq als `ack`
  (`ackFor`). `touched()` ersetzt aber einen **ungedrawn**en Touch durch einen neueren (Kommentar
  Zeile 107: „a newer touch replaces an undrawn one"). Bei einem schnellen Swipe kommen viele
  `ACTION_MOVE` dichter als die Draws/Encode-Frames — Zwischen-MOVEs werden ersetzt, bevor sie
  gezeichnet/encodiert werden, also landen kaum MOVE-Acks beim Empfänger. Taps (DOWN→UP mit Draw
  dazwischen) werden dagegen sauber erfasst.
- **Bewertung:** Rein ein **Mess-/Diagnose-Limit**, kein Functional-Bug: Drags funktionieren (der
  Loopback-Swipe läuft fehlerfrei durch die ganze Pipeline, UI reagiert; `gaps`/`stutters` im
  Korridor). Die primäre Interaktions-Latenz (Taps) ist gesund und unter dem 120-ms-Ziel.
- **Fix-Perspektive (nicht jetzt):** Um Ziehen-Latenz zu messen, müsste das Ack-Matching für MOVE-
  Sequenzen entspannt werden (z. B. den letzten MOVE vor einem Draw nicht durch ältere ersetzen,
  oder ein eigener Move-Ack-Pfad) — und wäre erst am echten Radio verifizierbar (Loopback-Swipe-
  Timing reproduziert die echte Drag-Geschwindigkeit nicht). Bis dahin bleibt „Ziehen – ms" als
  bekanntes Diagnose-Limit dokumentiert. Kein Build-Change nötig.

## 16.12.2026 – Gründliche UI/Design/Performance-Review (Paul: „fix alles, bau alles AA-like, mach weiter")

**Auftrag:** exhaustive Review der Car-UI + Logik auf echte Bugs / AA-Lücken, dann bauen.

**Befund: die App ist healthy — kein einziger echter Bug.** Geprüft offscreen auf K30
(1280×800 @ 189 dpi, Effektstufe voll, beide Themes): Startseite (Hell+Dunkel), Musik,
Nachrichten, Notification-Banner. Dazu Code-Level: `core/` (GdWire / LinkMath / NotifyRules /
Tokens — alle getestet), `CarShell`, `CarState`, `Banner`, `Tiles`/`TileGrid`, `SquareBox`,
`NowPlayingCard`, `Assist`. Keine TODO/FIXME/Debt-Marker im Code. Build+Tests grün (Baseline).

Die Kandidaten, die ich dabei geprüft habe, sind **keine Bugs** (nicht gefixt — kein
Funktionsbug; erfundene Änderungen birgt Regression-Risiko und verstießen gegen die
Ponytail-Regel „kein ungenutzter Code"):
- **„Album-Art letterboxed":** `SquareBox` erzwingt bewusst ein quadratisches Cover (AA zeigt
  Covers quadratisch) und zentriert es in der Fläche; die Balken sind die Restfläche, kein
  Renderfehler. Die „schwarzen" Bereiche + „:08.32" sind **Inhalt des aktiven YouTube-Thumbnails**
  (echte Session — FakeMedia erzeugt ein farbiges Quadrat, das ist es nicht).
- **„−0:00" Restzeit:** aus `"−" + fmt(d-p)` bei `p==d` (Titel-Ende). Marginal, reine Cosmetik,
  kein Bug; bewusst nicht angefasst (kein klarer Vorteil).
- **Home-Grid „leere" letzte Zelle / Startseite ohne Seek:** Standard-Grid-Verhalten bzw.
  intentional (`NowPlayingCard`-Kommentar „Compact … tap opens the player"). `ProgressLine` hat
  `onSeek`; `MusicPage` nutzt es, die Startseite bewusst nicht (AA-konform: kompakt = kein Seek).
- **Assistent-Phase-Pill:** vollständig verdrahtet (`CarShell.assistPill` + `Assist.observe` +
  `updateAssistPill`, OFF blendet aus) — exakte AA-Parität (Active-State), keine Lücke.
- **TileGrid:** Spalten adaptiv, Zellen füllen die Reihe, `minCellDp=132`/`cellHeightDp=136` —
  weit über der 56-dp-Harten Regel.

**Entschluss:** Nichts wird gefixt, was nicht kaputt ist. Die nächsten Punkte (Backlog unten)
brauchen Pauls Ansage bzw. Hardware.

**Backlog – echte nächste Verbesserungen, priorisiert:**
1. **Live-Maps auf dem VirtualDisplay — ERLEDIGT 16.12 (v2.1.0).** Paul hat den Shizuku-Weg
   freigegeben („shizuku nutzen ist voll ok") → gebaut: `MapsHost`/`MapsView` (v1-Port, bewährter
   M6-Weg) + `MapsPage` (Rail-Button „Karte"). Google Maps läuft auf einem Shizuku-trustierten,
   shell-ownen VirtualDisplay und wird in den Car-Bild composited; Touch per `injectInputEvent`
   zurück. Die zwei libs (`dev.rikka.shizuku:api:13.1.5`, `org.lsposed.hiddenapibypass:6.1`) sind
   die bewusst freigegebene Ausnahme (im Offline-Cache → `--offline` bleibt grün). **Paul testet
   es am Handy + Radio** (Shizuku muss nach Handy-Reboot neu gestartet werden).
2. **Anruf-Screen (AA-Parität):** eingehend/ausgehend, Caller, Stummschaltung/Aufhängen. Echtes
   Feature, braucht Telephony-/Notification-Anbindung + Pauls Scope-Entscheidung. Nicht jetzt
   unbaut (über polish hinaus).
3. **Tastatur-Optik (12e „Offen"):** offscreen nicht gut darstellbar (kein `car:keyboard`-Shot);
   Code-Review fand keinen konkreten Befund. Braucht Pauls Blick am Radio.
4. **Hardware-Verifikationen (Paul / im Auto):** HEARTBEAT_MS bei statischem Bild (HU-Session
   halten), „Ziehen"-Latenz am echten Radio, ESSGOO-Realtests, Wi-Fi-Direct-im-Auto, USB-AOA.
5. **Test-Härtung der puren `core/`-Logik** (Edge-Cases: RateControl-Min-Cut, Samples-Wraparound/
   Perzentil-Ränder, Backoff-Clamp, NotifyRules-age-Grenzen) — Safety-Net, PC-machbar, kein
   User-Visible.

### 16.12.2026 – Entschluss: Maps via Shizuku in den Car-Bild (v2.1.0)

Paul hat den blockierten Punkt (Backlog #1) freigegeben und die Libs bewusst akzeptiert
(„shizuku nutzen ist voll ok", „geh mal und baue es ein … das muss ich dann selber testen").
Entschieden: den bewährten v1-Weg **portieren** statt neu erfinden — `MapsHost` (Shizuku-
trusted VirtualDisplay + Companion-Device + `injectInputEvent`-Touch) und `MapsView`
(SurfaceView-Pane, die den fremden Display-Inhalt in den einen Stream composited), als
`MapsPage` mit Rail-Button „Karte" (`gd_nav`). **Warum es fits:** v2 hat eine Ein-Stream-
Pipeline (`DisplayHost`→`VideoEncoder`→Radio); ein SurfaceView im CarShell-Baum wird vom
Encoder automatisch mitcompositet — genau wie v1 (M6). **Ausnahme der No-External-Libs-Regel**
nur hier, bewusst freigegeben; beide libs im Offline-Cache → `--offline` bleibt grün
(`androidx.annotation` auf 1.9.1 gepinnt, weil Shizuku 1.3.0 pinnt, das nicht cached ist).
**Grenze:** echtes Maps-Rendering ist hier nicht testbar (kein Auto; Shizuku-Grant interaktiv)
→ Paul testet am Handy+Radio. Ohne laufendes/freigegebenes Shizuku oder ohne Maps: ein Hint
mit Grant-Button, kein Crash. **Shizuku muss nach einem Handy-Reboot neu gestartet werden.**
Simultane Musik+Karte (wie die Netz-Referenz) ist ein möglicher Folgeschritt; der Kern
(echte Maps im Bild) ist damit delivert.

## 16.12.2026 – NSD-Auto-Discovery + der bewusst nicht gebaute Lock-Case (Paul: „teste alles … auto verbinden")

**NSD-Auto-Discovery gebaut.** Das Radio (NeoKit `GdService`) registriert `_glassdrive._tcp`
(Port 47800), das Handy lauscht aber nicht mit — für LAN musste die IP von Hand eingetragen
werden. Neu `link/NsdDiscovery.kt` (DNS-SD per `NsdManager`, echte Methode
`stopServiceDiscovery`), in `StreamService.openConnBoth()` als zusätzlicher Parallel-Probe,
wenn kein `lanHost` gesetzt ist + Kopplungscode vorhanden. **Warum:** Wi-Fi Direct (P2P)
versagt zuhause (DFS-Kanalwechsel, dokumentiert); LAN ist der zuverlässige Weg, braucht aber
die Radio-IP. NSD findet sie automatisch → „connect when active" ohne manuelle IP. Reuses den
bewährten `Lan.open`-Pfad (Netz-Binding), kein Wire-Format-Change. Best-effort: findet kein
Radio, läuft der USB/LAN/P2P-Race unverändert weiter (keine Regression). **Verifiziert auf K30:**
mDNS-Listener registriert + sauber gestoppt (logcat `Registering/Unregistering listener …
_glassdrive._tcp.local`); die echte Finding braucht einen Radio im echten Netzwerk (Pauls
Auto/Heim — der K30 „Radio" ist ein adb-Loopback, der nichts announcet). Test-Hook
`am broadcast … --es do nsd`.

**Der Lock-Case-Fix bewusst nicht gebaut** (Handy *gesperrt* während Streaming → Car-Bild evtl.
schwarz). Er würde das Car-Display zu einem shell-owned CDM-Gerät machen (wie MapsHost) und die
gesamte Car-UI von Shizuku abhängig. Da Paul Shizuku nach jedem Reboot manuell starten muss,
wäre die Car-UI dann nach jedem Reboot kaputt (nicht nur Maps) — eine Robustheits-Regression,
die „immer auto-starten" widerspricht. Es gibt keinen Non-Shell-Weg zu `ALWAYS_UNLOCKED`
(v1-Befund: braucht OWN_DISPLAY_GROUP + Shell-Recht). Doze-Persistenz (Bildschirm *aus*, nicht
gesperrt) arbeitet schon (`FLAG_NEVER_BLANK` + Wake-Lock). Der Lock-Case bleibt ein offenes
Risiko für Pauls Auto-Test; eine saubere Lösung (CDM-Pfad nur wenn Shizuku läuft, sonst Fallback
auf den aktuellen privaten Display) ist ein möglicher Folgeschritt — braucht aber echte Tests.


## 17.12.2026 – Aufbau wie Android Auto (Paul: „zwei Apps nebeneinander, Maps und z. B. Spotify, Media-Play-Card, aufgebaut wie AA")

Vorlage: Pauls AA-Foto (Coolwalk). **Entschieden:** Startseite = Karte als große Glaskarte,
rechts eine Seitenspalte mit Medien-Karte (Quelle, Cover, Titel, Fortschritt, ⏮ ⏯ ⏭) und
Nachrichten-Karte (neueste Nachricht, nur so viel wie `shownFor` erlaubt). Musik/Nachrichten
öffnen sich groß in einer Glaskarte, die Karte wandert in die Seitenspalte. App-Raster =
eigene Seite (`PAGE_APPS`), Knopf unten in der Leiste wie AA. **Warum eine Map-Instanz:** es
gibt nur ein Maps-Display; `CarShell.mapInto` hängt die `MapsView` um (surfaceDestroyed →
detach, surfaceChanged → attach + resize), so laufen nie zwei Attach-Vorgänge gegeneinander.
Unter 640 dp Inhaltsbreite keine Seitenspalte (wie AA auf kleinen Displays).
**Mitgefunden:** `ShizukuProvider` fehlte im Manifest → Shizuku galt seit v2.1.0 immer als
„aus“; nachgerüstet (`dev.rikka.shizuku:provider`, im Offline-Cache). Am Handy geprüft: Maps
läuft live im Auto-Bild.
**Paul (17.12.): „gib GlassDrive selber alle Rechte“** → per adb: Laufzeitrechte,
Overlay, Benachrichtigungszugriff, Akku-Whitelist, Shizuku-Server gestartet und GlassDrive in
`shizuku.json` freigegeben (Backup `/data/local/tmp/shizuku.json.bak`). Shizuku muss nach
Handy-Neustart neu gestartet werden.

**Nachtrag 17.12. (v2.4.0):** Paul: Nachrichten nicht dauernd auf der Startseite, „das eine Fenster reicht“; Medien-Karte „richtig gut“ und links/rechts einstellbar → Seitenspalte hat nur noch eine Karte (Start: große Medien-Karte, Musik/Nachrichten: Karte). Einstellung `mediaSide` (right|left), gilt für alle Seiten, wie die Fahrerseite bei AA.

## 17.12.2026 – Shizuku nach Handy-Neustart
Shizuku gibt seinen Binder nur Apps, deren uid nach dem Server startet; ein Zweitprozess reicht nicht (getestet).
Darum: Knopf „Shizuku verbinden“ startet GlassDrive einmal neu (exakter Alarm + killProcess), der Stream kommt mit Karte zurück.
Karte bei gesperrtem Handy über VirtualDevice verifiziert (Handy-Display bleibt aus).

## 17.12.2026 – Fremd-Apps im Auto (Ansage Paul)
- Paul will Spotify/Melo/WhatsApp im Auto: jede Handy-App läuft wie Maps auf eigenem Display (AppPage), neben der Karte oder Vollbild (Einstellung + Knopf).
- Musik-Karte antippen = Splitscreen: App links/rechts, Karte daneben (je 50 %).
- Raster, Nachrichten, Einstellungen, Apps schieben die Karte nur zur Seite (wie AA).
- App schließen / Stream-Ende geben das Display frei, sonst lässt sich die App am Handy nicht mehr öffnen (getestet).
- Blitzer-Apps zuerst ausgeschlossen, dann auf Pauls Ansage wieder erlaubt (Blitzer.de läuft auch nativ in Android Auto).
- KDE Connect (PC-Fernsteuerung) zählt nicht als Musikquelle.
- Wi-Fi-Direct-Gruppe wird verlassen, wenn WLAN gewinnt: Ping 91 → 33 ms, Ziehen 243 → 88 ms.

## 17.12.2026 – Navi-App, Telefon, Auto-Apps
- Navi-Apps (Maps, Blitzer.de, Waze, ...) öffnen sich nicht als App, sondern tauschen die Karte (Einstellung navApp).
- Raster zeigt nur Auto-Apps (Navi, Musik, Messenger, Telefon); „Alle Apps“ zeigt den Rest.
- Alle Seiten außer Start: Inhalt links, Karte rechts.
- Telefon: eigene Seite (Favoriten, Zuletzt, Tastenfeld nur im Stand), Anrufleiste mit Annehmen/Stumm/Auflegen; Gespräch läuft in der Telefon-App des Handys.
- Apps: schmale Kopfzeile statt Balken; Apps mit kleinerer Dichte (mind. ~400x800 dp, max 190 dpi), Navi 170/190 dpi.
- Leiste: bis zu 5 zuletzt genutzte Apps; Navi-Knopf verkleinert Vollbild-App; Musik öffnet die laufende App.
- Google Maps startet im Fahrmodus (google.navigation free=1): keine Handy-Oberfläche.
- Leiste: Navi, Telefon, Nachrichten fest; darunter laufende Musik-App + zuletzt genutzte Apps (so viele wie passen, max 5); Musik-Knopf entfällt.
- Einheitliche Dichte: Apps 150 dpi, Navi 160/170.
- Navi-Tausch: zweite Navi-App als Knopf unter dem Navi-Knopf; weggetauschte Navi-App läuft weiter (kein Watchdog-Neustart), Rücktausch < 1,5 s.
- Tipp auf den Navi-Knopf schließt eine App neben der Karte; Musik-App nicht mehr in der Leiste (dafür gibt es die Musik-Karte).
- Maps-Fahrmodus startet Maps nur bei entsperrtem Handy (geprüft 17.12.). Ersatz: Maps-Fläche 128 dp höher gerendert, die Handy-Leiste unten (Explore/Du/Beitragen) liegt unter dem Rand.
- Tastatur für Apps: Gboard erscheint auf den Auto-Displays nicht, rohe Tasten erreichen Textfelder nicht. Eigene Tastatur + Bedienungshilfe TypeService (ACTION_SET_TEXT + IME_ENTER), liest nichts mit. Paul schaltet sie in den Bedienungshilfen selbst ein.
- App am Handy öffnen: Shizuku-logcat-Wächter auf ActivityTaskManager START; Start durch Fremd-UID bei entsperrtem Handy gibt die App ans Handy zurück.
- Anrufleiste: PhoneStateListener stark referenziert (Telephony hält ihn nur schwach) + Status-Abfrage jede Sekunde.
- Musik startet mit dem Radio (letzte App, Medientaste PLAY / playFrom) und pausiert 6 s nach Verbindungsende (Medientaste PAUSE über AudioManager, weil die eigene Media-Verbindung dann schon zu ist). Nur nach echter Sitzung, Schalter in den Einstellungen.
- Navi-Knopf schließt jede offene App, auch im Vollbild (Paul 17.12.: Melo schloss nicht).
- Tastatur-Knopf auf der Karte nur bei Google Maps.
- Snapchat: „Snap“ oder „Chat“ wird angezeigt, auch wenn der Text ausgeblendet ist (NotifyRules.kind, nur die Art, nie Wörter).

## 17.12.2026 – Ton über die Verbindung
- Musik geht als PCM (48 kHz, Stereo, 20-ms-Stücke, Rahmen AUDIO=12) über den Link, statt über Bluetooth. Aufnahme per Playback-Capture; die Media-Projection erstellt Shizuku-Shell (MANAGE_MEDIA_PROJECTION) ohne Dialog, PROJECT_MEDIA-AppOp + FGS-Typ mediaProjection. Capture liegt vor der Lautstärke: Handy-Musik auf 0, Radio bekommt vollen Ton; Lautstärke wird danach (auch nach Absturz) zurückgesetzt. Radio meldet audio=1 im HELLO. Gemessen K30: 0 Underruns, ~240 ms Latenz. PCM statt AAC: einfacher, ~1,5 Mbit/s sind im WLAN kein Problem.

## 17.12.2026 – Seitenleiste, Wetter, Ton bleibt im Radio
- Seitenleiste: Nachrichten, Telefon, Navi (+ zweite Navi-App), dann zuletzt genutzte Apps (Paul). Uhr größer mit Datum und Wetter.
- Wetter: Ausnahme von „kein Cloud-Zugriff“ auf Pauls Wunsch. Open-Meteo, ohne Konto, nur auf 0,1° gerundete Position (~10 km), höchstens alle 30 min. Grober Standort wird per Shizuku freigegeben.
- Ton übers Handy: Handy bleibt bei Verbindungsabbruch 7 s stumm (MusicAuto pausiert nach 6 s), Lautstärketasten am Handy werden während des Streams auf 0 zurückgesetzt, Link-Ton startet vor dem Autoplay. Fällt die Aufnahme aus, kommt die Lautstärke sofort zurück.

## 17.12.2026 – Cover, Musikkarte wegklappen, Aussehen
- Cover: Melo gibt das Cover als Web-Adresse; MediaHub lädt jetzt auch http(s) (auf ~600 px verkleinert). Das ist das Bild, das die Musik-App selbst angibt, kein eigener Dienst.
- Navi-Knopf auf der Startseite klappt die Musikkarte weg (Karte volle Breite) und wieder her. Paul hatte die Karte für das noch offene Melo gehalten.
- Neu unter „Aussehen“: Akzentfarbe (6), Uhr groß/klein, Wetter und Datum an/aus, Musikkarte auf der Startseite an/aus.
- 2.9.3: Navi-Knopf klappt die Musikkarte doch nicht mehr weg (Paul: „die Music Card soll nicht verschwinden, nur eine Vollbild-App“). Er schließt nur offene Apps; eine weggeklappte Karte kommt damit zurück.
- 2.9.4: Seitenleiste kleiner (48/52/44 dp statt 64/56; bewusst unter der 56-dp-Regel, Paul: „Icons sehr groß“), dadurch 3–4 zuletzt genutzte Apps statt 1. Der zweite Navi-Knopf schließt eine offene App wie das X.
- 2.9.5: Maps wird nur noch zugeschnitten, solange die Handy-Leiste (Erkunden/Beitragen) da ist (über die Bedienungshilfe erkannt); Routenvorschau und Navigation zeigen Starten/Beenden. Tastaturknopf nach oben rechts. Musikkarte: Play/Pause über Medientasten (Melo 1.6 ignoriert transportControls.pause). Ton-Link: abgelaufene Media-Projection beim nächsten Start ersetzt („could not register audio policy“ → Musik lief am Handy). Sprachsuche nimmt während GlassDrive das Handy-Mikro (setPreferredDevicesForCapturePreset VOICE_RECOGNITION per Shizuku); Telefonate bleiben auf Bluetooth.
- 2.9.6: Navi-Knöpfe (beide) führen immer zurück zu Karte + Musikkarte und schließen alles: große App, App neben der Karte (kam vorher hinter einer großen App wieder hervor), Raster, Einstellungen, Nachrichten. Zurück-Knopf links in der App-Leiste. Raster vergisst den Buchstabenfilter beim Verlassen.
- 2.9.7: Assistent bekam kein Mikro: Android erlaubt nur eine Aufnahme gleichzeitig (AudioPolicyService allowCapture=0), die Musik-Aufnahme fürs WLAN blockierte ihn. Sie pausiert jetzt, solange ein Assistent läuft. Wahl Google/Gemini oder Claude (Einstellungen › Aussehen); Claude läuft neben der Karte, GlassDrive drückt per Bedienungshilfe seinen Sprachknopf (die „Start voice“-Verknüpfung ist nicht exportiert). Musikkarte: spielen zwei Apps dasselbe (Melo steuert Spotify), gewinnt die zuletzt sichtbare (UsageStats, GET_USAGE_STATS per Shizuku). Protokoll, wer Apps öffnet.
- 2.9.8: Mikro kurz = Google/Gemini, lang = Claude (Paul), Einstellung dafür entfernt. Google startet über VOICE_ASSIST der Google-App (nimmt auf); VOICE_COMMAND öffnete nur den alten Freisprech-Bildschirm, der ohne Zuhören schloss.
- 2.9.9: Navi-Knopf nochmal (nichts offen) = Zurück in der Navi-App. Nachrichten: „In App öffnen“ öffnet die App neben der Karte und schickt das Tipp-Ziel der Benachrichtigung auf deren Auto-Display (Chat selbst). Musikkarte: „zuletzt genutzt“ nur noch aus Bildschirm-Ereignissen (ACTIVITY_RESUMED/PAUSED) plus Öffnen in GlassDrive; Spotify meldet Medien-Interaktionen, wenn Melo es per Connect steuert, und gewann deshalb.

## 17.12.2026 – Dongle-Modus: GlassDrive läuft über den Carlinkit-Dongle
- Pauls ausdrückliche Entscheidung (17.12.: „Handy→Dongle→Radio, es soll Android Auto ersetzen") hebt das Portier-Vetop aus `handoff.md` auf („AAP nicht nach v2 porten ohne Pauls ausdrückliche Entscheidung"). Issue #34.
- Der Dongle-Weg ist eine **parallel zur PhoneSession** laufende Session, kein dritter `Conn`: Das Dongle-Gegenstelle spricht echtes AAP (RFCOMM-Bootstrap → WLAN-Join → TLS → Protokoll-Dienste), nicht GdWire. `protocol/` aus v1 1:1 als drittes Gradle-Modul zurück — gleiche Tests, Wire-Format unverändert.
- Video/Touch: v1-`CarDisplay` übernommen (am echten Dongle bewährt: Ack-Fenster nie überschreiten, 2-s-Keyframe, CBR, Heartbeat statt Dauer-Redraw), adaptiert an v2: direkte VirtualDisplay mit den DisplayHost-Flags + `Theme_GlassDrive_Car`, Inhalt = `CarUi.create` (Liquid-Glass-UI). Der GdWire-Weg behält `CarScreen`; beide laufen nie gleichzeitig.
- Ton: v1-`CarAudio` übernommen (Playback-Capture in den AAP-Media-Sink, 20-ms-Stücke, Dämpfung auf 3/4, Handy stumm während der Session, Lautstärke zurück nach Absturz). Die Projection nutzt die bewährte AudioCapture-Mechanik (PROJECT_MEDIA-AppOp + Reflexion, auf Pauls Android 17 ohne Dialog); der Dialog-Fallback bleibt für den Fall, dass Shizuku aus ist.
- Google AA muss aus sein (besitzt denselben RFCOMM-Dienst/UUID): `applyGoogleAa` schaltet Gearhead per Shizuku aus und an; ohne Shizuku sagt die Notification es Paul manuell (App erklärt, Paul handelt — wie beim Benachrichtigungszugriff).
- Gate: `StreamService.start()` leitet bei `dongleMode` auf `DongleService` um — alle AutoStart-Pfade (USB-Accessory, CDM-Präsenz, Boot) laufen damit automatisch in den Dongle-Modus. Grund: der WLAN-Join des Dongles belegt das normale Handy-WLAN; GdWire-Probes (P2P/NSD/LAN) würden dasselbe WLAN mit dem Dongle teilen und die Latenz vernichten (Messung 17.12.: ping 1,6 s).
- `Settings.transport` bleibt wie vorher wirkungslos (schreibt nur die UI) — der Dongle-Schalter ist ein eigener Boolean, weil „Verbinden" eine ja/nein-Frage ist.
- Reconnect-Schedule (`nextReconnectDelay`) als reine Dateifunktion, Test ohne Robolectric; der App-Modul bekommt damit sein erstes Test-Verzeichnis + junit (nur Test, nicht in der APK).
- DHU-Benchpfad (Port 5277) bleibt: PC als Kopfhörer ohne Dongle im Auto (`adb forward tcp:5277 tcp:5277` + `desktop-head-unit --adb=5277`).
- Bewusst offen: MediaHub-Autoplay wie v1 (`resumeAutoplay` gibt es in v2 nicht), Mikro/Assistent über den Dongle, RateControl für den AAP-Videostream (die v1-feste Bitrate ist bewährt).
- 2.10.0 (code 300): Dongle-Modus gebaut; Pre-Release, bis Paul es am echten Dongle geprüft hat.
- 2.10.1: Dongle-Modus verband sich im Auto nicht: `adapter.cancelDiscovery()` vor dem RFCOMM-Connect wirft ohne BLUETOOTH_SCAN eine SecurityException („AutoKit-7548: Need android.permission.BLUETOOTH_SCAN“), jeder Versuch brach ab. Jetzt optional (runCatching) und BLUETOOTH_SCAN (neverForLocation) deklariert.
- 2.10.2: Dongle-Modus hielt einen Wakelock dauerhaft, auch ohne Auto (Akku über Nacht). Jetzt nur noch ab RFCOMM-Verbindung bis Sitzungsende (max. 4 h je Sitzung). Geprüft: Update startet den Dongle-Modus von selbst (MY_PACKAGE_REPLACED), DHU-Port antwortet mit Version-Request; DHU selbst lehnt nicht von Google signierte Zertifikate ab (bekannt aus v1), daher Realtest nur am Dongle.
- 2.10.3 (18.12., Issue #35, Handy-Log + NeoKit-Diagnose ausgewertet): (1) Nach einem START_REQUEST beantwortete der Dongle die Info-Anfrage oft nie → 20 s Leerlauf und Neuversuch. Jetzt: nach 4 s nochmal fragen, danach mit den gespeicherten WLAN-Daten der letzten Sitzung weiter (Hotspot des Dongles ist fest; nur in App-Prefs, nie im Log). (2) TCP zum Dongle bis 6× mit 1,5 s Pause (ECONNREFUSED: Server noch nicht bereit). (3) „Shizuku verbinden“ startet die App neu und startete dabei direkt StreamService, der dann ums WLAN mit dem Dongle kämpfte → StreamService übergibt im Dongle-Modus an DongleService. (4) Debug-Befehl `logcopy` geht auch im Release (DUMP-geschützt), damit das App-Log per adb lesbar ist.
- 2.10.4 (18.12., PC als Radio: tools/pc/neokit_pc.py capture, Dongle am PC): (1) Sitzungen rissen nach ~20 s ab: zusätzlich zum Shell-Join lief eine WifiNetworkSpecifier-Anfrage, die Android mit einer ZWEITEN Station zum selben Dongle bediente (CMD_REQUEST_ADDITIONAL_CLIENT_MODE_MANAGER) → erste Verbindung flog raus. Mit Shizuku jetzt nur noch eine normale WLAN-Anfrage, die das per Shell verbundene Netz festhält (erkannt am Subnetz des Ziels bzw. fehlendem Internet). Plus `cmd wifi set-network-selection-config … -a 2` während der Sitzung, damit Android nicht zurück ins Heim-WLAN springt (danach `-a 0`). (2) Info-Anfrage-Wiederholung + gespeicherte WLAN-Daten jetzt auch nach Versions-Handshake. (3) Ton: erst PROJECT_MEDIA + mediaProjection-FGS, dann Projection (vorher Dialog am Handy). Ergebnis am PC: Bild nach 17 s, 3 min ohne Abriss, Karte (Blitzer.de) sichtbar, Ton ohne Dialog.
- 2.10.5: Musikkarte ohne Musik schlug jede App mit MediaBrowserService vor (Google-App, Telegram, WEBTOON) mit Play-Symbol. Jetzt MediaApps.suggested: zuletzt genutzt → Apps, die schon mal die aktive Session hatten (Settings.playedMedia) → Nutzung 14 Tage; Messenger/News/Bild-Kategorien und bekannte Nicht-Player raus (außer sie haben wirklich gespielt). Knöpfe mit App-Symbol, Auswahlliste in derselben Reihenfolge, Symbole 48 dp.
- 2.10.6 (Paul 18.12.: „appgrid button wie bei AA, Map fullscreen, nochmal drücken zeigt die Musikkarte“): Raster-Knopf auf der Startseite schaltet Karte Vollbild ↔ Karte + Musikkarte (eine App neben der Karte wird dabei geschlossen); im Raster zurück zur Karte; auf anderen Seiten öffnet er das Raster; lang drücken = immer alle Apps. Einmaliger Hinweis „lang drücken: alle Apps“. Am K30 (Loopback) geprüft.
- 2.10.7 (18.12., am Handy über Dongle→PC getestet, Taps per neokit_pc cmd-Datei): Raster-Knopf-Ablauf bestätigt (Vollbild → Musikkarte → lang: alle Apps → zurück). Systemmeldungen von Android selbst (Paket android/systemui/settings/networkstack/phone/bluetooth, z. B. „AutoKit-7548 has no internet access“) kommen nicht mehr als Banner. TikTok/Instagram nicht mehr als Musik-Vorschlag. neokit_pc: neue Befehle `hold x y ms` und `snap name`.
- 2.10.8 (Paul 18.12. im Auto: Dongle verbunden, aber Bild/Touch/Ton ~20 s verzögert): Handy-Seite ohne Stau (jedes Bild sofort vom Dongle bestätigt, ~44 fps). Der Dongle wird von NeoKit mit 60 fps geöffnet; GlassDrive wiederholte bei ruhigem Bild alle 1/60 s ein Bild → Dauerstrom, den die USB-Strecke Dongle→Radio (MT8163) nicht abnimmt; Bild und Ton teilen diese Strecke → beide stauen. Jetzt Encoder max. 30 fps (KEY_MAX_FPS_TO_ENCODER) und Wiederholung nur alle 200 ms. Am PC mit --fps 60 gemessen: ruhiges Bild ~7 statt ~44 fps. Realtest im Auto offen.
- 2.10.9 (schnellerer Start im Auto): (1) Bluetooth-Verbindung des Dongles (ACL_CONNECTED, Name enthält „auto“) weckt die Verbindungsschleife sofort statt nach dem Backoff. (2) Direkt nach RFCOMM wird das Dongle-WLAN mit den gespeicherten Daten schon beigetreten, während der Bootstrap läuft. (3) Schweigt der Dongle, wird nach 1,5 s statt 5 s nach WLAN-Daten gefragt; mit gespeicherten Daten 1,5 s statt 4 s Wartezeit. PC-Test (1)+(2): Bild 4,3 s nach Einstecken statt 17–20 s; (3) nur gebaut, nicht am Dongle getestet.
- 2.10.10: (1) WLAN-Schlüssel des Dongles stand bis 2.10.9 im App-Log (Shell-Zeile von `cmd wifi connect-network`): L filtert jetzt `wpa2 '…'` aus jeder Zeile und bereinigt alte Logdateien beim Start; logcopy-Kopien werden gelöscht. (2) Nach einer Sitzung wird das Dongle-WLAN vergessen (forget-network), sonst blieb das Handy ohne Internet daran hängen. (3) Dongle an, aber kein Radio: nach 3 abgelehnten TCP-Versuchen mit gespeicherten Daten 2 min keine Blind-Beitritte mehr (sonst springt das Handy alle 15 s ins Dongle-WLAN). Erst nach 3, weil der Dongle beim Auto-Start vor dem Radio bereit ist. PC-Test 3×: Bild 3,4–3,8 s nach Start, danach Handy wieder im Heim-WLAN.
- 2.10.11 (Paul 18.12. nach Fahrt: Ton stottert, Musik läuft nach Trennen weiter, Grid-Zyklus, Artefakte, Latenz). Gemessen am PC mit tools/pc/analyze.py (NeoKit-Repo): (1) Ton kam nur mit Faktor 0,877 an (8 s Stille in 65 s): Dongle erlaubt 1 unbestätigtes Audiopaket, wir verwarfen alles darüber hinaus. Jetzt werden wartende 20-ms-Stücke beim nächsten Ack zu einem Paket zusammengefasst (max 12, Puffer max 500 ms) → Faktor 1,002, 0 Aussetzer. (2) Trennen → Medientaste PAUSE vor dem Lautstärke-Wiederherstellen; Wiederverbinden < 90 s → PLAY. (3) Grid: Vollbild → Musikkarte → App-Raster → Vollbild (Paul). (4) Dongle öffnete einmal keinen Videokanal: Wächter trennt nach 8 s ohne Video. (5) TCP-Ablehnung: bis 45 s im Dongle-WLAN weiterversuchen (Radio bootet langsamer als Dongle), Abbruch sofort, wenn der Dongle per Bluetooth neu kommt (Neustart durch Radio-App); erst danach 2 min Pause für Blind-Beitritte. (6) Encoder KEY_PRIORITY 0, Touch per postAtFrontOfQueue. Tap→Bild am PC 110–210 ms. Artefakte: Handy-Strom fehlerfrei (ffmpeg), Ursache im Radio-Decoder → NeoKit 0.10.3.
- 2.10.12 (Paul: Framerate, Latenz, Musik läuft weiter). PC-Messung mit analyze.py: (1) Video-Ack dauert 12–24 ms (max 65–113). Dongle meldet max_unacked 1 ⇒ Stop-and-wait, ~32 fps bei Animation. Mit einem Bild extra im Flug (extraVideoWindow=1) und Encoder bis 60 fps: 60 fps bei Animation, 45 s ohne Drop, ffmpeg fehlerfrei. Bitrate bei >30 fps ×5/3. Override ohne Build: files/tune „win=N fps=M“. Risiko: Radio-Decoder (MT8163) bei 60 fps ungeprüft; NeoKit 0.10.3 fängt Überlast ab (Standbild bis Keyframe). (2) Erster Grid-Tap 450–560 ms: App-Raster wird jetzt 1,5 s nach Start vorgebaut, und shown() baut nur neu, wenn sich die Apps geändert haben ⇒ alle Taps 99–177 ms. (3) Musik: Pause über die Session der spielenden App (MediaHub) statt Medientaste (KDE Connect meldete sich als spielend); Sitzungsende sofort bei Verlust des Dongle-WLANs (Auto aus) und nach 5 s statt 15 s Funkstille. (4) Langsamer Start nach Leerlauf (52 s): 2-min-Sperre der gespeicherten WLAN-Daten wird aufgehoben, wenn der Dongle sich von selbst per Bluetooth meldet ⇒ 15 s.

## 19.12.2026 — 2.10.13: Ton zu leise, Verbindung scheitert mit Tailscale

- **Zu leise:** GlassDrive startete beim Aufbau alle Tonkanäle, auch Navi (ch5). Der Dongle meldet das
  dem Radio als `naviStart` ohne Stop → NeoKit duckte die Musik die ganze Fahrt auf 30 %. Jetzt startet
  nur Medien beim Aufbau, die anderen erst mit ihrem ersten Ton (wie Android Auto). Dazu entfällt die
  eigene Absenkung auf 3/4. NeoKit 0.10.4 duckt außerdem nur noch, solange wirklich Navi-Ton ankommt.
- **Verbindet nicht:** Mit aktivem Tailscale lehnt Android das Binden an das Dongle-WLAN ab (EPERM),
  jede Verbindung scheiterte (Log 19.12. 00:01–00:18). `VpnPause` pausiert Tailscale über dessen
  eigenen Intent `DISCONNECT_VPN`, solange das Auto verbunden ist, und schaltet es 2 min nach der
  letzten Sitzung wieder ein.
- **2.10.14 (19.12., am PC geprüft):** Tailscale an → GlassDrive pausiert es, Bild nach 6,1 s, nur
  `mediaStart`, kein `naviStart`. Tailscale geht 2 min nach dem ersten Sitzungsende wieder an
  (gemessen 00:36:31 → 00:38:31); gescheiterte Folgeversuche schieben das nicht mehr hinaus, nur eine
  echte Verbindung bricht es ab. EPERM mitten in den TCP-Versuchen (Tailscale verbindet neu) → erneut
  pausieren statt abbrechen. Befund: Spotify-Ton lässt sich nicht mitschneiden (stumm, Spotify
  sperrt Playback-Capture); Melo funktioniert.
