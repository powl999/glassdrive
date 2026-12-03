package app.glassdrive.apps

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Outline
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.ScrollView
import app.glassdrive.R
import app.glassdrive.car.CarShell
import app.glassdrive.car.Glass
import app.glassdrive.car.Glass.dp
import app.glassdrive.car.NowPlayingCard
import app.glassdrive.maps.MapsHost
import app.glassdrive.maps.MapsView

/**
 * App launcher like Android Auto's: a grid of round app icons; an app opens over the whole content
 * area with a slim header. Per app the best car layout wins:
 *  1. its own car layout through the Car App Library (Melo, Blitzer.de, …) when it accepts GlassDrive,
 *  2. media apps (Spotify, YouTube Music): GlassDrive's car media layout from their session,
 *  3. the real phone app on a car display (Shizuku), also reachable from 2 via "App".
 */
object AppsScreen {
    data class App(val pkg: String, val label: String, val media: ComponentName?, val car: ComponentName?)

    private const val AA_META = "com.google.android.gms.car.application"
    private val skip = setOf("com.google.android.projection.gearhead", "com.google.android.googlequicksearchbox", "app.glassdrive")
    /** Package to open when the screen is shown (tests / "zurück zur App"). */
    var selected: String? = null

    fun discover(ctx: Context): List<App> {
        val pm = ctx.packageManager
        fun aa(pkg: String) = runCatching { pm.getApplicationInfo(pkg, PackageManager.GET_META_DATA).metaData?.containsKey(AA_META) == true }.getOrDefault(false)
        val media = pm.queryIntentServices(Intent("android.media.browse.MediaBrowserService"), 0).map { it.serviceInfo }
            .filter { it.packageName !in skip && aa(it.packageName) }.associate { it.packageName to ComponentName(it.packageName, it.name) }
        val car = pm.queryIntentServices(Intent(CarAppView.ACTION), 0).map { it.serviceInfo }
            .filter { it.packageName !in skip }.groupBy { it.packageName }
            .mapValues { (pkg, list) ->
                val s = list.firstOrNull { pkg.startsWith("in.melo") && it.name.endsWith("MeloFullCarAppService") } ?: list.first()
                ComponentName(s.packageName, s.name)
            }
        return (media.keys + car.keys).distinct().map { pkg ->
            App(pkg, runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg), media[pkg], car[pkg])
        }.sortedWith(compareBy({ !it.pkg.startsWith("in.melo") }, { it.media == null }, { it.label.lowercase() }))
    }

    fun view(shell: CarShell): View {
        val ctx = shell.ctx
        val root = FrameLayout(ctx)
        val apps = discover(ctx)
        fun showGrid() { root.removeAllViews(); root.addView(grid(shell, apps) { a -> root.removeAllViews(); root.addView(page(shell, a, ::showGrid)) }) }
        val pre = apps.firstOrNull { it.pkg == selected }
        selected = null
        if (pre != null) root.addView(page(shell, pre, ::showGrid)) else showGrid()
        return root
    }

    private fun grid(shell: CarShell, apps: List<App>, open: (App) -> Unit): View {
        val ctx = shell.ctx
        val g = GridLayout(ctx).apply { columnCount = 5; setPadding(ctx.dp(20), ctx.dp(18), ctx.dp(20), ctx.dp(18)) }
        apps.forEach { a ->
            g.addView(Glass.vbox(ctx, Gravity.CENTER_HORIZONTAL).apply {
                setPadding(ctx.dp(8), ctx.dp(14), ctx.dp(8), ctx.dp(10))
                addView(roundIcon(ctx, a.pkg, 92), Glass.lp(ctx.dp(92), ctx.dp(92)))
                addView(Glass.text(ctx, a.label, 16f).apply {
                    gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, ctx.dp(10), 0, 0)
                }, Glass.lp(ctx.dp(150), Glass.WRAP))
                Glass.pressable(this, 26) { shell.log("apps: ${a.label}"); open(a) }
                background = null
            }, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply { width = 0 })
        }
        return ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(g) }
    }

    private fun roundIcon(ctx: Context, pkg: String, size: Int) = ImageView(ctx).apply {
        setImageDrawable(runCatching { ctx.packageManager.getApplicationIcon(pkg) }.getOrNull())
        scaleType = ImageView.ScaleType.CENTER_CROP
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) = o.setOval(0, 0, v.width, v.height) }
        elevation = ctx.dp(6).toFloat()
    }

    /** One app over the content area: header (back, icon, name, Auto/App switch) and its car layout. */
    private fun page(shell: CarShell, a: App, back: () -> Unit): View {
        val ctx = shell.ctx
        val body = FrameLayout(ctx)
        val col = Glass.vbox(ctx)
        val header = Glass.hbox(ctx).apply { setPadding(ctx.dp(16), ctx.dp(10), ctx.dp(16), ctx.dp(4)) }
        header.addView(Glass.icon(ctx, R.drawable.ic_prev, 22f, Glass.TEXT).apply { Glass.pressable(this, 22) { back() } }, Glass.lp(ctx.dp(48), ctx.dp(48)))
        header.addView(roundIcon(ctx, a.pkg, 36), Glass.lp(ctx.dp(36), ctx.dp(36)).apply { marginStart = ctx.dp(10) })
        header.addView(Glass.text(ctx, a.label, 22f, light = true).apply { setPadding(ctx.dp(12), 0, 0, 0) }, Glass.lp(0, Glass.WRAP, 1f))
        fun show(v: View) { body.removeAllViews(); body.addView(v, FrameLayout.LayoutParams(-1, -1)) }
        val phoneApp = { MapsView(ctx, shell.log, a.pkg) { refused(shell, a) } }
        val carLayout: () -> View = {
            when {
                a.media != null -> SessionMediaView(shell, a.pkg, a.label)
                MapsHost.permitted -> phoneApp()
                else -> refused(shell, a)
            }
        }
        if (a.media != null && MapsHost.permitted && !a.pkg.startsWith("in.melo")) {
            listOf("Auto" to carLayout, "App" to phoneApp).forEach { (label, make) ->
                header.addView(Glass.text(ctx, label, 15f, bold = true).apply {
                    gravity = Gravity.CENTER; setPadding(ctx.dp(16), ctx.dp(8), ctx.dp(16), ctx.dp(8))
                    Glass.pressable(this, 18) { show(make()) }
                }, Glass.lp(Glass.WRAP, Glass.WRAP).apply { marginStart = ctx.dp(8) })
            }
        }
        col.addView(header)
        col.addView(body, Glass.lp(Glass.MATCH, 0, 1f))
        // own car layout first; apps that refuse GlassDrive fall back to the next best
        show(if (a.car != null) CarAppView(ctx, CarAppHost(ctx, a.car, shell.log).also { shell.trackHost(it) }) {
            if (a.pkg.startsWith("in.melo")) NowPlayingCard.full(shell) else carLayout()
        } else carLayout())
        return col
    }

    private fun refused(shell: CarShell, a: App): View = Glass.vbox(shell.ctx, Gravity.CENTER).apply {
        addView(Glass.text(shell.ctx, a.label, 26f, light = true).apply { gravity = Gravity.CENTER })
        addView(Glass.text(shell.ctx, "Diese App lässt nur Googles Android Auto zu.\nMit Shizuku läuft sie hier als normale App.", 17f, Glass.TEXT_DIM).apply {
            gravity = Gravity.CENTER; setPadding(0, shell.ctx.dp(10), 0, 0)
        })
    }
}
