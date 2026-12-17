package app.glassdrive.car

import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.glassdrive.R
import app.glassdrive.maps.MapsHost

/**
 * A real phone app (Spotify, Melo, WhatsApp, ...) on the car screen: it runs on its own trusted
 * display like Maps ([MapsHost]); the shell puts the map beside it or shows it full width. A slim
 * head above the app (never over its own buttons): name, full width on/off, close.
 */
class AppPage(private val shell: CarShell, val pkg: String) : CarPage {
    private val ctx = shell.context
    private val slot = FrameLayout(ctx).apply { clipToOutline = true }

    override val view: View = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        addView(shell.appHead(pkg, R.drawable.gd_mirror, { shell.toggleAppFull() }, { close() }), LinearLayout.LayoutParams(-1, -2))
        addView(slot, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    override fun shown() { shell.appInto(pkg, slot) }

    /** Back goes to the app first; when it closes its last screen, back to the start page. */
    override fun back(): Boolean { MapsHost.back(pkg) { close() }; return true }

    private fun close() { shell.show(CarShell.PAGE_HOME); shell.closeApp(pkg) }
}
