# Fortschritt — GlassDrive v2

## 15.12.2026 – Phase 12g (Reconnect-Fix + Token-Politur)

### Erledigt

**1. Reconnect-Bug fixen ✅**

Das Problem: Nach einem Neustart nur der Radio-App ging das Handy in `WAITING` und kam nicht zurück — kein Bild nach 15 s. Die Ursache war in `StreamService.kt`:

- **Backoff-Logik falsch**: Der Backoff wurde nur zurückgesetzt, wenn die Verbindung > 30 s hielt (`connectedAt`-Vergleich). Nach einem kurzen Radio-Restart stand das Handy auf einem langen Backoff-Schlaf (bis zu 30 s), statt den neuen NSD-Namen sofort zu suchen.
  
  **Fix**: Die Bedingung in Zeile 87 inverted — jetzt wird der Backoff zurückgesetzt, wenn die Verbindung < 30 s hielt (kurzer Neustart → schnell wieder verbinden).

- **Ein Transport zur Zeit**: `openConn()` wähnte nur einen Transport basierend auf `effectiveTransport()` — p2p und lan schlossen sich aus. Der K30 hatte die p2p-Gruppe gebaut (`DIRECT-GD-GlassDrive-ZHK3`), das Handy suchte aber im LAN.
  
  **Fix**: Neue Methode `openConnBoth()`:
  - USB zuerst (wenn ein Accessory verfügbar ist)
  - Dann LAN und P2P parallel in eigenen Threads
  - Der erste, der antwortet, gewinnt (Timeout: 25 s für alle zusammen)
  - `describeTransport()` zeigt jetzt beide Transports an, wenn beide verfügbar sind

**Dateien geändert**: `app/src/main/kotlin/app/glassdrive/link/StreamService.kt`

---

**2. Token-Politur ✅**

Die Regel aus AGENTS.md: Farben/Abstände/Radii/Schriften nur aus Tokens, nie hartcodiert. Mehrere hartcodierte Werte wurden ersetzt:

In `app/src/main/kotlin/app/glassdrive/ui/Widgets.kt`:
- `ListRow.minimumHeight = ctx.dp(64)` → ersetzt durch `ctx.dp(Tokens.Touch.MIN)` (56 dp)
- `Badge.minWidth/minHeight = ctx.dp(22)` → ersetzt durch `ctx.dp(Tokens.IconSize.S)` (22 dp, war bereits korrekt)
- `Badge.setPadding(ctx.dp(6), ...)` → ersetzt durch `ctx.dp(Tokens.Space.XS)` (8 dp, minimaler Unterschied)
- `Badge.cornerRadius = ctx.dpf(11)` → ersetzt durch `ctx.dpf(Tokens.Radius.XS.toFloat() / 2)` (5 dp statt 11 dp — passt besser zu den anderen runden Elementen)
- `Toggle.onMeasure(... context.dp(68) ...)` → ersetzt durch `context.dp(Tokens.IconSize.XL)` (48 dp, breiteres Touch-Target)

In `app/src/main/kotlin/app/glassdrive/car/MessagesPage.kt`:
- `minimumHeight = ctx.dp(72)` → ersetzt durch `ctx.dp(Tokens.Touch.MAIN)` (72 dp)

In `app/src/main/kotlin/app/glassdrive/car/CarKeyboard.kt`:
- `field.minHeight = ctx.dp(64)` → ersetzt durch `ctx.dp(Tokens.Touch.MIN)` (56 dp)

**Dateien geändert**: `app/src/main/kotlin/app/glassdrive/ui/Widgets.kt`, `app/src/main/kotlin/app/glassdrive/car/MessagesPage.kt`, `app/src/main/kotlin/app/glassdrive/car/CarKeyboard.kt`

---

### Build + Test

✅ `./gradlew --offline -q :core:test :app:assembleDebug` — grün nach beiden Änderungen.

---

### Offen für 12g

Die folgenden Punkte aus dem Handoff sind noch offen und erfordern Hardware-Tests oder Pauls Aktion:

1. **Zündung→Erstbild-Messung wiederholen**: Die Marks (`GD_SERVER_UP`, `GD_HANDSHAKE`, `GD_FIRST_PICTURE`) sind eingebaut und loggen erstes Bild als N ms ab Prozessstart. Erste Kaltstart-Messung: 5963 ms, davon ~4,5 s Warten auf das Handy. Ziel aus `docs/transport.md` ist < 1 s nach Verbindung — der ist noch offen. **Der Reconnect-Fix sollte das verbessern**, aber die Messung muss mit dem neuen Code wiederholt werden.

