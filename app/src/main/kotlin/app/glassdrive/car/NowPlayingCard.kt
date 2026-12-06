package app.glassdrive.car

import app.glassdrive.R
import android.graphics.Outline
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import app.glassdrive.apps.AppsScreen
import app.glassdrive.car.Glass.dp
import app.glassdrive.notify.MediaHub

/** Now-playing views (mini card for home/split, full screen for "Musik", dashboard big media), following [MediaHub]. */
object NowPlayingCard {
    fun dashboard(shell: CarShell): View {
        val ctx = shell.ctx
        val artSize = ctx.dp(250)
        val bgArt = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = 0.55f
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                setRenderEffect(android.graphics.RenderEffect.createBlurEffect(48f, 48f, android.graphics.Shader.TileMode.CLAMP))
            }
        }
        val art = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = Glass.panel(ctx, 24, tint = Glass.PINK)
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, ctx.dp(24).toFloat())
            }
            elevation = ctx.dp(10).toFloat()
        }
        val app = Glass.text(ctx, "", 13f, Glass.TEXT_DIM, bold = true)
        val title = Glass.text(ctx, "", 24f, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        val artist = Glass.text(ctx, "", 17f, Glass.TEXT_DIM).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        val progress = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000; progress = 0; isIndeterminate = false
            progressTintList = android.content.res.ColorStateList.valueOf(Glass.PINK)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0x55FFFFFF)
        }
        val play = Glass.icon(ctx, R.drawable.ic_play, 38f, Glass.TEXT).apply { Glass.pressable(this, 48, strong = true) { MediaHub.playPause() } }
        val parts = Parts(art, title, artist, play, app, progress)

        val fg = Glass.vbox(ctx, Gravity.CENTER_HORIZONTAL).apply {
            setPadding(ctx.dp(20), ctx.dp(20), ctx.dp(20), ctx.dp(24))
            addView(art, Glass.lp(artSize, artSize))
            addView(app.apply { gravity = Gravity.CENTER; setPadding(0, ctx.dp(14), 0, 0) })
            addView(title.apply { gravity = Gravity.CENTER; setPadding(0, ctx.dp(4), 0, 0) })
            addView(artist.apply { gravity = Gravity.CENTER; setPadding(0, ctx.dp(4), 0, 0) })
            addView(progress, Glass.lp(Glass.MATCH, ctx.dp(6)).apply { topMargin = ctx.dp(14) })
            addView(View(ctx), Glass.lp(1, 0, 1f))
            addView(Glass.hbox(ctx, Gravity.CENTER).apply {
                addView(Glass.icon(ctx, R.drawable.ic_prev, 30f, Glass.TEXT).apply { Glass.pressable(this, 38) { MediaHub.previous() } }, Glass.lp(ctx.dp(76), ctx.dp(76)))
                addView(play, Glass.lp(ctx.dp(96), ctx.dp(96)).apply { setMargins(ctx.dp(22), 0, ctx.dp(22), 0) })
                addView(Glass.icon(ctx, R.drawable.ic_next, 30f, Glass.TEXT).apply { Glass.pressable(this, 38) { MediaHub.next() } }, Glass.lp(ctx.dp(76), ctx.dp(76)))
            })
            addView(View(ctx), Glass.lp(1, 0, 0.5f))
            setOnClickListener { AppsScreen.openCurrent(shell, MediaHub.packageName) }
        }
        val root = android.widget.FrameLayout(ctx).apply {
            background = Glass.panel(ctx, 28)
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, ctx.dp(28).toFloat())
            }
            addView(bgArt, android.widget.FrameLayout.LayoutParams(-1, -1))
            addView(View(ctx).apply { setBackgroundColor(0x780C1018.toInt()) }, android.widget.FrameLayout.LayoutParams(-1, -1))
            addView(View(ctx).apply { background = Glass.panel(ctx, 28) }, android.widget.FrameLayout.LayoutParams(-1, -1))
            addView(fg, android.widget.FrameLayout.LayoutParams(-1, -1))
        }
        val listener: (MediaHub.NowPlaying?) -> Unit = { np ->
            bind(parts, np)
            if (np?.art != null) bgArt.setImageBitmap(np.art) else bgArt.setImageDrawable(null)
        }
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { MediaHub.onChange += listener; listener(MediaHub.current) }
            override fun onViewDetachedFromWindow(v: View) { MediaHub.onChange -= listener }
        })
        return root
    }

    private class Parts(val art: ImageView, val title: TextView, val artist: TextView, val play: Glass.Icon, val app: TextView?, val progress: ProgressBar? = null, val elapsed: TextView? = null, val remaining: TextView? = null)

    /** Elapsed-left / remaining-right time row shown under a progress bar. */
    private fun timeRow(ctx: android.content.Context): Triple<View, TextView, TextView> {
        val elapsed = Glass.text(ctx, "0:00", 12f, Glass.TEXT_DIM)
        val remaining = Glass.text(ctx, "", 12f, Glass.TEXT_DIM).apply { gravity = Gravity.END }
        val row = Glass.hbox(ctx).apply {
            addView(elapsed)
            addView(View(ctx), Glass.lp(0, 0, 1f))
            addView(remaining)
        }
        return Triple(row, elapsed, remaining)
    }

    fun mini(shell: CarShell): View = build(shell, full = false)
    fun full(shell: CarShell): View = build(shell, full = true)

    private fun build(shell: CarShell, full: Boolean): View {
        val ctx = shell.ctx
        val artSize = ctx.dp(if (full) 260 else 62)
        val art = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = Glass.panel(ctx, if (full) 28 else 14, tint = Glass.PINK)
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, ctx.dp(if (full) 28 else 14).toFloat())
            }
        }
        val title = Glass.text(ctx, "", if (full) 30f else 17f, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        val artist = Glass.text(ctx, "", if (full) 20f else 14f, Glass.TEXT_DIM).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        val play = control(shell, R.drawable.ic_play, full) { MediaHub.playPause() }
        val app = if (full) Glass.text(ctx, "", 15f, Glass.TEXT_DIM) else null
        val progress = if (full) ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000; isIndeterminate = false
            progressTintList = android.content.res.ColorStateList.valueOf(Glass.PINK)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0x55FFFFFF)
        } else null
        val (timeRow, elapsed, remaining) = if (full) timeRow(ctx) else Triple(View(ctx), null, null)
        val parts = Parts(art, title, artist, play, app, progress, elapsed, remaining)

        val root: View = if (full) Glass.hbox(ctx, Gravity.CENTER).apply {
            setPadding(ctx.dp(30), ctx.dp(24), ctx.dp(30), ctx.dp(24))
            addView(art, Glass.lp(artSize, artSize))
            addView(Glass.vbox(ctx).apply {
                setPadding(ctx.dp(36), 0, 0, 0)
                addView(app); addView(title.apply { setPadding(0, ctx.dp(8), 0, 0) }); addView(artist.apply { setPadding(0, ctx.dp(8), 0, 0) })
                addView(progress, Glass.lp(Glass.MATCH, ctx.dp(6)).apply { topMargin = ctx.dp(18) })
                addView(timeRow, Glass.lp(Glass.MATCH, Glass.WRAP).apply { topMargin = ctx.dp(6) })
                addView(Glass.hbox(ctx).apply {
                    setPadding(0, ctx.dp(28), 0, 0)
                    addView(control(shell, R.drawable.ic_prev, true) { MediaHub.previous() }, Glass.lp(ctx.dp(96), ctx.dp(96)))
                    addView(play, Glass.lp(ctx.dp(112), ctx.dp(112)).apply { setMargins(ctx.dp(18), 0, ctx.dp(18), 0) })
                    addView(control(shell, R.drawable.ic_next, true) { MediaHub.next() }, Glass.lp(ctx.dp(96), ctx.dp(96)))
                })
            }, Glass.lp(0, Glass.WRAP, 1f))
        } else Glass.hbox(ctx).apply {
            setPadding(ctx.dp(12), ctx.dp(10), ctx.dp(12), ctx.dp(10))
            background = Glass.panel(ctx, 24)
            addView(art, Glass.lp(artSize, artSize))
            addView(Glass.vbox(ctx).apply {
                setPadding(ctx.dp(12), 0, ctx.dp(8), 0)
                addView(title); addView(artist.apply { setPadding(0, ctx.dp(4), 0, 0) })
            }, Glass.lp(0, Glass.WRAP, 1f))
            addView(play, Glass.lp(ctx.dp(56), ctx.dp(56)))
            setOnClickListener { AppsScreen.openCurrent(shell, MediaHub.packageName) }
        }

        val listener: (MediaHub.NowPlaying?) -> Unit = { bind(parts, it) }
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { MediaHub.onChange += listener; bind(parts, MediaHub.current) }
            override fun onViewDetachedFromWindow(v: View) { MediaHub.onChange -= listener }
        })
        return root
    }

    private fun control(shell: CarShell, g: Int, big: Boolean, onClick: () -> Unit) =
        Glass.icon(shell.ctx, g, if (big) 34f else 22f, Glass.TEXT).apply { Glass.pressable(this, if (big) 56 else 28, onClick = onClick) }

    private fun bind(p: Parts, np: MediaHub.NowPlaying?) {
        p.title.text = np?.title?.ifEmpty { null } ?: "Nichts läuft"
        p.artist.text = np?.artist ?: "Musik antippen zum Starten"
        p.play.set(if (np?.playing == true) R.drawable.ic_pause else R.drawable.ic_play)
        p.app?.text = np?.app ?: ""
        val duration = np?.durationMs ?: 0
        val position = (np?.positionMs ?: 0).coerceIn(0, if (duration > 0) duration else Long.MAX_VALUE)
        p.progress?.progress = if (duration > 0) (position * 1000 / duration).toInt().coerceIn(0, 1000) else 0
        p.progress?.visibility = if (duration > 0) View.VISIBLE else View.INVISIBLE
        p.elapsed?.text = if (duration > 0) MediaHub.clockText(position) else ""
        p.remaining?.text = if (duration > 0) "-" + MediaHub.clockText(duration - position) else ""
        if (np?.art != null) p.art.setImageBitmap(np.art) else { p.art.setImageDrawable(null) }
    }
}
