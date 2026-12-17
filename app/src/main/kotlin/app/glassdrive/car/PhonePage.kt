package app.glassdrive.car

import android.provider.CallLog
import android.provider.ContactsContract
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import app.glassdrive.R
import app.glassdrive.core.design.Tokens
import app.glassdrive.core.design.Tokens.Space
import app.glassdrive.phone.CallState
import app.glassdrive.ui.GlassButton
import app.glassdrive.ui.Label
import app.glassdrive.ui.ListRow
import app.glassdrive.ui.dp

/**
 * Phone page: favourites and recent calls on the left (one tap calls), the keypad on the right
 * (typing a number only while parked, like the keyboard). The call itself: [CallState], [CallBar].
 */
class PhonePage(private val shell: CarShell) : CarPage {
    private val ctx = shell.context
    private val list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val number = Label(ctx, Tokens.Type.TITLE).apply { gravity = Gravity.CENTER; maxLines = 1 }
    private var typed = ""

    override val view: View = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(ctx.dp(Space.M), ctx.dp(Space.M), ctx.dp(Space.M), ctx.dp(Space.M))
        addView(ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(list) }, LinearLayout.LayoutParams(0, -1, 1.2f))
        addView(keypad(), LinearLayout.LayoutParams(0, -1, 1f).apply { leftMargin = ctx.dp(Space.M) })
    }

    override fun shown() = rebuild()

    private fun call(n: String, label: String) { shell.hint("Rufe $label an", R.drawable.gd_phone); CallState.call(ctx, n) }

    private fun rebuild() {
        list.removeAllViews()
        val favs = runCatching {
            ctx.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
                "${ContactsContract.CommonDataKinds.Phone.STARRED}=1", null, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                ?.use { c -> generateSequence { if (c.moveToNext()) c.getString(0) to c.getString(1) else null }.toList() }
        }.getOrNull().orEmpty().distinctBy { it.first }
        val recent = runCatching {
            ctx.contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER, CallLog.Calls.TYPE),
                null, null, "${CallLog.Calls.DATE} DESC")
                ?.use { c -> generateSequence { if (c.moveToNext()) Triple(c.getString(0), c.getString(1), c.getInt(2)) else null }.take(40).toList() }
        }.getOrNull().orEmpty().filter { !it.second.isNullOrEmpty() }.distinctBy { it.second }.take(12)
        if (favs.isEmpty() && recent.isEmpty()) {
            list.addView(Label(ctx, Tokens.Type.BODY, Label.Role.SECONDARY).apply {
                text = "Keine Favoriten oder Anrufe. Am Handy GlassDrive Kontakte und Anrufliste erlauben."
            })
        }
        if (favs.isNotEmpty()) list.addView(head("Favoriten"))
        for ((name, n) in favs) list.addView(ListRow(ctx, R.drawable.gd_star, name, n) { call(n, name) }, rowLp())
        if (recent.isNotEmpty()) list.addView(head("Zuletzt"))
        for ((name, n, type) in recent) {
            val icon = if (type == CallLog.Calls.MISSED_TYPE) R.drawable.gd_alert else R.drawable.gd_phone
            list.addView(ListRow(ctx, icon, name?.ifBlank { null } ?: n!!, if (name.isNullOrBlank()) null else n) { call(n!!, name ?: n) }, rowLp())
        }
    }

    private fun head(t: String) = Label(ctx, Tokens.Type.LABEL, Label.Role.SECONDARY).apply {
        text = t; setPadding(ctx.dp(Space.XS), ctx.dp(Space.S), 0, ctx.dp(Space.XS))
    }

    private fun rowLp() = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(Space.XXS) }

    private fun keypad(): View {
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        col.addView(number, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(Space.S) })
        for (r in listOf("123", "456", "789", "*0#")) {
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            for (ch in r) row.addView(GlassButton(ctx, null, ch.toString(), GlassButton.Style.SECONDARY, Tokens.Touch.MIN) { type(ch.toString()) },
                LinearLayout.LayoutParams(0, ctx.dp(Tokens.Touch.MIN), 1f).apply { setMargins(ctx.dp(Space.XXS), ctx.dp(Space.XXS), ctx.dp(Space.XXS), ctx.dp(Space.XXS)) })
            col.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
        val last = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        last.addView(GlassButton(ctx, R.drawable.gd_backspace, null, GlassButton.Style.QUIET, Tokens.Touch.MIN) { typed = typed.dropLast(1); number.text = typed },
            LinearLayout.LayoutParams(0, ctx.dp(Tokens.Touch.MIN), 1f))
        last.addView(GlassButton(ctx, R.drawable.gd_phone, "Anrufen", GlassButton.Style.PRIMARY, Tokens.Touch.MIN) { if (typed.isNotEmpty()) call(typed, typed) },
            LinearLayout.LayoutParams(0, ctx.dp(Tokens.Touch.MIN), 2f).apply { leftMargin = ctx.dp(Space.XS) })
        col.addView(last, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(Space.XS) })
        return col
    }

    private fun type(d: String) {
        if (CarState.driving) { shell.hint("Nummer tippen nur im Stand", R.drawable.gd_lock); return }
        typed += d; number.text = typed
    }
}
