package app.glassdrive.protocol

/**
 * Everything after service discovery: opens the video, input and sensor channels, negotiates the
 * video stream, forwards touch/keys/sensors to [Listener]. Send functions are thread-safe.
 */
class AapServices(private val s: AapSession, private val log: (String) -> Unit, private val listener: Listener) {

    /** Callbacks, called on the session's reader thread. */
    interface Listener {
        fun onHeadUnit(hu: HeadUnit) {}
        /** Video stream accepted: start encoding at this size, then [sendVideoConfig]/[sendVideoFrame]. */
        fun onVideoReady(config: HeadUnit.VideoConfig) {}
        fun onVideoFocus(focused: Boolean) {}
        /** An audio sink (media/guidance/system) accepts PCM now: call [sendAudio]. */
        fun onAudioReady(sink: HeadUnit.Audio) {}
        /** MotionEvent-style action (0 down, 1 up, 2 move, 5/6 pointer down/up); pointers as (id, x, y). */
        fun onTouch(action: Int, actionIndex: Int, pointers: List<Triple<Int, Int, Int>>) {}
        fun onKey(keycode: Int, down: Boolean, longPress: Boolean) {}
        fun onSensor(type: Int, data: ByteArray) {}
        fun onClosed(reason: String) {}
    }

    object Msg {
        const val DATA_WITH_TIMESTAMP = 0x0000
        const val CODEC_CONFIG = 0x0001
        const val SETUP = 0x8000
        const val START = 0x8001
        const val CONFIG = 0x8003
        const val ACK = 0x8004
        const val VIDEO_FOCUS_REQUEST = 0x8007
        const val VIDEO_FOCUS_NOTIFICATION = 0x8008
        const val INPUT_EVENT = 0x8001
        const val KEY_BINDING_REQUEST = 0x8002
        const val KEY_BINDING_RESPONSE = 0x8003
        const val SENSOR_START_REQUEST = 0x8001
        const val SENSOR_EVENT = 0x8003
        const val SENSOR_NIGHT = 10
        const val SENSOR_DRIVING_STATUS = 13
    }

    var headUnit: HeadUnit? = null
        private set
    private val ackLock = Object()
    private var unacked = 0
    private var maxUnacked = 4
    /** frames allowed in flight beyond the head unit's max_unacked (pipelining; see CarDisplay) */
    @Volatile var extraVideoWindow = 0
    private var videoSession = 0
    private var acks = 0
    private var stalls = 0

    fun onServiceDiscovery(sdr: ByteArray) {
        val hu = HeadUnit.parse(sdr).also { headUnit = it }
        log("head unit: $hu")
        listener.onHeadUnit(hu)
        (listOfNotNull(hu.video?.channel, hu.input?.channel, hu.sensorChannel) + hu.audioSinks.map { it.channel }).forEach { ch ->
            s.send(AapSession.Ctrl.CHANNEL_OPEN_REQUEST, Pb.Writer().uint(1, 0).uint(2, ch.toLong()).toByteArray(),
                channel = ch, control = true)
        }
    }

    fun onChannelMessage(ch: Int, type: Int, p: ByteArray, control: Boolean) {
        val f = runCatching { Pb.parse(p) }.getOrDefault(emptyList())
        if (control) { opened(ch, type, f, p); return }
        val hu = headUnit
        val sink = hu?.audioSinks?.firstOrNull { it.channel == ch }
        when {
            sink != null -> audio(sink, type, f, p)
            hu?.video != null && ch == hu.video.channel -> video(hu.video, type, f, p)
            hu?.input != null && ch == hu.input.channel -> when (type) {
                Msg.INPUT_EVENT -> input(f)
                Msg.KEY_BINDING_RESPONSE -> log("key binding: ${Pb.dump(p).trim()}")
                else -> log("input ch type 0x${type.toString(16)}")
            }
            ch == hu?.sensorChannel -> when (type) {
                Msg.SENSOR_EVENT -> f.forEach { e -> e.bytes?.let { listener.onSensor(e.number, it) } }
                else -> log("sensor ch type 0x${type.toString(16)}: ${Pb.dump(p).trim()}")
            }
            else -> log("ch$ch type 0x${type.toString(16)} (${p.size} bytes)")
        }
    }

