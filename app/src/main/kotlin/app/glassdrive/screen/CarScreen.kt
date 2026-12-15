package app.glassdrive.screen

import android.content.Context
import android.os.SystemClock
import android.view.View
import app.glassdrive.core.link.AckTracker
import app.glassdrive.core.link.RateControl
import app.glassdrive.core.wire.GdProfile
import app.glassdrive.core.wire.Touch
import app.glassdrive.link.PhoneSession
import app.glassdrive.util.L

/**
 * The car screen of one session: virtual display -> encoder -> session. Owns the bitrate control
 * and the touch-to-picture matching used for the latency measurement.
 */
class CarScreen(
    private val ctx: Context,
    val profile: GdProfile,
    private val session: PhoneSession,
    content: (Context) -> View,
) : VideoEncoder.Sink {
    val rate = RateControl(maxKbps = profile.maxKbps)
    private val acks = AckTracker()
    private val encoder = VideoEncoder(profile.width, profile.height, profile.fps, rate.kbps, this)
    private val host = DisplayHost(ctx, profile.width, profile.height, profile.dpi, profile.fps, encoder.surface, content) {
        acks.drew(System.nanoTime())
    }
    @Volatile private var waitingForKey = false
    @Volatile private var lastKeyRequestMs = 0L
    @Volatile var encodedFrames = 0L; private set
    val encoderName get() = encoder.name
    val lowLatency get() = encoder.lowLatency
    val root get() = host.root

    init {
        host.redraw()
        L.i("screen", "car screen ${profile.width}x${profile.height} ${profile.dpi} dpi ${profile.fps} fps, max ${profile.maxKbps} kbit/s")
    }

    fun touch(t: Touch) = host.touch(t) { acks.touched(t.seq, System.nanoTime()) }

    fun keyFrame() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastKeyRequestMs < 150) return
        lastKeyRequestMs = now
        encoder.requestKeyFrame()
    }

    /** Called about once a second by the service while the link is healthy. */
    fun tick() {
        if (rate.calm(SystemClock.elapsedRealtime())) encoder.setBitrate(rate.kbps)
    }

    override fun onConfig(data: ByteArray) = session.sendVideoConfig(data)

    override fun onFrame(ptsUs: Long, key: Boolean, data: ByteArray, len: Int) {
        encodedFrames++
        if (waitingForKey && !key) return
        val ack = acks.ackFor(ptsUs * 1000)
        if (session.sendVideo(ptsUs, key, ack, data, 0, len)) {
            waitingForKey = false
        } else if (!waitingForKey) {
            waitingForKey = true
            keyFrame()
        }
    }

    override fun onError(e: Exception) = L.e("screen", "encoder failed", e)

    /** The session dropped frames: lower the bitrate, restart at a key frame. */
    fun congestion() {
        if (rate.congestion(SystemClock.elapsedRealtime())) {
            encoder.setBitrate(rate.kbps)
            L.i("screen", "congestion: bitrate now ${rate.kbps} kbit/s")
        }
        keyFrame()
    }

    fun release() {
        host.release()
        encoder.release()
    }
}
