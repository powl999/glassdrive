package app.glassdrive.maps

import android.content.Context
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.os.Handler
import android.os.Looper
import android.widget.FrameLayout

/** Car UI pane showing a phone app ([pkg], Google Maps by default) from [MapsHost]; touches go to it. */
class MapsView(
    ctx: Context,
    private val log: (String) -> Unit,
    private val pkg: String = MapsHost.MAPS,
    private val fallback: () -> View,
) : FrameLayout(ctx) {
    private val surfaceView = SurfaceView(ctx)
    private var live = false

    init {
        addView(surfaceView, LayoutParams(-1, -1))
        surfaceView.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(h: SurfaceHolder) {}
            override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, hgt: Int) {
                log("map surface: $pkg ${w}x${hgt}")
                val carDpi = if (w < 500) 210 else 240
                live = MapsHost.attach(context, pkg, h.surface, w, hgt, carDpi, log)
                if (live) {
                    postDelayed({ MapsHost.ensureRunning(context, pkg) }, 800)
                } else post { removeAllViews(); addView(fallback(), LayoutParams(-1, -1)) }
            }
            override fun surfaceDestroyed(h: SurfaceHolder) { MapsHost.detach(pkg) }
        })
    }

    override fun onInterceptTouchEvent(e: MotionEvent) = live
    override fun onTouchEvent(e: MotionEvent): Boolean { if (live) MapsHost.touch(pkg, e); return live }
}
