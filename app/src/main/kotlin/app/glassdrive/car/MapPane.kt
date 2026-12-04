package app.glassdrive.car

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import app.glassdrive.R
import app.glassdrive.apps.CarAppHost
import app.glassdrive.apps.CarAppView
import app.glassdrive.car.Glass.dp
import app.glassdrive.maps.MapsHost
import app.glassdrive.maps.MapsView

/**
 * The map slot, like Android Auto's: Google Maps or Blitzer.de, switchable in its corner.
 * One instance per shell; the shell moves it between the dashboard and the app layout.
 */
class MapPane(private val shell: CarShell) : FrameLayout(shell.ctx) {
    private val ctx = shell.ctx
    private val prefs = ctx.getSharedPreferences("map_pane", Context.MODE_PRIVATE)
    private val body = FrameLayout(ctx)
    private val switcher = Glass.hbox(ctx)
    private var host: CarAppHost? = null
    var source: String = prefs.getString("source", MapsHost.MAPS) ?: MapsHost.MAPS
        private set
    var shrunk: Boolean = false
        set(v) {
            field = v
            expandOverlay.visibility = if (v) View.VISIBLE else View.GONE
        }
    private val expandOverlay = View(ctx).apply {
        visibility = View.GONE
        setOnClickListener { shell.show(CarShell.Screen.HOME) }
    }

    init {
        background = Glass.panel(ctx, 28)
        clipToOutline = true
        addView(body, LayoutParams(-1, -1))
        addView(expandOverlay, LayoutParams(-1, -1))
        switcher.setPadding(ctx.dp(4), ctx.dp(4), ctx.dp(4), ctx.dp(4))
        switcher.background = Glass.overlay(ctx, 26)
        addView(switcher, LayoutParams(Glass.WRAP, Glass.WRAP, Gravity.TOP or Gravity.END).apply { setMargins(0, ctx.dp(10), ctx.dp(10), 0) })
        load()
    }

    fun select(pkg: String) {
        if (pkg == source) {
            if (MapsHost.permitted) MapsHost.relaunch(ctx, pkg)
            load()
            return
        }
        source = pkg
        prefs.edit().putString("source", pkg).apply()
        shell.log("map pane: $pkg")
        load()
    }

    /** When [pkg] is opened as a full app in the main pane, move the side map to the other source. */
    fun avoid(pkg: String) {
        if (pkg == source) select(if (pkg == BLITZER) MapsHost.MAPS else BLITZER)
    }

    private fun load() {
        host?.disconnect(); host = null
        body.removeAllViews()
        body.addView(if (source == BLITZER) blitzer() else maps(), LayoutParams(-1, -1))
        switcher.removeAllViews()
        listOf(MapsHost.MAPS, BLITZER).forEach { pkg ->
            switcher.addView(appButton(pkg), Glass.lp(ctx.dp(44), ctx.dp(44)).apply { marginStart = ctx.dp(2) })
        }
    }

    private fun appButton(pkg: String): View = FrameLayout(ctx).apply {
        val img = ImageView(ctx).apply {
            setImageDrawable(IconPack.app(ctx, pkg))
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) = o.setOval(0, 0, v.width, v.height) }
            alpha = if (pkg == source) 1f else 0.45f
        }
        addView(img, LayoutParams(ctx.dp(34), ctx.dp(34), Gravity.CENTER))
        Glass.pressable(this, 22, strong = true, bare = pkg != source) { select(pkg) }
    }

    private fun maps(): View = if (MapsHost.mapsInstalled(ctx) && MapsHost.available) MapsView(ctx, shell.log) { hint() } else hint()

    /** Blitzer.de: prefer its CarAppService (no phone leak); fallback to built-in warner. */
    private fun blitzer(): View {
        val s = ctx.packageManager.queryIntentServices(Intent(CarAppView.ACTION).setPackage(BLITZER), 0).firstOrNull()?.serviceInfo
        if (s != null) {
            val h = CarAppHost(ctx, ComponentName(s.packageName, s.name), shell.log).also { host = it }
            return CarAppView(ctx, h) { CameraScreen.view(shell) }
        }
        return CameraScreen.view(shell)
    }

    /** Shown while GlassDrive has no Shizuku permission yet. */
    private fun hint(): View = Glass.vbox(ctx, Gravity.CENTER).apply {
        addView(Glass.icon(ctx, R.drawable.ic_nav, 56f, Glass.BLUE))
        addView(Glass.text(ctx, "Karte braucht Shizuku", 20f).apply { gravity = Gravity.CENTER; setPadding(0, ctx.dp(12), 0, 0) })
        addView(Glass.text(ctx, "Antippen und am Handy erlauben", 15f, Glass.TEXT_DIM).apply { gravity = Gravity.CENTER; setPadding(0, ctx.dp(6), 0, 0) })
        setOnClickListener { MapsHost.requestPermission() }
    }

    fun dispose() { host?.disconnect(); host = null }

    companion object { const val BLITZER = "de.blitzer.plus" }
}
