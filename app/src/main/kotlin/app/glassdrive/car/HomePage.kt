package app.glassdrive.car

import android.graphics.Outline
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import app.glassdrive.GdApp
import app.glassdrive.R
import app.glassdrive.core.design.Tokens
import app.glassdrive.core.design.Tokens.Space
import app.glassdrive.media.MediaApps
import app.glassdrive.media.MediaHub
import app.glassdrive.ui.AppIcon
import app.glassdrive.ui.Chip
import app.glassdrive.ui.GlassButton
import app.glassdrive.ui.GlassPanel
import app.glassdrive.ui.Label
import app.glassdrive.ui.ListRow
import app.glassdrive.ui.ProgressLine
import app.glassdrive.ui.Theme
import app.glassdrive.ui.dp
import app.glassdrive.ui.dpf
import app.glassdrive.ui.emptyState
import app.glassdrive.ui.pressable
import app.glassdrive.ui.roundButton

/**
 * Start page: what is playing on the left, the app grid on the right. The grid can be filtered by
 * first letter (no keyboard in the car). Long press on a tile edits it, only while parked.
 */
class HomePage(private val shell: CarShell) : CarPage {
    private val ctx = shell.context
    private val settings = GdApp.of(ctx).settings
    private val grid = TileGrid(ctx)
    private val letters = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
    private var filter: Char? = null
    private val now = NowPlayingCard(shell, compact = true)
    private var unobserve: (() -> Unit)? = null

    override val view: View = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(ctx.dp(Space.M), ctx.dp(Space.M), ctx.dp(Space.M), ctx.dp(Space.M))
        addView(now.view, LinearLayout.LayoutParams(0, -1, 0.42f).apply { rightMargin = ctx.dp(Space.M) })
        val right = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        right.addView(HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; clipToPadding = false; clipChildren = false
            addView(letters)
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(Space.S) })
        right.addView(ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; clipToPadding = false; clipChildren = false
            addView(grid)
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(right, LinearLayout.LayoutParams(0, -1, 0.58f))
    }

    override fun shown() {
        rebuild()
        now.start()
        unobserve = settings.observe { k -> if (k == "favorites" || k == "hidden" || k.startsWith("icon.")) rebuild() }
    }

    override fun hidden() { now.stop(); unobserve?.invoke(); unobserve = null }

    override fun back(): Boolean { if (filter != null) { filter = null; rebuild(); return true }; return false }

    private fun rebuild() {
        val all = GridEntries.all(ctx, shell)
        // letter chips: only letters that exist, "Alle" first
        letters.removeAllViews()
        val firsts = all.map { it.label.firstOrNull()?.uppercaseChar() ?: '#' }.distinct().sorted()
        if (all.size > 8) {
            letters.addView(Chip(ctx, "Alle") { filter = null; rebuild() }.also { it.selectedState = filter == null }, chipLp())
            for (ch in firsts) letters.addView(Chip(ctx, ch.toString()) { filter = ch; rebuild() }.also { it.selectedState = filter == ch }, chipLp())
        }
        grid.removeAllViews()
        for (e in all.filter { f -> filter == null || (f.label.firstOrNull()?.uppercaseChar() ?: '#') == filter }) {
            grid.addView(tile(ctx, e) { edit(e) })
        }
    }

    private fun chipLp() = LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ctx.dp(Space.XS) }

    // ------------------------------------------------------------------ editing (parked only)

    private fun edit(e: GridEntry) {
        if (CarState.driving) { shell.hint("Bearbeiten nur im Stand", R.drawable.gd_lock); return }
        val fav = e.id in settings.favorites
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(ctx.dp(Space.L), ctx.dp(Space.L), ctx.dp(Space.L), ctx.dp(Space.L)) }
        col.addView(Label(ctx, Tokens.Type.HEADLINE).apply { text = e.label }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(Space.M) })
        col.addView(ListRow(ctx, R.drawable.gd_star, if (fav) "Kein Favorit mehr" else "Als Favorit nach vorne") {
            settings.favorites = if (fav) settings.favorites - e.id else listOf(e.id) + (settings.favorites - e.id)
            shell.closeSheet()
        })
        if (fav && settings.favorites.indexOf(e.id) > 0) col.addView(ListRow(ctx, R.drawable.gd_up, "Eine Stelle nach vorne") {
            val l = settings.favorites.toMutableList(); val i = l.indexOf(e.id)
            l.removeAt(i); l.add(i - 1, e.id); settings.favorites = l
            shell.closeSheet()
        })
        col.addView(ListRow(ctx, R.drawable.gd_palette, "Eigenes Icon …") { pickIcon(e) })
        if (settings.customIcon(e.id).isNotEmpty()) col.addView(ListRow(ctx, R.drawable.gd_refresh, "Original-Icon") { settings.setCustomIcon(e.id, ""); shell.closeSheet() })
        col.addView(ListRow(ctx, R.drawable.gd_hidden, "Ausblenden", "zurückholen in den Einstellungen") {
            settings.hidden = settings.hidden + e.id; shell.closeSheet()
        })
        shell.openSheet(ScrollView(ctx).apply { addView(col) }, 0.40f)
    }

    private fun pickIcon(e: GridEntry) {
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(ctx.dp(Space.L), ctx.dp(Space.L), ctx.dp(Space.L), ctx.dp(Space.L)) }
        col.addView(Label(ctx, Tokens.Type.HEADLINE).apply { text = "Icon für ${e.label}" }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(Space.M) })
        val g = TileGrid(ctx, minCellDp = 76, cellHeightDp = 76, gapDp = Space.S)
        for (name in GridEntries.CHOICES) {
            val res = GridEntries.iconRes(ctx, name) ?: continue
            val cell = FrameLayout(ctx)
            cell.addView(AppIcon(ctx, 56).apply { set(AppIcon.Source.Own(res)) }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            cell.pressable(null) { settings.setCustomIcon(e.id, name); shell.closeSheet() }
            g.addView(cell)
        }
        col.addView(g)
        shell.openSheet(ScrollView(ctx).apply { addView(col) }, 0.46f)
    }
}

