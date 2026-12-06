package app.glassdrive.notify

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** The progress bar stands still without extrapolating the reported position. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MediaPositionTest {
    private val hub = MediaHub

    @Test fun advancesWhilePlaying() {
        assertEquals(2_500, hub.livePosition(1_000, 100_000, true, 101_500))
    }

    @Test fun standsStillWhilePaused() {
        assertEquals(1_000, hub.livePosition(1_000, 100_000, false, 101_500))
    }

    @Test fun ignoresUnknownUpdateTime() {
        assertEquals(1_000, hub.livePosition(1_000, 0, true, 101_500))
    }

    @Test fun neverGoesBackwardsWhenTheClockMovesBack() {
        assertEquals(1_000, hub.livePosition(1_000, 100_000, true, 99_000))
    }

    @Test fun clampsNegativePositions() {
        assertEquals(0, hub.livePosition(-5, 0, false, 10))
    }

    @Test fun formatsTrackTime() {
        assertEquals("0:00", hub.clockText(0))
        assertEquals("0:05", hub.clockText(5_000))
        assertEquals("1:23", hub.clockText(83_000))
        assertEquals("1:02:03", hub.clockText(3_723_000))
        assertEquals("0:00", hub.clockText(-1_000))   // negatives clamp
    }
}
