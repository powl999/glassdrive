package app.glassdrive.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import app.glassdrive.core.design.Tokens

/**
 * One glass surface: translucent fill over the (pre-blurred) background, a light sheen in the
 * upper part, and a fine rim that is brighter at the top (light from above). Shadow comes from
 * the view's elevation (outline), only at effect level "full". With effects off: solid surface.
 */
class GlassDrawable(
    private val radiusPx: Float,
    private val density: Float,
    var tone: Tone = Tone.NORMAL,
    /** Car display (car look) or phone screen (phone look), see [Theme.isCar]. */
    private val car: Boolean = true,
) : Drawable() {
    /** FLOAT: a layer over content (banners), nearly opaque because no blurred wallpaper is behind it. */
    enum class Tone { NORMAL, STRONG, ACCENT, CLEAR, FLOAT }

    var pressed = false
        set(v) { if (field != v) { field = v; invalidateSelf() } }
    var selected = false
        set(v) { if (field != v) { field = v; invalidateSelf() } }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = android.graphics.Path()
    /** Draw a soft shadow outside the shape (full effects). The parent must not clip children. */
    var shadow = false
    private val r = RectF()
    private var shaderFor = Rect()
    private var shaderKey = ""

    override fun draw(c: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val p = Theme.palette(car); val g = Theme.glass(car)
        r.set(b); val rad = minOf(radiusPx, b.height() / 2f)
        if (shadow && g.shadow && tone != Tone.CLEAR) {
            // only outside the glass: a shadow seen through the translucent fill looks like a dirty inner box
            clip.reset(); clip.addRoundRect(r, rad, rad, android.graphics.Path.Direction.CW)
            c.save()
            c.clipOutPath(clip)
            shadowPaint.color = 0xFF000000.toInt()
            shadowPaint.setShadowLayer(density * g.elevationDp * 1.6f, 0f, density * g.elevationDp * 0.45f, p.shadow)
            c.drawRoundRect(r, rad, rad, shadowPaint)
            c.restore()
        }
        val base = when {
            tone == Tone.ACCENT -> p.accent
            tone == Tone.CLEAR -> Color.TRANSPARENT
            tone == Tone.FLOAT -> blend((p.surfaceSolid and 0x00FFFFFF) or (0xF2 shl 24), p.glassFillStrong)
            !g.backdrop -> if (tone == Tone.STRONG) blend(p.surfaceSolid, p.glassFillStrong) else p.surfaceSolid
            tone == Tone.STRONG -> p.glassFillStrong
            else -> p.glassFill
        }
        fill.color = if (pressed) (if (tone == Tone.ACCENT) darken(base) else blend(base, p.glassPressed)) else if (selected) blend(base, p.accentSoft) else base
        if (fill.color != Color.TRANSPARENT || pressed) c.drawRoundRect(r, rad, rad, fill)
        val key = "${b.width()}x${b.height()}:${p.name}:${g.name}:$tone"
        if (key != shaderKey) {
            shaderKey = key; shaderFor.set(b)
            sheen.shader = LinearGradient(0f, b.top.toFloat(), 0f, b.top + b.height() * 0.55f,
                if (tone == Tone.ACCENT) 0x33FFFFFF else p.sheen, 0x00FFFFFF, Shader.TileMode.CLAMP)
            rim.shader = LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(),
                if (tone == Tone.ACCENT) 0x66FFFFFF else p.rimTop, if (tone == Tone.ACCENT) 0x1AFFFFFF else p.rimBottom, Shader.TileMode.CLAMP)
            rim.strokeWidth = density * 1f
        }
        if (g.sheen && tone != Tone.CLEAR) c.drawRoundRect(r, rad, rad, sheen)
        if (g.rim && tone != Tone.CLEAR) {
            val h = rim.strokeWidth / 2
            r.inset(h, h)
            c.drawRoundRect(r, rad - h, rad - h, rim)
        }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT

    override fun getOutline(outline: Outline) { outline.setRoundRect(bounds, minOf(radiusPx, bounds.height() / 2f)) }

    companion object {
        /** Source-over of [top] on [bottom]. */
        fun blend(bottom: Int, top: Int): Int {
            val a = Color.alpha(top) / 255f
            val ab = Color.alpha(bottom) / 255f
            val oa = a + ab * (1 - a)
            if (oa <= 0f) return Color.TRANSPARENT
            fun ch(t: Int, bo: Int) = ((t * a + bo * ab * (1 - a)) / oa).toInt().coerceIn(0, 255)
            return Color.argb((oa * 255).toInt(), ch(Color.red(top), Color.red(bottom)), ch(Color.green(top), Color.green(bottom)), ch(Color.blue(top), Color.blue(bottom)))
        }
        fun darken(c: Int, f: Float = 0.86f) = Color.argb(Color.alpha(c), (Color.red(c) * f).toInt(), (Color.green(c) * f).toInt(), (Color.blue(c) * f).toInt())
    }
}

