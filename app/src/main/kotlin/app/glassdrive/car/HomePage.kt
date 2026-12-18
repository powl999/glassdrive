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
    /** Show every phone app, not only the car ones (chip at the end). */
    private var everything = false
    private var unobserve: (() -> Unit)? = null

    override val view: View = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(ctx.dp(Space.M), ctx.dp(Space.M), ctx.dp(Space.M), ctx.dp(Space.M))
        val right = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        right.addView(HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; clipToPadding = false; clipChildren = false
            addView(letters)
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(Space.S) })
        right.addView(ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; clipToPadding = false; clipChildren = false
            addView(grid)
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(right, LinearLayout.LayoutParams(0, -1, 1f))
    }

    override fun shown() {
        // same apps as last time: keep the built tiles (each rebuild cost ~100 ms per grid tap)
        val all = GridEntries.all(ctx, shell, everything)
        val sig = all.joinToString("|") { it.id + "=" + it.label }
        if (sig != builtSig || filter != null) rebuild(all)
        builtSig = sig
        unobserve = settings.observe { k -> if (k == "favorites" || k == "hidden" || k.startsWith("icon.")) rebuild() }
    }

    override fun hidden() { unobserve?.invoke(); unobserve = null; filter = null; everything = false }

    override fun back(): Boolean { if (filter != null || everything) { filter = null; everything = false; rebuild(); return true }; return false }

    private var builtSig: String? = null

    /** Builds the tiles off-screen once (CarShell pre-warm), so the first grid tap is quick. */
    fun prewarm() { val all = GridEntries.all(ctx, shell, everything); rebuild(all); builtSig = all.joinToString("|") { it.id + "=" + it.label } }

    private fun rebuild(all: List<GridEntry> = GridEntries.all(ctx, shell, everything)) {
        builtSig = null   // filtered or changed tiles: the next shown() builds again
        // letter chips: only letters that exist, "Alle" first
        letters.removeAllViews()
        val firsts = all.map { it.label.firstOrNull()?.uppercaseChar() ?: '#' }.distinct().sorted()
        if (all.size > 8) {
            letters.addView(Chip(ctx, "Alle") { filter = null; rebuild() }.also { it.selectedState = filter == null }, chipLp())
            for (ch in firsts) letters.addView(Chip(ctx, ch.toString()) { filter = ch; rebuild() }.also { it.selectedState = filter == ch }, chipLp())
        }
        letters.addView(Chip(ctx, if (everything) "Nur Auto-Apps" else "Alle Apps") { everything = !everything; filter = null; rebuild() }.also { it.selectedState = everything }, 0, chipLp())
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
