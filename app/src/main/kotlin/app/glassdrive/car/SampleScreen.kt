package app.glassdrive.car

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import app.glassdrive.R
import app.glassdrive.core.design.Tokens
import app.glassdrive.core.design.Tokens.Space
import app.glassdrive.ui.Backdrop
import app.glassdrive.ui.Badge
import app.glassdrive.ui.Chip
import app.glassdrive.ui.GlassButton
import app.glassdrive.ui.GlassDrawable
import app.glassdrive.ui.GlassPanel
import app.glassdrive.ui.Icon
import app.glassdrive.ui.Label
import app.glassdrive.ui.ListRow
import app.glassdrive.ui.ProgressLine
import app.glassdrive.ui.Segmented
import app.glassdrive.ui.Slider
import app.glassdrive.ui.Theme
import app.glassdrive.ui.Toggle
import app.glassdrive.ui.dp
import app.glassdrive.ui.emptyState
import app.glassdrive.ui.roundButton

/** Design-system sample page (12b): every building block once, in the current palette and effect level. */
object SampleScreen {
    fun create(ctx: Context): View {
        val root = Backdrop(ctx)
        val scroll = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(ctx.dp(Space.SCREEN), ctx.dp(Space.SCREEN), ctx.dp(Space.SCREEN), ctx.dp(Space.SCREEN)) }
        scroll.addView(col)
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))

        // header
        val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val titles = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(Label(ctx, Tokens.Type.TITLE).apply { text = "GlassDrive Design-System" })
        titles.addView(Label(ctx, Tokens.Type.CAPTION, Label.Role.SECONDARY).apply {
            val dm = ctx.resources.displayMetrics
            text = "${if (Theme.dark) "Dunkel" else "Hell"} · Effekte ${effectName()} · ${dm.widthPixels}×${dm.heightPixels} px, ${dm.densityDpi} dpi"
        })
        head.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(Label(ctx, Tokens.Type.DISPLAY).apply { text = "12:45" })
        col.addView(head, lp(ctx, bottom = Space.L))

        // type + colours
        val row1 = hRow(ctx)
        row1.addView(section(ctx, "Schrift") {
            for ((n, s) in listOf("Titel" to Tokens.Type.TITLE, "Überschrift" to Tokens.Type.HEADLINE, "Text für unterwegs" to Tokens.Type.BODY,
                "Beschriftung" to Tokens.Type.LABEL, "Hinweis, zweitrangig" to Tokens.Type.CAPTION, "KLEIN" to Tokens.Type.MICRO)) {
                it.addView(Label(ctx, s, if (s === Tokens.Type.CAPTION) Label.Role.SECONDARY else Label.Role.PRIMARY).apply { text = n }, lp(ctx, bottom = Space.XS))
            }
            it.addView(Label(ctx, Tokens.Type.NUMERIC, Label.Role.SECONDARY).apply { text = "1:07 / 3:42" })
        }, weightLp(ctx))
        row1.addView(section(ctx, "Farben") {
            val p = Theme.palette
            for ((n, c) in listOf("Akzent" to p.accent, "Positiv" to p.positive, "Warnung" to p.warning, "Fehler" to p.danger)) {
                val line = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                line.addView(View(ctx).apply { background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = ctx.dp(Tokens.Radius.XS).toFloat(); setColor(c) } },
                    LinearLayout.LayoutParams(ctx.dp(40), ctx.dp(28)).apply { rightMargin = ctx.dp(Space.S) })
                line.addView(Label(ctx, Tokens.Type.LABEL).apply { text = n })
                it.addView(line, lp(ctx, bottom = Space.XS))
            }
            it.addView(Label(ctx, Tokens.Type.LABEL, Label.Role.SECONDARY).apply { text = "Text zweitrangig" })
            it.addView(Label(ctx, Tokens.Type.LABEL, Label.Role.TERTIARY).apply { text = "Text drittrangig" })
        }, weightLp(ctx))
        row1.addView(section(ctx, "Glas") {
            for ((n, t) in listOf("Normal" to GlassDrawable.Tone.NORMAL, "Kräftig" to GlassDrawable.Tone.STRONG, "Akzent" to GlassDrawable.Tone.ACCENT)) {
                val gp = GlassPanel(ctx, Tokens.Radius.M, t)
                gp.addView(Label(ctx, Tokens.Type.LABEL, if (t == GlassDrawable.Tone.ACCENT) Label.Role.ON_ACCENT else Label.Role.PRIMARY).apply {
                    text = n; setPadding(ctx.dp(Space.M), ctx.dp(Space.S), ctx.dp(Space.M), ctx.dp(Space.S))
                })
                it.addView(gp, lp(ctx, bottom = Space.S))
            }
        }, weightLp(ctx, last = true))
        col.addView(row1, lp(ctx, bottom = Space.L))

        // buttons + controls
        val row2 = hRow(ctx)
        row2.addView(section(ctx, "Knöpfe") {
            it.addView(GlassButton(ctx, R.drawable.gd_play, "Abspielen", GlassButton.Style.PRIMARY) {}, lp(ctx, bottom = Space.S, wrap = true))
            it.addView(GlassButton(ctx, R.drawable.gd_reply, "Antworten") {}, lp(ctx, bottom = Space.S, wrap = true))
            it.addView(GlassButton(ctx, null, "Abbrechen", GlassButton.Style.QUIET) {}, lp(ctx, bottom = Space.S, wrap = true))
            val ctl = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            ctl.addView(roundButton(ctx, R.drawable.gd_prev, Tokens.Touch.MAIN) {})
            ctl.addView(roundButton(ctx, R.drawable.gd_pause, Tokens.Touch.HERO, GlassButton.Style.PRIMARY) {}, LinearLayout.LayoutParams(ctx.dp(Tokens.Touch.HERO), ctx.dp(Tokens.Touch.HERO)).apply { leftMargin = ctx.dp(Space.M); rightMargin = ctx.dp(Space.M) })
            ctl.addView(roundButton(ctx, R.drawable.gd_next, Tokens.Touch.MAIN) {})
            it.addView(ctl)
        }, weightLp(ctx))
        row2.addView(section(ctx, "Steuerung") {
            val t = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            t.addView(Toggle(ctx, true) {}); t.addView(Toggle(ctx, false) {})
            it.addView(t)
            it.addView(Segmented(ctx, listOf("off" to "Aus", "reduced" to "Reduziert", "full" to "Voll"), Theme.glass.name) {}, lp(ctx, bottom = Space.S))
            it.addView(Label(ctx, Tokens.Type.CAPTION, Label.Role.SECONDARY).apply { text = "Lautstärke" })
            it.addView(Slider(ctx, 0.62f) {}, lp(ctx, bottom = Space.XS))
            it.addView(Label(ctx, Tokens.Type.CAPTION, Label.Role.SECONDARY).apply { text = "Fortschritt" })
            it.addView(ProgressLine(ctx).apply { set(67_000, 222_000, false) })
        }, weightLp(ctx, last = true))
        col.addView(row2, lp(ctx, bottom = Space.L))

        // lists, chips, empty state
        val row3 = hRow(ctx)
        row3.addView(section(ctx, "Liste") {
            it.addView(ListRow(ctx, R.drawable.gd_music, "Melo", "Musik", Icon(ctx, R.drawable.gd_chevron_right, Tokens.IconSize.S, Label.Role.TERTIARY)) {})
            it.addView(ListRow(ctx, R.drawable.gd_messages, "WhatsApp", "App und Absender", Badge(ctx).apply { count(3) }) {})
            it.addView(ListRow(ctx, R.drawable.gd_sparkles, "Effekte", null, Toggle(ctx, true) {}))
        }, weightLp(ctx))
        row3.addView(section(ctx, "Chips") {
            val g = GridLayout(ctx).apply { columnCount = 4 }
            for (c in listOf("A", "B", "M", "S")) g.addView(Chip(ctx, c) {}.also { ch -> if (c == "M") ch.selectedState = true }, GridLayout.LayoutParams().apply { setMargins(0, 0, ctx.dp(Space.XS), ctx.dp(Space.XS)) })
            it.addView(g)
            it.addView(Chip(ctx, "Bin unterwegs", R.drawable.gd_send) {}, lp(ctx, bottom = Space.XS, wrap = true))
            it.addView(Chip(ctx, "Später", R.drawable.gd_clock) {}, lp(ctx, wrap = true))
        }, weightLp(ctx))
        row3.addView(section(ctx, "Leerzustand") {
            it.addView(emptyState(ctx, R.drawable.gd_bell_off, "Keine Nachrichten", "Neue Nachrichten erscheinen hier und kurz als Banner."))
        }, weightLp(ctx, last = true))
        col.addView(row3, lp(ctx, bottom = Space.L))

        // icons
        col.addView(section(ctx, "Icons") {
            val g = GridLayout(ctx).apply { columnCount = 16 }
            for (f in R.drawable::class.java.fields.filter { it.name.startsWith("gd_") }.sortedBy { it.name }) {
                g.addView(Icon(ctx, f.getInt(null), Tokens.IconSize.M), GridLayout.LayoutParams().apply { width = ctx.dp(Tokens.IconSize.M); height = ctx.dp(Tokens.IconSize.M); setMargins(ctx.dp(Space.XS), ctx.dp(Space.XS), ctx.dp(Space.XS), ctx.dp(Space.XS)) })
            }
            it.addView(g)
        })
        return root
    }

    private fun effectName() = when (Theme.glass.name) { "off" -> "aus"; "reduced" -> "reduziert"; else -> "voll" }

    private fun section(ctx: Context, title: String, fill: (LinearLayout) -> Unit): View {
        val panel = GlassPanel(ctx, Tokens.Radius.L)
        val c = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(ctx.dp(Space.L), ctx.dp(Space.M), ctx.dp(Space.L), ctx.dp(Space.L)) }
        c.addView(Label(ctx, Tokens.Type.MICRO, Label.Role.SECONDARY).apply { text = title.uppercase() }, lp(ctx, bottom = Space.S))
        fill(c)
        panel.addView(c)
        return panel
    }

    private fun hRow(ctx: Context) = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
    private fun weightLp(ctx: Context, last: Boolean = false) = LinearLayout.LayoutParams(0, -2, 1f).apply { if (!last) rightMargin = ctx.dp(Space.M) }
    private fun lp(ctx: Context, bottom: Int = 0, wrap: Boolean = false) = LinearLayout.LayoutParams(if (wrap) -2 else -1, -2).apply { bottomMargin = ctx.dp(bottom) }
}
