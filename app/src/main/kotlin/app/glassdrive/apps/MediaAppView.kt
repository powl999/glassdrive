package app.glassdrive.apps

import android.content.ComponentName
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import app.glassdrive.R
import app.glassdrive.car.CarShell
import app.glassdrive.car.Glass
import app.glassdrive.car.Glass.dp
import app.glassdrive.car.NowPlayingCard

/**
 * A media app (Spotify, YouTube Music, …) like Android Auto shows it: browse tree from its
 * MediaBrowserService on the left, now playing on the right. Apps that refuse GlassDrive as a
 * browser client still get the now-playing controls of their media session.
 */
class MediaAppView(private val shell: CarShell, private val component: ComponentName, private val label: String) : LinearLayout(shell.ctx) {
    private val ctx = shell.ctx
    private val list = Glass.vbox(ctx)
    private val title = Glass.text(ctx, label, 24f, light = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    private val back = Glass.icon(ctx, R.drawable.ic_prev, 22f, Glass.TEXT)
    private val stack = ArrayList<Pair<String, String>>() // (mediaId, title)
    private var browser: MediaBrowser? = null
    private var controller: MediaController? = null

    init {
        orientation = HORIZONTAL
        setPadding(ctx.dp(16), ctx.dp(14), ctx.dp(16), ctx.dp(14))
        val left = Glass.vbox(ctx).apply {
            background = Glass.panel(ctx, 28)
            setPadding(ctx.dp(16), ctx.dp(14), ctx.dp(16), ctx.dp(14))
            addView(Glass.hbox(ctx).apply {
                addView(back, Glass.lp(ctx.dp(44), ctx.dp(44)))
                addView(title, Glass.lp(0, Glass.WRAP, 1f).apply { marginStart = ctx.dp(8) })
            })
            addView(ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(list) }, Glass.lp(Glass.MATCH, 0, 1f).apply { topMargin = ctx.dp(8) })
        }
        Glass.pressable(back, 22) { if (stack.size > 1) { browser?.unsubscribe(stack.removeAt(stack.size - 1).first); open(stack.last()) } }
        addView(left, Glass.lp(0, Glass.MATCH, 1.2f))
        addView(NowPlayingCard.full(shell), Glass.lp(0, Glass.MATCH, 1f))
        message("Verbinde mit $label …")
        connect()
    }

    private fun connect() {
        val b = MediaBrowser(ctx, component, object : MediaBrowser.ConnectionCallback() {
            override fun onConnected() {
                val br = browser ?: return
                controller = MediaController(ctx, br.sessionToken)
                shell.log("media app $label: root ${br.root}")
                stack.clear(); stack += br.root to label
                open(stack.last())
            }
            override fun onConnectionFailed() {
                shell.log("media app $label refused the browser connection")
                message("$label zeigt GlassDrive seine Bibliothek nicht.\nWiedergabe rechts steuern, oder „spiele …“ sagen.")
            }
            override fun onConnectionSuspended() { message("$label getrennt") }
        }, Bundle().apply {
            putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", true)
            putInt("android.media.browse.AUTO_MEDIA_BROWSE_ROOT_HINTS_KEY_ROOT_CHILDREN_LIMIT", 8)
        })
        browser = b
        runCatching { b.connect() }.onFailure { message("$label: ${it.message}") }
    }

    private fun open(node: Pair<String, String>) {
        title.text = node.second
        back.visibility = if (stack.size > 1) View.VISIBLE else View.INVISIBLE
        message("Lade …")
        browser?.subscribe(node.first, object : MediaBrowser.SubscriptionCallback() {
            override fun onChildrenLoaded(parentId: String, children: MutableList<MediaBrowser.MediaItem>) {
                list.removeAllViews()
                if (children.isEmpty()) message("Leer")
                children.forEach { list.addView(row(it), Glass.lp(Glass.MATCH, Glass.WRAP).apply { topMargin = ctx.dp(8) }) }
            }
            override fun onError(parentId: String) { message("$label liefert hier nichts") }
        })
    }

    private fun row(item: MediaBrowser.MediaItem): View {
        val d = item.description
        return Glass.hbox(ctx).apply {
            setPadding(ctx.dp(12), ctx.dp(10), ctx.dp(12), ctx.dp(10))
            addView(ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                d.iconBitmap?.let { setImageBitmap(it) } ?: setImageResource(if (item.isBrowsable) R.drawable.ic_music else R.drawable.ic_play)
                if (d.iconBitmap == null) imageTintList = android.content.res.ColorStateList.valueOf(Glass.PINK)
            }, Glass.lp(ctx.dp(48), ctx.dp(48)))
            addView(Glass.vbox(ctx).apply {
                setPadding(ctx.dp(12), 0, 0, 0)
                addView(Glass.text(ctx, d.title ?: "", 17f, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                d.subtitle?.let { addView(Glass.text(ctx, it, 14f, Glass.TEXT_DIM).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }) }
            }, Glass.lp(0, Glass.WRAP, 1f))
            Glass.pressable(this, 18) {
                val id = item.mediaId ?: return@pressable
                if (item.isBrowsable) { stack += id to (d.title?.toString() ?: label); open(stack.last()) }
                else { controller?.transportControls?.playFromMediaId(id, null); shell.log("media app $label: play $id") }
            }
        }
    }

    private fun message(s: String) {
        list.removeAllViews()
        list.addView(Glass.text(ctx, s, 17f, Glass.TEXT_DIM).apply { gravity = Gravity.START; setPadding(0, ctx.dp(12), 0, 0) })
    }

    override fun onDetachedFromWindow() { super.onDetachedFromWindow() }

    fun close() { runCatching { browser?.disconnect() } }
}
