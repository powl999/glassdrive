package app.glassdrive.blitzer

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Speed-camera warner: GPS position + heading, fixed cameras from OpenStreetMap (Overpass API,
 * downloaded per 0.25° tile and cached for 14 days), warning stages via [onState].
 */
object CameraWarner {
    data class State(
        val enabled: Boolean,
        val hasFix: Boolean,
        val speedKmh: Int,
        val next: Camera?,
        val distance: Int,
        val stage: Int,
        val loadedCameras: Int,
        val status: String,
    )

    private val OVERPASS = listOf(
        "https://overpass-api.de/api/interpreter",
        "https://overpass.private.coffee/api/interpreter",
        "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
        "https://overpass.kumi.systems/api/interpreter",
    )
    /** Whole-country data set (no position involved), refreshed every 14 days. */
    private const val COUNTRY = "DE"
    private val countryBox = doubleArrayOf(47.2, 5.8, 55.1, 15.1)
    @Volatile private var countryReady = false
    private const val MAX_AGE_MS = 14L * 24 * 3600 * 1000
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val tiles = ConcurrentHashMap<Pair<Int, Int>, List<Camera>>()
    private val loading = ConcurrentHashMap.newKeySet<Pair<Int, Int>>()
    private val retryAt = ConcurrentHashMap<Pair<Int, Int>, Long>()
    /** Tests feed positions through [update]; the real GPS is ignored meanwhile. */
    @Volatile var simulated = false
    private var dir: File? = null
    private var lm: LocationManager? = null
    private var lastAnnounced: CameraMath.Announced? = null
    val onState = LinkedHashSet<(State) -> Unit>()
    /** Called once per camera and stage (1 early, 2 close) for announcements/banners. */
    val onWarn = LinkedHashSet<(Camera, Int, Int) -> Unit>()
    var state = State(false, false, 0, null, 0, 0, 0, "aus")
        private set

    private val listener = LocationListener { if (!simulated) update(it) }

    @SuppressLint("MissingPermission")
    fun start(ctx: Context) {
        if (state.enabled) return
        dir = File(ctx.filesDir, "cameras").apply { mkdirs() }
        lm = ctx.getSystemService(LocationManager::class.java)
        assets = ctx.applicationContext.assets
        io.execute { runCatching { loadCountry() }.onFailure { android.util.Log.w("GlassDrive", "cameras $COUNTRY: $it") } }
        runCatching {
            lm!!.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
            lm!!.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let { update(it) }
            publish(state.copy(enabled = true, status = "warte auf GPS"))
        }.onFailure { publish(state.copy(enabled = false, status = "kein GPS: ${it.message}")) }
    }

    fun stop() {
        lm?.removeUpdates(listener)
        publish(state.copy(enabled = false, next = null, stage = 0, status = "aus"))
    }

    /** Also fed by tests / the head unit's location sensor. */
    fun update(loc: Location) {
        ensureTiles(loc.latitude, loc.longitude)
        val speed = if (loc.hasSpeed()) loc.speed * 3.6 else 0.0   // loc.speed is m/s; speed is km/h
        val heading = if (loc.hasBearing() && speed > 10) loc.bearing.toDouble() else null
        val cams = CameraMath.tilesAround(loc.latitude, loc.longitude).flatMap { tiles[it].orEmpty() }
        val next = CameraMath.ahead(loc.latitude, loc.longitude, heading, cams).firstOrNull()
        val stage = next?.let { CameraMath.stage(it.second, speed) } ?: 0
        val (announce, keep) = CameraMath.nextAnnounce(lastAnnounced, next?.first?.id, stage)
        lastAnnounced = keep
        if (announce && next != null) onWarn.forEach { it(next.first, next.second.toInt(), stage) }
        publish(State(true, true, speed.toInt(), next?.first, next?.second?.toInt() ?: 0, stage, cams.size,
            if (cams.isEmpty() && loading.isNotEmpty()) "lade Blitzer…" else "${cams.size} Blitzer in der Nähe"))
    }

    private fun publish(s: State) { state = s; main.post { onState.forEach { it(s) } } }

