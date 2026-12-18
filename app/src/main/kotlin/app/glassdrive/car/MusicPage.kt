package app.glassdrive.car

import android.content.res.ColorStateList
import android.graphics.Outline
import android.os.Handler
import android.os.Looper
import android.support.v4.media.session.PlaybackStateCompat
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import app.glassdrive.R
import app.glassdrive.core.design.Tokens
import app.glassdrive.core.design.Tokens.Space
import app.glassdrive.media.MediaApps
import app.glassdrive.media.MediaHub
import app.glassdrive.ui.AppIcon
import app.glassdrive.ui.Chip
import app.glassdrive.ui.GlassButton
import app.glassdrive.ui.Icon
import app.glassdrive.ui.Label
import app.glassdrive.ui.ListRow
import app.glassdrive.ui.ProgressLine
import app.glassdrive.ui.Slider
import app.glassdrive.ui.Theme
import app.glassdrive.ui.dp
import app.glassdrive.ui.dpf
import app.glassdrive.ui.emptyState
import app.glassdrive.ui.roundButton

/**
 * The player: big cover on the left, text and controls on the right, the cover's colours as the
 * background. Works with every app that has a media session; Melo is just one of them.
 */
class MusicPage(private val shell: CarShell) : CarPage {
    private val ctx = shell.context
    private val main = Handler(Looper.getMainLooper())
    override val wantsCover = true

