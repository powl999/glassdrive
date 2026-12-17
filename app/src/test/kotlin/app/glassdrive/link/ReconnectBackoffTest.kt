package app.glassdrive.link

import org.junit.Assert.assertEquals
import org.junit.Test

/** The dongle reconnect schedule: short fixed wait after a good session, exponential backoff capped at 30 s. */
class ReconnectBackoffTest {
    @Test fun recentGoodSessionWaitsShortFixed() {
        assertEquals(5_000L, nextReconnectDelay(recentGoodSession = true, currentDelay = 20_000L))
    }

    @Test fun repeatedFailuresBackOffExponentially() {
        var d = 2_500L
        d = nextReconnectDelay(false, d); assertEquals(5_000L, d)
        d = nextReconnectDelay(false, d); assertEquals(10_000L, d)
        d = nextReconnectDelay(false, d); assertEquals(20_000L, d)
        d = nextReconnectDelay(false, d); assertEquals(30_000L, d)  // capped
        d = nextReconnectDelay(false, d); assertEquals(30_000L, d)  // stays capped
    }
}