package app.glassdrive.apps

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import app.glassdrive.car.CarShell
import app.glassdrive.car.Glass
import app.glassdrive.car.Glass.dp
import app.glassdrive.car.NowPlayingCard

/**
 * "Musik & Apps": the phone's Android Auto apps in a chip row. Media apps open their browse tree
 * ([MediaAppView]), Car App Library apps run hosted ([CarAppView]); Melo first.
 */
object AppsScreen {
    data class App(val pkg: String, val label: String, val media: ComponentName?, val car: ComponentName?)

    private const val AA_META = "com.google.android.gms.car.application"
    private val skip = setOf("com.google.android.projection.gearhead", "com.google.android.googlequicksearchbox", "app.glassdrive")
    var selected: String? = null

    /** Apps that declare Android Auto support, with their media browser and/or car app service. */
    fun discover(ctx: Context): List<App> {
        val pm = ctx.packageManager
        fun aa(pkg: String) = runCatching { pm.getApplicationInfo(pkg, PackageManager.GET_META_DATA).metaData?.containsKey(AA_META) == true }.getOrDefault(false)
        val media = pm.queryIntentServices(Intent("android.media.browse.MediaBrowserService"), 0).map { it.serviceInfo }
            .filter { it.packageName !in skip && aa(it.packageName) }.associate { it.packageName to ComponentName(it.packageName, it.name) }
        val car = pm.queryIntentServices(Intent(CarAppView.ACTION), 0).map { it.serviceInfo }
            .filter { it.packageName !in skip }.groupBy { it.packageName }
            .mapValues { (pkg, list) ->
                // Melo: the full-screen service; others: the first one
                val s = list.firstOrNull { pkg.startsWith("in.melo") && it.name.endsWith("MeloFullCarAppService") } ?: list.first()
                ComponentName(s.packageName, s.name)
            }
        return (media.keys + car.keys).distinct().map { pkg ->
            App(pkg, runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg), media[pkg], car[pkg])
        }.sortedWith(compareBy({ !it.pkg.startsWith("in.melo") }, { it.media == null }, { it.label.lowercase() }))
    }

    fun view(shell: CarShell): View {
        val ctx = shell.ctx
        val apps = discover(ctx)
        val content = FrameLayout(ctx)
        val chips = Glass.hbox(ctx).apply { setPadding(ctx.dp(16), ctx.dp(12), ctx.dp(16), 0) }
        var current: View? = null
        fun open(a: App) {
            selected = a.pkg
            (current as? MediaAppView)?.close()
            content.removeAllViews()
            // media browser first (Spotify, YouTube Music): car app services of big apps only accept Google's host
            val v: View = when {
                a.pkg.startsWith("in.melo") && a.car != null -> CarAppView(ctx, CarAppHost(ctx, a.car, shell.log).also { shell.trackHost(it) }) { NowPlayingCard.full(shell) }
                // other apps run as themselves on a car display (Shizuku): their media browsers and car
                // services only accept Google's Android Auto
                app.glassdrive.maps.MapsHost.permitted && ctx.packageManager.getLaunchIntentForPackage(a.pkg) != null ->
                    app.glassdrive.maps.MapsView(ctx, shell.log, a.pkg) { refused(shell, a) }
                a.media != null -> MediaAppView(shell, a.media, a.label)
                a.car != null -> CarAppView(ctx, CarAppHost(ctx, a.car, shell.log).also { shell.trackHost(it) }) { refused(shell, a) }
                else -> NowPlayingCard.full(shell)
            }
            current = v
            content.addView(v, FrameLayout.LayoutParams(-1, -1))
            for (i in 0 until chips.childCount) chips.getChildAt(i).let { it.background = Glass.panel(ctx, 20, strong = it.tag == a.pkg) }
            shell.log("apps: ${a.label}")
        }
        apps.forEach { a ->
            chips.addView(Glass.hbox(ctx).apply {
                tag = a.pkg
                setPadding(ctx.dp(12), ctx.dp(8), ctx.dp(16), ctx.dp(8))
                addView(ImageView(ctx).apply { setImageDrawable(runCatching { ctx.packageManager.getApplicationIcon(a.pkg) }.getOrNull()) }, Glass.lp(ctx.dp(32), ctx.dp(32)))
                addView(Glass.text(ctx, a.label, 16f, bold = true).apply { setPadding(ctx.dp(10), 0, 0, 0) })
                Glass.pressable(this, 20) { open(a) }
            }, Glass.lp(Glass.WRAP, Glass.WRAP).apply { marginEnd = ctx.dp(10) })
        }
        val root = Glass.vbox(ctx)
        root.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(chips) })
        root.addView(content, Glass.lp(Glass.MATCH, 0, 1f))
        (apps.firstOrNull { it.pkg == selected } ?: apps.firstOrNull())?.let(::open) ?: content.addView(NowPlayingCard.full(shell))
        return root
    }

    private fun refused(shell: CarShell, a: App): View = Glass.vbox(shell.ctx, Gravity.CENTER).apply {
        addView(Glass.text(shell.ctx, a.label, 26f, light = true).apply { gravity = Gravity.CENTER })
        addView(Glass.text(shell.ctx, "Diese App lässt nur Googles Android Auto als Host zu.", 17f, Glass.TEXT_DIM).apply {
            gravity = Gravity.CENTER; setPadding(0, shell.ctx.dp(10), 0, 0)
        })
    }
}
