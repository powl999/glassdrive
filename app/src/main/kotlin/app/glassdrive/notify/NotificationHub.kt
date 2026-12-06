package app.glassdrive.notify

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Collects the phone's notifications for the car screen (notification centre, 8 s banner, messages).
 * Needs notification access: `adb shell cmd notification allow_listener app.glassdrive/app.glassdrive.notify.NotificationHub`.
 */
class NotificationHub : NotificationListenerService() {

    data class Item(
        val key: String,
        val pkg: String,
        val app: String,
        val title: String,
        val text: String,
        val time: Long,
        val isMessage: Boolean,
        /** last lines of a conversation (sender: text), newest last */
        val lines: List<String>,
        val reply: Notification.Action?,
        val markRead: Notification.Action?,
        val contentIntent: PendingIntent?,
        val isCall: Boolean = false,
        val answer: Notification.Action? = null,
        val decline: Notification.Action? = null,
    ) {
        val canReply get() = reply?.remoteInputs?.isNotEmpty() == true
    }

    override fun onListenerConnected() {
        instance = this
        runCatching { activeNotifications }.getOrNull()?.forEach { add(it, announce = false) }
        changed()
    }

    override fun onListenerDisconnected() { if (instance === this) instance = null }

    override fun onNotificationPosted(sbn: StatusBarNotification) { add(sbn, announce = true); changed() }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        synchronized(items) { items.removeAll { it.key == sbn.key } }
        changed()
    }

    private fun add(sbn: StatusBarNotification, announce: Boolean) {
        val n = sbn.notification
        val e = n.extras
        val isCall = n.category == Notification.CATEGORY_CALL
        if (!shouldShow(sbn.packageName, packageName, n.flags, isCall)) return
        val title = e.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE) ?: e.getCharSequence(Notification.EXTRA_TITLE)
            ?: if (isCall) "Anruf" else return
        val messages = Notification.MessagingStyle.Message.getMessagesFromBundleArray(e.getParcelableArray(Notification.EXTRA_MESSAGES, android.os.Parcelable::class.java))
        val lines = messages.takeLast(6).map { m -> listOfNotNull(m.senderPerson?.name, m.text).joinToString(": ") }
        val text = messages.lastOrNull()?.text ?: e.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: e.getCharSequence(Notification.EXTRA_TEXT) ?: ""
        val actions = n.actions.orEmpty()
        val reply = actions.firstOrNull { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true }
        val read = actions.firstOrNull { it.semanticAction == Notification.Action.SEMANTIC_ACTION_MARK_AS_READ }
        val isMessage = !isCall && (n.category == Notification.CATEGORY_MESSAGE || messages.isNotEmpty() || reply != null)
        val app = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString() }.getOrDefault(sbn.packageName)
        val answer = actions.firstOrNull { it.semanticAction == Notification.Action.SEMANTIC_ACTION_CALL }
        val decline = actions.firstOrNull { a ->
            a.title?.toString()?.contains(Regex("ablehn|reject|declin|dismiss", RegexOption.IGNORE_CASE)) == true
        }
        val item = Item(sbn.key, sbn.packageName, app, title.toString(), text.toString(), sbn.postTime, isMessage,
            lines.ifEmpty { listOf(text.toString()) }, reply, read, n.contentIntent, isCall, answer, decline)
        if (isCall) main.post { onNew.forEach { it(item) } }
        synchronized(items) {
            items.removeAll { it.key == item.key }
            items.add(0, item)
            while (items.size > 50) items.removeAt(items.size - 1)
        }
        if (announce && (isMessage || n.flags and Notification.FLAG_ONLY_ALERT_ONCE == 0)) {
            main.post { onNew.forEach { it(item) } }
        }
    }

    companion object {
        private val main = Handler(Looper.getMainLooper())
        @Volatile var instance: NotificationHub? = null
            private set
        private val items = ArrayList<Item>()
        /** Called on the main thread whenever the list changes. */
        val onChange = LinkedHashSet<() -> Unit>()
        /** Called on the main thread for a fresh notification worth a banner. */
        val onNew = LinkedHashSet<(Item) -> Unit>()

        /**
         * Whether a posted notification belongs on the car screen. Drops our own notifications and
         * group summaries always, and ongoing notifications — *except* an ongoing incoming call,
         * which must still reach the call banner. Pure so it can be unit-tested.
         */
        fun shouldShow(pkg: String, ownPkg: String, flags: Int, isCall: Boolean): Boolean {
            if (pkg == ownPkg) return false
            if (flags and Notification.FLAG_GROUP_SUMMARY != 0) return false
            if (flags and Notification.FLAG_ONGOING_EVENT != 0 && !isCall) return false
            return true
        }

        fun component(ctx: Context) = ComponentName(ctx, NotificationHub::class.java)
        fun all(): List<Item> = synchronized(items) { items.sortedByDescending { it.time } }
        fun messages(): List<Item> = all().filter { it.isMessage }
        val connected get() = instance != null

        private fun changed() = main.post { onChange.forEach { it() } }

        /** Sends [text] through the notification's reply action. */
        fun reply(ctx: Context, item: Item, text: String): Boolean {
            val action = item.reply ?: return false
            val inputs = action.remoteInputs ?: return false
            val intent = Intent()
            val results = Bundle().apply { inputs.forEach { putCharSequence(it.resultKey, text) } }
            RemoteInput.addResultsToIntent(inputs, intent, results)
            return runCatching { action.actionIntent.send(ctx, 0, intent); true }.getOrDefault(false)
        }

        fun markRead(item: Item) { runCatching { item.markRead?.actionIntent?.send() } }

        fun dismiss(item: Item) { runCatching { instance?.cancelNotification(item.key) } }

        /** For the car preview / tests: inject a fake notification. */
        fun inject(item: Item) {
            synchronized(items) { items.removeAll { it.key == item.key }; items.add(0, item) }
            changed(); main.post { onNew.forEach { it(item) } }
        }
    }
}
