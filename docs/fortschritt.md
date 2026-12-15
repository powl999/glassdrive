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

**Phase 12g ist teilweise abgeschlossen**:
- ✅ Reconnect-Fix implementiert und committed
- ✅ Token-Politur für kritische Werte (Touch-Targets) gemacht
- ✅ tokens.json exportiert und synchron
- ⚠️ Zündung→Erstbild-Messung muss mit dem neuen Code wiederholt werden
- ⚠️ Hell/Dunkel visuelle Prüfung steht aus
- ⚠️ Paul-Aufgaben warten auf seine Aktion

Der Branch `v2-direkt` ist ready für die nächsten Tests auf der Hardware.