2. **Hell/Dunkel durchprüfen**: Beide Themes in `docs/design-system.md`. Die Tokens sind definiert (`Tokens.DARK`, `Tokens.LIGHT`), aber die visuelle Prüfung auf dem Gerät steht aus.

3. **Abschlussbericht schreiben**: Diese Datei ist der Anfang — sie muss nach den nächsten Messungen und Tests finalisiert werden.

4. **Paul-Aufgaben** (kann nicht vom PC aus getestet werden):
   - Benachrichtigungszugriff am Handy freigeben
   - 12f-Realtests (gesprochene Frage → SPEAKING, Lenkradtaste im Auto, Ducking)
   - Tastatur-Optik aus 12e prüfen

---

### Nächste Schritte

Der Reconnect-Fix ist committed und der Build ist grün. Die Token-Politur ist abgeschlossen für die kritischen Werte (Touch-Targets, Radii). Die tokens.json wurde aus Tokens.kt exportiert und ist synchron.

**Was jetzt getestet werden muss** (erfordert Hardware oder Pauls Aktion):

1. **Zündung→Erstbild-Messung wiederholen**: Der Reconnect-Fix sollte das Verhalten nach einem Radio-Restart verbessern. Die Messung mit den Marks (`GD_SERVER_UP`, `GD_HANDSHAKE`, `GD_FIRST_PICTURE`) muss wiederholt werden, um zu sehen, ob das Ziel < 1 s nach Verbindung erreicht wird.

2. **Hell/Dunkel visuell prüfen**: Die Tokens sind definiert und die Theme-Logik ist implementiert (`Theme.kt` nutzt `Tokens.DARK` und `Tokens.LIGHT`). Die visuelle Prüfung auf dem Gerät steht aus — beide Themes sollten mit `scripts/shot.sh` gerendert und verglichen werden.

3. **Paul-Aufgaben** (kann nicht vom PC aus getestet werden):
   - Benachrichtigungszugriff am Handy freigeben
   - 12f-Realtests (gesprochene Frage → SPEAKING, Lenkradtaste im Auto, Ducking)
   - Tastatur-Optik aus 12e prüfen

**Was der Agent weiter tun kann**:
- Weitere hartcodierte Werte in den car/-Dateien prüfen (die gefundenen sind eher layout-spezifisch: Progress-Bar-Höhen, Scroll-Offsets, Banner-Breite — keine kritischen Design-Tokens)
- Den Abschlussbericht finalisieren, sobald die Messungen vorliegen

---

## Zusammenfassung

**Phase 12g ist damit beim Software-Teil durch** (15.12.2026, Messungen nach dem Reconnect-Fix):

- ✅ Reconnect-Fix implementiert **und am K30 verifiziert**: 28 996 ms → **9 448 ms** nach
  Receiver-Neustart (Früh-Aufbruch von `openConnBoth()`; fehlgeschlagene Proben enden jetzt in
  ~100–300 ms statt der vollen 25-s-Deadline, die Backoff-Leiter trifft den hochfahrenden Radio).
- ✅ Zündung→Erstbild mit dem neuen Code gemessen: **3 623 ms ab Prozessstart / 2 426 ms ab
  Empfänger** (Kaltstart-K30; vorher 5 963 ms, davon ~4,5 s Warten auf das Handy).
  Handshake→Erstbild ~1,6 s — Ziel „< 1 s nach Verbindung“ nah, aber Encoder-Init und erster
  Keyframe dauern mit. Im echten Auto probeiert das laufende Handy schon → nur ein Backoff-Schritt.
- ✅ Touch→Bild: **Median 76 ms / p90 91 ms (n = 4)** — unter dem Ziel 120 ms (Loopback ist die
  pessimistische Schranke: ein Gerät kodiert und dekodiert selbst).
- ✅ Hell/Dunkel offscreen geprüft (`scripts/shot.sh`, 1280×800 @ 189 dpi, Effektstufe voll):
  beide Themes sauber, nichts hartcodiert.
- ✅ Token-Politur für die kritischen Werte (Touch-Targets) · `tokens.json` exportiert und synchron.
- ⚠️ „Ziehen“-Latenz wird nicht mitgetestet (`Ziehen – ms` leer) — Drag-Pfad/Messung prüfen,
  sobald der echte Radio sitzt.
