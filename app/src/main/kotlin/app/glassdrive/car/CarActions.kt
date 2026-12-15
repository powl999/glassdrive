package app.glassdrive.car

import android.content.Context
import android.content.Intent
import app.glassdrive.util.L

/** Things the car UI asks the phone to do. */
object CarActions {
    /**
     * Starts the phone's assistant (Google Assistant / Gemini) with the standard system intent; it
     * listens with the phone's microphone and answers over the phone's audio (car speakers via
     * Bluetooth). Full state display and ducking: [app.glassdrive.assist.Assist] (12f).
     */
    fun assistant(ctx: Context) {
        val tries = listOf(Intent(Intent.ACTION_VOICE_COMMAND), Intent(Intent.ACTION_ASSIST))
        for (i in tries) {
            try {
                ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                L.i("assist", "started ${i.action}")
                return
            } catch (e: Exception) {
                L.w("assist", "${i.action} not possible", e)
            }
        }
    }
}
