package app.glassdrive.apps

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout

/** Shows a hosted car app (Melo) inside the car UI: a SurfaceView it draws on, gestures go back to it. */
class CarAppView(ctx: Context, private val host: CarAppHost, private val fallback: () -> View) : FrameLayout(ctx) {

    private val surfaceView = SurfaceView(ctx)
    private var size: Pair<Int, Int>? = null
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
                // a resized pane: Blitzer.de aborts when its surface changes size under it, so hand over
                // a fresh surface instead (hiding the view destroys the old one first)
                if (size != null && size != w to hgt) { size = null; surfaceView.visibility = GONE; post { surfaceView.visibility = VISIBLE }; return }
                size = w to hgt
                host.surfaceAvailable(h.surface, w, hgt, resources.displayMetrics.densityDpi)
            }
            override fun surfaceDestroyed(h: SurfaceHolder) = host.surfaceDestroyed()
        })
        host.onFailed = { post { failed = true; removeAllViews(); addView(fallback(), LayoutParams(-1, -1)) } }
        host.connect()
    }

    /** After a refused handshake the fallback view owns the touches. */
    private var failed = false
    override fun onTouchEvent(e: MotionEvent): Boolean = !failed && gestures.onTouchEvent(e)
    override fun onInterceptTouchEvent(e: MotionEvent) = !failed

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
