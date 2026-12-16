# Fremde Apps im GlassDrive-Bild: Maps gebaut (Paul-Freigabe Shizuku)

Stand 16.12.2026. Paul hat den Shizuku-Weg freigegeben („shizuku nutzen ist voll ok") →
**gebaut** als `MapsPage` (Rail-Button „Karte", v2.1.0): Google Maps läuft auf einem
Shizuku-trustierten, shell-ownen VirtualDisplay und wird in den Car-Bild composited
(v1-Port `MapsHost`/`MapsView`, der bewährte M6-Weg). Touch geht per `injectInputEvent`
zurück. Ohne laufendes + freigegebenes Shizuku (oder ohne installierte Maps) zeigt die
Seite einen ruhigen Hint mit Grant-Button — kein Crash. Details: `docs/entscheidungen.md`.

## Was heute schon geht (ohne fremde Apps im Bild)

- **Musik** aller Apps über deren MediaSession (Melo, Spotify, YouTube Music, …): eigene
  Oberfläche in GlassDrive, siehe `docs/melo.md`.
- **Nachrichten** aller Apps über den Benachrichtigungszugriff, mit Antworten, wo die App sie
  anbietet (12e).
- **Assistent** über den System-Intent (12f).

## Wege, eine fremde App (z. B. Google Maps) ins Auto zu bringen

| Weg | ohne Root? | Ergebnis | Haken |
|---|---|---|---|
| App auf GlassDrives virtuellem Display starten (`ActivityOptions.setLaunchDisplayId`) | ja | **SecurityException** für eine normale App, auf privaten und öffentlichen Displays (v1-Test 03.12.2026, `docs/v1/maps-feasibility.md`) | Android erlaubt fremde Activities nur auf vertrauenswürdigen Displays oder wenn die App `allowEmbedded` setzt |
| Dasselbe mit Shell-Rechten über **Shizuku** (Wireless Debugging, kein Root) | ja | **funktioniert**: Maps lief mit Navigation auf GlassDrives Display, Touch per `injectInputEvent` (v1 gebaut, M6) | Shizuku muss nach jedem Handy-Neustart neu gestartet werden; Maps zeigt seine Handy-Oberfläche (quer), nicht die Android-Auto-Karte; Tastatur unzuverlässig |
| Bildschirm teilen (MediaProjection, ab Android 14 auch nur eine App) | ja | technisch möglich | Zustimmungsdialog bei **jeder** Sitzung, das Handy-Display muss an bleiben, Touch zurück nur über einen Bedienungshilfen-Dienst (langsam, fehleranfällig) |
| Android-Auto-Apps (Car App Library) selbst hosten | nein | nicht möglich | Host braucht von Google signierte Rechte (v1-Befund) |

## Empfehlung, falls Paul es will

Shizuku-Weg aus v1 übernehmen, als **ausdrücklich eingeschaltete Zusatzfunktion**:
GlassDrive startet die App auf einem zweiten, öffentlichen virtuellen Display und zeigt es als
eigene Seite (Karte). Ohne laufendes Shizuku fehlt die Seite einfach. Aufwand: mittel (Code aus
v1 vorhanden: `MapsHost`, `MapsView`). Vorher klären: Welche Apps genau (nur Maps?), und ob
die Handy-Oberfläche von Maps im Auto gut genug lesbar ist.
