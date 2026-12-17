package app.glassdrive.car

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout
import app.glassdrive.R
import app.glassdrive.core.design.Tokens
import app.glassdrive.core.design.Tokens.Space
import app.glassdrive.ui.GlassPanel
import app.glassdrive.ui.Label
import app.glassdrive.ui.dp
import app.glassdrive.ui.dpf
import app.glassdrive.ui.glassShape
import app.glassdrive.ui.pressable

/**
 * German keyboard for a typed reply, only while parked. The system keyboard cannot open on
 * GlassDrive's private display, so the car gets its own: QWERTZ with umlauts, a symbol layer,
 * capital first letter after a sentence end.
 */
@SuppressLint("ViewConstructor")
class CarKeyboard(ctx: Context, title: String, private val reply: Boolean = true, private val onSend: (String) -> Unit) : LinearLayout(ctx) {
    private val text = StringBuilder()
    private val field = Label(ctx, Tokens.Type.BODY)
    private val keys = LinearLayout(ctx).apply { orientation = VERTICAL }
    private var shift = true
    private var symbols = false

    init {
        orientation = VERTICAL
        setPadding(ctx.dp(Space.M), ctx.dp(Space.M), ctx.dp(Space.M), ctx.dp(Space.M))
        addView(Label(ctx, Tokens.Type.MICRO, Label.Role.SECONDARY).apply { text = if (reply) "ANTWORT AN ${title.uppercase()}" else title.uppercase() }, lp(Space.XS))
        val box = GlassPanel(ctx, Tokens.Radius.M)
        field.setPadding(ctx.dp(Space.M), ctx.dp(Space.S), ctx.dp(Space.M), ctx.dp(Space.S))
        field.minHeight = ctx.dp(Tokens.Touch.MIN); field.maxLines = 3; field.gravity = Gravity.CENTER_VERTICAL
        box.addView(field)
        addView(box, lp(Space.M))
        addView(keys, LayoutParams(-1, 0, 1f))
        render()
    }

    private fun lp(bottom: Int) = LayoutParams(-1, -2).apply { bottomMargin = context.dp(bottom) }

    private fun render() {
        field.text = if (text.isEmpty()) if (reply) "Antwort tippen …" else "Tippen …" else "$text│"
        field.role = if (text.isEmpty()) Label.Role.TERTIARY else Label.Role.PRIMARY
        field.recolor()
        keys.removeAllViews()
        val rows = if (symbols) SYMBOLS else LETTERS
        rows.forEachIndexed { i, r ->
            val row = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
            if (i == 2) row.addView(key("", R.drawable.gd_up.takeIf { !symbols }, weight = 1.4f, selected = shift && !symbols) { if (!symbols) { shift = !shift; render() } })
            for (ch in r) {
                val s = if (shift && !symbols && ch != 'ß') ch.uppercase() else ch.toString()
                row.addView(key(s) { type(s) })
            }
            if (i == 2) row.addView(key("", R.drawable.gd_backspace, weight = 1.4f) { if (text.isNotEmpty()) { text.deleteCharAt(text.length - 1); render() } })
            keys.addView(row, LayoutParams(-1, 0, 1f))
        }
        val last = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
        last.addView(key(if (symbols) "ABC" else "?123", weight = 1.6f) { symbols = !symbols; render() })
        last.addView(key(",") { type(",") })
        last.addView(key("Leerzeichen", weight = 4.5f) { type(" ") })
        last.addView(key(".") { type(".") })
        last.addView(key(if (reply) "Senden" else "Fertig", if (reply) R.drawable.gd_send else R.drawable.gd_check, weight = 2.4f, primary = true) {
            val t = text.toString().trim()
            if (t.isNotEmpty()) onSend(t)
        })
        keys.addView(last, LayoutParams(-1, 0, 1f))
    }

    private fun type(s: String) {
        text.append(s)
        if (shift && s.isNotBlank() && !symbols) shift = false
        if (s == " " && text.trimEnd().lastOrNull() in listOf('.', '!', '?')) shift = true
        render()
    }

    /** A key: rounded glass rectangle (not a pill), label or icon centred. */
    private fun key(label: String, icon: Int? = null, weight: Float = 1f, primary: Boolean = false, selected: Boolean = false, onClick: () -> Unit): android.view.View {
        val c = context
        val glass = app.glassdrive.ui.GlassDrawable(c.dpf(Tokens.Radius.S), c.resources.displayMetrics.density,
            if (primary) app.glassdrive.ui.GlassDrawable.Tone.ACCENT else app.glassdrive.ui.GlassDrawable.Tone.NORMAL, true)
        glass.selected = selected
        val k = android.widget.FrameLayout(c)
        val role = if (primary) Label.Role.ON_ACCENT else Label.Role.PRIMARY
        val inner = LinearLayout(c).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
        if (icon != null) inner.addView(app.glassdrive.ui.Icon(c, icon, Tokens.IconSize.M, role))
        if (label.isNotEmpty()) inner.addView(Label(c, if (label.length == 1) Tokens.Type.HEADLINE else Tokens.Type.LABEL, role).apply {
            text = label
        }, LayoutParams(-2, -2).apply { if (icon != null) leftMargin = c.dp(Space.XS) })
        k.addView(inner, android.widget.FrameLayout.LayoutParams(-1, -1))
        k.glassShape(glass, true)
        k.pressable(glass, onClick = onClick)
        k.layoutParams = LayoutParams(0, -1, weight).apply { val m = c.dp(3); setMargins(m, m, m, m) }
        return k
    }

    companion object {
        private val LETTERS = listOf("qwertzuiopü", "asdfghjklöä", "yxcvbnmß")
        private val SYMBOLS = listOf("1234567890", "-/:;()€&@\"", "?!'+=#%")
    }
}
