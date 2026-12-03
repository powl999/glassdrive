package app.glassdrive.car

import app.glassdrive.R
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import app.glassdrive.car.Glass.dp
import app.glassdrive.notify.NotificationHub

/**
 * Root of the car screen: navigation rail on the left, the current screen, banner layer on top.
 * Everything runs on the main thread of the car display's [android.app.Presentation].
 */
class CarShell(val ctx: Context, val log: (String) -> Unit = {}) {

    enum class Screen(val icon: Int, val label: String, val tint: Int) {
        HOME(R.drawable.ic_home, "Home", Glass.TEXT),
        SPLIT(R.drawable.ic_split, "Split", Glass.BLUE),
        MUSIC(R.drawable.ic_music, "Apps", Glass.PINK),
        MESSAGES(R.drawable.ic_chat, "Nachrichten", Glass.YELLOW),
        NOTIFICATIONS(R.drawable.ic_bell, "Mitteilungen", Glass.GREEN),
        CAMERAS(R.drawable.ic_camera, "Blitzer", Glass.ORANGE),
        SETTINGS(R.drawable.ic_settings, "Einstellungen", Glass.GREY),
    }

    val root = FrameLayout(ctx)
    private val content = FrameLayout(ctx)
    private val rail = Glass.vbox(ctx, Gravity.CENTER_HORIZONTAL)
    private val railButtons = HashMap<Screen, View>()
    private val badges = HashMap<Screen, TextView>()
    val banner = Banner(this)
    private val screens = HashMap<Screen, View>()
    var current = Screen.HOME
        private set
    /** Extra screens provided by features (Blitzer, Melo, Maps): build on first show. */
    val factories = HashMap<Screen, (CarShell) -> View>()
    private val onHub = { updateBadges() }
    private val onBanner = { item: NotificationHub.Item ->
        if (SettingsScreen.enabled(ctx, SettingsScreen.BANNERS)) banner.show(item)
        if (item.isMessage && SettingsScreen.enabled(ctx, SettingsScreen.READ_ALOUD)) Speech.say(ctx, "${item.title} schreibt: ${item.text}")
    }
    private var undoFeatures: List<() -> Unit> = emptyList()

    /** Notification centre: slides in over the current screen (which keeps running), toggled from the rail. */
    private val scrim = View(ctx).apply { setBackgroundColor(0x22000000); visibility = View.GONE; setOnClickListener { toggleDrawer(false) } }
    private val drawer = object : FrameLayout(ctx) {
        override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean { removeCallbacks(autoClose); postDelayed(autoClose, 30_000); return super.dispatchTouchEvent(e) }
    }.apply { background = Glass.overlay(ctx, 30); visibility = View.GONE; isClickable = true; clipToOutline = true }
    val drawerOpen get() = drawer.visibility == View.VISIBLE
    /** Like AA: the shade goes away on its own when not touched. */
    private val autoClose = Runnable { toggleDrawer(false) }

