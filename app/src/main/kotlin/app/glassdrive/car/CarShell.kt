package app.glassdrive.car

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.glassdrive.R
import app.glassdrive.assist.Assist
import app.glassdrive.core.design.Tokens
import app.glassdrive.core.design.Tokens.Space
import app.glassdrive.core.wire.GdWire
import app.glassdrive.media.MediaHub
import app.glassdrive.notify.NotifyHub
import app.glassdrive.ui.pressable
import app.glassdrive.ui.Backdrop
import app.glassdrive.ui.Badge
import app.glassdrive.ui.GlassButton
import app.glassdrive.ui.GlassDrawable
import app.glassdrive.ui.GlassPanel
import app.glassdrive.ui.Label
import app.glassdrive.ui.Theme
import app.glassdrive.ui.dp
import app.glassdrive.ui.roundButton
import app.glassdrive.ui.emptyState
import java.util.Calendar

/** One screen of the car UI. */
interface CarPage {
    val view: View
    /** Show the blurred cover of the current song behind this page. */
    val wantsCover: Boolean get() = false
    fun shown() {}
    fun hidden() {}
    /** Back key / gesture: true if the page handled it (e.g. closed a sub view). */
    fun back(): Boolean = false
}

/**
 * Frame of the car UI, laid out like Android Auto: a slim rail on the left (clock, home, music,
 * messages, assistant, app grid), the current app as the big card, and, on wide radios, a side
 * column with two small cards of what else runs (map, media, messages). Two layers on top:
 * banners (12e) and sheets (queue, pickers). Rebuilt as a whole when light/dark or the effect
 * level changes; the open page survives that.
 */
@SuppressLint("ViewConstructor")
class CarShell(ctx: Context, startPage: String) : FrameLayout(ctx) {
    private val main = Handler(Looper.getMainLooper())
    val backdrop = Backdrop(ctx)
    private val content = FrameLayout(ctx)
    /** Holds [content]; in the split screen [content] sits in a glass card, like an app in AA. */
    private val mainArea = FrameLayout(ctx)
    private val mainCard = GlassPanel(ctx, Tokens.Radius.XL)
    /** Side column of the split screen (AA "Coolwalk"): one card, left or right (setting). */
    private val side = FrameLayout(ctx)
    private val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
    private val railView: View
    private val mediaCard by lazy { MediaCard(this) }
    private val settings = app.glassdrive.GdApp.of(ctx).settings
    /** The one live map (one virtual display): moved between the big card and the side column. */
    private var mapView: View? = null
    private var mapSlot: FrameLayout? = null
    val bannerLayer = FrameLayout(ctx)
    private val sheetLayer = FrameLayout(ctx)
    private val pages = HashMap<String, CarPage>()
    private val railButtons = HashMap<String, GlassButton>()
    var current: String = ""; private set
    private lateinit var clock: Label
    private val messagesBadge = Badge(ctx)
    private var unobserve = ArrayList<() -> Unit>()
    private var coverKey: String? = null
    private lateinit var assistPill: GlassPanel
    private lateinit var assistPillText: Label

    // rail recents: declared before init, rail() fills them
    private var recentBox: LinearLayout? = null
    private var recentMax = 5
    private var recentSize = Tokens.Touch.MAIN
    private var recentGap = 0
    private val recentButtons = HashMap<String, GlassButton>()
    private var navAlt: GlassButton? = null
    private var dateLabel: Label? = null
    private var weatherIcon: android.widget.ImageView? = null
    private var weatherTemp: Label? = null
    private var weatherRow: View? = null

    init {
        addView(backdrop, LayoutParams(-1, -1))
        railView = rail()
        mainArea.addView(content, LayoutParams(-1, -1))
        side.visibility = GONE
        arrangeRow()
        addView(sheetLayer, LayoutParams(-1, -1))
        addView(bannerLayer, LayoutParams(-1, -1))
        // calls float on top of everything, top centre (Paul 17.12.: telephone)
        app.glassdrive.phone.CallState.start(ctx)
        // an app opened on the phone leaves the car screen (Paul 17.12.)
        app.glassdrive.maps.MapsHost.onPhoneOpen = { pkg -> handToPhone(pkg) }
        app.glassdrive.maps.MapsHost.watchPhoneStarts(ctx)
        Weather.observe { showWeather() }
        settings.observe { k ->
            when (k) {
                "homeCard" -> { cardHidden = settings.homeCard == "off"; layoutSide() }
                "clockBig", "showDate", "showWeather" -> { applyClockStyle(); tickClockOnce() }
            }
        }
        addView(CallBar(ctx), LayoutParams(ctx.dp(520), -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = ctx.dp(Space.M) })
        // assistant phase pill (12f): bottom centre, calm glass, only while the assistant runs
        assistPillText = Label(ctx, Tokens.Type.LABEL).apply {
            setPadding(ctx.dp(Space.M), ctx.dp(Space.S), ctx.dp(Space.M), ctx.dp(Space.S))
        }
        assistPill = GlassPanel(ctx, Tokens.Radius.PILL, GlassDrawable.Tone.FLOAT).apply {
            addView(assistPillText, LayoutParams(-2, -2).apply { gravity = Gravity.CENTER })
            visibility = GONE
        }
        addView(assistPill, LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            .apply { bottomMargin = ctx.dp(Space.L) })
        sheetLayer.visibility = GONE
        show(startPage, animate = false)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // build the app grid in the background: the first grid tap took ~450 ms instead of ~150 ms (PC 18.12.)
        postDelayed({
            if (!pages.containsKey(PAGE_APPS)) {
                val p = page(PAGE_APPS)
                (p as? HomePage)?.prewarm()
                if (p.view.parent == null) content.addView(p.view, LayoutParams(-1, -1))
                // INVISIBLE gets measured and laid out once (not drawn, no touches), then GONE
                if (current != PAGE_APPS) { p.view.visibility = INVISIBLE; postDelayed({ if (current != PAGE_APPS) p.view.visibility = GONE }, 600) }
            }
        }, 1500)
        unobserve += MediaHub.observe { updateCover(); updateRailMusic() }
        unobserve += CarState.onKeys { code, action -> key(code, action) }
        unobserve += NotifyHub.observe { setUnread(NotifyHub.unread) }
        // no banner on the messages page itself: the list shows the new message right away
        unobserve += NotifyHub.onBanner { m -> if (current != PAGE_MESSAGES) banner.show(m) }
        unobserve += Assist.observe { p -> updateAssistPill(p) }
        unobserve += settings.observe { k ->
            if (k in app.glassdrive.Settings.LAYOUT_KEYS) { appFull = settings.appLayout == "full"; arrangeRow(); layoutSide() }
        }
        setUnread(NotifyHub.unread)
        applyClockStyle()
        tickClock()
        updateCover(); updateRailMusic()
    }

