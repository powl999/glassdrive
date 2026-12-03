package app.glassdrive.car

import app.glassdrive.R
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import app.glassdrive.car.Glass.dp
import app.glassdrive.notify.NotificationHub

/**
 * Split layout: a large main pane (map or an app's surface) and a side column with now playing,
 * the latest message and the speed-camera status.
 */
object SplitScreen {
    /** Supplies the main pane (Maps / Melo); null = placeholder. Set by those features. */
    var mainPane: ((CarShell) -> View?)? = { shell ->
        if (app.glassdrive.maps.MapsHost.mapsInstalled(shell.ctx) && app.glassdrive.maps.MapsHost.available)
            app.glassdrive.maps.MapsView(shell.ctx, shell.log) { mapsHint(shell) }
        else shell.melo(full = false)
    }

    /** Shown in the map pane while GlassDrive has no Shizuku permission yet. */
    fun mapsHint(shell: CarShell): View = Glass.vbox(shell.ctx, Gravity.CENTER).apply {
        addView(Glass.icon(shell.ctx, R.drawable.ic_nav, 64f, Glass.BLUE))
        addView(Glass.text(shell.ctx, "Karte braucht Shizuku", 22f, light = true).apply { gravity = Gravity.CENTER; setPadding(0, shell.ctx.dp(12), 0, 0) })
        addView(Glass.text(shell.ctx, "Antippen und am Handy erlauben", 16f, Glass.TEXT_DIM).apply { gravity = Gravity.CENTER; setPadding(0, shell.ctx.dp(6), 0, 0) })
        setOnClickListener { app.glassdrive.maps.MapsHost.requestPermission() }
    }
    /** Supplies the speed-camera card; null = placeholder. */
    var cameraCard: ((CarShell) -> View)? = null

    fun view(shell: CarShell): View {
        val ctx = shell.ctx
        val row = Glass.hbox(ctx, Gravity.NO_GRAVITY).apply { setPadding(ctx.dp(14), ctx.dp(14), ctx.dp(14), ctx.dp(14)) }
        val main = FrameLayout(ctx).apply { background = Glass.panel(ctx, 30); clipToOutline = true }
        main.addView(mainPane?.invoke(shell) ?: Glass.vbox(ctx, Gravity.CENTER).apply {
            addView(Glass.icon(ctx, R.drawable.ic_nav, 64f, Glass.BLUE))
            addView(Glass.text(ctx, "Karte", 24f, light = true).apply { gravity = Gravity.CENTER; setPadding(0, ctx.dp(10), 0, 0) })
        }, FrameLayout.LayoutParams(-1, -1))
        row.addView(main, Glass.lp(0, Glass.MATCH, 1.75f))

        val side = Glass.vbox(ctx)
        side.addView(NowPlayingCard.mini(shell), Glass.lp(Glass.MATCH, ctx.dp(86)))
        side.addView(messageCard(shell), Glass.lp(Glass.MATCH, 0, 1f).apply { topMargin = ctx.dp(12) })
        side.addView(cameraCard?.invoke(shell) ?: Glass.hbox(ctx).apply {
            setPadding(ctx.dp(16), ctx.dp(12), ctx.dp(16), ctx.dp(12)); background = Glass.panel(ctx, 24)
            addView(Glass.icon(ctx, R.drawable.ic_camera, 26f, Glass.ORANGE))
            addView(Glass.text(ctx, "Blitzer-Warner aus", 16f, Glass.TEXT_DIM).apply { setPadding(ctx.dp(12), 0, 0, 0) })
        }, Glass.lp(Glass.MATCH, Glass.WRAP).apply { topMargin = ctx.dp(12) })
        row.addView(side, Glass.lp(0, Glass.MATCH, 1f).apply { marginStart = ctx.dp(14) })
        return row
    }

    /** Latest message; rebinds itself on notification changes (the split screen stays, so a hosted app keeps running). */
    private fun messageCard(shell: CarShell): View {
        val ctx = shell.ctx
        val title = Glass.text(ctx, "", 17f, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(ctx.dp(10), 0, 0, 0) }
        val body = Glass.text(ctx, "", 16f, Glass.TEXT_DIM).apply { maxLines = 4; ellipsize = TextUtils.TruncateAt.END; setPadding(0, ctx.dp(8), 0, 0) }
        var key: String? = null
        val card = Glass.vbox(ctx).apply {
            setPadding(ctx.dp(18), ctx.dp(14), ctx.dp(18), ctx.dp(14))
            addView(Glass.hbox(ctx).apply { addView(Glass.icon(ctx, R.drawable.ic_chat, 22f, Glass.YELLOW)); addView(title) })
            addView(body)
            Glass.pressable(this, 24) { key?.let { InboxScreens.selected = it }; shell.show(CarShell.Screen.MESSAGES) }
        }
        val bind = {
            val m = NotificationHub.messages().firstOrNull()
            key = m?.key
            title.text = m?.title ?: "Keine Nachrichten"
            body.text = m?.text ?: ""
        }
        card.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { NotificationHub.onChange += bind; bind() }
            override fun onViewDetachedFromWindow(v: View) { NotificationHub.onChange -= bind }
        })
        return card
    }
}
