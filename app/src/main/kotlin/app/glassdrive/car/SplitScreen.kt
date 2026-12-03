package app.glassdrive.car

import app.glassdrive.R
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import app.glassdrive.car.Glass.dp
import app.glassdrive.notify.NotificationHub
import app.glassdrive.notify.MediaHub
import app.glassdrive.maps.MapsHost
import app.glassdrive.maps.MapsView
import app.glassdrive.apps.AppsScreen
import app.glassdrive.apps.CarAppHost
import app.glassdrive.apps.CarAppView

/**
 * Split layout: a large main pane (map or an app's surface) and a side column with now playing,
 * the latest message and the speed-camera status.
 */
object SplitScreen {
    /** Supplies the main pane (Maps / Melo); null = placeholder. Set by those features. */
    var mainPane: ((CarShell) -> View?)? = { shell ->
        if (MapsHost.mapsInstalled(shell.ctx) && MapsHost.available)
            MapsView(shell.ctx, shell.log) { mapsHint(shell) }
        else shell.melo(full = false)
    }

    /** Shown in the map pane while GlassDrive has no Shizuku permission yet. */
    fun mapsHint(shell: CarShell): View = Glass.vbox(shell.ctx, Gravity.CENTER).apply {
        addView(Glass.icon(shell.ctx, R.drawable.ic_nav, 64f, Glass.BLUE))
        addView(Glass.text(shell.ctx, "Karte braucht Shizuku", 22f, light = true).apply { gravity = Gravity.CENTER; setPadding(0, shell.ctx.dp(12), 0, 0) })
        addView(Glass.text(shell.ctx, "Antippen und am Handy erlauben", 16f, Glass.TEXT_DIM).apply { gravity = Gravity.CENTER; setPadding(0, shell.ctx.dp(6), 0, 0) })
        setOnClickListener { MapsHost.requestPermission() }
    }
    /** Supplies the speed-camera card; null = placeholder. */
    var cameraCard: ((CarShell) -> View)? = null

    const val BLITZER = "de.blitzer.plus"

    /** Opens a phone app in the split's app pane (set by the split view currently built). */
    private var open: ((String) -> Unit)? = null
    private var blitzerHost: CarAppHost? = null

    /** Settings changed: rebuild the split; hosted apps keep running on their displays. */
    fun reset(shell: CarShell) {
        blitzerHost?.disconnect(); blitzerHost = null
        shell.invalidate(CarShell.Screen.SPLIT)
    }

    /** After a navigation start: with Blitzer.de as the big view, Maps opens in the app pane. */
    fun navigated(shell: CarShell) {
        if (SettingsScreen.choice(shell.ctx, SettingsScreen.MAIN_VIEW) == "blitzer") open?.invoke(MapsHost.MAPS)
    }

    /** Blitzer.de's own car layout; its phone app or GlassDrive's camera screen if it refuses. */
    private fun blitzerPane(shell: CarShell): View {
        val car = AppsScreen.discover(shell.ctx).firstOrNull { it.pkg == BLITZER }?.car
            ?: return CameraScreen.view(shell)
        val host = CarAppHost(shell.ctx, car, shell.log).also { blitzerHost?.disconnect(); blitzerHost = it }
        return CarAppView(shell.ctx, host) {
            if (MapsHost.permitted) MapsView(shell.ctx, shell.log, BLITZER) { CameraScreen.view(shell) }
            else CameraScreen.view(shell)
        }
    }

