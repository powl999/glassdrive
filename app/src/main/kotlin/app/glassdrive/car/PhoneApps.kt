package app.glassdrive.car

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.drawable.Drawable

/** Navigation apps: opening one puts it in the map's place (CarShell.setNavApp). */
object NavApps {
    private val known = setOf(
        "com.google.android.apps.maps", "de.blitzer.plus", "de.blitzer.android", "com.waze", "net.osmand", "net.osmand.plus",
        "com.here.app.maps", "com.generalmagic.magicearth", "com.sygic.aura", "com.tomtom.gplay.navapp", "com.mapfactor.navigator",
        "com.flitsmeister.android", "com.radarbot.android", "app.organicmaps", "com.mapswithme.maps.pro",
    )

    fun isNav(ctx: Context, pkg: String): Boolean = pkg in known ||
        runCatching { ctx.packageManager.getApplicationInfo(pkg, 0).category == ApplicationInfo.CATEGORY_MAPS }.getOrDefault(false)
}

/**
 * Phone apps for the car grid. By default only what makes sense while driving (Paul 17.12.: "Apps
 * aussortieren, die völlig unnötig sind"): navigation, music/audio, messengers, phone. Everything
 * else is behind "Alle Apps" in the grid.
 */
object PhoneApps {
    class App(val pkg: String, val label: String, val icon: Drawable?, val car: Boolean)

    private var cache: List<App>? = null

    private val excluded = setOf("app.glassdrive")

    /** Messengers, phone and audio apps that do not tag a category. */
    private val carPkgs = setOf(
        "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "org.thoughtcrime.securesms", "com.facebook.orca",
        "com.google.android.apps.messaging", "com.google.android.dialer", "com.android.dialer", "com.discord",
        "com.spotify.music", "in.melo", "com.google.android.apps.youtube.music", "com.amazon.mp3", "deezer.android.app",
        "com.audible.application", "com.bambuna.podcastaddict", "au.com.shiftyjelly.pocketcasts", "de.ard.audiothek",
        "tunein.player", "radio.fm", "de.radio.android", "com.apple.android.music", "com.soundcloud.android",
    )
    private val carWords = listOf("dialer", "phone", "telefon", "music", "musik", "radio", "podcast", "audio", "messag")

    private fun isCar(ctx: Context, pkg: String, info: ApplicationInfo): Boolean =
        pkg in carPkgs || NavApps.isNav(ctx, pkg) ||
            info.category == ApplicationInfo.CATEGORY_AUDIO || info.category == ApplicationInfo.CATEGORY_MAPS ||
            carWords.any { pkg.contains(it, true) } ||
            app.glassdrive.media.MediaApps.list(ctx).any { it.pkg == pkg }

    /** All launchable apps; [App.car] marks the ones shown by default. */
    fun list(ctx: Context): List<App> = cache ?: run {
        val pm = ctx.packageManager
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(q, 0).asSequence()
            .map { it.activityInfo.packageName to it }
            .distinctBy { it.first }
            .filter { (pkg, _) -> pkg !in excluded }
            .map { (pkg, ri) ->
                App(pkg, ri.loadLabel(pm).toString(), runCatching { ri.loadIcon(pm) }.getOrNull(), isCar(ctx, pkg, ri.activityInfo.applicationInfo))
            }
            .sortedBy { it.label.lowercase() }
            .toList()
            .also { cache = it }
    }

    fun invalidate() { cache = null }
}
