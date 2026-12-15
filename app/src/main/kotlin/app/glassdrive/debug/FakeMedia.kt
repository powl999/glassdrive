package app.glassdrive.debug

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.support.v4.media.MediaDescriptionCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import app.glassdrive.util.L

/**
 * Debug only: a silent music session with cover, queue, shuffle and repeat. It goes through the
 * same system API as Melo or Spotify (MediaSessionManager), so the player can be tested on a device
 * without music apps or files. Start: DebugReceiver do=media v=1.
 */
object FakeMedia {
    private var session: MediaSessionCompat? = null
    private var index = 0
    private var playing = true
    private var posMs = 0L
    private var posAt = 0L
    private var shuffle = PlaybackStateCompat.SHUFFLE_MODE_NONE
    private var repeat = PlaybackStateCompat.REPEAT_MODE_NONE

    private val songs = listOf(
        Triple("Nachtfahrt", "Glass Orchestra", 0xFF3D63E0.toInt()), Triple("Auf der A7", "Die Spurwechsler", 0xFFD9774A.toInt()),
        Triple("Lichtband", "Neon Lake", 0xFF7454D6.toInt()), Triple("Regen auf dem Dach", "Kombi", 0xFF1E9C98.toInt()),
        Triple("Tankstellenkaffee", "Raststätte Süd", 0xFFC2477E.toInt()), Triple("Lange Gerade", "Horizont", 0xFF3F9E5B.toInt()),
        Triple("Tunnel", "Echoes of Concrete", 0xFF8A93A6.toInt()), Triple("Morgenrot", "Glass Orchestra", 0xFFE8A13A.toInt()),
    )
    private const val DURATION = 222_000L

    fun start(ctx: Context) {
        if (session != null) return
        val s = MediaSessionCompat(ctx, "GlassDriveFake")
        s.setCallback(object : MediaSessionCompat.Callback() {
            override fun onPlay() { mark(); playing = true; publish() }
            override fun onPause() { mark(); playing = false; publish() }
            override fun onSkipToNext() { go(index + 1) }
            override fun onSkipToPrevious() { if (position() > 3_000) { posMs = 0; posAt = SystemClock.elapsedRealtime(); publish() } else go(index - 1) }
            override fun onSkipToQueueItem(id: Long) { go(id.toInt()) }
            override fun onSeekTo(pos: Long) { posMs = pos; posAt = SystemClock.elapsedRealtime(); publish() }
            override fun onSetShuffleMode(m: Int) { shuffle = m; s.setShuffleMode(m); publish() }
            override fun onSetRepeatMode(m: Int) { repeat = m; s.setRepeatMode(m); publish() }
        })
        s.setQueue(songs.mapIndexed { i, (t, a, _) -> MediaSessionCompat.QueueItem(MediaDescriptionCompat.Builder().setMediaId("$i").setTitle(t).setSubtitle(a).build(), i.toLong()) })
        s.setQueueTitle("Testliste")
        s.isActive = true
        session = s
        go(0)
        L.i("debug", "fake media session on")
    }

    fun stop() { session?.run { isActive = false; release() }; session = null }

    private fun position() = if (playing) posMs + (SystemClock.elapsedRealtime() - posAt) else posMs
    private fun mark() { posMs = position(); posAt = SystemClock.elapsedRealtime() }

    private fun go(i: Int) {
        index = ((i % songs.size) + songs.size) % songs.size
        posMs = 0; posAt = SystemClock.elapsedRealtime()
        val (t, a, c) = songs[index]
        session?.setMetadata(MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, t)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, a)
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, "GlassDrive Testalbum")
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, DURATION)
            .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, cover(c, t))
            .build())
        publish()
    }

    private fun publish() {
        val actions = PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or PlaybackStateCompat.ACTION_PLAY_PAUSE or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or PlaybackStateCompat.ACTION_SEEK_TO or
            PlaybackStateCompat.ACTION_SKIP_TO_QUEUE_ITEM or PlaybackStateCompat.ACTION_SET_SHUFFLE_MODE or PlaybackStateCompat.ACTION_SET_REPEAT_MODE
        session?.setPlaybackState(PlaybackStateCompat.Builder()
            .setActions(actions)
            .setState(if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED, posMs, if (playing) 1f else 0f, posAt)
            .setActiveQueueItemId(index.toLong())
            .build())
    }

    /** A generated cover: colour field with a soft light and the title's initial. */
    private fun cover(tint: Int, title: String): Bitmap {
        val n = 512
        val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawRect(0f, 0f, n.toFloat(), n.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, n.toFloat(), n.toFloat(), tint, 0xFF101420.toInt(), Shader.TileMode.CLAMP) })
        c.drawCircle(n * 0.3f, n * 0.28f, n * 0.6f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(n * 0.3f, n * 0.28f, n * 0.6f, 0x66FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        })
        c.drawText(title.take(1), n * 0.5f, n * 0.66f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6FFFFFF.toInt(); textSize = n * 0.42f; textAlign = Paint.Align.CENTER; isFakeBoldText = true })
        return b
    }
}
