package app.glassdrive.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.view.View
import app.glassdrive.core.design.Tokens

/**
 * One look for every icon in the grid: a rounded square (radius ~ 26 % of the size).
 * - Foreign app icons: adaptive icons are drawn full-bleed into the mask (both layers), legacy
 *   icons sit on a light plate so odd shapes and transparent corners look the same.
 * - Own choice: one of GlassDrive's line icons, white on the accent colour.
 * - Nothing: the first letter on a calm colour picked from the name.
 * Rendered once into a bitmap per size; drawing is then a single bitmap blit.
 */
@SuppressLint("ViewConstructor")
class AppIcon(ctx: Context, private val sizeDp: Int = Tokens.IconSize.TILE) : View(ctx) {
    private var bmp: Bitmap? = null
    private var source: Source = Source.Letter("?")
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    sealed class Source {
        class App(val drawable: Drawable) : Source()
        class Own(val res: Int) : Source()
        class Letter(val text: String) : Source()
    }

    fun set(s: Source) { source = s; bmp = null; invalidate() }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(context.dp(sizeDp), context.dp(sizeDp))

    override fun onDraw(c: Canvas) {
        val b = bmp ?: render(width).also { bmp = it }
        c.drawBitmap(b, 0f, 0f, paint)
    }

    private fun render(px: Int): Bitmap {
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val r = RectF(0f, 0f, px.toFloat(), px.toFloat())
        val rad = px * 0.26f
        val mask = Path().apply { addRoundRect(r, rad, rad, Path.Direction.CW) }
        val p = Theme.palette(context)
        c.save(); c.clipPath(mask)
        when (val s = source) {
            is Source.App -> {
                val d = s.drawable
                if (d is AdaptiveIconDrawable) {
                    // layers are 108 units with the safe zone in the middle 72: scale so the safe zone fills ~92 %
                    val full = (px * 108f / 72f * 0.92f).toInt()
                    val off = (px - full) / 2
                    d.background?.apply { setBounds(off, off, off + full, off + full); draw(c) }
                    d.foreground?.apply { setBounds(off, off, off + full, off + full); draw(c) }
                } else {
                    c.drawColor(if (Theme.dark(context)) 0xFFE9EDF5.toInt() else Color.WHITE)
                    val inset = (px * 0.12f).toInt()
                    d.setBounds(inset, inset, px - inset, px - inset); d.draw(c)
                }
            }
            is Source.Own -> {
                c.drawColor(p.accent)
                val d = context.getDrawable(s.res)?.mutate()
                if (d != null) {
                    d.setTint(p.textOnAccent)
                    val inset = (px * 0.24f).toInt()
                    d.setBounds(inset, inset, px - inset, px - inset); d.draw(c)
                }
            }
            is Source.Letter -> {
                c.drawColor(letterColor(s.text))
                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE; textSize = px * 0.46f; textAlign = Paint.Align.CENTER
                    typeface = Theme.font(context, 600)
                }
                val fm = tp.fontMetrics
                c.drawText(s.text.take(1).uppercase(), px / 2f, px / 2f - (fm.ascent + fm.descent) / 2, tp)
            }
        }
        c.restore()
        // fine rim like the glass, so light icons do not melt into light backgrounds
        val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.dpf(1); color = if (Theme.dark(context)) 0x33FFFFFF else 0x1F0D1424 }
        r.inset(rim.strokeWidth / 2, rim.strokeWidth / 2)
        c.drawRoundRect(r, rad, rad, rim)
        return out
    }

    companion object {
        private val LETTER_COLORS = intArrayOf(0xFF4A78EC.toInt(), 0xFF7454D6.toInt(), 0xFF1E9C98.toInt(), 0xFFD9774A.toInt(), 0xFF3F9E5B.toInt(), 0xFFC2477E.toInt())
        fun letterColor(s: String) = LETTER_COLORS[(s.hashCode() and 0x7FFFFFFF) % LETTER_COLORS.size]
    }
}
