package app.glassdrive.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.glassdrive.core.design.Tokens
import app.glassdrive.core.design.Tokens.TextStyle

/** Text in one of the token styles. */
@SuppressLint("ViewConstructor")
open class Label(ctx: Context, style: TextStyle = Tokens.Type.BODY, var role: Role = Role.PRIMARY) : TextView(ctx) {
    enum class Role { PRIMARY, SECONDARY, TERTIARY, ON_ACCENT, ACCENT }

    init { apply(style) }

    fun apply(style: TextStyle): Label {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, style.sizeSp)
        typeface = Theme.font(context, style.weight, display = style === Tokens.Type.DISPLAY)
        letterSpacing = style.trackingEm
        setLineHeight((style.sizeSp * style.lineHeight * resources.displayMetrics.scaledDensity).toInt())
        fontFeatureSettings = if (style.tabular) "tnum" else null
        includeFontPadding = false
        recolor()
        return this
    }

    fun recolor() {
        val p = Theme.palette(context)
        setTextColor(when (role) {
            Role.PRIMARY -> p.textPrimary; Role.SECONDARY -> p.textSecondary; Role.TERTIARY -> p.textTertiary
            Role.ON_ACCENT -> p.textOnAccent; Role.ACCENT -> p.accent
        })
    }

    fun oneLine(): Label { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; return this }
}

/** One of the gd_* vector icons, tinted by role. */
@SuppressLint("ViewConstructor")
class Icon(ctx: Context, res: Int, sizeDp: Int = Tokens.IconSize.M, role: Label.Role = Label.Role.PRIMARY) : ImageView(ctx) {
    init {
        setImageResource(res)
        layoutParams = ViewGroup.LayoutParams(ctx.dp(sizeDp), ctx.dp(sizeDp))
        scaleType = ScaleType.FIT_CENTER
        tint(role)
    }

    fun tint(role: Label.Role) {
        val p = Theme.palette(context)
        imageTintList = ColorStateList.valueOf(when (role) {
            Label.Role.PRIMARY -> p.textPrimary; Label.Role.SECONDARY -> p.textSecondary; Label.Role.TERTIARY -> p.textTertiary
            Label.Role.ON_ACCENT -> p.textOnAccent; Label.Role.ACCENT -> p.accent
        })
    }
}

/** A glass panel that holds other views. */
@SuppressLint("ViewConstructor")
open class GlassPanel(ctx: Context, radiusDp: Int = Tokens.Radius.L, tone: GlassDrawable.Tone = GlassDrawable.Tone.NORMAL, elevated: Boolean = true) : FrameLayout(ctx) {
    val glass = GlassDrawable(ctx.dpf(radiusDp), ctx.resources.displayMetrics.density, tone, Theme.isCar(ctx))
    init { glassShape(glass, elevated) }
}

/**
 * Button: icon and/or label on glass. Styles: PRIMARY (accent), SECONDARY (glass), QUIET
 * (no fill until pressed). Height is at least the touch minimum.
 */
@SuppressLint("ViewConstructor")
class GlassButton(
    ctx: Context, icon: Int? = null, label: String? = null, style: Style = Style.SECONDARY,
    heightDp: Int = Tokens.Touch.MIN, onClick: () -> Unit,
) : LinearLayout(ctx) {
    enum class Style { PRIMARY, SECONDARY, QUIET }

    val glass = GlassDrawable(ctx.dpf(Tokens.Radius.PILL), ctx.resources.displayMetrics.density,
        when (style) { Style.PRIMARY -> GlassDrawable.Tone.ACCENT; Style.SECONDARY -> GlassDrawable.Tone.NORMAL; Style.QUIET -> GlassDrawable.Tone.CLEAR }, Theme.isCar(ctx))
    var iconView: Icon? = null; private set
    var labelView: Label? = null; private set

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
        minimumHeight = ctx.dp(heightDp)
        minimumWidth = ctx.dp(heightDp)
        val pad = if (label == null) 0 else ctx.dp(Tokens.Space.L)
        setPadding(pad, 0, pad, 0)
        glassShape(glass, style != Style.QUIET)
        val role = if (style == Style.PRIMARY) Label.Role.ON_ACCENT else Label.Role.PRIMARY
        if (icon != null) iconView = Icon(ctx, icon, if (heightDp >= Tokens.Touch.HERO) Tokens.IconSize.L else Tokens.IconSize.M, role).also { addView(it) }
        if (label != null) labelView = Label(ctx, Tokens.Type.LABEL, role).oneLine().also {
            it.text = label
            addView(it, LayoutParams(-2, -2).apply { if (icon != null) leftMargin = ctx.dp(Tokens.Space.S) })
        }
        pressable(glass, onClick = onClick)
        contentDescription = label
    }

    fun setIcon(res: Int) {
        val wasApp = appIcon; appIcon = false
        iconView?.setImageResource(res)
        if (wasApp) iconView?.let { v ->
            v.tint(if (glass.selected) Label.Role.ACCENT else Label.Role.PRIMARY)
            v.layoutParams = v.layoutParams?.apply { val px = context.dp(Tokens.IconSize.M); width = px; height = px }
        }
    }
    /** Shows another app's own icon (untinted), e.g. the playing music app in the rail. */
    fun setAppIcon(d: android.graphics.drawable.Drawable) {
        appIcon = true
        iconView?.let { v ->
            v.imageTintList = null
            // own copy: the same app icon object is drawn in the grid and the media card too, and a shared
            // drawable takes the bounds of whichever view drew it last (Spotify showed only a green sliver)
            v.setImageDrawable(d.constantState?.newDrawable(v.resources)?.mutate() ?: d)
            // app icons are pictures, not line icons: show them big like AA does
            v.layoutParams = v.layoutParams?.apply { val px = context.dp(Tokens.IconSize.XL); width = px; height = px }
        }
    }
    private var appIcon = false
    var selectedState: Boolean
        get() = glass.selected
        set(v) { glass.selected = v; if (!appIcon) iconView?.tint(if (v) Label.Role.ACCENT else Label.Role.PRIMARY) }
}

