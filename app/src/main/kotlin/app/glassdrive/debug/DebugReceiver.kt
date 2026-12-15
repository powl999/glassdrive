package app.glassdrive.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.glassdrive.BuildConfig
import app.glassdrive.GdApp
import app.glassdrive.car.CarState
import app.glassdrive.car.CarUi
import app.glassdrive.link.StreamService
import app.glassdrive.util.L

/**
 * Test hooks for the PC scripts (debug builds only; only shell may send, the receiver needs DUMP):
 *   am broadcast -n app.glassdrive/.debug.DebugReceiver --es do <cmd> [extras]
 * cmd: config (code, transport, host, port) | start | stop | ui (mode) | driving (v) | night (v)
 */
class DebugReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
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
            "start" -> StreamService.start(ctx, "debug")
            "stop" -> StreamService.stop(ctx)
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
}
