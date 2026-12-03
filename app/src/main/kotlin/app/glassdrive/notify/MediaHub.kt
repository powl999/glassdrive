package app.glassdrive.notify

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper

/** Follows the phone's active media session (Melo, Spotify, ...) for the car's now-playing card. */
object MediaHub {
    data class NowPlaying(val app: String, val title: String, val artist: String, val art: Bitmap?, val playing: Boolean)

    private val main = Handler(Looper.getMainLooper())
    private var controller: MediaController? = null
    private var started = false
    val onChange = LinkedHashSet<(NowPlaying?) -> Unit>()

    var current: NowPlaying? = null
        private set

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = update()
        override fun onPlaybackStateChanged(state: PlaybackState?) = update()
        override fun onSessionDestroyed() { controller = null; update() }
    }

    /** Needs notification access (the session list is tied to [NotificationHub]). */
    fun start(ctx: Context) {
        if (started) return
        val msm = ctx.getSystemService(MediaSessionManager::class.java)
        val comp = NotificationHub.component(ctx)
        runCatching {
            msm.addOnActiveSessionsChangedListener({ list -> pick(ctx, list.orEmpty()) }, comp, main)
            pick(ctx, msm.getActiveSessions(comp))
            started = true
        }
    }

    private fun pick(ctx: Context, list: List<MediaController>) {
        val best = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull()
        if (best?.sessionToken == controller?.sessionToken) { update(); return }
        controller?.unregisterCallback(callback)
        controller = best?.also { it.registerCallback(callback, main) }
        update(ctx)
    }

    private var appLabel: (String) -> String = { it }

    private fun update(ctx: Context? = null) {
        if (ctx != null) appLabel = { pkg ->
            runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
        }
        val c = controller
        val m = c?.metadata
        current = if (c == null || m == null) null else NowPlaying(
            appLabel(c.packageName),
            m.getString(MediaMetadata.METADATA_KEY_TITLE) ?: m.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: "",
            m.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: m.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: "",
            m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART),
            c.playbackState?.state == PlaybackState.STATE_PLAYING,
        )
        main.post { onChange.forEach { it(current) } }
    }

    fun playPause() { controller?.let { if (it.playbackState?.state == PlaybackState.STATE_PLAYING) it.transportControls.pause() else it.transportControls.play() } }
    fun next() { controller?.transportControls?.skipToNext() }
    fun previous() { controller?.transportControls?.skipToPrevious() }
    fun playFromSearch(query: String) { controller?.transportControls?.playFromSearch(query, null) }
    val packageName get() = controller?.packageName
}