    private fun opened(ch: Int, type: Int, f: List<Pb.Field>, p: ByteArray) {
        if (type != AapSession.Ctrl.CHANNEL_OPEN_RESPONSE) { log("ch$ch control $type: ${Pb.dump(p).trim()}"); return }
        val status = f.num(1)
        log("ch$ch opened, status $status")
        if (status != 0) return
        val hu = headUnit ?: return
        if (hu.audioSinks.any { it.channel == ch }) { s.send(Msg.SETUP, Pb.Writer().uint(1, 1).toByteArray(), channel = ch); return } // PCM
        when (ch) {
            hu.video?.channel -> s.send(Msg.SETUP, Pb.Writer().uint(1, 3).toByteArray(), channel = ch)
            hu.input?.channel -> {
                val w = Pb.Writer()
                hu.input.keycodes.forEach { w.uint(1, it.toLong()) }
                s.send(Msg.KEY_BINDING_REQUEST, w.toByteArray(), channel = ch)
            }
            hu.sensorChannel -> listOf(Msg.SENSOR_NIGHT, Msg.SENSOR_DRIVING_STATUS).filter { it in hu.sensors }.forEach {
                s.send(Msg.SENSOR_START_REQUEST, Pb.Writer().uint(1, it.toLong()).uint(2, 0).toByteArray(), channel = ch)
            }
        }
    }

    /** Per audio sink: ack window and whether the stream was started. */
    private data class AudioPacket(val timestampUs: Long, val pcm: ByteArray)
    private class AudioState(
        var unacked: Int = 0,
        var max: Int = 4,
        var started: Boolean = false,
        var configured: Boolean = false,
        var sent: Long = 0,
        val pending: java.util.ArrayDeque<AudioPacket> = java.util.ArrayDeque(),
    )
    private val audioStates = HashMap<Int, AudioState>()
    // Waiting chunks (20 ms each) are merged into one packet on the next ack; beyond ~500 ms the
    // oldest is dropped so a stalled link cannot build up lasting audio lag.
    private val maxPendingAudio = 25
    private val maxMergedAudio = 12
    private fun concat(parts: List<AudioPacket>): ByteArray {
        val out = ByteArray(parts.sumOf { it.pcm.size })
        var o = 0
        for (p in parts) { p.pcm.copyInto(out, o); o += p.pcm.size }
        return out
    }
    private var focusRequested = false

    private fun audio(sink: HeadUnit.Audio, type: Int, f: List<Pb.Field>, p: ByteArray) {
        val st = synchronized(audioStates) { audioStates.getOrPut(sink.channel) { AudioState() } }
        when (type) {
            Msg.CONFIG -> {
                synchronized(audioStates) { st.max = f.num(2).takeIf { it > 0 } ?: 4; st.configured = true }
                // 19.12.: a started guidance/system channel reaches the radio as "navigation speaking"
                // (dongle: naviStart, never a stop) and NeoKit ducked the music to 30 % for the whole
                // drive. Like Android Auto, only media starts now; the others start with their first sound.
                if (startsAtSetup(sink.type)) startStream(sink.channel, st)
                log("audio ch${sink.channel} type ${sink.type} ${sink.rate}/${sink.bits}/${sink.channels}: status ${f.num(1)} maxUnacked ${st.max}")
                if (!focusRequested) { focusRequested = true; s.send(AapSession.Ctrl.AUDIO_FOCUS_REQUEST, Pb.Writer().uint(1, 1).toByteArray()) }
                listener.onAudioReady(sink)
            }
            Msg.ACK -> {
                val ready = ArrayList<AudioPacket>()
                synchronized(audioStates) {
                    st.unacked = (st.unacked - f.num(2).coerceAtLeast(1)).coerceAtLeast(0)
                    // 18.12.: the dongle allows one unacked chunk and acks slower than 20 ms now and then;
                    // send everything that waited as ONE packet instead of dropping (stutter in the car)
                    while (st.pending.isNotEmpty() && st.unacked < st.max) {
                        val first = st.pending.removeFirst()
                        val parts = arrayListOf(first)
                        while (st.pending.isNotEmpty() && parts.size < maxMergedAudio) parts += st.pending.removeFirst()
                        ready += if (parts.size == 1) first else AudioPacket(first.timestampUs, concat(parts))
                        st.unacked++
                    }
                }
                ready.forEach { sendAudioPacket(sink.channel, st, it) }
            }
            else -> log("audio ch${sink.channel} type 0x${type.toString(16)}: ${Pb.dump(p).trim()}")
        }
    }

