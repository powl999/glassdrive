package app.glassdrive.car

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import app.glassdrive.R
import app.glassdrive.core.design.Tokens
import app.glassdrive.core.design.Tokens.Space
import app.glassdrive.phone.CallState
import app.glassdrive.ui.GlassButton
import app.glassdrive.ui.GlassDrawable
import app.glassdrive.ui.GlassPanel
import app.glassdrive.ui.Label
import app.glassdrive.ui.dp
import app.glassdrive.ui.roundButton

/** Floating bar while a call rings or runs: who, time, answer / mute / hang up. */
@SuppressLint("ViewConstructor")
class CallBar(ctx: Context) : GlassPanel(ctx, Tokens.Radius.PILL, GlassDrawable.Tone.FLOAT) {
    private val who = Label(ctx, Tokens.Type.HEADLINE).apply { maxLines = 1 }
    private val time = Label(ctx, Tokens.Type.NUMERIC, Label.Role.SECONDARY)
    private val answer = roundButton(ctx, R.drawable.gd_phone, Tokens.Touch.MAIN, GlassButton.Style.PRIMARY) { CallState.answer(context) }
    private val mute = roundButton(ctx, R.drawable.gd_mic_off, Tokens.Touch.MAIN, GlassButton.Style.SECONDARY) {
        CallState.toggleMute(context); refresh()
    }
    private val hang = roundButton(ctx, R.drawable.gd_close, Tokens.Touch.MAIN, GlassButton.Style.SECONDARY) { CallState.hangUp(context) }
    private var unobserve: (() -> Unit)? = null
    private val tick = object : Runnable { override fun run() { CallState.poll(); refresh(); if (CallState.phase != CallState.Phase.IDLE) postDelayed(this, 1000) } }

    init {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(Space.L), ctx.dp(Space.S), ctx.dp(Space.S), ctx.dp(Space.S))
        }
        val text = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        text.addView(who); text.addView(time)
        row.addView(text, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = ctx.dp(Space.M) })
        for (b in listOf(answer, mute, hang)) row.addView(b, LinearLayout.LayoutParams(ctx.dp(Tokens.Touch.MAIN), ctx.dp(Tokens.Touch.MAIN)).apply { leftMargin = ctx.dp(Space.S) })
        addView(row, LayoutParams(-1, -2))
        visibility = View.GONE
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        unobserve = CallState.observe { removeCallbacks(tick); post(tick) }
        post(tick)
    }

    override fun onDetachedFromWindow() { unobserve?.invoke(); removeCallbacks(tick); super.onDetachedFromWindow() }

    private fun refresh() {
        val p = CallState.phase
        visibility = if (p == CallState.Phase.IDLE) View.GONE else View.VISIBLE
        if (p == CallState.Phase.IDLE) return
        who.text = CallState.who.ifEmpty { if (p == CallState.Phase.RINGING) "Anruf" else "Telefonat" }
        val s = (SystemClock.elapsedRealtime() - CallState.since) / 1000
        time.text = if (p == CallState.Phase.RINGING) "klingelt" else "%d:%02d".format(s / 60, s % 60)
        answer.visibility = if (p == CallState.Phase.RINGING) View.VISIBLE else View.GONE
        mute.visibility = if (p == CallState.Phase.ACTIVE) View.VISIBLE else View.GONE
        mute.selectedState = CallState.muted(context)
    }
}
