package app.glassdrive.car

import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import app.glassdrive.R
import app.glassdrive.protocol.AapServices
import app.glassdrive.protocol.HeadUnit
import kotlin.concurrent.thread

/**
 * The car screen of a dongle (AAP) session: a private VirtualDisplay rendered into an H.264
 * encoder whose output goes to the head unit through [AapServices]. The UI is a [Presentation]
 * on that display; touches from the car are dispatched to it.
 *
 * Ported from v1 (proved on the Carlinkit dongle), with two v2 adaptations: the display is
 * created directly with the same flags as screen/DisplayHost, and the presentation carries the
 * glass theme so the Liquid-Glass UI colours resolve. The GdWire path keeps screen/CarScreen;
 * both never run at the same time (dongle mode owns the phone's Wi-Fi).
 */
class CarDisplay(
    private val context: Context,
    private val config: HeadUnit.VideoConfig,
    private val services: AapServices,
    private val log: (String) -> Unit,
    private val content: (Context) -> View,
) {
    private val main = Handler(Looper.getMainLooper())
    private var codec: MediaCodec? = null
    private var display: VirtualDisplay? = null
    private var presentation: Presentation? = null
    @Volatile private var running = false
    private var downTime = 0L
    /** Set by a pre-draw listener whenever the UI actually drew a frame of its own. */
    @Volatile private var drewSinceTick = false

    val width get() = config.width
    val height get() = config.height
    private val displayDpi get() = if (width >= 1920) 240 else config.dpi
    private val encFps get() = config.fps.coerceIn(1, maxFps)

    fun start() {
        running = true
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            // 18.12.: 60 fps over the dongle (PC-measured: 60 fps in motion, no drops) — more bits so motion stays sharp
            setInteger(MediaFormat.KEY_BIT_RATE, (if (width * height > 1_000_000) 6_000_000 else 3_000_000) * (if (encFps > 30) 5 else 3) / 3)
            // at most 30 fps even when the head unit asks for 60 (18.12. in the car: 60 fps of repeated
            // frames swamped the dongle → radio USB link, picture, touch and sound 20 s behind)
            setInteger(MediaFormat.KEY_FRAME_RATE, encFps)
            setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, encFps.toFloat())
            // 2 s between forced keyframes: fewer bitrate spikes than 1 s; focus regain / a
            // dropped frame still forces a sync frame via keyFrame(), so recovery stays instant.
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
            setInteger(MediaFormat.KEY_LEVEL, MediaCodecInfo.CodecProfileLevel.AVCLevel4)
            // a still screen is repeated only 5× a second (keeps the stream alive, not the link busy);
            // Android Auto itself sends nothing while nothing changes
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 200_000L)
            setInteger(MediaFormat.KEY_PREPEND_HEADER_TO_SYNC_FRAMES, 1)
            // real-time screen mirroring: steady bitrate (no VBR spikes over the AAP link) and the
            // encoder's low-latency path (no reordering/lookahead buffering) cut end-to-end lag.
            setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
            setInteger(MediaFormat.KEY_LATENCY, 1)
            setInteger(MediaFormat.KEY_PRIORITY, 0)   // real-time encoder scheduling
        }
        val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        c.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surface = c.createInputSurface()
        c.start()
        codec = c
        // Private display like screen/DisplayHost: not PUBLIC, content dies with it, and it is not
        // switched off when the phone screen goes off (v1 finding, still true on Android 17).
        val dm = context.getSystemService(DisplayManager::class.java)
        val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or FLAG_DESTROY_CONTENT_ON_REMOVAL
        display = dm.createVirtualDisplay("GlassDrive car", width, height, displayDpi, surface, flags) ?: error("no virtual display")
        main.post {
            val p = Presentation(context, display!!.display, R.style.Theme_GlassDrive_Car)
            p.window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.BLACK))
                addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
            }
            p.setContentView(content(p.context))
            p.show()
            presentation = p
            // The UI redraws itself when something changes (clock, banner, media, map). Note each
            // real draw so the heartbeat below only forces a redraw when the UI has gone quiet.
            p.window?.decorView?.viewTreeObserver?.addOnPreDrawListener { drewSinceTick = true; true }
            main.post(tick)
        }
        thread(name = "car-encoder") { drain(c) }
        log("car display ${width}x$height @${config.fps} dpi $displayDpi")
    }

    /**
     * Keeps the video stream alive. The encoder resends the previous frame on its own (see
     * KEY_REPEAT_PREVIOUS_FRAME_AFTER), and the UI invalidates itself whenever anything changes, so
     * we only force a redraw as a slow heartbeat when the UI has drawn nothing since the last tick.
     * This avoids re-drawing and re-encoding the whole screen at the frame rate while it is static.
     */
    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            if (!drewSinceTick) presentation?.window?.decorView?.invalidate()
            drewSinceTick = false
            main.postDelayed(this, HEARTBEAT_MS)
        }
    }

    private fun drain(c: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        var frames = 0
        var waitingForKey = false
        try {
            while (running) {
                val i = c.dequeueOutputBuffer(info, 100_000)
                if (i < 0) continue
                val buf = c.getOutputBuffer(i)!!
                val data = ByteArray(info.size)
                buf.position(info.offset); buf.get(data)
                c.releaseOutputBuffer(i, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) services.sendVideoConfig(data)
                else if (data.isNotEmpty()) {
                    val key = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
                    if (!key && waitingForKey) continue   // a dropped frame broke the chain
                    if (services.sendVideoFrame(info.presentationTimeUs, data, key)) {
                        waitingForKey = false
                        if (++frames == 1 || frames % 300 == 0) log("video frames sent: $frames")
                    } else if (!waitingForKey) {
                        waitingForKey = true
                        keyFrame()
                    }
                }
            }
        } catch (e: Exception) {
            if (running) log("encoder stopped: $e")
        }
    }

    /** Head unit touch: action as MotionEvent, pointer coordinates in touch-screen space. */
    fun touch(action: Int, actionIndex: Int, pointers: List<Triple<Int, Int, Int>>, touchW: Int, touchH: Int) {
        val sx = if (touchW > 0) width.toFloat() / touchW else 1f
        val sy = if (touchH > 0) height.toFloat() / touchH else 1f
        main.postAtFrontOfQueue {   // touch before queued UI work: shorter touch → picture path
            val now = SystemClock.uptimeMillis()
            if (action == MotionEvent.ACTION_DOWN) downTime = now
            val props = Array(pointers.size) { MotionEvent.PointerProperties().apply { id = pointers[it].first; toolType = MotionEvent.TOOL_TYPE_FINGER } }
            val coords = Array(pointers.size) { MotionEvent.PointerCoords().apply { x = pointers[it].second * sx; y = pointers[it].third * sy; pressure = 1f; size = 1f } }
            val a = if (action == 5 || action == 6) action or (actionIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT) else action
            val ev = MotionEvent.obtain(downTime, now, a, pointers.size, props, coords,
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            presentation?.window?.decorView?.dispatchTouchEvent(ev)
            ev.recycle()
        }
    }

    /** Ask the encoder for a key frame (e.g. when the car regains video focus). */
    fun keyFrame() {
        codec?.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
    }

    fun stop() {
        running = false
        main.post { runCatching { presentation?.dismiss() }; presentation = null }
        runCatching { display?.release() }
        runCatching { codec?.stop(); codec?.release() }
        display = null; codec = null
    }

    companion object {
        // Forced-redraw heartbeat when the UI is idle. Far slower than the frame rate; the encoder
        // resends frames meanwhile, so the stream stays alive without re-drawing a static screen.
        const val HEARTBEAT_MS = 1000L
        /** encoder frame-rate cap (the head unit may ask for more) */
        @Volatile var maxFps = 60
        const val FLAG_DESTROY_CONTENT_ON_REMOVAL = 1 shl 8   // same as screen/DisplayHost
    }
}