/** Round icon button (player controls, rail). */
fun roundButton(ctx: Context, icon: Int, sizeDp: Int = Tokens.Touch.MIN, style: GlassButton.Style = GlassButton.Style.SECONDARY, onClick: () -> Unit) =
    GlassButton(ctx, icon, null, style, sizeDp, onClick).also { it.layoutParams = LinearLayout.LayoutParams(ctx.dp(sizeDp), ctx.dp(sizeDp)) }

/** List row: leading icon, title + subtitle, optional trailing view. At least Touch.MIN high. */
@SuppressLint("ViewConstructor")
class ListRow(ctx: Context, icon: Int?, title: String, subtitle: String? = null, trailing: View? = null, onClick: (() -> Unit)? = null) : LinearLayout(ctx) {
    val glass = GlassDrawable(ctx.dpf(Tokens.Radius.M), ctx.resources.displayMetrics.density, GlassDrawable.Tone.CLEAR, Theme.isCar(ctx))
    val titleView: Label
    val subtitleView: Label?

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = ctx.dp(Tokens.Touch.MIN)
        setPadding(ctx.dp(Tokens.Space.M), ctx.dp(Tokens.Space.XS), ctx.dp(Tokens.Space.M), ctx.dp(Tokens.Space.XS))
        background = glass
        if (icon != null) addView(Icon(ctx, icon, Tokens.IconSize.M, Label.Role.SECONDARY), LayoutParams(ctx.dp(Tokens.IconSize.M), ctx.dp(Tokens.IconSize.M)).apply { rightMargin = ctx.dp(Tokens.Space.M) })
        val texts = LinearLayout(ctx).apply { orientation = VERTICAL }
        titleView = Label(ctx, Tokens.Type.BODY).oneLine().also { it.text = title; texts.addView(it) }
        subtitleView = subtitle?.let { s -> Label(ctx, Tokens.Type.CAPTION, Label.Role.SECONDARY).oneLine().also { it.text = s; texts.addView(it) } }
        addView(texts, LayoutParams(0, -2, 1f))
        if (trailing != null) addView(trailing, LayoutParams(-2, -2).apply { leftMargin = ctx.dp(Tokens.Space.S) })
        if (onClick != null) pressable(glass) { onClick() }
    }
}

/** Small pill: letter filter, quick reply, status. Touch height stays at the minimum. */
@SuppressLint("ViewConstructor")
class Chip(ctx: Context, text: String, icon: Int? = null, onClick: (() -> Unit)? = null) : LinearLayout(ctx) {
    val glass = GlassDrawable(ctx.dpf(Tokens.Radius.PILL), ctx.resources.displayMetrics.density, car = Theme.isCar(ctx))
    val label: Label

    init {
        orientation = HORIZONTAL; gravity = Gravity.CENTER
        minimumHeight = ctx.dp(Tokens.Touch.MIN); minimumWidth = ctx.dp(Tokens.Touch.MIN)
        setPadding(ctx.dp(Tokens.Space.M), 0, ctx.dp(Tokens.Space.M), 0)
        glassShape(glass, elevated = false)
        if (icon != null) addView(Icon(ctx, icon, Tokens.IconSize.S), LayoutParams(ctx.dp(Tokens.IconSize.S), ctx.dp(Tokens.IconSize.S)).apply { rightMargin = ctx.dp(Tokens.Space.XS) })
        label = Label(ctx, Tokens.Type.LABEL).oneLine().also { it.text = text; addView(it) }
        if (onClick != null) pressable(glass, onClick = onClick)
    }

