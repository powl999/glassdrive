package app.glassdrive.media

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import app.glassdrive.GdApp
import app.glassdrive.notify.NotifyListener
import app.glassdrive.util.L
import kotlin.concurrent.thread

/**
 * Music from any app with a media session (Melo, Spotify, YouTube Music, …) through the standard
 * MediaSessionManager: needs notification access, nothing else. Picks the playing session, else the
 * one used last. Starting an app that is not running goes through its MediaBrowserService.
 * Main thread only.
 */
object MediaHub {
    /** Sessions that only remote-control another device; never the music on the phone. */
    private val REMOTE_PLAYERS = setOf("org.kde.kdeconnect_tp", "org.kde.kdeconnect")
    private const val MELO = "in.melo"

    data class Track(val title: String, val artist: String, val album: String, val durationMs: Long, val art: Bitmap?, val artKey: String)
    data class QueueEntry(val id: Long, val title: String, val subtitle: String)

    class Now(
        val pkg: String,
        val track: Track?,
        val playing: Boolean,
        val buffering: Boolean,
        val positionMs: Long,
        val positionAtMs: Long,
        val speed: Float,
        val shuffle: Boolean,
        /** PlaybackStateCompat.REPEAT_MODE_NONE / ONE / ALL */
        val repeat: Int,
        val canPrev: Boolean,
        val canNext: Boolean,
        val canSeek: Boolean,
        val queue: List<QueueEntry>,
        val activeQueueId: Long,
        val error: String?,
    ) {
        fun position(): Long = if (!playing) positionMs else positionMs + ((SystemClock.elapsedRealtime() - positionAtMs) * speed).toLong()
    }

    @Volatile var hasAccess = false; private set
    var now: Now? = null; private set
    private var controller: MediaControllerCompat? = null
    private var all: List<MediaController> = emptyList()
    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableListOf<() -> Unit>()
    private var ctx: Context? = null
    private var msm: MediaSessionManager? = null
    private var browser: MediaBrowserCompat? = null
    private var artCache: Pair<String, Bitmap?>? = null

