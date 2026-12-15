package app.glassdrive.screen

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Bundle
import android.view.Surface
import app.glassdrive.util.L
import kotlin.concurrent.thread

/**
 * H.264 encoder fed by a Surface (the virtual display). Tuned for interactive streaming:
 * constant bitrate, no B-frames, real-time priority, low-latency mode where the codec has it,
 * key frame every 2 s plus on request, SPS/PPS before every key frame (fast re-entry), and the last
 * frame repeated after 100 ms of no change so the receiver always has a fresh frame.
 */
class VideoEncoder(
    val width: Int,
    val height: Int,
    private val fps: Int,
    kbps: Int,
    private val sink: Sink,
    /** Plain configuration without the tuning keys: fallback for encoders that accept them but then stay silent. */
    val safe: Boolean = false,
) {
    interface Sink {
        fun onConfig(data: ByteArray)
        /** captureNs: when the frame was composed (System.nanoTime base). */
        fun onFrame(ptsUs: Long, key: Boolean, data: ByteArray, len: Int)
        fun onError(e: Exception)
    }

    private val codec: MediaCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    val surface: Surface
    val name: String = codec.name
    @Volatile private var running = true
    var lowLatency = false; private set

    init {
        val f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, kbps * 1000)
            setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, fps.toFloat())   // input surface drops frames above this
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000L)
            setInteger(MediaFormat.KEY_PREPEND_HEADER_TO_SYNC_FRAMES, 1)
        }
        if (!safe && !forceSafe) {
            fun opt(key: String, set: () -> Unit) { if (key !in skip) set() }
            opt("profile") { f.setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline) }
            opt("level") { f.setInteger(MediaFormat.KEY_LEVEL, if (width * height > 1280 * 720) MediaCodecInfo.CodecProfileLevel.AVCLevel41 else MediaCodecInfo.CodecProfileLevel.AVCLevel31) }
            opt("bframes") { f.setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0) }
            opt("priority") { f.setInteger(MediaFormat.KEY_PRIORITY, 0) }                 // real time
            opt("oprate") { f.setInteger(MediaFormat.KEY_OPERATING_RATE, fps) }
            opt("latency") { f.setInteger(MediaFormat.KEY_LATENCY, 1) }
        }
        val caps = codec.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
        lowLatency = !safe && !forceSafe && "lowlat" !in skip && caps.isFeatureSupported("low-latency")
        if (lowLatency) f.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
        codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        surface = codec.createInputSurface()
        codec.start()
        thread(name = "gd-encoder", isDaemon = true) { drain() }
        L.i("encoder", "$name ${width}x$height@$fps $kbps kbit/s lowLatency=$lowLatency${if (safe || forceSafe) " (plain config)" else ""}")
    }

    private fun drain() {
        val info = MediaCodec.BufferInfo()
        var buf = ByteArray(256 * 1024)
        try {
            while (running) {
                val i = codec.dequeueOutputBuffer(info, 100_000)
                if (i < 0) continue
                val out = codec.getOutputBuffer(i)
                if (out != null && info.size > 0) {
                    if (buf.size < info.size) buf = ByteArray(info.size + 64 * 1024)
                    out.position(info.offset); out.get(buf, 0, info.size)
                }
                codec.releaseOutputBuffer(i, false)
                if (info.size <= 0) continue
                outputs++
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) sink.onConfig(buf.copyOf(info.size))
                else sink.onFrame(info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0, buf, info.size)
            }
        } catch (e: Exception) {
            if (running) sink.onError(e)
        }
    }

    fun requestKeyFrame() = runCatching {
        codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
    }

    /** Number of encoded frames so far (watchdog: an encoder that never delivers gets replaced). */
    @Volatile var outputs = 0L; private set

    fun setBitrate(kbps: Int) = runCatching {
        codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, kbps * 1000) })
    }

    companion object {
        /** Debug switch: always use the plain configuration. */
        @Volatile var forceSafe = false
        /** Debug: tuning keys to leave out (maxfps, profile, level, bframes, priority, oprate, latency, lowlat). */
        @Volatile var skip: Set<String> = emptySet()
    }

    fun release() {
        running = false
        runCatching { codec.signalEndOfInputStream() }
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { surface.release() }
    }
}
