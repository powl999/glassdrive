package app.glassdrive.car

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import android.telecom.TelecomManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.view.Gravity
import android.view.View
import android.widget.Chronometer
import android.widget.FrameLayout
import app.glassdrive.R
import app.glassdrive.car.Glass.dp
import app.glassdrive.notify.NotificationHub

/**
 * Phone calls in the car: an overlay that appears by itself while the phone rings or a call is
 * active (TelephonyCallback), with answer / decline / hang up through TelecomManager.
 * The phone's own call screen keeps working as usual.
 */
object CallScreen {
    /** Last call state; [state] can be forced by tests (PreviewActivity `--es call ringing|Name`). */
    var state = TelephonyManager.CALL_STATE_IDLE
        private set

    fun install(shell: CarShell): () -> Unit {
        val ctx = shell.ctx
        var overlay: View? = null
        fun update() {
            overlay?.let { shell.root.removeView(it) }
            overlay = null
            if (state == TelephonyManager.CALL_STATE_IDLE) return
            overlay = view(shell).also { shell.root.addView(it, FrameLayout.LayoutParams(-1, -1)) }
        }
        val onCall = { update() }
        val set = { s: Int -> shell.root.post { if (s != state) shell.log("call state $s"); state = s; update() }; Unit }
        sets += set
        NotificationHub.onCall += onCall
        val tm = ctx.getSystemService(TelephonyManager::class.java)
        val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
            override fun onCallStateChanged(s: Int) { set(s) }
        }
        val listening = granted(ctx, Manifest.permission.READ_PHONE_STATE) &&
            runCatching { tm.registerTelephonyCallback(ctx.mainExecutor, cb) }.onFailure { shell.log("call listener: $it") }.isSuccess
        shell.log("call listener ${if (listening) "on" else "off (READ_PHONE_STATE missing)"}")
        return { NotificationHub.onCall -= onCall; if (listening) tm.unregisterTelephonyCallback(cb); sets -= set }
    }

    private val sets = LinkedHashSet<(Int) -> Unit>()

    /** Test hook: pretend a call state ("ringing", "active", "idle"). */
    fun simulate(s: String) = (when (s) {
        "ringing" -> TelephonyManager.CALL_STATE_RINGING
        "active" -> TelephonyManager.CALL_STATE_OFFHOOK
        else -> TelephonyManager.CALL_STATE_IDLE
    }).let { v -> sets.toList().forEach { it(v) } }

    private fun granted(ctx: android.content.Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun view(shell: CarShell): View {
        val ctx = shell.ctx
        val ringing = state == TelephonyManager.CALL_STATE_RINGING
        val telecom = ctx.getSystemService(TelecomManager::class.java)
        val canControl = granted(ctx, Manifest.permission.ANSWER_PHONE_CALLS)
        val card = Glass.vbox(ctx, Gravity.CENTER_HORIZONTAL).apply {
            background = Glass.overlay(ctx, 36)
            setPadding(ctx.dp(40), ctx.dp(32), ctx.dp(40), ctx.dp(32))
            addView(Glass.icon(ctx, R.drawable.ic_phone, 56f, Glass.GREEN))
            addView(Glass.text(ctx, NotificationHub.caller ?: "Anruf", 34f, light = true).apply {
                gravity = Gravity.CENTER; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, ctx.dp(14), 0, 0)
            })
            addView(if (ringing) Glass.text(ctx, "Eingehender Anruf", 20f, Glass.TEXT_DIM).apply { setPadding(0, ctx.dp(8), 0, 0) }
            else Chronometer(ctx).apply { base = SystemClock.elapsedRealtime(); textSize = 22f; setTextColor(Glass.TEXT_DIM); start(); setPadding(0, ctx.dp(8), 0, 0) })
            addView(Glass.hbox(ctx, Gravity.CENTER).apply {
                setPadding(0, ctx.dp(30), 0, 0)
                if (ringing) addView(action(shell, R.drawable.ic_phone, Glass.GREEN, "Annehmen") {
                    if (canControl) runCatching { telecom.acceptRingingCall() }.onFailure { shell.log("answer: $it") }
                    shell.log("call: answer")
                }, Glass.lp(ctx.dp(140), Glass.WRAP).apply { marginEnd = ctx.dp(48) })
                addView(action(shell, R.drawable.ic_call_end, Glass.RED, if (ringing) "Ablehnen" else "Auflegen") {
                    if (canControl) runCatching { telecom.endCall() }.onFailure { shell.log("end call: $it") }
                    shell.log("call: end")
                }, Glass.lp(ctx.dp(140), Glass.WRAP))
            })
            if (!canControl) addView(Glass.text(ctx, "Annehmen/Auflegen braucht die Berechtigung „Anrufe annehmen“", 14f, Glass.TEXT_DIM).apply { setPadding(0, ctx.dp(16), 0, 0) })
        }
        return FrameLayout(ctx).apply {
            setBackgroundColor(0x99000000.toInt()); isClickable = true
            addView(card, FrameLayout.LayoutParams(ctx.dp(620), Glass.WRAP, Gravity.CENTER))
        }
    }

    /** Round 96 dp button with a label below. */
    private fun action(shell: CarShell, icon: Int, tint: Int, label: String, onClick: () -> Unit) = Glass.vbox(shell.ctx, Gravity.CENTER_HORIZONTAL).apply {
        val ctx = shell.ctx
        addView(Glass.icon(ctx, icon, 40f, android.graphics.Color.WHITE).apply {
            Glass.pressable(this, 48, onClick = onClick)
            background = Glass.panel(ctx, 48, strong = true, tint = tint)
        }, Glass.lp(ctx.dp(96), ctx.dp(96)))
        addView(Glass.text(ctx, label, 17f, bold = true).apply { gravity = Gravity.CENTER; setPadding(0, ctx.dp(10), 0, 0) })
    }
}