/**
 * What is playing: cover, title, artist, progress and the three main buttons. Compact on the start
 * page (tap opens the player); [MusicPage] has the big one.
 */
class NowPlayingCard(private val shell: CarShell, private val compact: Boolean) {
    private val ctx = shell.context
    private val cover = ImageView(ctx).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, ctx.dpf(Tokens.Radius.M)) } }
        clipToOutline = true
    }
    private val title = Label(ctx, Tokens.Type.HEADLINE).oneLine()
    private val artist = Label(ctx, Tokens.Type.BODY, Label.Role.SECONDARY).oneLine()
    private val source = Label(ctx, Tokens.Type.CAPTION, Label.Role.TERTIARY).oneLine()
    private val progress = ProgressLine(ctx, 5)
    private val play = roundButton(ctx, R.drawable.gd_play, Tokens.Touch.MAIN, GlassButton.Style.PRIMARY) { MediaHub.playPause() }
    private val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(ctx.dp(Space.L), ctx.dp(Space.L), ctx.dp(Space.L), ctx.dp(Space.M)) }
    private val empty = FrameLayout(ctx)
    private var unobserve: (() -> Unit)? = null

    val view: View = GlassPanel(ctx, Tokens.Radius.XL).apply {
        body.addView(source, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(Space.S) })
        body.addView(cover, LinearLayout.LayoutParams(-1, 0, 1f).apply { bottomMargin = ctx.dp(Space.M) })
        body.addView(title)
        body.addView(artist, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(Space.XS) })
        body.addView(progress, LinearLayout.LayoutParams(-1, ctx.dp(28)))
        val controls = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        controls.addView(roundButton(ctx, R.drawable.gd_prev, Tokens.Touch.MAIN, GlassButton.Style.QUIET) { MediaHub.prev() })
        controls.addView(play, LinearLayout.LayoutParams(ctx.dp(Tokens.Touch.MAIN), ctx.dp(Tokens.Touch.MAIN)).apply { leftMargin = ctx.dp(Space.L); rightMargin = ctx.dp(Space.L) })
        controls.addView(roundButton(ctx, R.drawable.gd_next, Tokens.Touch.MAIN, GlassButton.Style.QUIET) { MediaHub.next() })
        body.addView(controls)
        addView(body)
        addView(empty)
        val open = { shell.show(CarShell.PAGE_MUSIC) }
        cover.setOnClickListener { open() }
        title.setOnClickListener { open() }
    }

    fun start() { unobserve = MediaHub.observe { render() }; render() }
    fun stop() { unobserve?.invoke(); unobserve = null }

    private fun render() {
        val n = MediaHub.now
        val t = n?.track
        if (n == null || t == null) {
            body.visibility = View.GONE; empty.visibility = View.VISIBLE
            empty.removeAllViews()
            empty.addView(if (!MediaHub.hasAccess) emptyState(ctx, R.drawable.gd_lock, "Kein Zugriff auf Musik",
                "Auf dem Handy in GlassDrive den Benachrichtigungszugriff erlauben.")
            else startMusic(), FrameLayout.LayoutParams(-1, -1))
            return
        }
        body.visibility = View.VISIBLE; empty.visibility = View.GONE
        source.text = MediaApps.find(ctx, n.pkg)?.label ?: n.pkg
        if (t.art != null) cover.setImageBitmap(t.art) else cover.setImageResource(R.drawable.gd_disc)
        cover.imageTintList = if (t.art == null) android.content.res.ColorStateList.valueOf(Theme.palette(ctx).textTertiary) else null
        cover.scaleType = if (t.art == null) ImageView.ScaleType.CENTER_INSIDE else ImageView.ScaleType.CENTER_CROP
        title.text = t.title.ifEmpty { "Unbekannter Titel" }
        artist.text = t.artist
        progress.set(n.position(), t.durationMs, n.playing, n.speed)
        play.setIcon(if (n.playing) R.drawable.gd_pause else R.drawable.gd_play)
        if (compact) cover.visibility = View.VISIBLE
    }

    private fun startMusic(): View {
        val apps = MediaApps.list(ctx)
        val last = GdApp.of(ctx).settings.lastMediaPackage
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(ctx.dp(Space.L), ctx.dp(Space.L), ctx.dp(Space.L), ctx.dp(Space.L)) }
        col.addView(emptyState(ctx, R.drawable.gd_music, "Keine Musik", if (apps.isEmpty()) "Keine Musik-App gefunden." else "Womit soll es losgehen?"))
        val first = apps.sortedByDescending { it.pkg == last }.take(3)
        for (a in first) col.addView(GlassButton(ctx, R.drawable.gd_play, a.label) { MediaHub.playFrom(a) },
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = ctx.dp(Space.S); gravity = Gravity.CENTER_HORIZONTAL })
        return col
    }
}
