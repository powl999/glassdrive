package app.glassdrive.notify

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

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
    private var appContext: Context? = null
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
        appContext = ctx.applicationContext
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
        // a voice search was waiting for a session to show up; run it now
        pendingSearch?.let { q -> controller?.let { c -> pendingSearch = null; runCatching { c.transportControls.playFromSearch(q, null) } } }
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

    /**
     * PlaybackState only reports the position when it changes; while playing the real position is
     * the reported one plus the time since it was set. Without this the progress bar stands still.
     */
    internal fun livePosition(positionMs: Long, lastUpdateElapsedMs: Long, playing: Boolean, nowElapsedMs: Long): Long {
        val p = positionMs.coerceAtLeast(0)
        return if (playing && lastUpdateElapsedMs > 0) p + (nowElapsedMs - lastUpdateElapsedMs).coerceAtLeast(0) else p
    }

    /** A track time as m:ss (or h:mm:ss past an hour); negatives clamp to 0:00. */
    internal fun clockText(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600; val m = (total % 3600) / 60; val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    private fun update(ctx: Context? = null) {
        if (ctx != null) appLabel = { pkg ->
            try { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() } catch (_: Exception) { pkg }
        }
        val c = controller
        val m = c?.metadata
        val ps = c?.playbackState
        current = if (c == null || m == null) null else NowPlaying(
            appLabel(c.packageName),
            m.getString(MediaMetadata.METADATA_KEY_TITLE) ?: m.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: "",
            m.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: m.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: "",
            m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART),
            ps?.state == PlaybackState.STATE_PLAYING,
            livePosition(ps?.position ?: 0, ps?.lastPositionUpdateTime ?: 0, ps?.state == PlaybackState.STATE_PLAYING, SystemClock.elapsedRealtime()),
            m.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0),
        )
        main.post { onChange.forEach { it(current) } }
        main.removeCallbacks(positionTicker)
        if (current?.playing == true) main.postDelayed(positionTicker, 1000)
    }

    /** Play/pause on the active session; with no session at all this starts one (see [resumeAutoplay]). */
    fun playPause() {
        val c = controller
        when {
            c == null -> appContext?.let { resumeAutoplay(it) }
            c.playbackState?.state == PlaybackState.STATE_PLAYING -> c.transportControls.pause()
            else -> c.transportControls.play()
        }
    }

    fun resume() {
        val c = controller ?: return
        if (c.playbackState?.state != PlaybackState.STATE_PLAYING) c.transportControls.play()
    }

    fun next() { controller?.transportControls?.skipToNext() }
    fun previous() { controller?.transportControls?.skipToPrevious() }

    /** A voice search waiting for a media session to come up, run once the session appears. */
    private var pendingSearch: String? = null

    /**
     * Voice "spiele X": search the active session, or — if no music app is running yet — launch one
     * and run the search as soon as its session appears (instead of silently doing nothing).
     */
    fun playFromSearch(query: String) {
        val c = controller
        if (c != null) { runCatching { c.transportControls.playFromSearch(query, null) }; return }
        pendingSearch = query
        appContext?.let { launchApp(it) {} }
        // give up waiting after ~12 s so we don't fire a stale search into a later session
        main.postDelayed({ pendingSearch = null }, 12_000)
    }

    val packageName get() = controller?.packageName

    /** Music apps that are known to come back with a media session when they are just started. */
    private val preferred = listOf("in.melo", "com.spotify.music", "com.google.android.apps.youtube.music")

    /**
     * Starts the music app so a media session exists at all. Shell's `am start` gets past the
     * background-activity-start limit a service has; our own startActivity is the fallback.
     */
    private fun launchApp(ctx: Context, log: (String) -> Unit) {
        val pkg = lastPackage ?: preferred.firstOrNull {
            runCatching { ctx.packageManager.getLaunchIntentForPackage(it) }.getOrNull() != null
        } ?: return
        lastPackage = pkg
        val intent = ctx.packageManager.getLaunchIntentForPackage(pkg)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (app.glassdrive.maps.MapsHost.available && intent?.component != null) {
            app.glassdrive.maps.MapsHost.shell("am start -f 0x10008000 -n ${intent.component!!.flattenToShortString()}")
        } else runCatching { ctx.startActivity(intent) }
            .onFailure { log("MediaHub start $pkg failed: $it") }
        log("MediaHub launching $pkg")
    }

    private var autoplayRunning = false

    /**
     * Gets music playing after the car is ready: starts the app when no session showed up, and
     * drives the session with prepare()/play() while it stays in NONE or STOPPED.
     */
    fun resumeAutoplay(ctx: Context, log: (String) -> Unit = {}) {
        if (autoplayRunning) return
        autoplayRunning = true
        var attempts = 0
        var launches = 0
        fun attempt() {
            if (!started) { autoplayRunning = false; return }
            attempts++
            val c = controller
            val state = c?.playbackState?.state
            if (state == PlaybackState.STATE_PLAYING) {
                autoplayRunning = false
                log("MediaHub autoplay: playing via ${c.packageName}")
                return
            }
            if (attempts > 14) {
                autoplayRunning = false
                log("MediaHub autoplay gave up: session=${c?.packageName} state=$state")
                return
            }
            when {
                c == null -> if (launches < 4 && (attempts == 1 || attempts % 4 == 0)) { launches++; launchApp(ctx, log) }
                state == PlaybackState.STATE_NONE || state == PlaybackState.STATE_STOPPED -> {
                    runCatching { c.transportControls.prepare() }
                    if (launches < 4 && attempts % 6 == 0) { launches++; launchApp(ctx, log) }
                }
            }
            runCatching { c?.transportControls?.play() }.onFailure { log("MediaHub play failed: $it") }
            log("MediaHub resume attempt $attempts${if (c == null) " (waiting for session)" else " state=$state"}")
            main.postDelayed(::attempt, 1500)
        }
        main.postDelayed(::attempt, 1000)
    }
}