    private val cover = ImageView(ctx).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, ctx.dpf(Tokens.Radius.L)) } }
        clipToOutline = true
        elevation = ctx.dpf(12)
    }
    private val sourceChip = Chip(ctx, "Quelle", R.drawable.gd_chevron_down) { pickSource() }
    private val title = Label(ctx, Tokens.Type.TITLE).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val artist = Label(ctx, Tokens.Type.HEADLINE, Label.Role.SECONDARY).oneLine()
    private val album = Label(ctx, Tokens.Type.BODY, Label.Role.TERTIARY).oneLine()
    private val progress = ProgressLine(ctx, 6).apply { onSeek = { MediaHub.seek(it) } }
    private val elapsed = Label(ctx, Tokens.Type.NUMERIC, Label.Role.SECONDARY)
    private val remaining = Label(ctx, Tokens.Type.NUMERIC, Label.Role.SECONDARY).apply { gravity = Gravity.END }
    private val shuffle = roundButton(ctx, R.drawable.gd_shuffle, Tokens.Touch.MIN, GlassButton.Style.QUIET) { MediaHub.toggleShuffle() }
    private val prev = roundButton(ctx, R.drawable.gd_prev, Tokens.Touch.MAIN) { MediaHub.prev() }
    private val play = roundButton(ctx, R.drawable.gd_play, Tokens.Touch.HERO, GlassButton.Style.PRIMARY) { MediaHub.playPause() }
    private val next = roundButton(ctx, R.drawable.gd_next, Tokens.Touch.MAIN) { MediaHub.next() }
    private val repeat = roundButton(ctx, R.drawable.gd_repeat, Tokens.Touch.MIN, GlassButton.Style.QUIET) { MediaHub.cycleRepeat() }
    private val volume = Slider(ctx, 0.5f) { MediaHub.setVolume(it) }
    private val player = LinearLayout(ctx)
    private val empty = FrameLayout(ctx)
    private var unobserve: (() -> Unit)? = null

    override val view: View = FrameLayout(ctx).apply {
        player.orientation = LinearLayout.HORIZONTAL
        player.gravity = Gravity.CENTER_VERTICAL
        player.setPadding(ctx.dp(Space.XL), ctx.dp(Space.L), ctx.dp(Space.XL), ctx.dp(Space.L))
        val coverBox = SquareBox(ctx).apply { addView(cover, FrameLayout.LayoutParams(-1, -1)) }
        player.addView(coverBox, LinearLayout.LayoutParams(0, -1, 0.42f).apply { rightMargin = ctx.dp(Space.XL) })

        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL }
        col.addView(sourceChip, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = ctx.dp(Space.M) })
        col.addView(title)
        col.addView(artist, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(Space.XXS) })
        col.addView(album, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(Space.XXS); bottomMargin = ctx.dp(Space.M) })
        col.addView(progress, LinearLayout.LayoutParams(-1, ctx.dp(32)))
        val times = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        times.addView(elapsed, LinearLayout.LayoutParams(0, -2, 1f)); times.addView(remaining, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(times, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(Space.M) })
        val controls = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun gap() = View(ctx).also { controls.addView(it, LinearLayout.LayoutParams(0, 1, 1f)) }
        controls.addView(shuffle); gap(); controls.addView(prev); gap()
        controls.addView(play, LinearLayout.LayoutParams(ctx.dp(Tokens.Touch.HERO), ctx.dp(Tokens.Touch.HERO)))
        gap(); controls.addView(next); gap(); controls.addView(repeat)
        col.addView(controls, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(Space.L) })
        val bottom = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        bottom.addView(Icon(ctx, R.drawable.gd_volume_low, Tokens.IconSize.S, Label.Role.SECONDARY))
        bottom.addView(volume, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = ctx.dp(Space.XS); rightMargin = ctx.dp(Space.M) })
        bottom.addView(GlassButton(ctx, R.drawable.gd_queue, "Warteschlange") { openQueue() })
        col.addView(bottom)
        player.addView(col, LinearLayout.LayoutParams(0, -2, 0.58f))
        addView(player, FrameLayout.LayoutParams(-1, -1))
        addView(empty, FrameLayout.LayoutParams(-1, -1))
    }

    override fun shown() {
        unobserve = MediaHub.observe { render() }
        render()
        main.post(clock)
    }

    override fun hidden() { unobserve?.invoke(); unobserve = null; main.removeCallbacks(clock) }

    /** Times change once a second; the line itself moves smoothly on its own (ProgressLine). */
    private val clock = object : Runnable {
        override fun run() {
            val n = MediaHub.now
            val d = n?.track?.durationMs ?: 0L
            if (n != null) {
                val p = n.position().coerceIn(0, if (d > 0) d else Long.MAX_VALUE)
                elapsed.text = fmt(p)
                remaining.text = if (d > 0) "−" + fmt(d - p) else ""
            }
            volume.set(MediaHub.volume())
            main.postDelayed(this, 1_000 - (System.currentTimeMillis() % 1_000) + 10)
        }
    }

    private fun render() {
        val n = MediaHub.now
        val t = n?.track
        if (n == null || t == null) {
            player.visibility = View.GONE; empty.visibility = View.VISIBLE
            empty.removeAllViews()
            empty.addView(if (!MediaHub.hasAccess) emptyState(ctx, R.drawable.gd_lock, "Kein Zugriff auf Musik",
                "Auf dem Handy in GlassDrive den Benachrichtigungszugriff erlauben.") else sourceList(), FrameLayout.LayoutParams(-1, -1))
            return
        }
        player.visibility = View.VISIBLE; empty.visibility = View.GONE
        val app = MediaApps.find(ctx, n.pkg)
        sourceChip.label.text = app?.label ?: n.pkg
        if (t.art != null) { cover.setImageBitmap(t.art); cover.imageTintList = null; cover.scaleType = ImageView.ScaleType.CENTER_CROP }
        else { cover.setImageResource(R.drawable.gd_disc); cover.imageTintList = ColorStateList.valueOf(Theme.palette(ctx).textTertiary); cover.scaleType = ImageView.ScaleType.CENTER_INSIDE }
        title.text = t.title.ifEmpty { "Unbekannter Titel" }
        artist.text = t.artist
        album.text = t.album
        album.visibility = if (t.album.isEmpty()) View.GONE else View.VISIBLE
        progress.set(n.position(), t.durationMs, n.playing, n.speed)
        play.setIcon(if (n.playing) R.drawable.gd_pause else R.drawable.gd_play)
        prev.alpha = if (n.canPrev) 1f else 0.4f
        next.alpha = if (n.canNext) 1f else 0.4f
        shuffle.selectedState = n.shuffle
        repeat.setIcon(if (n.repeat == PlaybackStateCompat.REPEAT_MODE_ONE) R.drawable.gd_repeat_one else R.drawable.gd_repeat)
        repeat.selectedState = n.repeat != PlaybackStateCompat.REPEAT_MODE_NONE
        if (n.error != null) shell.hint(n.error, R.drawable.gd_alert)
    }

    private fun fmt(ms: Long): String { val s = ms / 1000; return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }

    // ------------------------------------------------------------------ sheets

    private fun openQueue() {
        val n = MediaHub.now ?: return
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(ctx.dp(Space.M), ctx.dp(Space.L), ctx.dp(Space.M), ctx.dp(Space.L)) }
        col.addView(Label(ctx, Tokens.Type.HEADLINE).apply { text = "Warteschlange"; setPadding(ctx.dp(Space.S), 0, 0, ctx.dp(Space.S)) })
        if (n.queue.isEmpty()) col.addView(emptyState(ctx, R.drawable.gd_queue, "Keine Warteschlange", "Diese App zeigt ihre Warteschlange nicht an."))
        // while driving: a short list around the current song is enough
        val start = n.queue.indexOfFirst { it.id == n.activeQueueId }.coerceAtLeast(0)
        val items = if (CarState.driving) n.queue.drop(start).take(15) else n.queue
        var currentRow: View? = null
        for (q in items) {
            val cur = q.id == n.activeQueueId
            val row = ListRow(ctx, if (cur) R.drawable.gd_waves else R.drawable.gd_music, q.title, q.subtitle.ifEmpty { null }) { MediaHub.skipTo(q.id); shell.closeSheet() }
            if (cur) { row.glass.selected = true; row.titleView.role = Label.Role.ACCENT; row.titleView.recolor(); currentRow = row }
            col.addView(row)
        }
        val sv = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(col) }
        shell.openSheet(sv)
        currentRow?.let { r -> sv.post { sv.scrollTo(0, (r.top - ctx.dp(80)).coerceAtLeast(0)) } }
    }

    private fun pickSource() {
        val sv = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(sourceList(inSheet = true)) }
        shell.openSheet(sv, 0.40f)
    }

    private fun sourceList(inSheet: Boolean = false): View {
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(ctx.dp(Space.M), ctx.dp(Space.L), ctx.dp(Space.M), ctx.dp(Space.L)) }
        col.addView(Label(ctx, Tokens.Type.HEADLINE).apply { text = if (inSheet) "Musik-App wählen" else "Womit soll es losgehen?"; setPadding(ctx.dp(Space.S), 0, 0, ctx.dp(Space.S)) })
        // real players first (same order as the music card), the rest of the media browsers below
        val apps = MediaApps.suggested(ctx, 99).let { s -> s + MediaApps.list(ctx).filter { it !in s } }
        if (apps.isEmpty()) col.addView(emptyState(ctx, R.drawable.gd_music, "Keine Musik-App", "Auf dem Handy ist keine App mit Medien-Steuerung installiert."))
        for (a in apps) {
            val icon = AppIcon(ctx, 48).apply { set(a.icon?.let { AppIcon.Source.App(it) } ?: AppIcon.Source.Letter(a.label)) }
            val row = ListRow(ctx, null, a.label, if (a.pkg == MediaHub.now?.pkg) "läuft gerade" else null, null) { MediaHub.playFrom(a); shell.closeSheet() }
            row.addView(icon, 0, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ctx.dp(Space.M) })
            col.addView(row)
        }
        return if (inSheet) col else ScrollView(ctx).apply { addView(col) }
    }
}

/** Keeps its child square, as large as the height (or width) allows, centred. */
class SquareBox(ctx: android.content.Context) : FrameLayout(ctx) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec); val h = MeasureSpec.getSize(heightMeasureSpec)
        val s = if (h == 0) w else minOf(w, h)
        val spec = MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY)
        super.onMeasure(spec, spec)
        setMeasuredDimension(w, if (h == 0) s else h)
        for (i in 0 until childCount) getChildAt(i).measure(spec, spec)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val c = getChildAt(0) ?: return
        val x = (width - c.measuredWidth) / 2; val y = (height - c.measuredHeight) / 2
        c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
    }
}
