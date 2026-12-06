package app.glassdrive.apps

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout

/** Shows a hosted car app (Melo) inside the car UI: a SurfaceView it draws on, gestures go back to it. */
class CarAppView(
    ctx: Context,
    private val host: CarAppHost,
    private val keepAlive: Boolean = false,
    private val fallback: () -> View,
) : FrameLayout(ctx) {

    private val surfaceView = SurfaceView(ctx)
    private var fallenBack = false
    private var ready = host.connected
    private var pendingSurface: Triple<Surface, Pair<Int, Int>, Int>? = null
    private val pushSurface = Runnable {
        val (surface, size, dpi) = pendingSurface ?: return@Runnable
        pendingSurface = null
        if (!fallenBack) host.surfaceAvailable(surface, size.first, size.second, dpi)
    }
    private val watchdog = Runnable {
        if (!ready && !host.connected && !fallenBack) host.onFailed?.invoke("timeout: no template or surface")
    }
    private val gestures = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent): Boolean { host.click(e.x, e.y); android.util.Log.i("GlassDrive", "car app click ${e.x},${e.y}"); return true }
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean { host.scroll(dx, dy); return true }
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean { host.fling(vx, vy); return true }
    })

    init {
        addView(surfaceView, LayoutParams(-1, -1))
        surfaceView.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(h: SurfaceHolder) {}
            override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, hgt: Int) {
                pendingSurface = Triple(h.surface, w to hgt, resources.displayMetrics.densityDpi)
                removeCallbacks(pushSurface)
                postDelayed(pushSurface, 32)
            }
            override fun surfaceDestroyed(h: SurfaceHolder) {
                removeCallbacks(pushSurface)
                pendingSurface = null
                host.surfaceDestroyed()
            }
        })
        host.onReady = { ready = true }
        val outerFailed = host.onFailed
        host.onFailed = { failed ->
            outerFailed?.invoke(failed)
            post {
                if (fallenBack) return@post
                fallenBack = true
                removeAllViews()
                addView(fallback(), LayoutParams(-1, -1))
            }
        }
        postDelayed(watchdog, 8000)
        host.connect()
    }

    fun retry() {
        ready = false
        fallenBack = false
        removeCallbacks(watchdog)
        removeAllViews()
        addView(surfaceView, LayoutParams(-1, -1))
        postDelayed(watchdog, 8000)
        host.connect()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(watchdog)
        if (!keepAlive) {
            host.onReady = null
            host.onFailed = null
            host.disconnect()
        }
        super.onDetachedFromWindow()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean = if (fallenBack) false else gestures.onTouchEvent(e)
    override fun onInterceptTouchEvent(e: MotionEvent) = !fallenBack

    companion object {
        const val ACTION = "androidx.car.app.CarAppService"

        /**
         * Melo's car screens: [full] = the navigation-category service (whole screen), else the
         * "Melo Screen" one. A side-by-side test build (in.melo.glassdrivetest) wins if installed.
         */
        fun findMelo(ctx: Context, full: Boolean): ComponentName? {
            val services = ctx.packageManager.queryIntentServices(Intent(ACTION), 0).map { it.serviceInfo }
                .filter { it.packageName.startsWith("in.melo") }
            val wanted = if (full) "MeloFullCarAppService" else "MeloCarAppService"
            return services.filter { it.name.endsWith(".$wanted") }
                .sortedByDescending { it.packageName == "in.melo.glassdrivetest" }
                .firstOrNull()?.let { ComponentName(it.packageName, it.name) }
        }
    }
}
