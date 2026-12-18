package app.glassdrive.car

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Outline
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import app.glassdrive.GdApp
import app.glassdrive.R
import app.glassdrive.core.design.Tokens
import app.glassdrive.core.design.Tokens.Space
import app.glassdrive.media.MediaApps
import app.glassdrive.media.MediaHub
import app.glassdrive.ui.AppIcon
import app.glassdrive.ui.Backdrop
import app.glassdrive.ui.GlassButton
import app.glassdrive.ui.GlassPanel
import app.glassdrive.ui.Icon
import app.glassdrive.ui.Label
import app.glassdrive.ui.ProgressLine
import app.glassdrive.ui.Theme
import app.glassdrive.ui.dp
import app.glassdrive.ui.dpf
import app.glassdrive.ui.roundButton

/** Rounded clip for a view (cover, card background). */
private fun View.round(radiusDp: Int) {
    outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, v.context.dpf(radiusDp)) } }
    clipToOutline = true
}

/** Keeps a child square and centred, as big as the space allows (the cover). */
@SuppressLint("ViewConstructor")
private class CoverBox(ctx: android.content.Context, private val child: View) : FrameLayout(ctx) {
    init { addView(child, LayoutParams(0, 0, Gravity.CENTER)) }
    override fun onMeasure(w: Int, h: Int) {
        val side = minOf(MeasureSpec.getSize(w), MeasureSpec.getSize(h))
        (child.layoutParams as LayoutParams).apply { width = side; height = side }
        super.onMeasure(w, h)
    }
}

/**
 * The media card of the Android-Auto-like start page (Paul, 17.12.: "soll richtig gut aussehen"):
 * one tall glass card beside the map, tinted by the blurred cover, with the big cover, title,
 * artist, a seekable progress line with times and the three buttons. Tap on cover/title opens the
 * full player. Observes the media only while attached.
 */
