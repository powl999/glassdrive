package app.glassdrive.core.link

/** Reconnect delays: 1, 2, 4, 8, 15, 30 s, then 30 s; reset after a session that lasted. */
class Backoff(private val steps: LongArray = longArrayOf(1_000, 2_000, 4_000, 8_000, 15_000, 30_000)) {
    var attempt = 0
        private set

    fun next(): Long = steps[minOf(attempt++, steps.size - 1)]
    fun reset() { attempt = 0 }
}

/**
 * Bitrate for the encoder, AIMD style: start at a share of the ceiling, cut by 30 % on congestion
 * (send queue backs up or a frame had to be dropped), add 300 kbit/s after every 2 s without one.
 * Pure: the caller feeds events with its own clock.
 */
class RateControl(val maxKbps: Int, val minKbps: Int = 1_000, startShare: Float = 0.6f) {
    var kbps: Int = (maxKbps * startShare).toInt().coerceIn(minKbps, maxKbps)
        private set
    private var calmSinceMs = -1L
    var cuts = 0
        private set

    /** Returns true if the bitrate changed. */
    fun congestion(nowMs: Long): Boolean {
        calmSinceMs = nowMs
        val n = (kbps * 0.7f).toInt().coerceAtLeast(minKbps)
        if (n == kbps) return false
        kbps = n; cuts++
        return true
    }

    /** Call regularly (e.g. once a second) while frames flow without trouble. */
    fun calm(nowMs: Long): Boolean {
        if (calmSinceMs < 0) { calmSinceMs = nowMs; return false }
        if (nowMs - calmSinceMs < 2_000 || kbps >= maxKbps) return false
        calmSinceMs = nowMs
        kbps = (kbps + 300).coerceAtMost(maxKbps)
        return true
    }

    companion object {
        /** Default ceiling for a picture size at 30 fps: ~0.12 bit per pixel and frame, 2..12 Mbit/s. */
        fun defaultMaxKbps(w: Int, h: Int, fps: Int): Int =
            ((w.toLong() * h * fps * 0.12) / 1000).toInt().coerceIn(2_000, 12_000)
    }
}

/** Rolling sample window with median/percentiles (latency, decode times, RTT). Not thread safe. */
class Samples(private val capacity: Int = 200) {
    private val buf = DoubleArray(capacity)
    private var n = 0
    private var head = 0
    var total = 0L
        private set

    fun add(v: Double) {
        buf[head] = v; head = (head + 1) % capacity
        if (n < capacity) n++
        total++
    }

    val size get() = n

    fun percentile(p: Double): Double {
        if (n == 0) return Double.NaN
        val s = buf.copyOf(n).also { it.sort() }
        val idx = ((p / 100.0) * (n - 1)).coerceIn(0.0, (n - 1).toDouble())
        val lo = idx.toInt(); val hi = minOf(lo + 1, n - 1)
        return s[lo] + (s[hi] - s[lo]) * (idx - lo)
    }

    fun median() = percentile(50.0)
    fun max(): Double = if (n == 0) Double.NaN else buf.copyOf(n).max()
    fun mean(): Double = if (n == 0) Double.NaN else buf.copyOf(n).average()
    fun clear() { n = 0; head = 0 }
}

/** Frames per second over the last second-ish, from event timestamps (ms). */
class RateMeter(private val windowMs: Long = 1_000) {
    private val times = ArrayDeque<Long>()

    fun tick(nowMs: Long) { times.addLast(nowMs); trim(nowMs) }

    fun rate(nowMs: Long): Double {
        trim(nowMs)
        return times.size * 1000.0 / windowMs
    }

    private fun trim(nowMs: Long) { while (times.isNotEmpty() && nowMs - times.first() > windowMs) times.removeFirst() }
}

/**
 * Matches a touch to the first video frame that shows its result, on the phone:
 * a touch is dispatched (seq, time), the UI draws after it (time), and the first encoded frame
 * captured at or after that draw carries the seq as "ack". The radio then measures touch-sent
 * -> ack-frame-shown on its own clock.
 */
class AckTracker(private val maxWaitNs: Long = 250_000_000L) {
    // newest touch that has not been drawn yet
    private var pendingSeq = 0
    private var touchedAtNs = 0L
    // newest touch that has been drawn and waits for its encoded frame
    private var drawnSeq = 0
    private var drawnAtNs = 0L

    /** A newer touch replaces an undrawn one, but never one that is already drawn (else a drag would never be measured). */
    @Synchronized fun touched(seq: Int, nowNs: Long) { pendingSeq = seq; touchedAtNs = nowNs }

    /** The UI drew a frame. A touch without a draw within [maxWaitNs] showed nothing: forget it. */
    @Synchronized fun drew(nowNs: Long) {
        if (pendingSeq == 0) return
        if (nowNs - touchedAtNs <= maxWaitNs) { drawnSeq = pendingSeq; drawnAtNs = nowNs }
        pendingSeq = 0
    }

    /** For an encoded frame captured at [captureNs]: returns the seq to ack, or 0. */
    @Synchronized fun ackFor(captureNs: Long): Int {
        if (drawnSeq == 0 || captureNs < drawnAtNs) return 0
        val s = drawnSeq
        drawnSeq = 0
        return s
    }
}
