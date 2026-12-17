package app.glassdrive.link

import android.os.SystemClock
import app.glassdrive.core.link.RateMeter
import app.glassdrive.core.link.Samples
import app.glassdrive.core.wire.GdAuth
import app.glassdrive.core.wire.GdFrame
import app.glassdrive.core.wire.GdHandshake
import app.glassdrive.core.wire.GdProfile
import app.glassdrive.core.wire.GdProtocolException
import app.glassdrive.core.wire.GdReader
import app.glassdrive.core.wire.GdWire
import app.glassdrive.core.wire.GdWriter
import app.glassdrive.core.wire.KeyMsg
import app.glassdrive.core.wire.Kv
import app.glassdrive.core.wire.Ping
import app.glassdrive.core.wire.Touch
import app.glassdrive.core.wire.Video
import app.glassdrive.util.L
import java.io.EOFException
import java.net.SocketTimeoutException
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Phone side of one connection: handshake, then a reader (touch, keys, control, pings) and a
 * writer thread. Video goes through a short queue: if the link cannot keep up, stale frames are
 * dropped instead of piling up latency, and the stream resumes at the next key frame.
 */
class PhoneSession(
    private val conn: Conn,
    private val code: String,
    private val info: Map<String, String>,
    private val listener: Listener,
) {
    interface Listener {
        fun onReady(s: PhoneSession, profile: GdProfile, radio: Map<String, String>)
        fun onTouch(t: Touch)
        fun onKey(code: Int, action: Int)
        fun onControl(m: Map<String, String>)
        /** Frames had to be dropped: request a key frame and lower the bitrate. */
        fun onCongestion()
        fun onClosed(reason: String)
    }

    private class Out(val type: Int, val payload: ByteArray, val video: Boolean = false)

    private val reader = GdReader(conn.input)
    private val writer = GdWriter(conn.output)
    private val queue = LinkedBlockingDeque<Out>()
    private val queuedVideo = AtomicInteger(0)
    @Volatile private var open = true
    @Volatile private var needKey = false
    @Volatile private var lastRxMs = SystemClock.elapsedRealtime()
    @Volatile var radio: Map<String, String> = emptyMap(); private set

    // stats (read by diagnostics)
    val rtt = Samples(60)
    val sentMeter = RateMeter()
    @Volatile var framesSent = 0L; private set
    @Volatile var framesDropped = 0L; private set
    @Volatile var videoBytes = 0L; private set
    val kind get() = conn.kind
    val detail get() = conn.detail
    val bytesOut get() = writer.bytesWritten
    val bytesIn get() = reader.bytesRead

    /** Blocking: handshake and read loop. Returns when the connection ends. */
    fun run() {
        var reason = "closed"
        try {
            val profile = handshake()
            thread(name = "gd-writer", isDaemon = true) { writeLoop() }
            listener.onReady(this, profile, radio)
            while (open) dispatch(reader.read())
        } catch (e: EOFException) {
            reason = "radio closed the connection"
        } catch (e: SocketTimeoutException) {
            reason = "radio silent for 5 s"
        } catch (e: GdProtocolException) {
            reason = e.message ?: "protocol error"
        } catch (e: Exception) {
            if (open) reason = "${e.javaClass.simpleName}: ${e.message}"
        } finally {
            close()
            listener.onClosed(reason)
        }
    }

    private fun handshake(): GdProfile {
        val hello = reader.read()
        if (hello.type != GdWire.HELLO) throw GdProtocolException("expected HELLO, got ${hello.type}")
        val rh = Kv.decode(hello.payload)
        val (answer, expect) = GdHandshake.phoneAnswer(code, rh, GdAuth.nonce(), info)
        writer.write(GdWire.HELLO, answer)
        val auth = reader.read()
        if (auth.type != GdWire.AUTH) throw GdProtocolException("expected AUTH, got ${auth.type}")
        GdHandshake.phoneVerify(Kv.decode(auth.payload), expect)
        radio = rh
        lastRxMs = SystemClock.elapsedRealtime()
        L.i("session", "ready with ${rh["name"]} over ${conn.kind} (${conn.detail}), open=${rh["open"]}")
        return GdProfile.fromKv(rh) ?: throw GdProtocolException("radio sent no picture profile")
    }

    private fun dispatch(f: GdFrame) {
        lastRxMs = SystemClock.elapsedRealtime()
        when (f.type) {
            GdWire.TOUCH -> listener.onTouch(Touch.decode(f.payload))
            GdWire.KEY -> if (f.payload.size >= 3) listener.onKey(KeyMsg.code(f.payload), KeyMsg.action(f.payload))
            GdWire.CONTROL -> listener.onControl(Kv.decode(f.payload))
            GdWire.PING -> queue.offerFirst(Out(GdWire.PONG, f.payload))
            GdWire.PONG -> if (f.payload.size >= 8) rtt.add((SystemClock.elapsedRealtime() - Ping.time(f.payload)).toDouble())
            else -> {}   // unknown types are ignored: newer radios stay compatible
        }
    }

    private fun writeLoop() {
        var nextPing = 0L
        try {
            while (open) {
                val now = SystemClock.elapsedRealtime()
                if (now >= nextPing) {
                    writer.write(GdWire.PING, Ping.encode(now))
                    nextPing = now + 1_000
                }
                if (now - lastRxMs > 6_000 && conn !is SocketConn) throw GdProtocolException("radio silent for 6 s")
                val o = queue.pollFirst(200, TimeUnit.MILLISECONDS) ?: continue
                if (o.video) queuedVideo.decrementAndGet()
                writer.write(o.type, o.payload)
                if (o.type == GdWire.AUDIO) queuedAudio.decrementAndGet()
                if (o.video && o.type == GdWire.VIDEO) {
                    framesSent++; videoBytes += o.payload.size
                    sentMeter.tick(SystemClock.elapsedRealtime())
                }
            }
        } catch (e: Exception) {
            if (open) L.w("session", "writer stopped", e)
            close()
        }
    }

    fun sendVideoConfig(data: ByteArray) {
        queue.offerLast(Out(GdWire.VIDEO_CONFIG, data, video = true)); queuedVideo.incrementAndGet()
    }

    /** Returns false if the frame (and the backlog) had to be dropped; the caller then asks for a key frame. */
    fun sendVideo(ptsUs: Long, key: Boolean, ack: Int, data: ByteArray, off: Int, len: Int): Boolean {
        if (!open) return false
        if (needKey && !key) { framesDropped++; return false }
        if (queuedVideo.get() >= MAX_QUEUED) {
            // the link is behind: throw away what is queued (it is stale anyway) and restart at a key frame
            val it = queue.iterator()
            while (it.hasNext()) { val o = it.next(); if (o.video && o.type == GdWire.VIDEO) { it.remove(); queuedVideo.decrementAndGet(); framesDropped++ } }
            if (!key) { needKey = true; framesDropped++; listener.onCongestion(); return false }
            listener.onCongestion()
        }
        needKey = false
        queue.offerLast(Out(GdWire.VIDEO, Video.encode(ptsUs, if (key) GdWire.FLAG_KEY else 0, ack, data, off, len), video = true))
        queuedVideo.incrementAndGet()
        return true
    }

    private val queuedAudio = java.util.concurrent.atomic.AtomicInteger()

    /** Music for the radio (AudioLink). A backlog over ~0.4 s is dropped: late sound is worse than a gap. */
    fun sendAudio(ptsUs: Long, pcm: ByteArray, off: Int, len: Int) {
        if (!open) return
        if (queuedAudio.get() > 20) {
            val it = queue.iterator()
            while (it.hasNext()) { val o = it.next(); if (o.type == GdWire.AUDIO) { it.remove(); queuedAudio.decrementAndGet() } }
        }
        queue.offerLast(Out(GdWire.AUDIO, app.glassdrive.core.wire.Audio.encode(ptsUs, pcm, off, len)))
        queuedAudio.incrementAndGet()
    }

    fun sendControl(vararg pairs: Pair<String, Any?>) {
        if (open) queue.offerFirst(Out(GdWire.CONTROL, Kv.encode(*pairs)))
    }

    val queueLength get() = queuedVideo.get()
    val isOpen get() = open

    fun close() {
        if (!open) return
        open = false
        conn.close()
        queue.clear()
    }

    companion object {
        /** More than this many frames waiting = the link is too slow right now (~100 ms at 30 fps). */
        const val MAX_QUEUED = 3
    }
}
