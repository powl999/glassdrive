# Transport (12a): Wie kommt das Bild aufs Radio?

Stand 15.12.2026. Gemessen mit dem Test-Tablet K30 (Android 15, 1280 × 800) als Radio, dem
PC und – ab Messung 5 – **Pauls Handy** (Nothing A059P, Android 17, Encoder
`c2.qti.avc.encoder`). Das ESSGOO-Radio ist hier nicht angeschlossen. Was noch offen ist, steht
unten unter „Offen“.

## Ziele

| Ziel | Wert |
|---|---|
| Touch → sichtbare Reaktion | Median < 120 ms |
| Bildrate | 25–30 fps stabil |
| Erstes Bild | schnell (Ziel < 1 s nach Verbindung) |
| Wiederverbinden | automatisch, mit Backoff |
| Wischen | kein Ruckeln |

## Wie gemessen wird

- Das Radio nummeriert jede Berührung. Das Handy merkt sich die neueste Nummer, wartet bis
  die Oberfläche danach neu gezeichnet hat, und schreibt die Nummer in das erste danach
  kodierte Bild. Das Radio misst „gesendet → dieses Bild angezeigt“ mit seiner eigenen Uhr.
  Keine gemeinsame Uhr nötig, Netz, Kodieren, Dekodieren und Anzeigen sind enthalten.
- Ziehen (Finger bewegt sich) wird getrennt gemessen. Eine neue Bewegung ersetzt nur eine
  noch nicht gezeichnete, sonst würde beim Ziehen nie quittiert (Fehler gefunden und
  behoben, Test in `LinkMathTest`).
- „Wischen: Lücke“ = Zeit zwischen zwei angezeigten Bildern, nur wenn sich der Finger vor
  beiden Bildern bewegt hat. Ruckler = Lücke > 70 ms.
- Die Werte stehen auf der Diagnose-Seite der Radio-App und alle 10 s im Log (`gd: stats:`).

Werkzeuge: `scripts/gd_pc.py` (PC als Handy oder Radio), `scripts/loopback-k30.sh`
(ganze Kette auf einem Gerät), `scripts/enc-probe.sh` (Encoder-Starts zählen).

## Messungen

| # | Aufbau | Bild | Touch→Bild Median / p90 | Ziehen | Wisch-Lücke p95, Ruckler | Erstes Bild |
|---|---|---|---|---|---|---|
| 1 | PC (ffmpeg x264) → USB-adb-Tunnel → K30 | 31 fps, 4 Mbit/s, Daueranimation | 74 / 130 ms (n=29) | 24 ms | 125 ms, 3 | 165 ms |
| 2 | **GlassDrive-App → 127.0.0.1 → NeoKit**, beides auf dem K30 | Testbild, 30 fps beim Bewegen | **68 / 82 ms** (n=36) | **53 ms** | **41 ms, 3** | 499 ms |
| 3 | PC → Router → Heim-WLAN → K30 (RSSI −67 dBm), 5 Mbit/s | 28 fps, Daueranimation | 107 / 173 ms (n=38) | 79 ms | 86 ms, 22 | 259 ms |
| 4 | wie 3, 3 Mbit/s | 30 fps | 141 / 206 ms (n=36) | 59 ms | 134 ms, 9 | 220 ms |
| 5 | **Handy** → Heim-WLAN (Handy 5 GHz, K30 2,4 GHz) → K30 | Testbild | 113 / 149 ms (n=37) | 74 ms | 79 ms, 6 | 987 ms |
| 6 | wie 5, mit WLAN-Sperre gegen Energiesparen | Testbild | **107 / 139 ms** (n=37) | 97 ms | 77 ms, 9 | **562 ms** |
| 7 | **Handy → Wi-Fi Direct → K30** (Handy zugleich im 5-GHz-Heim-WLAN) | Testbild | 1614 / 3218 ms (n=32) | 2378 ms | 209 ms, 27 | 1134 ms |

Dekodieren auf dem K30 (`c2.unisoc.avc.decoder`, Hardware): Median 11–25 ms.
Messung 2 ist die ehrlichste für die Software: echter GlassDrive-Encoder
(`c2.unisoc.avc.encoder`), echte Oberfläche, echter Empfänger. Das K30 macht dabei Handy-
und Radio-Arbeit gleichzeitig, auf zwei Geräten ist das eher schneller.

Verbindungsaufbau Handy → Radio (TCP + Anmeldung) über WLAN: 0,8 s. Wi-Fi Direct: Beitritt
zur Gruppe ohne Dialog in 2,6 s.

**Ergebnis:** Die Kette selbst erfüllt die Ziele mit Abstand (68 ms Median). Mit dem echten
Handy über den Heim-Router: 107 ms Median, also im Ziel. Das Netz
entscheidet: Über den Heim-Router (zwei Funkstrecken-Abschnitte, fremder Verkehr,
Energiesparen des Tablets) schwankt es stark (p90 bis 206 ms, Ruckler). Deshalb braucht
GlassDrive eine **direkte** Verbindung zwischen Handy und Radio.