    init {
        root.addView(Glass.backdrop(ctx))
        
        // Rail on left (Android Auto style)
        val row = Glass.hbox(ctx, Gravity.NO_GRAVITY)
        rail.setPadding(0, ctx.dp(14), 0, ctx.dp(14))
        rail.background = Glass.panel(ctx, 30)
        Screen.entries.forEach { s -> 
            rail.addView(railButton(s), Glass.lp(ctx.dp(84), 0, 1f).apply { topMargin = ctx.dp(2) })
        }
        rail.addView(Glass.icon(ctx, R.drawable.ic_mic, 30f, Glass.BLUE).apply {
            Glass.pressable(this, 30, strong = true) { Voice.command(this@CarShell) }
        }, Glass.lp(ctx.dp(72), ctx.dp(72)).apply { topMargin = ctx.dp(8) })
        
        // Content area (SPLIT default)
        val splitRoot = FrameLayout(ctx).apply { 
            background = Glass.panel(ctx, 30); clipToOutline = true 
        }
        content.addView(splitRoot, FrameLayout.LayoutParams(-1, -1))
        
        row.addView(rail, Glass.lp(ctx.dp(96), Glass.MATCH).apply { setMargins(ctx.dp(14), ctx.dp(14), 0, ctx.dp(14)) })
        row.addView(content, Glass.lp(0, Glass.MATCH, 1f))
        
        root.addView(row)
        root.addView(scrim, FrameLayout.LayoutParams(-1, -1))
        root.addView(drawer, FrameLayout.LayoutParams(ctx.dp(420), -1, Gravity.END).apply { setMargins(0, ctx.dp(14), ctx.dp(14), ctx.dp(14)) })
        root.addView(banner.view,FrameLayout.LayoutParams(ctx.dp(620), Glass.WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = ctx.dp(16) })
        
        NotificationHub.onChange += onHub
        NotificationHub.onNew += onBanner
        undoFeatures = listOf(CameraScreen.install(this), CallScreen.install(this))
        
        // Build SPLIT screen by default
        val splitView = SplitScreen.view(this)
        splitRoot.addView(splitView, FrameLayout.LayoutParams(-1, -1))
        updateBadges()
    }

