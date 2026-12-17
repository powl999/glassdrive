package app.glassdrive.car

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import app.glassdrive.GdApp
import app.glassdrive.core.notify.NotifyRules
import app.glassdrive.core.notify.NotifyRules.Shown
import app.glassdrive.notify.NotifyHub
import app.glassdrive.ui.AppIcon
import app.glassdrive.ui.Theme
import app.glassdrive.ui.dp
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs

/** What the car may show of a message right now (per-app level, driving, explicit setting). */
fun shownFor(ctx: Context, m: NotifyHub.Msg): Shown {
    val s = GdApp.of(ctx).settings
    return NotifyRules.shown(s.notifyLevel(m.pkg), CarState.driving, s.textWhileDriving)
}

/** Headline of a message: the app only, or the sender / conversation. */
fun headline(m: NotifyHub.Msg, shown: Shown) = if (shown == Shown.APP) m.app else m.title

/** Second line: text if allowed, otherwise a neutral note. */
fun preview(m: NotifyHub.Msg, shown: Shown): String = when {
    shown == Shown.FULL && m.text != null -> (m.sender?.let { "$it: " } ?: "") + m.text
    shown == Shown.APP -> "Neue Nachricht"
    // Snapchat: Snap or Chat, without the text
    NotifyRules.kind(m.pkg, m.text) != null -> NotifyRules.kind(m.pkg, m.text)!! + (m.sender?.let { " von $it" } ?: "")
    m.lines.size > 1 -> "${m.lines.size} Nachrichten" + (m.sender?.let { " · $it" } ?: "")
    else -> m.sender?.let { "Nachricht von $it" } ?: "Neue Nachricht"
}

fun age(ctx: Context, time: Long): String =
    NotifyRules.age(System.currentTimeMillis(), time) { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it)) }

/** Picture of a message: the person (round) where the sender may be shown, else the app icon. */
@SuppressLint("ViewConstructor")
class MsgAvatar(ctx: Context, private val sizeDp: Int) : FrameLayout(ctx) {
    private val icon = AppIcon(ctx, sizeDp)
    private val person = Round(ctx)

    init {
        addView(icon, LayoutParams(-1, -1)); addView(person, LayoutParams(-1, -1))
    }

    fun set(m: NotifyHub.Msg, shown: Shown) {
        val face = m.avatar.takeIf { shown != Shown.APP }
        person.bitmap = face
        person.visibility = if (face != null) VISIBLE else GONE
        icon.visibility = if (face != null) GONE else VISIBLE
        icon.set(m.appIcon?.let { AppIcon.Source.App(it) } ?: AppIcon.Source.Letter(m.app))
    }

    override fun onMeasure(w: Int, h: Int) {
        val s = context.dp(sizeDp)
        super.onMeasure(MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY))
    }

    private class Round(ctx: Context) : View(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        var bitmap: Bitmap? = null
            set(v) { field = v; paint.shader = v?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }; invalidate() }

        override fun onDraw(c: Canvas) {
            val b = bitmap ?: return
            val s = minOf(width, height).toFloat()
            val scale = s / minOf(b.width, b.height)
            paint.shader?.setLocalMatrix(Matrix().apply { setScale(scale, scale); postTranslate((s - b.width * scale) / 2, (s - b.height * scale) / 2) })
            c.drawCircle(s / 2, s / 2, s / 2, paint)
            rim.strokeWidth = resources.displayMetrics.density
            rim.color = Theme.palette(context).rimTop
            c.drawCircle(s / 2, s / 2, s / 2 - rim.strokeWidth / 2, rim)
        }
    }
}

/** Lays children out in rows and wraps (quick replies). */
class FlowLayout(ctx: Context, private val gapDp: Int = 8) : ViewGroup(ctx) {
    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val maxW = MeasureSpec.getSize(wSpec) - paddingLeft - paddingRight
        val gap = context.dp(gapDp)
        var x = 0; var y = 0; var rowH = 0
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            if (v.visibility == GONE) continue
            v.measure(MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            if (x > 0 && x + v.measuredWidth > maxW) { x = 0; y += rowH + gap; rowH = 0 }
            x += v.measuredWidth + gap
            rowH = maxOf(rowH, v.measuredHeight)
        }
        setMeasuredDimension(MeasureSpec.getSize(wSpec), y + rowH + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val maxW = r - l - paddingLeft - paddingRight
        val gap = context.dp(gapDp)
        var x = 0; var y = 0; var rowH = 0
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            if (v.visibility == GONE) continue
            if (x > 0 && x + v.measuredWidth > maxW) { x = 0; y += rowH + gap; rowH = 0 }
            v.layout(paddingLeft + x, paddingTop + y, paddingLeft + x + v.measuredWidth, paddingTop + y + v.measuredHeight)
            x += v.measuredWidth + gap
            rowH = maxOf(rowH, v.measuredHeight)
        }
    }
}

/**
 * Wraps a view so it can be swiped away sideways (or up, for banners). Taps still reach the child;
 * a vertical drag in a list still scrolls the list.
 */
class SwipeAway(ctx: Context, private val up: Boolean = false, private val onGone: () -> Unit) : FrameLayout(ctx) {
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop * 1.5f
    private var downX = 0f; private var downY = 0f
    private var dragging = false
    private var vertical = false

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; dragging = false }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - downX; val dy = e.rawY - downY
                if (abs(dx) > slop && abs(dx) > abs(dy)) { dragging = true; vertical = false }
                else if (up && dy < -slop && abs(dy) > abs(dx)) { dragging = true; vertical = true }
                if (dragging) { parent?.requestDisallowInterceptTouchEvent(true); child()?.isPressed = false; cancelChild(e) }
            }
        }
        return dragging
    }

    private fun cancelChild(e: MotionEvent) {
        val c = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }
        child()?.dispatchTouchEvent(c); c.recycle()
    }

    private fun child(): View? = if (childCount > 0) getChildAt(0) else null

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val v = child() ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> return true
            MotionEvent.ACTION_MOVE -> if (dragging) {
                if (vertical) v.translationY = (e.rawY - downY).coerceAtMost(0f)
                else { v.translationX = e.rawX - downX; v.alpha = 1f - (abs(v.translationX) / width).coerceIn(0f, 0.7f) }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                val far = if (vertical) -v.translationY > height * 0.3f else abs(v.translationX) > width * 0.3f
                if (far && e.actionMasked == MotionEvent.ACTION_UP) dismiss(v)
                else v.animate().translationX(0f).translationY(0f).alpha(1f).setDuration(160).start()
            }
        }
        return true
    }

    fun dismiss(v: View = child() ?: this) {
        val a = v.animate().alpha(0f).setDuration(180)
        if (vertical || (up && v.translationX == 0f)) a.translationY(-height.toFloat()) else a.translationX(if (v.translationX < 0) -width.toFloat() else width.toFloat())
        a.withEndAction { onGone() }.start()
    }
}
