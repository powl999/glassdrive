package app.glassdrive.car

import android.annotation.SuppressLint
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.glassdrive.R
import app.glassdrive.core.design.Tokens
import app.glassdrive.core.design.Tokens.Space
import app.glassdrive.core.notify.NotifyRules.Shown
import app.glassdrive.notify.NotifyHub
import app.glassdrive.ui.GlassButton
import app.glassdrive.ui.GlassDrawable
import app.glassdrive.ui.GlassPanel
import app.glassdrive.ui.Label
import app.glassdrive.ui.Theme
import app.glassdrive.ui.dp
import app.glassdrive.ui.pressable
import app.glassdrive.ui.roundButton

/**
 * New message banner at the top of the page area: 8 s, then it slides away. Swipe up or sideways
 * to dismiss it (the message stays in the list), tap to open it, reply button where the app
 * allows a reply. A newer message replaces the banner.
 */
@SuppressLint("ViewConstructor")
class Banner(private val shell: CarShell) {
    private val ctx = shell.context
    private var current: View? = null
    private val hideRun = Runnable { hide() }

    fun show(m: NotifyHub.Msg) {
        val layer = shell.bannerLayer
        current?.let { old -> layer.removeView(old) }
        layer.removeCallbacks(hideRun)
        val shown = shownFor(ctx, m)

        val card = GlassPanel(ctx, Tokens.Radius.L, GlassDrawable.Tone.FLOAT)
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(Space.M), ctx.dp(Space.M), ctx.dp(Space.M), ctx.dp(Space.M))
        }
        row.addView(MsgAvatar(ctx, 52).apply { set(m, shown) }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ctx.dp(Space.M) })
        val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(Label(ctx, Tokens.Type.CAPTION, Label.Role.SECONDARY).oneLine().apply { text = if (shown == Shown.APP) "jetzt" else "${m.app} · jetzt" })
        texts.addView(Label(ctx, Tokens.Type.HEADLINE).oneLine().apply { text = headline(m, shown) })
        texts.addView(Label(ctx, Tokens.Type.BODY, Label.Role.SECONDARY).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; text = preview(m, shown) })
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        if (m.canReply && shown != Shown.APP) {
            row.addView(roundButton(ctx, R.drawable.gd_reply, Tokens.Touch.MAIN) { hide(); shell.openMessage(m.key, reply = true) },
                LinearLayout.LayoutParams(ctx.dp(Tokens.Touch.MAIN), ctx.dp(Tokens.Touch.MAIN)).apply { leftMargin = ctx.dp(Space.S) })
        }
        row.addView(roundButton(ctx, R.drawable.gd_close, Tokens.Touch.MAIN, GlassButton.Style.QUIET) { hide() },
            LinearLayout.LayoutParams(ctx.dp(Tokens.Touch.MAIN), ctx.dp(Tokens.Touch.MAIN)).apply { leftMargin = ctx.dp(Space.XS) })
        val body = FrameLayout(ctx)
        body.addView(row, FrameLayout.LayoutParams(-1, -2))
        // countdown: a thin line that runs out with the banner
        val line = View(ctx).apply { setBackgroundColor(Theme.palette.accent); pivotX = 0f; alpha = 0.8f }
        body.addView(line, FrameLayout.LayoutParams(-1, ctx.dp(3), Gravity.BOTTOM).apply { setMargins(ctx.dp(Tokens.Radius.L), 0, ctx.dp(Tokens.Radius.L), 0) })
        card.addView(body)
        card.pressable(card.glass) { hide(); shell.openMessage(m.key, reply = false) }

        val swipe = SwipeAway(ctx, up = true) { remove() }
        swipe.addView(card, FrameLayout.LayoutParams(-1, -2))
        val width = minOf(ctx.dp(640), shell.width - ctx.dp(CarShell.RAIL_DP) - ctx.dp(Space.L) * 2)
        layer.addView(swipe, FrameLayout.LayoutParams(width, -2, Gravity.TOP or Gravity.START).apply {
            topMargin = ctx.dp(Space.S)
            leftMargin = ctx.dp(CarShell.RAIL_DP) + (shell.width - ctx.dp(CarShell.RAIL_DP) - width) / 2
        })
        current = swipe
        val anim = Theme.glass.backdrop
        swipe.translationY = -ctx.dp(120).toFloat(); swipe.alpha = 0f
        swipe.animate().translationY(0f).alpha(1f).setDuration(if (anim) Tokens.Motion.NORMAL else 0).setInterpolator(Theme.interpolator(Tokens.Motion.DECELERATE)).start()
        line.animate().scaleX(0f).setDuration(SHOW_MS).setInterpolator(null).start()
        layer.postDelayed(hideRun, SHOW_MS)
    }

    fun hide() {
        val v = current ?: return
        shell.bannerLayer.removeCallbacks(hideRun)
        v.animate().translationY(-v.height.toFloat() - ctx.dp(Space.L)).alpha(0f).setDuration(if (Theme.glass.backdrop) Tokens.Motion.NORMAL else 0)
            .withEndAction { if (current === v) remove() else shell.bannerLayer.removeView(v) }.start()
    }

    private fun remove() {
        current?.let { shell.bannerLayer.removeView(it) }
        current = null
    }

    companion object { const val SHOW_MS = 8_000L }
}
