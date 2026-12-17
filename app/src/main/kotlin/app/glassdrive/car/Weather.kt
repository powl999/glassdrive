package app.glassdrive.car

import android.annotation.SuppressLint
import android.content.Context
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import app.glassdrive.R
import app.glassdrive.util.L
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Temperature and sky for the rail (Paul 17.12.: "Uhr plus Wetter und Datum"). Open-Meteo, no key,
 * no account; only a rough position (0.1 deg, ~10 km) leaves the phone, every 30 min at most.
 * Exception to "no cloud" noted in docs/entscheidungen.md.
 */
object Weather {
    class Now(val tempC: Int, val icon: Int)

    @Volatile var now: Now? = null; private set
    private var lastFetch = 0L
    private val main = Handler(Looper.getMainLooper())
    private val listeners = ArrayList<() -> Unit>()

    fun observe(l: () -> Unit): () -> Unit { listeners += l; return { listeners -= l } }

    @SuppressLint("MissingPermission")
    fun refresh(ctx: Context) {
        val t = System.currentTimeMillis()
        if (t - lastFetch < 30 * 60_000L) return
        if (ctx.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            lastFetch = t - 25 * 60_000L
            thread(name = "weather-grant", isDaemon = true) {
                for (p in listOf("ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION"))
                    runCatching { app.glassdrive.maps.MapsHost.shellSync("pm grant ${ctx.packageName} android.permission.$p") }
            }
            return
        }
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return
        val loc = runCatching {
            lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
        }.getOrNull() ?: return
        lastFetch = t
        val lat = "%.1f".format(java.util.Locale.ROOT, loc.latitude)
        val lon = "%.1f".format(java.util.Locale.ROOT, loc.longitude)
        thread(name = "weather", isDaemon = true) {
            runCatching {
                val c = URL("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,weather_code")
                    .openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 8000
                val body = c.inputStream.bufferedReader().readText()
                val cur = body.substringAfter("\"current\":")
                val temp = Regex("\"temperature_2m\":(-?[0-9.]+)").find(cur)!!.groupValues[1].toDouble()
                val code = Regex("\"weather_code\":([0-9]+)").find(cur)!!.groupValues[1].toInt()
                val n = Now(Math.round(temp).toInt(), icon(code))
                main.post { now = n; listeners.toList().forEach { it() } }
            }.onFailure { L.w("weather", "fetch failed: ${it.javaClass.simpleName}"); lastFetch = t - 25 * 60_000L }
        }
    }

    /** WMO weather code -> icon. */
    private fun icon(code: Int) = when (code) {
        0, 1 -> R.drawable.gd_sun
        2, 3 -> R.drawable.gd_cloud
        45, 48 -> R.drawable.gd_fog
        in 71..77, 85, 86 -> R.drawable.gd_snow
        in 95..99 -> R.drawable.gd_storm
        else -> R.drawable.gd_rain
    }
}
