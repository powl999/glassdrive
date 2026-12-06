package app.glassdrive

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.window.OnBackInvokedDispatcher
import app.glassdrive.car.CarShell
import app.glassdrive.car.Voice
import app.glassdrive.link.CarLinkService
import app.glassdrive.notify.MediaHub
import app.glassdrive.notify.NotificationHub

/**
 * Car screen preview on the phone (1280x720 scaled to fit) and test hook. Extras, also for the
 * live car screen with `--ez car true`:
 *   --es screen MESSAGES          switch screen
 *   --es inject "Anna|Kommst du?" fake message notification (banner + inbox)
 *   --es notify "Paket|Kommt heute" fake plain notification
 *   --es call "Anna|Eingehender Anruf" fake incoming call banner
 *   --es voice "navigiere nach Berlin"   run a voice command as if spoken
 */
class PreviewActivity : Activity() {
    private var shell: CarShell? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.windowInsetsController?.hide(WindowInsets.Type.systemBars())
        MediaHub.start(this)
        // the car display runs at 160 dpi (1 dp = 1 px); render the preview the same way
        val carCtx = createConfigurationContext(android.content.res.Configuration(resources.configuration).apply { densityDpi = 160 })
        val s = CarShell(carCtx, CarLinkService::log)
        shell = s
        if (Build.VERSION.SDK_INT >= 33) onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { s.handleBack() }
        val frame = object : FrameLayout(this) {
            override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
                val w = r - l; val h = b - t
                val scale = minOf(w / W.toFloat(), h / H.toFloat())
                val child = getChildAt(0)
                child.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.EXACTLY))
                child.layout(0, 0, W, H)
                child.pivotX = 0f; child.pivotY = 0f
                child.scaleX = scale; child.scaleY = scale
                child.translationX = (w - W * scale) / 2; child.translationY = (h - H * scale) / 2
            }
        }
        frame.setBackgroundColor(0xFF000000.toInt())
        frame.addView(s.root, FrameLayout.LayoutParams(W, H))
        setContentView(frame)
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }

    private fun handle(i: Intent) {
        val target = if (i.getBooleanExtra("car", false)) CarLinkService.shell ?: return else shell ?: return
        val run = { handle(target, i) }
        if (target === shell) run() else target.root.post(run)
    }

    // System back belongs to the car UI (e.g. an open app), not to the preview window: otherwise
    // one press closes the preview. targetSdk 36 routes back through OnBackInvokedDispatcher only;
    // older systems still call onBackPressed.
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { shell?.handleBack() }

    override fun onDestroy() { shell?.dispose(); shell = null; super.onDestroy() }

    companion object {
        /** Car screen size in dp (the head unit's 1280x720 at 160 dpi). */
        const val W = 1280
        const val H = 720

        fun handle(s: CarShell, i: Intent) {
            i.getStringExtra("screen")?.let { name -> CarShell.Screen.entries.firstOrNull { it.name == name }?.let(s::show) }
            i.getStringExtra("inject")?.let { fake(it, message = true) }
            i.getStringExtra("notify")?.let { fake(it, message = false) }
    i.getStringExtra("call")?.let { fakeCall(it) }
            i.getStringExtra("voice")?.let { Voice.handle(s, it) }
            // handshake test against any car app service, e.g. com.spotify.music/com.spotify.carapplibrary.androidauto.AndroidAutoService
            i.getStringExtra("carapp")?.let { c -> android.content.ComponentName.unflattenFromString(c)?.let { app.glassdrive.apps.CarAppHost(s.ctx, it, s.log).connect() } }
            i.getStringExtra("app")?.let { app.glassdrive.apps.AppsScreen.selected = it; s.invalidate(CarShell.Screen.MUSIC); s.show(CarShell.Screen.MUSIC) }
            // "x,y" in car pixels: a tap injected straight into the car UI (no real screen touch)
            i.getStringExtra("tap")?.split(",")?.map { it.trim().toFloat() }?.let { (x, y) ->
                val t = android.os.SystemClock.uptimeMillis()
                listOf(android.view.MotionEvent.ACTION_DOWN to t, android.view.MotionEvent.ACTION_UP to t + 60).forEach { (a, time) ->
                    val ev = android.view.MotionEvent.obtain(t, time, a, x, y, 0)
                    s.root.dispatchTouchEvent(ev); ev.recycle()
                }
                s.log("test tap $x,$y")
            }
            // 3 s of 440 Hz as media audio: checks the car audio path end to end
            if (i.getBooleanExtra("tone", false)) kotlin.concurrent.thread {
                val rate = 48000; val pcm = ShortArray(rate * 3) { (Math.sin(2 * Math.PI * 440 * it / rate) * 8000).toInt().toShort() }
                val t = android.media.AudioTrack.Builder()
                    .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).build())
                    .setAudioFormat(android.media.AudioFormat.Builder().setSampleRate(rate).setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(pcm.size * 2).setTransferMode(android.media.AudioTrack.MODE_STATIC).build()
                t.write(pcm, 0, pcm.size); t.play(); Thread.sleep(3500); t.release()
            }
            if (i.getBooleanExtra("mapsprobe", false)) app.glassdrive.maps.MapsProbe.run(s.ctx, s.log)
            i.getStringExtra("mapssnap")?.let { name -> app.glassdrive.maps.MapsProbe.snapshotAll(s.ctx, s.log) }
            // simulated GPS fix "lat,lon,kmh,bearing" for the speed-camera warner
            i.getStringExtra("gps")?.split(",")?.map { it.trim().toDouble() }?.let { v ->
                app.glassdrive.blitzer.CameraWarner.simulated = true
                app.glassdrive.blitzer.CameraWarner.update(android.location.Location("test").apply {
                    latitude = v[0]; longitude = v[1]; speed = (v.getOrElse(2) { 0.0 } / 3.6).toFloat(); bearing = v.getOrElse(3) { 0.0 }.toFloat()
                })
            }
        }

        private fun fakeCall(spec: String) {
        val (title, text) = spec.split("|", limit = 2).let { it[0] to it.getOrElse(1) { "Eingehender Anruf" } }
        NotificationHub.inject(NotificationHub.Item("test:call:${System.nanoTime()}", "app.glassdrive.phone", "Telefon", title, text,
            System.currentTimeMillis(), false, listOf(text), null, null, null, true,
            android.app.Notification.Action.Builder(null, "Annehmen", null).setSemanticAction(android.app.Notification.Action.SEMANTIC_ACTION_CALL).build(),
            android.app.Notification.Action.Builder(null, "Ablehnen", null).build()))
    }

    private fun fake(spec: String, message: Boolean) {
            val (title, text) = spec.split("|", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            NotificationHub.inject(NotificationHub.Item("test:$title:${System.nanoTime()}", "app.glassdrive.test",
                if (message) "WhatsApp" else "Test", title, text, System.currentTimeMillis(), message,
                listOf("$title: $text"), null, null, null))
        }
    }
}
