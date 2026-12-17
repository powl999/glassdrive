package app.glassdrive.core.notify

import app.glassdrive.core.notify.NotifyRules.Shown
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NotifyRulesTest {
    @Test fun textOnlyWhereAllowed() {
        assertEquals(Shown.SENDER, NotifyRules.shown("sender", driving = false, textWhileDriving = true))
        assertEquals(Shown.APP, NotifyRules.shown("none", driving = false, textWhileDriving = true))
        assertEquals(Shown.FULL, NotifyRules.shown("full", driving = false, textWhileDriving = false))
        // driving: text only with the explicit setting
        assertEquals(Shown.SENDER, NotifyRules.shown("full", driving = true, textWhileDriving = false))
        assertEquals(Shown.FULL, NotifyRules.shown("full", driving = true, textWhileDriving = true))
        // unknown level falls back to the private default
        assertEquals(Shown.SENDER, NotifyRules.shown("???", driving = false, textWhileDriving = false))
    }

    private val msg = NotifyRules.Facts(own = false, ongoing = false, foregroundService = false, groupSummary = false, media = false, category = "msg", importance = 4, hasContent = true)

    @Test fun keepsMessagesOnly() {
        assertTrue(NotifyRules.keep(msg))
        assertFalse(NotifyRules.keep(msg.copy(own = true)))
        assertFalse(NotifyRules.keep(msg.copy(ongoing = true)))
        assertFalse(NotifyRules.keep(msg.copy(foregroundService = true)))
        assertFalse(NotifyRules.keep(msg.copy(groupSummary = true)))
        assertFalse(NotifyRules.keep(msg.copy(media = true)))
        assertFalse(NotifyRules.keep(msg.copy(category = "progress")))
        assertFalse(NotifyRules.keep(msg.copy(importance = 2)))
        assertFalse(NotifyRules.keep(msg.copy(hasContent = false)))
        assertTrue(NotifyRules.keep(msg.copy(category = null)))
    }

    @Test fun bannerRules() {
        assertTrue(NotifyRules.banner(isUpdate = false, onlyAlertOnce = false, passesDnd = true, initialLoad = false))
        assertTrue(NotifyRules.banner(isUpdate = true, onlyAlertOnce = false, passesDnd = true, initialLoad = false))
        assertFalse(NotifyRules.banner(isUpdate = true, onlyAlertOnce = true, passesDnd = true, initialLoad = false))
        assertFalse(NotifyRules.banner(isUpdate = false, onlyAlertOnce = false, passesDnd = false, initialLoad = false))
        assertFalse(NotifyRules.banner(isUpdate = false, onlyAlertOnce = false, passesDnd = true, initialLoad = true))
    }

    @Test fun ageLabels() {
        val clock = { _: Long -> "09:15" }
        assertEquals("jetzt", NotifyRules.age(100_000, 70_000, clock))
        assertEquals("3 Min", NotifyRules.age(1_000_000, 1_000_000 - 3 * 60_000, clock))
        assertEquals("2 Std", NotifyRules.age(10_000_000, 10_000_000 - 2 * 3_600_000 - 5, clock))
        assertEquals("09:15", NotifyRules.age(100_000_000, 1_000, clock))
        assertEquals("jetzt", NotifyRules.age(1_000, 5_000, clock))   // clock skew
    }

    @Test fun repliesPutAppChoicesFirst() {
        val r = NotifyRules.replies(listOf(" Super ", "", "Ja", "x", "y"))
        assertEquals(listOf("Super", "Ja", "x"), r.take(3))
        assertEquals(6, r.size)
        assertEquals(r.distinct(), r)
    }

    @Test fun ageExactBoundaries() {
        // The exact thresholds where an off-by-one would slip a label across: thenMs=0 so s = nowMs/1000.
        val clock = { _: Long -> "09:15" }
        assertEquals("jetzt", NotifyRules.age(59_000, 0, clock))        // 59 s still "jetzt"
        assertEquals("1 Min", NotifyRules.age(60_000, 0, clock))        // exactly 60 s flips to minutes
        assertEquals("59 Min", NotifyRules.age(3_599_000, 0, clock))
        assertEquals("1 Std", NotifyRules.age(3_600_000, 0, clock))     // exactly 1 h flips to hours
        assertEquals("5 Std", NotifyRules.age(21_599_000, 0, clock))
        assertEquals("09:15", NotifyRules.age(21_600_000, 0, clock))    // exactly 6 h flips to the clock
    }

    @Test fun snapchatKind() {
        assertEquals("Snap", NotifyRules.kind("com.snapchat.android", "hat dir einen Snap gesendet"))
        assertEquals("Snap", NotifyRules.kind("com.snapchat.android", "\uD83D\uDCF8 von Tom"))
        assertEquals("Chat", NotifyRules.kind("com.snapchat.android", "hat dir einen Chat gesendet"))
        assertEquals("Chat", NotifyRules.kind("com.snapchat.android", "na wie gehts"))
        assertEquals(null, NotifyRules.kind("com.whatsapp", "Snap"))
    }
}