    override fun onDetachedFromWindow() {
        unobserve.forEach { it() }; unobserve.clear()
        main.removeCallbacksAndMessages(null)
        pages.values.forEach { it.hidden() }
        super.onDetachedFromWindow()
    }

    // ------------------------------------------------------------------ rail

    private fun rail(): View {
        val c = context
        // short radios (480 dp): smaller buttons and gaps, so all eight fit (Paul 17.12.: phone button added)
        val dm = c.resources.displayMetrics
        val short = dm.heightPixels / dm.density < 560
        // Paul 17.12.: "die Seitenleisten-Icons sind sehr groß" - smaller than the 56 dp rule, AA-like
        val big = if (short) 44 else 48
        val mic = if (short) 48 else 52
        val small = if (short) 40 else 44
        val gap = c.dp(Space.XS)
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, c.dp(if (short) Space.XS else Space.M), 0, c.dp(if (short) Space.XS else Space.M))
        }
        // clock block (Paul 17.12.: "Uhr schöner, plus Wetter und Datum"): big time, date, weather
        clock = Label(c, Tokens.Type.HEADLINE).apply { gravity = Gravity.CENTER; fontFeatureSettings = "tnum"; typeface = android.graphics.Typeface.create(typeface, 600, false) }
        col.addView(clock, LinearLayout.LayoutParams(-1, -2))
        dateLabel = Label(c, Tokens.Type.MICRO, Label.Role.SECONDARY).apply { gravity = Gravity.CENTER }
        col.addView(dateLabel, LinearLayout.LayoutParams(-1, -2))
        val wx = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; visibility = GONE }
        weatherIcon = android.widget.ImageView(c).apply { imageTintList = android.content.res.ColorStateList.valueOf(Theme.palette(c).textSecondary) }
        weatherTemp = Label(c, Tokens.Type.CAPTION, Label.Role.SECONDARY)
        wx.addView(weatherIcon, LinearLayout.LayoutParams(c.dp(14), c.dp(14)).apply { rightMargin = c.dp(3) })
        wx.addView(weatherTemp)
        weatherRow = wx
        col.addView(wx, LinearLayout.LayoutParams(-1, -2).apply { topMargin = c.dp(2) })
        col.addView(View(c), LinearLayout.LayoutParams(1, gap + c.dp(if (short) 0 else Space.XS)))
        for ((id, icon) in listOf(PAGE_MESSAGES to R.drawable.gd_messages, PAGE_PHONE to R.drawable.gd_phone, PAGE_HOME to R.drawable.gd_nav)) {
            val b = roundButton(c, icon, big, GlassButton.Style.QUIET) { railTap(id) }
            railButtons[id] = b
            val holder = FrameLayout(c).apply { clipChildren = false }
            holder.addView(b, LayoutParams(c.dp(big), c.dp(big), Gravity.CENTER))
            if (id == PAGE_MESSAGES) holder.addView(messagesBadge.apply { count(0) }, LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
            col.addView(holder, LinearLayout.LayoutParams(c.dp(big), c.dp(big)).apply { bottomMargin = gap })
            if (id == PAGE_HOME) {
                val alt = roundButton(c, R.drawable.gd_nav, 36, GlassButton.Style.QUIET) { settings.prevNavApp.takeIf { it.isNotEmpty() }?.let { setNavApp(it) } }
                navAlt = alt
                col.addView(alt, LinearLayout.LayoutParams(c.dp(36), c.dp(36)).apply { bottomMargin = gap })
            }
        }
        // apps last used in GlassDrive, newest on top (Paul 17.12.: "so 5 Stück")
        // like AA: the playing music app and the apps used last sit under the fixed buttons, as many as fit
        col.addView(View(c).apply { setBackgroundColor(Theme.palette(c).divider) }, LinearLayout.LayoutParams(c.dp(28), c.dp(1)).apply { bottomMargin = gap })
        recentBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        recentSize = small; recentGap = gap
        val hDp = dm.heightPixels / dm.density
        val g = gap / dm.density
        val fixedDp = (if (short) 12 else 32) + 26 + 34 + 3 * (big + g) + 36 + g + 12 + mic + g + 2 * small + 16
        recentMax = ((hDp - fixedDp) / (small + g)).toInt().coerceIn(1, 5)
        col.addView(recentBox, LinearLayout.LayoutParams(-2, -2))
        updateRecent()
        col.addView(View(c), LinearLayout.LayoutParams(1, 0, 1f))
        // the assistant: biggest, always in the same place under the thumb
        col.addView(roundButton(c, R.drawable.gd_mic, mic, GlassButton.Style.PRIMARY) { assistant() }.apply {
            // Paul 17.12.: "mal das, mal das" - long press starts the other assistant
            pressable(glass, onLongClick = { assistant(other = true) }) { assistant() }
        },
            LinearLayout.LayoutParams(c.dp(mic), c.dp(mic)).apply { bottomMargin = gap })
        // the app grid ("launcher"), at the bottom like in Android Auto
        val apps = roundButton(c, R.drawable.gd_grid, small, GlassButton.Style.QUIET) { gridTap() }.apply {
            pressable(glass, onLongClick = { show(PAGE_APPS) }) { gridTap() }
        }
        railButtons[PAGE_APPS] = apps
        col.addView(apps, LinearLayout.LayoutParams(c.dp(small), c.dp(small)).apply { bottomMargin = c.dp(Space.XS) })
        // back to the radio's own launcher (NeoKit: speed, apps, sound) - AA's "exit" button
        col.addView(roundButton(c, R.drawable.gd_radio, small, GlassButton.Style.QUIET) {
            app.glassdrive.link.Status.session?.sendControl("t" to "radioHome")
        }, LinearLayout.LayoutParams(c.dp(small), c.dp(small)))
        // like Android Auto: the rail sits on the background, no card around it; the map button wears
        // the real icon of the navigation app (Maps, Blitzer.de ...)
        updateRailNav()
        return col
    }

    private fun applyClockStyle() {
        clock.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, (context.resources.displayMetrics.density * if (settings.clockBig) 24 else 17))
        dateLabel?.visibility = if (settings.showDate) VISIBLE else GONE
        if (!settings.showWeather) weatherRow?.visibility = GONE else showWeather()
    }

    private fun tickClockOnce() {
        val cal = Calendar.getInstance()
        clock.text = "%d:%02d".format(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
    }

    private fun showWeather() {
        if (!settings.showWeather) return
        val w = Weather.now ?: return
        weatherIcon?.setImageResource(w.icon); weatherTemp?.text = "${w.tempC}°"; weatherRow?.visibility = VISIBLE
    }

    private fun tickClock() {
        val cal = Calendar.getInstance()
        clock.text = "%d:%02d".format(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
        dateLabel?.text = java.text.SimpleDateFormat("EE d. MMM", java.util.Locale.GERMANY).format(cal.time).replace(".,", ",")
        if (settings.showWeather) { Weather.refresh(context); showWeather() }
        val toNextMinute = 60_000L - (cal.get(Calendar.SECOND) * 1000L + cal.get(Calendar.MILLISECOND))
        main.postDelayed({ tickClock() }, toNextMinute + 50)
    }

    fun setUnread(n: Int) = messagesBadge.count(n)

    private val banner = Banner(this)
    fun showBanner(m: app.glassdrive.notify.NotifyHub.Msg) = banner.show(m)

    /** Opens one message (from a banner); [reply] scrolls to the replies. */
    fun openMessage(key: String, reply: Boolean) {
        show(PAGE_MESSAGES)
        (pages[PAGE_MESSAGES] as? MessagesPage)?.select(key, reply)
    }

    // ------------------------------------------------------------------ pages

    private fun page(id: String): CarPage = pages.getOrPut(id) {
        when (id) {
            PAGE_MUSIC -> MusicPage(this)
            PAGE_MESSAGES -> MessagesPage(this)
            PAGE_PHONE -> PhonePage(this)
            PAGE_SETTINGS -> CarSettingsPage(this)
            PAGE_APPS -> HomePage(this)
            else -> if (id.startsWith(APP_PREFIX)) AppPage(this, id.removePrefix(APP_PREFIX)) else DashboardPage(this)
        }
    }

    /** Opens a phone app on the car screen (next to the map, or full width - setting). */
    fun openApp(pkg: String) { trace("open app $pkg"); noteRecent(pkg); show(APP_PREFIX + pkg) }

    /** Who opened an app (Paul 17.12.: Melo kommt nach dem Schließen wieder) - class.method of the callers. */
    private fun trace(what: String) = app.glassdrive.util.L.i("shell", "$what <- ${Throwable().stackTrace.drop(2).take(3).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}" }}")


    private fun noteRecent(pkg: String) {
        if (NavApps.isNav(context, pkg)) return
        app.glassdrive.media.MediaHub.markUsed(pkg)
        settings.recentApps = (listOf(pkg) + settings.recentApps.filter { it != pkg }).take(8)
        updateRecent()
    }

    private fun updateRecent() {
        val box = recentBox ?: return
        box.removeAllViews(); recentButtons.clear()
        val pm = context.packageManager
        val s = context.dp(recentSize)
        // only apps opened in GlassDrive; the playing music app has its card (Paul 17.12.)
        val list = settings.recentApps.distinct()
            .filter { !NavApps.isNav(context, it) && pm.getLaunchIntentForPackage(it) != null }.take(recentMax)
        for (pkg in list) {
            val icon = runCatching { pm.getApplicationIcon(pkg) }.getOrNull() ?: continue
            val b = roundButton(context, R.drawable.gd_grid, recentSize, GlassButton.Style.QUIET) {
                if (sideApp == pkg || current == APP_PREFIX + pkg) closeOrShrink(pkg) else openSideApp(pkg)
            }
            b.setAppIcon(icon)
            b.setOnLongClickListener { settings.recentApps = settings.recentApps - pkg; updateRecent(); true }
            recentButtons[pkg] = b
            box.addView(b, LinearLayout.LayoutParams(s, s).apply { bottomMargin = recentGap })
        }
        markRecent()
    }

    private fun markRecent() {
        for ((pkg, b) in recentButtons) b.selectedState = sideApp == pkg || current == APP_PREFIX + pkg
    }

    /** Tap on the open app's rail icon: a full app gets small again, a small one goes back to the map. */
    private fun closeOrShrink(pkg: String) {
        when {
            current == APP_PREFIX + pkg && appFull -> { appFull = false; layoutSide() }
            current == APP_PREFIX + pkg -> show(PAGE_HOME)
            else -> closeSideApp()
        }
    }

    fun show(page: String, animate: Boolean = true) {
        // a navigation app takes the map's place instead of opening as an app (Paul 17.12.: Blitzer.de)
        if (page.startsWith(APP_PREFIX) && NavApps.isNav(context, page.removePrefix(APP_PREFIX))) { setNavApp(page.removePrefix(APP_PREFIX)); return }
        val id = if (page == PAGE_MAPS) PAGE_HOME else page
        if (id == current) { if (id != PAGE_HOME) page(id).back(); return }
        val old = pages[current]
        val p = page(id)
        old?.hidden()
        current = id
        lastPage = id
        if (p.view.parent == null) content.addView(p.view, LayoutParams(-1, -1))
        for (v in pages.values) if (v !== p) v.view.visibility = GONE
        p.view.visibility = VISIBLE
        if (animate && Theme.glass.backdrop) {
            p.view.alpha = 0f
            p.view.animate().alpha(1f).setDuration(Tokens.Motion.NORMAL).setInterpolator(Theme.interpolator(Tokens.Motion.DECELERATE)).start()
        } else p.view.alpha = 1f
        railButtons.forEach { (k, b) -> b.selectedState = k == id }
        markRecent()
        layoutSide()
        p.shown()
        updateCover()
    }

    /** Swaps the navigation app in the map's place; the old one gets its display released. */
    /** Nav app views kept alive while swapped out: swapping back is instant (Paul 17.12.: "schneller tauschen"). */
    private val navViews = HashMap<String, View>()

    fun setNavApp(pkg: String) {
        val old = settings.navApp
        if (pkg != old) {
            settings.navApp = pkg
            settings.prevNavApp = old
            mapView?.let { (it.parent as? android.view.ViewGroup)?.removeView(it); navViews[old] = it }
            mapView = navViews.remove(pkg)
            updateRailNav()
        }
        // Paul 17.12.: the second nav button closes everything open like the first one
        goHome()
        if (current == PAGE_HOME) { layoutSide(); pages[PAGE_HOME]?.shown() } else show(PAGE_HOME)
    }

    private fun updateRailNav() {
        val pm = context.packageManager
        runCatching { pm.getApplicationIcon(settings.navApp) }.getOrNull()
            ?.let { railButtons[PAGE_HOME]?.setAppIcon(it) }
        // the other nav app right under it: one tap swaps Maps <-> Blitzer.de
        val alt = settings.prevNavApp.takeIf { it.isNotEmpty() && it != settings.navApp }
        val icon = alt?.let { runCatching { pm.getApplicationIcon(it) }.getOrNull() }
        navAlt?.let { b -> if (icon != null) { b.setAppIcon(icon); b.visibility = VISIBLE } else b.visibility = GONE }
    }

    fun back(): Boolean {
        if (sheetLayer.visibility == VISIBLE) { closeSheet(); return true }
        if (pages[current]?.back() == true) return true
        if (current != PAGE_HOME) { show(PAGE_HOME); return true }
        return false
    }

    private var railMusicPkg: String? = null

    /** Like AA: the music button shows the icon of the app that plays (or the note when none). */
    private fun updateRailMusic() {
        val pkg = MediaHub.now?.pkg
        if (pkg == railMusicPkg) return
        railMusicPkg = pkg
        updateRecent()
    }

    private fun updateCover() {
        val wants = pages[current]?.wantsCover == true
        val t = MediaHub.now?.track
        val key = if (wants && t?.art != null) t.artKey + Theme.palette.name else null
        if (key == coverKey) return
        coverKey = key
        backdrop.setCover(if (key != null) coverFor(t!!.art!!, key) else null)
    }

    // ------------------------------------------------------------------ split screen

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != oldw) post { layoutSide(); if (current == PAGE_HOME) pages[PAGE_HOME]?.shown() }
    }

    /** True when the radio is wide enough for the big card plus the side column. */
    val split: Boolean get() = sideWidthPx() > 0

    private fun sideWidthPx(half: Boolean = false): Int {
        if (width == 0) return 0
        val d = resources.displayMetrics.density
        val contentDp = width / d - RAIL_DP
        if (contentDp < SPLIT_MIN_DP) return 0
        // a phone app beside the map gets half the width: both must stay usable (Paul 17.12.)
        if (half) return (contentDp * 0.5f * d).toInt()
        val f = when (settings.sideSize) { "s" -> 0.30f; "l" -> 0.44f; else -> SIDE_FRACTION }
        return ((contentDp * f).coerceIn(SIDE_MIN_DP.toFloat(), SIDE_MAX_DP.toFloat() * if (settings.sideSize == "l") 1.25f else 1f) * d).toInt()
    }

    /** Phone apps full width instead of beside the map (setting, toggled on the app page). */
    private var appFull = settings.appLayout == "full"

    /** Split screen from the music card: this app runs beside the big map on the start page. */
    private var sideApp: String? = null

    fun toggleAppFull() { appFull = !appFull; layoutSide() }

    /** Rail: the nav button shrinks a full-screen app back beside the map (Paul 17.12.), the music
     *  button opens the playing app like the music card does. */
    /** Music card beside the map folded away (nav button on the start page, or setting). */
    private var cardHidden = settings.homeCard == "off"

    /** Mic button: the chosen assistant. Claude runs as its voice overlay in the app pane beside the map. */
    fun assistant(other: Boolean = false) {
        val claude = app.glassdrive.maps.MapsHost.CLAUDE
        // Paul 17.12.: short press Google / Gemini, long press Claude
        val useClaude = other
        if (useClaude && context.packageManager.getLaunchIntentForPackage(claude) != null) {
            app.glassdrive.audio.AudioLink.hold = true   // the mic must be free (only one capture at a time)
            if (sideApp == claude) closeSideApp()   // a fresh voice session each time
            openSideApp(claude)
            pressVoice(claude, 0)
        } else {
            if (sideApp == claude) closeSideApp()
            CarActions.assistant(context)
        }
        hint(if (useClaude) "Claude hört zu" else "Google hört zu", R.drawable.gd_mic)
    }

    /** Claude opens on its chat screen: press its voice button (accessibility), retried while it loads. */
    private fun pressVoice(pkg: String, tries: Int) {
        if (tries > 16 || sideApp != pkg) return
        main.postDelayed({
            val id = app.glassdrive.maps.MapsHost.displayIdOf(pkg)
            val ok = id != null && app.glassdrive.maps.TypeService.click(id) { l -> l.contains("voice", true) || l.contains("sprach", true) }
            if (ok) app.glassdrive.util.L.i("shell", "claude voice started") else pressVoice(pkg, tries + 1)
        }, 600)
    }

    /**
     * A message's app with that chat: the app opens beside the map, then the notification's own tap
     * target is sent onto its car display (launch display), so the conversation itself shows.
     */
    fun openFromMessage(pkg: String, open: android.app.PendingIntent?) {
        if (sideApp == pkg) closeSideApp()
        openSideApp(pkg)
        if (open == null) return
        fun send(tries: Int) {
            main.postDelayed({
                val id = app.glassdrive.maps.MapsHost.displayIdOf(pkg)
                if (id == null) { if (tries < 10) send(tries + 1); return@postDelayed }
                val o = android.app.ActivityOptions.makeBasic().setLaunchDisplayId(id)
                if (android.os.Build.VERSION.SDK_INT >= 34) o.setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                runCatching { open.send(context, 0, null, null, null, null, o.toBundle()) }
                    .onFailure { app.glassdrive.util.L.w("shell", "open chat: ${it.javaClass.simpleName}") }
            }, 700)
        }
        send(0)
    }

    fun goHome() {
        val big = current.takeIf { it.startsWith(APP_PREFIX) }?.removePrefix(APP_PREFIX)
        val side = sideApp
        sideApp = null
        if (settings.homeCard == "on") cardHidden = false
        if (current != PAGE_HOME) show(PAGE_HOME) else layoutSide()
        big?.let { closeApp(it) }
        side?.takeIf { it != big }?.let { closeApp(it) }
    }

    /**
     * Grid button like Android Auto's dashboard button (Paul 18.12.): on the start page it switches
     * between the map in full screen and map + music card (an app beside the map folds away too);
     * in the grid it goes back to the map; anywhere else it opens the grid. Long press: always the grid.
     */
    private fun gridTap() {
        // Paul 18.12.: one button, one cycle — map fullscreen → music card → app grid → map fullscreen
        when {
            current == PAGE_APPS -> {
                goHome(); cardHidden = true; layoutSide()
                if (!gridHintShown) { gridHintShown = true; hint("Karte im Vollbild · nochmal tippen: Musik", R.drawable.gd_grid) }
            }
            current == PAGE_HOME && cardHidden && sideApp == null -> { cardHidden = false; layoutSide() }
            else -> show(PAGE_APPS)
        }
    }
    private var gridHintShown = false

    private fun railTap(id: String) {
        app.glassdrive.util.L.i("shell", "rail tap $id on $current side=$sideApp")
        when {
            // Paul 17.12.: the nav button (Maps / Blitzer.de) always goes back to map + music card: every
            // open app (big page and the one beside the map, which used to come back behind a big one),
            // grid, settings, messages close; the music card stays
            // Paul 17.12.: nav button again with nothing open = back inside the nav app (route, search, menu);
            // if that leaves the app, it comes straight back
            id == PAGE_HOME && current == PAGE_HOME && sideApp == null && !cardHidden -> settings.navApp.let { nav ->
                app.glassdrive.maps.MapsHost.back(nav) { app.glassdrive.maps.MapsHost.ensureRunning(context, nav) }
            }
            id == PAGE_HOME -> goHome()
            id == PAGE_MUSIC && MediaHub.now?.pkg != null -> openMusicApp()
            else -> show(id)
        }
    }

    /** Music card tap: the playing app next to the map (AA split), or GlassDrive's music page. */
    fun openMusicApp() {
        trace("music app")
        val pkg = MediaHub.now?.pkg
        val launchable = pkg != null && context.packageManager.getLaunchIntentForPackage(pkg) != null
        if (settings.musicTap == "split" && split && launchable) {
            sideApp = pkg
            if (current != PAGE_HOME) show(PAGE_HOME) else layoutSide()
        } else if (launchable && settings.musicTap == "split") openApp(pkg!!)
        else show(PAGE_MUSIC)
    }

    /** [pkg] next to the big map on the start page (split screen). */
    fun openSideApp(pkg: String) {
        trace("open side app $pkg")
        noteRecent(pkg)
        if (!split || context.packageManager.getLaunchIntentForPackage(pkg) == null) { openApp(pkg); return }
        sideApp = pkg
        if (current != PAGE_HOME) show(PAGE_HOME) else layoutSide()
    }

    fun closeSideApp() { val p = sideApp; sideApp = null; layoutSide(); if (p != null) closeApp(p) }

    /** [pkg] leaves the car screen for good: its display is released and the app belongs to the phone again. */
    fun closeApp(pkg: String) {
        if (pkg == app.glassdrive.maps.MapsHost.CLAUDE) app.glassdrive.audio.AudioLink.hold = false
        appViews.remove(pkg)?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
        pages.remove(APP_PREFIX + pkg)?.let { p -> p.hidden(); content.removeView(p.view) }
        app.glassdrive.maps.MapsHost.releaseApp(pkg)
    }

    /** One live view per phone app (one display each), moved between page and side card like the map. */
    private val appViews = HashMap<String, View>()

    fun appInto(pkg: String, slot: FrameLayout) {
        val v = appViews[pkg]
        if (v != null && v.parent === slot) return
        slot.removeAllViews()
        val view = v ?: if (!app.glassdrive.maps.MapsHost.permitted) MapsPage.mapOrHint(context) { appInto(pkg, slot) }
            else app.glassdrive.maps.MapsView(context, { app.glassdrive.util.L.i("apps", it) }, pkg) {
                emptyState(context, R.drawable.gd_error, "App startet nicht", "Die App ließ sich auf dem Auto-Bildschirm nicht öffnen.")
            }.also { appViews[pkg] = it }
        (view.parent as? android.view.ViewGroup)?.removeView(view)
        slot.addView(view, LayoutParams(-1, -1))
    }

    /** Slim head above a phone app: icon + name, one action ([icon]) and close. */
    /**
     * Gboard does not come up on the apps' car displays: GlassDrive's own keyboard types the text,
     * which goes into the app's focused field (paste + enter, so umlauts work too).
     */
    /** The phone's user opened [pkg] there: take it off the car screen and show it on the phone. */
    private fun handToPhone(pkg: String) {
        if (NavApps.isNav(context, pkg)) {
            navViews.remove(pkg)?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
            if (pkg == settings.navApp) {
                mapView?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
                mapView = null
                app.glassdrive.maps.MapsHost.releaseApp(pkg)
                mapSlot?.let { slot ->
                    slot.removeAllViews()
                    slot.addView(GlassButton(context, R.drawable.gd_nav, "Karte zurückholen", GlassButton.Style.PRIMARY, Tokens.Touch.MAIN) { mapInto(slot) },
                        LayoutParams(-2, context.dp(Tokens.Touch.MAIN), Gravity.CENTER))
                }
            } else app.glassdrive.maps.MapsHost.releaseApp(pkg)
        } else {
            if (sideApp == pkg) { sideApp = null; layoutSide() }
            if (current == APP_PREFIX + pkg) show(PAGE_HOME)
            closeApp(pkg)
        }
        app.glassdrive.maps.MapsHost.showOnPhone(context, pkg)
    }

    fun typeInto(pkg: String) {
        if (!app.glassdrive.maps.TypeService.ready) { hint("Am Handy: Bedienungshilfen > GlassDrive Tastatur einschalten", R.drawable.gd_keyboard); return }
        openSheet(CarKeyboard(context, "Text eingeben", reply = false) { t -> closeSheet(); app.glassdrive.maps.MapsHost.typeText(context, pkg, t) }, 0.72f)
    }

    fun appHead(pkg: String, icon: Int, onAction: () -> Unit, onClose: () -> Unit): View {
        val pm = context.packageManager
        val head = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(Space.S), context.dp(2), context.dp(Space.XS), context.dp(2))
        }
        // back inside the app (Paul 17.12.: "Back-Button oben in die Leiste"); its last screen closes it
        head.addView(roundButton(context, R.drawable.gd_chevron_left, 32, GlassButton.Style.QUIET) { app.glassdrive.maps.MapsHost.back(pkg) { onClose() } },
            LinearLayout.LayoutParams(context.dp(32), context.dp(32)).apply { rightMargin = context.dp(Space.XS) })
        runCatching { pm.getApplicationIcon(pkg) }.getOrNull()?.let { d ->
            head.addView(android.widget.ImageView(context).apply { setImageDrawable(d) },
                LinearLayout.LayoutParams(context.dp(Tokens.IconSize.S), context.dp(Tokens.IconSize.S)).apply { rightMargin = context.dp(Space.XS) })
        }
        val name = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
        head.addView(Label(context, Tokens.Type.MICRO, Label.Role.SECONDARY).apply { text = name; maxLines = 1 }, LinearLayout.LayoutParams(0, -2, 1f))
        // slim strip, not a bar (Paul 17.12.: "riesiger grauer Balken ist zu aufdringlich")
        val bs = context.dp(32)
        head.addView(roundButton(context, R.drawable.gd_keyboard, 32, GlassButton.Style.QUIET) { typeInto(pkg) }, LinearLayout.LayoutParams(bs, bs).apply { rightMargin = context.dp(Space.XS) })
        head.addView(roundButton(context, icon, 32, GlassButton.Style.QUIET, onAction), LinearLayout.LayoutParams(bs, bs))
        head.addView(roundButton(context, R.drawable.gd_close, 32, GlassButton.Style.QUIET, onClose), LinearLayout.LayoutParams(bs, bs).apply { leftMargin = context.dp(Space.XS) })
        return head
    }

    /** Glass card with [pkg]'s app beside the map: small head with name, "big" and close. */
    private fun sideAppCard(pkg: String): View {
        val panel = GlassPanel(context, Tokens.Radius.XL)
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        col.addView(appHead(pkg, R.drawable.gd_mirror, { sideApp = null; openApp(pkg) }, { closeSideApp() }), LinearLayout.LayoutParams(-1, -2))
        val slot = FrameLayout(context).apply { clipToOutline = true }
        col.addView(slot, LinearLayout.LayoutParams(-1, 0, 1f))
        panel.addView(col, LayoutParams(-1, -1))
        appInto(pkg, slot)
        return panel
    }

    /** Side column on the left: only the start page follows the setting; every other page sits left
     *  with the map on the right (Paul 17.12.: "App-Raster und Apps alles auf der linken Seite"). */
    private val sideLeft get() = current == PAGE_HOME && settings.mediaSide == "left"
    private var arrangedLeft: Boolean? = null

    /** rail | main | side, or rail | side | main when the side column is set to the left. */
    private fun arrangeRow() {
        arrangedLeft = sideLeft
        row.removeAllViews()
        row.addView(railView, LinearLayout.LayoutParams(context.dp(RAIL_DP), -1))
        val sideLp = LinearLayout.LayoutParams(side.layoutParams?.width ?: 0, -1)
        val mainLp = LinearLayout.LayoutParams(0, -1, 1f)
        if (sideLeft) { row.addView(side, sideLp); row.addView(mainArea, mainLp) }
        else { row.addView(mainArea, mainLp); row.addView(side, sideLp) }
        val m = context.dp(Space.M)
        side.setPadding(if (sideLeft) m else 0, m, if (sideLeft) 0 else m, m)
        if (row.parent == null) backdrop.addView(row, LayoutParams(-1, -1))
    }

    /**
     * What the side column shows next to the current page (one card, Paul 17.12.): the home page
     * (big map) gets the media card, music and messages get the map. Grid and settings stay full width.
     */
    private fun layoutSide() {
        markRecent()
        // Paul 17.12.: every other page only pushes the map to the side (like AA); a phone app may
        // take the full width (setting / button on the app page)
        val card = when {
            current == PAGE_HOME -> if (sideApp != null) CARD_APP else if (cardHidden) null else CARD_MEDIA
            current.startsWith(APP_PREFIX) && appFull -> null
            else -> CARD_MAP
        }
        val w = sideWidthPx(half = card == CARD_APP)
        if (arrangedLeft != sideLeft) arrangeRow()
        setCarded(w > 0 && current != PAGE_HOME && card != null)
        side.removeAllViews()
        if (w == 0 || card == null) {
            side.visibility = GONE
            if (current != PAGE_HOME) releaseMap()
            return
        }
        (side.layoutParams as LinearLayout.LayoutParams).width = w + context.dp(Space.M)
        side.visibility = VISIBLE
        if (card == CARD_MAP) side.addView(mapCard(), LayoutParams(-1, -1))
        else if (card == CARD_APP) side.addView(sideAppCard(sideApp!!), LayoutParams(-1, -1))
        else {
            if (current != PAGE_HOME) releaseMap()
            (mediaCard.parent as? android.view.ViewGroup)?.removeView(mediaCard)
            side.addView(mediaCard, LayoutParams(-1, -1))
        }
        side.requestLayout()
    }

    /** Puts the current app into a glass card (split screen) or lets it fill the area. */
    private fun setCarded(on: Boolean) {
        val inCard = content.parent === mainCard
        if (on == inCard) return
        (content.parent as? android.view.ViewGroup)?.removeView(content)
        mainArea.removeAllViews()
        if (on) {
            mainCard.removeAllViews()
            mainCard.addView(content, LayoutParams(-1, -1))
            mainArea.setPadding(context.dp(Space.M), context.dp(Space.M), context.dp(Space.M), context.dp(Space.M))
            mainArea.addView(mainCard, LayoutParams(-1, -1))
        } else {
            mainArea.setPadding(0, 0, 0, 0)
            mainArea.addView(content, LayoutParams(-1, -1))
        }
    }

    /** A glass card holding the live map (or its hint); tapping the hint area does nothing special. */
    fun mapCard(): View {
        val panel = GlassPanel(context, Tokens.Radius.XL)
        val slot = FrameLayout(context).apply { clipToOutline = true }
        panel.addView(slot, LayoutParams(-1, -1))
        mapInto(slot)
        return panel
    }

    /** Puts the map into [slot], taking it out of wherever it was (only one map display exists). */
    fun mapInto(slot: FrameLayout) {
        // already there: do not take it out and back in (that recreates the surface for nothing)
        if (mapView != null && mapView?.parent === slot) { mapSlot = slot; return }
        mapSlot = slot
        slot.removeAllViews()
        val v = mapView ?: MapsPage.mapOrHint(context, settings.navApp, { mapView = null; mapSlot?.let { s -> s.postDelayed({ mapInto(s) }, 1500) } })
            .also { if (it is app.glassdrive.maps.MapsView) mapView = it }
        (v.parent as? android.view.ViewGroup)?.removeView(v)
        slot.addView(v, LayoutParams(-1, -1))
        // keyboard for the map app's search field (Paul 17.12.: "ich brauche ein Keyboard")
        if (v is app.glassdrive.maps.MapsView && settings.navApp == app.glassdrive.maps.MapsHost.MAPS) slot.addView(roundButton(context, R.drawable.gd_keyboard, Tokens.Touch.MIN, GlassButton.Style.SECONDARY) { typeInto(settings.navApp) },
            LayoutParams(context.dp(Tokens.Touch.MIN), context.dp(Tokens.Touch.MIN), Gravity.TOP or Gravity.END).apply { setMargins(0, context.dp(72), context.dp(Space.S), 0) })   // not over Maps' Start button
    }

    private fun releaseMap() {
        mapView?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
        mapSlot = null
    }

    // ------------------------------------------------------------------ sheets

    /** Opens a panel from the right over a dimmed page; back or a tap beside it closes it. */
    fun openSheet(body: View, widthFraction: Float = 0.46f) {
        sheetLayer.removeAllViews()
        val scrim = View(context).apply { setBackgroundColor(Theme.palette.scrim); alpha = 0f }
        scrim.setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_UP) closeSheet(); true }
        sheetLayer.addView(scrim, LayoutParams(-1, -1))
        val panel = GlassPanel(context, Tokens.Radius.XL, GlassDrawable.Tone.FLOAT)
        panel.addView(body, LayoutParams(-1, -1))
        val w = (width * widthFraction).toInt().coerceAtLeast(context.dp(360))
        sheetLayer.addView(panel, LayoutParams(w, -1, Gravity.END).apply { setMargins(0, context.dp(Space.S), context.dp(Space.S), context.dp(Space.S)) })
        sheetLayer.visibility = VISIBLE
        val fast = !Theme.glass.backdrop
        scrim.animate().alpha(1f).setDuration(if (fast) 0 else Tokens.Motion.NORMAL).start()
        panel.translationX = w.toFloat()
        panel.animate().translationX(0f).setDuration(if (fast) 0 else Tokens.Motion.NORMAL).setInterpolator(Theme.interpolator(Tokens.Motion.DECELERATE)).start()
    }

    fun closeSheet() {
        if (sheetLayer.visibility != VISIBLE) return
        val panel = sheetLayer.getChildAt(1)
        val scrim = sheetLayer.getChildAt(0)
        val d = if (Theme.glass.backdrop) Tokens.Motion.FAST + 60 else 0L
        scrim?.animate()?.alpha(0f)?.setDuration(d)?.start()
        panel?.animate()?.translationX(panel.width.toFloat())?.setDuration(d)?.setInterpolator(Theme.interpolator(Tokens.Motion.ACCELERATE))
            ?.withEndAction { sheetLayer.removeAllViews(); sheetLayer.visibility = GONE }?.start()
            ?: run { sheetLayer.removeAllViews(); sheetLayer.visibility = GONE }
    }

    /** Short note at the bottom (e.g. "Nur im Stand"), gone after 2.5 s. */
    fun hint(text: String, icon: Int = R.drawable.gd_info) {
        val pill = GlassPanel(context, Tokens.Radius.PILL, GlassDrawable.Tone.FLOAT)
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(Space.L), context.dp(Space.S), context.dp(Space.L), context.dp(Space.S))
        }
        row.addView(app.glassdrive.ui.Icon(context, icon, Tokens.IconSize.S), LinearLayout.LayoutParams(context.dp(Tokens.IconSize.S), context.dp(Tokens.IconSize.S)).apply { rightMargin = context.dp(Space.S) })
        row.addView(Label(context, Tokens.Type.LABEL).apply { this.text = text })
        pill.addView(row)
        bannerLayer.addView(pill, LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = context.dp(Space.XL) })
        pill.alpha = 0f
        pill.animate().alpha(1f).setDuration(Tokens.Motion.FAST).start()
        main.postDelayed({ pill.animate().alpha(0f).setDuration(Tokens.Motion.NORMAL).withEndAction { bannerLayer.removeView(pill) }.start() }, 2_500)
    }

    // ------------------------------------------------------------------ keys from the radio

    /** 12f: calm pill with the assistant phase (OFF hides it). Main thread. */
    private fun updateAssistPill(p: Assist.Phase) {
        assistPillText.text = when (p) {
            Assist.Phase.OFF -> ""
            Assist.Phase.LISTENING -> "Assistent hört zu…"
            Assist.Phase.SPEAKING -> "Assistent spricht…"
        }
        assistPill.visibility = if (p == Assist.Phase.OFF) GONE else VISIBLE
    }

    private fun key(code: Int, action: Int): Boolean {
        if (action != GdWire.KEY_UP) return code in HANDLED
        when (code) {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> return back()
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> MediaHub.playPause()
            KeyEvent.KEYCODE_MEDIA_NEXT -> MediaHub.next()
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> MediaHub.prev()
            KeyEvent.KEYCODE_VOICE_ASSIST, KeyEvent.KEYCODE_ASSIST, KeyEvent.KEYCODE_SEARCH -> CarActions.assistant(context)
            KeyEvent.KEYCODE_HOME -> show(PAGE_HOME)
            else -> return false
        }
        return true
    }

    companion object {
        const val RAIL_DP = 84
        const val PAGE_HOME = "home"; const val PAGE_MUSIC = "music"; const val PAGE_PHONE = "phone"; const val PAGE_MESSAGES = "messages"; const val PAGE_SETTINGS = "settings"; const val PAGE_MAPS = "maps"
        /** The app grid (was the start page before the AA-like split screen). */
        const val PAGE_APPS = "apps"
        private const val CARD_MAP = "map"; private const val CARD_MEDIA = "media"; private const val CARD_APP = "app"
        const val APP_PREFIX = "app:"
        /** Content width (without rail) from which the side column is shown; below: one card, like AA. */
        const val SPLIT_MIN_DP = 640
        const val SIDE_FRACTION = 0.36f; const val SIDE_MIN_DP = 260; const val SIDE_MAX_DP = 420
        /** Page shown last: kept when the UI is rebuilt (theme change, new radio size). */
        var lastPage = PAGE_HOME

        private val HANDLED = setOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK,
            KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            KeyEvent.KEYCODE_VOICE_ASSIST, KeyEvent.KEYCODE_ASSIST, KeyEvent.KEYCODE_SEARCH, KeyEvent.KEYCODE_HOME)

        private var coverCache: Pair<String, Bitmap>? = null
        fun coverFor(art: Bitmap, key: String): Bitmap {
            coverCache?.let { if (it.first == key) return it.second }
            val b = Backdrop.coverBackground(art, Theme.dark)
            coverCache = key to b
            return b
        }

    }
}
