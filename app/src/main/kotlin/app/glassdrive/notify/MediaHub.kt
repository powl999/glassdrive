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
    data class NowPlaying(
        val app: String,
        val title: String,
        val artist: String,
        val art: Bitmap?,
        val playing: Boolean,
        val positionMs: Long = 0,
        val durationMs: Long = 0,
    )

    private val main = Handler(Looper.getMainLooper())
    private var controller: MediaController? = null
    private var lastPackage: String? = null
    private var started = false
    val onChange = LinkedHashSet<(NowPlaying?) -> Unit>()
    var current: NowPlaying? = null
        private set

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = update()
        override fun onPlaybackStateChanged(state: PlaybackState?) = update()
        override fun onSessionDestroyed() { controller = null; update() }
    }

    fun start(ctx: Context, log: (String) -> Unit = {}) {
        if (started) return
        val msm = ctx.getSystemService(MediaSessionManager::class.java)
        try {
            val comp = NotificationHub.component(ctx)
            msm.addOnActiveSessionsChangedListener({ list -> pick(ctx, list.orEmpty()) }, comp, main)
            val sessions = msm.getActiveSessions(comp)
            log("MediaHub sessions: ${sessions.joinToString { it.packageName + ":" + (it.playbackState?.state ?: -1) }}")
            pick(ctx, sessions)
            started = true
        } catch (e: Exception) { log("MediaHub start failed: $e") }
    }

    private fun pick(ctx: Context, list: List<MediaController>) {
        val best = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull()
        if (best?.sessionToken == controller?.sessionToken) { update(); return }
        controller?.unregisterCallback(callback)
        controller = best?.also {
            lastPackage = it.packageName
            it.registerCallback(callback, main)
        }
        update(ctx)
    }

    private var appLabel: (String) -> String = { it }

    private val positionTicker = object : Runnable {
        override fun run() {
            if (controller?.playbackState?.state == PlaybackState.STATE_PLAYING) {
                update()
                main.postDelayed(this, 1000)
            }
        }
    }

    private fun update(ctx: Context? = null) {
        if (ctx != null) appLabel = { pkg ->
            try { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() } catch (_: Exception) { pkg }
        }
        val c = controller
        val m = c?.metadata
        current = if (c == null || m == null) null else NowPlaying(
            appLabel(c.packageName),
            m.getString(MediaMetadata.METADATA_KEY_TITLE) ?: m.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: "",
            m.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: m.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: "",
            m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART),
            c.playbackState?.state == PlaybackState.STATE_PLAYING,
            c.playbackState?.position?.coerceAtLeast(0) ?: 0,
            m.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0),
        )
        main.post { onChange.forEach { it(current) } }
        main.removeCallbacks(positionTicker)
        if (current?.playing == true) main.postDelayed(positionTicker, 1000)
    }

    fun playPause() { controller?.let { if (it.playbackState?.state == PlaybackState.STATE_PLAYING) it.transportControls.pause() else it.transportControls.play() } }
    fun resume() {
        val c = controller ?: return
        if (c.playbackState?.state != PlaybackState.STATE_PLAYING) c.transportControls.play()
    }
    fun next() { controller?.transportControls?.skipToNext() }
    fun previous() { controller?.transportControls?.skipToPrevious() }
    fun playFromSearch(query: String) { controller?.transportControls?.playFromSearch(query, null) }
    val packageName get() = controller?.packageName

    private var autoplayRetryCount = 0
    private var autoplayRunning = false
    private var autoplayLaunched = false

    private fun launchPreferred(ctx: Context, log: (String) -> Unit) {
        val pkg = lastPackage ?: listOf("in.melo", "com.spotify.music", "com.google.android.apps.youtube.music")
            .firstOrNull { runCatching { ctx.packageManager.getLaunchIntentForPackage(it) }.getOrNull() != null }
            ?: return
        lastPackage = pkg
        val intent = android.content.Intent(android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
            .setPackage(pkg)
            .putExtra(android.app.SearchManager.QUERY, "")
            .putExtra(android.provider.MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(intent) }
            .onFailure {
                log("MediaHub start $pkg failed: $it")
                runCatching { ctx.startActivity(ctx.packageManager.getLaunchIntentForPackage(pkg)?.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
    }

    fun resumeAutoplay(ctx: Context, log: (String) -> Unit = {}) {
        if (autoplayRunning) return
        autoplayRunning = true
        autoplayRetryCount = 0
        autoplayLaunched = false
        fun attempt() {
            if (!started) { autoplayRunning = false; return }
            val c = controller
            if (c?.playbackState?.state == PlaybackState.STATE_PLAYING) { autoplayRunning = false; return }
            autoplayRetryCount++
            if (autoplayRetryCount > 8) {
                autoplayRunning = false
                log("MediaHub max retries; no session")
                return
            }
            val state = c?.playbackState?.state
            if ((c == null || state == PlaybackState.STATE_NONE || state == PlaybackState.STATE_STOPPED) && !autoplayLaunched) {
                autoplayLaunched = true
                launchPreferred(ctx, log)
            }
            runCatching { c?.transportControls?.play() }
                .onFailure { log("MediaHub play failed: $it") }
            log("MediaHub resume attempt $autoplayRetryCount${if (c == null) " (waiting for session)" else ""}")
            main.postDelayed(::attempt, 1500)
        }
        main.postDelayed(::attempt, 1500)
    }
}
