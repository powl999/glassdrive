# GlassDrive

Pauls eigener Android-Auto-Ersatz: eine Phone-App mit Liquid-Glass-Car-UI. Private Nutzung.

Zwei Wege ins Auto, beide gebaut:

- **Standard:** Das Handy rendert das Liquid-Glass-Car-Bild und streamt es als H.264 über
  GdWire (Wi-Fi Direct, USB oder LAN) an die Radio-App **NeoKit**. Branch `v2-direkt` ist
  die aktuelle App; der Stand steht in `docs/fortschritt.md`.
- **Dongle-Modus** (seit 2.10.0, Issue #34): Das Handy spricht kabelloses Android Auto (AAP)
  mit dem Carlinkit-Dongle im Auto — Handy → Dongle → Radio — und ersetzt Googles Projection.
  Der Dongle zeigt den eigenen GlassDrive-Car-Bildschirm; Touch kommt aus dem Auto zurück.
  Schalter: „Über Dongle verbinden" (Google Android Auto muss dann aus sein; die App schaltet
  es per Shizuku aus, falls verfügbar).

## Installieren

GitHub-Releases mit signierter APK (gleicher Key für Debug und Release, Updates installieren
einander): https://github.com/powl999/glassdrive/releases. Der Signing-Key liegt in `.signing/`
(git-ignored) — Sicherung machen.

## Layout

- `protocol/`: reines Kotlin für AAP und Wireless-Bootstrap, mit Unit-Tests
  (`./gradlew :protocol:test`) — seit 2.10.0 wieder in `v2-direkt`, für den Dongle-Modus.
- `core/`: reines Kotlin für das Wire-Protokoll (`GdWire.kt` — dieselbe Datei in beiden
  Repos, Sync mit `scripts/sync-wire.sh`), Design-Tokens und Link-Mathematik, am PC testbar.
- `app/`: die Android-App — `link/` (StreamService für den NeoKit-Link, DongleService für
  den Dongle/AAP-Weg, Transporte), `screen/` (VirtualDisplay + H.264-Encoder), `car/` (Car-UI,
  CarDisplay für den Dongle-Weg), `audio/` (Musik-Aufnahme für beide Wege), `ui/` (Glass-Widgets),
  `media/`, `notify/`, `phone/` (Setup-Seite), `maps/`, `debug/`, `util/`.

## Testen ohne Auto

- Das Test-Tablet K30 spielt „Radio" per adb-Loopback: `scripts/loopback-k30.sh`;
  PC-Prüfstand: `scripts/gd_pc.py`.
- Offscreen-Car-UI-Shots im Radio-Profil: `scripts/shot.sh`; Debug-Broadcasts
  (`DebugReceiver`) und Messungen (`scripts/measure-phone.sh`, `scripts/enc-probe.sh`) in der AGENTS.md.
- Der Dongle-Weg ohne Dongle: die Desktop Head Unit von Android Auto als Auto —
  `adb forward tcp:5277 tcp:5277` und dann `desktop-head-unit --adb=5277` (der
  DongleService lauscht auf diesem Port; siehe `docs/v1/test-bench.md`).

## Geschichte

Der Branch `main` ist der v1-AAP-Prototyp (M0–M7, Docs unter `docs/v1/`): Er bewies
Wireless-Bootstrap, Bild, Touch und die Car-UI mit dem echten Carlinkit-Dongle. Sein
`protocol/`-Modul, der Car-Display- und der Audio-Weg wurden für den Dongle-Modus nach
v2 portiert (2.10.0).