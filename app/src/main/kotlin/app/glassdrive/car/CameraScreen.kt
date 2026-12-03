package app.glassdrive.car

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import app.glassdrive.R
import app.glassdrive.blitzer.Camera
import app.glassdrive.blitzer.CameraWarner
import app.glassdrive.car.Glass.dp

/** Speed-camera screen, split-layout card and warnings (banner + voice) for [CameraWarner]. */
object CameraScreen {
    var installed = false

    /** Hooks the warner into a car shell; returns an undo function. */
    fun install(shell: CarShell): () -> Unit {
        shell.factories[CarShell.Screen.CAMERAS] = ::view
        SplitScreen.cameraCard = ::card
        val warn = { cam: Camera, d: Int, stage: Int ->
            val limit = cam.maxspeed?.let { ", Tempo $it" } ?: ""
            val text = if (stage == 2) "Blitzer in ${round(d)} Metern$limit" else "Achtung, Blitzer in ${round(d)} Metern$limit"
            shell.banner.alert(R.drawable.ic_warning, if (stage == 2) Glass.RED else Glass.ORANGE, "Blitzer", text, CarShell.Screen.CAMERAS)
            Speech.say(shell.ctx, text)
            shell.log("camera warning: $text")
        }
        installed = true
        CameraWarner.onWarn += warn
        if (SettingsScreen.enabled(shell.ctx, SettingsScreen.CAMERAS)) CameraWarner.start(shell.ctx)
        return { 
            installed = false
            CameraWarner.onWarn -= warn 
        }
    }

    private fun round(d: Int) = if (d >= 100) d / 50 * 50 else d / 10 * 10

    fun view(shell: CarShell): View {
        val ctx = shell.ctx
        val ring = Glass.vbox(ctx, Gravity.CENTER).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x22FFFFFF); setStroke(ctx.dp(6), Glass.ORANGE) }
        }
        val big = Glass.text(ctx, "", 72f, light = true).apply { gravity = Gravity.CENTER }
        val unit = Glass.text(ctx, "", 20f, Glass.TEXT_DIM).apply { gravity = Gravity.CENTER }
        ring.addView(big); ring.addView(unit)
        val limit = Glass.text(ctx, "", 34f, android.graphics.Color.BLACK, bold = true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(android.graphics.Color.WHITE); setStroke(ctx.dp(9), Glass.RED) }
        }
        val title = Glass.text(ctx, "", 28f, light = true)
        val status = Glass.text(ctx, "", 17f, Glass.TEXT_DIM)
        val speed = Glass.text(ctx, "", 20f)
        val toggle = Glass.text(ctx, "", 17f, bold = true).apply { gravity = Gravity.CENTER; setPadding(ctx.dp(22), ctx.dp(14), ctx.dp(22), ctx.dp(14)) }
        Glass.pressable(toggle, 22) { if (CameraWarner.state.enabled) CameraWarner.stop() else CameraWarner.start(ctx) }

        val root = Glass.hbox(ctx, Gravity.CENTER).apply {
            setPadding(ctx.dp(40), ctx.dp(30), ctx.dp(40), ctx.dp(30))
            addView(ring, Glass.lp(ctx.dp(330), ctx.dp(330)))
            addView(Glass.vbox(ctx).apply {
                setPadding(ctx.dp(44), 0, 0, 0)
                addView(Glass.hbox(ctx).apply {
                    addView(limit, Glass.lp(ctx.dp(96), ctx.dp(96)))
                    addView(title.apply { setPadding(ctx.dp(20), 0, 0, 0) })
                })
                addView(speed.apply { setPadding(0, ctx.dp(24), 0, 0) })
                addView(status.apply { setPadding(0, ctx.dp(8), 0, 0) })
                addView(toggle, Glass.lp(Glass.WRAP, Glass.WRAP).apply { topMargin = ctx.dp(28) })
                addView(Glass.text(ctx, "Feste Blitzer: © OpenStreetMap-Mitwirkende (ODbL)", 14f, Glass.TEXT_DIM).apply { setPadding(0, ctx.dp(18), 0, 0) })
            }, Glass.lp(0, Glass.WRAP, 1f))
        }
        val bind = { s: CameraWarner.State ->
            val near = s.next != null
            big.text = if (near) "${round(s.distance)}" else "${s.speedKmh}"
            unit.text = if (near) "Meter" else "km/h"
            (ring.background as GradientDrawable).setStroke(ctx.dp(6), when (s.stage) { 2 -> Glass.RED; 1 -> Glass.ORANGE; else -> Glass.GREEN })
            limit.text = s.next?.maxspeed?.toString() ?: ""
            limit.visibility = if (s.next?.maxspeed != null) View.VISIBLE else View.GONE
            title.text = when { !s.enabled -> "Blitzer-Warner aus"; near -> "Blitzer voraus"; else -> "Freie Fahrt" }
            speed.text = if (s.hasFix) "${s.speedKmh} km/h" else "kein GPS-Signal"
            status.text = s.status
            toggle.text = if (s.enabled) "Ausschalten" else "Einschalten"
        }
        attach(root, bind)
        return root
    }

    fun card(shell: CarShell): View {
        val ctx = shell.ctx
        val icon = Glass.icon(ctx, R.drawable.ic_camera, 26f, Glass.ORANGE)
        val text = Glass.text(ctx, "", 16f, Glass.TEXT_DIM)
        val root = Glass.hbox(ctx).apply {
            setPadding(ctx.dp(16), ctx.dp(12), ctx.dp(16), ctx.dp(12))
            addView(icon); addView(text.apply { setPadding(ctx.dp(12), 0, 0, 0) })
            Glass.pressable(this, 24) { shell.show(CarShell.Screen.CAMERAS) }
        }
        attach(root) { s ->
            text.text = when {
                !s.enabled -> "Blitzer-Warner aus"
                s.next != null -> "Blitzer in ${round(s.distance)} m" + (s.next.maxspeed?.let { " · $it km/h" } ?: "")
                else -> "Keine Blitzer voraus · ${s.speedKmh} km/h"
            }
            text.setTextColor(if (s.stage > 0) Glass.TEXT else Glass.TEXT_DIM)
            icon.set(R.drawable.ic_camera, when (s.stage) { 2 -> Glass.RED; 1 -> Glass.ORANGE; else -> Glass.GREEN })
        }
        return root
    }

    private fun attach(v: View, bind: (CameraWarner.State) -> Unit) {
        v.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(x: View) { CameraWarner.onState += bind; bind(CameraWarner.state) }
            override fun onViewDetachedFromWindow(x: View) { CameraWarner.onState -= bind }
        })
    }

}
