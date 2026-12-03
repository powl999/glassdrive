package app.glassdrive.car

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Spinner
import app.glassdrive.R
import app.glassdrive.car.Glass.dp

object SettingsScreen {
    const val BANNERS = "glassdrive_banners"
    const val READ_ALOUD = "glassdrive_read_aloud"
    const val CAMERAS = "glassdrive_cameras"
    const val START_SCREEN = "glassdrive_start_screen"

    private val DEFAULTS = mapOf(
        BANNERS to true,
        READ_ALOUD to false,
        CAMERAS to true,
        START_SCREEN to "large"
    )

    internal fun enabled(ctx: Context, key: String): Boolean {
        val cur = get(ctx, key)
        return when (cur) {
            is Boolean -> cur
            else -> DEFAULTS[key] as? Boolean ?: false
        }
    }

    private fun get(ctx: Context, key: String): Any? {
        return ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).run {
            when (DEFAULTS[key]) {
                is Boolean -> getBoolean(key, DEFAULTS[key] as? Boolean ?: false)
                is String -> getString(key, DEFAULTS[key] as String)
                else -> null
            }
        }
    }

    internal fun set(ctx: Context, key: String, value: Any?) {
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).run {
            when (value) {
                is Boolean -> edit().putBoolean(key, value).apply()
                is String -> edit().putString(key, value).apply()
            }
        }
    }

    fun view(shell: CarShell): View {
        val ctx = shell.ctx
        val col = Glass.vbox(ctx).apply { setPadding(ctx.dp(22), ctx.dp(18), ctx.dp(22), ctx.dp(18)) }
        col.addView(Glass.text(ctx, "Einstellungen", 28f, light = true))

        col.addView(startScreenConfig(shell), Glass.lp(Glass.MATCH, Glass.WRAP).apply { topMargin = ctx.dp(12) })
        col.addView(toggle(shell, "Banner für neue Mitteilungen", "8 Sekunden oben einblenden", BANNERS, true))
        col.addView(toggle(shell, "Nachrichten automatisch vorlesen", "Neue Nachrichten werden angesagt", READ_ALOUD, false))
        col.addView(toggle(shell, "Mitteilungszentrale slide-in", "Klappt beim Tippen auf", "collapsible_notif", true))
        col.addView(toggle(shell, "Blitzer-Warner", "Warnung mit Banner und Ansage", CAMERAS, true) { on ->
            if (on) CameraWarner.start(ctx); else CameraWarner.stop()
        })

        col.addView(Glass.text(ctx, "Status", 20f, light = true).apply { setPadding(0, ctx.dp(22), 0, ctx.dp(4)) })
        col.addView(statusView(shell), Glass.lp(Glass.MATCH, Glass.WRAP))
        return col
    }

    private fun toggle(shell: CarShell, title: String, hint: String, key: String, default: Boolean, onChange: ((Boolean) -> Unit)? = null): View {
        val ctx = shell.ctx
        val cur = get(ctx, key) as? Boolean ?: false
        val row = Glass.hbox(ctx).apply { setPadding(ctx.dp(16), ctx.dp(14), ctx.dp(16), ctx.dp(14)); background = Glass.panel(ctx, 28) }
        
        row.addView(Glass.text(ctx, title, 18f), Glass.lp(0, Glass.WRAP, 1f).apply { marginEnd = ctx.dp(8) })
        row.addView(Glass.hbox(ctx).apply {
            val sw = android.widget.Switch(ctx).apply { isChecked = cur; setPadding(ctx.dp(8), 0, ctx.dp(8), 0) }
            Glass.pressable(sw, 22) { 
                val now = !sw.isChecked
                sw.isChecked = now
                set(ctx, key, now)
                onChange?.invoke(now)
            }
            addView(sw)
        }, Glass.lp(Glass.WRAP, Glass.WRAP))

        return row
    }

    private fun startScreenConfig(shell: CarShell): View {
        val ctx = shell.ctx
        val row = Glass.hbox(ctx).apply { 
            setPadding(ctx.dp(16), ctx.dp(14), ctx.dp(16), ctx.dp(14))
            background = Glass.panel(ctx, 28)
            
            addView(Glass.text(ctx, "Startscreen-Typ:", 18f, bold = true).apply { setPadding(0, 0, ctx.dp(12), 0) })
            
            val currentType = get(ctx, START_SCREEN) as? String ?: "large"
            val idx = when (currentType) { "media" -> 1; "small" -> 2; else -> 0 }
            
            val spinner = Spinner(ctx).apply {
                adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_item, 
                    arrayOf("Blitzer.de groß", "Medien links", "Navigation klein"))
                setSelection(idx)
                onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(p0: AdapterView<*>?, p1: View?, p2: Int, p3: Long) {
                        val type = when (p2) { 0 -> "large"; 1 -> "media"; 2 -> "small"; else -> "large" }
                        set(ctx, START_SCREEN, type)
                        Handler(Looper.getMainLooper()).post { 
                            shell.root.post { SplitScreen.mainPane = null } 
                        }
                    }
                    override fun onNothingSelected(p0: AdapterView<*>?) {}
                }
            }
            addView(spinner, Glass.lp(0, Glass.WRAP).apply { marginStart = ctx.dp(8) })
        }
        return row
    }

    private fun statusView(shell: CarShell): View = Glass.vbox(shell.ctx).apply { /* placeholder */ }

    internal object CameraWarner {
        val cameras = emptyList<String>()
        fun start(ctx: Context) {}
        fun stop() {}
    }
}
