package app.glassdrive.car

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable

/** Launcher apps of the phone that may run on the car screen (own display each, see AppPage). */
object PhoneApps {
    class App(val pkg: String, val label: String, val icon: Drawable?)

    private var cache: List<App>? = null

    /**
     * Not offered: GlassDrive itself, Google Maps (that is the start page), and speed-camera warners
     * - using them while driving is forbidden in Germany (StVO §23 1c), a fixed project rule (AGENTS.md).
     */
    private val excluded = setOf("app.glassdrive", app.glassdrive.maps.MapsHost.MAPS)
    private fun isSpeedCameraApp(pkg: String, label: String) =
        pkg.contains("blitzer", true) || label.contains("blitzer", true) || pkg.contains("radarbot", true) || pkg.contains("speedcam", true)

    fun list(ctx: Context): List<App> = cache ?: run {
        val pm = ctx.packageManager
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(q, 0).asSequence()
            .map { it.activityInfo.packageName to it }
            .distinctBy { it.first }
            .filter { (pkg, _) -> pkg !in excluded }
            .map { (pkg, ri) -> App(pkg, ri.loadLabel(pm).toString(), runCatching { ri.loadIcon(pm) }.getOrNull()) }
            .filter { !isSpeedCameraApp(it.pkg, it.label) }
            .sortedBy { it.label.lowercase() }
            .toList()
            .also { cache = it }
    }

    fun invalidate() { cache = null }
}
