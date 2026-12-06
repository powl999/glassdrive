package app.glassdrive.car

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Text to speech for read-aloud messages and warnings (German first, prefers Google TTS / Assistant voice). */
object Speech {
    private var tts: TextToSpeech? = null
    private var ready = false
    private val pending = ArrayList<String>()
    // cap the pre-init backlog so a missing/failed TTS engine can't make say() grow it forever
    private const val MAX_PENDING = 8

    fun say(ctx: Context, text: String) {
        if (ready) { speak(text); return }
        pending += text
        while (pending.size > MAX_PENDING) pending.removeAt(0)
        if (tts == null) {
            val app = ctx.applicationContext
            val init = TextToSpeech.OnInitListener { status ->
                ready = status == TextToSpeech.SUCCESS
                if (ready) {
                    val de = tts!!.setLanguage(Locale.GERMAN)
                    if (de == TextToSpeech.LANG_MISSING_DATA || de == TextToSpeech.LANG_NOT_SUPPORTED) tts!!.setLanguage(Locale.getDefault())
                    pending.forEach(::speak); pending.clear()
                }
            }
            tts = runCatching { TextToSpeech(app, init, "com.google.android.tts") }.getOrElse { TextToSpeech(app, init) }
        }
    }

    private fun speak(text: String) { tts?.speak(text, TextToSpeech.QUEUE_ADD, null, text.hashCode().toString()) }

    fun stop() { tts?.stop() }
}