@SuppressLint("ViewConstructor")
class MediaCard(private val shell: CarShell) : FrameLayout(shell.context) {
    private val ctx = shell.context
    private val main = Handler(Looper.getMainLooper())
    private val tint = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP; round(Tokens.Radius.XL) }
    private val appIcon = AppIcon(ctx, Tokens.IconSize.S)
    private val appName = Label(ctx, Tokens.Type.CAPTION, Label.Role.SECONDARY).oneLine()
    private val cover = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP; round(Tokens.Radius.L); elevation = ctx.dpf(10) }
    private val title = Label(ctx, Tokens.Type.HEADLINE).oneLine()
    private val artist = Label(ctx, Tokens.Type.BODY, Label.Role.SECONDARY).oneLine()
    private val progress = ProgressLine(ctx, 5).apply { onSeek = { MediaHub.seek(it) } }
    private val elapsed = Label(ctx, Tokens.Type.MICRO, Label.Role.TERTIARY).apply { fontFeatureSettings = "tnum" }
    private val remaining = Label(ctx, Tokens.Type.MICRO, Label.Role.TERTIARY).apply { fontFeatureSettings = "tnum"; gravity = Gravity.END }
    private val play = roundButton(ctx, R.drawable.gd_play, Tokens.Touch.MAIN, GlassButton.Style.PRIMARY) { MediaHub.playPause() }
    private val player = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val empty = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
    private var unobserve: (() -> Unit)? = null
    private var tintKey: String? = null

    init {
        val panel = GlassPanel(ctx, Tokens.Radius.XL)
        panel.addView(tint, LayoutParams(-1, -1))
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(Space.L), ctx.dp(Space.M), ctx.dp(Space.L), ctx.dp(Space.M))
        }
        val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(appIcon, LinearLayout.LayoutParams(ctx.dp(Tokens.IconSize.S), ctx.dp(Tokens.IconSize.S)).apply { rightMargin = ctx.dp(Space.XS) })
        head.addView(appName, LinearLayout.LayoutParams(0, -2, 1f))
        player.addView(head, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(Space.M) })
        player.addView(CoverBox(ctx, cover), LinearLayout.LayoutParams(-1, 0, 1f).apply { bottomMargin = ctx.dp(Space.M) })
        player.addView(title)
        player.addView(artist, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(Space.XS) })
        player.addView(progress, LinearLayout.LayoutParams(-1, ctx.dp(28)))
        val times = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        times.addView(elapsed, LinearLayout.LayoutParams(0, -2, 1f)); times.addView(remaining, LinearLayout.LayoutParams(0, -2, 1f))
        player.addView(times, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(Space.XS) })
        val controls = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val btn = ctx.dp(Tokens.Touch.MAIN)
        fun slot(v: View) = FrameLayout(ctx).apply { addView(v, LayoutParams(btn, btn, Gravity.CENTER)) }
        controls.addView(slot(roundButton(ctx, R.drawable.gd_prev, Tokens.Touch.MAIN, GlassButton.Style.QUIET) { MediaHub.prev() }), LinearLayout.LayoutParams(0, btn, 1f))
        controls.addView(play, LinearLayout.LayoutParams(btn, btn))
        controls.addView(slot(roundButton(ctx, R.drawable.gd_next, Tokens.Touch.MAIN, GlassButton.Style.QUIET) { MediaHub.next() }), LinearLayout.LayoutParams(0, btn, 1f))
        player.addView(controls, LinearLayout.LayoutParams(-1, -2))
        col.addView(player, LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(empty, LinearLayout.LayoutParams(-1, 0, 1f))
        panel.addView(col, LayoutParams(-1, -1))
        addView(panel, LayoutParams(-1, -1))
        val open = { shell.openMusicApp() }
        cover.setOnClickListener { open() }
        title.setOnClickListener { open() }
        head.setOnClickListener { open() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        unobserve = MediaHub.observe { render() }
        render()
    }

    override fun onDetachedFromWindow() {
        unobserve?.invoke(); unobserve = null
        main.removeCallbacks(clock)
        super.onDetachedFromWindow()
    }

    /** Times change once a second; the line moves smoothly on its own. */
    private val clock = object : Runnable {
        override fun run() {
            val n = MediaHub.now
            val d = n?.track?.durationMs ?: 0L
            if (n != null) {
                val p = n.position().coerceIn(0, if (d > 0) d else Long.MAX_VALUE)
                elapsed.text = fmt(p)
                remaining.text = if (d > 0) "−" + fmt(d - p) else ""
            }
            main.postDelayed(this, 1_000 - (System.currentTimeMillis() % 1_000) + 10)
        }
    }

    private fun render() {
        main.removeCallbacks(clock)
        val n = MediaHub.now
        val t = n?.track
        if (n == null || t == null) {
            player.visibility = GONE; empty.visibility = VISIBLE
            setTint(null, null)
            renderEmpty()
            return
        }
        player.visibility = VISIBLE; empty.visibility = GONE
        val app = MediaApps.find(ctx, n.pkg)
        appName.text = app?.label ?: runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(n.pkg, 0)).toString() }.getOrDefault(n.pkg)
        appIcon.set(app?.icon?.let { AppIcon.Source.App(it) } ?: AppIcon.Source.Own(R.drawable.gd_music))
        if (t.art != null) cover.setImageBitmap(t.art) else cover.setImageResource(R.drawable.gd_disc)
        cover.imageTintList = if (t.art == null) ColorStateList.valueOf(Theme.palette(ctx).textTertiary) else null
        cover.scaleType = if (t.art == null) ImageView.ScaleType.CENTER_INSIDE else ImageView.ScaleType.CENTER_CROP
        title.text = t.title.ifEmpty { "Unbekannter Titel" }
        artist.text = t.artist
        progress.set(n.position(), t.durationMs, n.playing, n.speed)
        play.setIcon(if (n.playing) R.drawable.gd_pause else R.drawable.gd_play)
        setTint(t.art, t.artKey)
        clock.run()
    }

    /** The card takes on the colours of the cover (blurred, toned to the palette). */
    private fun setTint(art: android.graphics.Bitmap?, key: String?) {
        val k = if (art != null && key != null) key + Theme.palette.name else null
        if (k == tintKey) return
        tintKey = k
        if (art == null) { tint.setImageDrawable(null); return }
        tint.setImageBitmap(Backdrop.coverBackground(art, Theme.dark))
        tint.alpha = if (Theme.glass.backdrop) 0.9f else 0.6f
    }

    private fun renderEmpty() {
        empty.removeAllViews()
        empty.addView(Icon(ctx, R.drawable.gd_music, Tokens.IconSize.XL, Label.Role.TERTIARY), LinearLayout.LayoutParams(ctx.dp(Tokens.IconSize.XL), ctx.dp(Tokens.IconSize.XL)).apply { bottomMargin = ctx.dp(Space.M) })
        if (!MediaHub.hasAccess) {
            empty.addView(Label(ctx, Tokens.Type.HEADLINE).apply { gravity = Gravity.CENTER; text = "Kein Zugriff auf Musik" })
            empty.addView(Label(ctx, Tokens.Type.CAPTION, Label.Role.SECONDARY).apply { gravity = Gravity.CENTER; text = "Auf dem Handy in GlassDrive den Benachrichtigungszugriff erlauben." })
            return
        }
        empty.addView(Label(ctx, Tokens.Type.HEADLINE).apply { gravity = Gravity.CENTER; text = "Keine Musik" }, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = ctx.dp(Space.M) })
        // the player's own icon instead of a generic play symbol: recognisable at a glance
        for (a in MediaApps.suggested(ctx, 3)) {
            val b = GlassButton(ctx, null, a.label) { MediaHub.playFrom(a); shell.openSideApp(a.pkg) }
            val icon = AppIcon(ctx, Tokens.IconSize.L).apply { set(a.icon?.let { AppIcon.Source.App(it) } ?: AppIcon.Source.Letter(a.label)) }
            b.addView(icon, 0, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ctx.dp(Space.S) })
            empty.addView(b, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(Space.S) })
        }
    }

    private fun fmt(ms: Long): String { val s = ms / 1000; return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }
}
