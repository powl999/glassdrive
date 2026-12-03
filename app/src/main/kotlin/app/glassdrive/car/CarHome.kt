package app.glassdrive.car

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView

/** Car home screen: liquid-glass tiles over a soft colour field. M1: layout and touch feedback only. */
object CarHome {

    data class Tile(val glyph: String, val label: String, val tint: Int)

    val tiles = listOf(
        Tile("➤", "Navigation", 0xFF5AC8FA.toInt()),
        Tile("♫", "Musik", 0xFFFF6B9A.toInt()),
        Tile("✆", "Telefon", 0xFF4CD964.toInt()),
        Tile("✉", "Nachrichten", 0xFFFFCC00.toInt()),
        Tile("◎", "Blitzer", 0xFFFF9500.toInt()),
        Tile("⚙", "Einstellungen", 0xFFB0B8C8.toInt()),
    )

    fun view(ctx: Context, onTile: (Tile) -> Unit): View {
        val dp = ctx.resources.displayMetrics.density
        val root = FrameLayout(ctx)
        root.background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF0B1026.toInt(), 0xFF1B1446.toInt(), 0xFF07202E.toInt()))
        // colour blobs behind the glass
        listOf(Triple(0xAA3A5BFF.toInt(), Gravity.TOP or Gravity.START, 0.55f),
            Triple(0x88FF3D8B.toInt(), Gravity.BOTTOM or Gravity.END, 0.5f),
            Triple(0x6622D3C5, Gravity.BOTTOM or Gravity.START, 0.35f)).forEach { (c, g, r) ->
            root.addView(View(ctx).apply {
                background = GradientDrawable().apply {
                    gradientType = GradientDrawable.RADIAL_GRADIENT
                    colors = intArrayOf(c, Color.TRANSPARENT)
                    gradientRadius = ctx.resources.displayMetrics.widthPixels * r
                }
            }, FrameLayout.LayoutParams(-1, -1, g))
        }

        val column = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding((32 * dp).toInt(), (20 * dp).toInt(), (32 * dp).toInt(), (24 * dp).toInt()) }
        column.addView(TextClock(ctx).apply {
            format24Hour = "HH:mm"; format12Hour = "HH:mm"
            textSize = 34f; setTextColor(Color.WHITE); typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        })
        val grid = GridLayout(ctx).apply { columnCount = 3; rowCount = 2 }
        tiles.forEachIndexed { i, t ->
            grid.addView(tile(ctx, t, dp) { onTile(t) }, GridLayout.LayoutParams(
                GridLayout.spec(i / 3, 1f), GridLayout.spec(i % 3, 1f)).apply {
                width = 0; height = 0; setMargins((10 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt())
            })
        }
        column.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = (12 * dp).toInt() })
        root.addView(column)
        return root
    }

    private fun glass(dp: Float, pressed: Boolean) = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
        if (pressed) intArrayOf(0x55FFFFFF, 0x30FFFFFF) else intArrayOf(0x30FFFFFF, 0x12FFFFFF)).apply {
        cornerRadius = 28 * dp
        setStroke((1.2f * dp).toInt().coerceAtLeast(1), 0x55FFFFFF)
    }

    private fun tile(ctx: Context, t: Tile, dp: Float, onClick: () -> Unit): View {
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            background = glass(dp, false)
            isClickable = true
        }
        box.addView(TextView(ctx).apply {
            text = t.glyph; textSize = 40f; setTextColor(t.tint); gravity = Gravity.CENTER
            setShadowLayer(18 * dp, 0f, 0f, t.tint)
        })
        box.addView(TextView(ctx).apply {
            text = t.label; textSize = 17f; setTextColor(0xEEFFFFFF.toInt()); gravity = Gravity.CENTER
            setPadding(0, (6 * dp).toInt(), 0, 0)
        })
        box.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { v.background = glass(dp, true); v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(90).start() }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.background = glass(dp, false); v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                    if (e.actionMasked == MotionEvent.ACTION_UP) onClick()
                }
            }
            true
        }
        return box
    }
}