    var selectedState: Boolean
        get() = glass.tone == GlassDrawable.Tone.ACCENT
        set(v) {
            glass.tone = if (v) GlassDrawable.Tone.ACCENT else GlassDrawable.Tone.NORMAL
            glass.invalidateSelf()
            label.role = if (v) Label.Role.ON_ACCENT else Label.Role.PRIMARY; label.recolor()
            (getChildAt(0) as? Icon)?.tint(label.role)
        }
}

/** Count badge (unread messages). */
@SuppressLint("ViewConstructor")
class Badge(ctx: Context) : Label(ctx, Tokens.Type.MICRO, Role.ON_ACCENT) {
    init {
        gravity = Gravity.CENTER
        minWidth = ctx.dp(Tokens.IconSize.S); minHeight = ctx.dp(Tokens.IconSize.S)
        setPadding(ctx.dp(Tokens.Space.XS), 0, ctx.dp(Tokens.Space.XS), 0)
        background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = ctx.dpf(Tokens.Radius.XS.toFloat() / 2); setColor(Theme.palette(ctx).accent) }
    }
    fun count(n: Int) { text = if (n > 99) "99+" else "$n"; visibility = if (n > 0) VISIBLE else GONE }
}

/** Empty or error state: big icon, one line title, one line hint, optional action. */
fun emptyState(ctx: Context, icon: Int, title: String, hint: String?, action: Pair<String, () -> Unit>? = null): LinearLayout =
    LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        addView(Icon(ctx, icon, Tokens.IconSize.XL, Label.Role.TERTIARY), LinearLayout.LayoutParams(ctx.dp(Tokens.IconSize.XL), ctx.dp(Tokens.IconSize.XL)).apply { bottomMargin = ctx.dp(Tokens.Space.M) })
        addView(Label(ctx, Tokens.Type.HEADLINE).apply { text = title; gravity = Gravity.CENTER })
        if (hint != null) addView(Label(ctx, Tokens.Type.CAPTION, Label.Role.SECONDARY).apply { text = hint; gravity = Gravity.CENTER; maxWidth = ctx.dp(420) },
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = ctx.dp(Tokens.Space.XS) })
        if (action != null) addView(GlassButton(ctx, null, action.first, GlassButton.Style.PRIMARY) { action.second() },
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = ctx.dp(Tokens.Space.L) })
    }

/** On/off switch drawn as a glass pill with a knob. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class Toggle(ctx: Context, on: Boolean, private val onChange: (Boolean) -> Unit) : View(ctx) {
    var on = on; private set
    private var pos = if (on) 1f else 0f
    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(context.dp(Tokens.IconSize.XL), context.dp(Tokens.Touch.MIN))

    init {
        setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_UP) set(!this.on, true); true }
    }

    fun set(v: Boolean, user: Boolean = false) {
        if (v == on) return
        on = v
        animate().setDuration(0).start()
        val from = pos
        android.animation.ValueAnimator.ofFloat(from, if (v) 1f else 0f).apply {
            duration = Tokens.Motion.NORMAL; interpolator = Theme.interpolator(Tokens.Motion.STANDARD)
            addUpdateListener { pos = it.animatedValue as Float; invalidate() }
        }.start()
        if (user) onChange(v)
    }

    override fun onDraw(c: Canvas) {
        val p = Theme.palette(context)
        val h = context.dpf(34); val w = context.dpf(60)
        val left = (width - w) / 2; val top = (height - h) / 2
        r.set(left, top, left + w, top + h)
        val off = if (Theme.dark(context)) 0x40FFFFFF else 0x2E0D1424  // visible on any glass and on solid surfaces
        track.color = GlassDrawable.blend(off, android.graphics.Color.argb((pos * 255).toInt(), android.graphics.Color.red(p.accent), android.graphics.Color.green(p.accent), android.graphics.Color.blue(p.accent)))
        c.drawRoundRect(r, h / 2, h / 2, track)
        knob.color = 0xFFFFFFFF.toInt()
        val kr = h / 2 - context.dpf(4)
        c.drawCircle(left + h / 2 + pos * (w - h), top + h / 2, kr, knob)
    }
}

/** Choice of a few options in one glass pill (e.g. effects: Aus / Reduziert / Voll). */
@SuppressLint("ViewConstructor")
class Segmented(ctx: Context, private val options: List<Pair<String, String>>, current: String, private val onChange: (String) -> Unit) : LinearLayout(ctx) {
    private val chips = ArrayList<Chip>()

    init {
        orientation = HORIZONTAL
        for ((key, label) in options) {
            val c = Chip(ctx, label) { select(key, true) }
            chips += c
            addView(c, LayoutParams(-2, -2).apply { rightMargin = ctx.dp(Tokens.Space.XS) })
        }
        select(current, false)
    }

    fun select(key: String, user: Boolean) {
        options.forEachIndexed { i, o -> chips[i].selectedState = o.first == key }
        if (user) onChange(key)
    }
}
