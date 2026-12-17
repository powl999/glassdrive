package app.glassdrive.car

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import app.glassdrive.GdApp
import app.glassdrive.R
import app.glassdrive.core.design.Tokens
import app.glassdrive.core.design.Tokens.Space
import app.glassdrive.media.MediaApps
import app.glassdrive.ui.AppIcon
import app.glassdrive.ui.GlassPanel
import app.glassdrive.ui.Label
import app.glassdrive.ui.dp
import app.glassdrive.ui.pressable

/** One entry of the home grid: a GlassDrive module or a music app. */
class GridEntry(val id: String, val label: String, val source: AppIcon.Source, val open: () -> Unit)

/** What the grid shows: favourites in Paul's order, then the rest alphabetically, minus hidden ones. */
object GridEntries {
    fun all(ctx: Context, shell: CarShell, everything: Boolean = false): List<GridEntry> {
        val s = GdApp.of(ctx).settings
        val modules = listOf(
            GridEntry("module:music", "Musik", AppIcon.Source.Own(R.drawable.gd_music)) { shell.show(CarShell.PAGE_MUSIC) },
            GridEntry("module:messages", "Nachrichten", AppIcon.Source.Own(R.drawable.gd_messages)) { shell.show(CarShell.PAGE_MESSAGES) },
            GridEntry("module:assistant", "Assistent", AppIcon.Source.Own(R.drawable.gd_mic)) { CarActions.assistant(ctx) },
            GridEntry("module:settings", "Einstellungen", AppIcon.Source.Own(R.drawable.gd_settings)) { shell.show(CarShell.PAGE_SETTINGS) },
        )
        // Paul 17.12.: the real apps (Spotify, Melo, WhatsApp, ...) on the car screen, not only music
        val apps = PhoneApps.list(ctx).filter { everything || it.car || "app:${it.pkg}" in s.favorites }.map { a ->
            GridEntry("app:${a.pkg}", a.label, a.icon?.let { AppIcon.Source.App(it) } ?: AppIcon.Source.Letter(a.label)) {
                shell.openApp(a.pkg)
            }
        }
        val byId = (modules + apps).associateBy { it.id }
        val favs = s.favorites.mapNotNull { byId[it] }
        val rest = (modules + apps).filter { it.id !in s.favorites }.sortedBy { it.label.lowercase() }
        return (favs + rest).filter { it.id !in s.hidden }.map { e ->
            val own = s.customIcon(e.id)
            if (own.isEmpty()) e else GridEntry(e.id, e.label, AppIcon.Source.Own(iconRes(ctx, own) ?: R.drawable.gd_app), e.open)
        }
    }

    fun hiddenEntries(ctx: Context, shell: CarShell): List<GridEntry> {
        val s = GdApp.of(ctx).settings
        val saved = s.hidden
        s.hidden = emptySet()
        val l = all(ctx, shell).filter { it.id in saved }
        s.hidden = saved
        return l
    }

    @SuppressLint("DiscouragedApi")
    fun iconRes(ctx: Context, name: String): Int? = ctx.resources.getIdentifier("gd_$name", "drawable", ctx.packageName).takeIf { it != 0 }

    /** Icons Paul can pick for a tile. */
    val CHOICES = listOf("music", "radio", "disc", "waves", "messages", "phone", "user", "star", "car", "gauge", "sun", "moon",
        "sparkles", "bell", "clock", "list", "palette", "app", "mic", "send", "smartphone", "activity", "battery", "settings")
}

/**
 * Lays out equal cells in as many columns as fit (at least [minCellDp] wide), stretching them to
 * fill the row. Height follows the content: rows × cell.
 */
class TileGrid(ctx: Context, private val minCellDp: Int = 132, private val cellHeightDp: Int = 136, private val gapDp: Int = Space.M) : ViewGroup(ctx) {
    var columns = 1; private set

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val gap = context.dp(gapDp)
        columns = maxOf(1, (w + gap) / (context.dp(minCellDp) + gap))
        val cw = (w - gap * (columns - 1)) / columns
        val ch = context.dp(cellHeightDp)
        for (i in 0 until childCount) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY))
        val rows = (childCount + columns - 1) / columns
        setMeasuredDimension(w, if (rows == 0) 0 else rows * ch + (rows - 1) * gap)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val gap = context.dp(gapDp)
        val cw = (width - gap * (columns - 1)) / columns
        val ch = context.dp(cellHeightDp)
        for (i in 0 until childCount) {
            val col = i % columns; val row = i / columns
            val x = col * (cw + gap); val y = row * (ch + gap)
            getChildAt(i).layout(x, y, x + cw, y + ch)
        }
    }
}

/** A grid tile: icon above its name, on glass. */
fun tile(ctx: Context, e: GridEntry, onLong: (() -> Unit)?): View {
    val p = GlassPanel(ctx, Tokens.Radius.L)
    val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(ctx.dp(Space.XS), ctx.dp(Space.S), ctx.dp(Space.XS), ctx.dp(Space.S)) }
    col.addView(AppIcon(ctx).apply { set(e.source) }, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = ctx.dp(Space.S) })
    col.addView(Label(ctx, Tokens.Type.LABEL).oneLine().apply { text = e.label; gravity = Gravity.CENTER })
    p.addView(col)
    p.pressable(p.glass, onLong) { e.open() }
    p.contentDescription = e.label
    return p
}
