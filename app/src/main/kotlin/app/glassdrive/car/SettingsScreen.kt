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
    private const val EXTRA_APPS = "extra_apps"

    private val DEFAULTS = mapOf(BANNERS to true, READ_ALOUD to false, CAMERAS to true)

    fun extraApps(ctx: Context): Set<String> =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(EXTRA_APPS, emptySet()) ?: emptySet()

    private fun toggleExtraApp(ctx: Context, pkg: String): Boolean {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val next = HashSet(prefs.getStringSet(EXTRA_APPS, emptySet()) ?: emptySet())
        val added = if (pkg in next) { next.remove(pkg); false } else { next.add(pkg); true }
        prefs.edit().putStringSet(EXTRA_APPS, next).apply()
        return added
    }

    fun enabled(ctx: Context, key: String, default: Boolean = DEFAULTS[key] ?: true) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(key, default)

    private fun set(ctx: Context, key: String, v: Boolean) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(key, v).apply()

    fun view(shell: CarShell): View {
        val ctx = shell.ctx
        val col = Glass.vbox(ctx).apply { setPadding(ctx.dp(22), ctx.dp(18), ctx.dp(22), ctx.dp(18)) }
        col.addView(Glass.text(ctx, "Einstellungen", 28f, light = true))
        col.addView(toggle(shell, "Banner für neue Mitteilungen", "8 Sekunden oben einblenden", BANNERS, false))
        col.addView(toggle(shell, "Nachrichten automatisch vorlesen", "Neue Nachrichten werden angesagt", READ_ALOUD, false))
        col.addView(toggle(shell, "Blitzer-Warner", "Warnung mit Banner und Ansage", CAMERAS, true) { on ->
            if (on) CameraWarner.start(ctx) else CameraWarner.stop()
        })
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
        col.addView(Glass.text(ctx, "Apps im Launcher", 20f, light = true).apply { setPadding(0, ctx.dp(22), 0, ctx.dp(6)) })
        val picker = Glass.vbox(ctx).apply { visibility = View.GONE }
        val expandBtn = Glass.text(ctx, "Weitere Handy-Apps hinzufügen ▾", 16f, bold = true).apply {
            setPadding(ctx.dp(18), ctx.dp(14), ctx.dp(18), ctx.dp(14))
            Glass.pressable(this, 20) {
                if (picker.visibility == View.VISIBLE) {
                    picker.visibility = View.GONE
                    text = "Weitere Handy-Apps hinzufügen ▾"
                } else {
                    if (picker.childCount == 0) populateApps(shell, picker)
                    picker.visibility = View.VISIBLE
                    text = "App-Liste ausblenden ▴"
                }
            }
        }
        col.addView(expandBtn, Glass.lp(Glass.MATCH, Glass.WRAP).apply { topMargin = ctx.dp(6) })
        col.addView(picker, Glass.lp(Glass.MATCH, Glass.WRAP).apply { topMargin = ctx.dp(8) })
        return ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(col) }
    }

    private fun populateApps(shell: CarShell, box: android.widget.LinearLayout) {
        val ctx = shell.ctx
        val pm = ctx.packageManager
        val intent = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        val installed = pm.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName }.distinct()
            .filter { it != ctx.packageName }
            .map { pkg -> pkg to runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg) }
            .sortedBy { it.second.lowercase() }
        installed.forEach { (pkg, label) ->
            val badge = Glass.text(ctx, "", 14f, bold = true).apply {
                gravity = Gravity.CENTER; setPadding(ctx.dp(14), ctx.dp(8), ctx.dp(14), ctx.dp(8))
            }
            fun bind(on: Boolean) {
                badge.text = if (on) "Im Launcher" else "Hinzufügen"
                badge.background = Glass.panel(ctx, 16, strong = on, tint = if (on) Glass.GREEN else android.graphics.Color.WHITE)
            }
            bind(pkg in extraApps(ctx))
            box.addView(Glass.hbox(ctx).apply {
                setPadding(ctx.dp(12), ctx.dp(10), ctx.dp(12), ctx.dp(10))
                addView(Glass.appGlassIcon(ctx, pkg, 42), Glass.lp(ctx.dp(42), ctx.dp(42)))
                addView(Glass.text(ctx, label, 16f).apply { setPadding(ctx.dp(12), 0, 0, 0) }, Glass.lp(0, Glass.WRAP, 1f))
                addView(badge)
                Glass.pressable(this, 18) {
                    bind(toggleExtraApp(ctx, pkg))
                    shell.invalidate(CarShell.Screen.MUSIC)
                }
            }, Glass.lp(Glass.MATCH, Glass.WRAP).apply { topMargin = ctx.dp(6) })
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
