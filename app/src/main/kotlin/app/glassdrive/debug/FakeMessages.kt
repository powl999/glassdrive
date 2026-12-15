package app.glassdrive.debug

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Icon
import app.glassdrive.R
import app.glassdrive.util.L

/**
 * Debug only: three chat-like notifications from GlassDrive itself (a person with reply, a group
 * with reply, a parcel note without), so messages, banners and replies can be tested on a device
 * without messengers. They pass through the normal notification listener. DebugReceiver
 * do=msgs (v=0 removes them). Contents are made up.
 */
object FakeMessages {
    const val CHANNEL = "gd_debug_msgs"
    private const val KEY_TEXT = "reply"
    /** Own ids: 1 is the foreground service notification. */
    private const val BASE = 9100
    private val me = Person.Builder().setName("Ich").build()
    private val history = HashMap<Int, MutableList<Notification.MessagingStyle.Message>>()

    fun post(ctx: Context, which: Int = -1) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Test-Nachrichten (Debug)", NotificationManager.IMPORTANCE_HIGH))
        val now = System.currentTimeMillis()
        val anna = Person.Builder().setName("Anna Berger").setIcon(Icon.createWithBitmap(face(0xFFD9774A.toInt(), "A"))).build()
        val mama = Person.Builder().setName("Mama").build()
        val papa = Person.Builder().setName("Papa").build()
        if (which == -1 || which == 1) {
            history[BASE + 1] = mutableListOf(
                Notification.MessagingStyle.Message("Hast du an die Bremsbeläge gedacht?", now - 6 * 60_000, anna),
                Notification.MessagingStyle.Message("Ich bin ab 18 Uhr zuhause.", now, anna))
            show(ctx, BASE + 1, null, anna, listOf("Ja, erledigt", "Mache ich morgen"))
        }
        if (which == -1 || which == 2) {
            history[BASE + 2] = mutableListOf(
                Notification.MessagingStyle.Message("Essen ist um 19 Uhr fertig.", now - 2 * 60_000, mama),
                Notification.MessagingStyle.Message("Bringst du Brot mit?", now - 30_000, papa))
            show(ctx, BASE + 2, "Familie", null, emptyList())
        }
        if (which == -1 || which == 3) {
            nm.notify(BASE + 3, Notification.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.gd_bell)
                .setContentTitle("Paket kommt heute").setContentText("Zustellung zwischen 14 und 16 Uhr.")
                .setWhen(now - 40 * 60_000).setShowWhen(true).build())
        }
        L.i("debug", "fake messages posted")
    }

    fun clear(ctx: Context) { ctx.getSystemService(NotificationManager::class.java).let { nm -> (1..3).forEach { nm.cancel(BASE + it) } }; history.clear() }

    private fun show(ctx: Context, id: Int, group: String?, avatar: Person?, choices: List<String>) {
        val style = Notification.MessagingStyle(me).setConversationTitle(group).setGroupConversation(group != null)
        history[id].orEmpty().forEach { style.addMessage(it) }
        val input = RemoteInput.Builder(KEY_TEXT).setLabel("Antworten").setChoices(choices.toTypedArray()).build()
        val pi = PendingIntent.getBroadcast(ctx, id, Intent(ctx, FakeReplyReceiver::class.java).putExtra("id", id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        val reply = Notification.Action.Builder(Icon.createWithResource(ctx, R.drawable.gd_reply), "Antworten", pi)
            .addRemoteInput(input).setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY).setAllowGeneratedReplies(true).build()
        val read = Notification.Action.Builder(Icon.createWithResource(ctx, R.drawable.gd_check), "Gelesen",
            PendingIntent.getBroadcast(ctx, 100 + id, Intent(ctx, FakeReplyReceiver::class.java).putExtra("id", id).putExtra("read", true), PendingIntent.FLAG_IMMUTABLE))
            .setSemanticAction(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ).build()
        val b = Notification.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.gd_messages).setStyle(style)
            .setCategory(Notification.CATEGORY_MESSAGE).addAction(reply).addAction(read)
            .setOnlyAlertOnce(false).setShowWhen(true).setWhen(history[id]?.lastOrNull()?.timestamp ?: System.currentTimeMillis())
        avatar?.icon?.let { b.setLargeIcon(it) }
        ctx.getSystemService(NotificationManager::class.java).notify(id, b.build())
    }

    internal fun onReply(ctx: Context, id: Int, text: CharSequence?, read: Boolean) {
        if (read) { ctx.getSystemService(NotificationManager::class.java).cancel(id); return }
        if (text.isNullOrBlank()) return
        L.i("debug", "fake reply received (${text.length} chars)")
        history.getOrPut(id) { mutableListOf() } += Notification.MessagingStyle.Message(text, System.currentTimeMillis(), null as Person?)
        show(ctx, id, if (id == BASE + 2) "Familie" else null, null, emptyList())
    }

    private fun face(color: Int, letter: String): Bitmap {
        val b = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(color)
        c.drawText(letter, 96f, 128f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFFFFFFFF.toInt(); textSize = 96f; textAlign = Paint.Align.CENTER; isFakeBoldText = true })
        return b
    }
}

/** Receives the debug replies (not exported: only the PendingIntents above reach it). */
class FakeReplyReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val text = RemoteInput.getResultsFromIntent(i)?.getCharSequence("reply")
        FakeMessages.onReply(ctx, i.getIntExtra("id", 0), text, i.getBooleanExtra("read", false))
    }
}
