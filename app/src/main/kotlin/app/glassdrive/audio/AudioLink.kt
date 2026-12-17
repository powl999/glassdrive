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
    /**
     * True while the assistant listens: Android lets only one app capture at a time unless the
     * assistant is on top (AudioPolicyService allowCapture=0), so the music capture pauses (Paul 17.12.:
     * "teste Assistant" - it heard nothing while the link audio ran).
     */
    @Volatile var hold = false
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
        stop(keepMuted = true)
        pendingRestore?.let(main::removeCallbacks); pendingRestore = null
        mute(app)   // at once: MusicAuto may press play before the capture is up
        running = true
        thread = Thread({ run(app, s) }, "audio-link").apply { isDaemon = true; priority = Thread.MAX_PRIORITY; start() }
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var pendingRestore: Runnable? = null

    /**
     * keepMuted: the link dropped. Music plays on until MusicAuto pauses it (6 s) or the link comes
     * back, so the phone stays silent until then (Paul 17.12.: "Audio läuft manchmal übers Handy").
     */
    fun stop(ctx: Context? = null, keepMuted: Boolean = false) {
        running = false
        thread?.let { runCatching { it.join(500) } }
        thread = null
        val app = ctx?.applicationContext ?: return
        pendingRestore?.let(main::removeCallbacks); pendingRestore = null
        if (!keepMuted) { restoreVolume(app); return }
        pendingRestore = Runnable { pendingRestore = null; if (!running) restoreVolume(app) }.also { main.postDelayed(it, 7_000) }
    }

    /** Phone music to 0; a level above 0 is kept in prefs as the one to come back to. */
    private fun mute(app: Context) {
        val am = app.getSystemService(AudioManager::class.java)
        val v = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (v > 0) {
            prefs(app).edit().putInt("savedVolume", v).commit()
            runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0) }
        }
    }

    private fun run(app: Context, s: PhoneSession) {
        val r = AudioCapture.record(app) ?: run { restoreVolume(app); return }
        val am = app.getSystemService(AudioManager::class.java)
        mute(app)
        val before = prefs(app).getInt("savedVolume", 0)
        s.sendControl("t" to "audio", "rate" to AudioCapture.RATE, "ch" to AudioCapture.CHANNELS, "vol" to before, "max" to am.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
        L.i("audio", "link audio on")
        val buf = ByteArray(CHUNK)
        try {
            r.startRecording()
            var nextCheck = 0L
            while (running && s.isOpen) {
                val now = SystemClock.elapsedRealtime()
                // phone volume keys would bring the music back on the phone: keep it at 0
                if (now >= nextCheck) {
                    nextCheck = now + 300
                    if (am.getStreamVolume(AudioManager.STREAM_MUSIC) > 0) { mute(app); L.i("audio", "phone volume raised: muted again") }
                }
                if (hold) {
                    if (r.recordingState == android.media.AudioRecord.RECORDSTATE_RECORDING) { r.stop(); L.i("audio", "capture paused for the assistant") }
                    Thread.sleep(50); continue
                } else if (r.recordingState != android.media.AudioRecord.RECORDSTATE_RECORDING) { r.startRecording(); L.i("audio", "capture back") }
                val n = r.read(buf, 0, buf.size)
                if (n > 0) s.sendAudio(SystemClock.elapsedRealtimeNanos() / 1000, buf, 0, n)
                else if (n < 0) { L.w("audio", "read $n"); break }
            }
        } catch (e: Exception) {
            L.w("audio", "link audio stopped: ${e.javaClass.simpleName}")
        } finally {
            runCatching { r.stop() }; r.release()
            if (s.isOpen) s.sendControl("t" to "audioStop")
            if (running && s.isOpen) restoreVolume(app)   // capture broke, link still up: sound back to the phone / Bluetooth
            L.i("audio", "link audio off")
        }
    }
}
