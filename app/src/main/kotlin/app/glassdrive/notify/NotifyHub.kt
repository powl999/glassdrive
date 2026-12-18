package app.glassdrive.notify

import android.app.Notification
import android.app.NotificationManager
import android.app.Person
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import app.glassdrive.core.notify.NotifyRules
import app.glassdrive.util.L

/**
 * Messages for the car, read from the phone's notifications. Mirrors what is in the phone's
 * notification shade: a message gone on the phone is gone in the car. Held in memory only, never
 * written anywhere, and no content ever goes to the log.
 */
object NotifyHub {
    class Line(val sender: String?, val text: String)

    class Msg(
        val key: String,
        val pkg: String,
        val app: String,
        val appIcon: Drawable?,
        /** Conversation (group) title or the sender. */
        val title: String,
        val sender: String?,
        val text: String?,
        val lines: List<Line>,
        val time: Long,
        val avatar: Bitmap?,
        val reply: Notification.Action?,
        val choices: List<String>,
        val markRead: Notification.Action?,
        /** Tap target of the notification: opens the chat in the app (car display). */
        val open: android.app.PendingIntent? = null,
    ) {
        val canReply get() = reply != null
    }

    private val main = Handler(Looper.getMainLooper())
    private var listener: NotificationListenerService? = null
    /** Status from the system itself (network, USB, battery), never a message to read in the car. */
    private val SYSTEM_PKGS = setOf("android", "com.android.systemui", "com.android.settings", "com.android.networkstack", "com.android.networkstack.tethering", "com.android.phone", "com.android.bluetooth", "com.google.android.networkstack")

    private val msgs = LinkedHashMap<String, Msg>()
    private val listeners = mutableListOf<() -> Unit>()
    private val bannerListeners = mutableListOf<(Msg) -> Unit>()
    /** Messages newer than this are unread (set when the messages page is opened). */
    private var seenAt = 0L

    val connected get() = listener != null
    /** Debug shots: only the made-up test messages, so no real notification of the test device ends up in docs. */
    @Volatile var debugOnlyFake = false
    private fun visible() = msgs.values.filter { !debugOnlyFake || it.pkg == "app.glassdrive" }
    val all: List<Msg> get() = visible().sortedByDescending { it.time }
    val unread: Int get() = visible().count { it.time > seenAt }

    fun hasAccess(ctx: Context): Boolean = ctx.getSystemService(NotificationManager::class.java)
        .isNotificationListenerAccessGranted(ComponentName(ctx, NotifyListener::class.java))

    fun observe(l: () -> Unit): () -> Unit { listeners += l; return { listeners -= l } }
    fun onBanner(l: (Msg) -> Unit): () -> Unit { bannerListeners += l; return { bannerListeners -= l } }
    fun markSeen() { val had = unread; seenAt = System.currentTimeMillis(); if (had > 0) changed() }
    fun get(key: String) = msgs[key]
    /** Debug: keys only (package|id), never content. */
    fun debugKeys() = msgs.keys.joinToString(",") { it.split("|").let { p -> "${p.getOrNull(1)}#${p.getOrNull(2)}" } } + " connected=$connected"

    // ------------------------------------------------------------------ from the listener (main thread)

    internal fun attach(l: NotificationListenerService) {
        listener = l
        msgs.clear()
        val active = runCatching { l.activeNotifications }.getOrNull().orEmpty()
        for (sbn in active) add(l, sbn, initialLoad = true)
        L.i("notify", "listener on, ${msgs.size} messages")
        changed()
    }

    internal fun detach() { listener = null; msgs.clear(); changed() }

    internal fun posted(l: NotificationListenerService, sbn: StatusBarNotification) {
        val m = add(l, sbn, initialLoad = false) ?: run { if (msgs.remove(sbn.key) != null) changed(); return }
        changed()
        if (m.second) bannerListeners.toList().forEach { it(m.first) }
    }

    internal fun removed(sbn: StatusBarNotification) { if (msgs.remove(sbn.key) != null) changed() }

