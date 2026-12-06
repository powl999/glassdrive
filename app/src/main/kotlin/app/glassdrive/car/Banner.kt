package app.glassdrive.car

import app.glassdrive.R
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import app.glassdrive.car.Glass.dp
import app.glassdrive.notify.NotificationHub

/** Glass banner for a fresh notification, slides in at the top for 8 seconds. */
class Banner(private val shell: CarShell) {
    private val ctx = shell.ctx
    private val main = Handler(Looper.getMainLooper())
    private val glyph = Glass.icon(ctx, R.drawable.ic_chat, 30f, Glass.YELLOW)
    private val title = Glass.text(ctx, "", 18f, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val body = Glass.text(ctx, "", 16f, Glass.TEXT_DIM).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val actions = Glass.hbox(ctx)
    private var item: NotificationHub.Item? = null
    private val hide = Runnable { dismiss() }

    /** Thin bar at the bottom of the banner that drains over its lifetime, so it reads as temporary. */
    private val countdown = View(ctx).apply { setBackgroundColor(Glass.withAlpha(Glass.TEXT, 0xB0)) }

    private val content: View = Glass.hbox(ctx).apply {
        setPadding(ctx.dp(18), ctx.dp(14), ctx.dp(18), ctx.dp(14))
        addView(glyph, Glass.lp(ctx.dp(52), ctx.dp(52)))
        addView(Glass.vbox(ctx).apply {
            setPadding(ctx.dp(12), 0, ctx.dp(8), 0)
            addView(title); addView(body.apply { setPadding(0, ctx.dp(4), 0, 0) })
        }, Glass.lp(0, Glass.WRAP, 1f))
        addView(actions)
    }

    val view: View = Glass.vbox(ctx).apply {
        background = Glass.overlay(ctx, 28)
        clipToOutline = true
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, ctx.dp(28).toFloat())
        }
        elevation = ctx.dp(12).toFloat()
        addView(content, Glass.lp(Glass.MATCH, Glass.WRAP))
        addView(countdown, Glass.lp(Glass.MATCH, ctx.dp(3)))
        visibility = View.GONE
        setOnClickListener { open() }
    }

    fun show(it: NotificationHub.Item) {
        item = it
        glyph.set(if (it.isMessage) R.drawable.ic_chat else R.drawable.ic_bell, if (it.isMessage) Glass.YELLOW else Glass.GREEN)
        title.text = if (it.isMessage) it.title else "${it.app} · ${it.title}"
        body.text = it.text
        actions.removeAllViews()
        if (it.isCall) {
            actions.addView(button("Annehmen") { runCatching { it.answer?.actionIntent?.send() }; dismiss() })
            actions.addView(button("Ablehnen") { runCatching { it.decline?.actionIntent?.send() }; dismiss() })
        } else if (it.isMessage) {
            actions.addView(button("Vorlesen") { Speech.say(ctx, "${it.title} schreibt: ${it.text}") })
            if (it.canReply) actions.addView(button("Antworten") { dismiss(); InboxScreens.selected = it.key; shell.show(CarShell.Screen.MESSAGES) })
        }
        reveal()
        shell.log("banner: ${it.app} ${it.title}")
    }

    /** Non-notification alert (speed camera, ...); tapping opens [target]. */
    fun alert(icon: Int, tint: Int, titleText: String, text: String, target: CarShell.Screen?) {
        item = null
        alertTarget = target
        glyph.set(icon, tint)
        title.text = titleText
        body.text = text
        actions.removeAllViews()
        reveal()
    }

    private var alertTarget: CarShell.Screen? = null

    private fun reveal() {
        main.removeCallbacks(hide)
        if (view.visibility != View.VISIBLE || view.alpha < 1f) {
            view.visibility = View.VISIBLE
            view.translationY = -ctx.dp(140).toFloat(); view.alpha = 0f
            view.animate().translationY(0f).alpha(1f).setDuration(260).start()
        }
        // drain the countdown bar from full to empty over the banner's life
        countdown.animate().cancel()
        countdown.scaleX = 1f; countdown.pivotX = 0f
        countdown.animate().scaleX(0f).setDuration(BANNER_MS).setInterpolator(android.view.animation.LinearInterpolator()).start()
        main.postDelayed(hide, BANNER_MS)
    }

    private fun button(label: String, onClick: () -> Unit) = Glass.text(ctx, label, 15f, bold = true).apply {
        gravity = Gravity.CENTER
        setPadding(ctx.dp(16), ctx.dp(10), ctx.dp(16), ctx.dp(10))
        Glass.pressable(this, 18, onClick = onClick)
        layoutParams = LinearLayout.LayoutParams(Glass.WRAP, Glass.WRAP).apply { marginStart = ctx.dp(8) }
    }

    private fun open() {
        val it = item ?: run { dismiss(); alertTarget?.let(shell::show); return }
        dismiss()
        // a call banner is acted on via its Annehmen/Ablehnen buttons; tapping it should not
        // jump to the messages inbox. Fire the call's own intent if it has one, else do nothing.
        if (it.isCall) { runCatching { it.contentIntent?.send() }; return }
        if (it.isMessage) InboxScreens.selected = it.key
        shell.show(CarShell.Screen.MESSAGES)
    }

    fun dismiss() {
        main.removeCallbacks(hide)
        countdown.animate().cancel()
        view.animate().translationY(-ctx.dp(140).toFloat()).alpha(0f).setDuration(220)
            .withEndAction { view.visibility = View.GONE }.start()
    }

    fun dispose() = main.removeCallbacks(hide)

    companion object { const val BANNER_MS = 8000L }
}
