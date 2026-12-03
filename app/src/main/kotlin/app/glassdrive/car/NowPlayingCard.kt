package app.glassdrive.car

import app.glassdrive.R
import android.graphics.Outline
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import app.glassdrive.car.Glass.dp
import app.glassdrive.notify.MediaHub

/** Now-playing views (mini card for home/split, full player like Android Auto's media view), following [MediaHub]. */
object NowPlayingCard {

    private class Parts(val art: ImageView, val title: TextView, val artist: TextView, val play: Glass.Icon, val app: TextView?, val bg: ImageView?)

    fun mini(shell: CarShell): View = build(shell, full = false)
    fun full(shell: CarShell): View = build(shell, full = true)

    private fun rounded(v: View, r: Int) {
        v.clipToOutline = true
        v.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, o: Outline) = o.setRoundRect(0, 0, view.width, view.height, v.context.dp(r).toFloat())
        }
    }

    private fun build(shell: CarShell, full: Boolean): View {
        val ctx = shell.ctx
        val art = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = Glass.panel(ctx, if (full) 28 else 14, tint = Glass.PINK)
            rounded(this, if (full) 28 else 14)
        }
        val title = Glass.text(ctx, "", if (full) 30f else 17f, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        val artist = Glass.text(ctx, "", if (full) 20f else 14f, Glass.TEXT_DIM).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        val play = control(shell, R.drawable.ic_play, full) { MediaHub.playPause() }

        if (!full) {
            val root = Glass.hbox(ctx).apply {
                setPadding(ctx.dp(12), ctx.dp(10), ctx.dp(12), ctx.dp(10))
                background = Glass.panel(ctx, 24)
                addView(art, Glass.lp(ctx.dp(62), ctx.dp(62)))
                addView(Glass.vbox(ctx).apply {
                    setPadding(ctx.dp(12), 0, ctx.dp(8), 0)
                    addView(title); addView(artist.apply { setPadding(0, ctx.dp(4), 0, 0) })
                }, Glass.lp(0, Glass.WRAP, 1f))
                addView(play, Glass.lp(ctx.dp(64), ctx.dp(64)))
                setOnClickListener { shell.show(CarShell.Screen.MUSIC) }
            }
            return bindOnAttach(root, Parts(art, title, artist, play, null, null))
        }

        // Full player: blurred-look cover backdrop, app name, big cover, title, controls along the bottom.
        val bg = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0.35f }
        val app = Glass.text(ctx, "", 16f, Glass.TEXT_DIM).apply { maxLines = 1 }
        val col = Glass.vbox(ctx, Gravity.CENTER_HORIZONTAL).apply {
            setPadding(ctx.dp(28), ctx.dp(20), ctx.dp(28), ctx.dp(20))
            addView(Glass.hbox(ctx).apply {
                addView(Glass.icon(ctx, R.drawable.ic_music, 20f, Glass.PINK))
                addView(app.apply { setPadding(ctx.dp(10), 0, 0, 0) })
            }, Glass.lp(Glass.MATCH, Glass.WRAP))
            // cover takes the free height, stays square
            addView(FrameLayout(ctx).apply {
                addView(SquareFrame(ctx).apply { addView(art, FrameLayout.LayoutParams(-1, -1)) },
                    FrameLayout.LayoutParams(-2, -1, Gravity.CENTER))
            }, Glass.lp(Glass.MATCH, 0, 1f).apply { setMargins(0, ctx.dp(16), 0, ctx.dp(16)) })
            addView(title.apply { gravity = Gravity.CENTER }, Glass.lp(Glass.MATCH, Glass.WRAP))
            addView(artist.apply { gravity = Gravity.CENTER; setPadding(0, ctx.dp(6), 0, 0) }, Glass.lp(Glass.MATCH, Glass.WRAP))
            addView(Glass.hbox(ctx, Gravity.CENTER).apply {
                setPadding(0, ctx.dp(18), 0, 0)
                addView(control(shell, R.drawable.ic_prev, true) { MediaHub.previous() }, Glass.lp(ctx.dp(88), ctx.dp(88)))
                addView(play.apply { background = Glass.panel(ctx, 56, strong = true) }, Glass.lp(ctx.dp(112), ctx.dp(112)).apply { setMargins(ctx.dp(28), 0, ctx.dp(28), 0) })
                addView(control(shell, R.drawable.ic_next, true) { MediaHub.next() }, Glass.lp(ctx.dp(88), ctx.dp(88)))
            }, Glass.lp(Glass.MATCH, Glass.WRAP))
        }
        val root = FrameLayout(ctx).apply {
            background = Glass.panel(ctx, 30); rounded(this, 30)
            addView(bg, FrameLayout.LayoutParams(-1, -1))
            addView(View(ctx).apply { setBackgroundColor(0x99101428.toInt()) }, FrameLayout.LayoutParams(-1, -1))
            addView(col, FrameLayout.LayoutParams(-1, -1))
        }
        return bindOnAttach(root, Parts(art, title, artist, play, app, bg))
    }

    /** Keeps the cover square: width follows the height it gets. */
    private class SquareFrame(ctx: android.content.Context) : FrameLayout(ctx) {
        override fun onMeasure(w: Int, h: Int) {
            val s = minOf(MeasureSpec.getSize(h), MeasureSpec.getSize(w).takeIf { it > 0 } ?: Int.MAX_VALUE)
            val spec = MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY)
            super.onMeasure(spec, spec)
        }
    }

    private fun bindOnAttach(root: View, parts: Parts): View {
        val listener: (MediaHub.NowPlaying?) -> Unit = { bind(parts, it) }
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { MediaHub.onChange += listener; bind(parts, MediaHub.current) }
            override fun onViewDetachedFromWindow(v: View) { MediaHub.onChange -= listener }
        })
        return root
    }

    private fun control(shell: CarShell, g: Int, big: Boolean, onClick: () -> Unit) =
        Glass.icon(shell.ctx, g, if (big) 40f else 22f, Glass.TEXT).apply { Glass.pressable(this, if (big) 56 else 28, onClick = onClick) }

    private fun bind(p: Parts, np: MediaHub.NowPlaying?) {
        p.title.text = np?.title?.ifEmpty { null } ?: "Nichts läuft"
        p.artist.text = np?.artist ?: "Musik antippen zum Starten"
        p.play.set(if (np?.playing == true) R.drawable.ic_pause else R.drawable.ic_play)
        p.app?.text = np?.app?.ifEmpty { null } ?: "Medien"
        if (np?.art != null) { p.art.setImageBitmap(np.art); p.bg?.setImageBitmap(np.art) } else { p.art.setImageDrawable(null); p.bg?.setImageDrawable(null) }
    }
}
