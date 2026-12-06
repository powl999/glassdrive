package app.glassdrive.car

import app.glassdrive.R
import android.content.Context
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextClock
import app.glassdrive.car.Glass.dp
import app.glassdrive.notify.MediaHub
import app.glassdrive.notify.NotificationHub

/**
 * Root of the car screen, laid out like Android Auto: a slim rail on the left (clock, home, apps,
 * mic), then either the dashboard (big media card left, map right) or an open app with the map
 * pushed to a narrow column on the right. The banner layer sits on top.
 */
class CarShell(val ctx: Context, val log: (String) -> Unit = {}) {

    enum class Screen(val icon: Int, val label: String, val tint: Int) {
        HOME(R.drawable.ic_home, "Home", Glass.TEXT),
        MUSIC(R.drawable.ic_apps, "Apps", Glass.TEXT),
        MESSAGES(R.drawable.ic_bell, "Mitteilungen", Glass.TEXT),
        CAMERAS(R.drawable.ic_camera, "Blitzer", Glass.TEXT),
        SETTINGS(R.drawable.ic_settings, "Einstellungen", Glass.TEXT),
    }

    val root = FrameLayout(ctx)
    private val content = FrameLayout(ctx)
    private val rail = Glass.vbox(ctx, Gravity.CENTER_HORIZONTAL)
    private val railButtons = HashMap<Screen, View>()
    val banner = Banner(this)
    private val screens = HashMap<Screen, View>()
    /** The map slot; moved between dashboard (wide) and app layout (narrow). */
    val map by lazy { MapPane(this) }
    var current = Screen.HOME
        private set
    private var backHandler: (() -> Unit)? = null

    fun handleBack() { backHandler?.invoke() ?: showLauncher() }
    fun setBackHandler(handler: (() -> Unit)?) { backHandler = handler }
    /** Extra screens provided by features (Blitzer): built on first show. */
    val factories = HashMap<Screen, (CarShell) -> View>()
    private val onBanner = { item: NotificationHub.Item ->
        if (SettingsScreen.enabled(ctx, SettingsScreen.BANNERS)) banner.show(item)
        if (item.isMessage && SettingsScreen.enabled(ctx, SettingsScreen.READ_ALOUD)) Speech.say(ctx, "${item.title} schreibt: ${item.text}")
    }
    // the messages screen is cached; rebuild it when notifications change in the background so
    // returning to it never shows a stale list
    private val onNotificationsChanged = { invalidate(Screen.MESSAGES) }
    private var undoFeatures: List<() -> Unit> = emptyList()

