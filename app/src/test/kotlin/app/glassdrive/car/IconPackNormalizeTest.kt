package app.glassdrive.car

import kotlin.test.Test
import kotlin.test.assertEquals

/** IconPack.normalize maps a package name to its drawable suffix. */
class IconPackNormalizeTest {
    @Test fun dotsToUnderscores() = assertEquals("com_spotify_music", IconPack.normalize("com.spotify.music"))
    @Test fun lowercases() = assertEquals("in_melo", IconPack.normalize("in.Melo"))
    @Test fun otherCharsToUnderscore() = assertEquals("de_blitzer_plus", IconPack.normalize("de-blitzer+plus"))
    @Test fun keepsDigitsAndUnderscore() = assertEquals("app_2_x", IconPack.normalize("app_2.x"))
}
