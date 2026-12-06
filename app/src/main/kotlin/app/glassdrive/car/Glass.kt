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
    const val TEXT_DIM = 0x99FFFFFF.toInt()
    const val BLUE = 0xFF5AC8FA.toInt()
    const val PINK = 0xFFFF6B9A.toInt()
    const val GREEN = 0xFF4CD964.toInt()
    const val YELLOW = 0xFFFFCC00.toInt()
    const val ORANGE = 0xFFFF9500.toInt()
    const val RED = 0xFFFF453A.toInt()

    fun Context.dp(v: Number): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    /** Frosted liquid-glass card with a bright top-lit rim; [tint] colours it (art placeholders). */
    fun panel(ctx: Context, radius: Int = 26, strong: Boolean = false, tint: Int = Color.WHITE) = (
        if (tint != Color.WHITE) GradientDrawable().apply { setColor(withAlpha(tint, if (strong) 0x72 else 0x40)) }
        else GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            if (strong) intArrayOf(0xA6544A90.toInt(), 0x7A2A234A.toInt(), 0x5C17132F.toInt())
            else intArrayOf(0x72423A72.toInt(), 0x52211B42.toInt(), 0x3A120F28.toInt())
        )
    ).apply {
        cornerRadius = ctx.dp(radius).toFloat()
        setStroke(ctx.dp(1).coerceAtLeast(1), if (strong) 0xA8FFFFFF.toInt() else 0x66FFFFFF)
    }

    /** Dense smoked glass for overlays (banner, voice sheet) so content below does not show through. */
    fun overlay(ctx: Context, radius: Int = 28) =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xF24A3D78.toInt(), 0xF21A1334.toInt())).apply {
            cornerRadius = ctx.dp(radius).toFloat()
            setStroke(ctx.dp(1).coerceAtLeast(1), 0x80FFFFFF.toInt())
        }

    fun withAlpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a shl 24)

    /** Deep purple liquid-glass gradient backdrop so frosted panels shine through. */
    fun backdrop(ctx: Context): View = FrameLayout(ctx).apply {
        addView(View(ctx).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF5A2FA0.toInt(), 0xFF2A1658.toInt(), 0xFF090713.toInt()))
        }, FrameLayout.LayoutParams(-1, -1))
        addView(View(ctx).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x664A8DFF.toInt(), 0x11000000, 0x00000000))
        }, FrameLayout.LayoutParams(-1, -1))
        addView(View(ctx).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = ctx.dp(460).toFloat()
                colors = intArrayOf(0x70D06CFF.toInt(), 0x18A06CFF.toInt(), 0x00000000)
            }
        }, FrameLayout.LayoutParams(ctx.dp(760), ctx.dp(760), Gravity.TOP or Gravity.END).apply { topMargin = -ctx.dp(200); marginEnd = -ctx.dp(140) })
        addView(View(ctx).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = ctx.dp(380).toFloat()
                colors = intArrayOf(0x5A5A8CFF.toInt(), 0x145A8CFF.toInt(), 0x00000000)
            }
        }, FrameLayout.LayoutParams(ctx.dp(660), ctx.dp(660), Gravity.BOTTOM or Gravity.START).apply { bottomMargin = -ctx.dp(180); marginStart = -ctx.dp(140) })
        addView(View(ctx).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = ctx.dp(220).toFloat()
                colors = intArrayOf(0x22FFFFFF.toInt(), 0x00FFFFFF)
            }
        }, FrameLayout.LayoutParams(ctx.dp(420), ctx.dp(220), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = -ctx.dp(70) })
    }

    fun text(ctx: Context, s: CharSequence = "", size: Float = 18f, color: Int = TEXT, bold: Boolean = false, light: Boolean = false) =
        TextView(ctx).apply {
            text = s; textSize = size; setTextColor(color)
            typeface = when { bold -> Typeface.create("sans-serif-medium", Typeface.NORMAL); light -> Typeface.create("sans-serif-light", Typeface.NORMAL); else -> Typeface.DEFAULT }
            includeFontPadding = false
        }

    /** Tinted vector icon. */
    class Icon(ctx: Context, res: Int, val sizeDp: Number, tint: Int) : FrameLayout(ctx) {
        private val img = android.widget.ImageView(ctx)
        init {
            val s = ctx.dp(sizeDp)
            addView(img, LayoutParams(s, s, Gravity.CENTER))
            set(res, tint)
        }
        fun set(res: Int, tint: Int = this.tint) {
            this.tint = tint
            img.setImageResource(res); img.imageTintList = android.content.res.ColorStateList.valueOf(tint)
        }
        var tint: Int = tint
            private set
    }

    /** Vector glyph on Droplet's liquid-glass squircle (plain dark circle without the icon pack). */
    fun glassIcon(ctx: Context, res: Int, sizeDp: Int, tint: Int = TEXT): View = FrameLayout(ctx).apply {
        background = IconPack.drawable(ctx, "glass_back") ?: GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF2A2F3A.toInt()) }
        foreground = IconPack.drawable(ctx, "glass_upon")
        addView(Icon(ctx, res, sizeDp * 0.46f, tint), FrameLayout.LayoutParams(-1, -1))
    }

    /** App icon in Droplet's liquid-glass style: bundled Droplet PNG or stock icon inside the glass squircle. */
    fun appGlassIcon(ctx: Context, pkg: String, sizeDp: Int): View = if (IconPack.hasPackIcon(ctx, pkg)) {
        android.widget.ImageView(ctx).apply {
            setImageDrawable(IconPack.app(ctx, pkg))
            scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            elevation = ctx.dp(6).toFloat()
        }
    } else FrameLayout(ctx).apply {
        background = IconPack.drawable(ctx, "glass_back") ?: panel(ctx, sizeDp / 3, strong = true)
        foreground = IconPack.drawable(ctx, "glass_upon")
        val s = ctx.dp(sizeDp * 0.62f)
        addView(android.widget.ImageView(ctx).apply {
            setImageDrawable(IconPack.app(ctx, pkg))
            scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) = o.setOval(0, 0, v.width, v.height)
            }
        }, FrameLayout.LayoutParams(s, s, Gravity.CENTER))
        elevation = ctx.dp(6).toFloat()
    }

    fun icon(ctx: Context, res: Int, size: Number, tint: Int) = Icon(ctx, res, size, tint)

    /** Press feedback: brighter glass, slight shrink; [onClick] on release. */
    fun pressable(v: View, radius: Int = 26, strong: Boolean = false, bare: Boolean = false, onClick: () -> Unit) {
        val ctx = v.context
        // build the two states once, not on every touch (these views are tapped and scrolled a lot)
        val restDrawable = if (bare) null else panel(ctx, radius, strong)
        val pressedDrawable = panel(ctx, radius, true)
        v.background = restDrawable
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { view.background = pressedDrawable; view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(80).start() }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.background = restDrawable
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
