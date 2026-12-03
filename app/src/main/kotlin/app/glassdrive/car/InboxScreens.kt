package app.glassdrive.car

import app.glassdrive.R
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import app.glassdrive.car.Glass.dp
import app.glassdrive.notify.NotificationHub

/** Notification centre and messages (conversation list + conversation with quick replies). */
object InboxScreens {
    /** Conversation shown on the messages screen (notification key). */
    var selected: String? = null

    val quickReplies = listOf("Bin unterwegs, melde mich gleich.", "Rufe dich gleich zurück.", "Ok 👍", "Bin in 10 Minuten da.")

    fun notifications(shell: CarShell): View {
        val ctx = shell.ctx
        val items = NotificationHub.all()
        val list = Glass.vbox(ctx).apply { setPadding(ctx.dp(22), ctx.dp(18), ctx.dp(22), ctx.dp(18)) }
        list.addView(header(shell, "Mitteilungen", if (items.isEmpty()) "" else "${items.size}"))
        if (items.isEmpty()) list.addView(empty(shell, if (NotificationHub.connected) "Keine Mitteilungen" else "Mitteilungszugriff fehlt"))
        items.forEach { it -> list.addView(card(shell, it), Glass.lp(Glass.MATCH, Glass.WRAP).apply { topMargin = ctx.dp(10) }) }
        return ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(list) }
    }

    private fun card(shell: CarShell, it: NotificationHub.Item): View {
        val ctx = shell.ctx
        return Glass.hbox(ctx).apply {
            setPadding(ctx.dp(18), ctx.dp(14), ctx.dp(12), ctx.dp(14))
            addView(Glass.icon(ctx, if (it.isMessage) R.drawable.ic_chat else R.drawable.ic_bell, 26f, if (it.isMessage) Glass.YELLOW else Glass.GREEN), Glass.lp(ctx.dp(44), ctx.dp(44)))
            addView(Glass.vbox(ctx).apply {
                setPadding(ctx.dp(12), 0, ctx.dp(8), 0)
                addView(Glass.text(ctx, "${it.app} · ${ago(it.time)}", 13f, Glass.TEXT_DIM))
                addView(Glass.text(ctx, it.title, 18f, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, ctx.dp(4), 0, 0) })
                addView(Glass.text(ctx, it.text, 16f, Glass.TEXT_DIM).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(0, ctx.dp(3), 0, 0) })
            }, Glass.lp(0, Glass.WRAP, 1f))
            addView(Glass.icon(ctx, R.drawable.ic_close, 20f, Glass.TEXT_DIM).apply {
                Glass.pressable(this, 22) { NotificationHub.dismiss(it) }
            }, Glass.lp(ctx.dp(52), ctx.dp(52)))
            Glass.pressable(this, 24) {
                if (it.isMessage) { selected = it.key; shell.show(CarShell.Screen.MESSAGES) } else Speech.say(ctx, "${it.app}: ${it.title}. ${it.text}")
            }
        }
    }

    fun messages(shell: CarShell): View {
        val ctx = shell.ctx
        val convs = NotificationHub.messages()
        val sel = convs.firstOrNull { it.key == selected } ?: convs.firstOrNull()
        val row = Glass.hbox(ctx, Gravity.NO_GRAVITY).apply { setPadding(ctx.dp(18), ctx.dp(18), ctx.dp(18), ctx.dp(18)) }

        val list = Glass.vbox(ctx)
        list.addView(header(shell, "Nachrichten", ""))
        if (convs.isEmpty()) list.addView(empty(shell, "Keine neuen Nachrichten"))
        convs.forEach { c ->
            list.addView(Glass.vbox(ctx).apply {
                setPadding(ctx.dp(16), ctx.dp(12), ctx.dp(16), ctx.dp(12))
                addView(Glass.text(ctx, c.title, 17f, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                addView(Glass.text(ctx, "${c.app} · ${ago(c.time)}", 13f, Glass.TEXT_DIM).apply { setPadding(0, ctx.dp(3), 0, 0) })
                Glass.pressable(this, 20, strong = c == sel) { selected = c.key; shell.invalidate(CarShell.Screen.MESSAGES) }
            }, Glass.lp(Glass.MATCH, Glass.WRAP).apply { topMargin = ctx.dp(8) })
        }
        row.addView(ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(list) }, Glass.lp(ctx.dp(300), Glass.MATCH))
        row.addView(conversation(shell, sel), Glass.lp(0, Glass.MATCH, 1f).apply { marginStart = ctx.dp(16) })
        return row
    }

    private fun conversation(shell: CarShell, c: NotificationHub.Item?): View {
        val ctx = shell.ctx
        val box = Glass.vbox(ctx).apply { setPadding(ctx.dp(22), ctx.dp(18), ctx.dp(22), ctx.dp(18)); background = Glass.panel(ctx, 28) }
        if (c == null) return box.apply { gravity = Gravity.CENTER; addView(Glass.icon(ctx, R.drawable.ic_chat, 56f, Glass.YELLOW)) }
        box.addView(Glass.hbox(ctx).apply {
            addView(Glass.text(ctx, c.title, 24f, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, Glass.lp(0, Glass.WRAP, 1f))
            addView(pill(shell, "🔊 Vorlesen") { Speech.say(ctx, "${c.title}. " + c.lines.joinToString(". ")); NotificationHub.markRead(c) })
        })
        val lines = Glass.vbox(ctx)
        c.lines.forEach { l -> lines.addView(Glass.text(ctx, l, 18f).apply { setPadding(0, ctx.dp(10), 0, 0) }) }
        box.addView(ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(lines) }, Glass.lp(Glass.MATCH, 0, 1f))
        if (c.canReply) {
            val replies = Glass.hbox(ctx).apply { setPadding(0, ctx.dp(12), 0, 0) }
            quickReplies.take(3).forEach { r ->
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

    private fun pill(shell: CarShell, label: String, onClick: () -> Unit) = Glass.text(shell.ctx, label, 15f, bold = true).apply {
        gravity = Gravity.CENTER
        setPadding(shell.ctx.dp(16), shell.ctx.dp(12), shell.ctx.dp(16), shell.ctx.dp(12))
        Glass.pressable(this, 20, onClick = onClick)
    }

    private fun header(shell: CarShell, title: String, extra: String) = Glass.hbox(shell.ctx).apply {
        addView(Glass.text(shell.ctx, title, 28f, light = true), Glass.lp(0, Glass.WRAP, 1f))
        addView(Glass.text(shell.ctx, extra, 18f, Glass.TEXT_DIM))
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
