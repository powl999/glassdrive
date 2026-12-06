package app.glassdrive

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import app.glassdrive.car.Glass
import app.glassdrive.car.Glass.dp
import app.glassdrive.link.CarLinkService

/** Phone companion screen: liquid-glass controls for CarLinkService, preview, permissions, and live log. */
class MainActivity : Activity() {

    private lateinit var logView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF1B253B.toInt()
        window.navigationBarColor = 0xFF06080D.toInt()

        logView = Glass.text(this, "", 12f, Glass.TEXT_DIM).apply {
            setTextIsSelectable(true)
            typeface = android.graphics.Typeface.MONOSPACE
        }
        val scroll = ScrollView(this).apply {
            background = Glass.panel(this@MainActivity, 22)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(logView)
        }

        val col = Glass.vbox(this).apply {
            setPadding(dp(20), dp(48), dp(20), dp(20))
            addView(Glass.text(this@MainActivity, "GlassDrive", 30f, light = true))
            addView(Glass.text(this@MainActivity, "Android Auto · Liquid Glass", 14f, Glass.TEXT_DIM).apply { setPadding(0, dp(2), 0, dp(16)) })
            addView(Glass.hbox(this@MainActivity).apply {
                addView(action("Start Car Link", Glass.GREEN) { startForegroundService(Intent(this@MainActivity, CarLinkService::class.java)) }, Glass.lp(0, Glass.WRAP, 1f).apply { marginEnd = dp(8) })
                addView(action("Stop", Glass.RED) { startService(Intent(this@MainActivity, CarLinkService::class.java).setAction(CarLinkService.ACTION_STOP)) }, Glass.lp(0, Glass.WRAP, 1f))
            }, Glass.lp(Glass.MATCH, Glass.WRAP))
            addView(action("Car screen preview", Glass.BLUE) { startActivity(Intent(this@MainActivity, PreviewActivity::class.java)) }, Glass.lp(Glass.MATCH, Glass.WRAP).apply { topMargin = dp(10) })
            addView(Glass.hbox(this@MainActivity).apply {
                addView(action("Shizuku erlauben") { app.glassdrive.maps.MapsHost.requestPermission() }, Glass.lp(0, Glass.WRAP, 1f).apply { marginEnd = dp(8) })
                addView(action("Mitteilungszugriff") { startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }, Glass.lp(0, Glass.WRAP, 1f))
            }, Glass.lp(Glass.MATCH, Glass.WRAP).apply { topMargin = dp(10) })
            addView(Glass.hbox(this@MainActivity).apply {
                addView(action("GlassDrive aktivieren", Glass.GREEN) { switchAndroidAuto(glassDrive = true) }, Glass.lp(0, Glass.WRAP, 1f).apply { marginEnd = dp(8) })
                addView(action("Android Auto aktivieren", Glass.BLUE) { switchAndroidAuto(glassDrive = false) }, Glass.lp(0, Glass.WRAP, 1f))
            }, Glass.lp(Glass.MATCH, Glass.WRAP).apply { topMargin = dp(10) })
            addView(Glass.text(this@MainActivity, "Live-Log", 14f, Glass.TEXT_DIM).apply { setPadding(0, dp(18), 0, dp(8)) })
            addView(scroll, Glass.lp(Glass.MATCH, 0, 1f))
        }

        setContentView(FrameLayout(this).apply {
            addView(Glass.backdrop(this@MainActivity), FrameLayout.LayoutParams(-1, -1))
            addView(col, FrameLayout.LayoutParams(-1, -1))
        })

        synchronized(CarLinkService.history) { logView.text = CarLinkService.history.joinToString("\n") }
        CarLinkService.listener = { line -> runOnUiThread { logView.append("\n$line") } }

        val needed = arrayOf(
            Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.NEARBY_WIFI_DEVICES,
            Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.RECORD_AUDIO,
        ).filter { checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }.toTypedArray()
        if (needed.isNotEmpty()) requestPermissions(needed, 1)
        else startForegroundService(Intent(this, CarLinkService::class.java))
        ensurePrivilegedGrants()
    }

    private var privilegedApplied = false
    private fun ensurePrivilegedGrants() {
        val m = app.glassdrive.maps.MapsHost
        if (!m.permitted || privilegedApplied) return
        privilegedApplied = true
        val listener = "$packageName/${app.glassdrive.notify.NotificationHub::class.java.name}"
        val enabled = android.provider.Settings.Secure.getString(contentResolver, "enabled_notification_listeners").orEmpty()
        val cmds = mutableListOf("dumpsys deviceidle whitelist +$packageName")
        if (listener !in enabled) cmds += "cmd notification allow_listener $listener"
        m.shell(cmds.joinToString(" && "))
    }

    private fun switchAndroidAuto(glassDrive: Boolean) {
        val packages = listOf("app.glassdrive", "com.google.android.projection.gearhead")
        val enabled = if (glassDrive) "app.glassdrive" else "com.google.android.projection.gearhead"
        app.glassdrive.maps.MapsHost.shell(packages.joinToString(" && ") { "pm enable $it" })
        app.glassdrive.maps.MapsHost.shell(packages.filter { it != enabled }.joinToString(" && ") { "pm disable-user --user 0 $it" })
        logView.append("\nAktiv: $enabled")
    }

    private fun action(label: String, tint: Int = Glass.TEXT, onClick: () -> Unit): View =
        Glass.text(this, label, 15f, tint, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(14), dp(14), dp(14))
            Glass.pressable(this, 20, strong = tint != Glass.TEXT, onClick = onClick)
        }

    /** Ask for Shizuku on start (max twice, so a denial doesn't loop): it unlocks dialog-free Wi-Fi, audio capture, screensaver fix and app projection. */
    private var shizukuAsks = 0

    override fun onResume() {
        super.onResume()
        val m = app.glassdrive.maps.MapsHost
        if (m.available && !m.permitted && shizukuAsks++ < 2) m.requestPermission()
        ensurePrivilegedGrants()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1 && grantResults.all { it == android.content.pm.PackageManager.PERMISSION_GRANTED }) {
            startForegroundService(Intent(this, CarLinkService::class.java))
        } else if (requestCode == 1) {
            val missing = permissions.zip(grantResults.toList()).filter { it.second != android.content.pm.PackageManager.PERMISSION_GRANTED }.map { it.first.substringAfterLast('.') }
            logView.append("\n⚠️ Missing permissions: ${missing.joinToString()}")
        }
    }

    override fun onDestroy() {
        CarLinkService.listener = null
        super.onDestroy()
    }
}
