package app.glassdrive.car

import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.glassdrive.R
import app.glassdrive.apps.CarAppView
import app.glassdrive.car.Glass.dp
import app.glassdrive.notify.NotificationHub

/**
 * Split layout: a large main pane (map or blitzer) and a side column with media player,
 * latest message, speed-camera status. Media player can expand to show second app full.
 */
object SplitScreen {
    /** Supplies the main pane (Maps / Blitzer); null = placeholder. Set by features. */
    var mainPane: ((CarShell) -> View?)? = { shell ->
        if (app.glassdrive.maps.MapsHost.mapsInstalled(shell.ctx) && app.glassdrive.maps.MapsHost.available)
            app.glassdrive.maps.MapsView(shell.ctx, shell.log) { mapsHint(shell) }
        else shell.melo(full = false)
    }

    /** Shown in the map pane while GlassDrive has no Shizuku permission yet. */
    fun mapsHint(shell: CarShell): View = Glass.vbox(shell.ctx, Gravity.CENTER).apply {
        addView(Glass.icon(shell.ctx, R.drawable.ic_nav, 64f, Glass.BLUE))
        addView(Glass.text(shell.ctx, "Karte braucht Shizuku", 22f, light = true).apply { 
            gravity = Gravity.CENTER; setPadding(0, shell.ctx.dp(12), 0, 0) 
        })
        addView(Glass.text(shell.ctx, "Antippen und am Handy erlauben", 16f, Glass.TEXT_DIM).apply { 
            gravity = Gravity.CENTER; setPadding(0, shell.ctx.dp(6), 0, 0) 
        })
        setOnClickListener { app.glassdrive.maps.MapsHost.requestPermission() }
    }

    /** Second app pane (for Spotify, WhatsApp etc.) */
    var secondAppPane: ((CarShell) -> View?)? = { it.melo(full = true) ?: NowPlayingCard.full(it) }

    var expandedMode = false

    var blitzerMain = false  // false=Maps main, true=Blitzer main

    /** Supplies the speed-camera card; null = placeholder. */
    var cameraCard: ((CarShell) -> View)? = null

    fun view(shell: CarShell): View {
        val ctx = shell.ctx
        
        // Main pane (Maps or Blitzer)
        val mainContainer = FrameLayout(ctx).apply { 
            background = Glass.panel(ctx, 30); clipToOutline = true 
        }
        
        val mainView = if (blitzerMain && CameraScreen.installed) {
            CameraScreen.view(shell)
        } else {
            mainPane?.invoke(shell) ?: Glass.vbox(ctx, Gravity.CENTER).apply {
                addView(Glass.icon(ctx, R.drawable.ic_nav, 64f, Glass.BLUE))
                addView(Glass.text(ctx, "Karte", 24f, light = true).apply { 
                    gravity = Gravity.CENTER; setPadding(0, ctx.dp(10), 0, 0) 
                })
            }
        }
        mainContainer.addView(mainView, FrameLayout.LayoutParams(-1, -1))

        // Side column
        val side = Glass.vbox(ctx)
        
        // Media player button (can expand to second app)
        val mediaExpand = Glass.hbox(ctx).apply { 
            gravity = Gravity.CENTER_VERTICAL; background = Glass.panel(ctx, 24); setPadding(ctx.dp(16), ctx.dp(12), ctx.dp(16), ctx.dp(12))
        }.apply {
            addView(Glass.text(ctx, "Medien", 17f, bold = true))
            setOnClickListener { 
                expandedMode = !expandedMode
                shell.log("SplitScreen: Media expand mode = $expandedMode")
                if (secondAppPane?.invoke(shell) != null) shell.log("Second app ready for expansion")
                // Trigger rebuild
                shell.invalidate(CarShell.Screen.SPLIT); shell.show(CarShell.Screen.SPLIT)
            }
        }
        side.addView(mediaExpand, Glass.lp(Glass.MATCH, ctx.dp(86)).apply { gravity = Gravity.CENTER_VERTICAL })

        // Latest message
        side.addView(messageCard(shell), Glass.lp(Glass.MATCH, 0, 1f).apply { topMargin = ctx.dp(12) })

        // Camera card
        val camCard = cameraCard?.invoke(shell) ?: Glass.hbox(ctx).apply {
            setPadding(ctx.dp(16), ctx.dp(12), ctx.dp(16), ctx.dp(12))
            background = Glass.panel(ctx, 24)
            addView(Glass.icon(ctx, R.drawable.ic_camera, 26f, Glass.ORANGE))
            addView(Glass.text(ctx, "Blitzer-Warner aus", 16f, Glass.TEXT_DIM).apply { setPadding(ctx.dp(12), 0, 0, 0) })
        }
        side.addView(camCard, Glass.lp(Glass.MATCH, Glass.WRAP).apply { topMargin = ctx.dp(12) })

        // Split horizontally: main + side
        val row = LinearLayout(ctx, null).apply { 
            setPadding(ctx.dp(14), ctx.dp(14), ctx.dp(14), ctx.dp(14)) 
            orientation = LinearLayout.HORIZONTAL 
            gravity = Gravity.NO_GRAVITY
        }
        
        if (expandedMode) {
            // Second app takes center stage, blitzer smaller on side
            val appPane = secondAppPane?.invoke(shell)
            if (appPane != null) {
                mainContainer.layoutParams = LinearLayout.LayoutParams(0, -1, 1f)
                row.addView(mainContainer)
                row.addView(appPane, LinearLayout.LayoutParams(-2, -1).apply { marginStart = ctx.dp(14); weight = 1f })
            } else {
                mainContainer.layoutParams = LinearLayout.LayoutParams(-2, -1).apply { weight = 0.8f }
                row.addView(mainContainer)
            }
        } else {
            // Normal: main pane large, side column
            mainContainer.layoutParams = LinearLayout.LayoutParams(0, -1, 1.75f)
            row.addView(mainContainer)
            side.layoutParams = LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = ctx.dp(14) }
            row.addView(side)
        }

        return row
    }

    /** Latest message */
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
            key = m?.key; title.text = m?.title ?: "Keine Nachrichten"; body.text = m?.text ?: ""
        }
        
        card.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { NotificationHub.onChange += bind; bind() }
            override fun onViewDetachedFromWindow(v: View) { NotificationHub.onChange -= bind }
        })
        
        return card
    }

    fun initForType(type: String = "large") {
        when (type) {
            "small" -> expandedMode = false
            "media" -> expandedMode = true
            else -> expandedMode = false
        }
    }
}
