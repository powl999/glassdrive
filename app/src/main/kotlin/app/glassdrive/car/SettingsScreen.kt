package app.glassdrive.car

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.ScrollView
import app.glassdrive.apps.CarAppView
import app.glassdrive.blitzer.CameraWarner
import app.glassdrive.car.Glass.dp
import app.glassdrive.notify.NotificationHub

/** Car settings: switches kept in SharedPreferences, plus a status overview. */
object SettingsScreen {
    private const val PREFS = "car_settings"
    const val BANNERS = "banners"
    const val READ_ALOUD = "read_aloud"
    const val CAMERAS = "cameras"

    private val DEFAULTS = mapOf(BANNERS to true, READ_ALOUD to false, CAMERAS to true)

    fun enabled(ctx: Context, key: String, default: Boolean = DEFAULTS[key] ?: true) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(key, default)

    private fun set(ctx: Context, key: String, v: Boolean) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(key, v).apply()

    /** Choices: key to (value to label); the first value is the default. */
    const val MAIN_VIEW = "main_view"
    const val SIDE = "side"
    const val START = "start"
    private val CHOICES = linkedMapOf(
        MAIN_VIEW to listOf("maps" to "Google Maps", "blitzer" to "Blitzer.de"),
        SIDE to listOf("left" to "Links", "right" to "Rechts"),
        START to listOf("home" to "Home", "split" to "Karte"),
    )

    fun choice(ctx: Context, key: String): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key, null) ?: CHOICES.getValue(key).first().first

    fun view(shell: CarShell): View {
        val ctx = shell.ctx
        val col = Glass.vbox(ctx).apply { setPadding(ctx.dp(22), ctx.dp(18), ctx.dp(22), ctx.dp(18)) }
        col.addView(Glass.text(ctx, "Einstellungen", 28f, light = true))
        col.addView(toggle(shell, "Banner für neue Mitteilungen", "8 Sekunden oben einblenden", BANNERS, false))
        col.addView(toggle(shell, "Nachrichten automatisch vorlesen", "Neue Nachrichten werden angesagt", READ_ALOUD, false))
        col.addView(toggle(shell, "Blitzer-Warner", "Warnung mit Banner und Ansage", CAMERAS, true) { on ->
            if (on) CameraWarner.start(ctx) else CameraWarner.stop()
        })
        col.addView(choiceRow(shell, "Große Ansicht", "Neben Medien und Nachrichten", MAIN_VIEW))
        col.addView(choiceRow(shell, "Seitenspalte", "Medienkarte links ist näher am Fahrer", SIDE))
        col.addView(choiceRow(shell, "Startbildschirm", "Beim Verbinden zeigen", START))
        col.addView(Glass.text(ctx, "Status", 20f, light = true).apply { setPadding(0, ctx.dp(22), 0, ctx.dp(4)) })
        val melo = CarAppView.findMelo(ctx, true)
        listOf(
            "Mitteilungszugriff" to if (NotificationHub.connected) "aktiv" else "fehlt (in der Handy-App erlauben)",
            "Melo" to (melo?.packageName ?: "nicht installiert"),
            "Blitzer" to CameraWarner.state.status,
        ).forEach { (k, v) ->
            col.addView(Glass.hbox(ctx).apply {
                setPadding(0, ctx.dp(8), 0, 0)
                addView(Glass.text(ctx, k, 17f), Glass.lp(ctx.dp(260), Glass.WRAP))
                addView(Glass.text(ctx, v, 17f, Glass.TEXT_DIM))
            })
        }
        return ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(col) }
    }

    /** Segmented choice; changing the split layout rebuilds it (hosted apps keep running on their displays). */
    private fun choiceRow(shell: CarShell, title: String, sub: String, key: String): View {
        val ctx = shell.ctx
        val pills = Glass.hbox(ctx)
        fun bind() {
            pills.removeAllViews()
            CHOICES.getValue(key).forEach { (v, label) ->
                val on = choice(ctx, key) == v
                pills.addView(Glass.text(ctx, label, 16f, bold = true).apply {
                    gravity = Gravity.CENTER; setPadding(ctx.dp(18), 0, ctx.dp(18), 0)
                    Glass.pressable(this, 18, strong = on) {
                        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(key, v).apply()
                        shell.log("setting $key = $v")
                        if (key != START) shell.invalidate(CarShell.Screen.SPLIT)
                        bind()
                    }
                    if (on) background = Glass.panel(ctx, 18, strong = true, tint = Glass.GREEN)
                }, Glass.lp(Glass.WRAP, ctx.dp(56)).apply { marginStart = ctx.dp(8) })
            }
        }
        bind()
        return Glass.hbox(ctx).apply {
            setPadding(ctx.dp(18), ctx.dp(10), ctx.dp(14), ctx.dp(10))
            background = Glass.panel(ctx, 22)
            addView(Glass.vbox(ctx).apply {
                addView(Glass.text(ctx, title, 18f, bold = true))
                addView(Glass.text(ctx, sub, 14f, Glass.TEXT_DIM).apply { setPadding(0, ctx.dp(4), 0, 0) })
            }, Glass.lp(0, Glass.WRAP, 1f))
            addView(pills)
            layoutParams = android.widget.LinearLayout.LayoutParams(Glass.MATCH, Glass.WRAP).apply { topMargin = ctx.dp(12) }
        }
    }

    private fun toggle(shell: CarShell, title: String, sub: String, key: String, cameras: Boolean, onChange: (Boolean) -> Unit = {}): View {
        val ctx = shell.ctx
        val state = Glass.text(ctx, "", 16f, bold = true).apply { gravity = Gravity.CENTER; setPadding(ctx.dp(18), ctx.dp(10), ctx.dp(18), ctx.dp(10)) }
        fun bind() {
            val on = if (cameras) CameraWarner.state.enabled else enabled(ctx, key)
            state.text = if (on) "An" else "Aus"
            state.background = Glass.panel(ctx, 18, strong = on, tint = if (on) Glass.GREEN else android.graphics.Color.WHITE)
        }
        bind()
        return Glass.hbox(ctx).apply {
            setPadding(ctx.dp(18), ctx.dp(14), ctx.dp(14), ctx.dp(14))
            addView(Glass.vbox(ctx).apply {
                addView(Glass.text(ctx, title, 18f, bold = true))
                addView(Glass.text(ctx, sub, 14f, Glass.TEXT_DIM).apply { setPadding(0, ctx.dp(4), 0, 0) })
            }, Glass.lp(0, Glass.WRAP, 1f))
            addView(state, Glass.lp(ctx.dp(84), Glass.WRAP))
            Glass.pressable(this, 22) {
                val on = !(if (cameras) CameraWarner.state.enabled else enabled(ctx, key))
                set(ctx, key, on); onChange(on); bind()
                postDelayed({ bind() }, 300)
            }
            layoutParams = android.widget.LinearLayout.LayoutParams(Glass.MATCH, Glass.WRAP).apply { topMargin = ctx.dp(12) }
        }
    }
}
