package app.glassdrive.apps

import android.app.SearchManager
import android.content.Intent
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import app.glassdrive.R
import app.glassdrive.car.CarShell
import app.glassdrive.car.Glass
import app.glassdrive.car.Glass.dp
import app.glassdrive.car.Voice
import app.glassdrive.notify.NotificationHub

/**
 * Car layout for media apps that refuse GlassDrive as a browser/host (Spotify, YouTube Music):
 * built from the app's own media session like Android Auto's media screen: now playing,
 * the app's queue, voice search, resume.
 */
class SessionMediaView(private val shell: CarShell, private val pkg: String, private val label: String) : LinearLayout(shell.ctx) {
    private val ctx = shell.ctx
    private val main = Handler(Looper.getMainLooper())
    private val queue = Glass.vbox(ctx)
    private var controller: MediaController? = null
    private val callback = object : MediaController.Callback() {
        override fun onQueueChanged(q: MutableList<MediaSession.QueueItem>?) = bindQueue()
        override fun onMetadataChanged(metadata: android.media.MediaMetadata?) { bindQueue(); bindNowPlaying() }
        override fun onPlaybackStateChanged(state: android.media.session.PlaybackState?) = bindNowPlaying()
    }

    private fun build() {
        orientation = HORIZONTAL
        setPadding(ctx.dp(16), ctx.dp(12), ctx.dp(16), ctx.dp(14))
        val left = Glass.vbox(ctx).apply {
            background = Glass.panel(ctx, 28)
            setPadding(ctx.dp(16), ctx.dp(14), ctx.dp(16), ctx.dp(14))
            addView(Glass.hbox(ctx).apply {
                addView(Glass.text(ctx, "Warteschlange", 22f, light = true), Glass.lp(0, Glass.WRAP, 1f))
                addView(pill(R.drawable.ic_mic, "Suchen") {
                    Voice.dictate(shell) { q -> search(q) }
                })
                addView(pill(R.drawable.ic_play, "Fortsetzen") { resume() }, Glass.lp(Glass.WRAP, Glass.WRAP).apply { marginStart = ctx.dp(8) })
            })
            addView(ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(queue) }, Glass.lp(Glass.MATCH, 0, 1f).apply { topMargin = ctx.dp(10) })
        }
        addView(left, Glass.lp(0, Glass.MATCH, 1f))
        addView(nowPlaying(), Glass.lp(0, Glass.MATCH, 1f).apply { marginStart = ctx.dp(16) })
        attach()
    }

    private val art = android.widget.ImageView(ctx).apply {
        scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
        clipToOutline = true
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, ctx.dp(24).toFloat())
        }
        background = Glass.panel(ctx, 24, tint = Glass.PINK)
    }
    private val songTitle = Glass.text(ctx, "", 24f, bold = true).apply { gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    private val songArtist = Glass.text(ctx, "", 16f, Glass.TEXT_DIM).apply { gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    private val playIcon = Glass.icon(ctx, R.drawable.ic_play, 34f, Glass.TEXT)

    /** Now playing of this app's own session (not whatever else plays on the phone). */
    private fun nowPlaying(): View = Glass.vbox(ctx, Gravity.CENTER).apply {
        addView(art, Glass.lp(ctx.dp(230), ctx.dp(230)))
        addView(songTitle, Glass.lp(Glass.MATCH, Glass.WRAP).apply { topMargin = ctx.dp(16) })
        addView(songArtist, Glass.lp(Glass.MATCH, Glass.WRAP).apply { topMargin = ctx.dp(6) })
        addView(Glass.hbox(ctx, Gravity.CENTER).apply {
            fun control(v: View, size: Int, action: (MediaController.TransportControls) -> Unit) {
                Glass.pressable(v, size / 2) { controller?.transportControls?.let(action) ?: resume() }
                addView(v, Glass.lp(ctx.dp(size), ctx.dp(size)).apply { setMargins(ctx.dp(10), 0, ctx.dp(10), 0) })
            }
            control(Glass.icon(ctx, R.drawable.ic_prev, 28f, Glass.TEXT), 80) { it.skipToPrevious() }
            control(playIcon, 100) { if (controller?.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING) it.pause() else it.play() }
            control(Glass.icon(ctx, R.drawable.ic_next, 28f, Glass.TEXT), 80) { it.skipToNext() }
        }, Glass.lp(Glass.MATCH, Glass.WRAP).apply { topMargin = ctx.dp(20) })
    }

    private fun bindNowPlaying() {
        val c = controller
        val m = c?.metadata
        songTitle.text = m?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE) ?: "Nichts läuft"
        songArtist.text = m?.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST) ?: label
        val bmp = m?.getBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART) ?: m?.getBitmap(android.media.MediaMetadata.METADATA_KEY_ART)
        if (bmp != null) art.setImageBitmap(bmp) else art.setImageDrawable(null)
        playIcon.set(if (c?.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING) R.drawable.ic_pause else R.drawable.ic_play)
    }

    private fun pill(icon: Int, text: String, onClick: () -> Unit) = Glass.hbox(ctx).apply {
        setPadding(ctx.dp(12), ctx.dp(8), ctx.dp(14), ctx.dp(8))
        addView(Glass.icon(ctx, icon, 20f, Glass.TEXT))
        addView(Glass.text(ctx, text, 15f, bold = true).apply { setPadding(ctx.dp(6), 0, 0, 0) })
        Glass.pressable(this, 18, onClick = onClick)
    }

    /** Finds the app's session (it exists while the app has played something). */
    private fun attach() {
        val msm = ctx.getSystemService(MediaSessionManager::class.java)
        val c = runCatching { msm.getActiveSessions(NotificationHub.component(ctx)).firstOrNull { it.packageName == pkg } }.getOrNull()
        controller?.unregisterCallback(callback)
        controller = c?.also { it.registerCallback(callback, main) }
        bindQueue(); bindNowPlaying()
    }

    private fun bindQueue() {
        queue.removeAllViews()
        val c = controller
        val items = c?.queue.orEmpty()
        if (c == null) { note("$label spielt gerade nichts. „Fortsetzen“ oder „Suchen“."); return }
        if (items.isEmpty()) { note("$label zeigt keine Warteschlange."); return }
        val current = c.playbackState?.activeQueueItemId
        items.take(40).forEach { item ->
            val d = item.description
            queue.addView(Glass.vbox(ctx).apply {
                setPadding(ctx.dp(14), ctx.dp(10), ctx.dp(14), ctx.dp(10))
                addView(Glass.text(ctx, d.title ?: "", 17f, bold = item.queueId == current).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                d.subtitle?.let { addView(Glass.text(ctx, it, 14f, Glass.TEXT_DIM).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }) }
                Glass.pressable(this, 18, strong = item.queueId == current) { c.transportControls.skipToQueueItem(item.queueId) }
            }, Glass.lp(Glass.MATCH, Glass.WRAP).apply { topMargin = ctx.dp(6) })
        }
    }

    private fun note(s: String) = queue.addView(Glass.text(ctx, s, 17f, Glass.TEXT_DIM).apply { gravity = Gravity.START; setPadding(0, ctx.dp(10), 0, 0) })

    /** Play/search through the app itself: its session if it has one, else its play-from-search entry. */
    private fun search(q: String) {
        val c = controller
        if (c != null) c.transportControls.playFromSearch(q, null) else playIntent(q)
        shell.log("media $label search: $q")
        main.postDelayed({ attach() }, 2500)
    }

    private fun resume() {
        val c = controller
        if (c != null) c.transportControls.play() else playIntent("")
        main.postDelayed({ attach() }, 2500)
    }

    private fun playIntent(q: String) {
        runCatching {
            ctx.startActivity(Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).setPackage(pkg)
                .putExtra(SearchManager.QUERY, q).putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { shell.log("media $label: $it") }
    }

    override fun onDetachedFromWindow() { controller?.unregisterCallback(callback); super.onDetachedFromWindow() }

    @Suppress("unused") private val keep = View::class
    // last, so all view properties above exist when it runs
    init { build() }
}