    private val artBg = ImageView(ctx).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        alpha = 0.72f
        if (Build.VERSION.SDK_INT >= 31) setRenderEffect(RenderEffect.createBlurEffect(36f, 36f, Shader.TileMode.CLAMP))
    }
    private val artScrim = View(ctx).apply { setBackgroundColor(0x55070D18.toInt()) }
    private val onArt: (MediaHub.NowPlaying?) -> Unit = { np ->
        val bm = np?.art
        if (bm != null) artBg.setImageBitmap(bm) else artBg.setImageDrawable(null)
        artBg.visibility = if (bm != null) View.VISIBLE else View.GONE
    }

    init {
        root.addView(Glass.backdrop(ctx))
        root.addView(artBg, FrameLayout.LayoutParams(-1, -1))
        root.addView(artScrim, FrameLayout.LayoutParams(-1, -1))
        val row = Glass.hbox(ctx, Gravity.NO_GRAVITY)
        rail.background = Glass.panel(ctx, 30, strong = true)
        rail.setPadding(ctx.dp(6), ctx.dp(16), ctx.dp(6), ctx.dp(14))
        rail.elevation = ctx.dp(10).toFloat()
        rail.addView(Glass.vbox(ctx, Gravity.CENTER_HORIZONTAL).apply {
            setPadding(ctx.dp(4), ctx.dp(4), ctx.dp(4), ctx.dp(4))
            addView(TextClock(ctx).apply {
                format24Hour = "HH:mm"; format12Hour = "HH:mm"; textSize = 21f; gravity = Gravity.CENTER
                setTextColor(Glass.TEXT); typeface = android.graphics.Typeface.create("sans-serif-medium", 0)
            })
            addView(TextClock(ctx).apply {
                format24Hour = "EEE d."; format12Hour = "EEE d."; textSize = 11f; gravity = Gravity.CENTER
                setTextColor(Glass.TEXT_DIM); setPadding(0, ctx.dp(2), 0, 0)
            })
        }, Glass.lp(Glass.MATCH, Glass.WRAP))
        rail.addView(View(ctx), Glass.lp(1, 0, 1f))
        listOf(Screen.HOME, Screen.MUSIC, Screen.MESSAGES).forEach { s -> rail.addView(railButton(s), Glass.lp(ctx.dp(60), ctx.dp(60)).apply { topMargin = ctx.dp(10) }) }
        rail.addView(View(ctx), Glass.lp(1, 0, 1f))
        rail.addView(railButton(Screen.SETTINGS), Glass.lp(ctx.dp(52), ctx.dp(52)))
        rail.addView(Glass.glassIcon(ctx, R.drawable.ic_mic, 60, Glass.BLUE).apply {
            Glass.pressable(this, 30, bare = true) {
                runCatching {
                    ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VOICE_COMMAND).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }.onFailure { Voice.command(this@CarShell) }
            }
        }, Glass.lp(ctx.dp(60), ctx.dp(60)).apply { topMargin = ctx.dp(10) })
        row.addView(rail, Glass.lp(ctx.dp(78), Glass.MATCH).apply { setMargins(ctx.dp(12), ctx.dp(12), ctx.dp(12), ctx.dp(12)) })
        row.addView(content, Glass.lp(0, Glass.MATCH, 1f))
        root.addView(row)
        root.addView(banner.view, FrameLayout.LayoutParams(ctx.dp(620), Glass.WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = ctx.dp(14) })
        NotificationHub.onNew += onBanner
        NotificationHub.onChange += onNotificationsChanged
        MediaHub.onChange += onArt
        onArt(MediaHub.current)
        undoFeatures = listOf(CameraScreen.install(this))
        show(Screen.HOME)
    }

    private fun railButton(s: Screen): View = FrameLayout(ctx).apply {
        addView(Glass.icon(ctx, s.icon, if (s == Screen.SETTINGS) 24f else 28f, Glass.TEXT_DIM), FrameLayout.LayoutParams(-1, -1))
        Glass.pressable(this, 30, bare = true) { show(s) }
        railButtons[s] = this
    }

    fun showLauncher() {
        screens.remove(Screen.MUSIC)
        show(Screen.MUSIC)
    }

    fun show(s: Screen) {
        if (s != current || content.childCount == 0) log("screen: ${s.label}")
        current = s
        if (s != Screen.MUSIC) backHandler = null
        if (s == Screen.SETTINGS) screens.remove(s) // shows live status
        content.removeAllViews()
        (map.parent as? android.view.ViewGroup)?.removeView(map)
        map.shrunk = s != Screen.HOME
        val v = if (s == Screen.HOME) dashboard() else withMap(screens.getOrPut(s) { build(s) })
        (v.parent as? android.view.ViewGroup)?.removeView(v)
        content.addView(v, FrameLayout.LayoutParams(-1, -1))
        railButtons.forEach { (k, b) ->
            val on = k == s || (k == Screen.MUSIC && s !in listOf(Screen.HOME, Screen.SETTINGS, Screen.MESSAGES))
            b.background = if (on) Glass.panel(ctx, 30, strong = true) else null
            ((b as FrameLayout).getChildAt(0) as Glass.Icon).let { it.set(k.icon, if (on) Glass.TEXT else Glass.TEXT_DIM) }
        }
    }

    /** Home: big now-playing card on the left, the map on the right (Android Auto's dashboard). */
    private fun dashboard(): View = Glass.hbox(ctx, Gravity.NO_GRAVITY).apply {
        setPadding(0, ctx.dp(12), ctx.dp(12), ctx.dp(12))
        addView(NowPlayingCard.dashboard(this@CarShell), Glass.lp(0, Glass.MATCH, 1f))
        addView(map, Glass.lp(0, Glass.MATCH, 1.55f).apply { marginStart = ctx.dp(12) })
    }

    /** An app or screen fills the middle; the map shrinks into a column on the right. */
    private fun withMap(v: View): View = Glass.hbox(ctx, Gravity.NO_GRAVITY).apply {
        setPadding(0, ctx.dp(12), ctx.dp(12), ctx.dp(12))
        (v.parent as? android.view.ViewGroup)?.removeView(v)
        val box = FrameLayout(ctx).apply { background = Glass.panel(ctx, 28); clipToOutline = true; addView(v, FrameLayout.LayoutParams(-1, -1)) }
        addView(box, Glass.lp(0, Glass.MATCH, 1f))
        addView(map, Glass.lp(ctx.dp(330), Glass.MATCH).apply { marginStart = ctx.dp(12) })
    }

    /** Starts navigation; shows it in the map pane when Maps runs there. */
    var navigator: (String) -> Unit = { dest ->
        if (app.glassdrive.maps.MapsHost.permitted) { map.select(app.glassdrive.maps.MapsHost.MAPS); app.glassdrive.maps.MapsHost.navigate(ctx, dest) }
        else runCatching { ctx.startActivity(Voice.mapsIntent(dest)) }.onFailure { log("maps: $it") }
    }

    fun navigate(dest: String) { log("navigate: $dest"); navigator(dest); show(Screen.HOME) }

    /** Drops a cached screen so it is rebuilt on next show (e.g. after data changed). */
    fun invalidate(s: Screen) { screens.remove(s); if (current == s) show(s) }

    private fun build(s: Screen): View = factories[s]?.invoke(this) ?: when (s) {
        Screen.MESSAGES -> InboxScreens.view(this)
        Screen.MUSIC -> app.glassdrive.apps.AppsScreen.view(this)
        Screen.SETTINGS -> SettingsScreen.view(this)
        else -> View(ctx)
    }

    private val appHosts = ArrayList<app.glassdrive.apps.CarAppHost>()
    fun trackHost(h: app.glassdrive.apps.CarAppHost) { appHosts += h }

    fun dispose() {
        NotificationHub.onNew -= onBanner
        NotificationHub.onChange -= onNotificationsChanged
        banner.dispose()
        undoFeatures.forEach { it() }
        appHosts.forEach { it.disconnect() }
        map.dispose()
    }
}
