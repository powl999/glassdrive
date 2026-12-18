package app.glassdrive.debug

import app.glassdrive.notify.NotifyHub
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.glassdrive.BuildConfig
import app.glassdrive.GdApp
import app.glassdrive.car.CarState
import app.glassdrive.car.CarUi
import app.glassdrive.link.NsdDiscovery
import app.glassdrive.link.StreamService
import app.glassdrive.util.L
import kotlin.concurrent.thread

/**
 * Test hooks for the PC scripts (debug builds only; only shell may send, the receiver needs DUMP):
 *   am broadcast -n app.glassdrive/.debug.DebugReceiver --es do <cmd> [extras]
 * cmd: config (code, transport, host, port) | start | stop | ui (mode) | driving (v) | night (v) | nsd (ms)
 */
class DebugReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        // log copy works in release too (only adb/system hold DUMP; the log holds no content by design)
        if (i.getStringExtra("do") == "logcopy") {
            val out = ctx.getExternalFilesDir(null) ?: return
            for (n in listOf("glassdrive.old.log", "glassdrive.log")) java.io.File(ctx.filesDir, n).takeIf { it.exists() }?.copyTo(java.io.File(out, n), overwrite = true)
            resultData = "copied to ${out.path}"; return
        }
        if (!BuildConfig.DEBUG) return
        val s = GdApp.of(ctx).settings
        val cmd = i.getStringExtra("do") ?: return
        L.i("debug", "cmd $cmd")
        when (cmd) {
            "config" -> {
                i.getStringExtra("code")?.let { s.pairCode = it }
                i.getStringExtra("transport")?.let { s.transport = it }
                i.getStringExtra("host")?.let { s.lanHost = it }
                i.getStringExtra("port")?.toIntOrNull()?.let { s.lanPort = it }
            }
            "start" -> {
                StreamService.start(ctx, "debug")
                // safety for tests on a phone reached over wireless adb: stop by itself after N seconds
                main.removeCallbacks(autoStop)
                i.getStringExtra("stopAfter")?.toLongOrNull()?.let { s ->
                    autoStop = Runnable { StreamService.stop(ctx.applicationContext) }
                    main.postDelayed(autoStop, s * 1000)
                }
            }
            "stop" -> StreamService.stop(ctx)
            "audiotest" -> app.glassdrive.audio.AudioCapture.test(ctx)
            "status" -> {
                val s = app.glassdrive.link.Status.session; val sc = app.glassdrive.link.Status.screen
                resultData = "state=${app.glassdrive.link.Status.state} enc=${sc?.encodedFrames} sent=${s?.framesSent} dropped=${s?.framesDropped} queue=${s?.queueLength} kbps=${sc?.rate?.kbps} draws=${sc?.draws} display=${sc?.displayId} visible=${app.glassdrive.car.CarState.visible} assist=${app.glassdrive.assist.Assist.phase}"
                return
            }
            "assist" -> app.glassdrive.assist.Assist.launch(ctx.applicationContext)
            "msgs" -> if (i.getStringExtra("v") == "0") { NotifyHub.debugOnlyFake = false; FakeMessages.clear(ctx) } else if (i.getStringExtra("v") == "only") { NotifyHub.debugOnlyFake = true; FakeMessages.post(ctx.applicationContext) } else FakeMessages.post(ctx.applicationContext, i.getStringExtra("n")?.toIntOrNull() ?: -1)
            "level" -> app.glassdrive.GdApp.of(ctx).settings.setNotifyLevel(i.getStringExtra("pkg") ?: "app.glassdrive", i.getStringExtra("v") ?: "sender")
            "notifs" -> { resultData = "keys " + NotifyHub.debugKeys(); return }
            "media" -> if (i.getStringExtra("v") == "0") FakeMedia.stop() else FakeMedia.start(ctx.applicationContext)
            "rr" -> app.glassdrive.screen.requestRefreshRate = i.getStringExtra("v") != "0"
            "nsd" -> {
                // Discover the radio on the local network; reports host:port or "not found".
                val pending = goAsync()
                thread(name = "gd-nsd-debug") {
                    val ms = i.getStringExtra("ms")?.toLongOrNull() ?: 8_000L
                    val found = NsdDiscovery.find(ctx.applicationContext, ms)
                    pending.resultData = if (found != null) "${found.first.hostAddress}:${found.second}" else "not found"
                    pending.finish()
                }
                return
            }
            "enc" -> {
                app.glassdrive.screen.VideoEncoder.forceSafe = i.getStringExtra("v") == "plain"
                app.glassdrive.screen.VideoEncoder.skip = i.getStringExtra("skip")?.split(",")?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
            }
            "ui" -> CarUi.mode = i.getStringExtra("mode") ?: "car"
            "driving" -> CarState.setDriving(i.getStringExtra("v") == "1")
            "night" -> CarState.setNight(i.getStringExtra("v")?.let { it == "1" })
            "shot" -> {
                val (w, h) = (i.getStringExtra("size") ?: "1280x720").split("x").map { it.toInt() }
                val name = i.getStringExtra("name") ?: "shot"
                val pending = goAsync()
                Shots.render(ctx, i.getStringExtra("screen") ?: "sample", w, h, i.getIntExtra("dpi", 160),
                    i.getStringExtra("theme") ?: "dark", i.getStringExtra("fx") ?: "full",
                    java.io.File(ctx.getExternalFilesDir("shots"), "$name.png")) { ok -> pending.resultData = if (ok) "ok" else "failed"; pending.finish() }
                return
            }
        }
        resultData = "ok $cmd"
    }

    companion object {
        private val main = android.os.Handler(android.os.Looper.getMainLooper())
        private var autoStop = Runnable {}
    }
}
