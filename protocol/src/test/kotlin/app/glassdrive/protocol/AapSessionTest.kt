package app.glassdrive.protocol

import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult.HandshakeStatus
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AapSessionTest {

    @Test
    fun protobufRoundTrip() {
        val b = Pb.Writer().str(1, "AutoKit-7548").uint(2, 5288).toByteArray()
        val f = Pb.parse(b)
        assertEquals("AutoKit-7548", f[0].string)
        assertEquals(5288L, f[1].varint)
    }

    @Test
    fun bootstrapFraming() {
        val out = ByteArrayOutputStream()
        WirelessBootstrap.Channel(ByteArray(0).inputStream(), out)
            .write(WirelessBootstrap.START_RESPONSE, WirelessBootstrap.startResponse(WirelessBootstrap.Target("192.168.50.2", 5288)))
        val msg = WirelessBootstrap.Channel(out.toByteArray().inputStream(), ByteArrayOutputStream()).read()
        assertEquals(WirelessBootstrap.START_RESPONSE, msg.id)
        assertEquals("192.168.50.2", Pb.parse(msg.payload)[0].string)
    }

    /** Fake head unit: version request, TLS client, auth complete, answers service discovery. */
    @Test
    fun reachesServiceDiscoveryAgainstFakeHeadUnit() {
        val server = ServerSocket(0)
        val hu = thread { FakeHeadUnit(server.accept()).run() }
        val sock = Socket("127.0.0.1", server.localPort)
        val lines = ArrayList<String>()
        val session = AapSession(sock.getInputStream(), sock.getOutputStream(), { lines += it; println(it) })
        session.run(stopAfter = AapSession.Stage.DISCOVERED)
        hu.join(5000)
        sock.close(); server.close()
        assertEquals(AapSession.Stage.DISCOVERED, session.stage)
        assertTrue(Pb.dump(session.serviceDiscovery!!).contains("FakeHU"))
    }

    private class FakeHeadUnit(private val s: Socket) {
        private val io = Frames.Io(s.getInputStream(), s.getOutputStream())
        private val engine: SSLEngine = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(AapSession.Companion.TrustAll), null)
        }.createSSLEngine().apply { useClientMode = true; enabledProtocols = arrayOf("TLSv1.2") }
        private val netIn = ByteBuffer.allocate(256 * 1024)
        private val app = ByteBuffer.allocate(256 * 1024)

        fun send(type: Int, p: ByteArray, enc: Boolean) {
            val m = byteArrayOf((type shr 8).toByte(), type.toByte()) + p
            io.write(0, 3 or (if (enc) 8 else 0), if (enc) wrap(m) else m)
        }

        fun wrap(m: ByteArray): ByteArray {
            val out = ByteBuffer.allocate(64 * 1024); engine.wrap(ByteBuffer.wrap(m), out); out.flip()
            return ByteArray(out.limit()).also { out.get(it) }
        }

        fun run() {
            send(1, byteArrayOf(0, 1, 0, 1), false)
            check(io.read().payload[1].toInt() == 2) // version response
            engine.beginHandshake()
            while (true) {
                when (engine.handshakeStatus) {
                    HandshakeStatus.NEED_TASK -> while (true) { (engine.delegatedTask ?: break).run() }
                    HandshakeStatus.NEED_WRAP -> {
                        val out = ByteBuffer.allocate(64 * 1024); engine.wrap(ByteBuffer.allocate(0), out); out.flip()
                        send(3, ByteArray(out.limit()).also { out.get(it) }, false)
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
            send(4, Pb.Writer().uint(1, 0).toByteArray(), false)
            val f = io.read()
            check(f.encrypted)
            netIn.put(f.payload); netIn.flip(); app.clear(); engine.unwrap(netIn, app); netIn.compact(); app.flip()
            check(app.get(1).toInt() == 5) // service discovery request
            send(6, Pb.Writer().str(4, "FakeHU").toByteArray(), true)
            Thread.sleep(200)
            s.close()
        }
    }
}