## Die Wege im Vergleich

| Weg | Bewertung | Zustand |
|---|---|---|
| **(2) Wi-Fi Direct, Radio ist Gruppenleiter** | Direkte Funkstrecke, kein Router. Das Radio bildet die Gruppe mit Namen und Passwort aus dem Kopplungscode, das Handy tritt ohne Dialog bei. Belegt **nicht** das normale WLAN des Handys (eigene P2P-Schnittstelle). | Radio-Seite läuft auf dem K30 (Gruppe `DIRECT-GD-GlassDrive-ZHK3`, 2412 MHz, GO 192.168.49.1). Handy-Seite gebaut, **auf dem Handy ungetestet**. |
| **(3) USB-Kabel (AOA) mit eigener Kennung** | Am stabilsten, kleinste Latenz, lädt das Handy. Eigene Kennung „NeoKit / GlassDrive Radio“: Android Auto reagiert nur auf „Android / Android Auto“ und startet daher nicht. Braucht einen freien USB-Port am Radio (der Dongle belegt einen). | Beide Seiten gebaut (Radio: `GdUsb`, Handy: `AccessoryConn` + Zubehör-Filter). **Ungetestet** (kein Handy). |
| (1) Radio als WLAN-Hotspot | Gleiche Funkstrecke wie Wi-Fi Direct, aber das Handy muss sich mit seinem einzigen normalen WLAN verbinden: dann geht kein anderes WLAN (und kein kabelloses Android Auto über den Dongle). Hotspot am Radio braucht oft Systemrechte. | Nicht gebaut; Wi-Fi Direct ist in allem gleich gut oder besser. LAN-Modus (feste IP) bleibt als Notweg. |
| (4) Bluetooth | Zu langsam für Bild. Nur zum Aufwecken: Das Handy erkennt per CompanionDeviceManager, dass das Radio (bzw. das Auto-Bluetooth) da ist, und startet GlassDrive. | Dienst gebaut (`RadioPresenceService`), Kopplungsdialog folgt in 12c. |
| **(5) Carlinkit-Dongle (kabelloses Android Auto)** | Der Dongle am Radio macht das Handy-WLAN zum Auto-Netz: GlassDrive spricht dort direkt AAP (RFCOMM-Bootstrap → WLAN-Join → TLS → Dienste) und **ersetzt** Android Auto. Belegt das normale WLAN des Handys — Wi-Fi Direct/LAN sind dabei aus. Google AA muss aus sein (derselbe RFCOMM-Dienst). | Handy-Seite gebaut in 2.10.0 (`DongleService`, Schalter „Über Dongle verbinden"); **Paul prüft am echten Dongle** (Pre-Release). |
| Heim-WLAN / Handy-Hotspot | Nur zum Testen. Handy-Hotspot will Paul nicht. | LAN-Modus vorhanden. |

## Entscheidung

**Plan A bleibt: Bild vom Handy streamen.** Plan B (Oberfläche nativ auf dem Radio) ist
nicht nötig: Die Kette ist schnell genug, nur das Netz muss direkt sein.

- **Standard: Wi-Fi Direct** (Radio = Gruppenleiter). Kein Kabel, kein Router, Heim-WLAN
  und Dongle-WLAN des Handys bleiben frei.
- **Bevorzugt, wenn ein Kabel steckt: USB (AOA).** Im Modus „Automatisch" gilt
  USB > Wi-Fi Direct > LAN.
- Bluetooth nur zum Aufwecken.
- **Dongle-Modus (Pauls Endziel im Auto):** Schalter „Über Dongle verbinden" — dann läuft
  GlassDrive über den Carlinkit-Dongle statt über Wi-Fi Direct, und Google Android Auto
  ist aus (Guard per Shizuku). Details: `docs/entscheidungen.md` 17.12.2026 + Issue #34.

## GlassDrive und kabelloses Android Auto gleichzeitig?

Kabelloses Android Auto über den CPC200-Dongle belegt das **normale WLAN** des Handys
(Handy ist Client im Dongle-WLAN). Wi-Fi Direct läuft auf einer **zweiten, eigenen
Schnittstelle** (p2p). Die meisten aktuellen Handys können beides gleichzeitig
(„STA + P2P“), dann teilen sich beide Verbindungen den Funk; liegen sie auf verschiedenen
Kanälen, wechselt der Funkchip hin und her (mehr Latenz).

- **Technisch** können beide Verbindungen gleichzeitig bestehen; das Handy muss sich für
  GlassDrive nicht vom Dongle trennen. Das ist auf Pauls Handy noch zu bestätigen
  (`adb shell dumpsys wifi | grep -i concurren`).
- **Sinnvoll** ist immer nur ein Bild auf dem Radio. Die Radio-App hat deshalb einen
  Modus-Schalter (Android Auto ↔ GlassDrive). Im GlassDrive-Modus läuft der Dongle-Dienst
  nicht, im Android-Auto-Modus der GlassDrive-Empfänger nicht. Der Wechsel geht ohne
  Neuverbinden des Handy-WLANs.
- Mit USB-Kabel stellt sich die Frage nicht: Der Dongle bleibt am einen Port, das Handy am
  anderen.

## Wi-Fi Direct zuhause: Kanalwechsel

Messung 7 ist unbrauchbar langsam (Ping 1,6 s, Abbrüche). Ursache: Das Handy hängt gleichzeitig
im Heim-WLAN auf **5500 MHz** (Kanal 100, DFS), die Gruppe des Radios liegt auf 2412 MHz. Der
Funkchip des Handys muss ständig zwischen beiden Kanälen wechseln. Auf denselben Kanal lässt
sich die Gruppe nicht legen: Auf DFS-Kanälen darf kein Gruppenleiter senden (K30: „internal
error“ bei 5500 MHz).

Folgen:
- **Im Auto** hat das Handy normalerweise kein WLAN offen → kein Kanalwechsel. Dort muss
  Wi-Fi Direct neu gemessen werden (Paul, siehe „Offen“).
- **Gleichzeitig kabelloses Android Auto** (Handy im Dongle-WLAN) und GlassDrive über Wi-Fi
  Direct: derselbe Kanalwechsel, wenn Dongle-WLAN und Gruppe auf verschiedenen Kanälen liegen.
  Praktisch heißt das: **nicht gleichzeitig**. Der Modus-Schalter im Radio trennt das eine,
  bevor das andere startet.
- Ist das Handy im Auto doch in einem WLAN (Hotspot eines anderen Geräts), ist **USB** der
  sichere Weg.

## Funde unterwegs

1. **`setRequestedRefreshRate(30)` lässt das virtuelle Display auf dem K30 sporadisch
   verstummen** (jeder zweite Start lieferte kein einziges Bild, egal ob an Encoder oder
   ImageReader). Ohne diese Einstellung 8 von 8 Starts sofort. Jetzt aus; die 30-fps-Grenze
   setzt die Encoder-Eingabe (`KEY_MAX_FPS_TO_ENCODER`). Umschaltbar für Tests
   (`do=rr v=1`), auf dem Handy (Android 17) noch einmal prüfen.
2. **Erstbild-Wächter:** Ein ruhiger Bildschirm liefert dem Encoder genau ein Bild. Verpasst
   er es, bleibt er stumm, bis sich etwas bewegt. GlassDrive zeichnet deshalb nach, bis das
   erste Bild kodiert ist, und wechselt nach 2,4 s auf eine einfache Encoder-Konfiguration.
3. **Ruhebild:** Bei Stillstand wiederholt der Encoder das letzte Bild alle 100 ms (≈ 10 fps,
   ~400 kbit/s). Das hält den Empfänger frisch und kostet fast nichts.
4. **VPN auf dem Handy (Tailscale):** Unter einem nicht umgehbaren VPN verbietet Android,
   einen Socket an das WLAN zu binden (`EPERM`). GlassDrive fällt dann auf das normale Routing
   zurück; Tailscale ohne Exit-Node leitet das Heimnetz und die Wi-Fi-Direct-Adressen trotzdem
   übers WLAN. **Mit Exit-Node ohne „LAN-Zugriff erlauben“ wäre das Radio unerreichbar** → in
   Tailscale GlassDrive ausnehmen (Split-Tunneling) oder LAN-Zugriff erlauben.
5. **WLAN-Energiesparen:** GlassDrive und der Empfänger halten während des Streams eine
   WLAN-Sperre für niedrige Latenz (Messung 6 gegen 5: p90 −10 ms, erstes Bild schneller).
6. **Anmelde-Fehler im Empfänger behoben:** Das Radio schickte Berührungen schon vor Ende der
   Anmeldung („expected AUTH, got 20“). Jetzt erst nach der Anmeldung.
7. **Vendor-Logging auf dem K30:** Die K30-Firmware schreibt jeden angezeigten Text jeder App
   ins Systemlog (`chenhy`/`cyk`). Betrifft nur das Test-Tablet; für Benachrichtigungen auf
   einem solchen Gerät gilt: dort nie echte Nachrichten testen.

## Offen (braucht Handy und/oder Radio)

1. **Wi-Fi Direct im Auto** (Handy ohne anderes WLAN): Latenz und Stabilität. Zuhause nicht
   aussagekräftig (Kanalwechsel, siehe oben). Beitritt ohne Dialog: bestätigt.
2. **USB (AOA)** Handy ↔ K30 (K30 als USB-Host per OTG) und Handy ↔ Radio: startet Android
   Auto wirklich nicht? Wie oft fragt das Radio nach der USB-Erlaubnis?
3. Am **ESSGOO-Radio**: Wi-Fi Direct als Gruppenleiter möglich (Android-Version, Treiber)?
   Hardware-Decoder-Latenz, 5-GHz-Band für die Gruppe.
4. STA+P2P gleichzeitig: technisch möglich (bestätigt zuhause), aber mit Kanalwechsel zu langsam.
5. Zündung → erstes Bild (12g).
