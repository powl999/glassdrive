package app.glassdrive.blitzer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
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

    @Test fun announcesOncePerRisingStage() {
        // approach cam 1: early (1), then close (2) -> two warnings; repeats stay quiet
        var (say, st) = CameraMath.nextAnnounce(null, 1L, 1); assertTrue(say)
        run { val r = CameraMath.nextAnnounce(st, 1L, 1); assertFalse(r.first); st = r.second }
        run { val r = CameraMath.nextAnnounce(st, 1L, 2); assertTrue(r.first); st = r.second }
        run { val r = CameraMath.nextAnnounce(st, 1L, 2); assertFalse(r.first); st = r.second }
    }

    @Test fun jitterDownAndBackStaysQuiet() {
        val (_, s1) = CameraMath.nextAnnounce(null, 1L, 2)   // warned at close
        val (sayDown, s2) = CameraMath.nextAnnounce(s1, 1L, 1) // jitter to early
        assertFalse(sayDown)
        assertFalse(CameraMath.nextAnnounce(s2, 1L, 2).first)  // back to close: no re-warn
    }

    @Test fun passingResetsSoReApproachWarnsAgain() {
        val (_, passed) = CameraMath.nextAnnounce(CameraMath.nextAnnounce(null, 1L, 2).second, null, 0)
        assertNull(passed)                                     // nothing ahead clears the memory
        assertTrue(CameraMath.nextAnnounce(passed, 1L, 1).first) // same camera, later: warns again
    }

    @Test fun differentCameraAlwaysWarns() {
        val (_, s1) = CameraMath.nextAnnounce(null, 1L, 1)
        assertTrue(CameraMath.nextAnnounce(s1, 2L, 1).first)   // a new camera id warns at any stage
    }

    @Test fun roundsDistanceToNearestNeverDown() {
        assertEquals(50, CameraMath.roundDistance(50))
        assertEquals(50, CameraMath.roundDistance(47))   // nearest 10 under 100
        assertEquals(100, CameraMath.roundDistance(96))  // not floored to 90
        assertEquals(150, CameraMath.roundDistance(140)) // nearest 50 at/over 100
        assertEquals(1500, CameraMath.roundDistance(1480))
        assertEquals(0, CameraMath.roundDistance(0))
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
