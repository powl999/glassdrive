package app.glassdrive.car

import app.glassdrive.R
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import app.glassdrive.car.Glass.dp
import app.glassdrive.notify.NotificationHub

/** Unified inbox: messages and other notifications in one list, conversation with replies on the right. */
object InboxScreens {
    var selected: String? = null
    val quickReplies = listOf("Bin unterwegs, melde mich gleich.", "Rufe dich gleich zurück.", "Ok 👍", "Bin in 10 Minuten da.")

    fun view(shell: CarShell): View {
        val ctx = shell.ctx
        val items = NotificationHub.all()
        val sel = items.firstOrNull { it.key == selected } ?: items.firstOrNull { it.isMessage }
        val row = Glass.hbox(ctx, Gravity.NO_GRAVITY).apply { setPadding(ctx.dp(18), ctx.dp(18), ctx.dp(18), ctx.dp(18)) }

        val list = Glass.vbox(ctx)
        list.addView(Glass.hbox(ctx).apply {
            addView(Glass.text(ctx, "Mitteilungen", 26f, light = true), Glass.lp(0, Glass.WRAP, 1f))
            if (items.isNotEmpty()) addView(Glass.text(ctx, "${items.size}", 16f, Glass.TEXT_DIM))
        }, Glass.lp(Glass.MATCH, Glass.WRAP))

        if (items.isEmpty()) {
            list.addView(Glass.text(ctx, if (NotificationHub.connected) "Keine Mitteilungen" else "Mitteilungszugriff fehlt", 16f, Glass.TEXT_DIM).apply {
                setPadding(0, ctx.dp(24), 0, 0)
            })
        } else items.forEach { it ->
            list.addView(Glass.hbox(ctx).apply {
                setPadding(ctx.dp(14), ctx.dp(12), ctx.dp(8), ctx.dp(12))
                addView(Glass.icon(ctx, if (it.isMessage) R.drawable.ic_chat else R.drawable.ic_bell, 22f, if (it.isMessage) Glass.YELLOW else Glass.GREEN), Glass.lp(ctx.dp(34), ctx.dp(34)))
                addView(Glass.vbox(ctx).apply {
                    setPadding(ctx.dp(10), 0, ctx.dp(4), 0)
                    addView(Glass.text(ctx, it.title, 16f, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                    addView(Glass.text(ctx, "${it.app} · ${ago(it.time)}", 12f, Glass.TEXT_DIM).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                    if (!it.isMessage) addView(Glass.text(ctx, it.text, 13f, Glass.TEXT_DIM).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, ctx.dp(2), 0, 0) })
                }, Glass.lp(0, Glass.WRAP, 1f))
                addView(Glass.icon(ctx, R.drawable.ic_close, 24f, Glass.TEXT_DIM).apply {
                    Glass.pressable(this, 26) { NotificationHub.dismiss(it); shell.invalidate(CarShell.Screen.MESSAGES) }
                }, Glass.lp(ctx.dp(52), ctx.dp(52)))
                Glass.pressable(this, 20, strong = it == sel) {
                    if (it.isMessage) { selected = it.key; shell.invalidate(CarShell.Screen.MESSAGES) }
                    else Speech.say(ctx, "${it.app}: ${it.title}. ${it.text}")
                }
            }, Glass.lp(Glass.MATCH, Glass.WRAP).apply { topMargin = ctx.dp(8) })
        }

        row.addView(ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(list) }, Glass.lp(ctx.dp(300), Glass.MATCH))
        row.addView(conversation(shell, sel), Glass.lp(0, Glass.MATCH, 1f).apply { marginStart = ctx.dp(16) })
        return row
    }

    private fun conversation(shell: CarShell, c: NotificationHub.Item?): View {
        val ctx = shell.ctx
        val box = Glass.vbox(ctx).apply { setPadding(ctx.dp(22), ctx.dp(18), ctx.dp(22), ctx.dp(18)); background = Glass.panel(ctx, 28) }
        if (c == null) return box.apply { gravity = Gravity.CENTER; addView(Glass.icon(ctx, R.drawable.ic_chat, 52f, Glass.TEXT_DIM)) }
        box.addView(Glass.hbox(ctx).apply {
            addView(Glass.text(ctx, c.title, 22f, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, Glass.lp(0, Glass.WRAP, 1f))
            addView(pill(shell, "🔊 Vorlesen") { Speech.say(ctx, "${c.title}. " + c.lines.joinToString(". ")); NotificationHub.markRead(c) })
        })
        val lines = Glass.vbox(ctx)
        c.lines.forEach { l -> lines.addView(Glass.text(ctx, l, 17f).apply { setPadding(0, ctx.dp(10), 0, 0) }) }
        box.addView(ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(lines) }, Glass.lp(Glass.MATCH, 0, 1f))
        if (c.canReply) {
            val replies = Glass.hbox(ctx).apply { setPadding(0, ctx.dp(12), 0, 0) }
            quickReplies.take(2).forEach { r ->
                replies.addView(pill(shell, r) {
                    val ok = NotificationHub.reply(ctx, c, r)
                    shell.log("reply to ${c.title}: $ok")
                    Speech.say(ctx, if (ok) "Gesendet" else "Senden fehlgeschlagen")
                }.apply { maxLines = 2 }, Glass.lp(0, Glass.WRAP, 1f).apply { marginEnd = ctx.dp(8) })
            }
            replies.addView(pill(shell, "🎤 Diktieren") { Voice.dictate(shell) { text -> if (text.isNotBlank()) NotificationHub.reply(ctx, c, text) } })
            box.addView(replies)
        }
        return box
    }

    private fun pill(shell: CarShell, label: String, onClick: () -> Unit) = Glass.text(shell.ctx, label, 14f, bold = true).apply {
        gravity = Gravity.CENTER
        setPadding(shell.ctx.dp(14), shell.ctx.dp(10), shell.ctx.dp(14), shell.ctx.dp(10))
        Glass.pressable(this, 18, onClick = onClick)
    }

    fun ago(t: Long, now: Long = System.currentTimeMillis()): String {
        val min = ((now - t) / 60_000).coerceAtLeast(0)   // clamp future times / clock skew
        return when {
            min < 1 -> "gerade eben"
            min < 60 -> "vor $min Min."
            min < 24 * 60 -> "vor ${min / 60} Std."
            else -> "vor ${min / 1440} T."
        }
    }
}
