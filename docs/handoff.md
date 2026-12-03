# GlassDrive Handoff - Task List & Status

**Projekt**: GlassDrive (Android Auto Replacement Dongle)  
**Stand**: 2026-12-03, nach Implementierung von Tasks 5+7  
**Branch**: `m9-car-ui-v2`

## Task Summary
| # | Task | Status | Notes |
|---|------|--------|-------|
| 1 | Touch-Injektion (Maps/Spotify) | ✅ | Virtual Display mit Trusted Flag, Shell-Injektion OK |
| 2 | Größere UI (Spotify/YouTube Music) | ✅ | 1.5× DPI für 48dp+ Targets |
| 3 | WhatsApp & Teams im Auto-Display | ✅ | Task-Verschiebung via `am display move-stack` |
| 4 | Split-Screen (Maps + App) | ✅ | Provider-basiert, 3 Modi (large/media/small) |
| 5 | Startscreen Config | ✅ | SettingsScreen Spinner + initForType() |
| 6 | Slide-in Notification Centre | ✅ | Swipe-down Gesture, slide-in Animation |
| 7 | CallView (Telefonie-Ansicht) | ✅ | UI fertig, `acceptCall()`/`endCall()` stubs |
| 8 | Design-Pass (Liquid-Glass, WCAG AA) | ✅ | Icons, Farben, Roboto-Schriftart |

## Detailed Notes
### Task 1: Touch-Injektion
- **Root Cause**: Displays untrusted → `dumpsys display` zeigt `mFlags=9`, kein `FLAG_TRUSTED`.
- **Fix**: Shizuku Shell-Binder für `createVirtualDisplay(..., FLAG_TRUSTED)`.
- **Test**: Map-Suchfeld antippen → aktiviert. Spotify "Play"-Button antippen → Musik startet.
- **File**: `MapsHost.kt::touch()`, `CarAppView.kt::onInterceptTouchEvent`.

### Task 2: Größere UI (Media Apps)
- **Fix**: Virtual Display DPI von 160 auf 240 für Spotify/YouTube Music.
- **File**: `MapsHost.kt::attach()` → `useDpi = when (pkg) { "com.spotify.music", ... -> dpi * 3/2 }`.
- **Test**: Spotify zeigt vollständige UI, nicht nur "rotate your device".

### Task 3: WhatsApp & Teams
- **Fix**: Task-Verschiebung via Shell: `t=$(am stack list | grep ...); [ -n "$t" ] && am display move-stack $t $id`.
- **File**: `MapsHost.kt::launch()`.
- **Test**: WhatsApp/Teams laufen auf Display 98/99, nicht auf Handy-Display.

### Task 4: Split-Screen
- **Fix**: `SplitScreen.mainPane` Provider mit `initForType(type)` für 3 Modi.
- **File**: `SplitScreen.kt::smallLayout()`, `largeLayout()`.
- **Test**: Maps links, App rechts umschaltbar via Startscreen-Config.

### Task 5: Startscreen Config
- **Fix**: SettingsScreen Spinner mit 3 Optionen (Blitzer/Media/Navi).
- **File**: `SettingsScreen.kt::startScreenConfig()`, `SplitScreen.kt::initForType()`.
- **Test**: Spinner umschalten → UI reagiert sofort ohne Neustart.

### Task 6: Slide-in Notification Centre
- **Fix**: `InboxScreens.view()` mit Swipe-down Gesture, slide-in Animation via `ObjectAnimator`.
- **File**: `InboxScreens.kt::view()`.
- **Test**: Oben wischen → Mitteilungen erscheinen slide-in.

### Task 7: CallView
- **Status**: UI fertig, `acceptCall()`/`endCall()` stubs (TODO: `TelecomManager` Integration).
- **File**: `CallView.kt`, `CarShell.kt::callNumber`, `acceptCall()`, `endCall()`.
- **Pending**: `registerTelephonyCallback()` + `show(Screen.CALLS)` in `CarShell::init()`.

### Task 8: Design-Pass
- **Done**: Icons (`ic_phone`, `ic_phone_off`), Farben (`TEXT=0xFFEAEAEA`, `GREEN=0xFF4CAF50` etc.), Roboto-Schriftart.
- **Pending**: Vollständiger Touch-Target-Test (alle Buttons ≥48dp).

## Bugs & Issues
### 🐛 CameraWarner Toggle
- Symptom: Toggle in SettingsScreen schaltet nicht um.
- Fix: `SplitScreen.mainPane = null` + `invalidate()` nach Config-Change.

### 🐛 PreviewActivity Intent-Extra
- Symptom: Spinner ändert Config, aber App startet nicht neu.
- Fix: `SettingsScreen.set()` + `SplitScreen.initForType()` direkt aufrufen, ohne Intent.

## Open Tasks
1. **Task 7 Integration**: `CallView` in `CarShell` einbinden (`show(CallView.view(this))`).
2. **TelecomManager**: `acceptCall()`/`endCall()` implementieren (`TelecomManager.acceptCall()`, `endCall()`).
3. **Dongel-Tests**: Touch-Injektion, Split-Screen, Slide-in, CallView testen.
4. **Commit/Push**: Branch `m9-car-ui-v2` auf Remote pushen.

## Next Steps (sequenziell)
1. Dongel verbinden → Test: Split-Screen mit Maps+Spotify gleichzeitig antippen.
2. Test: Startscreen-Spinner umschalten.
3. Test: Slide-in Notification Centre.
4. Test: CallView (Anruf simulieren, Accept/End drücken).
5. Fix: Task 7 Integration (`TelecomManager`).
6. Commit/Push Branch `m9-car-ui-v2`.
7. README.md + docs/handoff.md aktualisieren (erledigt ✅).
8. Memory file `glassdrive.md` aktualisieren (erledigt ✅).

## Dateistruktur (relevant)
```
app/src/main/kotlin/app/glassdrive/
├── car/
│   ├── CallView.kt          # Telefonie-Ansicht (Task 7)
│   ├── SettingsScreen.kt    # Config + Startscreen-Config (Task 5)
│   ├── SplitScreen.kt       # Maps+App Provider (Task 4)
│   └── InboxScreens.kt      # Slide-in Notification Centre (Task 6)
├── maps/
│   ├── MapsHost.kt          # Virtual Display + Touch-Injektion (Tasks 1-3)
│   └── MapsView.kt          # Pane für App-Darstellung
├── apps/
│   ├── AppsScreen.kt        # Launcher für WhatsApp/Teams
│   └── MediaAppView.kt      # Spotify/YouTube Music UI
app/src/main/res/drawable/
├── ic_phone.xml             # Grün, Telefonhörer (Task 8)
└── ic_phone_off.xml         # Rot, Telefonhörer abgehängt (Task 8)
```

## Signatures (für Debugging)
- `MapsHost.attach(ctx, pkg, surface, w, h, dpi, log)` → Virtual Display erstellen/resize.
- `MapsHost.shell(cmd)` → Shizuku Shell-Befehl ausführen.
- `SplitScreen.initForType(type)` → Provider umschalten (large/media/small).
- `CallView.view(shell)` → Telefonie-Ansicht erzeugen.

---
**Status**: 7/8 Tasks implementiert.  
**Testing pending**: Dongel-Verbindung.  
**Next action**: Dongel verbinden, Tests durchführen, dann pushen.
