# M5: Melo inside GlassDrive (Car App Library host)

GlassDrive hosts Melo's car screens the way Android Auto does:

- It binds Melo's `androidx.car.app.CarAppService`.
- It does the handshake (Car App API 8) and runs the app lifecycle.
- It hands Melo a Surface (a SurfaceView in the car UI) and forwards taps, scrolls and flings.

The code is in `app/.../apps/CarAppHost.kt` and `CarAppView.kt`. Where Melo appears:

- **"Musik":** Melo Full, the navigation-category service, fills the whole content area.
- **Split layout, main pane:** Melo Screen, the weather-category service, until Maps is approved.
- **Fallback:** If Melo is missing or refuses the host, GlassDrive shows its own now-playing view.

## Melo has to allow GlassDrive

Car apps only accept hosts they know by signing certificate. Branch `glassdrive-host` in the Melo
fork (commit c48801a) adds GlassDrive's certificate to Melo's `HostValidator`:

    app.glassdrive  7009194eec3fc88c8a15203cb23ab55d5db46042be99b50927f024b125964e6d

Merge it into Melo's `main` and the next fork release works with GlassDrive. Until then
GlassDrive falls back to its own now-playing view.

GlassDrive is signed with its own key (`.signing/`, git-ignored). Keep a backup: if the key is
lost, Melo must be updated with a new certificate.

## Test

A side-by-side Melo test build does not touch the installed Melo or its data:

    cd ~/claude/melo && git checkout glassdrive-host
    ./gradlew :app:assembleDebug -PmeloTestApplicationId=in.melo.glassdrivetest
    # install app/build/outputs/apk/debug/app-debug.apk; GlassDrive prefers this package

    scripts/preview-shot.sh out.jpg --es screen MUSIC
    scripts/preview-shot.sh out.jpg --es tap 400,60     # injected tap in car pixels

GlassDrive fetches and logs the templates but does not draw them, because Melo draws its whole UI
on the surface.
