package app.glassdrive.link

import android.content.Context
import android.net.wifi.WifiManager
import app.glassdrive.util.L

/**
 * Keeps the phone's Wi-Fi out of power save while a picture is streamed. Power save buffers
 * packets for up to hundreds of ms (beacon intervals), which is exactly what a touch answer must
 * not wait for. LOW_LATENCY where the system grants it, HIGH_PERF as the older equivalent.
 */
class RadioLock(ctx: Context) {
    private val wm = ctx.applicationContext.getSystemService(WifiManager::class.java)
    private var low: WifiManager.WifiLock? = null
    private var high: WifiManager.WifiLock? = null

    @Synchronized fun hold() {
        if (low != null) return
        runCatching {
            low = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "GlassDrive:stream").apply { setReferenceCounted(false); acquire() }
            @Suppress("DEPRECATION")
            high = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "GlassDrive:stream-hp").apply { setReferenceCounted(false); acquire() }
            L.i("link", "wifi low-latency lock on")
        }.onFailure { L.w("link", "wifi lock failed", it) }
    }

    @Synchronized fun release() {
        runCatching { low?.release() }; runCatching { high?.release() }
        if (low != null) L.i("link", "wifi lock off")
        low = null; high = null
    }
}
