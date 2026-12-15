package app.glassdrive.car

import android.content.Context
import app.glassdrive.assist.Assist

/** Things the car UI asks the phone to do. */
object CarActions {
    /**
     * Starts the phone's assistant (Google Assistant / Gemini): the assistant listens with the
     * phone's microphone and answers over the phone's audio (car speakers via Bluetooth). The
     * phase (listening/speaking) is shown in the car UI and the music is ducked while it runs —
     * see [app.glassdrive.assist.Assist] and docs/assistent.md (12f).
     */
    fun assistant(ctx: Context) = Assist.launch(ctx)
}
