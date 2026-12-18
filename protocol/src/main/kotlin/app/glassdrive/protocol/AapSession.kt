package app.glassdrive.protocol

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult.HandshakeStatus
import javax.net.ssl.SSLEngineResult.Status
import javax.net.ssl.X509TrustManager

/**
 * Phone side of an Android Auto session, M0 scope: version exchange, TLS (phone = TLS server),
 * auth complete, service discovery. Reports how far the head unit lets us get.
 */
class AapSession(
    input: InputStream,
    output: OutputStream,
    private val log: (String) -> Unit,
    private val engine: SSLEngine = defaultEngine(),
    /** called once when the socket read timeout first fires and nothing arrived yet */
    private val onIdle: (() -> Unit)? = null,
    /** no data for this long ends the session (the dongle streams acks constantly; a real HU may idle) */
    private val silenceLimitMs: Long = SILENCE_LIMIT_MS,
) {
    enum class Stage { CONNECTED, VERSION, TLS, AUTHENTICATED, DISCOVERED, STREAMING }

    /** Handles everything after service discovery (see [AapServices]); null = log only. */
    var services: AapServices? = null
    @Volatile var closed = false
        private set
    private val sendLock = Object()
    private val rx = sortedMapOf<String, Int>()
    private var rxLogged = 0L
    private var lastRx = System.currentTimeMillis()

    fun close(reason: String) {
        if (closed) return
        closed = true
        log("session closed: $reason")
        services?.onClosed(reason)
    }

    internal fun advance(to: Stage) { stage = to }

    object Ctrl {
        const val VERSION_REQUEST = 1
        const val VERSION_RESPONSE = 2
        const val SSL_HANDSHAKE = 3
        const val AUTH_COMPLETE = 4
        const val SERVICE_DISCOVERY_REQUEST = 5
        const val SERVICE_DISCOVERY_RESPONSE = 6
        const val CHANNEL_OPEN_REQUEST = 7
        const val CHANNEL_OPEN_RESPONSE = 8
        const val PING_REQUEST = 0x0B
        const val PING_RESPONSE = 0x0C
        const val SHUTDOWN_REQUEST = 0x0F
        const val SHUTDOWN_RESPONSE = 0x10
        const val AUDIO_FOCUS_REQUEST = 0x12
        const val AUDIO_FOCUS_NOTIFICATION = 0x13
    }

    private val io = Frames.Io(input, output)
    private val netIn = ByteBuffer.allocate(256 * 1024)
    private val appIn = ByteBuffer.allocate(256 * 1024)
    private val pending = HashMap<Int, ByteArrayOutputStream>()

    var stage = Stage.CONNECTED
        private set
    var serviceDiscovery: ByteArray? = null
        private set

    /** Runs until the head unit closes the connection, [stopAfter] is reached, or an error. */
    fun run(stopAfter: Stage? = null) {
        try { loop(stopAfter) } finally { close("reader ended at $stage") }
    }

    private fun loop(stopAfter: Stage?) {
        var idleSent = false
        while (!closed && (stopAfter == null || stage < stopAfter)) {
            val frame = try {
                io.read()
            } catch (e: SocketTimeoutException) {
                if (!idleSent && stage == Stage.CONNECTED) { idleSent = true; onIdle?.invoke() }
                if (System.currentTimeMillis() - lastRx > silenceLimitMs) { close("HU silent for ${silenceLimitMs / 1000} s"); break }
                continue
            }
            lastRx = System.currentTimeMillis()
            val data = if (frame.encrypted) decrypt(frame.payload) else frame.payload
            val buf = pending.getOrPut(frame.channel) { ByteArrayOutputStream() }
            if (frame.first) buf.reset()
            buf.write(data)
            if (!frame.last) continue
            val msg = buf.toByteArray().also { buf.reset() }
            if (msg.size < 2) { log("ch${frame.channel}: short message"); continue }
            val type = ((msg[0].toInt() and 0xFF) shl 8) or (msg[1].toInt() and 0xFF)
            val body = msg.copyOfRange(2, msg.size)
            val key = "ch${frame.channel}:0x${type.toString(16)}"
            rx[key] = (rx[key] ?: 0) + 1
            if (System.currentTimeMillis() - rxLogged > 5000) {
                rxLogged = System.currentTimeMillis(); log("rx $rx"); rx.clear()
            }
            if (frame.channel != 0) {
                val s = services
                if (s != null) s.onChannelMessage(frame.channel, type, body, frame.flags and Frames.CONTROL != 0)
                else log("ch${frame.channel} type $type (${body.size} bytes)")
            } else handle(type, body, frame.encrypted)
        }
    }

    private fun handle(type: Int, p: ByteArray, encrypted: Boolean) {
        when (type) {
            Ctrl.VERSION_REQUEST -> {
                val major = u16(p, 0); val minor = u16(p, 2)
                log("HU version request $major.$minor")
                send(Ctrl.VERSION_RESPONSE, byteArrayOf(0, major.toByte(), 0, minor.toByte(), 0, 0), encrypted = false)
                stage = Stage.VERSION
                engine.beginHandshake()
            }
            Ctrl.VERSION_RESPONSE -> {
                log("HU version response ${u16(p, 0)}.${u16(p, 2)} status ${if (p.size >= 6) u16(p, 4) else -1}")
                stage = Stage.VERSION
                engine.beginHandshake()
                handshake()   // in case we are the side that has to speak first
            }
            Ctrl.SSL_HANDSHAKE -> {
                stage = Stage.TLS
                netIn.put(p)
                handshake()
            }
            Ctrl.AUTH_COMPLETE -> {
                log("AUTH_COMPLETE from HU: ${Pb.dump(p).trim()}")
                peerCertificate()?.let { log("HU certificate: ${it.subjectX500Principal} / issuer ${it.issuerX500Principal}") }
                stage = Stage.AUTHENTICATED
                val sdr = Pb.Writer().str(4, "GlassDrive").str(5, "GlassDrive").toByteArray()
                send(Ctrl.SERVICE_DISCOVERY_REQUEST, sdr, encrypted = true)
                log("sent SERVICE_DISCOVERY_REQUEST")
            }
            Ctrl.SERVICE_DISCOVERY_RESPONSE -> {
                serviceDiscovery = p
                stage = Stage.DISCOVERED
                log("SERVICE_DISCOVERY_RESPONSE (${p.size} bytes): ${p.joinToString("") { "%02x".format(it) }}")
                services?.onServiceDiscovery(p)
            }
            Ctrl.PING_REQUEST -> send(Ctrl.PING_RESPONSE, p, encrypted = encrypted)
            Ctrl.SHUTDOWN_REQUEST -> {
                log("HU shutdown request: ${Pb.dump(p).trim()}")
                send(Ctrl.SHUTDOWN_RESPONSE, ByteArray(0), encrypted = encrypted)
                close("HU shutdown")
            }
            else -> log("control type 0x${type.toString(16)} (${p.size} bytes, encrypted=$encrypted): ${Pb.dump(p).trim()}")
        }
    }

    fun sendVersionRequest(major: Int = 1, minor: Int = 1) {
        log("sending version request $major.$minor")
        send(Ctrl.VERSION_REQUEST, byteArrayOf(0, major.toByte(), 0, minor.toByte()), encrypted = false)
    }

    /**
     * Sends one message, split into frames of at most [Frames.MAX_PAYLOAD] plain bytes, each sealed
     * on its own. Thread-safe. [control] marks control-type messages on service channels.
     */
    fun send(type: Int, payload: ByteArray, encrypted: Boolean = true, channel: Int = 0, control: Boolean = false) {
        val msg = ByteArray(payload.size + 2)
        msg[0] = (type shr 8).toByte(); msg[1] = type.toByte()
        payload.copyInto(msg, 2)
        val base = (if (encrypted) Frames.ENCRYPTED else 0) or (if (control) Frames.CONTROL else 0)
        val t0 = System.currentTimeMillis()
        synchronized(sendLock) { // TLS records must go out in the order they were sealed
            val waited = System.currentTimeMillis() - t0
            if (waited > 300) log("send ch$channel 0x${type.toString(16)} waited ${waited}ms for the lock")
            var off = 0
            do {
                val end = minOf(msg.size, off + Frames.MAX_PAYLOAD)
                val chunk = if (off == 0 && end == msg.size) msg else msg.copyOfRange(off, end)
                val flags = base or (if (off == 0) Frames.FIRST else 0) or (if (end == msg.size) Frames.LAST else 0)
                io.write(channel, flags, if (encrypted) encrypt(chunk) else chunk, msg.size)
                off = end
            } while (off < msg.size)
        }
        val took = System.currentTimeMillis() - t0
        if (took > 300) log("send ch$channel 0x${type.toString(16)} ${msg.size} bytes took ${took}ms")
    }

    private fun handshake() {
        val out = ByteArrayOutputStream()
        val netOut = ByteBuffer.allocate(engine.session.packetBufferSize + 1024)
        loop@ while (true) {
            when (engine.handshakeStatus) {
                HandshakeStatus.NEED_TASK -> while (true) { (engine.delegatedTask ?: break).run() }
                HandshakeStatus.NEED_WRAP -> {
                    netOut.clear()
                    val r = engine.wrap(EMPTY, netOut)
                    netOut.flip()
                    out.write(netOut.array(), 0, netOut.limit())
                    if (r.status == Status.CLOSED) break@loop
                }
                HandshakeStatus.NEED_UNWRAP, HandshakeStatus.NEED_UNWRAP_AGAIN -> {
                    netIn.flip()
                    val r = engine.unwrap(netIn, appIn)
                    netIn.compact()
                    if (r.status == Status.BUFFER_UNDERFLOW || r.status == Status.CLOSED) break@loop
                }
                else -> break@loop
            }
        }
        if (out.size() > 0) send(Ctrl.SSL_HANDSHAKE, out.toByteArray(), encrypted = false)
        val hs = engine.handshakeStatus
        if (hs == HandshakeStatus.NOT_HANDSHAKING || hs == HandshakeStatus.FINISHED) {
            log("TLS handshake done: ${engine.session.protocol} ${engine.session.cipherSuite}")
        }
    }

    private fun decrypt(data: ByteArray): ByteArray {
        netIn.put(data)
        netIn.flip()
        val out = ByteArrayOutputStream()
        while (netIn.hasRemaining()) {
            appIn.clear()
            val r = engine.unwrap(netIn, appIn)
            appIn.flip()
            out.write(appIn.array(), 0, appIn.limit())
            if (r.status != Status.OK) break
        }
        netIn.compact()
        return out.toByteArray()
    }

    private fun encrypt(plain: ByteArray): ByteArray {
        val src = ByteBuffer.wrap(plain)
        val out = ByteArrayOutputStream()
        val netOut = ByteBuffer.allocate(engine.session.packetBufferSize + 1024)
        while (src.hasRemaining()) {
            netOut.clear()
            val r = engine.wrap(src, netOut)
            check(r.status == Status.OK) { "wrap ${r.status}" }
            netOut.flip()
            out.write(netOut.array(), 0, netOut.limit())
        }
        return out.toByteArray()
    }

    private fun peerCertificate(): X509Certificate? =
        runCatching { engine.session.peerCertificates.firstOrNull() as? X509Certificate }.getOrNull()

    companion object {
        private val EMPTY = ByteBuffer.allocate(0)
        /** The HU pings every few seconds; this long without any message means it is gone. */
        const val SILENCE_LIMIT_MS = 15_000L
        private fun u16(b: ByteArray, at: Int) =
            if (b.size >= at + 2) ((b[at].toInt() and 0xFF) shl 8) or (b[at + 1].toInt() and 0xFF) else -1

        /** Accepts any head-unit certificate (logged), presents the M0 self-signed one. */
        fun defaultEngine(): SSLEngine {
            val ks = KeyStore.getInstance("PKCS12")
            AapSession::class.java.getResourceAsStream("/m0/selfsigned.p12")!!.use { ks.load(it, PASS) }
            val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(ks, PASS) }
            val ctx = SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, arrayOf(TrustAll), null) }
            return ctx.createSSLEngine().apply {
                useClientMode = false
                wantClientAuth = true
                enabledProtocols = arrayOf("TLSv1.2")
            }
        }

        private val PASS = "glassdrive".toCharArray()

        object TrustAll : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
    }
}
