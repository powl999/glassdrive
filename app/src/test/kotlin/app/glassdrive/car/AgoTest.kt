package app.glassdrive.car

import kotlin.test.Test
import kotlin.test.assertEquals

/** InboxScreens.ago is pure relative-time formatting. */
class AgoTest {
    private val now = 1_000_000_000L

    @Test fun recent() = assertEquals("gerade eben", InboxScreens.ago(now - 30_000, now))
    @Test fun minutes() = assertEquals("vor 5 Min.", InboxScreens.ago(now - 5 * 60_000, now))
    @Test fun hours() = assertEquals("vor 2 Std.", InboxScreens.ago(now - 2 * 3600_000, now))
    @Test fun days() = assertEquals("vor 3 T.", InboxScreens.ago(now - 3 * 24 * 3600_000L, now))
    @Test fun futureClampsToNow() = assertEquals("gerade eben", InboxScreens.ago(now + 60_000, now))
}