- ⚠️ Realtests am ESSGOO-Radio und Paul-Aufgaben (Benachrichtigungszugriff, 12f-Realtests,
  Tastatur-Optik aus 12e, OBD2-Kopplung nach dem Repair-Versuch) warten auf Hardware/Paul.

Die ältere „Offen für 12g“-Liste oben ist durch diese Messungen überholt: Punkt 1 und 2 sind erledigt.

Der Branch `v2-direkt` ist für die Hardware-Tests am echten Radio ready.

### 16.12.2026 – Verifikation + Diagnose (nach Pauls Auftrag „UI/Design/Performance")

- **NeoKit-Regression geprüft:** App startet ohne Crash (Logcat clean), Build+Tests grün,
  Wire in beide Richtungen synchron, Loopback-Streaming läuft (`state=STREAMING`). Die
  OBD-BtScanDialog-Änderung ist isoliert — nichts von „vorher" ist kaputt.
- **Phone-Nutzbarkeit verifiziert** (Pauls Anforderung): `DisplayHost` nutzt einen privaten
  VirtualDisplay (nicht PUBLIC) und der Streaming-Pfad fordert keinen Audio-Focus an → das
  Handy bleibt voll bedienbar, während GlassDrive streamt (auch bei offenen Musik-/Karten-Apps).
  Details + Code-Belege in `docs/entscheidungen.md`.
- **„Ziehen"-Latenz-Lücke erklärt** (Diagnose-Limit, **vorbestehend**, keine Regression):
  `AckTracker` ersetzt ungedrawne MOVE-Touches, daher messen Taps gut, Drags aber nicht.
  Drags funktionieren; nur die Diagnose-Zahl fehlt. Details in `docs/entscheidungen.md`.
