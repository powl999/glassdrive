package app.glassdrive.car

import app.glassdrive.R
import android.graphics.Outline
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.TextView
import app.glassdrive.car.Glass.dp
import app.glassdrive.notify.MediaHub

/** Now-playing views (mini card for home/split, full screen for "Musik"), following [MediaHub]. */
object NowPlayingCard {

    private class Parts(val art: ImageView, val title: TextView, val artist: TextView, val play: Glass.Icon, val app: TextView?)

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
        val parts = Parts(art, title, artist, play, app)

        val root: View = if (full) Glass.hbox(ctx, Gravity.CENTER).apply {
            setPadding(ctx.dp(30), ctx.dp(24), ctx.dp(30), ctx.dp(24))
            addView(art, Glass.lp(artSize, artSize))
            addView(Glass.vbox(ctx).apply {
                setPadding(ctx.dp(36), 0, 0, 0)
                addView(app); addView(title.apply { setPadding(0, ctx.dp(8), 0, 0) }); addView(artist.apply { setPadding(0, ctx.dp(8), 0, 0) })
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
            addView(play, Glass.lp(ctx.dp(64), ctx.dp(64)))
            setOnClickListener { shell.show(CarShell.Screen.MUSIC) }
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
        if (np?.art != null) p.art.setImageBitmap(np.art) else { p.art.setImageDrawable(null) }
    }
}
