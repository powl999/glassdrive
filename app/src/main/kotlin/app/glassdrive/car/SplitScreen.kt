package app.glassdrive.car

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import app.glassdrive.R
import app.glassdrive.apps.AppsScreen
import app.glassdrive.car.Glass.dp
import app.glassdrive.maps.MapsHost
import app.glassdrive.maps.MapsView

/** Split screen: map / Melo on the left, media / camera on the right. */
object SplitScreen {
    fun initForType(type: String) {
        mainPane = when (type) {
            "media" -> { shell -> AppsScreen.view(shell) }
            "small" -> { shell -> smallLayout(shell) }
            else -> { shell -> largeLayout(shell) }
        }
    }

    /** Supplies the main pane; null = default. */
    var mainPane: ((CarShell) -> View?)? = null

    private fun smallLayout(shell: CarShell): View {
        val ctx = shell.ctx
        val mapsHostInstalled = MapsHost.mapsInstalled(ctx)
        val mapsAvailable = MapsHost.available
        if (!mapsHostInstalled || !mapsAvailable) return placeholderView(ctx, "Keine Karten/Melo")

        val navView = MapsView(ctx, shell.log) { placeholderView(ctx, "Navigation") }
        val blitzerView = MapsView(ctx, shell.log) { placeholderView(ctx, "Blitzer") }
        return Glass.hbox(ctx).apply {
            addView(navView, FrameLayout.LayoutParams(0, -1, 1))
            addView(blitzerView, FrameLayout.LayoutParams(0, -1, 2).apply { marginStart = ctx.dp(14) })
        }
    }

    private fun largeLayout(shell: CarShell): View {
        val ctx = shell.ctx
        val mapsHostInstalled = MapsHost.mapsInstalled(ctx)
        val mapsAvailable = MapsHost.available
        if (!mapsHostInstalled || !mapsAvailable) return placeholderView(ctx, "Keine Karten/Melo")

        val mapsView = MapsView(ctx, shell.log) { placeholderView(ctx, "Karte") }
        when (AppsScreen.selected) {
            null, "" -> return mapsView
            else -> {
                val appView = MapsView(ctx, shell.log, AppsScreen.selected!!) { placeholderView(ctx, "App") }
                return Glass.hbox(ctx).apply {
                    addView(mapsView, FrameLayout.LayoutParams(0, -1, 2))
                    addView(appView, FrameLayout.LayoutParams(0, -1).apply { marginStart = ctx.dp(14) })
                }
            }
        }
    }

    private fun placeholderView(ctx: android.content.Context, text: String): View = Glass.vbox(ctx, Gravity.CENTER).apply {
        addView(Glass.icon(ctx, R.drawable.ic_nav, 64f, Glass.BLUE))
        addView(Glass.text(ctx, text, 24f, light = true).apply { gravity = Gravity.CENTER })
    }

    var cameraCard: ((CarShell) -> View)? = null

    fun view(shell: CarShell): View {
        val ctx = shell.ctx
        val row = Glass.hbox(ctx, Gravity.NO_GRAVITY).apply { setPadding(ctx.dp(14), ctx.dp(14), ctx.dp(14), ctx.dp(14)) }
        val main = FrameLayout(ctx).apply { background = Glass.panel(ctx, 30); clipToOutline = true }
        main.addView(mainPane?.invoke(shell) ?: placeholderView(ctx, "Keine Karten/Melo/Apps"), FrameLayout.LayoutParams(-1, -1))
        row.addView(main, Glass.lp(0, Glass.MATCH, 1.75f))

        val side = Glass.vbox(ctx)
        side.addView(NowPlayingCard.mini(shell), Glass.lp(Glass.MATCH, ctx.dp(86)))
        side.addView(messageCard(shell), Glass.lp(Glass.MATCH, 0, 1f).apply { topMargin = ctx.dp(12) })
        side.addView(cameraCard?.invoke(shell) ?: placeholderShell(ctx, "Blitzer-Warner aus"), Glass.lp(Glass.MATCH, Glass.WRAP).apply { topMargin = ctx.dp(12) })
        row.addView(side, Glass.lp(0, Glass.MATCH, 1f).apply { marginStart = ctx.dp(14) })
        return row
    }

    private fun placeholderShell(ctx: android.content.Context, msg: String): View = Glass.hbox(ctx).apply {
        setPadding(ctx.dp(16), ctx.dp(12), ctx.dp(16), ctx.dp(12))
        background = Glass.panel(ctx, 24)
        addView(Glass.text(ctx, msg, 18f, light = true))
    }

    private fun messageCard(shell: CarShell): View {
        val card = Glass.hbox(shell.ctx).apply { setPadding(shell.ctx.dp(16), shell.ctx.dp(12), shell.ctx.dp(16), shell.ctx.dp(12)); background = Glass.panel(shell.ctx, 24) }
        card.visibility = View.GONE // placeholder
        return card
    }
}
