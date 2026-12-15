package app.glassdrive.notify

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Notification access: messages for the car and the media sessions of all music apps. Filled in 12d/12e. */
class NotifyListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {}
    override fun onNotificationRemoved(sbn: StatusBarNotification) {}
}