    fun observe(l: () -> Unit): () -> Unit { listeners += l; return { listeners -= l } }
    private fun changed() = listeners.toList().forEach { it() }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list -> update(list ?: emptyList()) }

    /** Call when the car screen starts and whenever notification access may have changed. */
    fun start(c: Context) {
        val app = c.applicationContext
        ctx = app
        val m = app.getSystemService(MediaSessionManager::class.java)
        msm = m
        try {
            val cn = ComponentName(app, NotifyListener::class.java)
            m.removeOnActiveSessionsChangedListener(sessionsListener)
            m.addOnActiveSessionsChangedListener(sessionsListener, cn, main)
            hasAccess = true
            update(m.getActiveSessions(cn))
        } catch (e: SecurityException) {
            hasAccess = false
            L.i("media", "no notification access yet")
            changed()
        }
    }

    fun stop() {
        runCatching { msm?.removeOnActiveSessionsChangedListener(sessionsListener) }
        controller?.unregisterCallback(cb); controller = null
        browser?.disconnect(); browser = null
    }

    private fun update(raw: List<MediaController>) {
        // remote controls of other devices (KDE Connect mirrors the PC player) are not phone music:
        // Paul 17.12. "aus KDE Connect ist Quatsch"
        val list = raw.filter { it.packageName !in REMOTE_PLAYERS }
        all = list
        val cur = controller?.packageName
        val last = ctx?.let { GdApp.of(it).settings.lastMediaPackage } ?: ""
        val playing = list.firstOrNull { it.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING }
        // Melo steers Spotify (Connect): both play the same song. Paul 17.12.: the card goes to the app used
        // last (phone or car), "wenn ich zuletzt Spotify verwendet habe" -> Spotify, after Melo -> Melo
        val title = { c: MediaController -> c.metadata?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE) }
        val twins = if (playing == null) emptyList() else list.filter { it === playing || (title(it) != null && title(it) == title(playing)) }
        val pick = (if (twins.size > 1) twins.maxByOrNull { lastUsed(it.packageName) } else null)
            ?: playing
            ?: list.firstOrNull { it.packageName == cur }
            ?: list.firstOrNull { it.packageName == last }
            ?: list.firstOrNull()
        if (pick == null) { use(null); return }
        if (controller?.sessionToken?.token == pick.sessionToken) { refresh(); return }
        use(MediaControllerCompat(ctx!!, MediaSessionCompat.Token.fromToken(pick.sessionToken)))
    }

    /** Last time [pkg] was on screen (phone or car display); usage access granted through Shizuku. */
    private fun lastUsed(pkg: String): Long {
        val c = ctx ?: return 0
        val um = c.getSystemService(android.app.usage.UsageStatsManager::class.java) ?: return 0
        val now = System.currentTimeMillis()
        // only "on screen" events: Spotify also logs media interactions when Melo steers it (Connect)
        val t = maxOf(openedInCar[pkg] ?: 0L, runCatching {
            val ev = um.queryEvents(now - 86_400_000L, now); val e = android.app.usage.UsageEvents.Event(); var last = 0L
            while (ev.hasNextEvent()) { ev.getNextEvent(e); if (e.packageName == pkg && (e.eventType == android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED || e.eventType == android.app.usage.UsageEvents.Event.ACTIVITY_PAUSED)) last = e.timeStamp }
            last
        }.getOrDefault(0L))
        if (t == 0L && !usageAsked) {
            usageAsked = true
            kotlin.concurrent.thread(isDaemon = true) { runCatching { app.glassdrive.maps.MapsHost.shellSync("appops set ${c.packageName} GET_USAGE_STATS allow") } }
        }
        return t
    }
    private var usageAsked = false
    private val openedInCar = HashMap<String, Long>()
    /** An app was opened in the car (GlassDrive): counts as used now. */
    fun markUsed(pkg: String) { openedInCar[pkg] = System.currentTimeMillis(); update(all) }

    private fun use(c: MediaControllerCompat?) {
        controller?.unregisterCallback(cb)
        controller = c
        c?.registerCallback(cb, main)
        if (c != null) ctx?.let { val s = GdApp.of(it).settings; s.lastMediaPackage = c.packageName; if (c.packageName !in s.playedMedia) s.playedMedia = s.playedMedia + c.packageName }
        refresh()
    }

    private val cb = object : MediaControllerCompat.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackStateCompat?) = update(all)   // re-pick (Melo vs Spotify)
        override fun onMetadataChanged(metadata: MediaMetadataCompat?) = refresh()
        override fun onQueueChanged(queue: MutableList<MediaSessionCompat.QueueItem>?) = refresh()
        override fun onShuffleModeChanged(shuffleMode: Int) = refresh()
        override fun onRepeatModeChanged(repeatMode: Int) = refresh()
        override fun onSessionReady() = refresh()
        override fun onSessionDestroyed() { val gone = controller?.packageName; use(null); update(all.filter { it.packageName != gone }) }
    }

    private fun refresh() {
        val c = controller
        if (c == null) { now = null; changed(); return }
        val st = c.playbackState
        val actions = st?.actions ?: 0L
        now = Now(
            pkg = c.packageName,
            track = c.metadata?.let { trackOf(it) },
            playing = st?.state == PlaybackStateCompat.STATE_PLAYING,
            buffering = st?.state == PlaybackStateCompat.STATE_BUFFERING || st?.state == PlaybackStateCompat.STATE_CONNECTING,
            positionMs = st?.position ?: 0L,
            positionAtMs = st?.lastPositionUpdateTime?.takeIf { it > 0 } ?: SystemClock.elapsedRealtime(),
            speed = st?.playbackSpeed?.takeIf { it > 0f } ?: 1f,
            shuffle = c.shuffleMode == PlaybackStateCompat.SHUFFLE_MODE_ALL || c.shuffleMode == PlaybackStateCompat.SHUFFLE_MODE_GROUP,
            repeat = c.repeatMode.coerceAtLeast(0),
            canPrev = actions and PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS != 0L,
            canNext = actions and PlaybackStateCompat.ACTION_SKIP_TO_NEXT != 0L,
            canSeek = actions and PlaybackStateCompat.ACTION_SEEK_TO != 0L,
            queue = c.queue?.take(200)?.map { QueueEntry(it.queueId, it.description.title?.toString() ?: "", it.description.subtitle?.toString() ?: "") } ?: emptyList(),
            activeQueueId = st?.activeQueueItemId ?: -1L,
            error = if (st?.state == PlaybackStateCompat.STATE_ERROR) st.errorMessage?.toString() else null,
        )
        changed()
    }

    private fun trackOf(md: MediaMetadataCompat): Track {
        val title = md.getString(MediaMetadataCompat.METADATA_KEY_TITLE) ?: md.getString(MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE) ?: ""
        val artist = md.getString(MediaMetadataCompat.METADATA_KEY_ARTIST) ?: md.getString(MediaMetadataCompat.METADATA_KEY_ALBUM_ARTIST)
            ?: md.getString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE) ?: ""
        val album = md.getString(MediaMetadataCompat.METADATA_KEY_ALBUM) ?: ""
        val bmp = md.getBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART) ?: md.getBitmap(MediaMetadataCompat.METADATA_KEY_ART)
            ?: md.getBitmap(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON)
        val uri = md.getString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI) ?: md.getString(MediaMetadataCompat.METADATA_KEY_ART_URI)
            ?: md.getString(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON_URI)
        val key = "$title|$artist|$album|${bmp?.generationId ?: uri}"
        val cached = artCache?.takeIf { it.first == key }
        val art = bmp ?: cached?.second ?: run { if (uri != null && cached == null) loadArt(uri, key); null }
        return Track(title, artist, album, md.getLong(MediaMetadataCompat.METADATA_KEY_DURATION), art, key)
    }

    /** Covers can be 1500 px and more: decode to at most ~600 px. */
    private fun decodeScaled(bytes: ByteArray): android.graphics.Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= 600) s *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
    }

    private fun loadArt(uri: String, key: String) {
        val c = ctx ?: return
        artCache = key to null   // loading: do not start twice
        thread(name = "gd-art", isDaemon = true) {
            // Melo (and other streaming apps) give a web address for the cover, not a content:// one
            val b = runCatching {
                if (uri.startsWith("http")) (java.net.URL(uri).openConnection() as java.net.HttpURLConnection).run {
                    connectTimeout = 6000; readTimeout = 6000
                    inputStream.use { decodeScaled(it.readBytes()) }
                } else c.contentResolver.openInputStream(Uri.parse(uri))?.use { decodeScaled(it.readBytes()) }
            }.onFailure { L.w("media", "cover: ${uri.substringBefore(':')} ${it.javaClass.simpleName}") }.getOrNull()
            main.post { artCache = key to b; if (b != null) refresh() }
        }
    }

    // ------------------------------------------------------------------ controls

    private val tc get() = controller?.transportControls

    // Melo 1.6 (media3) ignores transportControls.pause() but follows media buttons (Paul 17.12.:
    // "Musik-Karte kann nicht pausieren"): media button on that session first, controls as fallback
    private fun key(code: Int): Boolean {
        val c = controller ?: return false
        val down = android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code)
        val up = android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code)
        return runCatching { c.dispatchMediaButtonEvent(down) && c.dispatchMediaButtonEvent(up) }.getOrDefault(false)
    }

    /** Car gone: pause the app that is playing (its own session, not whatever gets media keys). */
    fun pauseIfPlaying(): Boolean {
        val n = now ?: return false
        if (!n.playing) return false
        if (!key(android.view.KeyEvent.KEYCODE_MEDIA_PAUSE)) tc?.pause()
        return true
    }
    fun play() { if (!key(android.view.KeyEvent.KEYCODE_MEDIA_PLAY)) tc?.play() }

    fun playPause() {
        val n = now ?: return
        if (n.playing) { if (!key(android.view.KeyEvent.KEYCODE_MEDIA_PAUSE)) tc?.pause() }
        else { if (!key(android.view.KeyEvent.KEYCODE_MEDIA_PLAY)) tc?.play() }
    }
    fun next() { if (!key(android.view.KeyEvent.KEYCODE_MEDIA_NEXT)) tc?.skipToNext() }
    fun prev() { if (!key(android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS)) tc?.skipToPrevious() }
    fun seek(ms: Long) { tc?.seekTo(ms) }
    fun skipTo(id: Long) { tc?.skipToQueueItem(id) }

    fun toggleShuffle() {
        val on = now?.shuffle ?: false
        tc?.setShuffleMode(if (on) PlaybackStateCompat.SHUFFLE_MODE_NONE else PlaybackStateCompat.SHUFFLE_MODE_ALL)
    }

    /** off → all → one → off */
    fun cycleRepeat() {
        val nxt = when (now?.repeat ?: 0) {
            PlaybackStateCompat.REPEAT_MODE_NONE -> PlaybackStateCompat.REPEAT_MODE_ALL
            PlaybackStateCompat.REPEAT_MODE_ALL, PlaybackStateCompat.REPEAT_MODE_GROUP -> PlaybackStateCompat.REPEAT_MODE_ONE
            else -> PlaybackStateCompat.REPEAT_MODE_NONE
        }
        tc?.setRepeatMode(nxt)
    }

    /** Volume of the music stream on the phone (what reaches the car over Bluetooth). */
    fun volume(): Float {
        val am = ctx?.getSystemService(AudioManager::class.java) ?: return 0f
        return am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    }

    fun setVolume(f: Float) {
        val am = ctx?.getSystemService(AudioManager::class.java) ?: return
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, (f * max + 0.5f).toInt().coerceIn(0, max), 0)
    }

    /** Switches to (and starts) another music app. */
    fun playFrom(app: MediaApps.App) {
        val c = ctx ?: return
        all.firstOrNull { it.packageName == app.pkg }?.let { pc ->
            use(MediaControllerCompat(c, MediaSessionCompat.Token.fromToken(pc.sessionToken)))
            tc?.play(); return
        }
        val svc = app.service ?: return
        browser?.disconnect()
        browser = MediaBrowserCompat(c, svc, object : MediaBrowserCompat.ConnectionCallback() {
            override fun onConnected() {
                val b = browser ?: return
                use(MediaControllerCompat(c, b.sessionToken))
                tc?.play()
                L.i("media", "started ${app.pkg} through its browser service")
            }
            override fun onConnectionFailed() { L.w("media", "browser connection to ${app.pkg} failed") }
        }, null).also { it.connect() }
    }
}