    /**
     * One PCM chunk (the sink's own rate/format) to an audio channel. Never blocks: a chunk that
     * does not fit the ack window is dropped, so a slow head unit costs audio, not the video.
     */
    fun sendAudio(channel: Int, timestampUs: Long, pcm: ByteArray): Boolean {
        val st = synchronized(audioStates) { audioStates[channel] } ?: return false
        val packet = AudioPacket(timestampUs, pcm)
        if (synchronized(audioStates) { st.configured && !st.started }) startStream(channel, st)
        synchronized(audioStates) {
            if (!st.started) return false
            if (st.unacked >= st.max) {
                if (st.pending.size >= maxPendingAudio) st.pending.removeFirst()
                st.pending.addLast(packet)
                return true
            }
            st.unacked++
        }
        sendAudioPacket(channel, st, packet)
        return true
    }

    private fun startStream(channel: Int, st: AudioState) {
        synchronized(audioStates) { if (st.started) return; st.started = true }
        videoSession++
        s.send(Msg.START, Pb.Writer().uint(1, videoSession.toLong()).uint(2, 0).toByteArray(), channel = channel)
    }

    private fun sendAudioPacket(channel: Int, st: AudioState, packet: AudioPacket) {
        val p = ByteArray(8 + packet.pcm.size)
        for (i in 0 until 8) p[i] = (packet.timestampUs ushr (56 - 8 * i)).toByte()
        packet.pcm.copyInto(p, 8)
        s.send(Msg.DATA_WITH_TIMESTAMP, p, channel = channel)
        st.sent++
        if (st.sent == 1L || st.sent % 1000 == 0L) log("audio ch$channel chunks sent: ${st.sent}")
    }

    private fun video(v: HeadUnit.Video, type: Int, f: List<Pb.Field>, p: ByteArray) {
        when (type) {
            Msg.CONFIG -> {
                maxUnacked = f.num(2).takeIf { it > 0 } ?: 4
                val idx = f.firstOrNull { it.number == 3 }
                    ?.let { if (it.wireType == 0) it.varint.toInt() else it.bytes?.firstOrNull()?.toInt() } ?: 0
                val requested = v.configs.getOrNull(idx) ?: v.configs.firstOrNull()
                val cfg = v.configs.firstOrNull { it.width == 1280 && it.height == 720 } ?: requested
                    ?: HeadUnit.VideoConfig(0, 1, 30, 0, 0, 160)
                log("video setup: status ${f.num(1)} maxUnacked $maxUnacked requested=${requested?.width}x${requested?.height} selected=${cfg.width}x${cfg.height}")
                videoSession++
                s.send(Msg.START, Pb.Writer().uint(1, videoSession.toLong()).uint(2, cfg.index.toLong()).toByteArray(), channel = v.channel)
                s.advance(AapSession.Stage.STREAMING)
                listener.onVideoReady(cfg)
            }
            Msg.ACK -> synchronized(ackLock) {
                val rtt = (System.nanoTime() - lastSentNs) / 1000
                if (rtt in 0..2_000_000) { rttSum += rtt; rttN++; if (rtt > rttMax) rttMax = rtt }
                if (++acks == 1 || acks % 300 == 0) {
                    log("video acks: $acks, ack time avg ${if (rttN > 0) rttSum / rttN / 1000 else 0} ms max ${rttMax / 1000} ms")
                    rttSum = 0; rttN = 0; rttMax = 0
                }
                unacked = (unacked - f.num(2).coerceAtLeast(1)).coerceAtLeast(0)
                ackLock.notifyAll()
            }
            Msg.VIDEO_FOCUS_NOTIFICATION -> {
                log("video focus: ${Pb.dump(p).trim()}")
                listener.onVideoFocus(f.num(1) == 1)
            }
            else -> log("video ch type 0x${type.toString(16)}: ${Pb.dump(p).trim()}")
        }
    }

