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
                // maps keep the car density; other apps get at least a phone-sized area (~400x800 dp), and smaller than the car UI (Paul 17.12.: "Apps zu groß"), else
                // e.g. Melo switches to portrait in a narrow pane and its huge cover pushes the controls out (Paul 17.12.)
                val carDpi = if (app.glassdrive.car.NavApps.isNav(context, pkg)) (if (w < 500) 170 else 190)
                    else minOf(190, w * 160 / 400, hgt * 160 / 800).coerceAtLeast(120)
                // attach and detach run in order on one worker: a quick move of the map (start page,
                // size change) must never let an older, already destroyed surface win (black map)
                WORKER.execute {
                    if (!h.surface.isValid) return@execute
                    val ok = MapsHost.attach(context, pkg, h.surface, w, hgt, carDpi, log)
                    main.post {
                        live = ok
                        if (ok) postDelayed({ if (live) MapsHost.ensureRunning(context, pkg) }, 800)
                        else { removeAllViews(); addView(fallback(), LayoutParams(-1, -1)) }
                    }
                }
            }
            override fun surfaceDestroyed(h: SurfaceHolder) { live = false; WORKER.execute { MapsHost.detach(pkg) } }
        })
    }

    override fun onInterceptTouchEvent(e: MotionEvent) = live
    override fun onTouchEvent(e: MotionEvent): Boolean { if (live) MapsHost.touch(pkg, e); return live }

    companion object {
        private val WORKER = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "map-attach").apply { isDaemon = true } }
    }
}
