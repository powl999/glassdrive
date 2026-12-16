package app.glassdrive.car

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Outline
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
import app.glassdrive.notify.NotifyHub
import app.glassdrive.ui.Badge
import app.glassdrive.ui.GlassButton
import app.glassdrive.ui.GlassPanel
import app.glassdrive.ui.Icon
import app.glassdrive.ui.Label
import app.glassdrive.ui.ProgressLine
import app.glassdrive.ui.Theme
import app.glassdrive.ui.dp
import app.glassdrive.ui.dpf
import app.glassdrive.ui.roundButton

/*
 * The small cards of the Android-Auto-like split screen (Paul, 16.12.: "zwei Apps nebeneinander,
 * Maps und z. B. Spotify, Media-Play-Card, aufgebaut wie AA"). They sit in the side column next to
 * the main app and are moved between slots by [CarShell]; each one observes its data only while
 * attached, so a card that is not shown costs nothing.
 */

/** Small header line of a side card: icon + name, like AA's card titles. */
private fun cardHeader(ctx: Context, icon: Int, text: String, badge: Badge? = null): LinearLayout =
    LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        addView(Icon(ctx, icon, Tokens.IconSize.S, Label.Role.SECONDARY), LinearLayout.LayoutParams(ctx.dp(Tokens.IconSize.S), ctx.dp(Tokens.IconSize.S)).apply { rightMargin = ctx.dp(Space.XS) })
        addView(Label(ctx, Tokens.Type.CAPTION, Label.Role.SECONDARY).oneLine().apply { this.text = text; tag = "title" }, LinearLayout.LayoutParams(0, -2, 1f))
        if (badge != null) addView(badge, LinearLayout.LayoutParams(-2, -2))
    }

/**
 * AA media card: source app, cover beside title/artist, progress, and the three buttons.
 * Tap on cover or title opens the full player.
 */
@SuppressLint("ViewConstructor")
class MediaMiniCard(private val shell: CarShell) : FrameLayout(shell.context) {
    private val ctx = shell.context
    private val header = cardHeader(ctx, R.drawable.gd_music, "Musik")
    private val cover = ImageView(ctx).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, ctx.dpf(Tokens.Radius.S)) } }
        clipToOutline = true
    }
    private val title = Label(ctx, Tokens.Type.BODY).oneLine()
    private val artist = Label(ctx, Tokens.Type.CAPTION, Label.Role.SECONDARY).oneLine()
    private val progress = ProgressLine(ctx, 4)
    private val play = roundButton(ctx, R.drawable.gd_play, Tokens.Touch.MIN, GlassButton.Style.PRIMARY) { MediaHub.playPause() }
    private val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val empty = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
    private var unobserve: (() -> Unit)? = null

    init {
        val panel = GlassPanel(ctx, Tokens.Radius.XL)
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(Space.M), ctx.dp(Space.M), ctx.dp(Space.M), ctx.dp(Space.S))
        }
        col.addView(header, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(Space.S) })
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val coverSize = ctx.dp(COVER_DP)
        row.addView(cover, LinearLayout.LayoutParams(coverSize, coverSize).apply { rightMargin = ctx.dp(Space.M) })
        val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(title); texts.addView(artist)
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        body.addView(row)
        body.addView(View(ctx), LinearLayout.LayoutParams(1, 0, 1f))
        body.addView(progress, LinearLayout.LayoutParams(-1, ctx.dp(20)))
        val controls = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val side = LinearLayout.LayoutParams(ctx.dp(Tokens.Touch.MIN), ctx.dp(Tokens.Touch.MIN))
        controls.addView(roundButton(ctx, R.drawable.gd_prev, Tokens.Touch.MIN, GlassButton.Style.QUIET) { MediaHub.prev() }, side)
        controls.addView(play, LinearLayout.LayoutParams(ctx.dp(Tokens.Touch.MIN), ctx.dp(Tokens.Touch.MIN)).apply { leftMargin = ctx.dp(Space.L); rightMargin = ctx.dp(Space.L) })
        controls.addView(roundButton(ctx, R.drawable.gd_next, Tokens.Touch.MIN, GlassButton.Style.QUIET) { MediaHub.next() }, LinearLayout.LayoutParams(ctx.dp(Tokens.Touch.MIN), ctx.dp(Tokens.Touch.MIN)))
        body.addView(controls)
        col.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(empty, LinearLayout.LayoutParams(-1, 0, 1f))
        panel.addView(col, LayoutParams(-1, -1))
        addView(panel, LayoutParams(-1, -1))
        val open = { shell.show(CarShell.PAGE_MUSIC) }
        cover.setOnClickListener { open() }
        row.setOnClickListener { open() }
        header.setOnClickListener { open() }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); unobserve = MediaHub.observe { render() }; render() }
    override fun onDetachedFromWindow() { unobserve?.invoke(); unobserve = null; super.onDetachedFromWindow() }

    private fun render() {
        val n = MediaHub.now
        val t = n?.track
        val headerTitle = header.findViewWithTag<Label>("title")
        if (n == null || t == null) {
            headerTitle.text = "Musik"
            body.visibility = GONE; empty.visibility = VISIBLE
            empty.removeAllViews()
            if (!MediaHub.hasAccess) {
                empty.addView(Label(ctx, Tokens.Type.CAPTION, Label.Role.SECONDARY).apply { gravity = Gravity.CENTER; text = "Kein Zugriff auf Musik" })
            } else {
                val last = GdApp.of(ctx).settings.lastMediaPackage
                val app = MediaApps.list(ctx).sortedByDescending { it.pkg == last }.firstOrNull()
                empty.addView(Label(ctx, Tokens.Type.CAPTION, Label.Role.SECONDARY).apply { gravity = Gravity.CENTER; text = "Keine Musik" },
                    LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = ctx.dp(Space.S) })
                if (app != null) empty.addView(GlassButton(ctx, R.drawable.gd_play, app.label) { MediaHub.playFrom(app) })
            }
            return
        }
        body.visibility = VISIBLE; empty.visibility = GONE
        headerTitle.text = MediaApps.find(ctx, n.pkg)?.label ?: n.pkg
        if (t.art != null) cover.setImageBitmap(t.art) else cover.setImageResource(R.drawable.gd_disc)
        cover.imageTintList = if (t.art == null) ColorStateList.valueOf(Theme.palette(ctx).textTertiary) else null
        cover.scaleType = if (t.art == null) ImageView.ScaleType.CENTER_INSIDE else ImageView.ScaleType.CENTER_CROP
        title.text = t.title.ifEmpty { "Unbekannter Titel" }
        artist.text = t.artist
        progress.set(n.position(), t.durationMs, n.playing, n.speed)
        play.setIcon(if (n.playing) R.drawable.gd_pause else R.drawable.gd_play)
    }

    companion object { const val COVER_DP = 72 }
}