    /** Returns the message and whether it deserves a banner, or null if it is not a message. */
    private fun add(l: NotificationListenerService, sbn: StatusBarNotification, initialLoad: Boolean): Pair<Msg, Boolean>? {
        val n = sbn.notification
        val x = n.extras
        val ranking = NotificationListenerService.Ranking()
        val ranked = runCatching { l.currentRanking.getRanking(sbn.key, ranking) }.getOrDefault(false)
        val importance = if (ranked) ranking.importance else NotificationManager.IMPORTANCE_DEFAULT
        val title = (x.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE) ?: x.getCharSequence(Notification.EXTRA_TITLE))?.toString()?.trim().orEmpty()
        val lines = lines(x)
        val text = lines.lastOrNull()?.text ?: (x.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: x.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim()
        val facts = NotifyRules.Facts(
            own = sbn.packageName == l.packageName && n.channelId != app.glassdrive.debug.FakeMessages.CHANNEL,
            ongoing = sbn.isOngoing || n.flags and Notification.FLAG_ONGOING_EVENT != 0,
            foregroundService = n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0,
            groupSummary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            media = x.containsKey(Notification.EXTRA_MEDIA_SESSION) || n.category == Notification.CATEGORY_TRANSPORT,
            category = n.category, importance = importance,
            hasContent = title.isNotEmpty() || !text.isNullOrEmpty(),
        )
        // Android itself (18.12.: "AutoKit-7548 has no internet access" as a banner in the car): no message
        if (sbn.packageName in SYSTEM_PKGS) return null
        if (!NotifyRules.keep(facts)) { if (sbn.packageName == l.packageName) L.i("notify", "skip own #${sbn.id}: ${facts.copy(category = facts.category)}"); return null }
        val ctx: Context = l
        val pm = ctx.packageManager
        val appInfo = runCatching { pm.getApplicationInfo(sbn.packageName, 0) }.getOrNull()
        val actions = n.actions.orEmpty()
        val reply = actions.firstOrNull { it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY && it.hasFreeForm() }
            ?: actions.firstOrNull { it.hasFreeForm() }
        val isUpdate = msgs.containsKey(sbn.key)
        val m = Msg(
            key = sbn.key, pkg = sbn.packageName,
            app = appInfo?.let { pm.getApplicationLabel(it).toString() } ?: sbn.packageName,
            appIcon = appInfo?.let { runCatching { pm.getApplicationIcon(it) }.getOrNull() },
            title = title.ifEmpty { appInfo?.let { pm.getApplicationLabel(it).toString() } ?: "" },
            sender = lines.lastOrNull()?.sender?.takeIf { it != title },
            text = text?.takeIf { it.isNotEmpty() },
            lines = lines.takeLast(6),
            time = if (n.`when` > 0) n.`when` else sbn.postTime,
            avatar = runCatching { n.getLargeIcon()?.loadDrawable(ctx)?.let { bitmap(it, 128) } }.getOrNull(),
            reply = reply,
            choices = reply?.remoteInputs?.flatMap { it.choices?.map(CharSequence::toString).orEmpty() }.orEmpty(),
            markRead = actions.firstOrNull { it.semanticAction == Notification.Action.SEMANTIC_ACTION_MARK_AS_READ },
            open = n.contentIntent,
        )
        msgs[sbn.key] = m
        val passesDnd = !ranked || ranking.matchesInterruptionFilter()
        val banner = NotifyRules.banner(isUpdate, n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0, passesDnd, initialLoad)
        return m to banner
    }

    private fun Notification.Action.hasFreeForm() = remoteInputs?.any { it.allowFreeFormInput } == true

    /** Messages of a MessagingStyle notification (sender + text), oldest first. */
    private fun lines(x: Bundle): List<Line> {
        @Suppress("DEPRECATION")
        val arr = x.getParcelableArray(Notification.EXTRA_MESSAGES) ?: return emptyList()
        return arr.mapNotNull { p ->
            val b = p as? Bundle ?: return@mapNotNull null
            val text = b.getCharSequence("text")?.toString()?.trim() ?: return@mapNotNull null
            @Suppress("DEPRECATION")
            val person = b.getParcelable<Person>("sender_person")
            // no sender = written by the phone owner (MessagingStyle convention)
            Line((person?.name ?: b.getCharSequence("sender"))?.toString() ?: "Ich", text)
        }
    }

    private fun bitmap(d: Drawable, px: Int): Bitmap {
        if (d is BitmapDrawable && d.bitmap != null) return d.bitmap
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, px, px); d.draw(Canvas(b))
        return b
    }

    private fun changed() { if (Looper.myLooper() == Looper.getMainLooper()) fire() else main.post { fire() } }
    private fun fire() = listeners.toList().forEach { it() }

    // ------------------------------------------------------------------ actions from the car

    /** Removes the message on the phone too (swipe in the car = swipe on the phone). */
    fun dismiss(key: String) {
        runCatching { listener?.cancelNotification(key) }
        if (msgs.remove(key) != null) changed()
    }

    fun dismissAll() {
        val keys = msgs.keys.toList()
        keys.forEach { runCatching { listener?.cancelNotification(it) } }
        msgs.clear(); changed()
    }

    /** Sends [text] through the app's own reply action. Only possible where the app offers one. */
    fun reply(ctx: Context, key: String, text: String, fromChoice: Boolean): Boolean {
        val a = msgs[key]?.reply ?: return false
        val inputs = a.remoteInputs ?: return false
        return runCatching {
            val intent = Intent()
            val results = Bundle().apply { inputs.forEach { if (it.allowFreeFormInput) putCharSequence(it.resultKey, text) } }
            RemoteInput.addResultsToIntent(inputs, intent, results)
            RemoteInput.setResultsSource(intent, if (fromChoice) RemoteInput.SOURCE_CHOICE else RemoteInput.SOURCE_FREE_FORM_INPUT)
            a.actionIntent.send(ctx, 0, intent)
            L.i("notify", "reply sent")
            true
        }.getOrElse { L.w("notify", "reply failed: ${it.javaClass.simpleName}"); false }
    }

    fun markRead(ctx: Context, key: String): Boolean {
        val a = msgs[key]?.markRead ?: return false
        return runCatching { a.actionIntent.send(ctx, 0, Intent()); true }.getOrDefault(false)
    }
}
