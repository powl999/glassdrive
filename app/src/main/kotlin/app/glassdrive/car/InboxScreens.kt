package app.glassdrive.car

import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import app.glassdrive.R
import app.glassdrive.car.Glass.dp
import app.glassdrive.notify.NotificationHub

/** One inbox for messages and notifications, shown in the slide-over: tap a message to open it inline (lines + replies). */
object InboxScreens {
    /** Conversation opened inline (notification key). */
    var selected: String? = null

    val quickReplies = listOf("Bin unterwegs, melde mich gleich.", "Rufe dich gleich zurück.", "Ok 👍", "Bin in 10 Minuten da.")

    fun inbox(shell: CarShell): View {
        val ctx = shell.ctx
        val msgs = NotificationHub.messages()
        val others = NotificationHub.all().filter { !it.isMessage }
        val list = Glass.vbox(ctx).apply { setPadding(ctx.dp(18), ctx.dp(16), ctx.dp(18), ctx.dp(16)) }
        list.addView(header(shell, "Mitteilungen", (msgs.size + others.size).takeIf { it > 0 }?.toString() ?: ""))
        if (msgs.isEmpty() && others.isEmpty())
            list.addView(empty(shell, if (NotificationHub.connected) "Keine Mitteilungen" else "Mitteilungszugriff fehlt"))
        msgs.forEach { list.addView(card(shell, it), Glass.lp(Glass.MATCH, Glass.WRAP).apply { topMargin = ctx.dp(10) }) }
        others.forEach { list.addView(card(shell, it), Glass.lp(Glass.MATCH, Glass.WRAP).apply { topMargin = ctx.dp(10) }) }
        return ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(list) }
    }

    fun notifications(shell: CarShell): View = inbox(shell)

    private fun card(shell: CarShell, it: NotificationHub.Item): View {
        val ctx = shell.ctx
        val open = it.isMessage && it.key == selected
        val col = Glass.vbox(ctx).apply { setPadding(ctx.dp(16), ctx.dp(12), ctx.dp(10), ctx.dp(12)) }
        col.addView(Glass.hbox(ctx).apply {
            addView(Glass.icon(ctx, if (it.isMessage) R.drawable.ic_chat else R.drawable.ic_bell, 24f, if (it.isMessage) Glass.YELLOW else Glass.GREEN), Glass.lp(ctx.dp(40), ctx.dp(40)))
            addView(Glass.vbox(ctx).apply {
                setPadding(ctx.dp(10), 0, ctx.dp(6), 0)
                addView(Glass.text(ctx, it.title, 17f, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                addView(Glass.text(ctx, "${it.app} · ${ago(it.time)}", 14f, Glass.TEXT_DIM).apply { setPadding(0, ctx.dp(2), 0, 0) })
                if (!open) addView(Glass.text(ctx, it.text, 15f, Glass.TEXT_DIM).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, ctx.dp(3), 0, 0) })
            }, Glass.lp(0, Glass.WRAP, 1f))
            addView(Glass.icon(ctx, R.drawable.ic_close, 20f, Glass.TEXT_DIM).apply {
                Glass.pressable(this, 22) { NotificationHub.dismiss(it) }
            }, Glass.lp(ctx.dp(56), ctx.dp(56)))
        })
        if (open) {
            it.lines.takeLast(4).forEach { l -> col.addView(Glass.text(ctx, l, 17f).apply { setPadding(ctx.dp(50), ctx.dp(6), 0, 0) }) }
            col.addView(Glass.hbox(ctx).apply {
                setPadding(ctx.dp(50), ctx.dp(10), 0, 0)
                addView(pill(shell, "🔊") { Speech.say(ctx, "${it.title}. " + it.lines.joinToString(". ")); NotificationHub.markRead(it) })
                if (it.canReply) {
                    quickReplies.take(2).forEach { r ->
                        addView(pill(shell, r) {
                            val ok = NotificationHub.reply(ctx, it, r)
                            shell.log("reply to ${it.title}: $ok")
                            Speech.say(ctx, if (ok) "Gesendet" else "Senden fehlgeschlagen")
                        }.apply { maxLines = 2 }, Glass.lp(0, Glass.WRAP, 1f).apply { marginStart = ctx.dp(8) })
                    }
                    addView(pill(shell, "🎤") { Voice.dictate(shell) { t -> if (t.isNotBlank()) NotificationHub.reply(ctx, it, t) } },
                        Glass.lp(Glass.WRAP, Glass.WRAP).apply { marginStart = ctx.dp(8) })
                }
            })
        }
        Glass.pressable(col, 24, strong = open) {
            if (it.isMessage) { selected = if (open) null else it.key; shell.toggleDrawer(true) }
            else Speech.say(ctx, "${it.app}: ${it.title}. ${it.text}")
        }
        return col
    }

    private fun pill(shell: CarShell, label: String, onClick: () -> Unit) = Glass.text(shell.ctx, label, 15f, bold = true).apply {
        gravity = Gravity.CENTER
        setPadding(shell.ctx.dp(14), shell.ctx.dp(10), shell.ctx.dp(14), shell.ctx.dp(10))
        Glass.pressable(this, 20, onClick = onClick)
    }

    private fun header(shell: CarShell, title: String, extra: String) = Glass.hbox(shell.ctx).apply {
        addView(Glass.text(shell.ctx, title, 26f, light = true), Glass.lp(0, Glass.WRAP, 1f))
        addView(Glass.text(shell.ctx, extra, 18f, Glass.TEXT_DIM).apply { setPadding(0, 0, shell.ctx.dp(64), 0) })
        layoutParams = LinearLayout.LayoutParams(Glass.MATCH, Glass.WRAP)
    }

    private fun empty(shell: CarShell, s: String) = Glass.text(shell.ctx, s, 18f, Glass.TEXT_DIM).apply { setPadding(0, shell.ctx.dp(24), 0, 0) }

    fun ago(t: Long): String {
        val min = (System.currentTimeMillis() - t) / 60_000
        return when {
            min < 1 -> "gerade eben"
            min < 60 -> "vor $min Min."
            min < 24 * 60 -> "vor ${min / 60} Std."
            else -> "vor ${min / 1440} T."
        }
    }
}
