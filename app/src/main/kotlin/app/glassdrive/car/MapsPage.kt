package app.glassdrive.car

import android.view.View
import android.widget.FrameLayout
import app.glassdrive.R
import app.glassdrive.maps.MapsHost
import app.glassdrive.maps.MapsView
import app.glassdrive.ui.emptyState
import app.glassdrive.util.L

/**
 * The map page (12h): Google Maps on its own Shizuku-trusted virtual display, composited into the
 * car screen like Android Auto. Ported from v1's MapPane/MapsView; Paul approved Shizuku on 16.12
 * ("shizuku nutzen ist voll ok"). Without a running+granted Shizuku (or Maps installed) the page
 * shows a calm hint and a button that opens the grant dialog instead of the map.
 */
class MapsPage(private val shell: CarShell) : CarPage {
    private val ctx = shell.context
    private val box = FrameLayout(ctx)

    override val view: View get() = box

    override fun shown() {
        box.removeAllViews()
        box.addView(mapOrHint(), FrameLayout.LayoutParams(-1, -1))
    }

    private fun mapOrHint(): View = when {
        !MapsHost.mapsInstalled(ctx) -> hint(R.drawable.gd_error, "Keine Karte", "Google Maps ist auf dem Handy nicht installiert.")
        !MapsHost.available -> hint(R.drawable.gd_unlinked, "Shizuku aus", "Shizuku läuft nicht. Auf dem Handy Shizuku starten — die Karte kommt danach.", retry = true)
        !MapsHost.permitted -> hint(R.drawable.gd_lock, "Karte braucht Shizuku", "GlassDrive am Handy erlauben; die Karte erscheint dann von selbst.", retry = true)
        else -> MapsView(ctx, { L.i("maps", it) }) { hint(R.drawable.gd_error, "Karte startet nicht", "Google Maps ließ sich nicht starten.") }
    }

    /** Calm empty-state; with [retry] a button opens the Shizuku grant dialog and re-checks after. */
    private fun hint(icon: Int, title: String, body: String, retry: Boolean = false): View =
        emptyState(ctx, icon, title, body, if (retry) "Shizuku erlauben" to {
            MapsHost.requestPermission()
            box.postDelayed({ shown() }, 1500)
        } else null)
}