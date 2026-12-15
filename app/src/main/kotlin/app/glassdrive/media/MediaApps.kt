package app.glassdrive.media

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.service.media.MediaBrowserService

/** Music apps on the phone: everything that offers a MediaBrowserService (what Android Auto lists too). */
object MediaApps {
    class App(val pkg: String, val label: String, val icon: Drawable?, val service: ComponentName?)

    private var cache: List<App>? = null

    fun list(ctx: Context, refresh: Boolean = false): List<App> {
        if (!refresh) cache?.let { return it }
        val pm = ctx.packageManager
        val found = pm.queryIntentServices(Intent(MediaBrowserService.SERVICE_INTERFACE), 0)
            .filter { it.serviceInfo.packageName != ctx.packageName && it.serviceInfo.packageName !in NOT_MUSIC }
            .groupBy { it.serviceInfo.packageName }
            .map { (pkg, l) ->
                val si = l.first().serviceInfo
                val ai = si.applicationInfo
                App(pkg, pm.getApplicationLabel(ai).toString(), runCatching { pm.getApplicationIcon(ai) }.getOrNull(), ComponentName(pkg, si.name))
            }
            .sortedBy { it.label.lowercase() }
        cache = found
        return found
    }

    fun find(ctx: Context, pkg: String): App? = list(ctx).firstOrNull { it.pkg == pkg }

    /** System services that offer a media browser but are not music sources (Bluetooth audio from another device). */
    private val NOT_MUSIC = setOf("com.android.bluetooth", "com.google.android.bluetooth")
}
