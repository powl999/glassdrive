package app.glassdrive.core.link

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LinkMathTest {
    @Test fun backoffSteps() {
        val b = Backoff()
        assertEquals(listOf(1_000L, 2_000, 4_000, 8_000, 15_000, 30_000, 30_000), List(7) { b.next() })
        b.reset(); assertEquals(1_000, b.next())
    }

    @Test fun rateCutsAndRecovers() {
        val r = RateControl(maxKbps = 8_000)
        assertEquals(4_800, r.kbps)
        assertTrue(r.congestion(0)); assertEquals(3_360, r.kbps)
        assertFalse(r.calm(1_000))          // < 2 s since the cut
        assertTrue(r.calm(2_000)); assertEquals(3_660, r.kbps)
        repeat(30) { r.calm(4_000L + it * 2_000) }
        assertEquals(8_000, r.kbps)
        repeat(20) { r.congestion(100_000) }
        assertEquals(1_000, r.kbps)
        assertFalse(r.congestion(100_001))
    }

    @Test fun defaultCeiling() {
        assertEquals(3_317, RateControl.defaultMaxKbps(1280, 720, 30))
        assertEquals(2_000, RateControl.defaultMaxKbps(800, 480, 30))
        assertEquals(7_464, RateControl.defaultMaxKbps(1920, 1080, 30))
    }

    @Test fun samplesPercentiles() {
        val s = Samples(5)
        listOf(10.0, 20.0, 30.0, 40.0, 50.0, 60.0).forEach(s::add)   // 10 falls out
        assertEquals(5, s.size); assertEquals(40.0, s.median()); assertEquals(60.0, s.max())
        assertEquals(56.0, s.percentile(90.0), 1e-9)
        assertEquals(6, s.total)
    }

    @Test fun rateMeter() {
        val m = RateMeter()
        for (i in 0 until 60) m.tick(i * 33L)
        assertEquals(31.0, m.rate(60 * 33L), 1.0)
        assertEquals(0.0, m.rate(10_000))
    }

    @Test fun ackOnlyAfterDrawAndCapture() {
        val a = AckTracker()
        assertEquals(0, a.ackFor(100))
        a.touched(5, 100)
        assertEquals(0, a.ackFor(100))        // not drawn yet
        a.drew(200)
        assertEquals(0, a.ackFor(150))        // frame captured before the draw
        assertEquals(5, a.ackFor(210))
        assertEquals(0, a.ackFor(220))        // acked once
        a.touched(6, 290); a.touched(7, 295); a.drew(300)
        assertEquals(7, a.ackFor(300))        // newest touch wins
        a.touched(8, 1_000); a.drew(1_000 + 300_000_000L)
        assertEquals(0, a.ackFor(2_000_000_000L))   // no visible reaction within 250 ms: not measured
        // drag: moves arrive faster than frames are encoded; drawn moves still get acked
        a.touched(10, 3_000); a.drew(3_010)
        a.touched(11, 3_016)                          // next move before the frame of 10 is out
        assertEquals(10, a.ackFor(3_020))
        a.drew(3_030); a.touched(12, 3_032)
        assertEquals(11, a.ackFor(3_040))
        assertEquals(0, a.ackFor(3_050))              // 12 not drawn yet
        a.drew(3_060)
        assertEquals(12, a.ackFor(3_070))
    }

    @Test fun samplesDeepWraparoundKeepsOnlyRecent() {
        // capacity 5, add 1..20: the ring must have evicted 1..15 and keep exactly 16..20.
        val s = Samples(5)
        for (v in 1..20) s.add(v.toDouble())
        assertEquals(5, s.size); assertEquals(20, s.total)
        assertEquals(18.0, s.median()); assertEquals(20.0, s.max()); assertEquals(16.0, s.percentile(0.0))
    }

    @Test fun samplesPercentileEdgesAndClear() {
        val one = Samples(5); one.add(42.0)
        assertEquals(42.0, one.percentile(0.0)); assertEquals(42.0, one.percentile(100.0))
        assertEquals(Double.NaN, Samples(5).percentile(50.0))          // empty window
        val s = Samples(5); listOf(10.0, 20.0, 30.0, 40.0, 50.0).forEach(s::add)
        assertEquals(10.0, s.percentile(0.0)); assertEquals(50.0, s.percentile(100.0))
        assertEquals(20.0, s.percentile(25.0), 1e-9); assertEquals(30.0, s.percentile(50.0), 1e-9); assertEquals(40.0, s.percentile(75.0), 1e-9)
        s.clear(); assertEquals(0, s.size); assertEquals(Double.NaN, s.median())
    }

    @Test fun rateControlStartClampsToBounds() {
        assertEquals(2_000, RateControl(maxKbps = 10_000, minKbps = 2_000, startShare = 0.1f).kbps)  // share below min → min
        assertEquals(10_000, RateControl(maxKbps = 10_000, minKbps = 1_000, startShare = 1.0f).kbps)  // share above max → max
    }
}
