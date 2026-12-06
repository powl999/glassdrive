package app.glassdrive.notify

import android.app.Notification
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** NotificationHub.shouldShow decides what reaches the car screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotificationFilterTest {
    private val own = "app.glassdrive"
    private val other = "com.whatsapp"
    private val ongoing = Notification.FLAG_ONGOING_EVENT
    private val summary = Notification.FLAG_GROUP_SUMMARY

    @Test fun plainMessageShows() = assertTrue(NotificationHub.shouldShow(other, own, 0, isCall = false))
    @Test fun ownAppDropped() = assertFalse(NotificationHub.shouldShow(own, own, 0, isCall = false))
    @Test fun groupSummaryDropped() = assertFalse(NotificationHub.shouldShow(other, own, summary, isCall = false))
    @Test fun ongoingNonCallDropped() = assertFalse(NotificationHub.shouldShow(other, own, ongoing, isCall = false))

    /** The bug this fixes: an incoming call is often an ongoing notification; it must still show. */
    @Test fun ongoingCallShows() = assertTrue(NotificationHub.shouldShow(other, own, ongoing, isCall = true))
}