    private fun input(fields: List<Pb.Field>) {
        for (f in fields) {
            val b = f.bytes ?: continue
            when (f.number) {
                3 -> { // touch event
                    val t = Pb.parse(b)
                    val pointers = t.filter { it.number == 1 && it.bytes != null }.map {
                        val q = Pb.parse(it.bytes!!)
                        Triple(q.num(3), q.num(1), q.num(2))
                    }
                    listener.onTouch(t.num(3), t.num(2), pointers)
                }
                4 -> Pb.parse(b).filter { it.number == 1 && it.bytes != null }.forEach { k -> // key event
                    val q = Pb.parse(k.bytes!!)
                    listener.onKey(q.num(1), q.num(2) == 1, q.num(4) == 1)
                }
            }
        }
    }

    /** H.264 SPS/PPS (MediaCodec BUFFER_FLAG_CODEC_CONFIG output). */
    fun sendVideoConfig(csd: ByteArray) {
        val ch = headUnit?.video?.channel ?: return
        s.send(Msg.CODEC_CONFIG, csd, channel = ch)
    }

    @Volatile private var lastSentNs = 0L
    private var rttSum = 0L; private var rttN = 0; private var rttMax = 0L

    /** One encoded frame; waits (bounded) while the head unit has too many frames unacknowledged. */
    /**
     * Never exceeds the head unit's ack window (the dongle drops the session when flooded).
     * Returns false when the frame was dropped; the caller then has to restart from a key frame.
     * A key frame waits longer and, if acks were lost altogether, resets the window.
     */
    fun sendVideoFrame(timestampUs: Long, data: ByteArray, keyFrame: Boolean = false): Boolean {
        val ch = headUnit?.video?.channel ?: return false
        synchronized(ackLock) {
            val until = System.currentTimeMillis() + if (keyFrame) 2000 else 100
            while (unacked >= maxUnacked + extraVideoWindow && !s.closed && System.currentTimeMillis() < until) ackLock.wait(10)
            if (unacked >= maxUnacked + extraVideoWindow) {
                if (++stalls == 1 || stalls % 30 == 0) log("video window full: $stalls frames dropped (unacked $unacked)")
                if (!keyFrame) return false
                unacked = 0
            }
            unacked++
        }
        val p = ByteArray(8 + data.size)
        for (i in 0 until 8) p[i] = (timestampUs ushr (56 - 8 * i)).toByte()
        data.copyInto(p, 8)
        lastSentNs = System.nanoTime()
        s.send(Msg.DATA_WITH_TIMESTAMP, p, channel = ch)
        return true
    }

    fun onClosed(reason: String) {
        synchronized(ackLock) { ackLock.notifyAll() }
        listener.onClosed(reason)
    }

    private fun List<Pb.Field>.num(n: Int) = (firstOrNull { it.number == n && it.wireType == 0 }?.varint ?: 0L).toInt()
}

/** AAP AudioStreamType: 1 guidance, 2 system, 3 media, 4 telephony. Only media plays from the start. */
internal const val AUDIO_MEDIA = 3
internal fun startsAtSetup(audioStreamType: Int) = audioStreamType == AUDIO_MEDIA
