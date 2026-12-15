# GlassDrive Design-System (12b)

Ein Satz Werte für alles, was im Auto zu sehen ist. Die Quelle ist Code:
`core/src/main/kotlin/app/glassdrive/core/design/Tokens.kt`. Daraus wird
`design/assets/tokens.json` erzeugt (Test `TokensTest` prüft, dass beide gleich sind;
`UPDATE_TOKENS=1 ./gradlew :core:test` schreibt die Datei neu). Die Radio-App kann
dieselbe JSON-Datei lesen, wenn sie eigene Flächen im gleichen Stil zeichnen will
(Menü über dem Bild, Statuskarte).

## Grundsätze

- **Ruhig vor Effekt.** Glas ist Hintergrund für Inhalt, kein Selbstzweck. Ein Bild
  steht still, solange sich nichts ändert: das spart Bitrate und hält die Latenz klein.
- **Groß und eindeutig.** Alles Tippbare ist mindestens 56 dp hoch, Hauptsteuerung 72 dp,
  die wichtigste Taste (Play/Pause, Mikrofon) 96 dp.
- **Ein Akzent.** Blau für „aktiv/wichtig“, sonst Weiß bzw. Dunkelblau in Abstufungen.
  Grün/Gelb/Rot nur für Status.
- **Kontrast ist getestet**, nicht geschätzt: `TokensTest` prüft WCAG-Kontraste
  (Haupttext ≥ 7:1, Nebentext ≥ 4,5:1 auf allen Hintergründen, weiße Schrift auf
  Akzent ≥ 3:1 für große/fette Beschriftung).

## Werte

| Gruppe | Werte |
|---|---|
| Abstände (dp) | 4 · 8 · 12 · 16 · 24 · 32 · 48; Bildschirmrand 24, Raster-Lücke 16 |
| Radien (dp) | XS 10 · S 14 · M 20 · L 28 · XL 36 · Pille |
| Touch (dp) | min 56 · Haupt 72 · Held 96 |
| Icons (dp) | S 22 · M 28 · L 36 · XL 48 · App-Kachel 64; Strich 1,9 |
| Schrift (sp) | Display 52/600 (Uhr, Ziffern gleich breit) · Titel 30/600 · Überschrift 24/600 · Text 19/500 · Beschriftung 17/500 · Hinweis 15/500 · Klein 13/600 · Zahlen 17/500 gleich breit |
| Bewegung (ms) | schnell 120 · normal 220 · langsam 360 · Banner rein 320 / raus 240 / sichtbar 8000; Druck skaliert auf 0,96 |
| Kurven | Standard (0.2, 0, 0, 1) · Auftauchen · Abgehen (cubic-bezier in `Tokens.Motion`) |

Farben (Auszug, vollständig in `tokens.json`):

| | Dunkel | Hell |
|---|---|---|
| Hintergrund | #0A0F1E → #121B31 + drei weiche Farbflecken (blau, violett, türkis) | #EAEFF8 → #D6DFEE + Flecken |
| Glas-Füllung | Weiß 9 % (kräftig 14 %, gedrückt 21 %) | Weiß 56 % (kräftig 72 %, gedrückt 88 %) |
| Rand | oben Weiß 36 % → unten 8 % | oben Weiß 92 % → unten 36 % |
| Text | #F3F6FB, 70 %, 48 % | #0D1424, 66 %, 46 % |
| Akzent | #4A78EC | #2F63E6 |
| Status | Grün #46D28F · Gelb #FFB547 · Rot #FF6B6B | #1E9E63 · #B87400 · #D93B3B |

Hell/Dunkel wechselt automatisch: zuerst Nachtsignal vom Radio (Licht/Uhrzeit dort),
sonst Systemeinstellung des Handys, sonst Uhrzeit (19–7 Uhr dunkel). In den
Einstellungen fest wählbar.

## Glas: wie es gezeichnet wird

Kein Echtzeit-Weichzeichner über dem Inhalt. Das wäre auf dem Handy teuer und würde
bei jeder Bewegung das ganze Bild ändern (Bitrate!). Stattdessen:

1. **Hintergrund** (`Backdrop`): Verlauf + drei große radiale Farbflecken, einmal pro
   Bildgröße in eine Bitmap gerechnet. Auf der Musikseite ersetzt das Cover den
   Hintergrund: auf 24 × 24 Pixel verkleinert, zweimal weichgezeichnet, zur Palette hin
   abgedunkelt bzw. aufgehellt, dann bildschirmfüllend skaliert. Coverwechsel blendet in
   360 ms über.
2. **Glasfläche** (`GlassDrawable`): halbtransparente Füllung, Glanz in der oberen
   Hälfte (Verlauf), feiner Rand, oben heller als unten (Licht von oben), weicher Schatten
   nur außerhalb der Fläche (bei Systemschatten scheint er durch das Glas durch und wirkt
   wie ein schmutziger Kasten; im ersten Musterbild zu sehen, dann ersetzt).
3. **Echte Unschärfe** nur für Ebenen über bewegtem Inhalt (Dialog über Liste):
   `Backdrop.frost()` nutzt `RenderEffect` (GPU, ab Android 12) auf der darunterliegenden
   Ebene, und nur solange der Dialog offen ist.

