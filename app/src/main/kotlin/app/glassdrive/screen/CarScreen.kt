package app.glassdrive.screen

import android.content.Context
import android.os.Handler
import android.os.Looper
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
    @Volatile private var encoder = VideoEncoder(profile.width, profile.height, profile.fps, rate.kbps, this)
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var released = false
    private val host = DisplayHost(ctx, profile.width, profile.height, profile.dpi, profile.fps, encoder.surface, content) {
        acks.drew(System.nanoTime())
    }
    @Volatile private var waitingForKey = false
    @Volatile private var lastKeyRequestMs = 0L
    @Volatile var encodedFrames = 0L; private set
    val encoderName get() = encoder.name
    val lowLatency get() = encoder.lowLatency
    val root get() = host.root
    val draws get() = host.draws
    val displayId get() = host.displayId

    /**
     * A still screen gives the encoder exactly one frame. Some encoders miss that first frame and,
     * since frame repetition needs a first frame, then stay silent until something moves. So: draw
     * again until the first frame is out; after 2.4 s without any, switch to the plain encoder
     * configuration (seen on the K30's Unisoc encoder, see docs/transport.md).
     */
    private val firstFrameWatch = object : Runnable {
        var checks = 0
        override fun run() {
            if (released || encoder.outputs > 0) return
            checks++
            host.redraw()
            if (checks == 6 && !encoder.safe) replaceEncoder("no frame after ${checks * 400} ms")
            if (checks < 15) main.postDelayed(this, 400)
            else L.e("screen", "encoder ${encoder.name} delivers no frames")
        }
    }

    private fun replaceEncoder(why: String) {
        val old = encoder
        encoder = VideoEncoder(profile.width, profile.height, profile.fps, rate.kbps, this, safe = true)
        host.setSurface(encoder.surface)
        old.release()
        L.w("screen", "encoder replaced by plain configuration: $why")
    }

    init {
        host.redraw()
        main.postDelayed(firstFrameWatch, 400)
        L.i("screen", "car screen ${profile.width}x${profile.height} ${profile.dpi} dpi ${profile.fps} fps, max ${profile.maxKbps} kbit/s")
    }

    fun touch(t: Touch) = host.touch(t) { acks.touched(t.seq, System.nanoTime()) }

    fun keyFrame() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastKeyRequestMs < 150) return
        lastKeyRequestMs = now
        encoder.requestKeyFrame()
        if (encoder.outputs == 0L) host.redraw()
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
        released = true
        main.removeCallbacks(firstFrameWatch)
        host.release()
        encoder.release()
    }
}
