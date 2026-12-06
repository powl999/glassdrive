package app.glassdrive.link

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** The reconnect backoff schedule from CarLinkService. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReconnectBackoffTest {
    @Test fun recentGoodSessionWaitsShortFixed() {
        assertEquals(5_000L, CarLinkService.nextReconnectDelay(recentGoodSession = true, currentDelay = 20_000L))
    }

    @Test fun repeatedFailuresBackOffExponentially() {
        var d = 2_500L
        d = CarLinkService.nextReconnectDelay(false, d); assertEquals(5_000L, d)
        d = CarLinkService.nextReconnectDelay(false, d); assertEquals(10_000L, d)
        d = CarLinkService.nextReconnectDelay(false, d); assertEquals(20_000L, d)
        d = CarLinkService.nextReconnectDelay(false, d); assertEquals(30_000L, d)  // capped
        d = CarLinkService.nextReconnectDelay(false, d); assertEquals(30_000L, d)  // stays capped
    }
}
