# Melo und GlassDrive

Stand 15.12.2026.

## Grundsatz

Melo bleibt eine eigene App. GlassDrive steuert Melo genauso wie jede andere Musik-App: über
die **MediaSession**, die Android jeder App mit Benachrichtigungszugriff zeigt
(`MediaSessionManager.getActiveSessions`). Kein gemeinsamer Code, keine Sonder-Schnittstelle.
Der v1-Branch `glassdrive-host` im Melo-Repo wird für v2 **nicht** gebraucht.

## Was Melos Session liefert (aus dem Code, `~/claude/melo`, Branch `main`)

Melo nutzt Media3 (`MeloPlaybackService : MediaLibraryService`, Player über
`StableSessionPlayer`). Media3 spiegelt die Session in eine System-Session; GlassDrive liest sie
mit `MediaControllerCompat` (androidx.media), damit auch Shuffle und Wiederholen lesbar sind.

| Was GlassDrive braucht | Quelle in der Session | Erwartung |
|---|---|---|
| Titel, Künstler, Album | Metadaten | ja |
| Cover | Metadaten-Bitmap oder Art-URI (GlassDrive lädt beides) | ja |
| Position, Dauer, Tempo | PlaybackState / Metadaten | ja, flüssig hochgerechnet |
| Play/Pause, Weiter, Zurück, Springen | Transport-Befehle | ja |
| Shuffle, Wiederholen (lesen + setzen) | Compat-Session (Media3 legacy stub) | ja |
| Warteschlange + aktueller Titel | Queue + activeQueueItemId | ja (Media3 veröffentlicht die Timeline) |
| Lautstärke | Musik-Lautstärke des Handys (AudioManager) | ja |
| Starten, wenn Melo nicht läuft | MediaBrowserService → `play()` | ja (Media3 nimmt Browser-Verbindungen an) |

**Ergebnis: Keine Änderung am Melo-Fork nötig.** Falls der Gerätetest eine Lücke zeigt (z. B.
Cover nur als URI, die andere Apps nicht lesen dürfen), wird sie im eigenen Branch
`glassdrive-session` des Melo-Repos behoben, nicht auf `main`.

## Gerätetest (offen, Handy war nicht erreichbar)

Getestet ist der ganze Weg mit einer Test-Session in GlassDrive selbst (Debug:
`do=media v=1`, stumm, mit Cover und Warteschlange): Anzeige, Fortschritt, Shuffle, Wiederholen,
Warteschlange, Weiter/Zurück. Mit Melo auf dem Handy prüfen:

1. Melo spielt → Musik-Seite zeigt Titel, Cover, Fortschritt läuft flüssig.
2. Shuffle/Wiederholen in GlassDrive umschalten → Melo zeigt dasselbe (und umgekehrt).
3. Warteschlange öffnen → richtiger aktueller Titel, Sprung auf einen anderen Titel.
4. Melo ganz beenden → in GlassDrive „Melo“ antippen → Melo startet und spielt.
5. Cover bei Titeln ohne eingebettetes Bild (Art-URI) → kommt es an?
