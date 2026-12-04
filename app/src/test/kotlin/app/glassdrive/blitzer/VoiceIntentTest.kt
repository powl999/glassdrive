package app.glassdrive.blitzer

import android.net.Uri
import app.glassdrive.car.Voice
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** mapsIntent is a pure URL builder; Robolectric gives us real Intent/Uri. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VoiceIntentTest {
    @Test fun buildsGoogleNavigationIntent() {
        val intent = Voice.mapsIntent("Berlin Alexanderplatz")
        assertEquals("com.google.android.apps.maps", intent.`package`)
        val data = intent.data.toString()
        assertTrue(data.startsWith("google.navigation:q="))
        assertTrue(data.contains(Uri.encode("Berlin Alexanderplatz")))
    }

    @Test fun encodesSpecialCharacters() {
        val data = Voice.mapsIntent("Café Müller & Co.").data.toString()
        assertTrue(data.contains(Uri.encode("Café Müller & Co.")))
    }
}