    private fun railButton(s: Screen): View {
        val box = FrameLayout(ctx)
        val col = Glass.vbox(ctx, Gravity.CENTER)
        col.addView(Glass.icon(ctx, s.icon, 28f, s.tint))
        col.addView(Glass.text(ctx, s.label, 13f, Glass.TEXT_DIM).apply { gravity = Gravity.CENTER; setPadding(0, ctx.dp(4), 0, 0) })
        box.addView(col, FrameLayout.LayoutParams(-1, -1))
        val badge = Glass.text(ctx, "", 13f, Glass.TEXT, bold = true).apply {
            gravity = Gravity.CENTER; visibility = View.GONE
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = ctx.dp(10).toFloat(); setColor(Glass.RED) }
            setPadding(ctx.dp(6), ctx.dp(2), ctx.dp(6), ctx.dp(2))
        }
        box.addView(badge, FrameLayout.LayoutParams(Glass.WRAP, Glass.WRAP, Gravity.TOP or Gravity.END).apply { setMargins(0, ctx.dp(6), ctx.dp(10), 0) })
        badges[s] = badge
        Glass.pressable(box, 22) {
            if (s == Screen.SPLIT && SplitScreen.expandedMode) { SplitScreen.setExpanded(this, false); return@pressable }
            show(s)
        }
        box.background = null
        railButtons[s] = box
        return box
    }

    fun toggleDrawer(open: Boolean = !drawerOpen) {
        if (open == drawerOpen) { if (open) fillDrawer(); return }
        if (drawerOpen && open) { fillDrawer(); return }
        log("notification centre ${if (open) "open" else "closed"}")
        val w = ctx.dp(600).toFloat()
        if (open) {
            fillDrawer()
            drawer.translationX = w; drawer.visibility = View.VISIBLE; scrim.visibility = View.VISIBLE
            drawer.animate().translationX(0f).setDuration(200).start()
            drawer.removeCallbacks(autoClose); drawer.postDelayed(autoClose, 30_000)
        } else {
            scrim.visibility = View.GONE
            drawer.animate().translationX(w).setDuration(180).withEndAction { drawer.visibility = View.GONE; drawer.removeAllViews() }.start()
        }
        railButtons[Screen.NOTIFICATIONS]?.background = if (open) Glass.panel(ctx, 22, strong = true) else null
    }

    private fun fillDrawer() {
        drawer.removeAllViews()
        drawer.addView(InboxScreens.inbox(this), FrameLayout.LayoutParams(-1, -1).apply { marginEnd = ctx.dp(56) })
        drawer.addView(Glass.icon(ctx, R.drawable.ic_close, 24f, Glass.TEXT).apply { Glass.pressable(this, 28) { toggleDrawer(false) } },
            FrameLayout.LayoutParams(ctx.dp(56), ctx.dp(56), Gravity.TOP or Gravity.END).apply { setMargins(0, ctx.dp(12), ctx.dp(12), 0) })
    }

    fun show(s: Screen) {
        if (s == Screen.NOTIFICATIONS || s == Screen.MESSAGES) { toggleDrawer(); return }
        if (drawerOpen) toggleDrawer(false)
        if (s != current || content.childCount == 0) log("screen: ${s.label}")
        current = s
        if (s == Screen.SETTINGS) screens.remove(s) // shows live status
        val v = screens.getOrPut(s) { build(s) }
        content.removeAllViews()
        (v.parent as? android.view.ViewGroup)?.removeView(v)
        content.addView(v, FrameLayout.LayoutParams(-1, -1))
        railButtons.forEach { (k, b) -> b.background = if (k == s) Glass.panel(ctx, 22, strong = true) else null }
    }

    /** Starts navigation; the Maps feature replaces this to show it in the car's map pane. */
    var navigator: (String) -> Unit = { dest ->
        if (app.glassdrive.maps.MapsHost.permitted) app.glassdrive.maps.MapsHost.navigate(ctx, dest)
        else runCatching { ctx.startActivity(Voice.mapsIntent(dest)) }.onFailure { log("maps: $it") }
    }

    fun navigate(dest: String) { log("navigate: $dest"); navigator(dest); show(Screen.SPLIT) }

    /** Drops a cached screen so it is rebuilt on next show (e.g. after data changed). */
    fun invalidate(s: Screen) { screens.remove(s); if (current == s) show(s) }

    private fun build(s: Screen): View = factories[s]?.invoke(this) ?: when (s) {
        Screen.HOME -> HomeScreen.view(this)
        Screen.SPLIT -> SplitScreen.view(this)
        Screen.MESSAGES -> InboxScreens.inbox(this)
        Screen.NOTIFICATIONS -> InboxScreens.notifications(this)
        Screen.MUSIC -> app.glassdrive.apps.AppsScreen.view(this)
        Screen.SETTINGS -> SettingsScreen.view(this)
        else -> placeholder(s)
    }

    private val appHosts = ArrayList<app.glassdrive.apps.CarAppHost>()
    fun trackHost(h: app.glassdrive.apps.CarAppHost) { appHosts += h }

    /** Melo hosted through the Car App Library, or null when Melo (or its car service) is missing. */
    fun melo(full: Boolean): View? {
        val comp = app.glassdrive.apps.CarAppView.findMelo(ctx, full) ?: return null
        val host = app.glassdrive.apps.CarAppHost(ctx, comp, log).also { appHosts += it }
        return app.glassdrive.apps.CarAppView(ctx, host) { NowPlayingCard.full(this) }
    }

    private fun placeholder(s: Screen): View = Glass.vbox(ctx, Gravity.CENTER).apply {
        addView(Glass.icon(ctx, s.icon, 64f, s.tint))
        addView(Glass.text(ctx, s.label, 26f, light = true).apply { setPadding(0, ctx.dp(12), 0, 0) })
        addView(Glass.text(ctx, "kommt bald", 16f, Glass.TEXT_DIM).apply { setPadding(0, ctx.dp(6), 0, 0) })
    }

    private fun updateBadges() {
        val msgs = NotificationHub.messages().size
        val all = NotificationHub.all().size
        listOf(Screen.MESSAGES to msgs, Screen.NOTIFICATIONS to all).forEach { (s, n) ->
            badges[s]?.apply { text = if (n > 9) "9+" else "$n"; visibility = if (n > 0) View.VISIBLE else View.GONE }
        }
        screens.remove(Screen.MESSAGES)
        if (current == Screen.MESSAGES) show(current)
        if (drawerOpen) fillDrawer()
    }

    fun dispose() {
        NotificationHub.onChange -= onHub
        NotificationHub.onNew -= onBanner
        banner.dispose()
        undoFeatures.forEach { it() }
        appHosts.forEach { it.disconnect() }
    }
}