/** Applies elevation (full effects only) and the rounded outline to a glass view. */
fun View.glassShape(d: GlassDrawable, elevated: Boolean = true) {
    background = d
    outlineProvider = ViewOutlineProvider.BACKGROUND
    clipToOutline = false
    d.shadow = elevated && Theme.glass(context).shadow
    if (d.shadow) addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { (v.parent as? android.view.ViewGroup)?.let { it.clipChildren = false; it.clipToPadding = false } }
        override fun onViewDetachedFromWindow(v: View) {}
    })
}

/**
 * Press feedback by the tokens: scale to PRESS_SCALE and a lighter fill while down, back on
 * release. Clicks fire on release inside the view. Large views (tiles) use the same motion.
 */
@SuppressLint("ClickableViewAccessibility")
fun View.pressable(glass: GlassDrawable?, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val interp = Theme.interpolator(Tokens.Motion.STANDARD)
    val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
    var longFired = false
    var downX = 0f; var downY = 0f
    val long = Runnable {
        longFired = true
        glass?.pressed = false
        animate().scaleX(1f).scaleY(1f).setDuration(Tokens.Motion.NORMAL).setInterpolator(interp).start()
        onLongClick?.invoke()
    }
    fun release(v: View) {
        v.removeCallbacks(long)
        glass?.pressed = false
        v.animate().scaleX(1f).scaleY(1f).setDuration(Tokens.Motion.NORMAL).setInterpolator(interp).start()
    }
    setOnTouchListener { v, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                longFired = false; downX = e.x; downY = e.y
                glass?.pressed = true
                v.animate().scaleX(Tokens.Motion.PRESS_SCALE).scaleY(Tokens.Motion.PRESS_SCALE).setDuration(Tokens.Motion.FAST).setInterpolator(interp).start()
                if (onLongClick != null) v.postDelayed(long, LONG_PRESS_MS)
            }
            MotionEvent.ACTION_MOVE -> if (Math.abs(e.x - downX) > slop || Math.abs(e.y - downY) > slop) v.removeCallbacks(long)
            MotionEvent.ACTION_UP -> {
                release(v)
                val inside = e.x >= 0 && e.y >= 0 && e.x <= v.width && e.y <= v.height
                if (inside && !longFired) v.post { onClick() }
            }
            MotionEvent.ACTION_CANCEL -> release(v)
        }
        true
    }
}

/** Long press in the car: a little longer than on the phone, bumps should not trigger it. */
const val LONG_PRESS_MS = 550L

/**
 * The calm background of every car screen: a gradient with three soft colour fields (no blur
 * needed: radial gradients are already soft), or a blurred cover picture. Drawn once per size;
 * crossfades when the picture changes.
 */
class Backdrop(ctx: Context) : FrameLayout(ctx) {
    private var cached: Bitmap? = null
    private var cachedKey = ""
    private var cover: Bitmap? = null
    private var oldCover: Bitmap? = null
    private var fade = 1f
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val dst = Rect()

    init { setWillNotDraw(false) }

