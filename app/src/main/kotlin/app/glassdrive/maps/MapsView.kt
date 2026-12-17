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

    /**
     * Maps' phone sheet (Explore / You / Contribute) is cropped below the edge, but only while it is
     * there: with a route preview or navigation the Start and End buttons sit at the bottom (Paul 17.12.:
     * "kann ich Maps-Navigation nicht mehr starten oder beenden"). Read through TypeService once a second;
     * without the service the crop stays on.
     */
    @Volatile private var sheet = true
    private val sheetPoll = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow) return
            val id = MapsHost.displayIdOf(pkg)
            if (id != null) WORKER_SCAN.execute {
                val a = TypeService.hasLabel(id, setOf("Explore", "Erkunden"))
                val b = if (a == true) TypeService.hasLabel(id, setOf("Contribute", "Beitragen")) else a
                val now = b ?: true
                main.post { if (now != sheet) { sheet = now; log("maps sheet ${if (now) "shown: crop" else "gone: full height"}"); requestLayout() } }
            }
            main.postDelayed(this, 1000)
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (pkg == MapsHost.MAPS) { main.removeCallbacks(sheetPoll); main.post(sheetPoll) } }
    override fun onDetachedFromWindow() { main.removeCallbacks(sheetPoll); super.onDetachedFromWindow() }

    init {
        addView(surfaceView, LayoutParams(-1, -1))
        surfaceView.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(h: SurfaceHolder) {}
            override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, hgt: Int) {
                if (w <= 0 || hgt <= 0) return
                val resized = w != lastW || hgt != lastH
                lastW = w; lastH = hgt
                log("map surface: $pkg ${w}x${hgt}${if (resized) " resize" else ""}")
                // one density for every app (150, smaller on short panes), nav apps a bit bigger; the same
                // scale everywhere instead of one per pane size (Paul 17.12.: "Skalierungen fixen")
                val carDpi = if (app.glassdrive.car.NavApps.isNav(context, pkg)) (if (w < 500) 160 else 170)
                    else minOf(150, hgt * 160 / 760).coerceAtLeast(120)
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

    /**
     * Google Maps without its driving mode (refused while the phone is locked, i.e. nearly always in
     * the car) shows the phone sheet (Explore / You / Contribute). The surface is laid out taller than
     * the pane so that sheet sits below the visible edge; touches keep their coordinates (top aligned).
     */
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l; val h = b - t
        val crop = if (pkg == MapsHost.MAPS && sheet) SHEET_DP * (if (w < 500) 160 else 170) / 160 else 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val ch = if (c === surfaceView) h + crop else h
            c.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY))
            c.layout(0, 0, w, ch)
        }
    }

    override fun onInterceptTouchEvent(e: MotionEvent) = live
    override fun onTouchEvent(e: MotionEvent): Boolean { if (live) MapsHost.touch(pkg, e); return live }

    companion object {
        private const val SHEET_DP = 128
        private val WORKER_SCAN = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "map-sheet").apply { isDaemon = true } }
        private val WORKER = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "map-attach").apply { isDaemon = true } }
    }
}
