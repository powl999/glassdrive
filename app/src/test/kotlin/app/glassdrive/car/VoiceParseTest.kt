package app.glassdrive.car

import kotlin.test.Test
import kotlin.test.assertEquals

/** The spoken-command grammar, parsed with no side effects. */
class VoiceParseTest {
    @Test fun navigate() {
        // the parser lowercases the phrase, so destinations come back lowercased
        assertEquals(Voice.Command.Navigate("berlin"), Voice.parse("Navigiere nach Berlin"))
        assertEquals(Voice.Command.Navigate("zum bäcker"), Voice.parse("fahre zu zum Bäcker"))
    }

    @Test fun play() = assertEquals(Voice.Command.Play("jazz"), Voice.parse("spiele jazz"))

    @Test fun reply() = assertEquals(Voice.Command.Reply("bin gleich da"), Voice.parse("antworte bin gleich da"))

    @Test fun readMessages() = assertEquals(Voice.Command.ReadMessages, Voice.parse("lies meine Nachrichten vor"))

    @Test fun transport() {
        assertEquals(Voice.Command.Pause, Voice.parse("Pause"))
        assertEquals(Voice.Command.Next, Voice.parse("nächste"))
        assertEquals(Voice.Command.Next, Voice.parse("weiter"))
        assertEquals(Voice.Command.Previous, Voice.parse("vorherige"))
        assertEquals(Voice.Command.Previous, Voice.parse("zurück"))
    }

    @Test fun openScreen() {
        assertEquals(Voice.Command.Open(CarShell.Screen.CAMERAS), Voice.parse("öffne Blitzer"))
    }

    @Test fun unknown() = assertEquals(Voice.Command.Unknown("wie spät ist es"), Voice.parse("wie spät ist es"))
}