### Effektstufen

| Stufe | Hintergrund | Glanz | Schatten | Farbflecken | wann automatisch |
|---|---|---|---|---|---|
| Voll | Glas | ja | ja (10 dp) | ja | ab 4 GB RAM, kein Stromsparen |
| Reduziert | Glas | nein | nein | ja | Stromsparmodus oder ≤ 4 GB RAM |
| Aus | feste Flächen | nein | nein | nein | ≤ 2 GB RAM oder Handy sehr heiß |

Einstellbar: Auto / Aus / Reduziert / Voll (`Settings.effects`). Bei Überhitzung
(`THERMAL_STATUS_SEVERE`) schaltet Auto sofort auf Aus.

## Schrift

**Inter** (Rasmus Andersson), SIL Open Font License 1.1, Lizenz in
`design/licenses/Inter-OFL.txt`. Eingebunden als eine variable Datei
(`design/assets/fonts/Inter-GlassDrive.ttf`, 121 KB): Gewichtsachse auf 400–600
beschnitten, optische Größe 14–32 behalten, nur lateinische Zeichen (Deutsch, Westeuropa,
Satzzeichen, Pfeile). Genutzt werden 400, 500 und 600; das Display (Uhr) nutzt optische
Größe 32. Ziffern in Zeiten und Zählern sind gleich breit (`tnum`), damit nichts wackelt.

## Icons

**Lucide** (ISC-Lizenz, `design/licenses/Lucide-ISC.txt`), Version 1.92.0. 75 Icons,
alle gleich: 24er-Raster, Strich 1,9, runde Enden und Ecken, weiß, zur Laufzeit
eingefärbt. Erzeugt mit `scripts/icons.py` (die Liste darin ist der Satz; Namen
`gd_*`). Neue Icons: Namen in die Liste, Skript laufen lassen. Keine Hand-Änderungen
in `res/drawable/gd_*.xml`.

Fremde App-Icons (12d): einheitliche Maske (abgerundetes Quadrat, Radius S) auf
Glas-Kachel; adaptive Icons nur Vordergrund auf neutraler Glas-Fläche; fehlt ein Icon,
einfarbiges Ersatz-Icon mit Anfangsbuchstabe. Eigene Icons pro App sind in 12d über
die Einstellungen wählbar.

## Bausteine (`app/src/main/kotlin/app/glassdrive/ui/`)

| Baustein | Datei | Hinweise |
|---|---|---|
| `Theme` | Theme.kt | aktuelle Palette + Effektstufe, Schrift-Lader, Kurven |
| `GlassDrawable`, `glassShape`, `pressable` | Glass.kt | Glas, Schatten, Druckreaktion (0,96 + hellere Füllung) |
| `Backdrop` | Glass.kt | Hintergrund, Cover-Hintergrund, `frost()` |
| `Label`, `Icon` | Widgets.kt | Text in Token-Stilen, Icons in Rollenfarben |
| `GlassPanel`, `GlassButton` (Primär/Sekundär/Leise), `roundButton` | Widgets.kt | |
| `ListRow`, `Chip`, `Badge`, `emptyState` | Widgets.kt | Zeile ≥ 64 dp |
| `Toggle`, `Segmented` | Widgets.kt | |
| `ProgressLine` | Controls.kt | rechnet zwischen Positionsmeldungen selbst weiter, zeichnet nur neu, wenn sich die Linie um ½ px bewegt |
| `Slider` | Controls.kt | Lautstärke |

Banner, Raster-Kachel und Spielerseite kommen mit 12d/12e und nutzen dieselben Teile.

## Musterseite und Bilder

`CarUi.screen(ctx, "sample")` zeigt alle Bausteine. Bilder ohne Emulator: Die App rendert
jede Seite auf einem unsichtbaren virtuellen Bildschirm in jeder Größe und Dichte und
speichert ein PNG:

```
scripts/shot.sh <adb-serial> sample 1280x1500 189 dark full out.png
```

Belege in `docs/shots/12b/`: Dunkel/Hell × Voll/Reduziert/Aus bei 1280 px und 189 dpi
(K30), dazu 800 px bei 120 dpi. **Gerendert auf dem K30-Tablet** (Android 15), weil das
Handy während 12b nicht erreichbar war und hier kein Emulator läuft (kein KVM). Die
Zeichnung hängt nicht vom Gerät ab; auf dem Handy wird sie in 12g nochmals geprüft.

## Regeln für neue Seiten

- Farben, Abstände, Radien, Schrift nur aus `Tokens`/`Theme`, nie fest im Code.
- Keine Dauer-Animationen. Was sich bewegt, hört auf (Banner, Übergänge ≤ 360 ms).
  Ausnahmen: Fortschrittslinie (nur bei Änderung), Assistent-Pegel während er hört.
- Listen scrollen ohne Überscroll-Effekt; keine großen Flächen, die beim Scrollen
  ihre Farbe ändern (teuer für den Encoder).
- Text, der sich oft ändert (Zeit, Position), in gleich breiten Ziffern.
