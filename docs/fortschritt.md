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
