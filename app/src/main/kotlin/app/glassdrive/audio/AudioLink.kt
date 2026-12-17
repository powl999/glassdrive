package app.glassdrive.audio

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import app.glassdrive.link.PhoneSession
import app.glassdrive.util.L

/**
 * The phone's music over the link to the radio (Paul 17.12.: "Ton über WLAN"). Playback capture
 * (AudioCapture) in 20 ms PCM chunks; the phone's own music volume goes to 0 meanwhile (capture is
 * taken before the volume, so the radio still gets full sound) and comes back afterwards, also after
 * a crash (saved in prefs). Only when the radio says audio=1 and the setting is on.
 */
object AudioLink {
    private const val CHUNK = AudioCapture.RATE / 50 * AudioCapture.CHANNELS * 2   // 20 ms, 16 bit
    @Volatile private var running = false
    private var thread: Thread? = null

    private fun prefs(c: Context) = c.getSharedPreferences("audio_link", Context.MODE_PRIVATE)
    fun enabled(c: Context) = prefs(c).getBoolean("on", true)
    fun setEnabled(c: Context, on: Boolean) = prefs(c).edit().putBoolean("on", on).apply()

    /** Volume left at 0 by a crash: put it back (service start). */
    fun restoreVolume(c: Context) {
        val saved = prefs(c).getInt("savedVolume", -1)
        if (saved < 0) return
        runCatching { c.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_MUSIC, saved, 0) }
        prefs(c).edit().remove("savedVolume").apply()
        L.i("audio", "phone volume restored")
    }

    fun start(ctx: Context, s: PhoneSession, radio: Map<String, String>) {
        val app = ctx.applicationContext
        if (radio["audio"] != "1" || !enabled(app)) { L.i("audio", "link audio off (radio ${radio["audio"] ?: "-"})"); return }
        stop()
        running = true
        thread = Thread({ run(app, s) }, "audio-link").apply { isDaemon = true; priority = Thread.MAX_PRIORITY; start() }
    }

    fun stop() {
        running = false
        thread?.let { runCatching { it.join(500) } }
        thread = null
    }

    private fun run(app: Context, s: PhoneSession) {
        val r = AudioCapture.record(app) ?: return
        val am = app.getSystemService(AudioManager::class.java)
        restoreVolume(app)
        val before = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        prefs(app).edit().putInt("savedVolume", before).apply()
        runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0) }
        s.sendControl("t" to "audio", "rate" to AudioCapture.RATE, "ch" to AudioCapture.CHANNELS, "vol" to before, "max" to am.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
        L.i("audio", "link audio on")
        val buf = ByteArray(CHUNK)
        try {
            r.startRecording()
            while (running && s.isOpen) {
                val n = r.read(buf, 0, buf.size)
                if (n > 0) s.sendAudio(SystemClock.elapsedRealtimeNanos() / 1000, buf, 0, n)
                else if (n < 0) { L.w("audio", "read $n"); break }
            }
        } catch (e: Exception) {
            L.w("audio", "link audio stopped: ${e.javaClass.simpleName}")
        } finally {
            runCatching { r.stop() }; r.release()
            if (s.isOpen) s.sendControl("t" to "audioStop")
            restoreVolume(app)
            L.i("audio", "link audio off")
        }
    }
}