/** AA-like messages card: the newest message (only as much as may be shown right now). */
@SuppressLint("ViewConstructor")
class MessagesMiniCard(private val shell: CarShell) : FrameLayout(shell.context) {
    private val ctx = shell.context
    private val badge = Badge(ctx)
    private val avatar = MsgAvatar(ctx, AVATAR_DP)
    private val who = Label(ctx, Tokens.Type.BODY).oneLine()
    private val what = Label(ctx, Tokens.Type.CAPTION, Label.Role.SECONDARY).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val none = Label(ctx, Tokens.Type.CAPTION, Label.Role.TERTIARY).apply { gravity = Gravity.CENTER }
    private var unobserve: (() -> Unit)? = null
    private var shownKey: String? = null

    init {
        val panel = GlassPanel(ctx, Tokens.Radius.XL)
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(Space.M), ctx.dp(Space.M), ctx.dp(Space.M), ctx.dp(Space.M))
        }
        col.addView(cardHeader(ctx, R.drawable.gd_messages, "Nachrichten", badge), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(Space.S) })
        row.addView(avatar, LinearLayout.LayoutParams(ctx.dp(AVATAR_DP), ctx.dp(AVATAR_DP)).apply { rightMargin = ctx.dp(Space.M) })
        val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(who); texts.addView(what)
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(row, LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(none, LinearLayout.LayoutParams(-1, 0, 1f))
        panel.addView(col, LayoutParams(-1, -1))
        addView(panel, LayoutParams(-1, -1))
        panel.setOnClickListener {
            val k = shownKey
            if (k != null) shell.openMessage(k, false) else shell.show(CarShell.PAGE_MESSAGES)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val a = NotifyHub.observe { render() }
        val b = CarState.observe { render() }
        unobserve = { a(); b() }
        render()
    }
    override fun onDetachedFromWindow() { unobserve?.invoke(); unobserve = null; super.onDetachedFromWindow() }

    private fun render() {
        badge.count(NotifyHub.unread)
        val m = NotifyHub.all.firstOrNull()
        shownKey = m?.key
        if (m == null) {
            row.visibility = GONE; none.visibility = VISIBLE
            none.text = if (NotifyHub.hasAccess(ctx)) "Keine neuen Nachrichten" else "Kein Zugriff auf Nachrichten"
            return
        }
        row.visibility = VISIBLE; none.visibility = GONE
        val s = shownFor(ctx, m)
        avatar.set(m, s)
        who.text = headline(m, s)
        what.text = preview(m, s)
    }

    companion object { const val AVATAR_DP = 48 }
}