    /**
     * Coolwalk-like: big pane (Maps or Blitzer.de) and a side column (media card, latest message,
     * speed cameras). Tapping the media card swaps the column for the real media app; the big pane
     * shrinks next to it but stays attached (its app display only resizes, navigation continues).
     */
    fun view(shell: CarShell): View {
        val ctx = shell.ctx
        val row = Glass.hbox(ctx, Gravity.NO_GRAVITY).apply { setPadding(ctx.dp(7), ctx.dp(14), ctx.dp(7), ctx.dp(14)) }
        fun pane() = FrameLayout(ctx).apply { background = Glass.panel(ctx, 30); clipToOutline = true }
        val main = pane()
        val blitzerMain = SettingsScreen.choice(ctx, SettingsScreen.MAIN_VIEW) == "blitzer"
        main.addView((if (blitzerMain) blitzerPane(shell) else mainPane?.invoke(shell)) ?: Glass.vbox(ctx, Gravity.CENTER).apply {
            addView(Glass.icon(ctx, R.drawable.ic_nav, 64f, Glass.BLUE))
            addView(Glass.text(ctx, "Karte", 24f, light = true).apply { gravity = Gravity.CENTER; setPadding(0, ctx.dp(10), 0, 0) })
        }, FrameLayout.LayoutParams(-1, -1))

        val side = Glass.vbox(ctx)
        val app = Glass.vbox(ctx).apply { visibility = View.GONE }
        val appBody = pane()
        val appHeader = Glass.hbox(ctx).apply { setPadding(0, 0, 0, ctx.dp(8)) }
        app.addView(appHeader)
        app.addView(appBody, Glass.lp(Glass.MATCH, 0, 1f))
        val appViews = HashMap<String, View>()

        fun lp(v: View, weight: Float) = Glass.lp(0, Glass.MATCH, weight).apply { marginStart = ctx.dp(7); marginEnd = ctx.dp(7) }.also { v.layoutParams = it }
        fun collapse() { app.visibility = View.GONE; side.visibility = View.VISIBLE; lp(main, 1.75f); shell.log("split: card layout") }
        fun expand(pkg: String) {
            val apps = paneApps(shell, blitzerMain)
            appHeader.removeAllViews()
            appHeader.addView(Glass.icon(ctx, R.drawable.ic_close, 24f, Glass.TEXT).apply { Glass.pressable(this, 24) { collapse() } }, Glass.lp(ctx.dp(56), ctx.dp(56)))
            apps.forEach { (p, label) ->
                appHeader.addView(Glass.text(ctx, label, 16f, bold = true).apply {
                    gravity = Gravity.CENTER; setPadding(ctx.dp(16), 0, ctx.dp(16), 0)
                    Glass.pressable(this, 24, strong = p == pkg) { expand(p) }
                }, Glass.lp(Glass.WRAP, ctx.dp(56)).apply { marginStart = ctx.dp(8) })
            }
            val v = appViews.getOrPut(pkg) {
                if (MapsHost.permitted) MapsView(ctx, shell.log, pkg) { NowPlayingCard.full(shell) }
                else NowPlayingCard.full(shell)
            }
            appBody.removeAllViews()
            appBody.addView(v, FrameLayout.LayoutParams(-1, -1))
            side.visibility = View.GONE; app.visibility = View.VISIBLE
            lp(main, 1f); lp(app, 1.6f)
            shell.log("split: $pkg next to ${if (blitzerMain) "Blitzer.de" else "Maps"}")
        }
        open = { expand(it) }

        side.addView(NowPlayingCard.mini(shell).apply {
            setOnClickListener {
                val apps = paneApps(shell, blitzerMain).map { it.first }
                val playing = MediaHub.packageName
                (playing?.takeIf { it in apps } ?: apps.firstOrNull())?.let { expand(it) } ?: shell.show(CarShell.Screen.MUSIC)
            }
        }, Glass.lp(Glass.MATCH, ctx.dp(86)))
        side.addView(messageCard(shell), Glass.lp(Glass.MATCH, 0, 1f).apply { topMargin = ctx.dp(12) })
        side.addView(cameraCard?.invoke(shell) ?: Glass.hbox(ctx).apply {
            setPadding(ctx.dp(16), ctx.dp(12), ctx.dp(16), ctx.dp(12)); background = Glass.panel(ctx, 24)
            addView(Glass.icon(ctx, R.drawable.ic_camera, 26f, Glass.ORANGE))
            addView(Glass.text(ctx, "Blitzer-Warner aus", 16f, Glass.TEXT_DIM).apply { setPadding(ctx.dp(12), 0, 0, 0) })
        }, Glass.lp(Glass.MATCH, Glass.WRAP).apply { topMargin = ctx.dp(12) })

        // media closer to the driver (left) like Android Auto's "Medien näher am Fahrer"
        val order = if (SettingsScreen.choice(ctx, SettingsScreen.SIDE) == "left") listOf(side, app, main) else listOf(main, app, side)
        order.forEach { row.addView(it) }
        lp(side, 1f); lp(app, 1.6f); lp(main, 1.75f)
        if (blitzerMain && MapsHost.pendingNav != null) expand(MapsHost.MAPS)
        return row
    }

    /** Apps the pane can show: installed media apps, plus Maps while Blitzer.de is the big view. */
    private fun paneApps(shell: CarShell, blitzerMain: Boolean): List<Pair<String, String>> {
        val media = AppsScreen.discover(shell.ctx).filter { it.media != null }.map { it.pkg to it.label }
        val maps = if (blitzerMain && MapsHost.mapsInstalled(shell.ctx)) listOf(MapsHost.MAPS to "Maps") else emptyList()
        return maps + media
    }

    /** Latest message; rebinds itself on notification changes (the split screen stays, so a hosted app keeps running). */
    private fun messageCard(shell: CarShell): View {
        val ctx = shell.ctx
        val title = Glass.text(ctx, "", 17f, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(ctx.dp(10), 0, 0, 0) }
        val body = Glass.text(ctx, "", 16f, Glass.TEXT_DIM).apply { maxLines = 4; ellipsize = TextUtils.TruncateAt.END; setPadding(0, ctx.dp(8), 0, 0) }
        var key: String? = null
        val card = Glass.vbox(ctx).apply {
            setPadding(ctx.dp(18), ctx.dp(14), ctx.dp(18), ctx.dp(14))
            addView(Glass.hbox(ctx).apply { addView(Glass.icon(ctx, R.drawable.ic_chat, 22f, Glass.YELLOW)); addView(title) })
            addView(body)
            Glass.pressable(this, 24) { key?.let { InboxScreens.selected = it }; shell.show(CarShell.Screen.MESSAGES) }
        }
        val bind = {
            val m = NotificationHub.messages().firstOrNull()
            key = m?.key
            title.text = m?.title ?: "Keine Nachrichten"
            body.text = m?.text ?: ""
        }
        card.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { NotificationHub.onChange += bind; bind() }
            override fun onViewDetachedFromWindow(v: View) { NotificationHub.onChange -= bind }
        })
        return card
    }
}
