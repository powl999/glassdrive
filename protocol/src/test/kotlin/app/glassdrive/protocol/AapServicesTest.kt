package app.glassdrive.protocol

import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngineResult.HandshakeStatus
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Full path against a fake head unit: channels open, video negotiated, big frames fragmented, touch back. */
class AapServicesTest {

    private val sdr = Pb.Writer()
        .msg(1, Pb.Writer().uint(1, 1).msg(4, Pb.Writer().uint(1, 3).uint(1, 4).msg(2, Pb.Writer().uint(1, 1280).uint(2, 720))))
        .msg(1, Pb.Writer().uint(1, 2).msg(2, Pb.Writer().msg(1, Pb.Writer().uint(1, 10)).msg(1, Pb.Writer().uint(1, 13))))
        .msg(1, Pb.Writer().uint(1, 3).msg(3, Pb.Writer().uint(1, 3)
            .msg(4, Pb.Writer().uint(1, 2).uint(2, 2).uint(5, 160))))
        .msg(1, Pb.Writer().uint(1, 4).msg(3, Pb.Writer().uint(1, 1).uint(2, 3)
            .msg(3, Pb.Writer().uint(1, 48000).uint(2, 16).uint(3, 2))))
        .str(2, "FakeHU").toByteArray()

    @Test
    fun parsesHeadUnit() {
        val hu = HeadUnit.parse(sdr)
        assertEquals(3, hu.video!!.channel)
        assertEquals(1280, hu.video!!.configs[0].width)
        assertEquals(listOf(3, 4), hu.input!!.keycodes)
        assertEquals(listOf(10, 13), hu.sensors)
        assertEquals(1, hu.audioSinks.size)
    }

    @Test
    fun streamsVideoAndReceivesTouch() {
        val server = ServerSocket(0)
        val big = ByteArray(40_000) { it.toByte() }   // needs 3 frames
        val received = ArrayList<Pair<Int, ByteArray>>()
        val hu = thread { FakeHu(server.accept(), sdr).run(received) }
        val sock = Socket("127.0.0.1", server.localPort)
        val session = AapSession(sock.getInputStream(), sock.getOutputStream(), ::println)
        val touched = CountDownLatch(1)
        var touch: List<Triple<Int, Int, Int>>? = null
        lateinit var services: AapServices
        services = AapServices(session, ::println, object : AapServices.Listener {
            override fun onVideoReady(config: HeadUnit.VideoConfig) {
                thread {
                    services.sendVideoConfig(byteArrayOf(0, 0, 0, 1, 0x67))
                    services.sendVideoFrame(1234, big)
                }
            }
            override fun onTouch(action: Int, actionIndex: Int, pointers: List<Triple<Int, Int, Int>>) {
                touch = pointers; touched.countDown()
            }
        })
        session.services = services
        thread { session.run() }
        assertTrue(touched.await(10, TimeUnit.SECONDS), "no touch")
        hu.join(5000)
        session.close("test"); sock.close(); server.close()
        assertEquals(listOf(Triple(0, 100, 200)), touch)
        val types = received.map { it.first }
        assertTrue(0x8001 in types && 0x0001 in types && 0x0000 in types, "types $types")
        val frame = received.first { it.first == 0x0000 }.second
        assertEquals(8 + big.size, frame.size)
        assertTrue(big.contentEquals(frame.copyOfRange(8, frame.size)))
    }

    /** Minimal HU: TLS client, answers discovery/open/setup, records media messages, sends a touch. */
    private class FakeHu(private val s: Socket, private val sdr: ByteArray) {
        private val io = Frames.Io(s.getInputStream(), s.getOutputStream())
        private val engine = SSLContext.getInstance("TLS").apply { init(null, arrayOf(AapSession.Companion.TrustAll), null) }
            .createSSLEngine().apply { useClientMode = true; enabledProtocols = arrayOf("TLSv1.2") }
        private val netIn = ByteBuffer.allocate(512 * 1024)
        private val app = ByteBuffer.allocate(512 * 1024)
        private val parts = HashMap<Int, ByteArrayOutputStream>()

        fun send(ch: Int, type: Int, p: ByteArray, enc: Boolean = true, control: Boolean = false) {
            val m = byteArrayOf((type shr 8).toByte(), type.toByte()) + p
            val out = if (enc) ByteBuffer.allocate(64 * 1024).also { engine.wrap(ByteBuffer.wrap(m), it); it.flip() }
                .let { b -> ByteArray(b.limit()).also { b.get(it) } } else m
            io.write(ch, 3 or (if (enc) 8 else 0) or (if (control) 4 else 0), out)
        }

        /** Next complete message as (channel, type, body). */
        fun next(): Triple<Int, Int, ByteArray> {
            while (true) {
                val f = io.read()
                val data = if (f.encrypted) {
                    netIn.put(f.payload); netIn.flip(); app.clear(); engine.unwrap(netIn, app); netIn.compact(); app.flip()
                    ByteArray(app.limit()).also { app.get(it) }
                } else f.payload
                val b = parts.getOrPut(f.channel) { ByteArrayOutputStream() }
                if (f.first) b.reset()
                b.write(data)
                if (!f.last) continue
                val m = b.toByteArray()
                return Triple(f.channel, ((m[0].toInt() and 0xFF) shl 8) or (m[1].toInt() and 0xFF), m.copyOfRange(2, m.size))
            }
        }

        fun run(received: MutableList<Pair<Int, ByteArray>>) {
            send(0, 1, byteArrayOf(0, 1, 0, 1), enc = false)
            next()
            engine.beginHandshake()
            while (true) {
                when (engine.handshakeStatus) {
                    HandshakeStatus.NEED_TASK -> while (true) { (engine.delegatedTask ?: break).run() }
                    HandshakeStatus.NEED_WRAP -> {
                        val out = ByteBuffer.allocate(64 * 1024); engine.wrap(ByteBuffer.allocate(0), out); out.flip()
                        send(0, 3, ByteArray(out.limit()).also { out.get(it) }, enc = false)
                    }
                    HandshakeStatus.NEED_UNWRAP, HandshakeStatus.NEED_UNWRAP_AGAIN -> {
                        netIn.flip(); val r = engine.unwrap(netIn, app); netIn.compact()
                        if (r.status == javax.net.ssl.SSLEngineResult.Status.BUFFER_UNDERFLOW) {
                            val f = io.read(); netIn.put(f.payload, 2, f.payload.size - 2)
                        }
                    }
                    else -> break
                }
            }
            send(0, 4, Pb.Writer().uint(1, 0).toByteArray(), enc = false)
            while (true) {
                val (ch, type, p) = next()
                when {
                    ch == 0 && type == 5 -> send(0, 6, sdr)
                    type == 7 -> send(ch, 8, Pb.Writer().uint(1, 0).toByteArray(), control = true)
                    ch == 3 && type == 0x8000 -> send(3, 0x8003, Pb.Writer().uint(1, 2).uint(2, 2).uint(3, 0).toByteArray())
                    ch == 3 -> {
                        received += type to p
                        if (type == 0x0000) {
                            send(3, 0x8004, Pb.Writer().uint(1, 1).uint(2, 1).toByteArray())
                            val pointer = Pb.Writer().uint(1, 100).uint(2, 200).uint(3, 0)
                            send(1, 0x8001, Pb.Writer().uint(1, 1).msg(3, Pb.Writer().msg(1, pointer).uint(2, 0).uint(3, 0)).toByteArray())
                            Thread.sleep(300); s.close(); return
                        }
                    }
                }
            }
        }
    }
}
