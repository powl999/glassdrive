package app.glassdrive.apps

import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.glassdrive.R
import app.glassdrive.car.CarShell
import app.glassdrive.car.Glass
import app.glassdrive.car.Glass.dp
import app.glassdrive.car.NowPlayingCard

/**
 * Session media view: binds to an active session (Spotify, YouTube Music) and displays the
 * now-playing card with controls. No Shizuku needed; controls are from the session directly.
 */
class SessionMediaView(private val shell: CarShell, private val pkg: String, private val label: String) : FrameLayout(shell.ctx) {
    private val ctx = shell.ctx
    private val main = Handler(Looper.getMainLooper())
    private var controller: MediaController? = null
    private var lastUpdateTime = 0L
    private lateinit var npcView: LinearLayout
    private val freezeGuard: Runnable = Runnable {
        if (SystemClock.uptimeMillis() - lastUpdateTime > 2500L) {
            shell.log("media freeze: $label idle; fallback to MUSIC")
            main.post { shell.show(CarShell.Screen.MUSIC) }
            return@Runnable
        }
        if (isAttachedToWindow) postDelayed(freezeGuard, 1000)
    }
    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) { lastUpdateTime = SystemClock.uptimeMillis(); bindNowPlaying() }
        override fun onPlaybackStateChanged(state: PlaybackState?) { lastUpdateTime = SystemClock.uptimeMillis(); bindNowPlaying() }
        override fun onSessionDestroyed() { shell.log("session destroyed: $label"); main.post { shell.show(CarShell.Screen.MUSIC) } }
    }

    init {
        val card = NowPlayingCard.full(shell) as LinearLayout
        addView(card, LinearLayout.LayoutParams(-1, -1))
        npcView = card
        card.tag = "npc"
        main.post {
            try {
                val msm = ctx.getSystemService(MediaSessionManager::class.java)
                controller = msm.getActiveSessions(null).find { it.packageName == pkg }
                controller?.let {
                    it.registerCallback(callback, main)
                    postDelayed(freezeGuard, 1000)
                    bindNowPlaying()
                } ?: shell.show(CarShell.Screen.MUSIC)
            } catch (e: Exception) { shell.log("session connect failed: $e"); shell.show(CarShell.Screen.MUSIC) }
        }
    }

    private fun bindNowPlaying() {
        val c = controller ?: return
        val m = c.metadata ?: return
        val title = m.getString(android.media.MediaMetadata.METADATA_KEY_TITLE) ?: "Unbenannt"
        npcView.findViewWithTag<View>("npt")?.let { npcView.removeView(it) }
        val tt = Glass.text(ctx, title, 24f).apply { tag = "npt"; setPadding(0, 0, ctx.dp(10), 0); gravity = Gravity.CENTER }
        npcView.addView(tt, LinearLayout.LayoutParams(-1, -1))
    }

    override fun onDetachedFromWindow() {
        main.removeCallbacks(freezeGuard)
        controller?.unregisterCallback(callback)
        super.onDetachedFromWindow()
    }
}
