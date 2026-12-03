package app.glassdrive.blitzer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CameraMathTest {
    // heading north along a meridian; cameras 300 m north, 300 m south, 300 m north facing south
    private val lat = 52.5; private val lon = 13.4
    private val dLat300 = 300.0 / 111_195
    private val ahead = Camera(1, lat + dLat300, lon, 50, null)
    private val behind = Camera(2, lat - dLat300, lon, 50, null)
    private val oncoming = Camera(3, lat + dLat300, lon, 50, 180.0)

    @Test fun distanceAndBearing() {
        assertEquals(300.0, CameraMath.distance(lat, lon, ahead.lat, ahead.lon), 1.0)
        assertEquals(0.0, CameraMath.bearing(lat, lon, ahead.lat, ahead.lon), 0.5)
        assertEquals(10.0, CameraMath.angleDiff(355.0, 5.0), 1e-9)
    }

    @Test fun onlyCamerasAheadInOurDirection() {
        val r = CameraMath.ahead(lat, lon, 0.0, listOf(ahead, behind, oncoming))
        assertEquals(listOf(1L), r.map { it.first.id })
    }

    @Test fun standingStillSeesNearbyCameras() {
        assertEquals(setOf(1L, 2L, 3L), CameraMath.ahead(lat, lon, null, listOf(ahead, behind, oncoming)).map { it.first.id }.toSet())
    }

    @Test fun stagesScaleWithSpeed() {
        assertEquals(1, CameraMath.stage(380.0, 50.0))
        assertEquals(2, CameraMath.stage(140.0, 50.0))
        assertEquals(1, CameraMath.stage(1000.0, 130.0))
        assertEquals(0, CameraMath.stage(1100.0, 130.0))
    }

    @Test fun tilesNeverRevealThePosition() {
        val tiles = CameraMath.tilesAround(lat, lon)
        assertEquals(9, tiles.size)
        assertTrue(Pair(210, 53) in tiles)
    }

    @Test fun parsesOverpass() {
        val json = """{"elements":[{"type":"node","id":7,"lat":52.1,"lon":13.2,"tags":{"highway":"speed_camera","maxspeed":"50 mph","direction":"NE"}},{"type":"node","id":8,"lat":52.2,"lon":13.3}]}"""
        val c = CameraMath.parseOverpass(json)
        assertEquals(2, c.size)
        assertEquals(50, c[0].maxspeed); assertEquals(45.0, c[0].direction)
        assertEquals(null, c[1].maxspeed)
        assertEquals(c, CameraMath.parseOverpass(CameraMath.toOverpass(c)))
    }
}
