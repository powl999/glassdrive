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
            setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, fps.toFloat())
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
            setInteger(MediaFormat.KEY_LEVEL, if (width * height > 1280 * 720) MediaCodecInfo.CodecProfileLevel.AVCLevel41 else MediaCodecInfo.CodecProfileLevel.AVCLevel31)
            setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
            setInteger(MediaFormat.KEY_PRIORITY, 0)                 // real time
            setInteger(MediaFormat.KEY_OPERATING_RATE, fps)
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000L)
            setInteger(MediaFormat.KEY_PREPEND_HEADER_TO_SYNC_FRAMES, 1)
            setInteger(MediaFormat.KEY_LATENCY, 1)
        }
        val caps = codec.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
        lowLatency = caps.isFeatureSupported("low-latency")
        if (lowLatency) f.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
        codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        surface = codec.createInputSurface()
        codec.start()
        thread(name = "gd-encoder", isDaemon = true) { drain() }
        L.i("encoder", "$name ${width}x$height@$fps $kbps kbit/s lowLatency=$lowLatency")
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

    fun setBitrate(kbps: Int) = runCatching {
        codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, kbps * 1000) })
    }

    fun release() {
        running = false
        runCatching { codec.signalEndOfInputStream() }
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { surface.release() }
    }
}