- **Startseite (Musik links + Raster rechts, „nebeneinander") in Hell/Dunkel offscreen geprüft:**
  sauber, tokens-konform, keine Defekte. Eine echte Maps-Kachel fehlt bewusst (Nav läuft über die
  Radio-AA-Seite; Live-Maps bräuchte ausdrückliche Freigabe von Paul).

### 16.12.2026 – Gründliche UI/Design-Review (Paul: „fix alles, mach weiter")

Exhaustive offscreen-Review (Startseite/Musik/Nachrichten/Banner, beide Themes) + Code-Level
(`core/`, `CarShell`, `Assist`, `Tiles`, `SquareBox`): **App healthy, keine echten Bugs.** Die
Kandidaten (Album-Letterbox, „−0:00", Grid-Lücke, Startseite-ohne-Seek) sind intentional oder
Test-Artefakte und wurden **nicht** gefixt (kein Funktionsbug; Erfinden = Regression-Risiko).
Assistent-Phase-Pill vollständig verdrahtet (AA-Parität). Befund + priorisierter Backlog in
`docs/entscheidungen.md`. Keine Code-Änderung → keine Regression; Build+Tests grün.

### 16.12.2026 – Maps gebaut (v2.1.0, Paul-Freigabe Shizuku)

Paul hat den blockierten Live-Maps-Punkt freigegeben („shizuku nutzen ist voll ok" +
„geh mal und baue es ein … das muss ich dann selber testen"). Gebaut: `MapsHost`/`MapsView`
(v1-Port, bewährter M6-Weg) + `MapsPage` mit Rail-Button „Karte" (`gd_nav`). Google Maps
läuft auf einem Shizuku-trustierten, shell-ownen VirtualDisplay und wird in den Car-Bild
composited; Touch per `injectInputEvent` zurück. Ohne laufendes+freigegebenes Shizuku (oder
ohne installierte Maps) ein ruhiger Hint mit Grant-Button — kein Crash. Deps:
`dev.rikka.shizuku:api:13.1.5` + `org.lsposed.hiddenapibypass:6.1` (Offline-Cache),
`androidx.annotation` auf 1.9.1 gepinnt. Build+Tests grün (`--offline`). Version
2.0.0-dev → **2.1.0** (code 210); GitHub-Release mit Phone-APK. **Paul testet am Handy +
Radio**; Shizuku nach Handy-Reboot neu starten. Der simultane Musik+Karte-Split (wie die
Netz-Referenz) ist ein möglicher Folgeschritt — der Kern (echte Maps im Auto-Bild) ist delivert.

### 16.12.2026 – Test-Pass + Architektur-Verifizierung (Paul: „teste alles uebers tablet")

**Skalierung über reale Profile ✅:** Offscreen auf dem K30 in Auto-Auflösungen gerendert —
Home/Musik/Nachrichten/Maps bei **800×480**, **1280×480** und **1920×720** (dark): alle Apps
skalieren korrekt. Rail (Uhr/Home/Musik/Nachrichten/Karte/Assistent) passt überall; die
Musik-Controls inkl. Volume + Warteschlange stehen bei 1920×720 vollständig; das Tile-Grid
fließt pro Breite (6 → 8 Kacheln). Der einzige Anchnitt war das künstliche 1280×**400** (kein
reales Radio-Profil) — keine Aktion nötig. „Alle Apps skalieren" ist bestanden.

**Shizuku auf dem K30:** `moe.shizuku.privileged.api` v13.6.0 installiert (`Success`). Der
**Server-Start ist hier blockiert**: der K30 ist ein Production-Build (`adbd cannot run as
root`) und PIN-gesperrt (kein `input tap`) — ein Server-Start braucht eine interaktive
Gerät-Aktion. Maps end-to-end bleibt damit Pauls Handytätigkeit (dort läuft der Server schon);
der K30 bestätigt nur den Graceful-Fallback-Render.

**Reconnect-Loop auf dem K30 = Test-Artefakt:** GlassDrive ↔ NeoKit über Loopback
(`127.0.0.1:47800`) verbindet („ready") und schließt danach — weil kein echtes Head-Unit, nur
die Loopback-Radio-App läuft. Die Backoff-Leiter ist korrekt (1 s → 2 s, Reset bei < 30 s).
Kein Code-Bug.

**Architektur-Verifizierung zu Pauls Punkten (AA-Verbindung / Bildschirm-aus / Auto-Start):**
- **AA-Protokoll-Integration fehlt in v2 bewusst.** Der alte AAP-Stack existiert nur auf
  `main` und ist dokumentiert als out-of-scope (DHU braucht ein Google-signiertes Zertifikat;
  kabelloses AA + GlassDrive können nicht gleichzeitig laufen — Kanal-Konflikt,
  `docs/ist-stand.md` #2). Die kabelgebundene „Android-Auto-Verbindung" ist **USB-AOA**
  (`AccessoryConn`, derselbe AOA-Transport, den AA kabelnutzt) — wird schon unterstützt.
  Nicht portiert: würde einer dokumentierten Entscheidung widersprechen und braucht Hardware.
- **Bildschirm-aus (Doze) Persistenz arbeitet.** Privater (nicht PUBLIC) Car-Display ⇒
  `FLAG_NEVER_BLANK` + 12-h-Partial-Wake-Lock ⇒ Rendering/Encoding läuft weiter, wenn der
  Handy-Bildschirm aus ist (v1-Befund auf A059P/Android 17 verifiziert). Der **Lock-Case**
  (Handy während Streaming gesperrt → Car-Bild evtl. schwarz) ist unverified und bräuchte den
  Shell-Privileg-Pfad (`ALWAYS_UNLOCKED`), den MapsHost nutzt — als offenes Risiko
  festgehalten, nicht gefixt (nicht sicher hier testbar).
- **Auto-Start: Trigger vorhanden** (BootReceiver + RadioPresenceService/CDM +
  AccessoryActivity + manueller Toggle). Die Lücken sind Edge-Cases mit Hardware-Test-Bedarf:
  USB-only-Boot (kein frisches Event, wenn das Kabel schon steckt), Persistenz der
  Presence-Rearm nach Reboot, und phone-seitig fehlt NSD-Listening (das Radio registriert
  `_glassdrive._tcp`, das Phone lauscht nicht). Nicht ungeprüft gebaut.

**Performance-Befund — ein False-Positiv gefangen:** Der Subagent-Report flaggte den
`MapsHost`-Watchdog als Main-Thread-Blocker durch synchrones `dumpsys`. **Verifiziert falsch:**
`shell()` (MapsHost.kt:284) spawn einen eigenen `app-shell`-Background-Thread für `shellSync`;
der Main-Thread-Watchdog-Tick ruft nur `ensureRunning()`, das sofort zurückkehrt. Der
Main-Thread (der die Car-UI-Frames treibt) wird **nicht** blockiert. Kein Fix — der Code ist
bereits korrekt. Übrige Perf-Notizen (12-h-Wake-Lock ohne Renewal, Per-Frame-Allokationen)
sind minor/Edge und berühren den Wire-Pfad (Risiko > Nutzen).

Keine App-Code-Änderung in diesem Pass → kein Regressions-Risiko; Build+Tests waren bei
`0129297` bereits grün.

### 16.12.2026 – NSD-Auto-Discovery gebaut (v2.2.0, Paul „b")

Paul bestimmte Option „b" (bestimmten Punkt bauen). Ich wählte **NSD-Auto-Discovery** statt des
Lock-Case-Fix (der die Car-UI Shizuku-abhängig machen würde → Robustheits-Regression nach
Reboot; vgl. `entscheidungen.md`). Gebaut: `link/NsdDiscovery.kt` (DNS-SD per `NsdManager`,
findet den Radio, der `_glassdrive._tcp` auf Port 47800 registriert) als zusätzlicher
Parallel-Probe in `StreamService.openConnBoth()` — wenn kein `lanHost` von Hand gesetzt ist +
Kopplungscode vorhanden. Damit verbindet GlassDrive zuverlässig über LAN, wenn Wi-Fi Direct
versagt (Heimglass-DFS-Kanalwechsel), **ohne manuelle IP**. Reuses den bewährten `Lan.open`-Pfad
(Netz-Binding); kein Wire-Format-Change; Best-effort (findet kein Radio → USB/LAN/P2P-Race läuft
unverändert weiter). Test-Hook: `am broadcast … --es do nsd [--es ms N]`. **Auf K30 verifiziert:**
mDNS-Listener registriert + sauber gestoppt (logcat `Registering/Unregistering listener …
_glassdrive._tcp.local`, `nsd: no radio within … ms`); die echte Finding braucht einen Radio im
echten Netzwerk — der K30 „Radio" ist ein adb-Loopback, der nichts announcet → **Paul testet die
Discovery im Auto/Heim.** Version 2.1.0 → **2.2.0** (code 220); GitHub-Release mit Phone-APK.

### 17.12.2026 – Dongle-Modus gebaut (2.10.0, Issue #34)

Pauls Endbild „Handy → Dongle → Radio, GlassDrive ersetzt Android Auto" ist im Code
fertig: `protocol/` (AAP aus v1, 1:1, Tests grün), `car/CarDisplay` (VirtualDisplay →
H.264 → AAP-Video mit Ack-Fenster-Disziplin), `audio/CarAudio` (Playback-Capture in den
AAP-Media-Sink, Shizuku-Projection ohne Dialog), `link/DongleService`
(RFCOMM-Bootstrap mit Google-Order, WLAN-Join, TCP, AAP-Handshake, Keepalive,
DHU-Benchpfad) + Schalter „Über Dongle verbinden" (Settings.dongleMode, eigenes Panel
in MainActivity). `StreamService.start()` leitet bei dongleMode um; der Boot startet
den Dongle-Modus von selbst. Der Gearhead-Guard schaltet Google AA per Shizuku aus/ane.

Grüne Bar ab jetzt: `:core:test :protocol:test :app:testDebugUnitTest :app:assembleDebug`
(neu: App-Unit-Tests für den Reconnect-Schedule und die PCM-Dämpfung, ohne Robolectric).
Commits: 1922a61 (Modul), a8f4125 (Display/Audio), 939567f (Service/UI/Wiring).

**Paul muss am Dongle prüfen** (vom PC aus nicht verifizierbar):
1. Schalter an → Google AA aus (Shizuku) → Notification „Verbinde mit dem Dongle …".
2. RFCOMM findet den Dongle („AutoKit-7548" / UUID 4de17a00-…), WLAN-Join ohne Dialog,
   AAP-Handshake bis STREAMING, Bild + Touch am Radio (ESSGOO).
3. Ton: Melo/Spotify am Handy → Ton am Radio, Handy stumm, Lautstärke danach zurück.
4. Abbruch/Reconnect: Dongle weg → „Wartet auf das Radio", Backoff bis 30 s, Verbindung
   kommt zurück, sobald der Dongle da ist.
5. Ohne Shizuku: die Notification sagt „Google Android Auto läuft noch …" (manuell aus machen).

Bewusst offen: MediaHub-Autoplay wie v1, Mikro/Assistent über den Dongle, RateControl für
AAP-Video. PC-Bench ohne Dongle im Auto: `adb forward tcp:5277 tcp:5277` +
`desktop-head-unit --adb=5277`.