    private fun ensureTiles(lat: Double, lon: Double) {
        val now = System.currentTimeMillis()
        val want = CameraMath.tilesAround(lat, lon).filter { !tiles.containsKey(it) && (retryAt[it] ?: 0) < now && it !in loading }
        if (want.isEmpty()) return
        loading.addAll(want)
        io.execute {
            try {
                val missing = want.filter { t -> !tiles.containsKey(t) && cached(t)?.also { tiles[t] = it } == null }
                if (missing.isNotEmpty()) fetch(missing)
            } catch (e: Exception) {
                want.forEach { if (!tiles.containsKey(it)) retryAt[it] = System.currentTimeMillis() + 60_000 }
                android.util.Log.w("GlassDrive", "cameras: $e")
            } finally { loading.removeAll(want.toSet()) }
        }
    }

    /** Loads (and if stale downloads) all fixed cameras of [COUNTRY]; then tiles inside it need no requests. */
    private fun loadCountry() {
        val f = File(dir, "country_$COUNTRY.json")
        if (!f.exists()) { // bundled snapshot first, so it works offline right away; refreshed below
            assets?.open("cameras_$COUNTRY.json")?.use { inp -> f.outputStream().use { inp.copyTo(it) } }
            f.setLastModified(0)
        }
        indexCountry(f)
        if (System.currentTimeMillis() - f.lastModified() < MAX_AGE_MS) return
        val q = "[out:json][timeout:180];area[\"ISO3166-1\"=\"$COUNTRY\"][admin_level=2]->.a;node[\"highway\"=\"speed_camera\"](area.a);out body;"
        val body = OVERPASS.firstNotNullOfOrNull { ep ->
            runCatching { post(ep, q, readTimeout = 200_000) }.onFailure { android.util.Log.w("GlassDrive", "cameras $COUNTRY via $ep: $it") }.getOrNull()
        } ?: return
        f.writeText(CameraMath.toOverpass(CameraMath.parseOverpass(body)))
        indexCountry(f)
    }

    private var assets: android.content.res.AssetManager? = null

    private fun indexCountry(f: File) {
        if (!f.exists()) return
        val all = CameraMath.parseOverpass(f.readText())
        val byTile = all.groupBy { CameraMath.tileOf(it.lat, it.lon) }
        val (s, w) = CameraMath.tileOf(countryBox[0], countryBox[1]); val (n, e) = CameraMath.tileOf(countryBox[2], countryBox[3])
        for (y in s..n) for (x in w..e) tiles[Pair(y, x)] = byTile[Pair(y, x)].orEmpty()
        countryReady = true
        android.util.Log.i("GlassDrive", "cameras $COUNTRY: ${all.size} loaded")
    }

    private fun file(t: Pair<Int, Int>) = File(dir, "${t.first}_${t.second}.json")

    private fun cached(t: Pair<Int, Int>): List<Camera>? {
        val f = file(t)
        return if (f.exists() && System.currentTimeMillis() - f.lastModified() < MAX_AGE_MS) CameraMath.parseOverpass(f.readText()) else null
    }

    /** One Overpass request for the bounding box of all [ts], split back into per-tile cache files. */
    private fun fetch(ts: List<Pair<Int, Int>>) {
        val t = CameraMath.TILE
        val s = ts.minOf { it.first } * t; val n = (ts.maxOf { it.first } + 1) * t
        val w = ts.minOf { it.second } * t; val e = (ts.maxOf { it.second } + 1) * t
        val q = "[out:json][timeout:25];node[\"highway\"=\"speed_camera\"]($s,$w,$n,$e);out body;"
        var last: Exception? = null
        for (endpoint in OVERPASS) {
            try {
                val cams = CameraMath.parseOverpass(post(endpoint, q))
                for (tile in ts) {
                    val list = cams.filter { CameraMath.tileOf(it.lat, it.lon) == tile }
                    tiles[tile] = list
                    file(tile).writeText(CameraMath.toOverpass(list))
                }
                return
            } catch (x: Exception) { last = x; android.util.Log.w("GlassDrive", "cameras via $endpoint: $x") }
        }
        throw last ?: IllegalStateException("no endpoint")
    }

    private fun post(endpoint: String, q: String, readTimeout: Int = 40000): String {
        val c = URL(endpoint).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000; c.readTimeout = readTimeout; c.requestMethod = "POST"; c.doOutput = true
            c.setRequestProperty("User-Agent", "GlassDrive/0.1")
            c.outputStream.use { it.write(("data=" + URLEncoder.encode(q, "UTF-8")).toByteArray()) }
            if (c.responseCode != 200) {
                runCatching { c.errorStream?.use { it.readBytes() } }   // drain so the socket can be reused
                throw java.io.IOException("$endpoint HTTP ${c.responseCode}")
            }
            return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            c.disconnect()
        }
    }
}
