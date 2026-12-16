package app.glassdrive.maps

import android.content.Context
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.os.Handler
import android.os.Looper
import android.widget.FrameLayout

/**
 * Car UI pane showing a phone app ([pkg], Google Maps by default) from [MapsHost]; touches go to it.
 * The SurfaceView is part of the car UI view tree, so its surface (the app's trusted virtual display)
 * is composited into the one encoded stream like Android Auto does. Ported from v1 (`MapsView`).
 */
class MapsView(
    ctx: Context,
    private val log: (String) -> Unit,
    private val pkg: String = MapsHost.MAPS,
    private val fallback: () -> View,
) : FrameLayout(ctx) {
    private val surfaceView = SurfaceView(ctx)
    @Volatile private var live = false
    private var lastW = 0
    private var lastH = 0
    private val main = Handler(Looper.getMainLooper())

    init {
        addView(surfaceView, LayoutParams(-1, -1))
        surfaceView.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(h: SurfaceHolder) {}
            override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, hgt: Int) {
                if (w <= 0 || hgt <= 0) return
                val resized = w != lastW || hgt != lastH
                lastW = w; lastH = hgt
                log("map surface: $pkg ${w}x${hgt}${if (resized) " resize" else ""}")
                val carDpi = if (w < 500) 210 else 240
                Thread({
                    val ok = MapsHost.attach(context, pkg, h.surface, w, hgt, carDpi, log)
                    main.post {
                        live = ok
                        if (ok) postDelayed({ if (live) MapsHost.ensureRunning(context, pkg) }, 800)
                        else { removeAllViews(); addView(fallback(), LayoutParams(-1, -1)) }
                    }
                }, "map-attach").start()
            }
            override fun surfaceDestroyed(h: SurfaceHolder) { live = false; MapsHost.detach(pkg) }
        })
    }

    override fun onInterceptTouchEvent(e: MotionEvent) = live
    override fun onTouchEvent(e: MotionEvent): Boolean { if (live) MapsHost.touch(pkg, e); return live }
}