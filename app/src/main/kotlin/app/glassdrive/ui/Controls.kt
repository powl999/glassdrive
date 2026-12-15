package app.glassdrive.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import app.glassdrive.core.design.Tokens
import kotlin.math.max
import kotlin.math.min

/**
 * Playback progress as a slim line. Between position updates it extrapolates by itself and only
 * redraws when the line moved by half a pixel: smooth on screen, but no needless frames for the
 * encoder (a 3-minute song moves an 800 px line about 4 times a second).
 */
@SuppressLint("ViewConstructor")
class ProgressLine(ctx: Context, private val heightDp: Int = 6) : View(ctx) {
    private var posMs = 0L
    private var durMs = 0L
    private var at = 0L
    private var speed = 0f
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    var onSeek: ((Long) -> Unit)? = null

    init { minimumHeight = ctx.dp(Tokens.Touch.MIN) }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(View.getDefaultSize(suggestedMinimumWidth, w), minimumHeight)

    fun set(positionMs: Long, durationMs: Long, playing: Boolean, speed: Float = 1f) {
        posMs = positionMs; durMs = durationMs; at = SystemClock.elapsedRealtime(); this.speed = if (playing) speed else 0f
        invalidate()
    }

    fun current(): Long = if (durMs <= 0) 0 else min(durMs, max(0L, posMs + ((SystemClock.elapsedRealtime() - at) * speed).toLong()))

    override fun onDraw(c: Canvas) {
        val p = Theme.palette(context)
        val h = context.dpf(heightDp)
        val y = height / 2f
        val l = h / 2; val r = width - h / 2
        track.strokeWidth = h; fill.strokeWidth = h
        track.color = if (Theme.dark(context)) 0x33FFFFFF else 0x260D1424
        fill.color = p.textPrimary
        c.drawLine(l, y, r, y, track)
        if (durMs > 0) {
            val f = current().toFloat() / durMs
            c.drawLine(l, y, l + (r - l) * f, y, fill)
            if (speed > 0f && f < 1f) {
                val msPerHalfPx = durMs / ((r - l) * 2f) / speed
                postInvalidateDelayed(msPerHalfPx.toLong().coerceIn(33L, 1_000L))
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val cb = onSeek ?: return false
        if (durMs <= 0) return false
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            val f = ((e.x - paddingLeft) / width).coerceIn(0f, 1f)
            cb((durMs * f).toLong())
        }
        return true
    }
}

/** Horizontal slider (volume). Value 0..1, reported while dragging. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class Slider(ctx: Context, value: Float, private val onChange: (Float) -> Unit) : View(ctx) {
    var value = value.coerceIn(0f, 1f); private set
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG)
    private var dragging = false

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(View.getDefaultSize(suggestedMinimumWidth, w), minimumHeight)

    init {
        minimumHeight = ctx.dp(Tokens.Touch.MIN)
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { dragging = true; v.parent?.requestDisallowInterceptTouchEvent(true); move(e.x) }
                MotionEvent.ACTION_MOVE -> move(e.x)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { dragging = false; invalidate() }
            }
            true
        }
    }

    fun set(v: Float) { if (!dragging) { value = v.coerceIn(0f, 1f); invalidate() } }

    private fun move(x: Float) {
        val k = knobR()
        value = ((x - k) / (width - 2 * k)).coerceIn(0f, 1f)
        onChange(value)
        invalidate()
    }

    private fun knobR() = context.dpf(if (dragging) 15 else 13)

    override fun onDraw(c: Canvas) {
        val p = Theme.palette(context)
        val k = knobR(); val y = height / 2f
        val h = context.dpf(8)
        track.strokeWidth = h; fill.strokeWidth = h
        track.color = if (Theme.dark(context)) 0x33FFFFFF else 0x260D1424
        fill.color = p.accent
        val l = k; val r = width - k
        c.drawLine(l, y, r, y, track)
        val x = l + (r - l) * value
        c.drawLine(l, y, x, y, fill)
        knob.color = 0xFFFFFFFF.toInt()
        knob.setShadowLayer(context.dpf(3), 0f, context.dpf(1), 0x40000000)
        c.drawCircle(x, y, k, knob)
    }
}
