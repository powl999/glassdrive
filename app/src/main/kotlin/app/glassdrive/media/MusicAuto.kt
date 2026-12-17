package app.glassdrive.media

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.glassdrive.util.L

/**
 * Like Android Auto (Paul 17.12.: "Music Autostart und Stopp"): the last music app plays on when the
 * radio connects, and pauses when the radio is gone for a few seconds (short reconnects keep it
 * playing). Remembers the app that played last; on/off in settings.
 */
object MusicAuto {
    private val main = Handler(Looper.getMainLooper())
    private const val PAUSE_AFTER_MS = 6_000L
    private const val PLAY_AFTER_MS = 1_500L
    private var pausePending: Runnable? = null
    private var unobserve: (() -> Unit)? = null
    /** A radio session really ran: only then does its end pause the music (failed tries never do). */
    @Volatile private var live = false

    private fun am(c: Context) = c.getSystemService(android.media.AudioManager::class.java)
    private fun key(c: Context, code: Int) {
        am(c).dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code))
        am(c).dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code))
    }

    private fun prefs(c: Context) = c.getSharedPreferences("music_auto", Context.MODE_PRIVATE)

    fun enabled(c: Context) = prefs(c).getBoolean("on", true)
    fun setEnabled(c: Context, on: Boolean) = prefs(c).edit().putBoolean("on", on).apply()

    /** Keeps track of the app that plays, from the first connect on. */
    private fun track(c: Context) {
        if (unobserve != null) return
        val app = c.applicationContext
        unobserve = MediaHub.observe {
            val n = MediaHub.now ?: return@observe
            if (n.playing && n.pkg != prefs(app).getString("last", null)) prefs(app).edit().putString("last", n.pkg).apply()
        }
    }

    fun connected(c: Context) = main.post {
        val app = c.applicationContext
        track(app); live = true
        pausePending?.let(main::removeCallbacks); pausePending = null
        if (!enabled(app)) return@post
        main.postDelayed({
            val n = MediaHub.now
            when {
                n?.playing == true -> {}
                n != null -> { L.i("music", "autostart: resume"); key(app, android.view.KeyEvent.KEYCODE_MEDIA_PLAY) }
                else -> prefs(app).getString("last", null)?.let { MediaApps.find(app, it) }?.let {
                    L.i("music", "autostart: ${it.pkg}"); MediaHub.playFrom(it)
                }
            }
        }, PLAY_AFTER_MS)
    }

    fun disconnected(c: Context) = main.post {
        if (!live) return@post
        live = false
        if (!enabled(c)) return@post
        pausePending?.let(main::removeCallbacks)
        pausePending = Runnable {
            pausePending = null
            // media key through the system: GlassDrive's own media link is already closed with the stream
            if (am(c).isMusicActive) { L.i("music", "radio gone: pause"); key(c, android.view.KeyEvent.KEYCODE_MEDIA_PAUSE) }
        }.also { main.postDelayed(it, PAUSE_AFTER_MS) }
    }
}
