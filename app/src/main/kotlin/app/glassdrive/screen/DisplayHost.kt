package app.glassdrive.screen

import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.hardware.display.VirtualDisplayConfig
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.WindowManager
import app.glassdrive.R
import app.glassdrive.core.wire.Touch

/**
 * A private virtual display of the given size and density with our own window on it
 * ([Presentation]). Whatever the Surface is (video encoder, ImageReader for screenshots,
 * SurfaceView for the phone preview) shows the car UI. No system rights needed: the display and
 * the window belong to GlassDrive.
 *
 * Flags: PRESENTATION | OWN_CONTENT_ONLY | DESTROY_CONTENT_ON_REMOVAL and not PUBLIC. A private
 * display is not switched off when the phone screen goes off (v1 finding, Android 17).
 */
/**
 * Ask the system for a 30 Hz virtual display (Android 14+)? Off: on the K30 (Android 15) such a
 * display sporadically never reached its surface (about every second start, encoder and
 * ImageReader alike); without it 8 of 8 starts worked. The encoder input caps the rate instead
 * (KEY_MAX_FPS_TO_ENCODER). Switchable for tests: DebugReceiver do=rr v=1.
 */
@Volatile var requestRefreshRate = false

class DisplayHost(
    private val ctx: Context,
    val width: Int,
    val height: Int,
    val dpi: Int,
    private val fps: Int,
    surface: Surface,
    content: (Context) -> View,
    /** Called on every real draw of the UI (main thread). */
    private val onDraw: (() -> Unit)? = null,
) {
    private val main = Handler(Looper.getMainLooper())
    private val display: VirtualDisplay
    private var presentation: Presentation? = null
    private var downTime = 0L
    /** UI draws so far (diagnostics). */
    @Volatile var draws = 0L; private set
    val displayId get() = display.display.displayId

    init {
        val dm = ctx.getSystemService(DisplayManager::class.java)
        val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or FLAG_DESTROY_CONTENT_ON_REMOVAL
        display = if (Build.VERSION.SDK_INT >= 34 && requestRefreshRate) {
            dm.createVirtualDisplay(VirtualDisplayConfig.Builder("GlassDrive car", width, height, dpi)
                .setSurface(surface).setFlags(flags).setRequestedRefreshRate(fps.toFloat()).build(), null, null) ?: error("no virtual display")
        } else {
            dm.createVirtualDisplay("GlassDrive car", width, height, dpi, surface, flags) ?: error("no virtual display")
        }
        runOnMain {
            val p = Presentation(ctx, display.display, R.style.Theme_GlassDrive_Car)
            p.window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.BLACK))
                addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
            }
            p.setContentView(content(p.context))
            p.window?.decorView?.viewTreeObserver?.addOnDrawListener { draws++; onDraw?.invoke() }
            p.show()
            presentation = p
        }
    }

    val root: View? get() = presentation?.window?.decorView

    /** Touch from the radio, coordinates normalised to the picture (0..1). */
    fun touch(t: Touch, after: (() -> Unit)? = null) = main.post {
        val now = SystemClock.uptimeMillis()
        if (t.action == Touch.DOWN) downTime = now
        val n = t.count
        val props = Array(n) { MotionEvent.PointerProperties().apply { id = t.ids[it]; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coords = Array(n) { MotionEvent.PointerCoords().apply { x = t.xs[it] * width; y = t.ys[it] * height; pressure = 1f; size = 1f } }
        val action = if (t.action == Touch.POINTER_DOWN || t.action == Touch.POINTER_UP) t.action or (t.actionIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT) else t.action
        val ev = MotionEvent.obtain(downTime, now, action, n, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        presentation?.window?.decorView?.dispatchTouchEvent(ev)
        ev.recycle()
        after?.invoke()
    }

    /** Forces one redraw (e.g. so a new encoder gets a first picture right away). */
    fun redraw() = main.post { presentation?.window?.decorView?.let { it.invalidate(); invalidateAll(it) } }

    private fun invalidateAll(v: View) {
        v.invalidate()
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) invalidateAll(v.getChildAt(i))
    }

    /** Points the display at another encoder surface (encoder replaced) without rebuilding the UI. */
    fun setSurface(s: Surface) = runOnMain { display.surface = s; redraw() }

    fun release() {
        runOnMain { runCatching { presentation?.dismiss() }; presentation = null; display.release() }
    }

    private fun runOnMain(r: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) r() else main.post(r)
    }

    private companion object {
        const val FLAG_DESTROY_CONTENT_ON_REMOVAL = 1 shl 8
    }
}
