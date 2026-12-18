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

    /**
     * Suggestions for "no music yet": the last player first, then apps that ever played (MediaHub
     * remembers them), then by use over the last two weeks. Apps that merely offer a media browser
     * (Google app, messengers, comics) are left out unless they really played something.
     */
    fun suggested(ctx: Context, n: Int): List<App> {
        val s = app.glassdrive.GdApp.of(ctx).settings
        val last = s.lastMediaPackage; val played = s.playedMedia
        val usage = runCatching {
            val um = ctx.getSystemService(android.app.usage.UsageStatsManager::class.java)
            val now = System.currentTimeMillis()
            um.queryAndAggregateUsageStats(now - 14 * 86_400_000L, now).mapValues { it.value.totalTimeInForeground }
        }.getOrDefault(emptyMap())
        val pm = ctx.packageManager
        fun musicLike(a: App): Boolean {
            if (a.pkg == last || a.pkg in played) return true
            if (a.pkg in NOT_SUGGESTED) return false
            val cat = runCatching { pm.getApplicationInfo(a.pkg, 0).category }.getOrDefault(-1)
            return cat != android.content.pm.ApplicationInfo.CATEGORY_SOCIAL && cat != android.content.pm.ApplicationInfo.CATEGORY_NEWS &&
                cat != android.content.pm.ApplicationInfo.CATEGORY_PRODUCTIVITY && cat != android.content.pm.ApplicationInfo.CATEGORY_IMAGE
        }
        return list(ctx).filter(::musicLike)
            .sortedWith(compareByDescending<App> { it.pkg == last }.thenByDescending { it.pkg in played }.thenByDescending { usage[it.pkg] ?: 0L })
            .take(n)
    }

    /** Offer a media browser but are no music players (seen 18.12. on the music card: Google, Telegram, WEBTOON). */
    private val NOT_SUGGESTED = setOf("com.google.android.googlequicksearchbox", "org.telegram.messenger",
        "org.thunderdog.challegram", "com.naver.linewebtoon", "com.whatsapp", "com.google.android.gm",
        "com.ss.android.ugc.tiktok.pro", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.instagram.android")

    /** System services that offer a media browser but are not music sources (Bluetooth audio from another device). */
    private val NOT_MUSIC = setOf("com.android.bluetooth", "com.google.android.bluetooth")
}
