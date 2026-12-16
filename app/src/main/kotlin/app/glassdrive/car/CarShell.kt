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
import app.glassdrive.ui.Backdrop
import app.glassdrive.ui.Badge
import app.glassdrive.ui.GlassButton
import app.glassdrive.ui.GlassDrawable
import app.glassdrive.ui.GlassPanel
import app.glassdrive.ui.Label
import app.glassdrive.ui.Theme
import app.glassdrive.ui.dp
import app.glassdrive.ui.roundButton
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
 * Frame of the car UI: a slim rail on the left (clock, home, music, messages, assistant), the
 * current page, and two layers on top: banners (12e) and sheets (queue, pickers). Rebuilt as a
 * whole when light/dark or the effect level changes; the open page survives that.
 */
@SuppressLint("ViewConstructor")
class CarShell(ctx: Context, startPage: String) : FrameLayout(ctx) {
    private val main = Handler(Looper.getMainLooper())
    val backdrop = Backdrop(ctx)
    private val content = FrameLayout(ctx)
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

    init {
        addView(backdrop, LayoutParams(-1, -1))
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(rail(), LinearLayout.LayoutParams(ctx.dp(RAIL_DP), -1))
        row.addView(content, LinearLayout.LayoutParams(0, -1, 1f))
        backdrop.addView(row, LayoutParams(-1, -1))
        addView(sheetLayer, LayoutParams(-1, -1))
        addView(bannerLayer, LayoutParams(-1, -1))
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
        unobserve += MediaHub.observe { updateCover() }
        unobserve += CarState.onKeys { code, action -> key(code, action) }
        unobserve += NotifyHub.observe { setUnread(NotifyHub.unread) }
        // no banner on the messages page itself: the list shows the new message right away
        unobserve += NotifyHub.onBanner { m -> if (current != PAGE_MESSAGES) banner.show(m) }
        unobserve += Assist.observe { p -> updateAssistPill(p) }
        setUnread(NotifyHub.unread)
        tickClock()
        updateCover()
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
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, c.dp(Space.M), 0, c.dp(Space.M))
        }
        clock = Label(c, Tokens.Type.NUMERIC).apply { gravity = Gravity.CENTER; fontFeatureSettings = "tnum" }
        col.addView(clock, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = c.dp(Space.M) })
        for ((id, icon) in listOf(PAGE_HOME to R.drawable.gd_grid, PAGE_MUSIC to R.drawable.gd_music, PAGE_MESSAGES to R.drawable.gd_messages, PAGE_MAPS to R.drawable.gd_nav)) {
            val b = roundButton(c, icon, Tokens.Touch.MAIN, GlassButton.Style.QUIET) { show(id) }
            railButtons[id] = b
            val holder = FrameLayout(c).apply { clipChildren = false }
            holder.addView(b, LayoutParams(c.dp(Tokens.Touch.MAIN), c.dp(Tokens.Touch.MAIN), Gravity.CENTER))
            if (id == PAGE_MESSAGES) holder.addView(messagesBadge.apply { count(0) }, LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
            col.addView(holder, LinearLayout.LayoutParams(c.dp(Tokens.Touch.MAIN), c.dp(Tokens.Touch.MAIN)).apply { bottomMargin = c.dp(Space.S) })
        }
        col.addView(View(c), LinearLayout.LayoutParams(1, 0, 1f))
        // the assistant: biggest, always in the same place under the thumb
        col.addView(roundButton(c, R.drawable.gd_mic, Tokens.Touch.MAIN, GlassButton.Style.PRIMARY) { CarActions.assistant(context) },
            LinearLayout.LayoutParams(c.dp(Tokens.Touch.MAIN), c.dp(Tokens.Touch.MAIN)))
        val panel = GlassPanel(c, Tokens.Radius.XL, GlassDrawable.Tone.NORMAL)
        panel.addView(col)
        val wrap = FrameLayout(c).apply { setPadding(c.dp(Space.XS), c.dp(Space.XS), 0, c.dp(Space.XS)); clipToPadding = false }
        wrap.addView(panel, LayoutParams(-1, -1))
        return wrap
    }

    private fun tickClock() {
        val cal = Calendar.getInstance()
        clock.text = "%d:%02d".format(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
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
            PAGE_SETTINGS -> CarSettingsPage(this)
            PAGE_MAPS -> MapsPage(this)
            else -> HomePage(this)
        }
    }

    fun show(id: String, animate: Boolean = true) {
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
        p.shown()
        updateCover()
    }

    fun back(): Boolean {
        if (sheetLayer.visibility == VISIBLE) { closeSheet(); return true }
        if (pages[current]?.back() == true) return true
        if (current != PAGE_HOME) { show(PAGE_HOME); return true }
        return false
    }

    private fun updateCover() {
        val wants = pages[current]?.wantsCover == true
        val t = MediaHub.now?.track
        val key = if (wants && t?.art != null) t.artKey + Theme.palette.name else null
        if (key == coverKey) return
        coverKey = key
        backdrop.setCover(if (key != null) coverFor(t!!.art!!, key) else null)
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
        const val RAIL_DP = 104
        const val PAGE_HOME = "home"; const val PAGE_MUSIC = "music"; const val PAGE_MESSAGES = "messages"; const val PAGE_SETTINGS = "settings"; const val PAGE_MAPS = "maps"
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
