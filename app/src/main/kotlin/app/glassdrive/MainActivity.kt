package app.glassdrive

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.glassdrive.link.CarLinkService

/** M0 debug screen: start/stop the car link and show its log. */
class MainActivity : Activity() {

    private lateinit var logView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        logView = TextView(this).apply { textSize = 12f; setTextIsSelectable(true) }
        val scroll = ScrollView(this).apply { addView(logView) }
        val start = Button(this).apply {
            text = "Start car link"
            setOnClickListener { startForegroundService(Intent(this@MainActivity, CarLinkService::class.java)) }
        }
        val stop = Button(this).apply {
            text = "Stop"
            setOnClickListener {
                startService(Intent(this@MainActivity, CarLinkService::class.java).setAction(CarLinkService.ACTION_STOP))
            }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 96, 32, 32)
            addView(start); addView(stop)
            addView(Button(this@MainActivity).apply {
                text = "Car screen preview"
                setOnClickListener { startActivity(Intent(this@MainActivity, PreviewActivity::class.java)) }
            })
            addView(Button(this@MainActivity).apply {
                text = "Allow Shizuku (Maps in the car)"
                setOnClickListener { app.glassdrive.maps.MapsHost.requestPermission() }
            })
            addView(Button(this@MainActivity).apply {
                text = "Notification access"
                setOnClickListener { startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            })
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        })
        synchronized(CarLinkService.history) { logView.text = CarLinkService.history.joinToString("\n") }
        CarLinkService.listener = { line -> runOnUiThread { logView.append("\n$line") } }
        
        // Request permissions first
        requestPermissions(arrayOf(
            Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.NEARBY_WIFI_DEVICES,
            Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.RECORD_AUDIO,
        ), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1 && grantResults.all { it == android.content.pm.PackageManager.PERMISSION_GRANTED }) {
            startForegroundService(Intent(this, CarLinkService::class.java))
        } else if (requestCode == 1) {
            logView.append("\n⚠️ Missing Bluetooth permission")
        }
    }

    override fun onDestroy() {
        CarLinkService.listener = null
        super.onDestroy()
    }
}
