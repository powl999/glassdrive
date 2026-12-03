package app.glassdrive.car

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** Liquid-glass design tokens and small view helpers for the car screen. */
object Glass {
    const val TEXT = 0xF2FFFFFF.toInt()
    const val TEXT_DIM = 0xB8FFFFFF.toInt()
    const val STROKE = 0x4DFFFFFF
    const val BLUE = 0xFF5AC8FA.toInt()
    const val PINK = 0xFFFF6B9A.toInt()
    const val GREEN = 0xFF4CD964.toInt()
    const val YELLOW = 0xFFFFCC00.toInt()
    const val ORANGE = 0xFFFF9500.toInt()
    const val RED = 0xFFFF453A.toInt()
    const val GREY = 0xFFB0B8C8.toInt()

    fun Context.dp(v: Number): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    /** Frosted panel: light top-to-bottom sheen, hairline rim. */
    fun panel(ctx: Context, radius: Int = 26, strong: Boolean = false, tint: Int = Color.WHITE) =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(
            withAlpha(tint, if (strong) 0x55 else 0x2E), withAlpha(tint, if (strong) 0x30 else 0x10))).apply {
            cornerRadius = ctx.dp(radius).toFloat()
            setStroke(ctx.dp(1).coerceAtLeast(1), STROKE)
        }

    /** Dense smoked glass for overlays (banner, voice sheet) so content below does not show through. */
    fun overlay(ctx: Context, radius: Int = 28) =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xF0303A66.toInt(), 0xF01A1E3A.toInt())).apply {
            cornerRadius = ctx.dp(radius).toFloat()
            setStroke(ctx.dp(1).coerceAtLeast(1), 0x66FFFFFF)
        }

    fun withAlpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a shl 24)

    /** Deep colour field with soft light blobs; the glass reads against it. */
    fun backdrop(ctx: Context): View = FrameLayout(ctx).apply {
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF0B1026.toInt(), 0xFF1B1446.toInt(), 0xFF07202E.toInt()))
        listOf(Triple(0xAA3A5BFF.toInt(), Gravity.TOP or Gravity.START, 700),
            Triple(0x88FF3D8B.toInt(), Gravity.BOTTOM or Gravity.END, 640),
            Triple(0x6622D3C5, Gravity.BOTTOM or Gravity.START, 420)).forEach { (c, g, r) ->
            addView(View(ctx).apply {
                background = GradientDrawable().apply {
                    gradientType = GradientDrawable.RADIAL_GRADIENT
                    colors = intArrayOf(c, Color.TRANSPARENT)
                    gradientRadius = ctx.dp(r).toFloat()
                }
            }, FrameLayout.LayoutParams(-1, -1, g))
        }
    }

    fun text(ctx: Context, s: CharSequence = "", size: Float = 18f, color: Int = TEXT, bold: Boolean = false, light: Boolean = false) =
        TextView(ctx).apply {
            text = s; textSize = size; setTextColor(color)
            typeface = when { bold -> Typeface.create("sans-serif-medium", Typeface.NORMAL); light -> Typeface.create("sans-serif-light", Typeface.NORMAL); else -> Typeface.DEFAULT }
            includeFontPadding = false
        }

    fun glyph(ctx: Context, g: String, size: Float, tint: Int) = text(ctx, g, size, tint).apply {
        gravity = Gravity.CENTER
        setShadowLayer(ctx.dp(14).toFloat(), 0f, 0f, tint)
    }

    /** Tinted vector icon with a soft glow of its own colour behind it. */
    class Icon(ctx: Context, res: Int, val sizeDp: Number, tint: Int) : FrameLayout(ctx) {
        private val glow = android.widget.ImageView(ctx)
        private val sharp = android.widget.ImageView(ctx)
        init {
            val s = ctx.dp(sizeDp)
            glow.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(s / 5f, s / 5f, android.graphics.Shader.TileMode.DECAL))
            glow.alpha = 0.75f
            listOf(glow, sharp).forEach { addView(it, LayoutParams(s, s, Gravity.CENTER)) }
            set(res, tint)
        }
        fun set(res: Int, tint: Int = this.tint) {
            this.tint = tint
            listOf(glow, sharp).forEach { it.setImageResource(res); it.imageTintList = android.content.res.ColorStateList.valueOf(tint) }
        }
        var tint: Int = tint
            private set
    }

    fun icon(ctx: Context, res: Int, size: Number, tint: Int) = Icon(ctx, res, size, tint)

    /** Press feedback: brighter glass, slight shrink; [onClick] on release. */
    fun pressable(v: View, radius: Int = 26, strong: Boolean = false, onClick: () -> Unit) {
        val ctx = v.context
        // car touch target: at least 56 dp (Android Auto asks for 48+; gloves, bumps)
        v.minimumWidth = ctx.dp(56); v.minimumHeight = ctx.dp(56)
        (v as? TextView)?.let { it.minWidth = ctx.dp(56); it.minHeight = ctx.dp(56); if (it.gravity == Gravity.TOP or Gravity.START) it.gravity = Gravity.CENTER }
        v.background = panel(ctx, radius, strong)
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { view.background = panel(ctx, radius, true); view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(80).start() }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.background = panel(ctx, radius, strong)
                    view.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                    if (e.actionMasked == MotionEvent.ACTION_UP && e.x in 0f..view.width.toFloat() && e.y in 0f..view.height.toFloat()) onClick()
                }
            }
            true
        }
    }

    fun vbox(ctx: Context, gravity: Int = Gravity.NO_GRAVITY) = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; this.gravity = gravity }
    fun hbox(ctx: Context, gravity: Int = Gravity.CENTER_VERTICAL) = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; this.gravity = gravity }
    fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
    const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
}