    /** Blurred picture behind everything (music: the cover), null = the wallpaper. */
    fun setCover(b: Bitmap?) {
        if (b === cover) return
        oldCover = cover; cover = b
        if (Theme.glass(context).backdrop) {
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = Tokens.Motion.SLOW
                interpolator = Theme.interpolator(Tokens.Motion.STANDARD)
                addUpdateListener { fade = it.animatedValue as Float; invalidate() }
                start()
            }
        } else { fade = 1f; invalidate() }
    }

    override fun onDraw(c: Canvas) {
        val w = width; val h = height
        if (w == 0 || h == 0) return
        val key = "$w:$h:${Theme.palette(context).name}:${Theme.glass(context).blobs}"
        if (key != cachedKey) { cached = wallpaper(w, h); cachedKey = key }
        c.drawBitmap(cached!!, 0f, 0f, null)
        dst.set(0, 0, w, h)
        val old = oldCover
        if (old != null && fade < 1f) { paint.alpha = ((1 - fade) * 255).toInt(); c.drawBitmap(old, null, coverRect(old), paint) }
        val cv = cover
        if (cv != null) { paint.alpha = (fade * 255).toInt(); c.drawBitmap(cv, null, coverRect(cv), paint) }
    }

    /** Centre-crop the cover into the view. */
    private fun coverRect(b: Bitmap): Rect {
        val s = maxOf(width / b.width.toFloat(), height / b.height.toFloat())
        val bw = (b.width * s).toInt(); val bh = (b.height * s).toInt()
        return Rect((width - bw) / 2, (height - bh) / 2, (width + bw) / 2, (height + bh) / 2)
    }

    private fun wallpaper(w: Int, h: Int): Bitmap {
        val p = Theme.palette(context)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val bg = Paint().apply { shader = LinearGradient(0f, 0f, w * 0.3f, h.toFloat(), p.bgTop, p.bgBottom, Shader.TileMode.CLAMP) }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bg)
        if (Theme.glass(context).blobs) {
            val alpha = if (Theme.dark(context)) 0.42f else 0.55f
            // positions relative to the screen: top left, right, bottom centre
            val spots = listOf(Triple(0.12f, 0.08f, 0.62f), Triple(0.92f, 0.35f, 0.55f), Triple(0.45f, 1.05f, 0.6f))
            for ((i, s) in spots.withIndex()) {
                val col = p.blobs[i % p.blobs.size]
                val rad = maxOf(w, h) * s.third
                val a = (alpha * 255).toInt()
                val pa = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(w * s.first, h * s.second, rad,
                        intArrayOf(Color.argb(a, Color.red(col), Color.green(col), Color.blue(col)), Color.argb(a / 3, Color.red(col), Color.green(col), Color.blue(col)), Color.TRANSPARENT),
                        floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
                }
                c.drawCircle(w * s.first, h * s.second, rad, pa)
            }
        }
        return bmp
    }

    companion object {
        /**
         * Cover picture for the background: shrunk hard (that is most of the blur), softened, and
         * darkened or lightened towards the palette so text on glass stays readable.
         */
        fun coverBackground(src: Bitmap, dark: Boolean): Bitmap {
            val small = Bitmap.createScaledBitmap(src, 24, 24, true)
            val soft = boxBlur(boxBlur(small, 3), 3)
            val out = soft.copy(Bitmap.Config.ARGB_8888, true)
            Canvas(out).drawColor(if (dark) 0x6B060A14 else 0x73F2F5FA)
            return out
        }

        private fun boxBlur(b: Bitmap, r: Int): Bitmap {
            val w = b.width; val h = b.height
            val src = IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h) }
            val tmp = IntArray(w * h)
            fun pass(from: IntArray, to: IntArray, horizontal: Boolean) {
                val n = if (horizontal) w else h; val m = if (horizontal) h else w
                for (j in 0 until m) for (i in 0 until n) {
                    var a = 0; var rr = 0; var g = 0; var bb = 0; var cnt = 0
                    for (k in -r..r) {
                        val ii = (i + k).coerceIn(0, n - 1)
                        val px = if (horizontal) from[j * w + ii] else from[ii * w + j]
                        a += px ushr 24; rr += (px shr 16) and 255; g += (px shr 8) and 255; bb += px and 255; cnt++
                    }
                    val v = ((a / cnt) shl 24) or ((rr / cnt) shl 16) or ((g / cnt) shl 8) or (bb / cnt)
                    if (horizontal) to[j * w + i] = v else to[i * w + j] = v
                }
            }
            pass(src, tmp, true); pass(tmp, src, false)
            return Bitmap.createBitmap(src, w, h, Bitmap.Config.ARGB_8888)
        }

        /** Real blur of what lies under a modal layer (GPU, Android 12+), or none at effect level off. */
        fun frost(v: View, on: Boolean) {
            val g = Theme.glass(v.context)
            v.setRenderEffect(if (on && g.backdrop) RenderEffect.createBlurEffect(v.context.dpf(g.blurDp / 2), v.context.dpf(g.blurDp / 2), Shader.TileMode.CLAMP) else null)
        }
    }
}
