package app.glassdrive.audio

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import app.glassdrive.maps.MapsHost
import app.glassdrive.protocol.AapServices
import app.glassdrive.protocol.HeadUnit
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import kotlin.concurrent.thread

/**
 * Phone audio into the car over a dongle (AAP) session: captures what apps play for media
 * (Melo, Spotify, …; Android only lets apps capture media/game/unknown usage) and streams it as
 * PCM to the head unit's media sink. Ported from v1 (ran on the Carlinkit dongle); the Shizuku
 * projection uses the same mechanism as audio/AudioCapture, proven on Paul's Android 17 phone
 * (appops PROJECT_MEDIA + reflection, no dialog). The GdWire path keeps AudioLink untouched.
 */
object CarAudio {
    private var projection: MediaProjection? = null
    private var record: AudioRecord? = null
    @Volatile private var running = false
    private var pending: (() -> Unit)? = null
    private var log: (String) -> Unit = {}

    /** Starts streaming to [sink] (the media channel); asks for the projection first if needed. */
    fun start(service: Service, services: AapServices, sink: HeadUnit.Audio, notification: android.app.Notification, log: (String) -> Unit) {
        this.log = log
        val go = {
            service.startForeground(1, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            capture(service, services, sink)
        }
        if (projection != null) { go(); return }
        pending = go
        if (MapsHost.permitted) {
            // order as in AudioCapture (18.12.: the other way round Android 17 refused the projection
            // and a consent dialog popped up on the phone instead): allow PROJECT_MEDIA, become a
            // media-projection foreground service, only then create the projection
            runCatching {
                MapsHost.shellSync("appops set ${service.packageName} PROJECT_MEDIA allow")
                service.startForeground(1, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            }.onFailure { log("car audio fgs: $it") }
            shizukuProjection(service)?.let { mp ->
                mp.registerCallback(object : MediaProjection.Callback() { override fun onStop() { projection = null; stop() } }, Handler(Looper.getMainLooper()))
                projection = mp
                pending = null
                Handler(Looper.getMainLooper()).post { runCatching { go() }.onFailure { log("car audio start: $it") } }
                return
            }
        }
        log("car audio: requesting media-capture consent")
        service.startActivity(Intent(service, ProjectionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /**
     * A projection owned by GlassDrive, granted by shell (MANAGE_MEDIA_PROJECTION) without a dialog —
     * the same mechanism as AudioCapture.projection, which Paul's Android 17 phone proved on 17.12.
     */
    private fun shizukuProjection(ctx: android.content.Context): MediaProjection? = runCatching {
        MapsHost.shellSync("appops set ${ctx.packageName} PROJECT_MEDIA allow")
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
        (if (ctor.parameterCount == 2) ctor.newInstance(ctx, ip) else ctor.newInstance(ctx, ip, null)) as MediaProjection
    }.onFailure { log("car audio shizuku projection: ${it.cause ?: it}") }.getOrNull()

    internal fun granted(activity: Activity, code: Int, data: Intent?) {
        if (code != Activity.RESULT_OK || data == null) { log("car audio: capture not allowed"); pending = null; return }
        val mpm = activity.getSystemService(MediaProjectionManager::class.java)
        val run = pending ?: return
        pending = null
        // the service must be a media-projection foreground service before the token is used
        Handler(Looper.getMainLooper()).post {
            runCatching {
                tokenCode = code; tokenData = data; manager = mpm
                run()
            }.onFailure { log("car audio start: $it") }
        }
    }

    private var tokenCode = 0
    private var tokenData: Intent? = null
    private var manager: MediaProjectionManager? = null

    @SuppressLint("MissingPermission")
    private fun capture(service: Service, services: AapServices, sink: HeadUnit.Audio) {
        val p = projection ?: manager?.getMediaProjection(tokenCode, tokenData!!)?.also { mp ->
            mp.registerCallback(object : MediaProjection.Callback() { override fun onStop() { projection = null; stop() } }, Handler(Looper.getMainLooper()))
            projection = mp
        } ?: return
        val stereo = sink.channels >= 2
        val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sink.rate)
            .setChannelMask(if (stereo) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO).build()
        val config = AudioPlaybackCaptureConfiguration.Builder(p)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build()
        val chunk = sink.rate / 50 * (if (stereo) 4 else 2) // 20 ms
        val r = AudioRecord.Builder().setAudioFormat(format).setAudioPlaybackCaptureConfig(config)
            .setBufferSizeInBytes(chunk * 8).build()
        record = r
        running = true
        r.startRecording()
        mutePhone(service)
        log("car audio: capturing ${sink.rate} Hz ${if (stereo) "stereo" else "mono"} to ch${sink.channel}")
        thread(name = "car-audio") {
            val buf = ByteArray(chunk)
            var dropped = 0
            var chunks = 0
            var signal = false
            try {
                while (running) {
                    val n = r.read(buf, 0, buf.size)
                    if (n <= 0) continue
                    // a silent stream reaches the car exactly like a working one; say which one this is
                    if (!signal) {
                        chunks++
                        if (audible(buf, n)) { signal = true; log("car audio: signal after $chunks chunks") }
                        else if (chunks % 250 == 0) log("car audio: SILENT after $chunks chunks")
                    }
                    // 19.12.: no headroom cut any more (was 3/4): Android Auto sends full level too, and the
                    // radio's own volume and NeoKit's media gain are where loudness is set
                    if (!services.sendAudio(sink.channel, SystemClock.elapsedRealtimeNanos() / 1000, buf.copyOf(n)) && ++dropped % 500 == 0)
                        log("car audio: $dropped chunks dropped")
                }
            } catch (e: Exception) {
                // the session socket closes under us on disconnect; that must not kill the process
                if (running) log("car audio stopped: $e")
            }
        }
    }

    /**
     * Scales 16-bit little-endian PCM in place to [NUMERATOR]/[DENOMINATOR] of its level (headroom so
     * the car mix does not clip). Pure (no Android) so the sample math is unit-tested.
     */
    internal fun attenuate(buf: ByteArray, length: Int) {
        var i = 0
        while (i + 1 < length) {
            // mask both bytes to 0xff before combining, else a negative high byte sign-extends into
            // the upper bits; then read as a signed 16-bit sample
            val sample = ((buf[i].toInt() and 0xff) or ((buf[i + 1].toInt() and 0xff) shl 8)).toShort().toInt()
            val limited = (sample * NUMERATOR / DENOMINATOR).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            buf[i] = limited.toByte()
            buf[i + 1] = (limited shr 8).toByte()
            i += 2
        }
    }

    private const val NUMERATOR = 3
    private const val DENOMINATOR = 4

    /** True when the first [length] bytes of 16-bit PCM are anything but digital silence. */
    internal fun audible(buf: ByteArray, length: Int): Boolean {
        for (i in 0 until length) if (buf[i] != 0.toByte()) return true
        return false
    }

    fun stop() {
        running = false
        runCatching { record?.stop(); record?.release() }
        record = null
        appContext?.let(::restorePhone)
    }

    private var appContext: android.content.Context? = null
    private const val PREFS = "car_audio"

    /**
     * Capture happens before the phone's volume, so the phone speaker is muted while the car plays
     * the sound. The old volume is saved first and restored at the end (or at the next start after
     * a crash, see [restorePhone]).
     */
    private fun mutePhone(ctx: android.content.Context) {
        appContext = ctx.applicationContext
        val am = ctx.getSystemService(android.media.AudioManager::class.java)
        val prefs = ctx.getSharedPreferences(PREFS, 0)
        if (!prefs.contains("volume")) prefs.edit().putInt("volume", am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)).commit()
        runCatching { am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, 0, 0) }
        log("car audio: phone speaker muted")
        // car back within 90 s of a drop: continue the music we paused at the disconnect
        val pausedAt = prefs.getLong("pausedAt", 0)
        if (pausedAt > 0 && System.currentTimeMillis() - pausedAt < 90_000) {
            if (app.glassdrive.media.MediaHub.now != null) app.glassdrive.media.MediaHub.play() else mediaKey(am, android.view.KeyEvent.KEYCODE_MEDIA_PLAY)
            log("car audio: music resumed")
        }
        prefs.edit().remove("pausedAt").apply()
    }

    fun restorePhone(ctx: android.content.Context) {
        val prefs = ctx.getSharedPreferences(PREFS, 0)
        if (!prefs.contains("volume")) return
        val v = prefs.getInt("volume", 7)
        // like Android Auto: car gone -> music pauses (18.12.: it kept playing on the phone)
        val am = ctx.getSystemService(android.media.AudioManager::class.java)
        // the playing app's own session first: plain media keys may go to another session (KDE Connect
        // mirrors the PC player as "playing" on Paul's phone)
        val viaHub = runCatching { app.glassdrive.media.MediaHub.pauseIfPlaying() }.getOrDefault(false)
        if (viaHub || am.isMusicActive) {
            if (!viaHub) mediaKey(am, android.view.KeyEvent.KEYCODE_MEDIA_PAUSE)
            prefs.edit().putLong("pausedAt", System.currentTimeMillis()).apply()
            log("car audio: music paused")
            for (i in 0 until 10) { if (!am.isMusicActive) break; Thread.sleep(50) }   // before the speaker comes back
        }
        runCatching { ctx.getSystemService(android.media.AudioManager::class.java).setStreamVolume(android.media.AudioManager.STREAM_MUSIC, v, 0) }
        prefs.edit().remove("volume").commit()
        log("car audio: phone volume restored to $v")
    }

    private fun mediaKey(am: android.media.AudioManager, code: Int) = runCatching {
        am.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code))
    }

    /** Release the projection too (session over). */
    fun release() { stop(); runCatching { projection?.stop() }; projection = null }
}

/** Invisible activity that asks for the capture token (auto-granted through the PROJECT_MEDIA app op). */
class ProjectionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivityForResult(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent(), 1)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        CarAudio.granted(this, resultCode, data)
        finish()
    }
}