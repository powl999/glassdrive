package app.glassdrive.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.os.IBinder
import app.glassdrive.util.L
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper

/**
 * Music to the radio over the link (Paul 17.12.: "Ton über WLAN"). A media projection for
 * GlassDrive is created with Shizuku's shell rights (MANAGE_MEDIA_PROJECTION, no dialog); with it
 * Android's playback capture records what media apps play (usage MEDIA / GAME / UNKNOWN).
 */
object AudioCapture {
    const val RATE = 48_000
    const val CHANNELS = 2

    private var projection: MediaProjection? = null

    /** A projection owned by GlassDrive, granted by shell. */
    fun projection(ctx: Context): MediaProjection? = projection ?: runCatching {
        app.glassdrive.maps.MapsHost.shellSync("appops set ${ctx.packageName} PROJECT_MEDIA allow")
        check(app.glassdrive.link.StreamService.instance?.allowAudioCapture() == true) { "no media projection service" }
        HiddenApiBypass.addHiddenApiExemptions("")
        val stub = Class.forName("android.media.projection.IMediaProjectionManager\$Stub")
        val mgr = stub.getMethod("asInterface", IBinder::class.java)
            .invoke(null, ShizukuBinderWrapper(SystemServiceHelper.getSystemService("media_projection")))!!
        val uid = ctx.applicationInfo.uid
        val create = mgr.javaClass.methods.first { it.name == "createProjection" }
        // (uid, packageName, type, isPermanentGrant[, displayId]) - TYPE_SCREEN_CAPTURE = 0
        val args: Array<Any?> = when (create.parameterCount) {
            4 -> arrayOf(uid, ctx.packageName, 0, false)
            else -> arrayOf(uid, ctx.packageName, 0, false, 0)
        }
        val ip = create.invoke(mgr, *args)!!
        val ipCls = Class.forName("android.media.projection.IMediaProjection")
        val ctor = MediaProjection::class.java.declaredConstructors.first { c -> c.parameterTypes.any { it == ipCls } }
        ctor.isAccessible = true
        val mp = (if (ctor.parameterCount == 2) ctor.newInstance(ctx, ip) else ctor.newInstance(ctx, ip, null)) as MediaProjection
        L.i("audio", "projection ready")
        mp
    }.onFailure { L.w("audio", "projection failed: ${(it.cause ?: it).let { c -> "$c @ ${c.stackTrace.take(3).joinToString(" < ")}" }}") }.getOrNull()?.also { projection = it }

    @SuppressLint("MissingPermission")
    fun record(ctx: Context): AudioRecord? =
        build(ctx) ?: run {
            // the projection dies with the foreground service of an earlier session ("could not register
            // audio policy", Paul 17.12.: "Musik läuft am Handy"): take a fresh one once
            runCatching { projection?.stop() }; projection = null
            build(ctx)
        }

    @SuppressLint("MissingPermission")
    private fun build(ctx: Context): AudioRecord? {
        val mp = projection(ctx) ?: return null
        return runCatching {
            val cfg = AudioPlaybackCaptureConfiguration.Builder(mp)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            val fmt = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build()
            val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            AudioRecord.Builder().setAudioFormat(fmt).setBufferSizeInBytes(maxOf(min * 4, RATE)).setAudioPlaybackCaptureConfig(cfg).build()
        }.onFailure { L.w("audio", "record failed: $it") }.getOrNull()
    }

    /** Test: 2 s of capture, logs the level (debug "audiotest"). */
    fun test(ctx: Context) = Thread {
        val r = record(ctx) ?: return@Thread
        val buf = ShortArray(RATE / 10 * CHANNELS)
        r.startRecording()
        var sum = 0.0; var n = 0L; var peak = 0
        val end = System.currentTimeMillis() + 2000
        while (System.currentTimeMillis() < end) {
            val got = r.read(buf, 0, buf.size)
            for (i in 0 until maxOf(got, 0)) { val v = buf[i].toInt(); sum += v.toDouble() * v; n++; if (kotlin.math.abs(v) > peak) peak = kotlin.math.abs(v) }
        }
        r.stop(); r.release()
        L.i("audio", "test: samples=$n rms=${if (n > 0) kotlin.math.sqrt(sum / n).toInt() else 0} peak=$peak")
    }.start()
}
