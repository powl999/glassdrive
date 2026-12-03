package app.glassdrive.protocol

import app.glassdrive.protocol.Pb.str
import app.glassdrive.protocol.Pb.uint

/** What the head unit offers, parsed from its ServiceDiscoveryResponse. */
data class HeadUnit(
    val name: String?,
    val model: String?,
    val video: Video?,
    val input: Input?,
    val sensorChannel: Int?,
    val sensors: List<Int>,
    val audioSinks: List<Audio>,
    val micChannel: Int?,
    val otherChannels: List<Int>,
) {
    data class VideoConfig(val index: Int, val resolution: Int, val fps: Int, val marginW: Int, val marginH: Int, val dpi: Int) {
        val width get() = RESOLUTIONS[resolution]?.first ?: 800
        val height get() = RESOLUTIONS[resolution]?.second ?: 480
    }
    data class Video(val channel: Int, val configs: List<VideoConfig>)
    data class Input(val channel: Int, val keycodes: List<Int>, val touchW: Int, val touchH: Int)
    data class Audio(val channel: Int, val type: Int, val rate: Int, val bits: Int, val channels: Int)

    companion object {
        /** AAP VideoCodecResolutionType -> pixels. */
        val RESOLUTIONS = mapOf(
            1 to (800 to 480), 2 to (1280 to 720), 3 to (1920 to 1080), 4 to (2560 to 1440),
            5 to (3840 to 2160), 6 to (720 to 1280), 7 to (1080 to 1920), 8 to (1440 to 2560), 9 to (2160 to 3840),
        )

        fun parse(sdr: ByteArray): HeadUnit {
            val top = Pb.parse(sdr)
            var video: Video? = null
            var input: Input? = null
            var sensorChannel: Int? = null
            val sensors = ArrayList<Int>()
            val audio = ArrayList<Audio>()
            var mic: Int? = null
            val other = ArrayList<Int>()
            for (svc in top.filter { it.number == 1 && it.bytes != null }) {
                val f = Pb.parse(svc.bytes!!)
                val id = f.uint(1)?.toInt() ?: continue
                val sensor = f.sub(2); val media = f.sub(3); val inp = f.sub(4); val micSrc = f.sub(5)
                when {
                    sensor != null -> {
                        sensorChannel = id
                        sensor.filter { it.number == 1 && it.bytes != null }
                            .forEach { s -> Pb.parse(s.bytes!!).uint(1)?.let { sensors += it.toInt() } }
                    }
                    media != null && media.uint(1) == 3L -> {
                        val cfgs = media.filter { it.number == 4 && it.bytes != null }.mapIndexed { i, c ->
                            val v = Pb.parse(c.bytes!!)
                            VideoConfig(i, v.uint(1)?.toInt() ?: 1, if (v.uint(2) == 1L) 60 else 30,
                                v.uint(3)?.toInt() ?: 0, v.uint(4)?.toInt() ?: 0, v.uint(5)?.toInt() ?: 160)
                        }
                        video = Video(id, cfgs)
                    }
                    media != null -> {
                        val c = media.sub(3)
                        audio += Audio(id, media.uint(2)?.toInt() ?: 0, c?.uint(1)?.toInt() ?: 48000,
                            c?.uint(2)?.toInt() ?: 16, c?.uint(3)?.toInt() ?: 2)
                    }
                    inp != null -> {
                        val touch = inp.sub(2)
                        input = Input(id, inp.varints(1), touch?.uint(1)?.toInt() ?: 0, touch?.uint(2)?.toInt() ?: 0)
                    }
                    micSrc != null -> mic = id
                    else -> other += id
                }
            }
            return HeadUnit(top.str(2), top.str(8), video, input, sensorChannel, sensors, audio, mic, other)
        }

        private fun List<Pb.Field>.sub(n: Int) = firstOrNull { it.number == n && it.wireType == 2 }?.bytes?.let {
            runCatching { Pb.parse(it) }.getOrNull()
        }

        /** Repeated varint field, packed or not. */
        private fun List<Pb.Field>.varints(n: Int): List<Int> = filter { it.number == n }.flatMap { f ->
            if (f.wireType == 0) listOf(f.varint.toInt())
            else {
                val out = ArrayList<Int>(); var v = 0L; var shift = 0
                for (b in f.bytes!!) {
                    v = v or ((b.toLong() and 0x7F) shl shift)
                    if (b.toInt() and 0x80 == 0) { out += v.toInt(); v = 0; shift = 0 } else shift += 7
                }
                out
            }
        }
    }
}
