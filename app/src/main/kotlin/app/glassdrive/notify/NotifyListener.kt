package app.glassdrive.notify

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Notification access: messages for the car ([NotifyHub]) and, through the same permission, the
 * media sessions of all music apps (MediaHub). Callbacks arrive on the main thread.
 */
class NotifyListener : NotificationListenerService() {
    override fun onListenerConnected() = NotifyHub.attach(this)
    override fun onListenerDisconnected() = NotifyHub.detach()
    override fun onNotificationPosted(sbn: StatusBarNotification) = NotifyHub.posted(this, sbn)
    override fun onNotificationRemoved(sbn: StatusBarNotification) = NotifyHub.removed(sbn)
}
