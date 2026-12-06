package app.glassdrive.maps

import android.hardware.display.DisplayManager
import org.junit.Assert.assertEquals
import org.junit.Test

class DisplayFlagsTest {
    @Test fun privateAndNoOwnDisplayGroup_soTheDisplayStaysOnWhenThePhoneSleeps() {
        for (shell in listOf(false, true)) {
            assertEquals(0, displayFlags(shell) and DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC)
            assertEquals(0, displayFlags(shell) and (1 shl 11))
        }
    }

    @Test fun onlyTheShellOwnedDisplayIsTrustedSoShellCanLaunchAppsOnIt() {
        assertEquals(2 or 8 or (1 shl 8), displayFlags(false))
        assertEquals(2 or 8 or (1 shl 8) or (1 shl 10), displayFlags(true))
    }
}
