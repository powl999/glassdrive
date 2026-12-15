package app.glassdrive.car

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Picture test for the link measurements (Diagnose › Bildtest): a pad that changes colour on
 * every touch (the reaction the latency measurement waits for) and a long list to swipe through
 * (smoothness while scrolling). Deliberately plain: it measures the link, not the design.
 */
object TestPattern {
    fun create(ctx: Context): View {
        val dp = ctx.resources.displayMetrics.density
        val root = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setBackgroundColor(0xFF101418.toInt()) }
        root.addView(Pad(ctx), LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins((16 * dp).toInt(), (16 * dp).toInt(), (8 * dp).toInt(), (16 * dp).toInt()) })
        val list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        for (i in 1..80) list.addView(TextView(ctx).apply {
            text = "Zeile $i"
            textSize = 22f
            setTextColor(Color.WHITE)
            setPadding((20 * dp).toInt(), (14 * dp).toInt(), 0, (14 * dp).toInt())
            setBackgroundColor(if (i % 2 == 0) 0xFF1C232B.toInt() else 0xFF161C22.toInt())
        })
        root.addView(ScrollView(ctx).apply { addView(list) }, LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins((8 * dp).toInt(), (16 * dp).toInt(), (16 * dp).toInt(), (16 * dp).toInt()) })
        return root
    }

    private class Pad(ctx: Context) : View(ctx) {
        private val colors = intArrayOf(0xFF3B6FE0.toInt(), 0xFFE0563B.toInt(), 0xFF3BB273.toInt(), 0xFFB23BE0.toInt())
        private var idx = 0
        private var tx = -1f; private var ty = -1f
        private var touches = 0
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 22f * resources.displayMetrics.density }
        private val clock = object : Runnable { override fun run() { invalidate(); postDelayed(this, 1000) } }

        override fun onAttachedToWindow() { super.onAttachedToWindow(); post(clock) }
        override fun onDetachedFromWindow() { removeCallbacks(clock); super.onDetachedFromWindow() }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_DOWN) { idx = (idx + 1) % colors.size; touches++ }
            tx = e.x; ty = e.y
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) { tx = -1f }
            invalidate()
            return true
        }

        override fun onDraw(c: Canvas) {
            c.drawColor(colors[idx])
            if (tx >= 0) c.drawCircle(tx, ty, 28f * resources.displayMetrics.density, dot)
            val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date())
            c.drawText("Bildtest  $t  ·  Berührungen: $touches", 24f, 48f * resources.displayMetrics.density, text)
        }
    }
}
