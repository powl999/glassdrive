package app.glassdrive.blitzer

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/** A fixed speed camera from OpenStreetMap. [direction] = enforced driving direction in degrees, if tagged. */
data class Camera(val id: Long, val lat: Double, val lon: Double, val maxspeed: Int?, val direction: Double?)

/** Pure geometry and warning rules (no Android), unit-tested. */
object CameraMath {
    private const val R = 6_371_000.0

    fun distance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1); val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).let { it * it } + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).let { it * it }
        return 2 * R * atan2(sqrt(a), sqrt(1 - a))
    }

    fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1); val p2 = Math.toRadians(lat2); val dl = Math.toRadians(lon2 - lon1)
        val y = sin(dl) * cos(p2); val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (Math.toDegrees(atan2(y, x)) + 360) % 360
    }

    fun angleDiff(a: Double, b: Double): Double = abs(((a - b + 540) % 360) - 180)

    /**
     * Cameras that lie ahead within [range] metres, nearest first. Without a usable heading
     * (standing still) every camera within half the range counts. A tagged camera direction must
     * roughly match our heading (cameras facing the other carriageway are skipped).
     */
    fun ahead(lat: Double, lon: Double, heading: Double?, cams: Collection<Camera>, range: Double = 1500.0): List<Pair<Camera, Double>> =
        cams.asSequence().map { it to distance(lat, lon, it.lat, it.lon) }
            .filter { (c, d) ->
                if (d > range) return@filter false
                if (heading == null) return@filter d < range / 2
                val toCam = bearing(lat, lon, c.lat, c.lon)
                (d < 40 || angleDiff(toCam, heading) < 35) && (c.direction == null || angleDiff(c.direction, heading) < 60)
            }
            .sortedBy { it.second }.toList()

    /** Warning stage for a camera [d] metres ahead at [speedKmh]: 0 none, 1 early, 2 close. Scales with speed. */
    fun stage(d: Double, speedKmh: Double): Int {
        val early = maxOf(400.0, speedKmh * 8)    // ~29 s at 130 km/h, 400 m in town
        val close = maxOf(150.0, speedKmh * 3)
        return when { d <= close -> 2; d <= early -> 1; else -> 0 }
    }

    /**
     * Distance for display/speech, rounded to the *nearest* readable step (10 m under 100 m, else
     * 50 m). Rounding up-or-nearest, never floor: a safety warning must not understate the distance.
     */
    fun roundDistance(d: Int): Int {
        val step = if (d < 100) 10 else 50
        return ((d + step / 2) / step) * step
    }

    /** What we last told the driver about: which camera, at which stage. */
    data class Announced(val camId: Long, val stage: Int)

    /**
     * Pure announcement rule. Announce the camera [id] at [stage] only when the stage increased
     * for the same camera, or it is a different camera than [prev]. Returns the new state to keep
     * (null when there is nothing ahead, so re-approaching the same camera later warns again).
     * [prev] == null means "nothing announced yet".
     */
    fun nextAnnounce(prev: Announced?, id: Long?, stage: Int): Pair<Boolean, Announced?> = when {
        id == null || stage == 0 -> false to null
        prev == null || prev.camId != id -> true to Announced(id, stage)
        stage > prev.stage -> true to Announced(id, stage)
        else -> false to prev   // same camera, same or lower stage: stay quiet, keep the peak
    }

    /** Download tiles are 0.25° squares; only tile corners ever leave the phone, never the position. */
    const val TILE = 0.25
    fun tileOf(lat: Double, lon: Double) = Pair(floor(lat / TILE).toInt(), floor(lon / TILE).toInt())
    fun tilesAround(lat: Double, lon: Double): List<Pair<Int, Int>> {
        val (ty, tx) = tileOf(lat, lon)
        return (-1..1).flatMap { dy -> (-1..1).map { dx -> Pair(ty + dy, tx + dx) } }
    }

    /** Parses an Overpass JSON answer ("elements" with lat/lon/tags). */
    fun parseOverpass(json: String): List<Camera> {
        val root = org.json.JSONObject(json)
        val els = root.optJSONArray("elements") ?: return emptyList()
        return (0 until els.length()).mapNotNull { i ->
            val e = els.getJSONObject(i)
            if (!e.has("lat")) return@mapNotNull null
            val tags = e.optJSONObject("tags")
            Camera(e.getLong("id"), e.getDouble("lat"), e.getDouble("lon"),
                tags?.optString("maxspeed")?.takeWhile { it.isDigit() }?.toIntOrNull(),
                tags?.optString("direction")?.let { parseDirection(it) })
        }
    }

    /** Cache format: the same JSON shape as an Overpass answer. */
    fun toOverpass(cams: List<Camera>): String {
        val els = org.json.JSONArray()
        cams.forEach { c ->
            val tags = org.json.JSONObject().put("highway", "speed_camera")
            c.maxspeed?.let { tags.put("maxspeed", it.toString()) }
            c.direction?.let { tags.put("direction", it.toString()) }
            els.put(org.json.JSONObject().put("type", "node").put("id", c.id).put("lat", c.lat).put("lon", c.lon).put("tags", tags))
        }
        return org.json.JSONObject().put("elements", els).toString()
    }

    private val compass = mapOf("N" to 0.0, "NE" to 45.0, "E" to 90.0, "SE" to 135.0, "S" to 180.0, "SW" to 225.0, "W" to 270.0, "NW" to 315.0)
    fun parseDirection(s: String): Double? = s.split(';').first().trim().let { it.toDoubleOrNull() ?: compass[it.uppercase()] }
}
