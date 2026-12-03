package app.glassdrive.car

import app.glassdrive.R
import android.view.Gravity
import android.view.View
import android.widget.GridLayout
import android.widget.TextClock
import app.glassdrive.car.CarShell.Screen
import app.glassdrive.car.Glass.dp

/** Home: clock and now-playing on top, launcher grid of glass tiles below. */
object HomeScreen {
    data class Tile(val icon: Int, val label: String, val tint: Int, val target: Screen)

    val tiles = listOf(
        Tile(R.drawable.ic_nav, "Navigation", Glass.BLUE, Screen.SPLIT),
        Tile(R.drawable.ic_music, "Musik & Apps", Glass.PINK, Screen.MUSIC),
        Tile(R.drawable.ic_chat, "Nachrichten", Glass.YELLOW, Screen.MESSAGES),
        Tile(R.drawable.ic_bell, "Mitteilungen", Glass.GREEN, Screen.NOTIFICATIONS),
        Tile(R.drawable.ic_camera, "Blitzer", Glass.ORANGE, Screen.CAMERAS),
        Tile(R.drawable.ic_settings, "Einstellungen", Glass.GREY, Screen.SETTINGS),
    )

    fun view(shell: CarShell): View {
        val ctx = shell.ctx
        val col = Glass.vbox(ctx).apply { setPadding(ctx.dp(22), ctx.dp(16), ctx.dp(22), ctx.dp(16)) }
        val header = Glass.hbox(ctx)
        header.addView(Glass.vbox(ctx).apply {
            addView(TextClock(ctx).apply {
                format24Hour = "HH:mm"; format12Hour = "HH:mm"; textSize = 44f
                setTextColor(Glass.TEXT); typeface = android.graphics.Typeface.create("sans-serif-light", 0)
            })
            addView(Glass.text(ctx, java.text.SimpleDateFormat("EEEE, d. MMMM", java.util.Locale.GERMAN).format(java.util.Date()), 17f, Glass.TEXT_DIM).apply { setPadding(0, ctx.dp(4), 0, 0) })
        }, Glass.lp(0, Glass.WRAP, 1f))
        header.addView(NowPlayingCard.mini(shell), Glass.lp(ctx.dp(380), ctx.dp(86)))
        col.addView(header)

        val grid = GridLayout(ctx).apply { columnCount = 3; rowCount = 2 }
        tiles.forEachIndexed { i, t ->
            grid.addView(tile(shell, t), GridLayout.LayoutParams(GridLayout.spec(i / 3, 1f), GridLayout.spec(i % 3, 1f)).apply {
                width = 0; height = 0; setMargins(ctx.dp(8), ctx.dp(8), ctx.dp(8), ctx.dp(8))
            })
        }
        col.addView(grid, Glass.lp(Glass.MATCH, 0, 1f).apply { topMargin = ctx.dp(12) })
        return col
    }

    private fun tile(shell: CarShell, t: Tile): View {
        val ctx = shell.ctx
        return Glass.vbox(ctx, Gravity.CENTER).apply {
            addView(Glass.icon(ctx, t.icon, 44f, t.tint))
            addView(Glass.text(ctx, t.label, 20f).apply { gravity = Gravity.CENTER; setPadding(0, ctx.dp(10), 0, 0) })
            Glass.pressable(this, 28) { shell.log("tile: ${t.label}"); shell.show(t.target) }
        }
    }
}
