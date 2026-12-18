package app.glassdrive.protocol

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 19.12.: guidance/system started at setup made the radio duck the music for the whole drive. */
class AudioStartTest {
    @Test
    fun onlyMediaStartsAtSetup() {
        assertTrue(startsAtSetup(3))
        assertFalse(startsAtSetup(1))
        assertFalse(startsAtSetup(2))
        assertFalse(startsAtSetup(4))
    }
}
